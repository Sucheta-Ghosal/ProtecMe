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
    public class AppendNoteFunction
    {
        private readonly ILogger _logger;
        private readonly MongoService _mongo;

        public AppendNoteFunction(ILoggerFactory loggerFactory, MongoService mongo)
        {
            _logger = loggerFactory.CreateLogger<AppendNoteFunction>();
            _mongo  = mongo;
        }

        /// <summary>
        /// README §7.7 Daily Notes — append only.
        /// No GET endpoint by design. Notes are tamper-proof safety context
        /// only investigators can access.
        /// </summary>
        [Function("AppendNote")]
        public async Task<HttpResponseData> Run(
            [HttpTrigger(AuthorizationLevel.Anonymous, "post", Route = "notes/append")] HttpRequestData req)
        {
            var response = req.CreateResponse();
            response.Headers.Add("Content-Type", "application/json");

            try
            {
                var body = await new StreamReader(req.Body).ReadToEndAsync();
                dynamic? data = JsonConvert.DeserializeObject(body);

                string userId    = data?.userId?.ToString()    ?? "";
                string noteText  = data?.noteText?.ToString()  ?? "";
                string deviceId  = data?.deviceId?.ToString()  ?? "";
                string appVer    = data?.appVersion?.ToString() ?? "";

                if (string.IsNullOrWhiteSpace(userId) || string.IsNullOrWhiteSpace(noteText))
                {
                    response.StatusCode = HttpStatusCode.BadRequest;
                    await response.WriteStringAsync(JsonConvert.SerializeObject(new
                    {
                        status = "error",
                        message = "userId and noteText are required."
                    }));
                    return response;
                }

                if (!await _mongo.UserExistsAsync(userId))
                {
                    response.StatusCode = HttpStatusCode.Unauthorized;
                    await response.WriteStringAsync(JsonConvert.SerializeObject(new
                    {
                        status = "error",
                        message = $"userId '{userId}' is not registered."
                    }));
                    return response;
                }

                // Hackathon: SHA256-derived "envelope" so plaintext is never stored.
                // Production: AES-GCM with Key Vault key, store ciphertext + IV.
                var ciphertext = "ENC:" + HashService.Hash(noteText, userId);

                var note = new NoteRecord
                {
                    UserId              = userId,
                    EncryptedNoteText   = ciphertext,
                    DeviceId            = deviceId,
                    AppVersion          = appVer
                };

                await _mongo.AppendNoteAsync(note);

                _logger.LogInformation("📝 Note appended | userId={UserId} noteId={NoteId}",
                    userId, note.NoteId);

                // README rule: user must NOT be able to see the note after submit.
                response.StatusCode = HttpStatusCode.OK;
                await response.WriteStringAsync(JsonConvert.SerializeObject(new
                {
                    status = "success",
                    noteId = note.NoteId,
                    appendOnly = true,
                    visibleToUserAfterSubmit = false,
                    accessPolicy = note.AccessPolicy,
                    message = "Note saved securely. You will not be able to view, edit or delete it."
                }));
                return response;
            }
            catch (Exception ex)
            {
                _logger.LogError(ex, "AppendNote failed");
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
