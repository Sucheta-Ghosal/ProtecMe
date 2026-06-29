using System;
using System.IO;
using System.Net;
using System.Net.Http;
using System.Text;
using System.Threading.Tasks;
using Microsoft.Azure.Functions.Worker;
using Microsoft.Azure.Functions.Worker.Http;
using Microsoft.Extensions.Logging;
using Newtonsoft.Json;
using ProtecMe.Backend.Models;
using ProtecMe.Backend.Services;

namespace ProtecMe.Backend.Functions
{
    public class TriggerSosFunction
    {
        private readonly ILogger _logger;
        private readonly HttpClient _httpClient;
        private readonly MongoService _mongo;

        private const string ALERT_SERVICE_URL = "http://localhost:5000/api/alert/send";

        public TriggerSosFunction(
            ILoggerFactory loggerFactory,
            IHttpClientFactory httpClientFactory,
            MongoService mongo)
        {
            _logger     = loggerFactory.CreateLogger<TriggerSosFunction>();
            _httpClient = httpClientFactory.CreateClient();
            _mongo      = mongo;
        }

        [Function("TriggerSos")]
        public async Task<HttpResponseData> Run(
            [HttpTrigger(AuthorizationLevel.Anonymous, "post", Route = "sos/trigger")] HttpRequestData req)
        {
            var response = req.CreateResponse();
            response.Headers.Add("Content-Type", "application/json");

            try
            {
                var body = await new StreamReader(req.Body).ReadToEndAsync();
                dynamic? data = JsonConvert.DeserializeObject(body);

                string userId      = data?.userId?.ToString()      ?? "";
                string triggerType = data?.triggerType?.ToString() ?? "";
                string location    = data?.location?.ToString()    ?? "";
                string? reasonIn   = data?.reason?.ToString();
                string mode        = data?.mode?.ToString()        ?? "NORMAL";

                // Layer 3 validation (now async because user check hits Mongo)
                var validation = await TriggerValidator.ValidateAsync(_mongo, userId, triggerType, location, reasonIn);
                if (!validation.IsValid)
                {
                    _logger.LogWarning(
                        "❌ Trigger rejected | user={User} trigger={Trigger} code={Code}",
                        userId, triggerType, validation.ErrorCode);

                    response.StatusCode = (HttpStatusCode)validation.StatusCode;
                    await response.WriteStringAsync(JsonConvert.SerializeObject(new
                    {
                        status    = "error",
                        errorCode = validation.ErrorCode,
                        message   = validation.Message
                    }));
                    return response;
                }

                string normalizedReason = validation.NormalizedReason ?? "USER_TRIGGERED";

                string incidentId = "INC-" + Guid.NewGuid().ToString().Substring(0, 8).ToUpper();
                _logger.LogInformation(
                    "🚨 SOS triggered | user={User} trigger={Trigger} reason={Reason} mode={Mode} loc={Loc} id={Id}",
                    userId, triggerType, normalizedReason, mode, location, incidentId);

                // Call Member 3
                var alertPayload = new { incidentId, userId, location, reason = normalizedReason };
                dynamic? alertData = null;
                try
                {
                    var alertResp = await _httpClient.PostAsync(
                        ALERT_SERVICE_URL,
                        new StringContent(JsonConvert.SerializeObject(alertPayload), Encoding.UTF8, "application/json"));
                    alertData = JsonConvert.DeserializeObject(await alertResp.Content.ReadAsStringAsync());
                }
                catch (Exception ex)
                {
                    _logger.LogWarning("⚠️ Alert service down: {Msg}. Using fallback.", ex.Message);
                    alertData = new
                    {
                        sms = new { guardian = "mock-sent", police = "mock-sent" },
                        nearbyUsers = new[] {
                            new { name = "Aarti S.", distanceM = 120 },
                            new { name = "Rahul M.", distanceM = 240 }
                        },
                        notifiedCount = 2,
                        message = "Fallback alert (Member 3 offline)"
                    };
                }

                // Persist incident in MongoDB
                var parts = location.Split(',');
                double.TryParse(parts.Length > 0 ? parts[0] : "0", out double lat);
                double.TryParse(parts.Length > 1 ? parts[1] : "0", out double lng);

                var incident = new IncidentRecord
                {
                    IncidentId  = incidentId,
                    UserId      = userId,
                    Mode        = mode,
                    TriggerType = triggerType,
                    Reason      = normalizedReason,
                    TimerSeconds = mode == "ACTIVE" ? 5 : 10,
                    Location    = new LocationData
                    {
                        Latitude  = lat,
                        Longitude = lng,
                        Raw       = location
                    },
                    NotifiedTo = new NotifiedParties
                    {
                        Police = true,
                        NotifiedCount = TryGetInt(alertData, "notifiedCount")
                    },
                    Status = "ACTIVE"
                };

                await _mongo.AddIncidentAsync(incident);

                response.StatusCode = HttpStatusCode.OK;
                await response.WriteStringAsync(JsonConvert.SerializeObject(new
                {
                    status      = "success",
                    incidentId,
                    triggerType,
                    reason      = normalizedReason,
                    mode,
                    location,
                    alerts      = alertData,
                    evidence    = new
                    {
                        audio = "recorded (mock)",
                        video = "recorded (mock)",
                        time  = DateTime.UtcNow.ToString("HH:mm:ss")
                    },
                    message = "SOS triggered successfully"
                }));
                return response;
            }
            catch (Exception ex)
            {
                _logger.LogError(ex, "TriggerSos failed");
                response.StatusCode = HttpStatusCode.InternalServerError;
                await response.WriteStringAsync(JsonConvert.SerializeObject(new
                {
                    status = "error",
                    message = ex.Message
                }));
                return response;
            }
        }

        private static int TryGetInt(dynamic? d, string key)
        {
            try { return d?[key] != null ? (int)d[key] : 0; }
            catch { return 0; }
        }
    }
}
