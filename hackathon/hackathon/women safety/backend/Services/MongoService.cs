using System;
using System.Collections.Generic;
using System.Linq;
using System.Threading.Tasks;
using MongoDB.Driver;
using MongoDB.Driver.GridFS;
using ProtecMe.Backend.Models;

namespace ProtecMe.Backend.Services
{
    public class MongoService
    {
        public IMongoCollection<UserRecord>            Users     { get; }
        public IMongoCollection<IncidentRecord>        Incidents { get; }
        public IMongoCollection<NoteRecord>            Notes     { get; }
        public IMongoCollection<EvidenceUploadRecord>  Evidence  { get; }
        public IMongoCollection<LocationPingRecord> LocationTrail { get; }
        public IMongoCollection<AccessLogRecord>       AccessLogs{ get; }
        public IGridFSBucket                           GridFsBucket { get; }
        public IMongoDatabase                          Database { get; }

        public MongoService()
        {
            var connStr = Environment.GetEnvironmentVariable("MONGO_CONNECTION_STRING")
                ?? "mongodb://localhost:27017";
            var dbName = Environment.GetEnvironmentVariable("MONGO_DB_NAME") ?? "protecme";

            var client = new MongoClient(connStr);
            Database   = client.GetDatabase(dbName);

            Users      = Database.GetCollection<UserRecord>("users");
            Incidents  = Database.GetCollection<IncidentRecord>("incidents");
            Notes      = Database.GetCollection<NoteRecord>("daily_notes");
            Evidence   = Database.GetCollection<EvidenceUploadRecord>("evidence_uploads");
            AccessLogs = Database.GetCollection<AccessLogRecord>("access_logs");
            LocationTrail = Database.GetCollection<LocationPingRecord>("location_trail");

            GridFsBucket = new GridFSBucket(Database);
            EnsureIndexes();
        }

        private void EnsureIndexes()
        {
            Users.Indexes.CreateOne(new CreateIndexModel<UserRecord>(
                Builders<UserRecord>.IndexKeys.Ascending(u => u.UserId),
                new CreateIndexOptions { Unique = true, Name = "ux_userId" }));
            Users.Indexes.CreateOne(new CreateIndexModel<UserRecord>(
                Builders<UserRecord>.IndexKeys.Ascending(u => u.Phone),
                new CreateIndexOptions { Name = "ix_phone" }));
            Incidents.Indexes.CreateOne(new CreateIndexModel<IncidentRecord>(
                Builders<IncidentRecord>.IndexKeys.Ascending(i => i.IncidentId),
                new CreateIndexOptions { Unique = true, Name = "ux_incidentId" }));
            Incidents.Indexes.CreateOne(new CreateIndexModel<IncidentRecord>(
                Builders<IncidentRecord>.IndexKeys
                    .Ascending(i => i.UserId).Descending(i => i.Timestamp),
                new CreateIndexOptions { Name = "ix_userId_timestamp" }));
            Notes.Indexes.CreateOne(new CreateIndexModel<NoteRecord>(
                Builders<NoteRecord>.IndexKeys
                    .Ascending(n => n.UserId).Descending(n => n.CreatedAt),
                new CreateIndexOptions { Name = "ix_userId_createdAt" }));
            Evidence.Indexes.CreateOne(new CreateIndexModel<EvidenceUploadRecord>(
                Builders<EvidenceUploadRecord>.IndexKeys.Ascending(e => e.IncidentId),
                new CreateIndexOptions { Name = "ix_incidentId" }));
            AccessLogs.Indexes.CreateOne(new CreateIndexModel<AccessLogRecord>(
                Builders<AccessLogRecord>.IndexKeys
                    .Ascending(a => a.Target).Descending(a => a.Timestamp),
                new CreateIndexOptions { Name = "ix_target_timestamp" }));
            LocationTrail.Indexes.CreateOne(new CreateIndexModel<LocationPingRecord>(
                Builders<LocationPingRecord>.IndexKeys
                    .Ascending(l => l.UserId).Descending(l => l.Timestamp),
                new CreateIndexOptions { Name = "ix_userId_timestamp" }));
        }

        // ===== USERS =====
        public async Task<UserRecord> AddUserAsync(UserRecord u)
        {
            u.CreatedAt = DateTime.UtcNow; u.UpdatedAt = DateTime.UtcNow;
            await Users.InsertOneAsync(u);
            return u;
        }
        public Task<UserRecord?> GetUserAsync(string userId) =>
            Users.Find(u => u.UserId == userId).FirstOrDefaultAsync()!;
        public Task<UserRecord?> GetUserByPhoneAsync(string phone) =>
            Users.Find(u => u.Phone == phone).FirstOrDefaultAsync()!;
        public async Task<bool> UserExistsAsync(string userId)
        {
            var count = await Users.CountDocumentsAsync(u => u.UserId == userId);
            return count > 0;
        }
        public Task UpdateUserModeAsync(string userId, string mode)
        {
            var update = Builders<UserRecord>.Update
                .Set(u => u.Mode, mode).Set(u => u.UpdatedAt, DateTime.UtcNow);
            return Users.UpdateOneAsync(u => u.UserId == userId, update);
        }

        // ===== INCIDENTS =====
        public async Task<IncidentRecord> AddIncidentAsync(IncidentRecord i)
        {
            i.CreatedAt = DateTime.UtcNow; i.UpdatedAt = DateTime.UtcNow;
            await Incidents.InsertOneAsync(i);
            return i;
        }
        public Task<List<IncidentRecord>> GetAllIncidentsAsync(int limit = 100) =>
            Incidents.Find(_ => true).SortByDescending(i => i.Timestamp).Limit(limit).ToListAsync();
        public Task<IncidentRecord?> GetIncidentAsync(string incidentId) =>
            Incidents.Find(i => i.IncidentId == incidentId).FirstOrDefaultAsync()!;
        public Task<List<IncidentRecord>> GetIncidentsForUserAsync(string userId, int limit = 100) =>
            Incidents.Find(i => i.UserId == userId).SortByDescending(i => i.Timestamp).Limit(limit).ToListAsync();
        public Task UpdateIncidentStatusAsync(string incidentId, string status)
        {
            var update = Builders<IncidentRecord>.Update
                .Set(i => i.Status, status)
                .Set(i => i.Cancelled, status == "CANCELLED")
                .Set(i => i.UpdatedAt, DateTime.UtcNow);
            return Incidents.UpdateOneAsync(i => i.IncidentId == incidentId, update);
        }
        public Task AttachEvidenceRefAsync(string incidentId, EvidenceRefs refs)
        {
            var update = Builders<IncidentRecord>.Update
                .Set(i => i.Evidence, refs).Set(i => i.UpdatedAt, DateTime.UtcNow);
            return Incidents.UpdateOneAsync(i => i.IncidentId == incidentId, update);
        }
        public async Task<bool> HasRecentActiveIncidentAsync(string userId, int windowSec = 60)
        {
            var cutoff = DateTime.UtcNow.AddSeconds(-windowSec);
            var count = await Incidents.CountDocumentsAsync(i =>
                i.UserId == userId && i.Status == "ACTIVE" && i.Timestamp >= cutoff);
            return count > 0;
        }

        // ===== NOTES =====
        public async Task<NoteRecord> AppendNoteAsync(NoteRecord n)
        {
            n.AppendOnly = true; n.VisibleToUserAfterSubmit = false;
            n.CreatedAt = DateTime.UtcNow;
            await Notes.InsertOneAsync(n);
            return n;
        }
        public Task<List<NoteRecord>> GetNotesForInvestigationAsync(string userId) =>
            Notes.Find(n => n.UserId == userId).SortByDescending(n => n.CreatedAt).ToListAsync();

        // ===== EVIDENCE =====
        public async Task<EvidenceUploadRecord> CreateEvidenceUploadAsync(EvidenceUploadRecord e)
        {
            e.RequestedAt = DateTime.UtcNow;
            await Evidence.InsertOneAsync(e);
            return e;
        }
        public Task MarkEvidenceCompletedAsync(string evidenceId, long sizeBytes, int durationSec)
        {
            var update = Builders<EvidenceUploadRecord>.Update
                .Set(e => e.Status, "uploaded").Set(e => e.SizeBytes, sizeBytes)
                .Set(e => e.DurationSec, durationSec).Set(e => e.CompletedAt, DateTime.UtcNow);
            return Evidence.UpdateOneAsync(e => e.EvidenceId == evidenceId, update);
        }
        public Task<List<EvidenceUploadRecord>> GetEvidenceForIncidentAsync(string incidentId) =>
            Evidence.Find(e => e.IncidentId == incidentId).ToListAsync();

        // ===== ACCESS LOGS =====
        public Task LogAccessAsync(AccessLogRecord log) =>
            AccessLogs.InsertOneAsync(log);
        public Task<List<AccessLogRecord>> GetAccessLogsForTargetAsync(string target) =>
            AccessLogs.Find(a => a.Target == target).SortByDescending(a => a.Timestamp).ToListAsync();
    
        // ===== LIVE TRACKING =====
        public Task AddLocationPingAsync(LocationPingRecord ping) =>
            LocationTrail.InsertOneAsync(ping);

        public Task<List<LocationPingRecord>> GetLocationTrailAsync(string incidentId, int limit = 5000) =>
            LocationTrail.Find(p => p.IncidentId == incidentId)
                        .SortBy(p => p.Timestamp)
                        .Limit(limit)
                        .ToListAsync();

        public Task<long> CountTrailPointsAsync(string incidentId) =>
            LocationTrail.CountDocumentsAsync(p => p.IncidentId == incidentId);

        public Task UpdateLiveTrackingAsync(string incidentId, LiveTrackingState state)
        {
            var update = Builders<IncidentRecord>.Update
                .Set(i => i.LiveTracking, state)
                .Set(i => i.UpdatedAt, DateTime.UtcNow);
            return Incidents.UpdateOneAsync(i => i.IncidentId == incidentId, update);
        }

        public Task StopLiveTrackingAsync(string incidentId)
        {
            var update = Builders<IncidentRecord>.Update
                .Set("LiveTracking.Status", "STOPPED")
                .Set(i => i.UpdatedAt, DateTime.UtcNow);
            return Incidents.UpdateOneAsync(i => i.IncidentId == incidentId, update);
        }
    
    
    }
}
