using System;
using MongoDB.Bson;
using MongoDB.Bson.Serialization.Attributes;

namespace ProtecMe.Backend.Models
{
    public class AccessLogRecord
    {
        [BsonId]
        [BsonRepresentation(BsonType.ObjectId)]
        public string? _id { get; set; }

        public string LogId        { get; set; } = Guid.NewGuid().ToString();
        public string Actor        { get; set; } = "INVESTIGATOR";
        public string ActorId      { get; set; } = "";
        public string Action       { get; set; } = "";
        public string Target       { get; set; } = "";
        public string IpAddress    { get; set; } = "";
        public string UserAgent    { get; set; } = "";
        public DateTime Timestamp  { get; set; } = DateTime.UtcNow;
        public string? Notes       { get; set; }
    }
}
