using System;
using System.Linq;
using System.Windows.Input;
using System.Windows.Media;
using LanScanBridge.Core;

namespace LanScanBridge.App.ViewModels;

public sealed class ScanRowViewModel
{
    public ScanRowViewModel(ScanRecord record)
    {
        var local = DateTimeOffset.FromUnixTimeMilliseconds(record.ReceivedAtMs).ToLocalTime();
        TimeText = local.ToString("MM-dd HH:mm:ss");
        TimeTooltip = local.ToString("yyyy-MM-dd HH:mm:ss") + " · 设备时间 " + (record.ScannedAtMs.HasValue
            ? DateTimeOffset.FromUnixTimeMilliseconds(record.ScannedAtMs.Value).ToLocalTime().ToString("HH:mm:ss")
            : "未提供");
        Code = Sanitize(record.Code, 220);
        CodeTooltip = record.Code.Length > 1200 ? record.Code[..1200] + "…" : record.Code;
        FormatLabel = FormatLabels.Label(record.Format);
        FormatTooltip = record.Format;
        DeviceName = record.DeviceName;
        DeviceTooltip = $"{record.DeviceName}\n{record.DeviceId}";
        StatusText = StatusLabel(record.Status);

        switch (record.Status)
        {
            case ScanStatus.Ok:
                StatusForeground = Palette.PillGreenForeground;
                StatusBackground = Palette.PillGreenBackground;
                break;
            case ScanStatus.Duplicate:
                StatusForeground = Palette.PillAmberForeground;
                StatusBackground = Palette.PillAmberBackground;
                break;
            case ScanStatus.Paused:
                StatusForeground = Palette.PillBlueForeground;
                StatusBackground = Palette.PillBlueBackground;
                break;
            default:
                StatusForeground = Palette.PillRedForeground;
                StatusBackground = Palette.PillRedBackground;
                break;
        }
    }

    public string TimeText { get; }
    public string TimeTooltip { get; }
    public string Code { get; }
    public string CodeTooltip { get; }
    public string FormatLabel { get; }
    public string FormatTooltip { get; }
    public string DeviceName { get; }
    public string DeviceTooltip { get; }
    public string StatusText { get; }
    public Brush StatusForeground { get; }
    public Brush StatusBackground { get; }

    public static string StatusLabel(string status) => status switch
    {
        ScanStatus.Ok => "已键入",
        ScanStatus.Duplicate => "已拦截",
        ScanStatus.Paused => "已暂停",
        ScanStatus.Error => "失败",
        _ => status,
    };

    public static Brush StatusBrush(string status) => status switch
    {
        ScanStatus.Ok => Palette.PillGreenForeground,
        ScanStatus.Duplicate => Palette.PillAmberForeground,
        ScanStatus.Paused => Palette.PillBlueForeground,
        ScanStatus.Error => Palette.PillRedForeground,
        _ => Palette.TextSecondary,
    };

    public static string Sanitize(string raw, int maxLength)
    {
        if (string.IsNullOrEmpty(raw))
        {
            return string.Empty;
        }

        var chars = raw.Select(ch => char.IsControl(ch) ? ' ' : ch).ToArray();
        var text = new string(chars);
        return text.Length <= maxLength ? text : text[..maxLength] + "…";
    }
}

public sealed class ConnectedPhoneViewModel
{
    public ConnectedPhoneViewModel(ConnectedClient client)
    {
        Name = client.DeviceName;
        Meta = $"{client.RemoteAddress} · {client.ConnectedAt.ToLocalTime():HH:mm} 连接";
        Initial = InitialOf(client.DeviceName);
        Tooltip = $"{client.DeviceName}\nIP {client.RemoteAddress}\n连接时间 {client.ConnectedAt.ToLocalTime():yyyy-MM-dd HH:mm:ss}";
    }

    public string Name { get; }
    public string Meta { get; }
    public string Initial { get; }
    public string Tooltip { get; }

    internal static string InitialOf(string name)
    {
        var trimmed = name.Trim();
        return trimmed.Length == 0 ? "?" : char.ToUpperInvariant(trimmed[0]).ToString();
    }
}

public sealed class TrustedDeviceViewModel
{
    public TrustedDeviceViewModel(TrustedDevice device, Action<TrustedDeviceViewModel> revoke)
    {
        DeviceId = device.DeviceId;
        Name = device.DeviceName;
        Initial = ConnectedPhoneViewModel.InitialOf(device.DeviceName);
        var paired = DateTimeOffset.FromUnixTimeMilliseconds(device.PairedAtMs).ToLocalTime();
        var lastSeen = device.LastSeenAtMs.HasValue
            ? "最近连接 " + DateTimeOffset.FromUnixTimeMilliseconds(device.LastSeenAtMs.Value).ToLocalTime().ToString("MM-dd HH:mm")
            : "尚未重新连接";
        Meta = $"配对 {paired:MM-dd HH:mm} · {lastSeen}";
        RevokeCommand = new RelayCommand(_ => revoke(this));
    }

    public string DeviceId { get; }
    public string Name { get; }
    public string Initial { get; }
    public string Meta { get; }
    public ICommand RevokeCommand { get; }
}
