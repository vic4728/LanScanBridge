using System;
using System.Globalization;
using System.IO;
using System.Net.Http;
using System.Security.Cryptography;
using System.Text.Json;
using System.Threading;
using System.Threading.Tasks;

namespace LanScanBridge.Core;

/// <summary>Application-wide constants shared by the receiver and the update client.</summary>
public static class AppInfo
{
    public const string Version = "1.0.3";
    public const string UpdateBaseUrl = "https://qr.viclai.top";
}

/// <summary>Metadata describing the latest published release of a platform.</summary>
public sealed record UpdateInfo
{
    public required string Platform { get; init; }
    public required string Version { get; init; }
    public int VersionCode { get; init; }
    public required string Url { get; init; }
    public long Size { get; init; }
    public required string Sha256 { get; init; }
    public string? Notes { get; init; }
    public bool Mandatory { get; init; }
    public string? PublishedAt { get; init; }

    public static UpdateInfo Parse(string json)
    {
        using var document = JsonDocument.Parse(json);
        var root = document.RootElement;
        if (root.ValueKind != JsonValueKind.Object)
        {
            throw new FormatException("Update metadata is not a JSON object.");
        }

        static string ReadString(JsonElement element, string name)
        {
            if (!element.TryGetProperty(name, out var value) || value.ValueKind != JsonValueKind.String)
            {
                return string.Empty;
            }

            return value.GetString() ?? string.Empty;
        }

        var platform = ReadString(root, "platform");
        var version = ReadString(root, "version");
        var url = ReadString(root, "url");
        var sha256 = ReadString(root, "sha256");

        var versionCode = 0;
        if (root.TryGetProperty("versionCode", out var codeElement))
        {
            if (codeElement.ValueKind == JsonValueKind.Number && codeElement.TryGetInt32(out var number))
            {
                versionCode = number;
            }
            else if (codeElement.ValueKind == JsonValueKind.String
                     && int.TryParse(codeElement.GetString(), NumberStyles.Integer, CultureInfo.InvariantCulture, out var parsed))
            {
                versionCode = parsed;
            }
        }

        long size = 0;
        if (root.TryGetProperty("size", out var sizeElement))
        {
            if (sizeElement.ValueKind == JsonValueKind.Number && sizeElement.TryGetInt64(out var number))
            {
                size = number;
            }
            else if (sizeElement.ValueKind == JsonValueKind.String
                     && long.TryParse(sizeElement.GetString(), NumberStyles.Integer, CultureInfo.InvariantCulture, out var parsed))
            {
                size = parsed;
            }
        }

        var mandatory = root.TryGetProperty("mandatory", out var mandatoryElement)
                        && mandatoryElement.ValueKind == JsonValueKind.True;

        if (platform.Length == 0 || version.Length == 0 || url.Length == 0 || sha256.Length == 0)
        {
            throw new FormatException("Update metadata is missing required fields (platform, version, url, sha256).");
        }

        return new UpdateInfo
        {
            Platform = platform,
            Version = version,
            VersionCode = versionCode,
            Url = url,
            Size = size,
            Sha256 = sha256.Trim().ToLowerInvariant(),
            Notes = ReadString(root, "notes"),
            Mandatory = mandatory,
            PublishedAt = ReadString(root, "publishedAt"),
        };
    }
}

/// <summary>Compares dotted numeric versions such as 1.0.1 and 1.10.0 (build metadata is ignored).</summary>
public static class AppVersion
{
    public static int Compare(string left, string right)
    {
        var a = ParseParts(left);
        var b = ParseParts(right);
        var length = Math.Max(a.Length, b.Length);
        for (var i = 0; i < length; i++)
        {
            var x = i < a.Length ? a[i] : 0;
            var y = i < b.Length ? b[i] : 0;
            if (x != y)
            {
                return x < y ? -1 : 1;
            }
        }

        return 0;
    }

    public static bool IsNewer(string candidate, string current) => Compare(candidate, current) > 0;

    private static int[] ParseParts(string? version)
    {
        if (string.IsNullOrWhiteSpace(version))
        {
            return new[] { 0 };
        }

        var text = version.Trim();
        if (text.StartsWith("v", StringComparison.OrdinalIgnoreCase))
        {
            text = text[1..];
        }

        var cut = text.IndexOfAny(new[] { '-', '+', ' ' });
        if (cut >= 0)
        {
            text = text[..cut];
        }

        var tokens = text.Split('.', StringSplitOptions.RemoveEmptyEntries);
        var parts = new int[tokens.Length];
        for (var i = 0; i < tokens.Length; i++)
        {
            parts[i] = int.TryParse(tokens[i], NumberStyles.None, CultureInfo.InvariantCulture, out var value) ? value : 0;
        }

        return parts;
    }
}

/// <summary>
/// Checks the release endpoint and downloads updates. Download URLs must use HTTPS and the
/// downloaded payload is verified against the SHA-256 published by the version endpoint.
/// </summary>
public sealed class UpdateClient
{
    private readonly HttpClient _http;
    private readonly string _baseUrl;

    public UpdateClient(HttpClient? httpClient = null, string? baseUrl = null)
    {
        _http = httpClient ?? CreateDefaultHttpClient();
        _baseUrl = (baseUrl ?? AppInfo.UpdateBaseUrl).TrimEnd('/');
    }

    /// <summary>Returns the published update when it is newer than <paramref name="currentVersion"/>; otherwise null.</summary>
    public async Task<UpdateInfo?> CheckAsync(string platform, string currentVersion, CancellationToken cancellationToken = default)
    {
        var endpoint = $"{_baseUrl}/api/version/{Uri.EscapeDataString(platform)}";
        using var response = await _http.GetAsync(endpoint, HttpCompletionOption.ResponseHeadersRead, cancellationToken).ConfigureAwait(false);
        response.EnsureSuccessStatusCode();
        var json = await response.Content.ReadAsStringAsync(cancellationToken).ConfigureAwait(false);
        var info = UpdateInfo.Parse(json);
        return AppVersion.IsNewer(info.Version, currentVersion) ? info : null;
    }

    /// <summary>Downloads the update to <paramref name="destinationPath"/>, verifies its SHA-256 and reports progress 0..1.</summary>
    public async Task DownloadAsync(UpdateInfo info, string destinationPath, IProgress<double>? progress = null, CancellationToken cancellationToken = default)
    {
        if (!Uri.TryCreate(info.Url, UriKind.Absolute, out var uri) || uri.Scheme != Uri.UriSchemeHttps)
        {
            throw new InvalidOperationException("更新下载地址必须使用 HTTPS。");
        }

        var directory = Path.GetDirectoryName(destinationPath);
        if (!string.IsNullOrEmpty(directory))
        {
            Directory.CreateDirectory(directory);
        }

        var partPath = destinationPath + ".part";
        try
        {
            using var response = await _http.GetAsync(uri, HttpCompletionOption.ResponseHeadersRead, cancellationToken).ConfigureAwait(false);
            response.EnsureSuccessStatusCode();
            var total = response.Content.Headers.ContentLength is > 0
                ? response.Content.Headers.ContentLength.Value
                : info.Size;

            using var hash = IncrementalHash.CreateHash(HashAlgorithmName.SHA256);
            await using (var source = await response.Content.ReadAsStreamAsync(cancellationToken).ConfigureAwait(false))
            await using (var target = new FileStream(partPath, FileMode.Create, FileAccess.Write, FileShare.None, 81920, useAsync: true))
            {
                var buffer = new byte[81920];
                long received = 0;
                int read;
                while ((read = await source.ReadAsync(buffer.AsMemory(0, buffer.Length), cancellationToken).ConfigureAwait(false)) > 0)
                {
                    await target.WriteAsync(buffer.AsMemory(0, read), cancellationToken).ConfigureAwait(false);
                    hash.AppendData(buffer, 0, read);
                    received += read;
                    if (progress is not null && total > 0)
                    {
                        progress.Report(Math.Clamp((double)received / total, 0d, 1d));
                    }
                }
            }

            var actual = Convert.ToHexString(hash.GetHashAndReset()).ToLowerInvariant();
            if (!string.Equals(actual, info.Sha256, StringComparison.OrdinalIgnoreCase))
            {
                throw new InvalidDataException("升级文件校验失败（SHA-256 不匹配），已删除下载的文件。");
            }

            if (File.Exists(destinationPath))
            {
                File.Delete(destinationPath);
            }

            File.Move(partPath, destinationPath);
            progress?.Report(1d);
        }
        catch
        {
            try
            {
                if (File.Exists(partPath))
                {
                    File.Delete(partPath);
                }
            }
            catch (Exception)
            {
            }

            throw;
        }
    }

    private static HttpClient CreateDefaultHttpClient()
    {
        var handler = new SocketsHttpHandler
        {
            AutomaticDecompression = System.Net.DecompressionMethods.All,
            ConnectTimeout = TimeSpan.FromSeconds(15),
        };
        var client = new HttpClient(handler)
        {
            Timeout = TimeSpan.FromMinutes(15),
        };
        client.DefaultRequestHeaders.UserAgent.ParseAdd($"LanScanBridge/{AppInfo.Version} (Windows)");
        return client;
    }
}
