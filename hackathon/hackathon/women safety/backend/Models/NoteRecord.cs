using System;
using MongoDB.Bson;
using MongoDB.Bson.Serialization.Attributes;

namespace ProtecMe.Backend.Models
{
    /// <summary>
    /// Stored in MongoDB "daily_notes" collection.
    /// Schema follows README §10.3 (Daily Note Document).
    /// APPEND-ONLY. No update, no delete, no user-facing GET.
    /// Only accessible via investigator workflow.
    /// </summary>
    public class NoteRecord
    {
        [BsonId]
        [BsonRepresentation(BsonType.ObjectId)]
        public string? _id { get; set; }

        public string NoteId             { get; set; } = Guid.NewGuid().ToString();
        public string UserId             { get; set; } = "";

        /// <summary>AES-encrypted note text. Plaintext NEVER stored.</summary>
        public string EncryptedNoteText  { get; set; } = "";

        public bool AppendOnly               { get; set; } = true;
        public bool VisibleToUserAfterSubmit { get; set; } = false;

        public DateTime CreatedAt { get; set; } = DateTime.UtcNow;

        public string AccessPolicy { get; set; } = "INVESTIGATION_ONLY";

        // Optional context for investigators
        public string DeviceId   { get; set; } = "";
        public string AppVersion { get; set; } = "";
    }
}
