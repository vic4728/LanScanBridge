using LanScanBridge.Core;
using Microsoft.Data.Sqlite;

namespace LanScanBridge.Tests;

public class BridgeRepositoryTests
{
    [Fact]
    public void Settings_round_trip_and_are_clamped()
    {
        using var db = new TestDatabase();
        var defaults = db.Repository.LoadSettings();
        Assert.True(defaults.AutoEnter);
        Assert.False(defaults.InjectionPaused);
        Assert.Equal(400, defaults.DuplicateWindowMs);

        db.Repository.SaveSettings(new BridgeSettings
        {
            AutoEnter = false,
            CharDelayMs = 500,
            InjectionPaused = true,
            RedirectFocus = false,
            MinimizeToTray = true,
            DuplicateWindowMs = -20,
        });

        var loaded = db.Repository.LoadSettings();
        Assert.False(loaded.AutoEnter);
        Assert.Equal(100, loaded.CharDelayMs);
        Assert.True(loaded.InjectionPaused);
        Assert.False(loaded.RedirectFocus);
        Assert.True(loaded.MinimizeToTray);
        Assert.Equal(0, loaded.DuplicateWindowMs);
    }

    [Fact]
    public void Instance_id_is_stable()
    {
        using var db = new TestDatabase();
        var first = db.Repository.GetOrCreateInstanceId();
        var second = db.Repository.GetOrCreateInstanceId();
        Assert.False(string.IsNullOrWhiteSpace(first));
        Assert.Equal(first, second);
    }

    [Fact]
    public void Trusted_devices_store_only_a_token_digest()
    {
        using var db = new TestDatabase();
        var token = TokenHasher.NewToken();
        db.Repository.UpsertTrustedDevice("phone-1", "Pixel 10", TokenHasher.HashToken(token), 1000);

        Assert.True(db.Repository.IsTrusted("phone-1", token));
        Assert.False(db.Repository.IsTrusted("phone-1", token + "x"));
        Assert.False(db.Repository.IsTrusted("phone-2", token));
        Assert.True(db.Repository.HasTrustedDevice("phone-1"));

        using (var connection = new SqliteConnection($"Data Source={db.Path}"))
        {
            connection.Open();
            using var command = connection.CreateCommand();
            command.CommandText = "SELECT token_hash FROM trusted_devices WHERE device_id = 'phone-1';";
            var stored = Assert.IsType<string>(command.ExecuteScalar());
            Assert.NotEqual(token, stored);
            Assert.Equal(TokenHasher.HashToken(token), stored);
        }

        db.Repository.TouchTrustedDevice("phone-1", "Pixel 10 Pro", 2000);
        var device = Assert.Single(db.Repository.GetTrustedDevices());
        Assert.Equal("Pixel 10 Pro", device.DeviceName);
        Assert.Equal(2000, device.LastSeenAtMs);

        Assert.True(db.Repository.RevokeTrustedDevice("phone-1"));
        Assert.False(db.Repository.RevokeTrustedDevice("phone-1"));
        Assert.False(db.Repository.IsTrusted("phone-1", token));
    }

    [Fact]
    public void Scan_history_supports_lookup_stats_and_clear()
    {
        using var db = new TestDatabase();
        var repo = db.Repository;
        var first = repo.InsertScan("s1", "ABC", "QR_CODE", "p1", "Phone", 100, ScanStatus.Ok, true, 90);
        Assert.True(first.Id > 0);
        var second = repo.InsertScan("s2", "ABC", "QR_CODE", "p1", "Phone", 200, ScanStatus.Duplicate, false, null);
        repo.InsertScan("s3", "XYZ", "EAN_13", "p1", "Phone", 300, ScanStatus.Paused, false, null);
        repo.InsertScan("s4", "ERR", "CODE_128", "p1", "Phone", 400, ScanStatus.Error, false, null);

        Assert.True(repo.ScanIdExists("s2"));
        Assert.False(repo.ScanIdExists("nope"));
        Assert.True(repo.HasRecentInjectedScan("p1", "ABC", 50));
        Assert.False(repo.HasRecentInjectedScan("p1", "ABC", 150));
        Assert.False(repo.HasRecentInjectedScan("p2", "ABC", 50));
        Assert.False(repo.HasRecentInjectedScan("p1", "XYZ", 50));

        var recent = repo.GetRecentScans(2);
        Assert.Equal(2, recent.Count);
        Assert.Equal("s4", recent[0].ScanId);
        Assert.Equal("s3", recent[1].ScanId);

        var stats = repo.GetStats(150);
        Assert.Equal(new ScanStats(3, 0, 1, 1, 1), stats);
        var allStats = repo.GetStats(0);
        Assert.Equal(4, allStats.Total);
        Assert.Equal(1, allStats.Injected);

        Assert.True(second.Id > 0);
        Assert.Equal(4, repo.DeleteAllScans());
        Assert.Empty(repo.GetRecentScans());
    }
}
