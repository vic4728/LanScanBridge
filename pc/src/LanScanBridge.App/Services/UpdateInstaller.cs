using System;
using System.Diagnostics;
using System.IO;
using System.Threading;
using System.Windows;
using LanScanBridge.Core;

namespace LanScanBridge.App.Services;

/// <summary>
/// Applies a downloaded update. The new executable is started with "--apply-update &lt;pid&gt; &lt;target&gt;";
/// that instance waits for the old process to exit, copies itself over the installed executable and
/// restarts it. This avoids relying on external scripts or a second helper binary.
/// </summary>
public static class UpdateInstaller
{
    public const string ApplyArgument = "--apply-update";

    public static string DownloadDirectory => Path.Combine(
        Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),
        "LanScanBridge",
        "updates");

    public static string DownloadPathFor(UpdateInfo info) =>
        Path.Combine(DownloadDirectory, $"LanScanBridge-{info.Version}.exe");

    public static void Launch(string downloadedPath)
    {
        var target = Environment.ProcessPath
                     ?? throw new InvalidOperationException("无法确定当前程序路径。");
        var startInfo = new ProcessStartInfo
        {
            FileName = downloadedPath,
            Arguments = $"{ApplyArgument} {Environment.ProcessId} \"{target}\"",
            UseShellExecute = false,
            WorkingDirectory = Path.GetDirectoryName(downloadedPath) ?? DownloadDirectory,
        };
        if (Process.Start(startInfo) is null)
        {
            throw new InvalidOperationException("无法启动升级程序。");
        }
    }

    public static bool TryGetApplyRequest(string[] args, out int waitingProcessId, out string targetPath)
    {
        waitingProcessId = 0;
        targetPath = string.Empty;
        var index = Array.FindIndex(args, arg => string.Equals(arg, ApplyArgument, StringComparison.OrdinalIgnoreCase));
        if (index < 0 || index + 2 >= args.Length || !int.TryParse(args[index + 1], out waitingProcessId))
        {
            return false;
        }

        targetPath = args[index + 2];
        return targetPath.Length > 0;
    }

    public static void ApplyAndRestart(int waitingProcessId, string targetPath)
    {
        try
        {
            if (waitingProcessId > 0)
            {
                try
                {
                    using var process = Process.GetProcessById(waitingProcessId);
                    process.WaitForExit(30000);
                }
                catch (ArgumentException)
                {
                    // The old process already exited.
                }
            }

            var source = Path.GetFullPath(Environment.ProcessPath ?? targetPath);
            var destination = Path.GetFullPath(targetPath);
            if (!string.Equals(source, destination, StringComparison.OrdinalIgnoreCase))
            {
                string? lastError = null;
                for (var attempt = 0; attempt < 30; attempt++)
                {
                    try
                    {
                        File.Copy(source, destination, overwrite: true);
                        lastError = null;
                        break;
                    }
                    catch (Exception ex) when (ex is IOException or UnauthorizedAccessException)
                    {
                        lastError = ex.Message;
                        Thread.Sleep(400);
                    }
                }

                if (lastError is not null)
                {
                    throw new IOException("替换程序文件失败：" + lastError);
                }
            }

            RestartInstalled(destination);
        }
        catch (Exception ex)
        {
            MessageBox.Show(
                "自动升级未能完成：\n" + ex.Message + "\n\n请关闭正在运行的 LanScan Bridge，将新版程序复制到原路径后重试；程序位于受保护目录时请以管理员身份运行。",
                "LanScan Bridge 更新",
                MessageBoxButton.OK,
                MessageBoxImage.Error);
            try
            {
                if (File.Exists(targetPath))
                {
                    RestartInstalled(Path.GetFullPath(targetPath));
                }
            }
            catch (Exception)
            {
            }
        }
    }

    private static void RestartInstalled(string targetPath)
    {
        Process.Start(new ProcessStartInfo
        {
            FileName = targetPath,
            Arguments = "--show",
            UseShellExecute = true,
            WorkingDirectory = Path.GetDirectoryName(targetPath) ?? string.Empty,
        });
    }
}
