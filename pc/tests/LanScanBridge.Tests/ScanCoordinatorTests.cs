using LanScanBridge.Core;

namespace LanScanBridge.Tests;

public class ScanCoordinatorTests
{
    [Fact]
    public async Task Successful_scan_is_injected_persisted_and_acknowledged()
    {
        using var db = new TestDatabase();
        var time = new ManualTimeProvider();
        var injector = new FakeInjector();
        var coordinator = new ScanCoordinator(db.Repository, injector, time);
        var recorded = new List<ScanRecord>();
        coordinator.ScanRecorded += recorded.Add;

        var ack = await coordinator.HandleScanAsync("phone-1", "Pixel 10", new ScanRequest("scan-1", "6901234567890", "ean_13", 12345));

        Assert.Equal("scan-1", ack.ScanId);
        Assert.Equal(ScanStatus.Ok, ack.Status);
        Assert.True(ack.Injected);
        Assert.Null(ack.Message);
        var call = Assert.Single(injector.Calls);
        Assert.Equal(("6901234567890", true, 0), call);

        var stored = Assert.Single(db.Repository.GetRecentScans());
        Assert.Equal("EAN_13", stored.Format);
        Assert.Equal(time.GetUtcNow().ToUnixTimeMilliseconds(), stored.ReceivedAtMs);
        Assert.Equal(12345, stored.ScannedAtMs);
        Assert.True(stored.Injected);
        Assert.Equal("phone-1", stored.DeviceId);
        Assert.Single(recorded);
    }

    [Fact]
    public async Task Replayed_scan_id_is_not_executed_twice()
    {
        using var db = new TestDatabase();
        var injector = new FakeInjector();
        var coordinator = new ScanCoordinator(db.Repository, injector, new ManualTimeProvider());

        var first = await coordinator.HandleScanAsync("phone-1", "Pixel 10", new ScanRequest("same-id", "CODE-A", "QR_CODE", null));
        var second = await coordinator.HandleScanAsync("phone-1", "Pixel 10", new ScanRequest("same-id", "CODE-A", "QR_CODE", null));

        Assert.Equal(ScanStatus.Ok, first.Status);
        Assert.Equal(ScanStatus.Duplicate, second.Status);
        Assert.False(second.Injected);
        Assert.Single(injector.Calls);
        Assert.Single(db.Repository.GetRecentScans());
    }

    [Fact]
    public async Task Rapid_repeat_of_same_code_is_suppressed_then_accepted_after_window()
    {
        using var db = new TestDatabase();
        var time = new ManualTimeProvider();
        var injector = new FakeInjector();
        var coordinator = new ScanCoordinator(db.Repository, injector, time);

        var first = await coordinator.HandleScanAsync("phone-1", "Pixel 10", new ScanRequest("s1", "SAME", "QR_CODE", null));
        time.Advance(TimeSpan.FromMilliseconds(100));
        var second = await coordinator.HandleScanAsync("phone-1", "Pixel 10", new ScanRequest("s2", "SAME", "QR_CODE", null));
        var otherPhone = await coordinator.HandleScanAsync("phone-2", "Tablet", new ScanRequest("s3", "SAME", "QR_CODE", null));

        Assert.Equal(ScanStatus.Ok, first.Status);
        Assert.Equal(ScanStatus.Duplicate, second.Status);
        Assert.False(second.Injected);
        Assert.NotNull(second.Message);
        Assert.Equal(ScanStatus.Ok, otherPhone.Status);
        Assert.Equal(2, injector.Calls.Count);

        time.Advance(TimeSpan.FromMilliseconds(301));
        var third = await coordinator.HandleScanAsync("phone-1", "Pixel 10", new ScanRequest("s4", "SAME", "QR_CODE", null));
        Assert.Equal(ScanStatus.Ok, third.Status);
        Assert.Equal(3, injector.Calls.Count);

        var stored = db.Repository.GetRecentScans();
        Assert.Equal(4, stored.Count);
        Assert.Equal(ScanStatus.Duplicate, stored.Single(s => s.ScanId == "s2").Status);
    }

    [Fact]
    public async Task Paused_injection_records_scan_without_typing()
    {
        using var db = new TestDatabase();
        var injector = new FakeInjector();
        var coordinator = new ScanCoordinator(db.Repository, injector, new ManualTimeProvider());
        db.Repository.SaveSettings(new BridgeSettings { InjectionPaused = true });

        var ack = await coordinator.HandleScanAsync("phone-1", "Pixel 10", new ScanRequest("s1", "PAUSED-CODE", "CODE_128", null));

        Assert.Equal(ScanStatus.Paused, ack.Status);
        Assert.False(ack.Injected);
        Assert.Empty(injector.Calls);
        Assert.Equal(ScanStatus.Paused, Assert.Single(db.Repository.GetRecentScans()).Status);

        // A scan captured while paused must not suppress the real scan once injection resumes.
        db.Repository.SaveSettings(new BridgeSettings { InjectionPaused = false });
        var resumed = await coordinator.HandleScanAsync("phone-1", "Pixel 10", new ScanRequest("s2", "PAUSED-CODE", "CODE_128", null));
        Assert.Equal(ScanStatus.Ok, resumed.Status);
        Assert.Single(injector.Calls);
    }

    [Fact]
    public async Task Injector_failure_is_reported_and_does_not_suppress_retry()
    {
        using var db = new TestDatabase();
        var injector = new FakeInjector { Behavior = _ => InjectionResult.Fail("模拟失败") };
        var coordinator = new ScanCoordinator(db.Repository, injector, new ManualTimeProvider());

        var failed = await coordinator.HandleScanAsync("phone-1", "Pixel 10", new ScanRequest("s1", "RETRY-ME", "QR_CODE", null));
        Assert.Equal(ScanStatus.Error, failed.Status);
        Assert.False(failed.Injected);
        Assert.Contains("模拟失败", failed.Message);

        injector.Behavior = null;
        var retried = await coordinator.HandleScanAsync("phone-1", "Pixel 10", new ScanRequest("s2", "RETRY-ME", "QR_CODE", null));
        Assert.Equal(ScanStatus.Ok, retried.Status);
        Assert.Equal(2, injector.Calls.Count);
    }

    [Fact]
    public async Task Settings_are_passed_to_the_injector()
    {
        using var db = new TestDatabase();
        var injector = new FakeInjector();
        var coordinator = new ScanCoordinator(db.Repository, injector, new ManualTimeProvider());
        db.Repository.SaveSettings(new BridgeSettings { AutoEnter = false, CharDelayMs = 12 });

        await coordinator.HandleScanAsync("phone-1", "Pixel 10", new ScanRequest("s1", "ABC", "QR_CODE", null));

        var call = Assert.Single(injector.Calls);
        Assert.Equal(("ABC", false, 12), call);
    }

    [Theory]
    [InlineData("", "ABC", "QR_CODE")]
    [InlineData("scan-1", "", "QR_CODE")]
    [InlineData("", "", "QR_CODE")]
    public async Task Invalid_requests_are_rejected_without_side_effects(string scanId, string code, string? format)
    {
        using var db = new TestDatabase();
        var injector = new FakeInjector();
        var coordinator = new ScanCoordinator(db.Repository, injector, new ManualTimeProvider());

        var ack = await coordinator.HandleScanAsync("phone-1", "Pixel 10", new ScanRequest(scanId, code, format!, null));

        Assert.Equal(ScanStatus.Error, ack.Status);
        Assert.False(ack.Injected);
        Assert.Empty(injector.Calls);
        Assert.Empty(db.Repository.GetRecentScans());
    }

    [Fact]
    public async Task Oversized_code_is_rejected()
    {
        using var db = new TestDatabase();
        var injector = new FakeInjector();
        var coordinator = new ScanCoordinator(db.Repository, injector, new ManualTimeProvider());
        var ack = await coordinator.HandleScanAsync("phone-1", "Pixel 10", new ScanRequest("s1", new string('a', BridgeConstants.MaxCodeLength + 1), "QR_CODE", null));
        Assert.Equal(ScanStatus.Error, ack.Status);
        Assert.Empty(injector.Calls);
    }

    [Theory]
    [InlineData("ean_13", "EAN_13")]
    [InlineData("  qr_code ", "QR_CODE")]
    [InlineData("bad format!", "UNKNOWN")]
    [InlineData("", "UNKNOWN")]
    [InlineData(null, "UNKNOWN")]
    public void Format_is_normalized(string? input, string expected)
    {
        Assert.Equal(expected, ScanCoordinator.NormalizeFormat(input));
    }
}
