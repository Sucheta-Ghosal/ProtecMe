using System;
using System.Linq;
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
    public class InvestigatorLocationTrailFunction
    {
        private readonly ILogger _logger;
        private readonly MongoService _mongo;

        public InvestigatorLocationTrailFunction(ILoggerFactory loggerFactory, MongoService mongo)
        {
            _logger = loggerFactory.CreateLogger<InvestigatorLocationTrailFunction>();
            _mongo  = mongo;
        }

        /// <summary>
        /// GET /api/investigator/location-trail/{incidentId}
        /// Optional ?sinceTimestamp=2026-06-25T17:30:00Z
        ///   → returns only points newer than that (cheap polling).
        ///
        /// Auth: X-Investigator-Token header.
        ///
        /// Response:
        /// {
        ///   "incidentId":      "INC-...",
        ///   "trackingStatus":  "LIVE | STOPPED | LOST",
        ///   "lastKnownLocation": { "latitude": .., "longitude": .., "batteryPercent": .. },
        ///   "trail": [ { "lat": .., "lng": .., "t": "...", "battery": .. }, ... ],
        ///   "stats": { "pointCount": N, "distanceMeters": .., "durationSec": .., "lastPingAgoSec": .. }
        /// }
        /// </summary>
        [Function("InvestigatorLocationTrail")]
        public async Task<HttpResponseData> Trail(
            [HttpTrigger(AuthorizationLevel.Anonymous, "get",
                Route = "investigator/location-trail/{incidentId}")] HttpRequestData req,
            string incidentId)
        {
            var response = req.CreateResponse();
            response.Headers.Add("Content-Type", "application/json");

            // Auth
            var (ok, badgeId, err) = InvestigatorAuth.ValidateRequest(req);
            if (!ok)
            {
                response.StatusCode = HttpStatusCode.Unauthorized;
                await response.WriteStringAsync(JsonConvert.SerializeObject(new
                {
                    status  = "error",
                    message = err
                }));
                return response;
            }

            var incident = await _mongo.GetIncidentAsync(incidentId);
            if (incident == null)
            {
                response.StatusCode = HttpStatusCode.NotFound;
                await response.WriteStringAsync(JsonConvert.SerializeObject(new
                {
                    status  = "error",
                    message = "Incident not found."
                }));
                return response;
            }

            // Optional ?sinceTimestamp=...
            DateTime? since = null;
            if (req.Url.Query.Contains("sinceTimestamp="))
            {
                var qs = System.Web.HttpUtility.ParseQueryString(req.Url.Query);
                var raw = qs["sinceTimestamp"];
                if (DateTime.TryParse(raw, out var parsed))
                    since = parsed.ToUniversalTime();
            }

            var allPings = await _mongo.GetLocationTrailAsync(incidentId);
            var pings = since == null
                ? allPings
                : allPings.Where(p => p.Timestamp > since.Value).ToList();

            var lt = incident.LiveTracking ?? new LiveTrackingState();

            // Compute "LOST" on the fly if no ping in 60s while still ACTIVE
            string trackingStatus = lt.Status;
            int lastPingAgoSec = 0;
            if (lt.LastPingAt != null)
            {
                lastPingAgoSec = (int)(DateTime.UtcNow - lt.LastPingAt.Value).TotalSeconds;
                if (lt.Status == "LIVE" && lastPingAgoSec > LocationPingFunction.LostAfterSeconds)
                    trackingStatus = "LOST";
            }

            int durationSec = 0;
            if (lt.FirstPingAt != null && lt.LastPingAt != null)
                durationSec = (int)(lt.LastPingAt.Value - lt.FirstPingAt.Value).TotalSeconds;

            // Audit log
            await _mongo.LogAccessAsync(new AccessLogRecord
            {
                Actor   = "INVESTIGATOR",
                ActorId = badgeId,
                Action  = "VIEW_LOCATION_TRAIL",
                Target  = incidentId,
                Notes   = since == null ? "full" : $"sinceTimestamp={since.Value:O}"
            });

            response.StatusCode = HttpStatusCode.OK;
            await response.WriteStringAsync(JsonConvert.SerializeObject(new
            {
                incidentId,
                trackingStatus,
                lastKnownLocation = new
                {
                    latitude       = lt.LastLatitude,
                    longitude      = lt.LastLongitude,
                    accuracyMeters = lt.LastAccuracyM,
                    batteryPercent = lt.LastBatteryPct,
                    isCharging     = lt.LastIsCharging,
                    timestamp      = lt.LastPingAt
                },
                trail = pings.Select(p => new
                {
                    lat       = p.Latitude,
                    lng       = p.Longitude,
                    accuracy  = p.AccuracyMeters,
                    speedKmh  = p.SpeedKmh,
                    battery   = p.BatteryPercent,
                    charging  = p.IsCharging,
                    source    = p.Source,
                    t         = p.Timestamp
                }),
                stats = new
                {
                    pointCount       = allPings.Count,   // total points stored
                    pointCountSince  = pings.Count,      // matched this poll
                    distanceMeters   = (int)lt.DistanceMeters,
                    durationSec,
                    lastPingAgoSec
                }
            }));
            return response;
        }

        /// <summary>
        /// POST /api/investigator/location-trail/{incidentId}/stop
        /// Lets an investigator (or the cancel flow) force-stop tracking.
        /// </summary>
        [Function("InvestigatorStopTracking")]
        public async Task<HttpResponseData> Stop(
            [HttpTrigger(AuthorizationLevel.Anonymous, "post",
                Route = "investigator/location-trail/{incidentId}/stop")] HttpRequestData req,
            string incidentId)
        {
            var response = req.CreateResponse();
            response.Headers.Add("Content-Type", "application/json");

            var (ok, badgeId, err) = InvestigatorAuth.ValidateRequest(req);
            if (!ok)
            {
                response.StatusCode = HttpStatusCode.Unauthorized;
                await response.WriteStringAsync(JsonConvert.SerializeObject(new
                {
                    status  = "error",
                    message = err
                }));
                return response;
            }

            await _mongo.StopLiveTrackingAsync(incidentId);
            await _mongo.LogAccessAsync(new AccessLogRecord
            {
                Actor   = "INVESTIGATOR",
                ActorId = badgeId,
                Action  = "STOP_TRACKING",
                Target  = incidentId
            });

            response.StatusCode = HttpStatusCode.OK;
            await response.WriteStringAsync(JsonConvert.SerializeObject(new
            {
                status  = "success",
                message = "Tracking stopped."
            }));
            return response;
        }
    }
}
