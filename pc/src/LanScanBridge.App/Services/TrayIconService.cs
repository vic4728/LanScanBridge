using System;
using System.Drawing;
using System.Drawing.Drawing2D;
using System.Drawing.Imaging;
using System.Runtime.InteropServices;
using System.Windows.Forms;

namespace LanScanBridge.App.Services;

/// <summary>
/// Notification-area icon for the background service. All members must be used from the UI thread.
/// </summary>
public sealed class TrayIconService : IDisposable
{
    private readonly NotifyIcon _notifyIcon;
    private readonly ContextMenuStrip _menu;
    private readonly ToolStripMenuItem _pauseItem;
    private readonly Func<bool> _isPaused;
    private Icon? _icon;
    private bool _iconConnected;
    private bool _iconPaused;
    private bool _disposed;

    public event Action? OpenRequested;
    public event Action? CopyCodeRequested;
    public event Action? TogglePauseRequested;
    public event Action? ExitRequested;

    public TrayIconService(Func<bool> isPaused)
    {
        _isPaused = isPaused;

        _menu = new ContextMenuStrip
        {
            ShowImageMargin = false,
            Font = new Font("Microsoft YaHei UI", 9f),
        };

        var openItem = new ToolStripMenuItem("打开控制面板")
        {
            Font = new Font("Microsoft YaHei UI", 9f, FontStyle.Bold),
        };
        openItem.Click += (_, _) => OpenRequested?.Invoke();

        var copyItem = new ToolStripMenuItem("复制当前配对码");
        copyItem.Click += (_, _) => CopyCodeRequested?.Invoke();

        _pauseItem = new ToolStripMenuItem("暂停注入");
        _pauseItem.Click += (_, _) => TogglePauseRequested?.Invoke();

        var exitItem = new ToolStripMenuItem("退出 LanScan Bridge");
        exitItem.Click += (_, _) => ExitRequested?.Invoke();

        _menu.Items.Add(openItem);
        _menu.Items.Add(copyItem);
        _menu.Items.Add(new ToolStripSeparator());
        _menu.Items.Add(_pauseItem);
        _menu.Items.Add(new ToolStripSeparator());
        _menu.Items.Add(exitItem);
        _menu.Opening += (_, _) => _pauseItem.Text = _isPaused() ? "恢复注入" : "暂停注入";

        _icon = TrayIconRenderer.CreateIcon(connected: false, paused: false);
        _notifyIcon = new NotifyIcon
        {
            Icon = _icon,
            Text = "LanScan Bridge · 后台运行中",
            ContextMenuStrip = _menu,
            Visible = true,
        };
        _notifyIcon.MouseClick += (_, e) =>
        {
            if (e.Button == MouseButtons.Left)
            {
                OpenRequested?.Invoke();
            }
        };
        _notifyIcon.BalloonTipClicked += (_, _) => OpenRequested?.Invoke();
    }

    public void Update(bool connected, bool paused, string tooltip)
    {
        if (_disposed)
        {
            return;
        }

        _notifyIcon.Text = tooltip.Length > 63 ? tooltip[..63] : tooltip;
        _pauseItem.Text = paused ? "恢复注入" : "暂停注入";
        if (_icon is not null && _iconConnected == connected && _iconPaused == paused)
        {
            return;
        }

        var icon = TrayIconRenderer.CreateIcon(connected, paused);
        var oldIcon = _icon;
        _icon = icon;
        _iconConnected = connected;
        _iconPaused = paused;
        _notifyIcon.Icon = icon;
        oldIcon?.Dispose();
    }

    public void ShowBalloon(string title, string message, bool warning = false)
    {
        if (_disposed)
        {
            return;
        }

        _notifyIcon.ShowBalloonTip(
            4500,
            title,
            message,
            warning ? ToolTipIcon.Warning : ToolTipIcon.Info);
    }

    public void Dispose()
    {
        if (_disposed)
        {
            return;
        }

        _disposed = true;
        _notifyIcon.Visible = false;
        _notifyIcon.Dispose();
        _menu.Dispose();
        _icon?.Dispose();
        _icon = null;
    }
}

public static class TrayIconRenderer
{
    [DllImport("user32.dll")]
    [return: MarshalAs(UnmanagedType.Bool)]
    private static extern bool DestroyIcon(IntPtr hIcon);

    /// <summary>
    /// Builds the notification-area icon from the embedded brand artwork (Assets\app.ico): the
    /// plain multi-size icon while idle, or the brand icon plus a status dot when the phone is
    /// connected (teal) or injection is paused (amber). Falls back to a drawn mark only when the
    /// embedded artwork cannot be loaded.
    /// </summary>
    public static Icon CreateIcon(bool connected, bool paused)
    {
        if (!connected && !paused)
        {
            var plain = CreatePlainIcon();
            if (plain is not null)
            {
                return plain;
            }
        }
        else
        {
            var marked = CreateMarkedIcon(connected, paused);
            if (marked is not null)
            {
                return marked;
            }
        }

        return CreateFallbackIcon(connected, paused);
    }

    private static Icon? CreatePlainIcon()
    {
        try
        {
            using var stream = BrandIcon.OpenIco();
            if (stream is null)
            {
                return null;
            }

            // The .ico carries dedicated 16/24/32/48/64/128/256 px frames, so the tray gets the
            // crisp hand-tuned frame for the current system metric instead of a downscale.
            using var icon = new Icon(stream, SystemInformation.SmallIconSize);
            return (Icon)icon.Clone();
        }
        catch (Exception)
        {
            return null;
        }
    }

    private static Icon? CreateMarkedIcon(bool connected, bool paused)
    {
        var size = 16;
        try
        {
            size = Math.Max(16, Math.Min(64, SystemInformation.SmallIconSize.Width));
        }
        catch (Exception)
        {
            // Keep the 16 px default when the system metric is unavailable.
        }

        try
        {
            using var stream = BrandIcon.OpenIco();
            if (stream is null)
            {
                return null;
            }

            using var frameIcon = new Icon(stream, new Size(size, size));
            using var frame = frameIcon.ToBitmap();
            using var bitmap = new Bitmap(size, size, PixelFormat.Format32bppArgb);
            using (var graphics = Graphics.FromImage(bitmap))
            {
                graphics.SmoothingMode = SmoothingMode.AntiAlias;
                graphics.InterpolationMode = InterpolationMode.HighQualityBicubic;
                graphics.PixelOffsetMode = PixelOffsetMode.HighQuality;
                graphics.Clear(Color.Transparent);
                graphics.DrawImage(frame, new Rectangle(0, 0, size, size));

                var dotColor = paused
                    ? Color.FromArgb(251, 191, 36)
                    : Color.FromArgb(52, 211, 153);

                using var ring = new SolidBrush(Color.FromArgb(15, 23, 42));
                graphics.FillEllipse(ring, 0.47f * size, 0.47f * size, 0.45f * size, 0.45f * size);
                using var dot = new SolidBrush(dotColor);
                graphics.FillEllipse(dot, 0.535f * size, 0.535f * size, 0.33f * size, 0.33f * size);
            }

            var handle = bitmap.GetHicon();
            try
            {
                using var temporary = Icon.FromHandle(handle);
                return (Icon)temporary.Clone();
            }
            finally
            {
                DestroyIcon(handle);
            }
        }
        catch (Exception)
        {
            return null;
        }
    }

    private static Icon CreateFallbackIcon(bool connected, bool paused)
    {
        using var bitmap = new Bitmap(64, 64, PixelFormat.Format32bppArgb);
        using var graphics = Graphics.FromImage(bitmap);
        graphics.SmoothingMode = SmoothingMode.AntiAlias;
        graphics.PixelOffsetMode = PixelOffsetMode.HighQuality;
        graphics.Clear(Color.Transparent);

        var baseColor = paused
            ? Color.FromArgb(180, 83, 9)
            : connected
                ? Color.FromArgb(15, 118, 110)
                : Color.FromArgb(15, 58, 66);

        using (var background = RoundedRectangle(new RectangleF(1.5f, 1.5f, 61f, 61f), 15f))
        using (var brush = new SolidBrush(baseColor))
        {
            graphics.FillPath(brush, background);
        }

        // White smartphone silhouette on the left
        using (var phone = RoundedRectangle(new RectangleF(6f, 7f, 26f, 50f), 6f))
        using (var phoneBrush = new SolidBrush(Color.FromArgb(248, 250, 252)))
        {
            graphics.FillPath(phoneBrush, phone);
        }

        // Negative-space gun cutout inside phone (clipped to phone body)
        var savedState = graphics.Save();
        using (var clipPath = RoundedRectangle(new RectangleF(6f, 7f, 26f, 50f), 6f))
        using (var cutBrush = new SolidBrush(Color.FromArgb(14, 58, 66)))
        using (var gripPath = new GraphicsPath())
        {
            graphics.SetClip(clipPath);
            graphics.FillEllipse(cutBrush, 9.5f, 17f, 20f, 11f);
            gripPath.AddPolygon(new[]
            {
                new PointF(13f, 25f), new PointF(23f, 25f),
                new PointF(21.5f, 46f), new PointF(14.5f, 47f),
            });
            graphics.FillPath(cutBrush, gripPath);
        }
        graphics.Restore(savedState);

        // Coral optical lens + laser beam to barcode bars
        using (var lensBrush = new SolidBrush(Color.FromArgb(251, 113, 133)))
        {
            graphics.FillEllipse(lensBrush, 27f, 20f, 6f, 11f);
        }

        using (var laserPen = new Pen(Color.FromArgb(251, 113, 133), 2.8f)
        {
            StartCap = LineCap.Round,
            EndCap = LineCap.Round,
        })
        {
            graphics.DrawLine(laserPen, 29f, 25.5f, 59f, 23f);
        }

        using (var barBrush = new SolidBrush(Color.FromArgb(248, 250, 252)))
        {
            graphics.FillRectangle(barBrush, 40f, 12f, 3.5f, 21f);
            graphics.FillRectangle(barBrush, 46f, 12f, 2.2f, 21f);
            graphics.FillRectangle(barBrush, 51f, 12f, 4.5f, 21f);
        }

        var dotColor = paused
            ? Color.FromArgb(251, 191, 36)
            : connected
                ? Color.FromArgb(52, 211, 153)
                : Color.FromArgb(148, 163, 184);

        using (var ring = new SolidBrush(Color.FromArgb(15, 23, 42)))
        {
            graphics.FillEllipse(ring, 42f, 41f, 21f, 21f);
        }

        using (var dot = new SolidBrush(dotColor))
        {
            graphics.FillEllipse(dot, 46f, 45f, 13f, 13f);
        }

        var handle = bitmap.GetHicon();
        try
        {
            using var temporary = Icon.FromHandle(handle);
            return (Icon)temporary.Clone();
        }
        finally
        {
            DestroyIcon(handle);
        }
    }

    private static GraphicsPath RoundedRectangle(RectangleF rect, float radius)
    {
        var path = new GraphicsPath();
        var diameter = radius * 2f;
        path.AddArc(rect.X, rect.Y, diameter, diameter, 180, 90);
        path.AddArc(rect.Right - diameter, rect.Y, diameter, diameter, 270, 90);
        path.AddArc(rect.Right - diameter, rect.Bottom - diameter, diameter, diameter, 0, 90);
        path.AddArc(rect.X, rect.Bottom - diameter, diameter, diameter, 90, 90);
        path.CloseFigure();
        return path;
    }
}
