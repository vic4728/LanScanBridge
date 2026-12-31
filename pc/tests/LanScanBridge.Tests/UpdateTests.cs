using System.Net;
using System.Net.Http;
using System.Security.Cryptography;
using System.Text;
using LanScanBridge.Core;

namespace LanScanBridge.Tests;

public class UpdateTests
{
    [Fact]
    public void Compares_dotted_numeric_versions_and_ignores_prefix_and_build_suffix()
    {
        Assert.True(AppVersion.IsNewer("1.0.1", "1.0.0"));
        Assert.False(AppVersion.IsNewer("1.0.0", "1.0.1"));
        Assert.False(AppVersion.IsNewer("1.0.1", "1.0.1"));
        Assert.True(AppVersion.IsNewer("1.10.0", "1.9.9"));
        Assert.True(AppVersion.IsNewer("v2.0", "1.9.9"));
        Assert.Equal(0, AppVersion.Compare("1.0.1+build7", "1.0.1"));
    }

    [Fact]
    public void Parses_update_metadata()
    {
        var json = """
        {
          "platform": "pc",
          "version": "1.0.2",
          "versionCode": 3,
          "url": "https://qr.viclai.top/files/pc/LanScanBridge-1.0.2.exe",
          "size": 70000000,
          "sha256": "ABC123",
          "notes": "修复若干问题\n优化扫码",
          "mandatory": true,
          "publishedAt": "2026-12-31T09:00:00Z"
        }
        """;

        var info = UpdateInfo.Parse(json);
        Assert.Equal("pc", info.Platform);
        Assert.Equal("1.0.2", info.Version);
        Assert.Equal(3, info.VersionCode);
        Assert.Equal("https://qr.viclai.top/files/pc/LanScanBridge-1.0.2.exe", info.Url);
        Assert.Equal(70000000, info.Size);
        Assert.Equal("abc123", info.Sha256);
        Assert.Equal("修复若干问题\n优化扫码", info.Notes);
        Assert.True(info.Mandatory);
    }

    [Fact]
    public void Rejects_metadata_without_required_fields()
    {
        Assert.Throws<FormatException>(() => UpdateInfo.Parse("{\"platform\":\"pc\",\"version\":\"1.0.2\"}"));
        Assert.Throws<FormatException>(() => UpdateInfo.Parse("[]"));
    }

    [Fact]
    public async Task Check_returns_an_update_only_when_the_published_version_is_newer()
    {
        var json = """
        {"platform":"pc","version":"1.0.2","url":"https://qr.viclai.top/files/pc/app.exe","size":10,"sha256":"aa"}
        """;
        var requests = new List<string>();
        using var http = new HttpClient(new StubHandler(request =>
        {
            requests.Add(request.RequestUri!.AbsolutePath);
            return JsonResponse(json);
        }));
        var client = new UpdateClient(http, "https://qr.viclai.top");

        var available = await client.CheckAsync("pc", "1.0.1");
        Assert.NotNull(available);
        Assert.Equal("1.0.2", available!.Version);
        Assert.Null(await client.CheckAsync("pc", "1.0.2"));
        Assert.All(requests, path => Assert.Equal("/api/version/pc", path));
    }

    [Fact]
    public async Task Download_verifies_sha256_and_reports_progress()
    {
        var payload = Encoding.UTF8.GetBytes(new string('L', 4096));
        var hash = Convert.ToHexString(SHA256.HashData(payload)).ToLowerInvariant();
        var info = new UpdateInfo
        {
            Platform = "pc",
            Version = "1.0.2",
            Url = "https://qr.viclai.top/files/pc/app.exe",
            Size = payload.Length,
            Sha256 = hash,
            VersionCode = 0,
        };
        using var http = new HttpClient(new StubHandler(_ => new HttpResponseMessage(HttpStatusCode.OK)
        {
            Content = new StreamContent(new MemoryStream(payload)),
        }));
        var client = new UpdateClient(http, "https://qr.viclai.top");
        var target = Path.Combine(Path.GetTempPath(), "lanscan-update-test-" + Guid.NewGuid().ToString("N") + ".exe");
        try
        {
            var progress = new List<double>();
            await client.DownloadAsync(info, target, new Progress<double>(progress.Add));
            Assert.True(File.Exists(target));
            Assert.Equal(payload, await File.ReadAllBytesAsync(target));
            Assert.False(File.Exists(target + ".part"));
        }
        finally
        {
            if (File.Exists(target))
            {
                File.Delete(target);
            }
        }
    }

    [Fact]
    public async Task Download_rejects_wrong_hash_and_non_https_url()
    {
        var payload = Encoding.UTF8.GetBytes("tampered");
        var info = new UpdateInfo
        {
            Platform = "pc",
            Version = "1.0.2",
            Url = "https://qr.viclai.top/files/pc/app.exe",
            Size = payload.Length,
            Sha256 = new string('0', 64),
            VersionCode = 0,
        };
        using var http = new HttpClient(new StubHandler(_ => new HttpResponseMessage(HttpStatusCode.OK)
        {
            Content = new StreamContent(new MemoryStream(payload)),
        }));
        var client = new UpdateClient(http, "https://qr.viclai.top");
        var target = Path.Combine(Path.GetTempPath(), "lanscan-update-test-" + Guid.NewGuid().ToString("N") + ".exe");
        await Assert.ThrowsAsync<InvalidDataException>(() => client.DownloadAsync(info, target));
        Assert.False(File.Exists(target));
        Assert.False(File.Exists(target + ".part"));

        var insecure = info with { Url = "http://qr.viclai.top/files/pc/app.exe" };
        await Assert.ThrowsAsync<InvalidOperationException>(() => client.DownloadAsync(insecure, target));
    }

    private static HttpResponseMessage JsonResponse(string json) => new(HttpStatusCode.OK)
    {
        Content = new StringContent(json, Encoding.UTF8, "application/json"),
    };

    private sealed class StubHandler : HttpMessageHandler
    {
        private readonly Func<HttpRequestMessage, HttpResponseMessage> _responder;

        public StubHandler(Func<HttpRequestMessage, HttpResponseMessage> responder) => _responder = responder;

        protected override Task<HttpResponseMessage> SendAsync(HttpRequestMessage request, CancellationToken cancellationToken) =>
            Task.FromResult(_responder(request));
    }
}
