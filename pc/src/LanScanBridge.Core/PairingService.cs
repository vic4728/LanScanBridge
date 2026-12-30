using System.Security.Cryptography;

namespace LanScanBridge.Core;

/// <summary>
/// Owns the rotating 6-digit pairing code and issues long-lived per-phone tokens after a
/// successful pairing. Failed attempts are rate limited globally, not just per connection.
/// </summary>
public sealed class PairingService
{
    private const int FailureThreshold = 8;
    private const long FailureWindowMs = 60_000;
    private const long LockoutMs = 60_000;
    public const int MaxAttemptsPerConnection = 5;

    private readonly BridgeRepository _repository;
    private readonly TimeProvider _timeProvider;
    private readonly object _sync = new();
    private readonly Queue<long> _recentFailures = new();
    private readonly TimeSpan _codeLifetime;

    private string _code = string.Empty;
    private long _expiresAtMs;
    private long _lockedUntilMs;

    public PairingService(BridgeRepository repository, TimeProvider? timeProvider = null, TimeSpan? codeLifetime = null)
    {
        _repository = repository ?? throw new ArgumentNullException(nameof(repository));
        _timeProvider = timeProvider ?? TimeProvider.System;
        _codeLifetime = codeLifetime ?? BridgeConstants.PairingCodeLifetime;

        lock (_sync)
        {
            GenerateCodeLocked(NowMs());
        }
    }

    public TimeSpan CodeLifetime => _codeLifetime;

    public PairingSnapshot GetSnapshot()
    {
        lock (_sync)
        {
            var now = NowMs();
            EnsureCodeFreshLocked(now);
            var remaining = (int)Math.Max(0, Math.Ceiling((_expiresAtMs - now) / 1000.0));
            return new PairingSnapshot(_code, _expiresAtMs, remaining);
        }
    }

    public void RegenerateCode()
    {
        lock (_sync)
        {
            GenerateCodeLocked(NowMs());
        }
    }

    public bool TryAuthenticate(string deviceId, string token) => _repository.IsTrusted(deviceId, token);

    public PairResult TryPair(string deviceId, string deviceName, string? code)
    {
        lock (_sync)
        {
            var now = NowMs();
            if (now < _lockedUntilMs)
            {
                var waitMs = _lockedUntilMs - now;
                return new PairResult(
                    false,
                    Error: $"尝试次数过多，请在 {Math.Max(1, (int)Math.Ceiling(waitMs / 1000.0))} 秒后重试。",
                    RetryAfterMs: waitMs,
                    LockedOut: true);
            }

            EnsureCodeFreshLocked(now);
            var supplied = (code ?? string.Empty).Trim();
            var matches = supplied.Length == _code.Length && TokenHasher.FixedTimeEquals(supplied, _code);
            if (!matches)
            {
                while (_recentFailures.Count > 0 && now - _recentFailures.Peek() > FailureWindowMs)
                {
                    _recentFailures.Dequeue();
                }

                _recentFailures.Enqueue(now);
                if (_recentFailures.Count >= FailureThreshold)
                {
                    _recentFailures.Clear();
                    _lockedUntilMs = now + LockoutMs;
                    return new PairResult(
                        false,
                        Error: "尝试次数过多，配对已暂时锁定 60 秒。",
                        RetryAfterMs: LockoutMs,
                        LockedOut: true);
                }

                return new PairResult(false, Error: "配对码不正确，请核对电脑端显示的 6 位配对码。");
            }

            var token = TokenHasher.NewToken();
            var name = string.IsNullOrWhiteSpace(deviceName) ? "Android 设备" : deviceName.Trim();
            _repository.UpsertTrustedDevice(deviceId, name, TokenHasher.HashToken(token), now);
            _recentFailures.Clear();
            GenerateCodeLocked(now);
            return new PairResult(true, Token: token);
        }
    }

    private void EnsureCodeFreshLocked(long nowMs)
    {
        if (string.IsNullOrEmpty(_code) || nowMs >= _expiresAtMs)
        {
            GenerateCodeLocked(nowMs);
        }
    }

    private void GenerateCodeLocked(long nowMs)
    {
        string next;
        do
        {
            next = RandomNumberGenerator.GetInt32(0, 1_000_000).ToString("D6");
        }
        while (next == _code);

        _code = next;
        _expiresAtMs = nowMs + (long)_codeLifetime.TotalMilliseconds;
    }

    private long NowMs() => _timeProvider.GetUtcNow().ToUnixTimeMilliseconds();
}
