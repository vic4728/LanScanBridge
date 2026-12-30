using System;
using System.Drawing;
using System.IO;
using System.Windows;
using System.Windows.Interop;
using System.Windows.Media;
using System.Windows.Media.Imaging;

namespace LanScanBridge.App.Services;

/// <summary>
/// Loads the embedded brand artwork (Assets\app.ico and Assets\app.png) that is shared by the
/// executable icon, the dashboard window/taskbar icon and the notification-area icon.
/// </summary>
internal static class BrandIcon
{
    private const string IcoResourceName = "LanScanBridge.App.Assets.app.ico";
    private const string PngResourceName = "LanScanBridge.App.Assets.app.png";

    /// <summary>Opens the embedded multi-size .ico stream (16–256 px).</summary>
    public static Stream? OpenIco() => typeof(BrandIcon).Assembly.GetManifestResourceStream(IcoResourceName);

    /// <summary>
    /// Builds the WPF window icon: prefers the high-resolution PNG (crisp in Alt+Tab and on the
    /// taskbar) and falls back to the .ico when the PNG is missing.
    /// </summary>
    public static ImageSource? CreateWindowIcon()
    {
        try
        {
            using var png = typeof(BrandIcon).Assembly.GetManifestResourceStream(PngResourceName);
            if (png is not null)
            {
                var frame = BitmapFrame.Create(png, BitmapCreateOptions.None, BitmapCacheOption.OnLoad);
                frame.Freeze();
                return frame;
            }
        }
        catch (Exception)
        {
            // Fall through to the .ico resource.
        }

        try
        {
            using var stream = OpenIco();
            if (stream is null)
            {
                return null;
            }

            using var icon = new Icon(stream);
            var source = Imaging.CreateBitmapSourceFromHIcon(
                icon.Handle,
                Int32Rect.Empty,
                BitmapSizeOptions.FromEmptyOptions());
            source.Freeze();
            return source;
        }
        catch (Exception)
        {
            return null;
        }
    }
}
