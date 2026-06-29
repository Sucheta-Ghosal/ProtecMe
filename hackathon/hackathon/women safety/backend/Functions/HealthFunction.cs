using System;
using System.Net;
using System.Threading.Tasks;
using Microsoft.Azure.Functions.Worker;
using Microsoft.Azure.Functions.Worker.Http;
using Newtonsoft.Json;
using ProtecMe.Backend.Services;

namespace ProtecMe.Backend.Functions
{
    public class HealthFunction
    {
        private readonly MongoService _mongo;
        public HealthFunction(MongoService mongo) => _mongo = mongo;

        [Function("Health")]
        public async Task<HttpResponseData> Run(
            [HttpTrigger(AuthorizationLevel.Anonymous, "get", Route = "health")] HttpRequestData req)
        {
            var response = req.CreateResponse();
            response.Headers.Add("Content-Type", "application/json");

            string mongoStatus;
            int incidents = 0;
            try
            {
                var list = await _mongo.GetAllIncidentsAsync(1);
                incidents = list.Count;
                mongoStatus = "connected";
            }
            catch (Exception ex)
            {
                mongoStatus = "error: " + ex.Message;
            }

            response.StatusCode = HttpStatusCode.OK;
            await response.WriteStringAsync(JsonConvert.SerializeObject(new
            {
                status = "healthy",
                service = "protecme-backend",
                version = "2.0.0",
                mongo = mongoStatus,
                hasIncidents = incidents > 0,
                time = DateTime.UtcNow.ToString("O")
            }));
            return response;
        }
    }
}
