using System;
using System.Collections.Generic;
using System.Text.RegularExpressions;
using System.Threading.Tasks;

namespace ProtecMe.Backend.Services
{
    public static class TriggerValidator
    {
        public static readonly HashSet<string> AllowedTriggers = new(StringComparer.OrdinalIgnoreCase)
        {
            "POWER_5", "POWER_3", "VOICE_CODE", "SHUTDOWN", "SIM_DEACTIVATION", "MANUAL"
        };

        public static readonly HashSet<string> AllowedReasons = new(StringComparer.OrdinalIgnoreCase)
        {
            "LOW_BATTERY", "SWITCHED_OFF_WITH_BATTERY", "SIM_REMOVED", "USER_TRIGGERED"
        };

        public static readonly Dictionary<string, HashSet<string>> RequiredReasonsByTrigger = new(StringComparer.OrdinalIgnoreCase)
        {
            ["SHUTDOWN"]         = new(StringComparer.OrdinalIgnoreCase) { "LOW_BATTERY", "SWITCHED_OFF_WITH_BATTERY" },
            ["SIM_DEACTIVATION"] = new(StringComparer.OrdinalIgnoreCase) { "SIM_REMOVED" }
        };

        public const int CooldownSeconds = 60;

        private static readonly Regex LocationPattern =
            new(@"^-?\d{1,3}(\.\d+)?,-?\d{1,3}(\.\d+)?$", RegexOptions.Compiled);

        public record ValidationResult(
            bool IsValid, int StatusCode, string? ErrorCode, string? Message, string? NormalizedReason)
        {
            public static ValidationResult Ok(string reason) => new(true, 200, null, null, reason);
            public static ValidationResult Fail(int code, string errorCode, string message)
                => new(false, code, errorCode, message, null);
        }

        public static async Task<ValidationResult> ValidateAsync(
            MongoService mongo, string? userId, string? triggerType, string? location, string? reason)
        {
            if (string.IsNullOrWhiteSpace(triggerType) || !AllowedTriggers.Contains(triggerType))
                return ValidationResult.Fail(400, "INVALID_TRIGGER",
                    $"triggerType '{triggerType}' is not allowed.");

            if (string.IsNullOrWhiteSpace(userId))
                return ValidationResult.Fail(400, "MISSING_USER", "userId is required.");

            if (!await mongo.UserExistsAsync(userId))
                return ValidationResult.Fail(401, "UNKNOWN_USER",
                    $"userId '{userId}' is not registered. Onboarding required.");

            if (string.IsNullOrWhiteSpace(location) || !LocationPattern.IsMatch(location))
                return ValidationResult.Fail(400, "INVALID_LOCATION",
                    "location must be in 'lat,lng' format (e.g. 12.97,77.59).");

            var parts = location.Split(',');
            if (!double.TryParse(parts[0], out var lat) || lat < -90 || lat > 90)
                return ValidationResult.Fail(400, "INVALID_LATITUDE", "latitude must be -90..90.");
            if (!double.TryParse(parts[1], out var lng) || lng < -180 || lng > 180)
                return ValidationResult.Fail(400, "INVALID_LONGITUDE", "longitude must be -180..180.");

            string normalizedReason = NormalizeReason(triggerType, reason, out var reasonError);
            if (reasonError != null)
                return ValidationResult.Fail(400, "INVALID_REASON", reasonError);

            bool resilience = triggerType.Equals("SHUTDOWN", StringComparison.OrdinalIgnoreCase)
                           || triggerType.Equals("SIM_DEACTIVATION", StringComparison.OrdinalIgnoreCase);

            if (!resilience && await mongo.HasRecentActiveIncidentAsync(userId, CooldownSeconds))
                return ValidationResult.Fail(409, "COOLDOWN_ACTIVE",
                    $"Active incident exists for '{userId}' within last {CooldownSeconds}s.");

            return ValidationResult.Ok(normalizedReason);
        }

        private static string NormalizeReason(string triggerType, string? reason, out string? error)
        {
            error = null;

            if (!string.IsNullOrWhiteSpace(reason) && !AllowedReasons.Contains(reason))
            {
                error = $"reason '{reason}' not allowed.";
                return "USER_TRIGGERED";
            }

            if (RequiredReasonsByTrigger.TryGetValue(triggerType, out var allowed))
            {
                if (string.IsNullOrWhiteSpace(reason))
                {
                    return triggerType.Equals("SIM_DEACTIVATION", StringComparison.OrdinalIgnoreCase)
                        ? "SIM_REMOVED"
                        : "SWITCHED_OFF_WITH_BATTERY";
                }

                if (!allowed.Contains(reason))
                {
                    error = $"reason '{reason}' is not valid for triggerType '{triggerType}'.";
                    return "USER_TRIGGERED";
                }
                return reason!;
            }

            return string.IsNullOrWhiteSpace(reason) ? "USER_TRIGGERED" : reason!;
        }
    }
}
