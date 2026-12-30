using System;
using System.Threading.Tasks;
using System.Runtime.InteropServices;
using System.Threading;
using LanScanBridge.Core;

namespace LanScanBridge.App.Services;

/// <summary>
/// Emulates a USB HID barcode scanner in keyboard (wedge) mode: the scanned text is sent as
/// Unicode keystrokes to the foreground window, optionally followed by the Enter key.
/// </summary>
public sealed class WindowsKeyboardInjector : IKeyboardInjector
{
    private const ushort VkReturn = 0x0D;
    private const ushort ScanCodeReturn = 0x1C;
    private const int ChunkCharacters = 64;

    private readonly ForegroundWindowTracker _tracker;
    private volatile bool _redirectFocus = true;

    public WindowsKeyboardInjector(ForegroundWindowTracker tracker)
    {
        _tracker = tracker ?? throw new ArgumentNullException(nameof(tracker));
    }

    /// <summary>When the dashboard or shell owns the foreground, hand focus back to the last application window.</summary>
    public bool RedirectFocus
    {
        get => _redirectFocus;
        set => _redirectFocus = value;
    }

    public async Task<InjectionResult> InjectAsync(
        string text,
        bool pressEnter,
        int charDelayMs,
        CancellationToken cancellationToken = default)
    {
        cancellationToken.ThrowIfCancellationRequested();
        var foreground = NativeMethods.GetForegroundWindow();

        if (ForegroundWindowTracker.IsOwnProcessWindow(foreground) || ForegroundWindowTracker.IsShellWindow(foreground))
        {
            if (!_redirectFocus)
            {
                return InjectionResult.Fail("当前焦点在扫码枪控制面板或系统桌面上，请先点击需要输入内容的窗口后重试。");
            }

            var target = _tracker.GetLastExternalWindow();
            if (target == IntPtr.Zero || !NativeMethods.IsWindow(target))
            {
                return InjectionResult.Fail("当前焦点在控制面板上，且没有可回退的输入窗口。请先点击目标输入框后再扫描。");
            }

            NativeMethods.ActivateWindow(target);
            await Task.Delay(160, cancellationToken).ConfigureAwait(false);

            var afterSwitch = NativeMethods.GetForegroundWindow();
            if (ForegroundWindowTracker.IsOwnProcessWindow(afterSwitch) || ForegroundWindowTracker.IsShellWindow(afterSwitch))
            {
                return InjectionResult.Fail("无法自动切换到上一个输入窗口，请手动点击目标输入框后重试。");
            }
        }

        var error = TypeText(text, pressEnter, charDelayMs, cancellationToken);
        return error is null ? InjectionResult.Ok : InjectionResult.Fail(error);
    }

    private static string? TypeText(string text, bool pressEnter, int charDelayMs, CancellationToken cancellationToken)
    {
        var delay = Math.Clamp(charDelayMs, 0, 100);

        if (delay == 0)
        {
            for (var offset = 0; offset < text.Length; offset += ChunkCharacters)
            {
                cancellationToken.ThrowIfCancellationRequested();
                var count = Math.Min(ChunkCharacters, text.Length - offset);
                var inputs = new NativeMethods.INPUT[count * 2];
                for (var i = 0; i < count; i++)
                {
                    var ch = text[offset + i];
                    inputs[i * 2] = CharacterInput(ch, keyUp: false);
                    inputs[i * 2 + 1] = CharacterInput(ch, keyUp: true);
                }

                var error = Send(inputs);
                if (error is not null)
                {
                    return error;
                }
            }
        }
        else
        {
            foreach (var ch in text)
            {
                cancellationToken.ThrowIfCancellationRequested();
                var error = Send(new[]
                {
                    CharacterInput(ch, keyUp: false),
                    CharacterInput(ch, keyUp: true),
                });
                if (error is not null)
                {
                    return error;
                }

                Thread.Sleep(delay);
            }
        }

        if (pressEnter)
        {
            cancellationToken.ThrowIfCancellationRequested();
            var error = Send(new[]
            {
                VirtualKeyInput(VkReturn, ScanCodeReturn, keyUp: false),
                VirtualKeyInput(VkReturn, ScanCodeReturn, keyUp: true),
            });
            if (error is not null)
            {
                return error;
            }
        }

        return null;
    }

    private static NativeMethods.INPUT CharacterInput(char ch, bool keyUp)
    {
        var flags = NativeMethods.KEYEVENTF_UNICODE | (keyUp ? NativeMethods.KEYEVENTF_KEYUP : 0);
        return new NativeMethods.INPUT
        {
            type = NativeMethods.INPUT_KEYBOARD,
            U = new NativeMethods.InputUnion
            {
                ki = new NativeMethods.KEYBDINPUT
                {
                    wVk = 0,
                    wScan = ch,
                    dwFlags = flags,
                    time = 0,
                    dwExtraInfo = IntPtr.Zero,
                },
            },
        };
    }

    private static NativeMethods.INPUT VirtualKeyInput(ushort virtualKey, ushort scanCode, bool keyUp)
    {
        return new NativeMethods.INPUT
        {
            type = NativeMethods.INPUT_KEYBOARD,
            U = new NativeMethods.InputUnion
            {
                ki = new NativeMethods.KEYBDINPUT
                {
                    wVk = virtualKey,
                    wScan = scanCode,
                    dwFlags = keyUp ? NativeMethods.KEYEVENTF_KEYUP : 0,
                    time = 0,
                    dwExtraInfo = IntPtr.Zero,
                },
            },
        };
    }

    private static string? Send(NativeMethods.INPUT[] inputs)
    {
        var sent = NativeMethods.SendInput((uint)inputs.Length, inputs, Marshal.SizeOf<NativeMethods.INPUT>());
        if (sent == inputs.Length)
        {
            return null;
        }

        var code = Marshal.GetLastWin32Error();
        if (sent == 0 && code == 5)
        {
            return "目标窗口权限高于本程序（例如以管理员身份运行）。请以管理员身份运行 LanScan Bridge 后重试。";
        }

        return $"Windows 拒绝了键盘输入（错误代码 {code}，已发送 {sent}/{inputs.Length} 个事件）。";
    }
}
