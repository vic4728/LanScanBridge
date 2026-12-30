namespace LanScanBridge.Core;

/// <summary>Wire protocol and shared defaults.</summary>
public static class BridgeConstants
{
    public const int ProtocolVersion = 1;

    /// <summary>UDP port used for LAN auto-discovery.</summary>
    public const int DiscoveryPort = 45678;

    /// <summary>TCP port used for the authenticated control/scan channel.</summary>
    public const int TcpPort = 45679;

    public const string DiscoveryMagic = "LSB1";

    public const int MaxMessageBytes = 64 * 1024;
    public const int MaxCodeLength = 4096;
    public const int PairingCodeLength = 6;
    public const int MaxDeviceIdLength = 64;
    public const int MaxDeviceNameLength = 64;

    public const int DefaultDuplicateWindowMs = 400;

    public static readonly TimeSpan PairingCodeLifetime = TimeSpan.FromMinutes(5);
    public static readonly TimeSpan FirstMessageTimeout = TimeSpan.FromSeconds(10);
    public static readonly TimeSpan PairingIdleTimeout = TimeSpan.FromMinutes(6);
    public static readonly TimeSpan AuthenticatedIdleTimeout = TimeSpan.FromSeconds(75);
}
