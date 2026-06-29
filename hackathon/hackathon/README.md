# 🛡️ ProtecMe — Women Safety Platform

ProtecMe is an end-to-end personal-safety platform that lets a user silently trigger an
SOS, stream live location and audio evidence, and gives authorised investigators a secure,
audited way to review what happened. It is built as three cooperating services plus a
native Android app:

| Component | Tech | Role |
|---|---|---|
| **Android app** | Kotlin + Jetpack Compose | On-device SOS detection, evidence capture, live tracking |
| **Backend** | .NET 10 Isolated Azure Functions + MongoDB Atlas | Core API, data store, investigator portal |
| **Alert Service** | .NET 10 Minimal API | Fans out SMS + nearby-user notifications |
| **Bruno collection** | Bruno | Ready-made API tests for the whole flow |

---

## 📁 Repository layout

```
hackathon/
├── android/                       # Native Android app (Kotlin, Jetpack Compose)
│   └── app/src/main/java/com/protecme/app/
│       ├── ui/                    # Onboarding, dashboard, simulator, components, theme
│       ├── service/               # Foreground services (SOS, voice, location, evidence)
│       ├── state/                 # AppViewModel — single source of truth
│       ├── data/                  # ProtecMeApi HTTP client
│       └── model/                 # Data models
└── women safety/
    ├── backend/                   # Azure Functions API + MongoDB Atlas
    ├── alert_service/             # SMS + nearby-user alert microservice
    └── ProtecMe-Backend-Bruno/    # API test collection
```

---

## ✨ Features

### 1. Silent SOS triggers (Android)
Multiple discreet ways to raise an alarm without unlocking the phone or opening the app:

- **Power-button SOS** — a foreground service (`PowerButtonService`) counts rapid screen
  on/off toggles (the only signal Android exposes for power presses). **5 presses in Normal
  mode**, **3 presses in Active mode** fire an SOS.
- **Voice-code SOS** — an offline **Vosk** speech recognizer (`VoiceCodeDetector`) listens
  for the user's chosen safe phrase (e.g. *"Blue Lotus"*) and triggers silently. No API key,
  no cloud, works offline.
- **Resilience triggers** — `SHUTDOWN` (phone switched off / low battery) and
  `SIM_DEACTIVATION` (SIM removed) bypass the normal cooldown so an attacker can't suppress
  the alarm by turning off the phone or pulling the SIM.
- **Manual trigger** — from the in-app dashboard / simulator.

### 2. Normal vs Active mode
- **Normal mode** — everyday state, higher trigger threshold (5 presses).
- **Active mode** — heightened alert (3 presses) and starts continuous mic-based voice
  listening. Mode is persisted and read by background services.

### 3. Live location tracking
- On a confirmed SOS, `LocationTrackingService` streams **high-accuracy GPS pings every
  15 seconds** to `POST /api/location/ping`.
- The loop self-terminates when the backend signals the incident is resolved
  (`HTTP 410` or `"continue": false`), so tracking stops automatically on cancel/resolve.
- Gated on the user's GPS permission toggle.

### 4. Audio evidence capture
- A single 16 kHz mic capture is fanned out to **both** voice-code detection **and**
  fixed-length WAV evidence chunks — so the app records evidence and listens for the safe
  phrase at the same time without fighting over the microphone.
- Chunks are uploaded as `multipart/form-data` to `POST /api/evidence/upload` and stored in
  **MongoDB GridFS**, tagged to the active incident so investigators can retrieve them.

### 5. Cancel with PIN
- A live SOS shows a countdown and can be cancelled by entering the correct PIN.
- The PIN is validated server-side against a salted+peppered SHA-256 hash — a wrong PIN is
  rejected, preventing an attacker from cancelling the alarm.

### 6. Onboarding & identity
- Guided onboarding: identity type (Aadhaar / PAN / Passport), phone, **guardians** with
  name/phone/relationship/priority, a **safe voice code**, a cancel **PIN**, and a
  **face-scan** step (`FaceScanCamera`).
- Per-feature permission toggles (GPS, microphone, camera, SMS, background).
- Identity numbers and PINs are **never stored in plaintext** — only salted hashes.

### 7. Append-only daily safety notes
- Users can append private safety notes (`POST /api/notes/append`).
- Notes are **write-only by design** — there is intentionally no GET endpoint; the user
  cannot view, edit, or delete them after submitting. Only authorised investigators can
  access them through the audited investigator workflow.

### 8. Auto-restart protection
- `BootReceiver` re-arms background protection after a device reboot so coverage survives
  restarts.

### 9. Backend API (Azure Functions + MongoDB Atlas)
Core endpoints (route prefix `api`):

| Method | Route | Purpose |
|---|---|---|
| GET  | `/api/health` | Service + MongoDB status |
| POST | `/api/users/register` | Onboard user + guardians + voice code |
| POST | `/api/sos/trigger` | Validate → store incident → alert |
| POST | `/api/sos/cancel` | Cancel SOS (PIN-checked) |
| POST | `/api/location/ping` | Live location updates during an incident |
| POST | `/api/notes/append` | Append-only daily note |
| POST | `/api/evidence/upload` | Upload audio evidence to GridFS |
| GET  | `/api/evidence/...` | Stream / download evidence media |
| GET  | `/api/incidents` | Incident audit list |

**Validation layer** (`TriggerValidator`): allow-lists trigger types and reasons, enforces
`lat,lng` format and bounds, requires a registered user, and applies a **60-second cooldown**
to prevent duplicate incident spam (skipped for resilience triggers).

**Data model** (MongoDB collections, auto-created with indexes):
`users`, `incidents`, `daily_notes`, `evidence_uploads`, `location_pings`, plus an
`access_log` audit trail.

### 10. Investigator portal (secure & audited)
A separate authenticated workflow for authorised investigators:

- **Login / auth** — badge-based token validated by `InvestigatorAuth`; unauthenticated
  requests are rejected with `401`.
- **Search user by phone** — `GET /api/investigator/user-by-phone/{phone}`
- **Incidents for a user** — `GET /api/investigator/incidents-for-user/{userId}`
- **Incident detail, notes, evidence playback/download, location trail**
- **Access-log audit** — every investigator action (search, view, download) is recorded to
  the `access_log` collection, so access is fully traceable.

### 11. Alert Service (SMS + nearby users)
Called by the backend on every SOS (`POST /api/alert/send`):

- Sends SMS to the user's **guardian** and **police** (mock by default, or real **Azure
  Communication Services** when configured).
- Finds and notifies **nearby ProtecMe users** to crowd-source immediate help.
- Returns a Google Maps link and a count of everyone notified.
- camelCase JSON contract locked with the backend so the shape is stable.

### 12. Security highlights
- PINs & identity numbers stored only as **SHA-256(value + salt + pepper)**.
- Evidence bytes live in GridFS; references are short-lived.
- **No read endpoint** for user notes — enforced at the API layer.
- Investigator endpoints require auth and write to an immutable audit log.
- Resilience triggers ensure the alarm can't be silenced by powering off or removing the SIM.

---

## 🚀 Getting started

### Backend (Azure Functions)
```bash
cd "women safety/backend"
# set MONGO_CONNECTION_STRING in local.settings.json
dotnet restore
dotnet build
func start            # → http://localhost:7071
```

### Alert Service
```bash
cd "women safety/alert_service"
dotnet restore
dotnet run            # → http://localhost:5000
```

### Android app
- Open the `android/` folder in **Android Studio** and run on an emulator or device
  (minSdk 26, target/compileSdk 34).
- Default backend URL is `http://10.0.2.2:7071/api` (the emulator alias for host
  `localhost`); it can be changed at runtime from the app.

### API testing
- Open the `women safety/ProtecMe-Backend-Bruno/` collection in **Bruno** to run the full
  register → trigger → evidence → cancel → investigator flow.

---

## 🔐 Required Android permissions
Location (fine/coarse), microphone, camera, foreground service (special-use, microphone,
location), notifications, full-screen intent, vibrate, boot-completed, and battery
optimization exemption — all declared in `AndroidManifest.xml`.

---

> ⚠️ Hackathon project: some settings (open MongoDB network access, mock SMS, cleartext
> traffic for the local emulator) are intentionally permissive for demo purposes and should
> be hardened before any production use.
