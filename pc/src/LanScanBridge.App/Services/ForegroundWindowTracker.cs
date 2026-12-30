using System;
using System.Collections.Generic;
using System.Runtime.InteropServices;
using System.Text;
using System.Windows.Threading;

namespace LanScanBridge.App.Services;

/// <summary>
/// Remembers the most recent foreground window that belongs to another desktop application.
/// Used to hand focus back when a phone scans while the LanScan Bridge dashboard is open.
/// </summary>
public sealed class ForegroundWindowTracker
{
    private static readonly HashSet<string> ShellWindowClasses = new(StringComparer.Ordinal)
    {
        "Progman",
        "WorkerW",
        "Shell_TrayWnd",
        "Shell_SecondaryTrayWnd",
        "Windows.UI.Core.CoreWindow",
        "MultitaskingViewFrame",
        "ForegroundStaging",
    };

    private readonly DispatcherTimer _timer;
    private readonly object _sync = new();
    private IntPtr _lastExternalWindow;

    public ForegroundWindowTracker()
    {
        _timer = new DispatcherTimer(DispatcherPriority.Background)
        {
            Interval = TimeSpan.FromMilliseconds(150),
        };
        _timer.Tick += (_, _) => Refresh();
    }

    public void Start()
    {
        Refresh();
        _timer.Start();
    }

    public void Stop() => _timer.Stop();

    public IntPtr GetLastExternalWindow()
    {
        lock (_sync)
        {
            return _lastExternalWindow;
        }
    }

    public void Refresh()
    {
        try
        {
            var hwnd = NativeMethods.GetForegroundWindow();
            if (hwnd == IntPtr.Zero || IsOwnProcessWindow(hwnd) || !NativeMethods.IsWindowVisible(hwnd) || NativeMethods.IsIconic(hwnd))
            {
                return;
            }

            if (IsShellWindow(hwnd))
            {
                return;
            }

            lock (_sync)
            {
                _lastExternalWindow = hwnd;
            }
        }
        catch (Exception)
        {
            // Tracking is best-effort; keyboard injection still works without it when focus is external.
        }
    }

    public static bool IsOwnProcessWindow(IntPtr hwnd)
    {
        if (hwnd == IntPtr.Zero)
        {
            return false;
        }

        NativeMethods.GetWindowThreadProcessId(hwnd, out var processId);
        return processId == (uint)Environment.ProcessId;
    }

    public static bool IsShellWindow(IntPtr hwnd)
    {
        if (hwnd == IntPtr.Zero)
        {
            return false;
        }

        var builder = new StringBuilder(128);
        var length = NativeMethods.GetClassName(hwnd, builder, builder.Capacity);
        return length > 0 && ShellWindowClasses.Contains(builder.ToString(0, length));
    }
}
