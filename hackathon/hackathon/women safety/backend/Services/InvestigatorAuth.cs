using System;
using System.Collections.Generic;
using System.Security.Cryptography;
using Microsoft.Azure.Functions.Worker.Http;

namespace ProtecMe.Backend.Services
{
    public static class InvestigatorAuth
    {
        public static string Password =>
            Environment.GetEnvironmentVariable("INVESTIGATOR_PASSWORD") ?? "protecme123";

        public static TimeSpan TokenLifetime = TimeSpan.FromHours(2);

        private record TokenInfo(string BadgeId, DateTime ExpiresAt);
        private static readonly Dictionary<string, TokenInfo> _tokens = new();
        private static readonly object _lock = new();

        public static string IssueToken(string badgeId)
        {
            var token = "INV-" + Convert.ToHexString(RandomNumberGenerator.GetBytes(16)).ToLowerInvariant();
            lock (_lock)
            {
                _tokens[token] = new TokenInfo(badgeId, DateTime.UtcNow + TokenLifetime);
                PruneExpired();
            }
            return token;
        }

        public static (bool ok, string badgeId, string? error) ValidateRequest(HttpRequestData req)
        {
            if (!req.Headers.TryGetValues("X-Investigator-Token", out var values))
                return (false, "", "Missing X-Investigator-Token header.");

            var token = "";
            foreach (var v in values) { token = v; break; }
            if (string.IsNullOrWhiteSpace(token))
                return (false, "", "Empty X-Investigator-Token header.");

            lock (_lock)
            {
                if (!_tokens.TryGetValue(token, out var info))
                    return (false, "", "Invalid investigator token.");
                if (info.ExpiresAt < DateTime.UtcNow)
                {
                    _tokens.Remove(token);
                    return (false, "", "Investigator token expired. Please log in again.");
                }
                return (true, info.BadgeId, null);
            }
        }

        public static void Revoke(string token)
        {
            lock (_lock) { _tokens.Remove(token); }
        }

        private static void PruneExpired()
        {
            var now = DateTime.UtcNow;
            var dead = new List<string>();
            foreach (var kv in _tokens)
                if (kv.Value.ExpiresAt < now) dead.Add(kv.Key);
            foreach (var t in dead) _tokens.Remove(t);
        }
    }
}
