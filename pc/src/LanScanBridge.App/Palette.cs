using System.Windows.Media;

namespace LanScanBridge.App;

internal static class Palette
{
    public static readonly Brush TextPrimary = Create(0xF1, 0xF5, 0xF9);
    public static readonly Brush TextSecondary = Create(0x94, 0xA3, 0xB8);
    public static readonly Brush TextMuted = Create(0x64, 0x74, 0x8B);
    public static readonly Brush Accent = Create(0x2D, 0xD4, 0xBF);
    public static readonly Brush AccentText = Create(0x5E, 0xEA, 0xD4);
    public static readonly Brush Success = Create(0x34, 0xD3, 0x99);
    public static readonly Brush Warning = Create(0xFB, 0xBF, 0x24);
    public static readonly Brush Danger = Create(0xF8, 0x71, 0x71);

    public static readonly Brush PillGreenBackground = Create(0x0E, 0x2F, 0x2A);
    public static readonly Brush PillGreenForeground = Create(0x6E, 0xE7, 0xB7);
    public static readonly Brush PillGreenDot = Create(0x34, 0xD3, 0x99);

    public static readonly Brush PillAmberBackground = Create(0x33, 0x2A, 0x12);
    public static readonly Brush PillAmberForeground = Create(0xFC, 0xD3, 0x4D);
    public static readonly Brush PillAmberDot = Create(0xFB, 0xBF, 0x24);

    public static readonly Brush PillBlueBackground = Create(0x17, 0x25, 0x54);
    public static readonly Brush PillBlueForeground = Create(0x93, 0xC5, 0xFD);
    public static readonly Brush PillBlueDot = Create(0x60, 0xA5, 0xFA);

    public static readonly Brush PillRedBackground = Create(0x3A, 0x1A, 0x22);
    public static readonly Brush PillRedForeground = Create(0xFC, 0xA5, 0xA5);
    public static readonly Brush PillRedDot = Create(0xF8, 0x71, 0x71);

    public static Brush Create(byte r, byte g, byte b)
    {
        var brush = new SolidColorBrush(Color.FromRgb(r, g, b));
        brush.Freeze();
        return brush;
    }
}
