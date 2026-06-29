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
    public class EvidenceUploadFunction
    {
        private readonly ILogger _logger;
        private readonly MongoService _mongo;

        public EvidenceUploadFunction(ILoggerFactory loggerFactory, MongoService mongo)
        {
            _logger = loggerFactory.CreateLogger<EvidenceUploadFunction>();
            _mongo  = mongo;
        }

        /// <summary>
        /// 1) POST /api/evidence/request-upload
        ///    Member 1 (Android) calls this first. Returns a (mock) SAS URL
        ///    + an evidenceId to track the upload.
        /// </summary>
        [Function("RequestEvidenceUpload")]
        public async Task<HttpResponseData> Request(
            [HttpTrigger(AuthorizationLevel.Anonymous, "post", Route = "evidence/request-upload")] HttpRequestData req)
        {
            var response = req.CreateResponse();
            response.Headers.Add("Content-Type", "application/json");

            try
            {
                var body = await new StreamReader(req.Body).ReadToEndAsync();
                dynamic? data = JsonConvert.DeserializeObject(body);

                string incidentId  = data?.incidentId?.ToString()  ?? "";
                string userId      = data?.userId?.ToString()      ?? "";
                string type        = data?.type?.ToString()        ?? "audio"; // audio | video | location_trail
                string contentType = data?.contentType?.ToString() ?? (type == "video" ? "video/mp4" : "audio/mp4");

                if (string.IsNullOrWhiteSpace(incidentId) || string.IsNullOrWhiteSpace(userId))
                {
                    response.StatusCode = HttpStatusCode.BadRequest;
                    await response.WriteStringAsync(JsonConvert.SerializeObject(new
                    {
                        status = "error",
                        message = "incidentId and userId are required."
                    }));
                    return response;
                }

                var record = new EvidenceUploadRecord
                {
                    IncidentId   = incidentId,
                    UserId       = userId,
                    Type         = type,
                    ContentType  = contentType,
                    // Mock blob URI — production: Azure Blob SAS URL
                    BlobUri      = $"https://protecme-evidence.blob.core.windows.net/" +
                                   $"{incidentId}/{type}-{Guid.NewGuid():N}.{(type == "video" ? "mp4" : "m4a")}",
                    SasExpiresAt = DateTime.UtcNow.AddMinutes(15),
                    EncryptionKeyRef = "kv://protecme-kv/evidence-key"
                };

                await _mongo.CreateEvidenceUploadAsync(record);

                _logger.LogInformation("📤 Evidence upload requested | incident={Inc} type={Type} id={Id}",
                    incidentId, type, record.EvidenceId);

                response.StatusCode = HttpStatusCode.OK;
                await response.WriteStringAsync(JsonConvert.SerializeObject(new
                {
                    status = "success",
                    evidenceId = record.EvidenceId,
                    uploadUrl = record.BlobUri,
                    sasExpiresAt = record.SasExpiresAt,
                    expiresInSeconds = 900,
                    message = "Upload directly to uploadUrl, then POST /api/evidence/complete."
                }));
                return response;
            }
            catch (Exception ex)
            {
                _logger.LogError(ex, "RequestEvidenceUpload failed");
                response.StatusCode = HttpStatusCode.InternalServerError;
                await response.WriteStringAsync(JsonConvert.SerializeObject(new
                {
                    status = "error",
                    message = ex.Message
                }));
                return response;
            }
        }

        /// <summary>
        /// 2) POST /api/evidence/complete
        ///    Called after the Android app uploads the file. Updates the
        ///    evidence record and attaches the blob refs to the incident.
        /// </summary>
        [Function("CompleteEvidenceUpload")]
        public async Task<HttpResponseData> Complete(
            [HttpTrigger(AuthorizationLevel.Anonymous, "post", Route = "evidence/complete")] HttpRequestData req)
        {
            var response = req.CreateResponse();
            response.Headers.Add("Content-Type", "application/json");

            try
            {
                var body = await new StreamReader(req.Body).ReadToEndAsync();
                dynamic? data = JsonConvert.DeserializeObject(body);

                string evidenceId  = data?.evidenceId?.ToString()  ?? "";
                string incidentId  = data?.incidentId?.ToString()  ?? "";
                long   sizeBytes   = data?.sizeBytes   != null ? (long)data.sizeBytes : 0L;
                int    durationSec = data?.durationSec != null ? (int)data.durationSec : 0;

                await _mongo.MarkEvidenceCompletedAsync(evidenceId, sizeBytes, durationSec);

                // Attach evidence summary to the incident
                var existing = await _mongo.GetEvidenceForIncidentAsync(incidentId);
                var audio = existing.Find(e => e.Type == "audio");
                var video = existing.Find(e => e.Type == "video");
                var trail = existing.Find(e => e.Type == "location_trail");

                var refs = new EvidenceRefs
                {
                    AudioBlobUri     = audio?.BlobUri ?? "",
                    VideoBlobUri     = video?.BlobUri ?? "",
                    LocationTrailRef = trail?.BlobUri ?? "",
                    AudioSizeBytes   = audio?.SizeBytes ?? 0,
                    VideoSizeBytes   = video?.SizeBytes ?? 0,
                    DurationSeconds  = video?.DurationSec ?? audio?.DurationSec ?? 0,
                    EncryptionKeyRef = "kv://protecme-kv/evidence-key",
                    CapturedAt       = DateTime.UtcNow
                };

                await _mongo.AttachEvidenceRefAsync(incidentId, refs);

                response.StatusCode = HttpStatusCode.OK;
                await response.WriteStringAsync(JsonConvert.SerializeObject(new
                {
                    status = "success",
                    evidenceId,
                    incidentId,
                    message = "Evidence recorded and attached to incident."
                }));
                return response;
            }
            catch (Exception ex)
            {
                _logger.LogError(ex, "CompleteEvidenceUpload failed");
                response.StatusCode = HttpStatusCode.InternalServerError;
                await response.WriteStringAsync(JsonConvert.SerializeObject(new
                {
                    status = "error",
                    message = ex.Message
                }));
                return response;
            }
        }
    }
}
