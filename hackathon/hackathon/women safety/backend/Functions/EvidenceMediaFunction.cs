using System;
using System.IO;
using System.Net;
using System.Text;
using System.Text.Json;
using System.Threading.Tasks;
using HttpMultipartParser;
using Microsoft.Azure.Functions.Worker;
using Microsoft.Azure.Functions.Worker.Http;
using Microsoft.Extensions.Logging;
using MongoDB.Bson;
using MongoDB.Driver;
using MongoDB.Driver.GridFS;
using ProtecMe.Backend.Models;
using ProtecMe.Backend.Services;

namespace ProtecMe.Backend.Functions
{
    /// <summary>
    /// Evidence media endpoints backed by MongoDB GridFS.
    /// - POST /api/evidence/upload          (multipart file -> GridFS, returns evidenceId)
    /// - GET  /api/evidence/play/{id}       (streams audio with HTTP Range support)
    /// - GET  /api/evidence/download/{id}   (force-download for investigators)
    ///
    /// NOTE: These are NEW endpoints. They DO NOT replace the existing
    /// /api/evidence/request-upload or /api/evidence/complete endpoints in
    /// EvidenceUploadFunction.cs. Both can coexist during demo.
    /// </summary>
    public class EvidenceMediaFunction
    {
        private readonly ILogger _logger;
        private readonly MongoService _mongo;

        public EvidenceMediaFunction(ILoggerFactory loggerFactory, MongoService mongo)
        {
            _logger = loggerFactory.CreateLogger<EvidenceMediaFunction>();
            _mongo = mongo;
        }

        // ---------------------------------------------------------------
        // 1) POST /api/evidence/upload  (multipart/form-data)
        //    Form fields:
        //      - file        : the audio blob (required)
        //      - incidentId  : link to an existing incident   (optional)
        //      - userId      : uploader user id               (optional)
        // ---------------------------------------------------------------
        [Function("UploadEvidence")]
        public async Task<HttpResponseData> Upload(
            [HttpTrigger(AuthorizationLevel.Anonymous, "post", Route = "evidence/upload")]
            HttpRequestData req)
        {
            try
            {
                var parser = await MultipartFormDataParser.ParseAsync(req.Body);
                var filePart = parser.Files.Count > 0 ? parser.Files[0] : null;
                if (filePart == null)
                {
                    return await Json(req, HttpStatusCode.BadRequest,
                        new { error = "No 'file' part in multipart body." });
                }

                var incidentId = parser.GetParameterValue("incidentId");
                var userId     = parser.GetParameterValue("userId");
                var contentType = string.IsNullOrWhiteSpace(filePart.ContentType)
                    ? "application/octet-stream"
                    : filePart.ContentType;
                var fileName = string.IsNullOrWhiteSpace(filePart.FileName)
                    ? $"evidence-{DateTime.UtcNow:yyyyMMddHHmmss}.bin"
                    : filePart.FileName;

                // ---- Store the actual bytes in GridFS ----
                var bucket = _mongo.GridFsBucket;
                var options = new GridFSUploadOptions
                {
                    Metadata = new BsonDocument
                    {
                        { "contentType", contentType },
                        { "incidentId",  incidentId ?? string.Empty },
                        { "userId",      userId ?? string.Empty },
                        { "uploadedAt",  DateTime.UtcNow }
                    }
                };

                ObjectId gridFsFileId;
                long uploadedSize;
                using (var ms = new MemoryStream())
                {
                    await filePart.Data.CopyToAsync(ms);
                    uploadedSize = ms.Length;
                    ms.Position = 0;
                    gridFsFileId = await bucket.UploadFromStreamAsync(fileName, ms, options);
                }

                // ---- Persist a thin pointer record so we can list/play later ----
                var record = new EvidenceUploadRecord
                {
                    EvidenceId   = ObjectId.GenerateNewId().ToString(),
                    IncidentId   = incidentId,
                    UserId       = userId,
                    FileName     = fileName,
                    ContentType  = contentType,
                    SizeBytes    = uploadedSize,
                    GridFsFileId = gridFsFileId.ToString(),
                    Status       = "uploaded",
                    RequestedAt  = DateTime.UtcNow,
                    CompletedAt  = DateTime.UtcNow
                };
                await _mongo.Evidence.InsertOneAsync(record);

                // ---- Best-effort: attach evidence pointer onto the incident ----
                if (!string.IsNullOrWhiteSpace(incidentId))
                {
                    var filter = Builders<IncidentRecord>.Filter.Eq(i => i.IncidentId, incidentId);
                    var update = Builders<IncidentRecord>.Update
                        .Set(i => i.EvidenceId, record.EvidenceId)
                        .Set(i => i.EvidenceGridFsFileId, gridFsFileId.ToString());
                    await _mongo.Incidents.UpdateOneAsync(filter, update);
                }

                return await Json(req, HttpStatusCode.OK, new
                {
                    evidenceId   = record.EvidenceId,
                    gridFsFileId = gridFsFileId.ToString(),
                    fileName,
                    contentType,
                    sizeBytes    = record.SizeBytes,
                    playUrl      = $"/api/evidence/play/{record.EvidenceId}",
                    downloadUrl  = $"/api/evidence/download/{record.EvidenceId}"
                });
            }
            catch (Exception ex)
            {
                _logger.LogError(ex, "Evidence upload failed");
                return await Json(req, HttpStatusCode.InternalServerError,
                    new { error = ex.Message });
            }
        }

        // ---------------------------------------------------------------
        // 2) GET /api/evidence/play/{evidenceId}
        //    Streams audio with HTTP Range support (so <audio> can scrub).
        // ---------------------------------------------------------------
        [Function("PlayEvidence")]
        public async Task<HttpResponseData> Play(
            [HttpTrigger(AuthorizationLevel.Anonymous, "get", Route = "evidence/play/{evidenceId}")]
            HttpRequestData req,
            string evidenceId)
        {
            return await StreamEvidence(req, evidenceId, forceDownload: false);
        }

        // ---------------------------------------------------------------
        // 3) GET /api/evidence/download/{evidenceId}
        //    Same bytes, but with Content-Disposition: attachment.
        // ---------------------------------------------------------------
        [Function("DownloadEvidence")]
        public async Task<HttpResponseData> Download(
            [HttpTrigger(AuthorizationLevel.Anonymous, "get", Route = "evidence/download/{evidenceId}")]
            HttpRequestData req,
            string evidenceId)
        {
            return await StreamEvidence(req, evidenceId, forceDownload: true);
        }

        // ---------------------------------------------------------------
        // Shared streaming helper (handles Range: bytes=start-end)
        // ---------------------------------------------------------------
        private async Task<HttpResponseData> StreamEvidence(
            HttpRequestData req, string evidenceId, bool forceDownload)
        {
            // 1. Look up the EvidenceUploadRecord
            var record = await _mongo.Evidence
                .Find(r => r.EvidenceId == evidenceId)
                .FirstOrDefaultAsync();

            if (record == null || string.IsNullOrWhiteSpace(record.GridFsFileId))
            {
                return await Json(req, HttpStatusCode.NotFound,
                    new { error = $"No evidence found for id={evidenceId}" });
            }

            if (!ObjectId.TryParse(record.GridFsFileId, out var fileObjectId))
            {
                return await Json(req, HttpStatusCode.InternalServerError,
                    new { error = "Stored gridFsFileId is not a valid ObjectId." });
            }

            var bucket = _mongo.GridFsBucket;

            // 2. Fetch GridFS metadata to know total length + contentType
            var fileInfo = await bucket
                .Find(Builders<GridFSFileInfo>.Filter.Eq("_id", fileObjectId))
                .FirstOrDefaultAsync();

            if (fileInfo == null)
            {
                return await Json(req, HttpStatusCode.NotFound,
                    new { error = "GridFS file missing for this evidenceId." });
            }

            long totalLength = fileInfo.Length;
            string contentType = fileInfo.Metadata != null && fileInfo.Metadata.Contains("contentType")
                ? fileInfo.Metadata["contentType"].AsString
                : (record.ContentType ?? "application/octet-stream");

            // 3. Parse Range header, if any
            long start = 0;
            long end = totalLength - 1;
            bool isPartial = false;

            if (req.Headers.TryGetValues("Range", out var rangeValues))
            {
                var rangeHeader = string.Join(",", rangeValues);
                // expected form: "bytes=START-END" or "bytes=START-"
                if (rangeHeader.StartsWith("bytes=", StringComparison.OrdinalIgnoreCase))
                {
                    var spec = rangeHeader.Substring("bytes=".Length);
                    var parts = spec.Split('-');
                    if (parts.Length == 2)
                    {
                        long.TryParse(parts[0], out start);
                        if (!string.IsNullOrWhiteSpace(parts[1]))
                            long.TryParse(parts[1], out end);
                    }
                    if (start < 0) start = 0;
                    if (end >= totalLength) end = totalLength - 1;
                    if (start <= end) isPartial = true;
                }
            }

            long contentLength = end - start + 1;

            // 4. Download bytes from GridFS into memory then slice the requested range.
            //    For demo-sized clips this is fine. For very large files swap to
            //    OpenDownloadStreamAsync + Seek.
            byte[] allBytes = await bucket.DownloadAsBytesAsync(fileObjectId);
            byte[] slice;
            if (isPartial)
            {
                slice = new byte[contentLength];
                Array.Copy(allBytes, start, slice, 0, contentLength);
            }
            else
            {
                slice = allBytes;
            }

            var resp = req.CreateResponse(isPartial ? HttpStatusCode.PartialContent : HttpStatusCode.OK);
            resp.Headers.Add("Content-Type", contentType);
            resp.Headers.Add("Accept-Ranges", "bytes");
            resp.Headers.Add("Content-Length", slice.Length.ToString());

            if (isPartial)
                resp.Headers.Add("Content-Range", $"bytes {start}-{end}/{totalLength}");

            if (forceDownload)
            {
                var safeName = string.IsNullOrWhiteSpace(record.FileName)
                    ? $"evidence-{evidenceId}.bin"
                    : record.FileName;
                resp.Headers.Add("Content-Disposition", $"attachment; filename=\"{safeName}\"");
            }

            await resp.Body.WriteAsync(slice, 0, slice.Length);
            return resp;
        }

        // ---------------------------------------------------------------
        // tiny JSON helper
        // ---------------------------------------------------------------
        private static async Task<HttpResponseData> Json(HttpRequestData req, HttpStatusCode code, object payload)
        {
            var resp = req.CreateResponse(code);
            resp.Headers.Add("Content-Type", "application/json; charset=utf-8");
            var json = JsonSerializer.Serialize(payload, new JsonSerializerOptions { WriteIndented = false });
            await resp.WriteStringAsync(json, Encoding.UTF8);
            return resp;
        }
    }
}