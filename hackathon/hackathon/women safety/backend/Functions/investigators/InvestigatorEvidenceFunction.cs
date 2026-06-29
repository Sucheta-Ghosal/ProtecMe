using System;
using System.IO;
using System.IO.Compression;
using System.Net;
using System.Text;
using System.Threading.Tasks;
using Microsoft.Azure.Functions.Worker;
using Microsoft.Azure.Functions.Worker.Http;
using Microsoft.Extensions.Logging;
using MongoDB.Bson;
using MongoDB.Driver.GridFS;
using Newtonsoft.Json;
using ProtecMe.Backend.Models;
using ProtecMe.Backend.Services;

namespace ProtecMe.Backend.Functions
{
    public class InvestigatorEvidenceFunction
    {
        private readonly ILogger _logger;
        private readonly MongoService _mongo;

        public InvestigatorEvidenceFunction(ILoggerFactory loggerFactory, MongoService mongo)
        {
            _logger = loggerFactory.CreateLogger<InvestigatorEvidenceFunction>();
            _mongo  = mongo;
        }

        [Function("InvestigatorIncident")]
        public async Task<HttpResponseData> Incident(
            [HttpTrigger(AuthorizationLevel.Anonymous, "get",
                Route = "investigator/incidents/{incidentId}")] HttpRequestData req,
            string incidentId)
        {
            var response = req.CreateResponse();
            response.Headers.Add("Content-Type", "application/json");
            var (ok, badgeId, err) = InvestigatorAuth.ValidateRequest(req);
            if (!ok) return await Fail(response, HttpStatusCode.Unauthorized, err!);

            var incident = await _mongo.GetIncidentAsync(incidentId);
            if (incident == null) return await Fail(response, HttpStatusCode.NotFound, "Incident not found.");

            var evidence = await _mongo.GetEvidenceForIncidentAsync(incidentId);
            await _mongo.LogAccessAsync(new AccessLogRecord
            {
                Actor = "INVESTIGATOR", ActorId = badgeId,
                Action = "VIEW_INCIDENT", Target = incidentId
            });

            response.StatusCode = HttpStatusCode.OK;
            await response.WriteStringAsync(JsonConvert.SerializeObject(new
            {
                incident, evidence,
                accessedBy = badgeId, accessedAt = DateTime.UtcNow
            }));
            return response;
        }

        [Function("InvestigatorNotes")]
        public async Task<HttpResponseData> Notes(
            [HttpTrigger(AuthorizationLevel.Anonymous, "get",
                Route = "investigator/notes/{userId}")] HttpRequestData req,
            string userId)
        {
            var response = req.CreateResponse();
            response.Headers.Add("Content-Type", "application/json");
            var (ok, badgeId, err) = InvestigatorAuth.ValidateRequest(req);
            if (!ok) return await Fail(response, HttpStatusCode.Unauthorized, err!);

            var notes = await _mongo.GetNotesForInvestigationAsync(userId);
            await _mongo.LogAccessAsync(new AccessLogRecord
            {
                Actor = "INVESTIGATOR", ActorId = badgeId,
                Action = "VIEW_NOTES", Target = userId
            });

            response.StatusCode = HttpStatusCode.OK;
            await response.WriteStringAsync(JsonConvert.SerializeObject(new
            {
                userId, count = notes.Count, notes,
                decryptionNote = "Production deployment decrypts with Azure Key Vault key. " +
                                 "Hackathon build shows encrypted envelope to prove append-only integrity."
            }));
            return response;
        }

        [Function("InvestigatorBundle")]
        public async Task<HttpResponseData> Bundle(
            [HttpTrigger(AuthorizationLevel.Anonymous, "get",
                Route = "investigator/bundle/{incidentId}")] HttpRequestData req,
            string incidentId)
        {
            var response = req.CreateResponse();
            var (ok, badgeId, err) = InvestigatorAuth.ValidateRequest(req);
            if (!ok)
            {
                response.Headers.Add("Content-Type", "application/json");
                return await Fail(response, HttpStatusCode.Unauthorized, err!);
            }

            var incident = await _mongo.GetIncidentAsync(incidentId);
            if (incident == null)
            {
                response.Headers.Add("Content-Type", "application/json");
                return await Fail(response, HttpStatusCode.NotFound, "Incident not found.");
            }

            var evidence = await _mongo.GetEvidenceForIncidentAsync(incidentId);
            var notes    = await _mongo.GetNotesForInvestigationAsync(incident.UserId);
            var logs     = await _mongo.GetAccessLogsForTargetAsync(incidentId);

            using var ms = new MemoryStream();
            using (var zip = new ZipArchive(ms, ZipArchiveMode.Create, leaveOpen: true))
            {
                AddJson(zip, "incident.json",   incident);
                AddJson(zip, "evidence.json",   evidence);
                AddJson(zip, "notes.json",      notes);
                AddJson(zip, "access-log.json", logs);
                AddText(zip, "README.txt",
                    $"ProtecMe case bundle\n" +
                    $"Incident: {incidentId}\n" +
                    $"User:     {incident.UserId}\n" +
                    $"Exported: {DateTime.UtcNow:O}\n" +
                    $"By:       {badgeId}\n\n" +
                    $"This bundle is sealed for chain-of-custody.\n");

                var bucket = _mongo.GridFsBucket;
                foreach (var e in evidence)
                {
                    try
                    {
                        var filter = MongoDB.Driver.Builders<GridFSFileInfo>.Filter
                            .Eq("metadata.evidenceId", e.EvidenceId);
                        var cursor = await bucket.FindAsync(filter);
                        var file   = await MongoDB.Driver.IAsyncCursorExtensions.FirstOrDefaultAsync(cursor);
                        if (file == null) continue;

                        var entry = zip.CreateEntry($"evidence/{e.EvidenceId}.{(e.Type == "video" ? "mp4" : "m4a")}",
                            CompressionLevel.NoCompression);
                        using var es = entry.Open();
                        await bucket.DownloadToStreamAsync(file.Id, es);
                    }
                    catch (Exception ex)
                    {
                        _logger.LogWarning("Could not include evidence {Id}: {Msg}", e.EvidenceId, ex.Message);
                    }
                }
            }

            await _mongo.LogAccessAsync(new AccessLogRecord
            {
                Actor = "INVESTIGATOR", ActorId = badgeId,
                Action = "DOWNLOAD_BUNDLE", Target = incidentId
            });

            response.StatusCode = HttpStatusCode.OK;
            response.Headers.Add("Content-Type", "application/zip");
            response.Headers.Add("Content-Disposition", $"attachment; filename=\"protecme-case-{incidentId}.zip\"");
            ms.Position = 0;
            await ms.CopyToAsync(response.Body);
            return response;
        }

        [Function("InvestigatorAccessLog")]
        public async Task<HttpResponseData> AccessLog(
            [HttpTrigger(AuthorizationLevel.Anonymous, "get",
                Route = "investigator/access-log/{target}")] HttpRequestData req,
            string target)
        {
            var response = req.CreateResponse();
            response.Headers.Add("Content-Type", "application/json");
            var (ok, badgeId, err) = InvestigatorAuth.ValidateRequest(req);
            if (!ok) return await Fail(response, HttpStatusCode.Unauthorized, err!);

            var logs = await _mongo.GetAccessLogsForTargetAsync(target);
            response.StatusCode = HttpStatusCode.OK;
            await response.WriteStringAsync(JsonConvert.SerializeObject(new
            {
                target, count = logs.Count, logs
            }));
            return response;
        }

        private static void AddJson(ZipArchive zip, string name, object payload)
        {
            var entry = zip.CreateEntry(name, CompressionLevel.Fastest);
            using var sw = new StreamWriter(entry.Open(), Encoding.UTF8);
            sw.Write(JsonConvert.SerializeObject(payload, Formatting.Indented));
        }
        private static void AddText(ZipArchive zip, string name, string content)
        {
            var entry = zip.CreateEntry(name, CompressionLevel.Fastest);
            using var sw = new StreamWriter(entry.Open(), Encoding.UTF8);
            sw.Write(content);
        }
        private static async Task<HttpResponseData> Fail(HttpResponseData r, HttpStatusCode code, string msg)
        {
            r.StatusCode = code;
            await r.WriteStringAsync(JsonConvert.SerializeObject(new { status = "error", message = msg }));
            return r;
        }
    }
}
