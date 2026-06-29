using System.Net;
using System.Threading.Tasks;
using Microsoft.Azure.Functions.Worker;
using Microsoft.Azure.Functions.Worker.Http;
using Newtonsoft.Json;
using ProtecMe.Backend.Services;

namespace ProtecMe.Backend.Functions
{
    public class GetIncidentsFunction
    {
        private readonly MongoService _mongo;
        public GetIncidentsFunction(MongoService mongo) => _mongo = mongo;

        [Function("GetIncidents")]
        public async Task<HttpResponseData> Run(
            [HttpTrigger(AuthorizationLevel.Anonymous, "get", Route = "incidents")] HttpRequestData req)
        {
            var response = req.CreateResponse();
            response.Headers.Add("Content-Type", "application/json");
            response.StatusCode = HttpStatusCode.OK;

            var list = await _mongo.GetAllIncidentsAsync(100);

            await response.WriteStringAsync(JsonConvert.SerializeObject(new
            {
                count = list.Count,
                incidents = list
            }));
            return response;
        }
    }
}
