using LanScanBridge.Core;
using Microsoft.Data.Sqlite;

namespace LanScanBridge.Tests;

internal sealed class ManualTimeProvider : TimeProvider
{
    private DateTimeOffset _now;

    public ManualTimeProvider(long startUnixMs = 1_800_000_000_000)
    {
        _now = DateTimeOffset.FromUnixTimeMilliseconds(startUnixMs);
    }

    public override DateTimeOffset GetUtcNow() => _now;

    public void Advance(TimeSpan delta) => _now += delta;
}

internal sealed class TestDatabase : IDisposable
{
    private readonly string _directory;

    public string Path { get; }
    public BridgeRepository Repository { get; }

    public TestDatabase()
    {
        _directory = System.IO.Path.Combine(System.IO.Path.GetTempPath(), "lanscanbridge-tests");
        Directory.CreateDirectory(_directory);
        Path = System.IO.Path.Combine(_directory, Guid.NewGuid().ToString("N") + ".db");
        Repository = new BridgeRepository(Path);
        Repository.Initialize();
    }

    public void Dispose()
    {
        SqliteConnection.ClearAllPools();
        foreach (var suffix in new[] { "", "-wal", "-shm" })
        {
            try
            {
                File.Delete(Path + suffix);
            }
            catch (IOException)
            {
            }
        }
    }
}

internal sealed class FakeInjector : IKeyboardInjector
{
    private readonly object _sync = new();
    private readonly List<(string Text, bool Enter, int Delay)> _calls = new();

    public Func<string, InjectionResult>? Behavior { get; set; }

    public IReadOnlyList<(string Text, bool Enter, int Delay)> Calls
    {
        get
        {
            lock (_sync)
            {
                return _calls.ToArray();
            }
        }
    }

    public Task<InjectionResult> InjectAsync(string text, bool pressEnter, int charDelayMs, CancellationToken cancellationToken = default)
    {
        lock (_sync)
        {
            _calls.Add((text, pressEnter, charDelayMs));
        }

        return Task.FromResult(Behavior?.Invoke(text) ?? InjectionResult.Ok);
    }
}
