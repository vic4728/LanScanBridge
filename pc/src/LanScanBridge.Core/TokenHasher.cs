using System.Security.Cryptography;
using System.Text;

namespace LanScanBridge.Core;

/// <summary>Trusted-device tokens are random 256-bit values; only their SHA-256 digest is stored.</summary>
public static class TokenHasher
{
    public static string NewToken() =>
        Convert.ToBase64String(RandomNumberGenerator.GetBytes(32))
            .TrimEnd('=').Replace('+', '-').Replace('/', '_');

    public static string HashToken(string token) =>
        Convert.ToHexString(SHA256.HashData(Encoding.UTF8.GetBytes(token)));

    public static bool FixedTimeEquals(string left, string right)
    {
        var leftBytes = Encoding.UTF8.GetBytes(left);
        var rightBytes = Encoding.UTF8.GetBytes(right);
        return leftBytes.Length == rightBytes.Length && CryptographicOperations.FixedTimeEquals(leftBytes, rightBytes);
    }

    public static bool VerifyToken(string token, string storedHashHex)
    {
        if (string.IsNullOrEmpty(token) || string.IsNullOrEmpty(storedHashHex))
        {
            return false;
        }

        byte[] stored;
        try
        {
            stored = Convert.FromHexString(storedHashHex);
        }
        catch (FormatException)
        {
            return false;
        }

        var actual = SHA256.HashData(Encoding.UTF8.GetBytes(token));
        return stored.Length == actual.Length && CryptographicOperations.FixedTimeEquals(stored, actual);
    }
}
