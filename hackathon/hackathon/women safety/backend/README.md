# 🛡️ ProtecMe Member 2 — MongoDB Atlas Integration

Replaces the in-memory `IncidentStore` with **MongoDB Atlas** and adds full
README-aligned schemas for users, incidents, daily notes, and evidence uploads.

## 🗂️ Collections (auto-created on first insert)

| Collection | Purpose | Key fields |
|---|---|---|
| `users` | Registered ProtecMe users + guardians + voice code | `userId`, `phone`, `identityType`, `identityHash`, `pinHash`, `selectedVoiceCode`, `guardians[]`, `mode` |
| `incidents` | Every SOS trigger — main investigation record | `incidentId`, `userId`, `mode`, `triggerType`, `reason`, `location`, `notifiedTo`, `evidence`, `status` |
| `daily_notes` | Append-only safety notes (README §7.7) | `noteId`, `userId`, `encryptedNoteText`, `appendOnly=true`, `visibleToUserAfterSubmit=false` |
| `evidence_uploads` | Tracks audio/video/location-trail uploads | `evidenceId`, `incidentId`, `type`, `blobUri`, `sizeBytes`, `durationSec`, `sasExpiresAt` |

## 🧪 Indexes created automatically

- `users.userId` — unique
- `incidents.incidentId` — unique
- `incidents.{userId, timestamp DESC}` — for cooldown lookups
- `daily_notes.{userId, createdAt DESC}` — investigator timeline
- `evidence_uploads.incidentId` — fetch evidence per incident

## 📦 Files in this zip

```
Models/
  UserRecord.cs              # README §10.1
  IncidentRecord.cs          # README §10.2 (with LocationData, NotifiedParties, EvidenceRefs)
  NoteRecord.cs              # README §10.3 (append-only)
  EvidenceUploadRecord.cs    # NEW — tracks each audio/video upload

Services/
  MongoService.cs            # Single DB access layer (all 4 collections)
  HashService.cs             # SHA256 + salt + pepper for PIN/identity hashing
  TriggerValidator.cs        # Layer 3 validation (now async, queries Mongo)

Functions/
  RegisterUserFunction.cs    # POST /api/users/register
  TriggerSosFunction.cs      # POST /api/sos/trigger     (Mongo-backed)
  CancelSosFunction.cs       # POST /api/sos/cancel      (PIN checked against userPinHash)
  GetIncidentsFunction.cs    # GET  /api/incidents       (from Mongo)
  AppendNoteFunction.cs      # POST /api/notes/append    (append-only, no GET by design)
  EvidenceUploadFunction.cs  # POST /api/evidence/request-upload + /api/evidence/complete
  HealthFunction.cs          # GET  /api/health          (reports Mongo status)

Program.cs                   # DI: HttpClient + MongoService singleton
ProtecMe.Backend.csproj      # .NET 10 isolated, MongoDB.Driver 3.0.0
host.json
local.settings.json          # Has MONGO_CONNECTION_STRING placeholder
```

## 🚀 Setup

### 1. MongoDB Atlas (one-time)

In the Atlas web UI:

1. **Database Access** → add user `avisinghal` with a password.
2. **Network Access** → add IP `0.0.0.0/0` (hackathon only — restrict in prod).
3. **Connect → Drivers (C#)** → copy connection string.

### 2. Configure backend

Open `local.settings.json` and replace `<PASSWORD>` with your real Atlas password:

```json
"MONGO_CONNECTION_STRING": "mongodb+srv://avisinghal:YOUR_PASSWORD@cluster0.xxu7h.mongodb.net/?retryWrites=true&w=majority&appName=Cluster0"
```

> Never commit `local.settings.json` with the real password.

### 3. Build + run

```bash
cd member2-backend
dotnet restore
dotnet build
func start
```

You should see all 8 endpoints in the startup banner.

### 4. Verify in Atlas

After the first insert (e.g. registering a user), Atlas dashboard will show:
- Database `protecme` auto-created
- Collections: `users`, `incidents`, `daily_notes`, `evidence_uploads` (created on first use)
- Indexes created automatically by `EnsureIndexes()`

## 🔌 Endpoint quick reference

| Method | Route | Purpose |
|---|---|---|
| GET  | `/api/health`                      | Service + Mongo status (UI dot) |
| POST | `/api/users/register`              | Onboard new user with guardians + voice code |
| GET  | `/api/incidents`                   | Investigator audit list |
| POST | `/api/sos/trigger`                 | Main SOS endpoint (validates → stores → alerts) |
| POST | `/api/sos/cancel`                  | Cancel SOS (PIN checked against userPinHash) |
| POST | `/api/notes/append`                | Append-only daily note (no GET endpoint) |
| POST | `/api/evidence/request-upload`     | Get SAS URL + evidenceId for audio/video |
| POST | `/api/evidence/complete`           | Mark upload done; attach refs to incident |

## 🧪 End-to-end test flow (Bruno)

```
1) POST /api/users/register
   { "userId":"123", "phone":"+91...", "identityType":"AADHAAR",
     "identityNumber":"1234-5678-9012", "pin":"1234",
     "voiceCode":"Blue Lotus",
     "guardians":[{"name":"Mom","phone":"+91...","relationship":"Parent","priority":1}] }

2) POST /api/sos/trigger
   { "userId":"123", "triggerType":"POWER_5", "location":"12.97,77.59" }
   → 200, incidentId returned, document appears in `incidents`

3) POST /api/evidence/request-upload
   { "incidentId":"INC-...", "userId":"123", "type":"audio" }
   → 200, evidenceId + uploadUrl returned, doc appears in `evidence_uploads`

4) POST /api/evidence/complete
   { "evidenceId":"...", "incidentId":"INC-...", "sizeBytes":204800, "durationSec":12 }
   → 200, incident.Evidence refs updated

5) POST /api/notes/append
   { "userId":"123", "noteText":"Feeling unsafe near X" }
   → 200, returns noteId, server confirms "you cannot view, edit or delete"

6) POST /api/sos/cancel
   { "incidentId":"INC-...", "pin":"1234" }
   → 200, incident.status = "CANCELLED"

7) GET /api/incidents
   → list shows status=CANCELLED, Evidence.AudioBlobUri populated
```

## 🔐 Security notes (for judges)

- **PINs**: never stored plain — SHA256(`pin + salt + pepper`). Production: PBKDF2/Argon2.
- **Identity numbers** (Aadhaar/PAN/Passport): same hashing rule. Raw number never stored.
- **Daily notes**: `encryptedNoteText` field uses an envelope hash today; production
  swap to AES-GCM with an Azure Key Vault key.
- **Evidence**: blob URIs only; actual bytes live in Azure Blob Storage with
  short-lived (15 min) SAS tokens.
- **No GET on notes**: enforced at the API layer — there's literally no
  endpoint that returns user-facing notes. Investigators use a separate
  authenticated workflow (future).

## ⚠️ Common pitfalls

| Symptom | Fix |
|---|---|
| `Authentication failed` from Mongo | Wrong password in `local.settings.json`, or Atlas user not created |
| `Timeout connecting to server` | Atlas Network Access doesn't allow your IP — add `0.0.0.0/0` |
| `Worker runtime cannot be 'None'` | `local.settings.json` missing or wrong location |
| All endpoints return 500 | Run `dotnet restore` again after copying files |
