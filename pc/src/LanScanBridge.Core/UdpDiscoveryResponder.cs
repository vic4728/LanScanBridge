using System.Net;
using System.Net.Sockets;
using System.Text;
using System.Text.Json.Nodes;

namespace LanScanBridge.Core;

/// <summary>
/// Answers UDP discovery probes from phones on the same LAN. The offer contains the TCP
/// endpoint and whether this phone is already paired; the pairing code is never broadcast.
/// </summary>
public sealed class UdpDiscoveryResponder : IAsyncDisposable
{
    private readonly BridgeRepository _repository;
    private readonly BridgeOptions _options;
    private Socket? _socket;
    private CancellationTokenSource? _cts;
    private Task? _loop;

    public int BoundPort { get; private set; }

    public UdpDiscoveryResponder(BridgeRepository repository, BridgeOptions options)
    {
        _repository = repository;
        _options = options;
    }

    public void Start()
    {
        if (_socket is not null)
        {
            return;
        }

        var socket = new Socket(AddressFamily.InterNetwork, SocketType.Dgram, ProtocolType.Udp);
        try
        {
            if (OperatingSystem.IsWindows())
            {
                socket.ExclusiveAddressUse = true;
            }

            socket.EnableBroadcast = true;
            socket.Bind(new IPEndPoint(IPAddress.Any, _options.DiscoveryPort));
        }
        catch (Exception ex) when (ex is SocketException or UnauthorizedAccessException)
        {
            socket.Dispose();
            throw new BridgeStartupException(
                $"无法监听 UDP 发现端口 {_options.DiscoveryPort}：{ex.Message}",
                ex);
        }

        BoundPort = ((IPEndPoint)socket.LocalEndPoint!).Port;
        _socket = socket;
        _cts = new CancellationTokenSource();
        var token = _cts.Token;
        _loop = Task.Run(() => ReceiveLoopAsync(socket, token), CancellationToken.None);
    }

    internal JsonObject? BuildOffer(string? deviceId)
    {
        if (string.IsNullOrWhiteSpace(deviceId) || deviceId.Length > BridgeConstants.MaxDeviceIdLength)
        {
            return null;
        }

        return new JsonObject
        {
            ["magic"] = BridgeConstants.DiscoveryMagic,
            ["type"] = "offer",
            ["protocol"] = BridgeConstants.ProtocolVersion,
            ["instanceId"] = _options.InstanceId,
            ["name"] = _options.ServerName,
            ["port"] = _options.TcpPort,
            ["paired"] = _repository.HasTrustedDevice(deviceId),
        };
    }

    private async Task ReceiveLoopAsync(Socket socket, CancellationToken cancellationToken)
    {
        var buffer = new byte[2048];
        while (!cancellationToken.IsCancellationRequested)
        {
            SocketReceiveFromResult result;
            try
            {
                EndPoint any = new IPEndPoint(IPAddress.Any, 0);
                result = await socket.ReceiveFromAsync(buffer, SocketFlags.None, any, cancellationToken).ConfigureAwait(false);
            }
            catch (OperationCanceledException)
            {
                break;
            }
            catch (ObjectDisposedException)
            {
                break;
            }
            catch (SocketException ex) when (ex.SocketErrorCode is SocketError.ConnectionReset or SocketError.MessageSize or SocketError.TimedOut)
            {
                continue;
            }
            catch (SocketException) when (cancellationToken.IsCancellationRequested)
            {
                break;
            }
            catch (SocketException)
            {
                continue;
            }

            if (result.RemoteEndPoint is not IPEndPoint remote)
            {
                continue;
            }

            JsonObject? request;
            try
            {
                request = Wire.TryParseObject(Encoding.UTF8.GetString(buffer, 0, result.ReceivedBytes));
            }
            catch (Exception)
            {
                continue;
            }

            if (request is null
                || Wire.GetString(request, "magic") != BridgeConstants.DiscoveryMagic
                || Wire.GetString(request, "type") != "discover"
                || Wire.GetInt(request, "protocol") != BridgeConstants.ProtocolVersion)
            {
                continue;
            }

            var offer = BuildOffer(Wire.GetString(request, "deviceId"));
            if (offer is null)
            {
                continue;
            }

            try
            {
                var payload = Encoding.UTF8.GetBytes(Wire.Serialize(offer));
                await socket.SendToAsync(payload, SocketFlags.None, remote, cancellationToken).ConfigureAwait(false);
            }
            catch (SocketException)
            {
                // The phone may have closed its probe socket; the next probe will retry.
            }
            catch (OperationCanceledException)
            {
                break;
            }
        }
    }

    public async ValueTask DisposeAsync()
    {
        var cts = _cts;
        _cts = null;
        if (cts is not null)
        {
            try
            {
                cts.Cancel();
            }
            catch (ObjectDisposedException)
            {
            }
        }

        _socket?.Dispose();
        _socket = null;
        if (_loop is not null)
        {
            try
            {
                await _loop.ConfigureAwait(false);
            }
            catch (Exception)
            {
            }

            _loop = null;
        }

        cts?.Dispose();
    }
}
