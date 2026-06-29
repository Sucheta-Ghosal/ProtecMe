using System;
using System.Collections.Generic;
using MongoDB.Bson;
using MongoDB.Bson.Serialization.Attributes;

namespace ProtecMe.Backend.Models
{
    /// <summary>
    /// Stored in MongoDB "users" collection.
    /// Schema follows README §10.1 (User Document).
    /// </summary>
    public class UserRecord
    {
        [BsonId]
        [BsonRepresentation(BsonType.ObjectId)]
        public string? _id { get; set; }

        public string UserId       { get; set; } = "";
        public string Phone        { get; set; } = "";

        // Aadhaar / PAN / Passport — only hash stored, never raw ID number
        public string IdentityType { get; set; } = "";   // AADHAAR | PAN | PASSPORT
        public string IdentityHash { get; set; } = "";   // sha256 hash of ID number

        public string PinHash      { get; set; } = "";   // sha256(salt + 4-digit PIN)

        public string SelectedVoiceCode { get; set; } = "Blue Lotus";

        public string Mode { get; set; } = "NORMAL";     // NORMAL | ACTIVE

        public bool NormalToActiveOnFiveClicksEnabled { get; set; } = false;
        public bool GpsPermissionEnabled { get; set; } = true;

        public List<Guardian> Guardians { get; set; } = new();

        public DateTime CreatedAt { get; set; } = DateTime.UtcNow;
        public DateTime UpdatedAt { get; set; } = DateTime.UtcNow;

        public string Status { get; set; } = "verified"; // verified | pending | suspended
    }

    public class Guardian
    {
        public string GuardianId   { get; set; } = Guid.NewGuid().ToString();
        public string Name         { get; set; } = "";
        public string Phone        { get; set; } = "";
        public string Relationship { get; set; } = ""; // Parent / Friend / Sibling / Other
        public int    Priority     { get; set; } = 1;  // 1 = primary
    }
}
