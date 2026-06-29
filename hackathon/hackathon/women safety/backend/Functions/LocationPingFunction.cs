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
    public class LocationPingFunction
    {
        private readonly ILogger _logger;
        private readonly MongoService _mongo;

        // How often we tell the phone to ping (server controls this, not the client).
        private const int PingIntervalSec = 15;

        // If we haven't heard from the phone in this long → mark as LOST.
        private const int LostAfterSec = 60;

        public LocationPingFunction(ILoggerFactory loggerFactory, MongoService mongo)
        {
            _logger = loggerFactory.CreateLogger<LocationPingFunction>();
            _mongo  = mongo;
        }

        /// <summary>
        /// POST /api/location/ping
        /// Body:
        /// {
        ///   "incidentId":     "INC-AB12C34D",
        ///   "userId":         "usr_demo001",
        ///   "latitude":       12.9716,
        ///   "longitude":      77.5946,
        ///   "accuracyMeters": 8,
        ///   "speedKmh":       4.2,
        ///   "batteryPercent": 47,
        ///   "isCharging":     false,
        ///   "source":         "GPS"
        /// }
        ///
        /// Phone calls this every 15 sec while incident.status == "ACTIVE".
        /// Server replies with { continue: false } when tracking should stop.
        /// </summary>
        [Function("LocationPing")]
        public async Task<HttpResponseData> Ping(
            [HttpTrigger(AuthorizationLevel.Anonymous, "post", Route = "location/ping")] HttpRequestData req)
        {
            var response = req.CreateResponse();
            response.Headers.Add("Content-Type", "application/json");

            try
            {
                var body = await new StreamReader(req.Body).ReadToEndAsync();
                dynamic? data = JsonConvert.DeserializeObject(body);

                string incidentId = data?.incidentId?.ToString() ?? "";
                string userId     = data?.userId?.ToString()     ?? "";

                if (string.IsNullOrWhiteSpace(incidentId) || string.IsNullOrWhiteSpace(userId))
                {
                    response.StatusCode = HttpStatusCode.BadRequest;
                    await response.WriteStringAsync(JsonConvert.SerializeObject(new
                    {
                        status  = "error",
                        message = "incidentId and userId are required."
                    }));
                    return response;
                }

                // 1) Make sure the incident exists and is ACTIVE
                var incident = await _mongo.GetIncidentAsync(incidentId);
                if (incident == null)
                {
                    response.StatusCode = HttpStatusCode.NotFound;
                    await response.WriteStringAsync(JsonConvert.SerializeObject(new
                    {
                        status  = "error",
                        message = $"Incident '{incidentId}' not found.",
                        @continue = false
                    }));
                    return response;
                }

                if (incident.UserId != userId)
                {
                    response.StatusCode = HttpStatusCode.Unauthorized;
                    await response.WriteStringAsync(JsonConvert.SerializeObject(new
                    {
                        status  = "error",
                        message = "userId does not match incident owner.",
                        @continue = false
                    }));
                    return response;
                }

                if (incident.Status != "ACTIVE")
                {
                    // Tell the phone to stop pinging. README: tracking auto-stops
                    // when an incident is resolved or cancelled.
                    response.StatusCode = HttpStatusCode.Gone; // 410
                    await response.WriteStringAsync(JsonConvert.SerializeObject(new
                    {
                        status   = "stopped",
                        message  = $"Incident is {incident.Status}. Stop tracking.",
                        @continue = false
                    }));
                    return response;
                }

                // 2) Parse the ping fields
                double latitude       = (double)(data?.latitude       ?? 0.0);
                double longitude      = (double)(data?.longitude      ?? 0.0);
                double accuracyMeters = (double)(data?.accuracyMeters ?? 0.0);
                double speedKmh       = (double)(data?.speedKmh       ?? 0.0);
                int    batteryPercent = (int)   (data?.batteryPercent ?? 0);
                bool   isCharging     = (bool)  (data?.isCharging     ?? false);
                string source         = data?.source?.ToString() ?? "GPS";

                // 3) Store the ping
                var ping = new LocationPingRecord
                {
                    IncidentId     = incidentId,
                    UserId         = userId,
                    Latitude       = latitude,
                    Longitude      = longitude,
                    AccuracyMeters = accuracyMeters,
                    SpeedKmh       = speedKmh,
                    BatteryPercent = batteryPercent,
                    IsCharging     = isCharging,
                    Source         = source,
                    Timestamp      = DateTime.UtcNow
                };
                await _mongo.AddLocationPingAsync(ping);

                // 4) Update the rolling tracking summary on the incident
                var lt = incident.LiveTracking ?? new LiveTrackingState();
                if (lt.FirstPingAt == null) lt.FirstPingAt = DateTime.UtcNow;

                // Add distance from previous point to running total
                if (lt.LastPingAt != null)
                {
                    var step = GeoUtils.DistanceMeters(
                        lt.LastLatitude, lt.LastLongitude, latitude, longitude);
                    // Ignore obvious GPS jitter spikes (> 2 km in 15 sec ~ 480 km/h)
                    if (step < 2000) lt.DistanceMeters += step;
                }

                lt.Status         = "LIVE";
                lt.LastLatitude   = latitude;
                lt.LastLongitude  = longitude;
                lt.LastAccuracyM  = accuracyMeters;
                lt.LastBatteryPct = batteryPercent;
                lt.LastIsCharging = isCharging;
                lt.LastPingAt     = DateTime.UtcNow;
                lt.PingCount     += 1;

                await _mongo.UpdateLiveTrackingAsync(incidentId, lt);

                _logger.LogInformation(
                    "📍 Ping | incident={Inc} user={User} loc={Lat},{Lng} battery={Bat}% pings={N}",
                    incidentId, userId, latitude, longitude, batteryPercent, lt.PingCount);

                response.StatusCode = HttpStatusCode.OK;
                await response.WriteStringAsync(JsonConvert.SerializeObject(new
                {
                    status            = "success",
                    @continue         = true,
                    nextPingInSeconds = PingIntervalSec,
                    pingCount         = lt.PingCount,
                    distanceMeters    = (int)lt.DistanceMeters
                }));
                return response;
            }
            catch (Exception ex)
            {
                _logger.LogError(ex, "LocationPing failed");
                response.StatusCode = HttpStatusCode.InternalServerError;
                await response.WriteStringAsync(JsonConvert.SerializeObject(new
                {
                    status  = "error",
                    message = ex.Message
                }));
                return response;
            }
        }

        public static int LostAfterSeconds => LostAfterSec;
    }
}
