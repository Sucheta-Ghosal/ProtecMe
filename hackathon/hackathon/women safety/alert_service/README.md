# 🛡️ ProtecMe — Member 3: Alert Service (C# / .NET 10)

C# rewrite of the Node.js alert service. Same contract, same port (5000),
so Member 2's `ALERT_SERVICE_URL` works without any change.

## ▶️ Run

```bash
cd member3-alert-service-csharp
dotnet restore
dotnet run
```

Service comes up on **http://localhost:5000**.

## 🔌 Endpoints

| Method | Route                | Purpose                                 |
|--------|----------------------|-----------------------------------------|
| GET    | `/`                  | Plain-text health                       |
| GET    | `/api/health`        | JSON health (for Member 4 UI dot)       |
| POST   | `/api/alert/send`    | Main alert — called by Member 2 backend |
| POST   | `/api/alert/direct`  | Direct trigger for UI demos             |

### Contract (locked with Member 2)

```
POST /api/alert/send
Body: { "incidentId": "INC-123", "userId": "123", "location": "12.97,77.59" }

200 OK:
{
  "incidentId":    "INC-123",
  "sms":           { "guardian": "sent", "police": "sent" },
  "nearbyUsers":   [ { "id":"u-101","name":"Aarti S.","distanceM":87 }, ... ],
  "notifiedCount": 4,
  "message":       "Guardian + police alerted, nearby users notified.",
  "mapsLink":      "https://maps.google.com/?q=12.97,77.59",
  "time":          "2026-06-24T..."
}
```

JSON keys are forced to **camelCase** so the shape matches the Node version
exactly — Member 2's existing parsing keeps working.

## ✅ Quick test (without Member 2)

```bash
curl -X POST http://localhost:5000/api/alert/send ^
  -H "Content-Type: application/json" ^
  -d "{\"incidentId\":\"INC-TEST\",\"userId\":\"123\",\"location\":\"12.97,77.59\"}"
```

## ✅ Test with Member 2 backend

1. `dotnet run` here                    → http://localhost:5000
2. `func start` in member2-backend       → http://localhost:7071
3. Bruno → `1 - Trigger SOS (Power x5)` → response now shows
   `notifiedCount: 4` and `"Guardian + police alerted, nearby users notified."`
   (no more fallback block).

## 🔁 Optional — real SMS via Azure Communication Services

In `Services/SmsService.cs`:
1. Set `USE_REAL_SMS = true`
2. `dotnet add package Azure.Communication.Sms`
3. Uncomment the ACS block
4. Set env vars before `dotnet run`:
   ```
   set ACS_CONNECTION_STRING=endpoint=https://<acs>.communication.azure.com/;accesskey=...
   set ACS_FROM_NUMBER=+1XXXXXXXXXX
   set GUARDIAN_NUMBER=+91XXXXXXXXXX
   set POLICE_NUMBER=+91XXXXXXXXXX
   ```

## 🗂️ File structure

```
member3-alert-service-csharp/
├── ProtecMe.AlertService.csproj
├── Program.cs                     # minimal API, endpoints, banner
├── Models/
│   ├── AlertRequest.cs
│   └── AlertResponse.cs           # SmsResult, NearbyUser
├── Services/
│   ├── SmsService.cs              # mock or ACS
│   └── NearbyUsersService.cs      # mock geo finder
├── appsettings.json
└── README.md
```

## 🩹 Common issues

| Symptom | Fix |
|---|---|
| `error NETSDK1045: .NET 10 not installed` | Install .NET 10 SDK from https://dotnet.microsoft.com/download |
| `Failed to bind to address http://localhost:5000` | Port in use. Edit `UseUrls("http://localhost:5001")` in `Program.cs` **and** update `ALERT_SERVICE_URL` in Member 2's `TriggerSosFunction.cs`. |
| Bruno still says `"Fallback alert (Member 3 offline)"` | This service isn't running. Keep the `dotnet run` terminal open. |
