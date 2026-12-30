using System.Text;

namespace LanScanBridge.Core;

/// <summary>
/// Serialises scan processing: de-duplicates retries and rapid repeats, decides whether the
/// code should be typed, persists the record, and produces the acknowledgement for the phone.
/// </summary>
public sealed class ScanCoordinator
{
    private readonly BridgeRepository _repository;
    private readonly IKeyboardInjector _injector;
    private readonly TimeProvider _timeProvider;
    private readonly SemaphoreSlim _gate = new(1, 1);

    public event Action<ScanRecord>? ScanRecorded;

    public ScanCoordinator(BridgeRepository repository, IKeyboardInjector injector, TimeProvider? timeProvider = null)
    {
        _repository = repository ?? throw new ArgumentNullException(nameof(repository));
        _injector = injector ?? throw new ArgumentNullException(nameof(injector));
        _timeProvider = timeProvider ?? TimeProvider.System;
    }

    public async Task<ScanAck> HandleScanAsync(
        string deviceId,
        string deviceName,
        ScanRequest request,
        CancellationToken cancellationToken = default)
    {
        var scanId = request.ScanId?.Trim() ?? string.Empty;
        if (scanId.Length == 0 || scanId.Length > 64)
        {
            return new ScanAck(scanId, ScanStatus.Error, false, "无效的扫描编号。");
        }

        var code = request.Code ?? string.Empty;
        if (code.Length == 0 || code.Length > BridgeConstants.MaxCodeLength)
        {
            return new ScanAck(scanId, ScanStatus.Error, false, "条码内容为空或超过长度上限。");
        }

        var format = NormalizeFormat(request.Format);
        var normalizedDeviceName = string.IsNullOrWhiteSpace(deviceName) ? "Android 设备" : deviceName.Trim();
        ScanRecord? recorded = null;
        ScanAck ack;

        await _gate.WaitAsync(cancellationToken).ConfigureAwait(false);
        try
        {
            if (_repository.ScanIdExists(scanId))
            {
                return new ScanAck(scanId, ScanStatus.Duplicate, false, "该扫描编号已处理，未重复执行。");
            }

            var now = _timeProvider.GetUtcNow().ToUnixTimeMilliseconds();
            var settings = _repository.LoadSettings();
            string status;
            var injected = false;
            string? message = null;

            if (settings.InjectionPaused)
            {
                status = ScanStatus.Paused;
                message = "电脑端已暂停注入，扫描已记录。";
            }
            else if (settings.DuplicateWindowMs > 0
                && _repository.HasRecentInjectedScan(deviceId, code, now - settings.DuplicateWindowMs))
            {
                status = ScanStatus.Duplicate;
                message = "短时间内重复扫描，已自动抑制。";
            }
            else
            {
                try
                {
                    var result = await _injector
                        .InjectAsync(code, settings.AutoEnter, settings.CharDelayMs, cancellationToken)
                        .ConfigureAwait(false);
                    if (result.Success)
                    {
                        status = ScanStatus.Ok;
                        injected = true;
                    }
                    else
                    {
                        status = ScanStatus.Error;
                        message = result.Error ?? "键盘注入失败。";
                    }
                }
                catch (OperationCanceledException)
                {
                    throw;
                }
                catch (Exception ex)
                {
                    status = ScanStatus.Error;
                    message = "键盘注入失败：" + ex.Message;
                }
            }

            recorded = _repository.InsertScan(
                scanId,
                code,
                format,
                deviceId,
                normalizedDeviceName,
                now,
                status,
                injected,
                request.ScannedAtMs);
            ack = new ScanAck(scanId, status, injected, message);
        }
        finally
        {
            _gate.Release();
        }

        if (recorded is not null)
        {
            ScanRecorded?.Invoke(recorded);
        }

        return ack;
    }

    public static string NormalizeFormat(string? format)
    {
        var raw = format?.Trim() ?? string.Empty;
        if (raw.Length == 0 || raw.Length > 32)
        {
            return "UNKNOWN";
        }

        var builder = new StringBuilder(raw.Length);
        foreach (var ch in raw)
        {
            if (char.IsAsciiLetterOrDigit(ch) || ch is '_' or '-')
            {
                builder.Append(char.ToUpperInvariant(ch));
            }
            else
            {
                return "UNKNOWN";
            }
        }

        return builder.Length == 0 ? "UNKNOWN" : builder.ToString();
    }
}
