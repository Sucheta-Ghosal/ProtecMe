using System;
using System.Security.Cryptography;
using System.Text;

namespace ProtecMe.Backend.Services
{
    /// <summary>
    /// Cheap hashing for identity numbers + PINs.
    /// Hackathon-grade: SHA256 + per-user salt.
    /// Production-grade: replace with PBKDF2 / bcrypt / Argon2.
    /// </summary>
    public static class HashService
    {
        // App-wide pepper. In production this lives in Azure Key Vault.
        private static readonly string PEPPER =
            Environment.GetEnvironmentVariable("HASH_PEPPER") ?? "protecme-dev-pepper-CHANGE-ME";

        public static string Hash(string plaintext, string salt = "")
        {
            if (string.IsNullOrEmpty(plaintext)) return "";
            using var sha = SHA256.Create();
            var bytes = Encoding.UTF8.GetBytes(plaintext + salt + PEPPER);
            var hash  = sha.ComputeHash(bytes);
            return Convert.ToHexString(hash).ToLowerInvariant();
        }

        public static string NewSalt() => Guid.NewGuid().ToString("N");

        public static bool Verify(string plaintext, string salt, string expectedHash) =>
            Hash(plaintext, salt) == expectedHash;
    }
}
