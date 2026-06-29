using System;
using MongoDB.Bson;
using MongoDB.Bson.Serialization.Attributes;

namespace ProtecMe.Backend.Models
{
    /// <summary>
    /// Evidence pointer document.
    /// - Original SAS-URL flow fields (Type/BlobUri/SasExpiresAt/...) preserved
    ///   so EvidenceUploadFunction.cs and MongoService keep working.
    /// - New GridFS field (GridFsFileId) added so EvidenceMediaFunction.cs
    ///   can stream raw audio bytes back out via /play/{id} and /download/{id}.
    /// </summary>
    public class EvidenceUploadRecord
    {
        // ---- primary key ----
        [BsonId]
        [BsonRepresentation(BsonType.String)]
        [BsonElement("evidenceId")]
        public string EvidenceId { get; set; } = ObjectId.GenerateNewId().ToString();

        // ---- relationships ----
        [BsonElement("incidentId")]
        public string? IncidentId { get; set; }

        [BsonElement("userId")]
        public string? UserId { get; set; }

        // ---- original SAS-URL upload flow (kept for EvidenceUploadFunction.cs) ----
        [BsonElement("type")]
        public string? Type { get; set; }            // e.g. "audio/webm"

        [BsonElement("blobUri")]
        public string? BlobUri { get; set; }         // mock SAS URL or blob path

        [BsonElement("sasExpiresAt")]
        public DateTime? SasExpiresAt { get; set; }

        [BsonElement("encryptionKeyRef")]
        public string? EncryptionKeyRef { get; set; }

        // ---- file metadata ----
        [BsonElement("fileName")]
        public string? FileName { get; set; }

        [BsonElement("contentType")]
        public string? ContentType { get; set; }

        [BsonElement("sizeBytes")]
        public long SizeBytes { get; set; }

        [BsonElement("durationSec")]
        public int DurationSec { get; set; }

        // ---- NEW: GridFS reference for direct-byte upload flow ----
        /// <summary>ObjectId (as string) of the file inside the GridFS "evidence" bucket.</summary>
        [BsonElement("gridFsFileId")]
        public string? GridFsFileId { get; set; }

        // ---- lifecycle ----
        [BsonElement("status")]
        public string Status { get; set; } = "requested"; // requested | uploaded | failed

        [BsonElement("requestedAt")]
        public DateTime RequestedAt { get; set; } = DateTime.UtcNow;

        [BsonElement("completedAt")]
        public DateTime? CompletedAt { get; set; }
    }
}