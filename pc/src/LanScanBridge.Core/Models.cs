namespace LanScanBridge.Core;

public static class ScanStatus
{
    public const string Ok = "ok";
    public const string Duplicate = "duplicate";
    public const string Paused = "paused";
    public const string Error = "error";
}

public sealed record BridgeOptions
{
    public required string ServerName { get; init; }
    public required string InstanceId { get; init; }
    public int DiscoveryPort { get; init; } = BridgeConstants.DiscoveryPort;
    public int TcpPort { get; init; } = BridgeConstants.TcpPort;
}

public sealed record BridgeSettings
{
    /// <summary>Press Enter after typing the scanned text.</summary>
    public bool AutoEnter { get; init; } = true;

    /// <summary>Delay between characters in milliseconds. 0 sends the whole code in one batch.</summary>
    public int CharDelayMs { get; init; }

    /// <summary>Keep receiving and recording scans, but do not type into the foreground window.</summary>
    public bool InjectionPaused { get; init; }

    /// <summary>If this application owns the foreground window, activate the previous external window first.</summary>
    public bool RedirectFocus { get; init; } = true;

    /// <summary>Closing the window hides it to the notification area.</summary>
    public bool MinimizeToTray { get; init; } = false;

    /// <summary>Suppress the same code from the same phone within this window.</summary>
    public int DuplicateWindowMs { get; init; } = BridgeConstants.DefaultDuplicateWindowMs;

    public BridgeSettings Normalize() => this with
    {
        CharDelayMs = Math.Clamp(CharDelayMs, 0, 100),
        DuplicateWindowMs = Math.Clamp(DuplicateWindowMs, 0, 5000),
    };
}

public sealed record ScanRequest(string ScanId, string Code, string Format, long? ScannedAtMs);

public sealed record ScanAck(string ScanId, string Status, bool Injected, string? Message = null);

public sealed record ScanRecord(
    long Id,
    string ScanId,
    string Code,
    string Format,
    string DeviceId,
    string DeviceName,
    long ReceivedAtMs,
    string Status,
    bool Injected,
    long? ScannedAtMs);

public sealed record ScanStats(int Total, int Injected, int Duplicate, int Paused, int Error);

public sealed record TrustedDevice(
    string DeviceId,
    string DeviceName,
    long PairedAtMs,
    long? LastSeenAtMs);

public sealed record ConnectedClient(
    Guid ConnectionId,
    string DeviceId,
    string DeviceName,
    string RemoteAddress,
    DateTimeOffset ConnectedAt);

public sealed record PairingSnapshot(string Code, long ExpiresAtMs, int RemainingSeconds);

public sealed record PairResult(
    bool Success,
    string? Token = null,
    string? Error = null,
    long RetryAfterMs = 0,
    bool LockedOut = false);

public sealed record InjectionResult(bool Success, string? Error = null)
{
    public static readonly InjectionResult Ok = new(true);
    public static InjectionResult Fail(string error) => new(false, error);
}

/// <summary>Types text into whichever desktop window currently has keyboard focus.</summary>
public interface IKeyboardInjector
{
    Task<InjectionResult> InjectAsync(string text, bool pressEnter, int charDelayMs, CancellationToken cancellationToken = default);
}

public sealed class BridgeStartupException : Exception
{
    public BridgeStartupException(string message, Exception? inner = null) : base(message, inner)
    {
    }
}
