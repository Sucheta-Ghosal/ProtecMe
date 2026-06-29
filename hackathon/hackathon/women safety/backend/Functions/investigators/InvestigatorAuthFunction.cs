using System;
using System.IO;
using System.Net;
using System.Threading.Tasks;
using Microsoft.Azure.Functions.Worker;
using Microsoft.Azure.Functions.Worker.Http;
using Microsoft.Extensions.Logging;
using Newtonsoft.Json;
using ProtecMe.Backend.Models;
using ProtecMe.Backend.Services;

namespace ProtecMe.Backend.Functions
{
    public class InvestigatorAuthFunction
    {
        private readonly ILogger _logger;
        private readonly MongoService _mongo;

        public InvestigatorAuthFunction(ILoggerFactory loggerFactory, MongoService mongo)
        {
            _logger = loggerFactory.CreateLogger<InvestigatorAuthFunction>();
            _mongo  = mongo;
        }

        [Function("InvestigatorLogin")]
        public async Task<HttpResponseData> Login(
            [HttpTrigger(AuthorizationLevel.Anonymous, "post", Route = "investigator/login")] HttpRequestData req)
        {
            var response = req.CreateResponse();
            response.Headers.Add("Content-Type", "application/json");

            var body = await new StreamReader(req.Body).ReadToEndAsync();
            dynamic? data = JsonConvert.DeserializeObject(body);
            string badgeId  = data?.badgeId?.ToString()  ?? "";
            string password = data?.password?.ToString() ?? "";

            if (string.IsNullOrWhiteSpace(badgeId))
            {
                response.StatusCode = HttpStatusCode.BadRequest;
                await response.WriteStringAsync(JsonConvert.SerializeObject(new
                { status = "error", message = "badgeId required." }));
                return response;
            }

            if (password != InvestigatorAuth.Password)
            {
                _logger.LogWarning("Investigator login failed | badge={Badge}", badgeId);
                response.StatusCode = HttpStatusCode.Unauthorized;
                await response.WriteStringAsync(JsonConvert.SerializeObject(new
                { status = "error", message = "Invalid credentials." }));
                return response;
            }

            var token = InvestigatorAuth.IssueToken(badgeId);
            await _mongo.LogAccessAsync(new AccessLogRecord
            {
                Actor = "INVESTIGATOR", ActorId = badgeId,
                Action = "LOGIN", Target = "AUTH"
            });

            response.StatusCode = HttpStatusCode.OK;
            await response.WriteStringAsync(JsonConvert.SerializeObject(new
            {
                status = "success", token,
                expiresInSeconds = (int)InvestigatorAuth.TokenLifetime.TotalSeconds,
                message = "Use this token in the X-Investigator-Token header for all investigator endpoints."
            }));
            return response;
        }
    }
}
