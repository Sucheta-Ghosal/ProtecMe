# 🛡️ ProtecMe Backend — Bruno Collection (v2, MongoDB-aware)

23 tests that exercise every endpoint in the Member 2 backend, in the
correct order. Each request saves variables the next ones rely on, so
running them top-to-bottom in Bruno's collection runner gives a full
end-to-end demo in under a minute.

## ✅ How to use

1. **Delete** your old `ProtecMe-Backend-Bruno` folder.
2. **Unzip** this one into the same place (or anywhere — Bruno opens
   collections by folder).
3. In Bruno: **Open Collection** → pick this folder.
4. Top-right env dropdown → pick **Local**.
5. Make sure backend is running: `func start` on `localhost:7071`.
6. Click **Run** (collection runner) — all 23 tests fire in sequence.

## 🔑 Environment vars (`environments/Local.bru`)

```
baseUrl  = http://localhost:7071/api
userId   = usr_demo001
phone    = +919999999999
pin      = 1234
location = 12.97,77.59
```

Change these once and every request picks them up.

## 📋 Run order & what each test proves

| # | Request | Proves |
|---|---|---|
| 00 | Register User                        | Onboarding works, user lands in MongoDB |
| 01 | Health Check                         | Service up + Mongo connected |
| 02 | Trigger SOS (Power x5)               | Validator passes, incident saved, Member 3 alerts |
| 03 | Trigger SOS (Voice Code)             | Voice trigger path works (200 or 409 if cooldown) |
| 04 | Trigger SOS (Shutdown)               | SHUTDOWN bypasses cooldown (README rule) |
| 05 | Negative — Invalid Trigger           | 400 INVALID_TRIGGER |
| 06 | Negative — Unknown User              | 401 UNKNOWN_USER (random userId blocked) |
| 07 | Get All Incidents                    | MongoDB persistence works |
| 08 | Append Daily Note                    | Append-only write; user can't view after |
| 09 | Request Evidence Upload (mock SAS)   | Metadata-only flow returns a SAS URL |
| 10 | Upload Real Audio (GridFS)           | Real bytes saved to GridFS (set the file path!) |
| 11 | Play Evidence                        | Streams audio (range support → 200 or 206) |
| 12 | Download Evidence                    | Force-download with attachment header |
| 13 | Cancel SOS (correct PIN)             | PIN-hash check passes; status → CANCELLED |
| 14 | Cancel SOS (wrong PIN)               | 401 (security check) |
| 15 | Investigator Login                   | Issues `X-Investigator-Token` |
| 16 | Investigator — User By Phone         | Phone → userId lookup |
| 17 | Investigator — Incidents For User    | All incidents for the victim |
| 18 | Investigator — Incident Detail       | Full incident + evidence array |
| 19 | Investigator — Notes                 | Append-only daily notes for investigator |
| 20 | Investigator — Download Bundle       | Sealed ZIP (incident + notes + audio + access log) |
| 21 | Investigator — Access Log Audit      | Chain of custody for this case |
| 22 | Negative — Investigator Missing Token| 401 (auth is enforced) |

## ⚠️ Important: file path for request #10

Open `10 - Upload Real Audio (multipart - GridFS).bru` and change this line
to point at any small audio file on **your** machine:

```
file: @file(C:/Users/t-desinghal/OneDrive - Microsoft/Desktop/women safety/sample.mp3)
```

If you don't have one handy, any small `.mp3` / `.m4a` / `.wav` works.
This single file gets stored in MongoDB GridFS and then played back by
request #11 and bundled by request #20.

## 🩹 Common pitfalls

| Symptom | Fix |
|---|---|
| Request #00 returns `409` | User already exists in Mongo — that's fine, tests still pass. |
| Requests #02 onwards fail with `401 UNKNOWN_USER` | Run **#00 Register User** first. |
| Request #03 returns `409 COOLDOWN_ACTIVE` | Same user just triggered — wait 60s, or run #13 to cancel #02 first. |
| Request #10 fails with `400 No 'file' part` | Your `@file(...)` path is wrong. Update it. |
| Request #11 returns 404 | Run #10 first — it saves `evidenceId` for #11. |
| Investigator requests return 401 | Run **#15 Investigator Login** first. |
| Bundle ZIP has no audio inside | You haven't uploaded via #10 yet. |

## 🎬 Demo script (45-second flow)

If a judge asks "show me the whole thing":

1. Hit **Run all** in Bruno's collection runner.
2. While it runs, open MongoDB Atlas — collections fill in real-time.
3. Open `Portal/investigator.html` in a browser.
4. Log in as `POL-001 / protecme123`.
5. Search by phone `+919999999999` → open the incident → play audio →
   download the case bundle.

That's the full ProtecMe pipeline visible end-to-end.
