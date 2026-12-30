using System.Globalization;
using Microsoft.Data.Sqlite;

namespace LanScanBridge.Core;

/// <summary>
/// SQLite persistence for desktop settings, trusted phones and scan history.
/// Every operation uses a short-lived pooled connection so the repository is safe to call
/// from the network threads and the UI thread at the same time.
/// </summary>
public sealed class BridgeRepository
{
    private const string DefaultDeviceName = "Android 设备";

    private readonly string _connectionString;

    public string DbPath { get; }

    public BridgeRepository(string dbPath)
    {
        if (string.IsNullOrWhiteSpace(dbPath))
        {
            throw new ArgumentException("Database path is required.", nameof(dbPath));
        }

        DbPath = Path.GetFullPath(dbPath);
        var directory = Path.GetDirectoryName(DbPath);
        if (!string.IsNullOrEmpty(directory))
        {
            Directory.CreateDirectory(directory);
        }

        _connectionString = new SqliteConnectionStringBuilder
        {
            DataSource = DbPath,
            Mode = SqliteOpenMode.ReadWriteCreate,
            Cache = SqliteCacheMode.Shared,
            DefaultTimeout = 5,
            Pooling = true,
        }.ToString();
    }

    public static string DefaultDbPath => Path.Combine(
        Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),
        "LanScanBridge",
        "bridge.db");

    public void Initialize()
    {
        using var connection = Open();
        using var command = connection.CreateCommand();
        command.CommandText = """
            PRAGMA journal_mode = WAL;
            PRAGMA synchronous = NORMAL;

            CREATE TABLE IF NOT EXISTS settings (
                key TEXT PRIMARY KEY,
                value TEXT NOT NULL
            );

            CREATE TABLE IF NOT EXISTS trusted_devices (
                device_id TEXT PRIMARY KEY,
                device_name TEXT NOT NULL,
                token_hash TEXT NOT NULL,
                paired_at INTEGER NOT NULL,
                last_seen_at INTEGER NULL
            );

            CREATE TABLE IF NOT EXISTS scans (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                scan_id TEXT NOT NULL UNIQUE,
                code TEXT NOT NULL,
                format TEXT NOT NULL,
                device_id TEXT NOT NULL,
                device_name TEXT NOT NULL,
                received_at INTEGER NOT NULL,
                status TEXT NOT NULL,
                injected INTEGER NOT NULL,
                scanned_at INTEGER NULL
            );

            CREATE INDEX IF NOT EXISTS idx_scans_received_at ON scans(received_at DESC);
            CREATE INDEX IF NOT EXISTS idx_scans_device_code_time ON scans(device_id, code, received_at);
            """;
        command.ExecuteNonQuery();
    }

    private SqliteConnection Open()
    {
        var connection = new SqliteConnection(_connectionString);
        connection.Open();
        return connection;
    }

    // ---------------------------------------------------------------- settings

    public string? GetSetting(string key)
    {
        using var connection = Open();
        using var command = connection.CreateCommand();
        command.CommandText = "SELECT value FROM settings WHERE key = $key;";
        command.Parameters.AddWithValue("$key", key);
        return command.ExecuteScalar() as string;
    }

    public void SetSetting(string key, string value)
    {
        using var connection = Open();
        using var command = connection.CreateCommand();
        command.CommandText = """
            INSERT INTO settings (key, value) VALUES ($key, $value)
            ON CONFLICT(key) DO UPDATE SET value = excluded.value;
            """;
        command.Parameters.AddWithValue("$key", key);
        command.Parameters.AddWithValue("$value", value);
        command.ExecuteNonQuery();
    }

    public string GetOrCreateInstanceId()
    {
        var existing = GetSetting("instanceId");
        if (!string.IsNullOrWhiteSpace(existing))
        {
            return existing;
        }

        var created = Guid.NewGuid().ToString("N");
        SetSetting("instanceId", created);
        return created;
    }

    public BridgeSettings LoadSettings()
    {
        var values = new Dictionary<string, string>(StringComparer.Ordinal);
        using (var connection = Open())
        using (var command = connection.CreateCommand())
        {
            command.CommandText = "SELECT key, value FROM settings;";
            using var reader = command.ExecuteReader();
            while (reader.Read())
            {
                values[reader.GetString(0)] = reader.GetString(1);
            }
        }

        var defaults = new BridgeSettings();
        return new BridgeSettings
        {
            AutoEnter = ReadBool(values, "autoEnter", defaults.AutoEnter),
            CharDelayMs = ReadInt(values, "charDelayMs", defaults.CharDelayMs),
            InjectionPaused = ReadBool(values, "injectionPaused", defaults.InjectionPaused),
            RedirectFocus = ReadBool(values, "redirectFocus", defaults.RedirectFocus),
            MinimizeToTray = ReadBool(values, "minimizeToTray", defaults.MinimizeToTray),
            DuplicateWindowMs = ReadInt(values, "duplicateWindowMs", defaults.DuplicateWindowMs),
        }.Normalize();
    }

    public void SaveSettings(BridgeSettings settings)
    {
        var normalized = settings.Normalize();
        var values = new (string Key, string Value)[]
        {
            ("autoEnter", normalized.AutoEnter ? "true" : "false"),
            ("charDelayMs", normalized.CharDelayMs.ToString(CultureInfo.InvariantCulture)),
            ("injectionPaused", normalized.InjectionPaused ? "true" : "false"),
            ("redirectFocus", normalized.RedirectFocus ? "true" : "false"),
            ("minimizeToTray", normalized.MinimizeToTray ? "true" : "false"),
            ("duplicateWindowMs", normalized.DuplicateWindowMs.ToString(CultureInfo.InvariantCulture)),
        };

        using var connection = Open();
        using var transaction = connection.BeginTransaction();
        foreach (var (key, value) in values)
        {
            using var command = connection.CreateCommand();
            command.Transaction = transaction;
            command.CommandText = """
                INSERT INTO settings (key, value) VALUES ($key, $value)
                ON CONFLICT(key) DO UPDATE SET value = excluded.value;
                """;
            command.Parameters.AddWithValue("$key", key);
            command.Parameters.AddWithValue("$value", value);
            command.ExecuteNonQuery();
        }

        transaction.Commit();
    }

    // --------------------------------------------------------- trusted devices

    public void UpsertTrustedDevice(string deviceId, string deviceName, string tokenHash, long pairedAtMs)
    {
        using var connection = Open();
        using var command = connection.CreateCommand();
        command.CommandText = """
            INSERT INTO trusted_devices (device_id, device_name, token_hash, paired_at, last_seen_at)
            VALUES ($deviceId, $deviceName, $tokenHash, $pairedAt, $pairedAt)
            ON CONFLICT(device_id) DO UPDATE SET
                device_name = excluded.device_name,
                token_hash = excluded.token_hash,
                paired_at = excluded.paired_at,
                last_seen_at = excluded.last_seen_at;
            """;
        command.Parameters.AddWithValue("$deviceId", deviceId);
        command.Parameters.AddWithValue("$deviceName", deviceName);
        command.Parameters.AddWithValue("$tokenHash", tokenHash);
        command.Parameters.AddWithValue("$pairedAt", pairedAtMs);
        command.ExecuteNonQuery();
    }

    public bool IsTrusted(string deviceId, string token)
    {
        if (string.IsNullOrEmpty(deviceId) || string.IsNullOrEmpty(token))
        {
            return false;
        }

        using var connection = Open();
        using var command = connection.CreateCommand();
        command.CommandText = "SELECT token_hash FROM trusted_devices WHERE device_id = $deviceId;";
        command.Parameters.AddWithValue("$deviceId", deviceId);
        var storedHash = command.ExecuteScalar() as string;
        return TokenHasher.VerifyToken(token, storedHash ?? string.Empty);
    }

    public bool HasTrustedDevice(string deviceId)
    {
        if (string.IsNullOrEmpty(deviceId))
        {
            return false;
        }

        using var connection = Open();
        using var command = connection.CreateCommand();
        command.CommandText = "SELECT 1 FROM trusted_devices WHERE device_id = $deviceId LIMIT 1;";
        command.Parameters.AddWithValue("$deviceId", deviceId);
        return command.ExecuteScalar() is not null;
    }

    public void TouchTrustedDevice(string deviceId, string deviceName, long seenAtMs)
    {
        using var connection = Open();
        using var command = connection.CreateCommand();
        command.CommandText = """
            UPDATE trusted_devices
            SET device_name = $deviceName, last_seen_at = $seenAt
            WHERE device_id = $deviceId;
            """;
        command.Parameters.AddWithValue("$deviceId", deviceId);
        command.Parameters.AddWithValue("$deviceName", string.IsNullOrWhiteSpace(deviceName) ? DefaultDeviceName : deviceName);
        command.Parameters.AddWithValue("$seenAt", seenAtMs);
        command.ExecuteNonQuery();
    }

    public IReadOnlyList<TrustedDevice> GetTrustedDevices()
    {
        var result = new List<TrustedDevice>();
        using var connection = Open();
        using var command = connection.CreateCommand();
        command.CommandText = """
            SELECT device_id, device_name, paired_at, last_seen_at
            FROM trusted_devices
            ORDER BY COALESCE(last_seen_at, paired_at) DESC;
            """;
        using var reader = command.ExecuteReader();
        while (reader.Read())
        {
            result.Add(new TrustedDevice(
                reader.GetString(0),
                reader.GetString(1),
                reader.GetInt64(2),
                reader.IsDBNull(3) ? null : reader.GetInt64(3)));
        }

        return result;
    }

    public bool RevokeTrustedDevice(string deviceId)
    {
        using var connection = Open();
        using var command = connection.CreateCommand();
        command.CommandText = "DELETE FROM trusted_devices WHERE device_id = $deviceId;";
        command.Parameters.AddWithValue("$deviceId", deviceId);
        return command.ExecuteNonQuery() > 0;
    }

    // -------------------------------------------------------------- scan log

    public bool ScanIdExists(string scanId)
    {
        using var connection = Open();
        using var command = connection.CreateCommand();
        command.CommandText = "SELECT 1 FROM scans WHERE scan_id = $scanId LIMIT 1;";
        command.Parameters.AddWithValue("$scanId", scanId);
        return command.ExecuteScalar() is not null;
    }

    public bool HasRecentInjectedScan(string deviceId, string code, long sinceMs)
    {
        using var connection = Open();
        using var command = connection.CreateCommand();
        command.CommandText = """
            SELECT 1 FROM scans
            WHERE device_id = $deviceId AND code = $code AND injected = 1 AND received_at >= $since
            LIMIT 1;
            """;
        command.Parameters.AddWithValue("$deviceId", deviceId);
        command.Parameters.AddWithValue("$code", code);
        command.Parameters.AddWithValue("$since", sinceMs);
        return command.ExecuteScalar() is not null;
    }

    public ScanRecord InsertScan(
        string scanId,
        string code,
        string format,
        string deviceId,
        string deviceName,
        long receivedAtMs,
        string status,
        bool injected,
        long? scannedAtMs)
    {
        using var connection = Open();
        using var command = connection.CreateCommand();
        command.CommandText = """
            INSERT INTO scans (scan_id, code, format, device_id, device_name, received_at, status, injected, scanned_at)
            VALUES ($scanId, $code, $format, $deviceId, $deviceName, $receivedAt, $status, $injected, $scannedAt);
            SELECT last_insert_rowid();
            """;
        command.Parameters.AddWithValue("$scanId", scanId);
        command.Parameters.AddWithValue("$code", code);
        command.Parameters.AddWithValue("$format", format);
        command.Parameters.AddWithValue("$deviceId", deviceId);
        command.Parameters.AddWithValue("$deviceName", deviceName);
        command.Parameters.AddWithValue("$receivedAt", receivedAtMs);
        command.Parameters.AddWithValue("$status", status);
        command.Parameters.AddWithValue("$injected", injected ? 1 : 0);
        command.Parameters.AddWithValue("$scannedAt", scannedAtMs.HasValue ? scannedAtMs.Value : DBNull.Value);

        var id = Convert.ToInt64(command.ExecuteScalar(), CultureInfo.InvariantCulture);
        return new ScanRecord(id, scanId, code, format, deviceId, deviceName, receivedAtMs, status, injected, scannedAtMs);
    }

    public IReadOnlyList<ScanRecord> GetRecentScans(int limit = 200)
    {
        var result = new List<ScanRecord>();
        using var connection = Open();
        using var command = connection.CreateCommand();
        command.CommandText = """
            SELECT id, scan_id, code, format, device_id, device_name, received_at, status, injected, scanned_at
            FROM scans
            ORDER BY id DESC
            LIMIT $limit;
            """;
        command.Parameters.AddWithValue("$limit", Math.Clamp(limit, 1, 5000));
        using var reader = command.ExecuteReader();
        while (reader.Read())
        {
            result.Add(new ScanRecord(
                reader.GetInt64(0),
                reader.GetString(1),
                reader.GetString(2),
                reader.GetString(3),
                reader.GetString(4),
                reader.GetString(5),
                reader.GetInt64(6),
                reader.GetString(7),
                reader.GetInt64(8) != 0,
                reader.IsDBNull(9) ? null : reader.GetInt64(9)));
        }

        return result;
    }

    public ScanStats GetStats(long sinceMs)
    {
        using var connection = Open();
        using var command = connection.CreateCommand();
        command.CommandText = """
            SELECT
                COUNT(*) AS total,
                COALESCE(SUM(CASE WHEN status = 'ok' THEN 1 ELSE 0 END), 0) AS injected,
                COALESCE(SUM(CASE WHEN status = 'duplicate' THEN 1 ELSE 0 END), 0) AS duplicate,
                COALESCE(SUM(CASE WHEN status = 'paused' THEN 1 ELSE 0 END), 0) AS paused,
                COALESCE(SUM(CASE WHEN status = 'error' THEN 1 ELSE 0 END), 0) AS error
            FROM scans
            WHERE received_at >= $since;
            """;
        command.Parameters.AddWithValue("$since", sinceMs);
        using var reader = command.ExecuteReader();
        if (!reader.Read())
        {
            return new ScanStats(0, 0, 0, 0, 0);
        }

        return new ScanStats(
            reader.GetInt32(0),
            reader.GetInt32(1),
            reader.GetInt32(2),
            reader.GetInt32(3),
            reader.GetInt32(4));
    }

    public int DeleteAllScans()
    {
        using var connection = Open();
        using var command = connection.CreateCommand();
        command.CommandText = "DELETE FROM scans;";
        return command.ExecuteNonQuery();
    }

    // ---------------------------------------------------------------- parsing

    private static bool ReadBool(IReadOnlyDictionary<string, string> values, string key, bool fallback) =>
        values.TryGetValue(key, out var raw) && bool.TryParse(raw, out var parsed) ? parsed : fallback;

    private static int ReadInt(IReadOnlyDictionary<string, string> values, string key, int fallback) =>
        values.TryGetValue(key, out var raw) && int.TryParse(raw, NumberStyles.Integer, CultureInfo.InvariantCulture, out var parsed)
            ? parsed
            : fallback;
}
