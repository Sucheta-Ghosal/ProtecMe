using System;
using MongoDB.Bson;
using MongoDB.Bson.Serialization.Attributes;

namespace ProtecMe.Backend.Models
{
    /// <summary>
    /// Stored in MongoDB "location_trail" collection.
    /// One document per GPS ping during an ACTIVE incident.
    /// Together they form the path the victim walked during the emergency.
    /// </summary>
    public class LocationPingRecord
    {
        [BsonId]
        [BsonRepresentation(BsonType.ObjectId)]
        public string? _id { get; set; }

        public string PingId      { get; set; } = Guid.NewGuid().ToString();
        public string IncidentId  { get; set; } = "";
        public string UserId      { get; set; } = "";

        public double Latitude       { get; set; }
        public double Longitude      { get; set; }
        public double AccuracyMeters { get; set; }
        public double SpeedKmh       { get; set; }

        public int  BatteryPercent { get; set; }
        public bool IsCharging     { get; set; }

        /// <summary>GPS | NETWORK | FUSED | LAST_KNOWN</summary>
        public string Source { get; set; } = "GPS";

        public DateTime Timestamp { get; set; } = DateTime.UtcNow;
    }
}
