using System;
using System.IO;
using Microsoft.Win32;

namespace LanScanBridge.App.Services;

/// <summary>Per-user autostart via HKCU Run; no administrator rights required.</summary>
public static class StartupManager
{
    private const string RunKeyPath = @"Software\Microsoft\Windows\CurrentVersion\Run";
    private const string ValueName = "LanScanBridge";

    public static bool IsEnabled()
    {
        using var key = Registry.CurrentUser.OpenSubKey(RunKeyPath, writable: false);
        return key?.GetValue(ValueName) is string value && !string.IsNullOrWhiteSpace(value);
    }

    public static void SetEnabled(bool enabled)
    {
        using var key = Registry.CurrentUser.CreateSubKey(RunKeyPath, writable: true)
            ?? throw new InvalidOperationException("无法打开当前用户的启动项注册表键。");

        if (!enabled)
        {
            key.DeleteValue(ValueName, throwOnMissingValue: false);
            return;
        }

        var executable = Environment.ProcessPath;
        if (string.IsNullOrWhiteSpace(executable) || !File.Exists(executable))
        {
            throw new InvalidOperationException("无法确定当前程序的可执行文件路径。");
        }

        var fileName = Path.GetFileNameWithoutExtension(executable);
        if (!string.Equals(fileName, "LanScanBridge", StringComparison.OrdinalIgnoreCase))
        {
            throw new InvalidOperationException("请从已发布的 LanScanBridge.exe 启动后再启用开机自启动。");
        }

        key.SetValue(ValueName, $"\"{executable}\"", RegistryValueKind.String);
    }
}
