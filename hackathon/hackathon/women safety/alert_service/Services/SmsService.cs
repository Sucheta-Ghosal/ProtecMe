namespace ProtecMe.AlertService.Services;

public interface ISmsService
{
    Task<string> SendAsync(string to, string location, string incidentId);
}

/// <summary>
/// OPTION A (default, demo-safe): mock SMS, logs to console.
/// OPTION B (optional):           plug in Azure Communication Services here.
/// </summary>
public class SmsService : ISmsService
{
    private const bool USE_REAL_SMS = false;

    private static readonly Dictionary<string, string> Recipients = new()
    {
        { "guardian", Environment.GetEnvironmentVariable("GUARDIAN_NUMBER") ?? "+91XXXXXXXXXX" },
        { "police",   Environment.GetEnvironmentVariable("POLICE_NUMBER")   ?? "+91100"        },
    };

    private readonly ILogger<SmsService> _log;
    public SmsService(ILogger<SmsService> log) => _log = log;

    public Task<string> SendAsync(string to, string location, string incidentId)
    {
        var number  = Recipients.TryGetValue(to, out var n) ? n : "unknown";
        var message = $"🚨 ProtecMe EMERGENCY ({incidentId}). " +
                      $"User needs help. Location: https://maps.google.com/?q={location}";

        if (!USE_REAL_SMS)
        {
            _log.LogInformation("📩 [MOCK SMS → {To} {Number}] {Message}", to, number, message);
            return Task.FromResult("sent");
        }

        // ---- OPTION B: Azure Communication Services ----
        // 1. dotnet add package Azure.Communication.Sms
        // 2. set ACS_CONNECTION_STRING and ACS_FROM_NUMBER env vars
        // 3. uncomment below:
        //
        // try
        // {
        //     var client = new Azure.Communication.Sms.SmsClient(
        //         Environment.GetEnvironmentVariable("ACS_CONNECTION_STRING"));
        //     await client.SendAsync(
        //         from: Environment.GetEnvironmentVariable("ACS_FROM_NUMBER"),
        //         to:   new[] { number },
        //         message: message);
        //     _log.LogInformation("📩 [ACS SMS → {To} {Number}] sent", to, number);
        //     return "sent";
        // }
        // catch (Exception ex)
        // {
        //     _log.LogError(ex, "SMS to {To} failed", to);
        //     return "failed";
        // }

        return Task.FromResult("sent");
    }
}
