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
    public class InvestigatorSearchFunction
    {
        private readonly ILogger _logger;
        private readonly MongoService _mongo;

        public InvestigatorSearchFunction(ILoggerFactory loggerFactory, MongoService mongo)
        {
            _logger = loggerFactory.CreateLogger<InvestigatorSearchFunction>();
            _mongo  = mongo;
        }

        [Function("InvestigatorUserByPhone")]
        public async Task<HttpResponseData> UserByPhone(
            [HttpTrigger(AuthorizationLevel.Anonymous, "get",
                Route = "investigator/user-by-phone/{phone}")] HttpRequestData req,
            string phone)
        {
            var response = req.CreateResponse();
            response.Headers.Add("Content-Type", "application/json");
            var (ok, badgeId, err) = InvestigatorAuth.ValidateRequest(req);
            if (!ok) return await Fail(response, HttpStatusCode.Unauthorized, err!);

            var user = await _mongo.GetUserByPhoneAsync(phone);
            if (user == null) return await Fail(response, HttpStatusCode.NotFound, "User not found.");

            await _mongo.LogAccessAsync(new AccessLogRecord
            {
                Actor = "INVESTIGATOR", ActorId = badgeId,
                Action = "SEARCH_BY_PHONE", Target = phone
            });

            response.StatusCode = HttpStatusCode.OK;
            await response.WriteStringAsync(JsonConvert.SerializeObject(new
            {
                userId = user.UserId, phone = user.Phone,
                identityType = user.IdentityType, status = user.Status,
                createdAt = user.CreatedAt, guardiansCount = user.Guardians.Count
            }));
            return response;
        }

        [Function("InvestigatorIncidentsForUser")]
        public async Task<HttpResponseData> IncidentsForUser(
            [HttpTrigger(AuthorizationLevel.Anonymous, "get",
                Route = "investigator/incidents-for-user/{userId}")] HttpRequestData req,
            string userId)
        {
            var response = req.CreateResponse();
            response.Headers.Add("Content-Type", "application/json");
            var (ok, badgeId, err) = InvestigatorAuth.ValidateRequest(req);
            if (!ok) return await Fail(response, HttpStatusCode.Unauthorized, err!);

            var list = await _mongo.GetIncidentsForUserAsync(userId);
            await _mongo.LogAccessAsync(new AccessLogRecord
            {
                Actor = "INVESTIGATOR", ActorId = badgeId,
                Action = "LIST_INCIDENTS_FOR_USER", Target = userId
            });

            response.StatusCode = HttpStatusCode.OK;
            await response.WriteStringAsync(JsonConvert.SerializeObject(new
            {
                userId, count = list.Count, incidents = list
            }));
            return response;
        }

        private static async Task<HttpResponseData> Fail(HttpResponseData r, HttpStatusCode code, string msg)
        {
            r.StatusCode = code;
            await r.WriteStringAsync(JsonConvert.SerializeObject(new { status = "error", message = msg }));
            return r;
        }
    }
}
