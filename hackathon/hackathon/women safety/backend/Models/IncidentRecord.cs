using System;
using System.Collections.Generic;
using MongoDB.Bson;
using MongoDB.Bson.Serialization.Attributes;

namespace ProtecMe.Backend.Models
{
    /// <summary>
    /// Stored in MongoDB "incidents" collection.
    /// Schema follows README §10.2 (Incident Document).
    /// This is the main investigation record.
    /// </summary>
    public class IncidentRecord
    {
        [BsonId]
        [BsonRepresentation(BsonType.ObjectId)]
        public string? _id { get; set; }

        public string IncidentId  { get; set; } = "";   // INC-XXXXXXXX
        public string UserId      { get; set; } = "";

        public string Mode        { get; set; } = "NORMAL";  // NORMAL | ACTIVE

        // POWER_5 / POWER_3 / VOICE_CODE / SHUTDOWN / SIM_DEACTIVATION / MANUAL
        public string TriggerType { get; set; } = "";

        // USER_TRIGGERED / LOW_BATTERY / SWITCHED_OFF_WITH_BATTERY / SIM_REMOVED
        public string Reason      { get; set; } = "USER_TRIGGERED";

        public int  TimerSeconds  { get; set; } = 10;
        public bool Cancelled     { get; set; } = false;

        public LocationData Location      { get; set; } = new();
        public NotifiedParties NotifiedTo { get; set; } = new();
        public EvidenceRefs Evidence      { get; set; } = new();

        // ACTIVE | CANCELLED | RESOLVED | FALSE_ALARM
        public string Status { get; set; } = "ACTIVE";

        public DateTime Timestamp { get; set; } = DateTime.UtcNow;
        public DateTime CreatedAt { get; set; } = DateTime.UtcNow;
        public DateTime UpdatedAt { get; set; } = DateTime.UtcNow;

        [BsonElement("evidenceId")]
        public string? EvidenceId { get; set; }

        [BsonElement("evidenceGridFsFileId")]
        public string? EvidenceGridFsFileId { get; set; }
        public LiveTrackingState LiveTracking { get; set; } = new();
    }

    public class LocationData
    {
        public double Latitude       { get; set; }
        public double Longitude      { get; set; }
        public double AccuracyMeters { get; set; } = 10;
        public string Raw            { get; set; } = "0,0"; // "lat,lng" as received
    }

    public class NotifiedParties
    {
        public List<string> Guardians   { get; set; } = new(); // guardian IDs
        public bool Police              { get; set; } = true;
        public List<string> NearbyUsers { get; set; } = new(); // nearby user IDs
        public int  NotifiedCount       { get; set; }
    }

    public class EvidenceRefs
    {
        // For hackathon these are mock blob URIs.
        // In production they point to Azure Blob Storage with short-lived SAS tokens.
        public string AudioBlobUri      { get; set; } = "";
        public string VideoBlobUri      { get; set; } = "";
        public string LocationTrailRef  { get; set; } = "";

        public long AudioSizeBytes      { get; set; }
        public long VideoSizeBytes      { get; set; }
        public int  DurationSeconds     { get; set; }

        public string EncryptionKeyRef  { get; set; } = ""; // ref to Key Vault key
        public string CapturedDevice    { get; set; } = "";
        public DateTime CapturedAt      { get; set; } = DateTime.UtcNow;
    }

    public class LiveTrackingState
    {
        /// <summary>LIVE | STOPPED | LOST</summary>
        public string Status { get; set; } = "STOPPED";

        public double  LastLatitude   { get; set; }
        public double  LastLongitude  { get; set; }
        public double  LastAccuracyM  { get; set; }
        public int     LastBatteryPct { get; set; }
        public bool    LastIsCharging { get; set; }

        public DateTime? FirstPingAt  { get; set; }
        public DateTime? LastPingAt   { get; set; }

        public int PingCount          { get; set; }
        public double DistanceMeters  { get; set; }
    }
}