using System.Collections.Concurrent;
using System.Net;
using System.Net.Sockets;
using System.Text.Json.Nodes;

namespace LanScanBridge.Core;

/// <summary>
/// LAN endpoint of the desktop application. Runs the UDP discovery responder and the TCP
/// scan receiver, and drives the hello / pair / scan state machine for every connection.
/// </summary>
public sealed class BridgeServer : IAsyncDisposable
{
    private enum SessionState
    {
        ExpectHello,
        AwaitingPair,
        Authenticated,
    }

    private readonly BridgeRepository _repository;
    private readonly ScanCoordinator _coordinator;
    private readonly BridgeOptions _options;
    private readonly PairingService _pairing;
    private readonly TimeProvider _timeProvider;
    private readonly object _clientsLock = new();
    private readonly Dictionary<Guid, ConnectedClient> _connected = new();
    private readonly ConcurrentDictionary<Guid, TcpClient> _clients = new();
    private readonly ConcurrentDictionary<Guid, Task> _clientTasks = new();

    private TcpListener? _listener;
    private UdpDiscoveryResponder? _discovery;
    private CancellationTokenSource? _cts;
    private Task? _acceptLoop;
    private bool _started;

    public string ServerName => _options.ServerName;
    public string InstanceId => _options.InstanceId;
    public int DiscoveryPort { get; private set; }
    public int TcpPort { get; private set; }
    public bool IsRunning => _started;
    public PairingService Pairing => _pairing;

    /// <summary>Raised on a background thread whenever an authenticated phone connects or disconnects.</summary>
    public event Action? ClientsChanged;

    /// <summary>Raised on a background thread after a scan has been persisted.</summary>
    public event Action<ScanRecord>? ScanRecorded;

    /// <summary>Raised on a background thread when a phone needs the user to enter the pairing code.</summary>
    public event Action<string>? PairingRequested;

    public BridgeServer(
        BridgeRepository repository,
        ScanCoordinator coordinator,
        BridgeOptions options,
        TimeProvider? timeProvider = null)
    {
        _repository = repository ?? throw new ArgumentNullException(nameof(repository));
        _coordinator = coordinator ?? throw new ArgumentNullException(nameof(coordinator));
        _options = options ?? throw new ArgumentNullException(nameof(options));
        _timeProvider = timeProvider ?? TimeProvider.System;
        _pairing = new PairingService(_repository, _timeProvider);
        _coordinator.ScanRecorded += OnScanRecorded;
    }

    public void Start()
    {
        if (_started)
        {
            return;
        }

        var listener = new TcpListener(IPAddress.Any, _options.TcpPort);
        try
        {
            listener.Start(64);
        }
        catch (Exception ex) when (ex is SocketException or UnauthorizedAccessException)
        {
            listener.Stop();
            throw new BridgeStartupException($"无法监听 TCP 服务端口 {_options.TcpPort}：{ex.Message}", ex);
        }

        var actualTcpPort = ((IPEndPoint)listener.LocalEndpoint).Port;
        var discovery = new UdpDiscoveryResponder(_repository, _options with { TcpPort = actualTcpPort });
        try
        {
            discovery.Start();
        }
        catch
        {
            listener.Stop();
            throw;
        }

        _listener = listener;
        _discovery = discovery;
        TcpPort = actualTcpPort;
        DiscoveryPort = discovery.BoundPort;
        _cts = new CancellationTokenSource();
        var token = _cts.Token;
        _started = true;
        _acceptLoop = Task.Run(() => AcceptLoopAsync(listener, token), CancellationToken.None);
    }

    public async Task StopAsync()
    {
        if (!_started)
        {
            return;
        }

        _started = false;
        var cts = _cts;
        _cts = null;
        try
        {
            cts?.Cancel();
        }
        catch (ObjectDisposedException)
        {
        }

        try
        {
            _listener?.Stop();
        }
        catch (SocketException)
        {
        }

        foreach (var pair in _clients)
        {
            try
            {
                pair.Value.Close();
            }
            catch (Exception)
            {
            }
        }

        if (_acceptLoop is not null)
        {
            try
            {
                await _acceptLoop.ConfigureAwait(false);
            }
            catch (Exception)
            {
            }

            _acceptLoop = null;
        }

        var pending = _clientTasks.Values.ToArray();
        if (pending.Length > 0)
        {
            try
            {
                await Task.WhenAll(pending).WaitAsync(TimeSpan.FromSeconds(3)).ConfigureAwait(false);
            }
            catch (Exception)
            {
            }
        }

        if (_discovery is not null)
        {
            await _discovery.DisposeAsync().ConfigureAwait(false);
            _discovery = null;
        }

        _listener = null;
        var changed = false;
        lock (_clientsLock)
        {
            if (_connected.Count > 0)
            {
                _connected.Clear();
                changed = true;
            }
        }

        if (changed)
        {
            ClientsChanged?.Invoke();
        }

        cts?.Dispose();
    }

    public IReadOnlyList<ConnectedClient> GetConnectedClients()
    {
        lock (_clientsLock)
        {
            return _connected.Values.OrderBy(client => client.ConnectedAt).ToList();
        }
    }

    /// <summary>Closes every active connection that belongs to the given phone (used when revoking trust).</summary>
    public int DisconnectDevice(string deviceId)
    {
        List<Guid> connectionIds;
        lock (_clientsLock)
        {
            connectionIds = _connected.Values
                .Where(client => string.Equals(client.DeviceId, deviceId, StringComparison.Ordinal))
                .Select(client => client.ConnectionId)
                .ToList();
        }

        var closed = 0;
        foreach (var connectionId in connectionIds)
        {
            if (_clients.TryGetValue(connectionId, out var client))
            {
                try
                {
                    client.Close();
                    closed++;
                }
                catch (Exception)
                {
                }
            }
        }

        return closed;
    }

    public ValueTask DisposeAsync() => new(StopAsync());

    public async Task WaitForStopAsync()
    {
        var loop = _acceptLoop;
        if (loop is not null)
        {
            try
            {
                await loop.ConfigureAwait(false);
            }
            catch (Exception)
            {
            }
        }
    }

    private async Task AcceptLoopAsync(TcpListener listener, CancellationToken cancellationToken)
    {
        while (!cancellationToken.IsCancellationRequested)
        {
            TcpClient client;
            try
            {
                client = await listener.AcceptTcpClientAsync(cancellationToken).ConfigureAwait(false);
            }
            catch (OperationCanceledException)
            {
                break;
            }
            catch (ObjectDisposedException)
            {
                break;
            }
            catch (SocketException) when (cancellationToken.IsCancellationRequested)
            {
                break;
            }
            catch (SocketException)
            {
                continue;
            }

            client.NoDelay = true;
            var connectionId = Guid.NewGuid();
            _clients[connectionId] = client;
            var task = Task.Run(() => HandleClientAsync(connectionId, client, cancellationToken), CancellationToken.None);
            _clientTasks[connectionId] = task;
            _ = task.ContinueWith(
                completed => _clientTasks.TryRemove(connectionId, out _),
                CancellationToken.None,
                TaskContinuationOptions.ExecuteSynchronously,
                TaskScheduler.Default);
        }
    }

    private async Task HandleClientAsync(Guid connectionId, TcpClient client, CancellationToken serverToken)
    {
        var remoteAddress = (client.Client.RemoteEndPoint as IPEndPoint)?.Address.ToString() ?? "unknown";
        var registered = false;
        using var linked = CancellationTokenSource.CreateLinkedTokenSource(serverToken);
        var cancellationToken = linked.Token;

        try
        {
            using (client)
            using (var stream = client.GetStream())
            {
                var reader = new JsonLineReader(stream, BridgeConstants.MaxMessageBytes);
                var state = SessionState.ExpectHello;
                var deviceId = string.Empty;
                var deviceName = string.Empty;
                var failedPairAttempts = 0;

                try
                {
                    while (!cancellationToken.IsCancellationRequested)
                    {
                        var idleTimeout = state switch
                        {
                            SessionState.ExpectHello => BridgeConstants.FirstMessageTimeout,
                            SessionState.AwaitingPair => BridgeConstants.PairingIdleTimeout,
                            _ => BridgeConstants.AuthenticatedIdleTimeout,
                        };

                        string? line;
                        using (var readCts = CancellationTokenSource.CreateLinkedTokenSource(cancellationToken))
                        {
                            readCts.CancelAfter(idleTimeout);
                            try
                            {
                                line = await reader.ReadLineAsync(readCts.Token).ConfigureAwait(false);
                            }
                            catch (OperationCanceledException) when (!cancellationToken.IsCancellationRequested)
                            {
                                break;
                            }
                        }

                        if (line is null)
                        {
                            break;
                        }

                        if (string.IsNullOrWhiteSpace(line))
                        {
                            continue;
                        }

                        var message = Wire.TryParseObject(line);
                        if (message is null)
                        {
                            await SendErrorAsync(stream, "bad_json", "消息不是有效的 JSON 对象。", cancellationToken).ConfigureAwait(false);
                            break;
                        }

                        var type = Wire.GetString(message, "type");
                        if (type == "ping")
                        {
                            await SendAsync(stream, new JsonObject { ["type"] = "pong" }, cancellationToken).ConfigureAwait(false);
                            continue;
                        }

                        switch (state)
                        {
                            case SessionState.ExpectHello:
                                if (type != "hello")
                                {
                                    await SendErrorAsync(stream, "expected_hello", "连接后必须先发送 hello 消息。", cancellationToken).ConfigureAwait(false);
                                    return;
                                }

                                if (!TryParseHello(message, out deviceId, out deviceName, out var token, out var helloError))
                                {
                                    await SendErrorAsync(stream, "bad_hello", helloError ?? "hello 消息无效。", cancellationToken).ConfigureAwait(false);
                                    return;
                                }

                                if (!string.IsNullOrEmpty(token) && _pairing.TryAuthenticate(deviceId, token))
                                {
                                    _repository.TouchTrustedDevice(deviceId, deviceName, NowMs());
                                    RegisterClient(connectionId, deviceId, deviceName, remoteAddress);
                                    registered = true;
                                    state = SessionState.Authenticated;
                                    await SendAuthenticatedAsync(stream, "hello_ok", token: null, cancellationToken).ConfigureAwait(false);
                                }
                                else
                                {
                                    state = SessionState.AwaitingPair;
                                    await SendAsync(stream, new JsonObject
                                    {
                                        ["type"] = "pair_required",
                                        ["serverName"] = ServerName,
                                        ["instanceId"] = InstanceId,
                                    }, cancellationToken).ConfigureAwait(false);
                                    PairingRequested?.Invoke(deviceName);
                                }

                                break;

                            case SessionState.AwaitingPair:
                                if (type == "pair")
                                {
                                    var result = _pairing.TryPair(deviceId, deviceName, Wire.GetString(message, "code"));
                                    if (result.Success)
                                    {
                                        failedPairAttempts = 0;
                                        RegisterClient(connectionId, deviceId, deviceName, remoteAddress);
                                        registered = true;
                                        state = SessionState.Authenticated;
                                        await SendAuthenticatedAsync(stream, "pair_ok", result.Token, cancellationToken).ConfigureAwait(false);
                                        continue;
                                    }

                                    failedPairAttempts++;
                                    var remaining = Math.Max(0, PairingService.MaxAttemptsPerConnection - failedPairAttempts);
                                    await SendAsync(stream, new JsonObject
                                    {
                                        ["type"] = "pair_error",
                                        ["message"] = result.Error ?? "配对失败。",
                                        ["retryAfterMs"] = result.RetryAfterMs,
                                        ["attemptsRemaining"] = remaining,
                                    }, cancellationToken).ConfigureAwait(false);

                                    if (failedPairAttempts >= PairingService.MaxAttemptsPerConnection)
                                    {
                                        return;
                                    }

                                    continue;
                                }

                                if (type == "scan")
                                {
                                    await SendErrorAsync(stream, "not_authenticated", "请先完成配对再发送扫描结果。", cancellationToken).ConfigureAwait(false);
                                    continue;
                                }

                                await SendErrorAsync(stream, "unexpected_message", "当前正在等待配对，请发送 pair 消息。", cancellationToken).ConfigureAwait(false);
                                break;

                            case SessionState.Authenticated:
                                if (type == "scan")
                                {
                                    var request = new ScanRequest(
                                        Wire.GetString(message, "scanId") ?? string.Empty,
                                        Wire.GetString(message, "code") ?? string.Empty,
                                        Wire.GetString(message, "format") ?? "UNKNOWN",
                                        Wire.GetLong(message, "scannedAt"));
                                    var ack = await _coordinator
                                        .HandleScanAsync(deviceId, deviceName, request, cancellationToken)
                                        .ConfigureAwait(false);
                                    await SendScanAckAsync(stream, ack, cancellationToken).ConfigureAwait(false);
                                }
                                else if (type is "hello" or "pair")
                                {
                                    await SendErrorAsync(stream, "already_authenticated", "当前连接已完成认证。", cancellationToken).ConfigureAwait(false);
                                }
                                else
                                {
                                    await SendErrorAsync(stream, "unknown_type", $"不支持的消息类型：{type ?? "(null)"}。", cancellationToken).ConfigureAwait(false);
                                }

                                break;
                        }
                    }
                }
                catch (ProtocolException)
                {
                    // An overlong frame is truncated by closing the socket. Sending an error first
                    // would race with TCP RST caused by unread inbound bytes and is not reliable.
                }
            }
        }
        catch (Exception ex) when (ex is IOException or SocketException or ObjectDisposedException or OperationCanceledException)
        {
        }
        finally
        {
            _clients.TryRemove(connectionId, out _);
            if (registered)
            {
                UnregisterClient(connectionId);
            }
        }
    }

    private async Task SendAuthenticatedAsync(Stream stream, string type, string? token, CancellationToken cancellationToken)
    {
        var settings = _repository.LoadSettings();
        var payload = new JsonObject
        {
            ["type"] = type,
            ["serverName"] = ServerName,
            ["instanceId"] = InstanceId,
            ["autoEnter"] = settings.AutoEnter,
        };
        if (token is not null)
        {
            payload["token"] = token;
        }

        await SendAsync(stream, payload, cancellationToken).ConfigureAwait(false);
    }

    private static async Task SendScanAckAsync(Stream stream, ScanAck ack, CancellationToken cancellationToken)
    {
        var payload = new JsonObject
        {
            ["type"] = "scan_ack",
            ["scanId"] = ack.ScanId,
            ["status"] = ack.Status,
            ["injected"] = ack.Injected,
        };
        if (ack.Message is not null)
        {
            payload["message"] = ack.Message;
        }

        await SendAsync(stream, payload, cancellationToken).ConfigureAwait(false);
    }

    private static Task SendErrorAsync(Stream stream, string code, string message, CancellationToken cancellationToken) =>
        SendAsync(stream, new JsonObject
        {
            ["type"] = "error",
            ["code"] = code,
            ["message"] = message,
        }, cancellationToken);

    private static async Task SendAsync(Stream stream, JsonObject payload, CancellationToken cancellationToken)
    {
        using var writeCts = CancellationTokenSource.CreateLinkedTokenSource(cancellationToken);
        writeCts.CancelAfter(TimeSpan.FromSeconds(10));
        await JsonLineWriter.WriteObjectAsync(stream, payload, writeCts.Token).ConfigureAwait(false);
    }

    private static bool TryParseHello(
        JsonObject message,
        out string deviceId,
        out string deviceName,
        out string? token,
        out string? error)
    {
        deviceId = string.Empty;
        deviceName = string.Empty;
        token = null;
        error = null;

        if (Wire.GetInt(message, "protocol") != BridgeConstants.ProtocolVersion)
        {
            error = $"不支持的协议版本，当前服务端协议版本为 {BridgeConstants.ProtocolVersion}。";
            return false;
        }

        var rawId = Wire.GetString(message, "deviceId")?.Trim() ?? string.Empty;
        if (rawId.Length == 0
            || rawId.Length > BridgeConstants.MaxDeviceIdLength
            || !rawId.All(ch => char.IsAsciiLetterOrDigit(ch) || ch is '-' or '_' or '.' or ':'))
        {
            error = "deviceId 缺失或格式无效。";
            return false;
        }

        var rawName = Wire.GetString(message, "deviceName")?.Trim() ?? string.Empty;
        if (rawName.Length > BridgeConstants.MaxDeviceNameLength)
        {
            rawName = rawName[..BridgeConstants.MaxDeviceNameLength];
        }

        if (rawName.Length == 0)
        {
            rawName = "Android 设备";
        }

        var rawToken = Wire.GetString(message, "token");
        if (rawToken is not null && rawToken.Length > 256)
        {
            error = "token 过长。";
            return false;
        }

        deviceId = rawId;
        deviceName = rawName;
        token = rawToken;
        return true;
    }

    private void RegisterClient(Guid connectionId, string deviceId, string deviceName, string remoteAddress)
    {
        lock (_clientsLock)
        {
            _connected[connectionId] = new ConnectedClient(
                connectionId,
                deviceId,
                deviceName,
                remoteAddress,
                _timeProvider.GetUtcNow());
        }

        ClientsChanged?.Invoke();
    }

    private void UnregisterClient(Guid connectionId)
    {
        bool removed;
        lock (_clientsLock)
        {
            removed = _connected.Remove(connectionId);
        }

        if (removed)
        {
            ClientsChanged?.Invoke();
        }
    }

    private void OnScanRecorded(ScanRecord record) => ScanRecorded?.Invoke(record);

    private long NowMs() => _timeProvider.GetUtcNow().ToUnixTimeMilliseconds();
}
