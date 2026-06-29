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
    public class RegisterUserFunction
    {
        private readonly ILogger _logger;
        private readonly MongoService _mongo;

        public RegisterUserFunction(ILoggerFactory loggerFactory, MongoService mongo)
        {
            _logger = loggerFactory.CreateLogger<RegisterUserFunction>();
            _mongo  = mongo;
        }

        [Function("RegisterUser")]
        public async Task<HttpResponseData> Run(
            [HttpTrigger(AuthorizationLevel.Anonymous, "post", Route = "users/register")] HttpRequestData req)
        {
            var response = req.CreateResponse();
            response.Headers.Add("Content-Type", "application/json");

            try
            {
                var body = await new StreamReader(req.Body).ReadToEndAsync();
                dynamic? data = JsonConvert.DeserializeObject(body);

                string userId       = data?.userId?.ToString()       ?? "";
                string phone        = data?.phone?.ToString()        ?? "";
                string identityType = data?.identityType?.ToString() ?? "AADHAAR";
                string identityNum  = data?.identityNumber?.ToString() ?? "";
                string pin          = data?.pin?.ToString()          ?? "";
                string voiceCode    = data?.voiceCode?.ToString()    ?? "Blue Lotus";

                if (string.IsNullOrWhiteSpace(userId) || string.IsNullOrWhiteSpace(pin))
                {
                    response.StatusCode = HttpStatusCode.BadRequest;
                    await response.WriteStringAsync(JsonConvert.SerializeObject(new
                    {
                        status = "error",
                        message = "userId and pin are required."
                    }));
                    return response;
                }

                if (await _mongo.UserExistsAsync(userId))
                {
                    response.StatusCode = HttpStatusCode.Conflict;
                    await response.WriteStringAsync(JsonConvert.SerializeObject(new
                    {
                        status = "error",
                        message = $"userId '{userId}' already registered."
                    }));
                    return response;
                }

                // Build guardians from request
                var guardians = new System.Collections.Generic.List<Guardian>();
                if (data?.guardians != null)
                {
                    foreach (var g in data.guardians)
                    {
                        guardians.Add(new Guardian
                        {
                            Name         = g.name?.ToString() ?? "",
                            Phone        = g.phone?.ToString() ?? "",
                            Relationship = g.relationship?.ToString() ?? "Other",
                            Priority     = g.priority != null ? (int)g.priority : 1
                        });
                    }
                }

                var salt = HashService.NewSalt();
                var user = new UserRecord
                {
                    UserId             = userId,
                    Phone              = phone,
                    IdentityType       = identityType,
                    IdentityHash       = HashService.Hash(identityNum, salt),
                    PinHash            = HashService.Hash(pin, salt),
                    SelectedVoiceCode  = voiceCode,
                    Guardians          = guardians,
                    Mode               = "NORMAL",
                    Status             = "verified"
                };

                await _mongo.AddUserAsync(user);

                _logger.LogInformation("✅ User registered | userId={UserId} guardians={Count}",
                    userId, guardians.Count);

                response.StatusCode = HttpStatusCode.OK;
                await response.WriteStringAsync(JsonConvert.SerializeObject(new
                {
                    status = "success",
                    userId,
                    guardiansCount = guardians.Count,
                    selectedVoiceCode = voiceCode,
                    message = "User registered successfully."
                }));
                return response;
            }
            catch (Exception ex)
            {
                _logger.LogError(ex, "RegisterUser failed");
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
