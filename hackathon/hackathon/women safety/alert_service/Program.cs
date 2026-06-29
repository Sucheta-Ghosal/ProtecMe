using ProtecMe.AlertService.Models;
using ProtecMe.AlertService.Services;

var builder = WebApplication.CreateBuilder(args);

// Run on http://localhost:5000 to match Member 2's ALERT_SERVICE_URL
builder.WebHost.UseUrls("http://localhost:5000");

// Services
builder.Services.AddSingleton<ISmsService, SmsService>();
builder.Services.AddSingleton<INearbyUsersService, NearbyUsersService>();

// CORS so Member 4 UI can call directly
builder.Services.AddCors(o => o.AddDefaultPolicy(p =>
    p.AllowAnyOrigin().AllowAnyHeader().AllowAnyMethod()));

// Force camelCase JSON to match the Node version's response shape
builder.Services.ConfigureHttpJsonOptions(o =>
{
    o.SerializerOptions.PropertyNamingPolicy = System.Text.Json.JsonNamingPolicy.CamelCase;
});

var app = builder.Build();
app.UseCors();

// -------------------- Health checks --------------------

app.MapGet("/", () => Results.Text("🛡️  ProtecMe Alert Service is running ✅"));

app.MapGet("/api/health", () => Results.Json(new
{
    status     = "healthy",
    service    = "protecme-alert-service",
    version    = "1.0.0",
    uptimeSec  = (int)(Environment.TickCount64 / 1000),
    time       = DateTime.UtcNow.ToString("O")
}));

// -------------------- Main alert endpoint --------------------

app.MapPost("/api/alert/send", async (
    AlertRequest req,
    ISmsService sms,
    INearbyUsersService nearby,
    ILogger<Program> log) =>
{
    var incidentId = string.IsNullOrWhiteSpace(req.IncidentId) ? "UNKNOWN" : req.IncidentId;
    var userId     = string.IsNullOrWhiteSpace(req.UserId)     ? "UNKNOWN" : req.UserId;
    var location   = string.IsNullOrWhiteSpace(req.Location)   ? "0,0"     : req.Location;

    log.LogInformation("");
    log.LogInformation("🚨 [{Time}] Alert received", DateTime.UtcNow.ToString("O"));
    log.LogInformation("   incident={Incident}  user={User}  loc={Loc}", incidentId, userId, location);

    try
    {
        var guardian = await sms.SendAsync("guardian", location, incidentId);
        var police   = await sms.SendAsync("police",   location, incidentId);
        var nearbyUsers = nearby.Find(location, 500);

        var result = new AlertResponse
        {
            IncidentId    = incidentId,
            Sms           = new SmsResult { Guardian = guardian, Police = police },
            NearbyUsers   = nearbyUsers,
            NotifiedCount = nearbyUsers.Count,
            Message       = "Guardian + police alerted, nearby users notified.",
            MapsLink      = $"https://maps.google.com/?q={location}",
            Time          = DateTime.UtcNow.ToString("O")
        };

        log.LogInformation("✅ Alert processed | guardian={G} police={P} nearby={N}",
            result.Sms.Guardian, result.Sms.Police, result.NotifiedCount);

        return Results.Json(result);
    }
    catch (Exception ex)
    {
        log.LogError(ex, "❌ Alert failed");
        return Results.Json(new { incidentId, status = "error", message = ex.Message },
            statusCode: 500);
    }
});

// Optional: direct trigger for Member 4 UI demos
app.MapPost("/api/alert/direct", async (
    AlertRequest req,
    ISmsService sms,
    INearbyUsersService nearby,
    ILogger<Program> log) =>
{
    req.IncidentId = "INC-" + Guid.NewGuid().ToString().Substring(0, 8).ToUpper();
    var guardian = await sms.SendAsync("guardian", req.Location ?? "0,0", req.IncidentId);
    var police   = await sms.SendAsync("police",   req.Location ?? "0,0", req.IncidentId);
    var list = nearby.Find(req.Location ?? "0,0", 500);

    return Results.Json(new AlertResponse
    {
        IncidentId    = req.IncidentId,
        Sms           = new SmsResult { Guardian = guardian, Police = police },
        NearbyUsers   = list,
        NotifiedCount = list.Count,
        Message       = "Direct alert (UI demo).",
        MapsLink      = $"https://maps.google.com/?q={req.Location}",
        Time          = DateTime.UtcNow.ToString("O")
    });
});

// -------------------- Banner --------------------

Console.WriteLine("━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━");
Console.WriteLine("🛡️   ProtecMe Alert Service (Member 3 — C#)");
Console.WriteLine("   Listening on http://localhost:5000");
Console.WriteLine("   Health:      http://localhost:5000/api/health");
Console.WriteLine("   Endpoint:    POST /api/alert/send");
Console.WriteLine("━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━");

app.Run();
