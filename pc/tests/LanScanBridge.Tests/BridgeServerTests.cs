using System.Diagnostics;
using System.Net;
using System.Net.Sockets;
using System.Text;
using System.Text.Json.Nodes;
using LanScanBridge.Core;

namespace LanScanBridge.Tests;

public class BridgeServerTests
{
    [Fact]
    public async Task Udp_discovery_returns_offer_and_reflects_pairing_state()
    {
        await using var harness = new ServerHarness();

        var offer = await ProbeAsync(harness.Server.DiscoveryPort, "phone-1");
        Assert.NotNull(offer);
        Assert.Equal("LSB1", Wire.GetString(offer, "magic"));
        Assert.Equal("offer", Wire.GetString(offer, "type"));
        Assert.Equal(1, Wire.GetInt(offer, "protocol"));
        Assert.Equal("inst-test", Wire.GetString(offer, "instanceId"));
        Assert.Equal("Test-PC", Wire.GetString(offer, "name"));
        Assert.Equal(harness.Server.TcpPort, Wire.GetInt(offer, "port"));
        Assert.False(Wire.GetBool(offer, "paired"));

        var token = TokenHasher.NewToken();
        harness.Repository.UpsertTrustedDevice("phone-1", "Pixel 10", TokenHasher.HashToken(token), 1000);
        Assert.True(Wire.GetBool(await ProbeAsync(harness.Server.DiscoveryPort, "phone-1"), "paired"));
        Assert.False(Wire.GetBool(await ProbeAsync(harness.Server.DiscoveryPort, "phone-2"), "paired"));
    }

    [Fact]
    public async Task Discovery_ignores_malformed_and_foreign_packets()
    {
        await using var harness = new ServerHarness();
        using var udp = new UdpClient(AddressFamily.InterNetwork);
        var endpoint = new IPEndPoint(IPAddress.Loopback, harness.Server.DiscoveryPort);

        foreach (var payload in new[] { "not-json", "{\"magic\":\"NOPE\",\"type\":\"discover\"}", "{\"magic\":\"LSB1\",\"type\":\"discover\",\"protocol\":99,\"deviceId\":\"x\"}" })
        {
            var bytes = Encoding.UTF8.GetBytes(payload);
            await udp.SendAsync(bytes, bytes.Length, endpoint);
        }

        using var cts = new CancellationTokenSource(300);
        await Assert.ThrowsAnyAsync<OperationCanceledException>(async () => await udp.ReceiveAsync(cts.Token));

        // The responder is still healthy after bad input.
        Assert.NotNull(await ProbeAsync(harness.Server.DiscoveryPort, "phone-1"));
    }

    [Fact]
    public async Task Full_flow_pair_scan_rescan_token_authentication_and_reconnect()
    {
        await using var harness = new ServerHarness();
        var clientsChanged = 0;
        harness.Server.ClientsChanged += () => Interlocked.Increment(ref clientsChanged);
        var recordedTcs = new TaskCompletionSource<ScanRecord>(TaskCreationOptions.RunContinuationsAsynchronously);
        harness.Server.ScanRecorded += record => recordedTcs.TrySetResult(record);
        var pairingRequestedTcs = new TaskCompletionSource<string>(TaskCreationOptions.RunContinuationsAsynchronously);
        harness.Server.PairingRequested += name => pairingRequestedTcs.TrySetResult(name);

        string token;
        await using (var peer = await TestPeer.ConnectAsync(harness.Server.TcpPort))
        {
            await peer.SendAsync(Hello("phone-1"));
            var pairRequired = await peer.ReadAsync();
            Assert.Equal("pair_required", Wire.GetString(pairRequired, "type"));
            Assert.Equal("Test-PC", Wire.GetString(pairRequired, "serverName"));
            Assert.Equal("inst-test", Wire.GetString(pairRequired, "instanceId"));
            Assert.Equal("Pixel 10", await pairingRequestedTcs.Task.WaitAsync(TimeSpan.FromSeconds(2)));

            await peer.SendAsync(Scan("early", "EARLY-CODE"));
            var earlyError = await peer.ReadAsync();
            Assert.Equal("error", Wire.GetString(earlyError, "type"));
            Assert.Equal("not_authenticated", Wire.GetString(earlyError, "code"));

            var code = harness.Server.Pairing.GetSnapshot().Code;
            await peer.SendAsync(new JsonObject { ["type"] = "pair", ["code"] = code });
            var pairOk = await peer.ReadAsync();
            Assert.Equal("pair_ok", Wire.GetString(pairOk, "type"));
            Assert.Equal("Test-PC", Wire.GetString(pairOk, "serverName"));
            Assert.Equal("inst-test", Wire.GetString(pairOk, "instanceId"));
            Assert.True(Wire.GetBool(pairOk, "autoEnter"));
            token = Wire.GetString(pairOk, "token") ?? throw new InvalidOperationException("Missing token.");
            Assert.True(token.Length >= 32);
            Assert.Empty(harness.Injector.Calls);
            await WaitUntilAsync(() => harness.Server.GetConnectedClients().Count == 1);
            Assert.Equal("phone-1", harness.Server.GetConnectedClients()[0].DeviceId);
            Assert.Equal("Pixel 10", harness.Server.GetConnectedClients()[0].DeviceName);

            await peer.SendAsync(Scan("scan-1", "HELLO-123", scannedAt: 123456789));
            var ack = await peer.ReadAsync();
            Assert.Equal("scan_ack", Wire.GetString(ack, "type"));
            Assert.Equal("scan-1", Wire.GetString(ack, "scanId"));
            Assert.Equal("ok", Wire.GetString(ack, "status"));
            Assert.True(Wire.GetBool(ack, "injected"));
            Assert.Null(Wire.GetString(ack, "message"));
            var call = Assert.Single(harness.Injector.Calls);
            Assert.Equal(("HELLO-123", true, 0), call);

            var recorded = await recordedTcs.Task.WaitAsync(TimeSpan.FromSeconds(2));
            Assert.Equal("scan-1", recorded.ScanId);
            Assert.Equal("QR_CODE", recorded.Format);
            Assert.Equal(123456789, recorded.ScannedAtMs);

            // A TCP-level retry of the same scan id is acknowledged but never typed twice.
            await peer.SendAsync(Scan("scan-1", "HELLO-123"));
            var duplicate = await peer.ReadAsync();
            Assert.Equal("duplicate", Wire.GetString(duplicate, "status"));
            Assert.False(Wire.GetBool(duplicate, "injected"));
            Assert.NotNull(Wire.GetString(duplicate, "message"));
            Assert.Single(harness.Injector.Calls);
            Assert.Single(harness.Repository.GetRecentScans());

            await peer.SendAsync(new JsonObject { ["type"] = "ping" });
            Assert.Equal("pong", Wire.GetString(await peer.ReadAsync(), "type"));
        }

        await WaitUntilAsync(() => harness.Server.GetConnectedClients().Count == 0);
        Assert.True(Volatile.Read(ref clientsChanged) >= 2);

        // Reconnect with the stored token: no pairing code is needed again.
        Assert.True(Wire.GetBool(await ProbeAsync(harness.Server.DiscoveryPort, "phone-1"), "paired"));
        await using (var peer = await TestPeer.ConnectAsync(harness.Server.TcpPort))
        {
            await peer.SendAsync(Hello("phone-1", token));
            var helloOk = await peer.ReadAsync();
            Assert.Equal("hello_ok", Wire.GetString(helloOk, "type"));
            Assert.Equal("inst-test", Wire.GetString(helloOk, "instanceId"));
            Assert.Null(Wire.GetString(helloOk, "token"));

            await peer.SendAsync(Scan("scan-2", "SECOND-CODE", "EAN_13"));
            var ack = await peer.ReadAsync();
            Assert.Equal("ok", Wire.GetString(ack, "status"));
            Assert.Equal(2, harness.Injector.Calls.Count);
            Assert.Equal("SECOND-CODE", harness.Injector.Calls[1].Text);
        }

        var all = harness.Repository.GetRecentScans();
        Assert.Equal(2, all.Count);
        Assert.Equal("EAN_13", all[0].Format);
        Assert.True(all[0].Injected);
    }

    [Fact]
    public async Task Invalid_token_falls_back_to_pairing()
    {
        await using var harness = new ServerHarness();
        harness.Repository.UpsertTrustedDevice("phone-1", "Pixel 10", TokenHasher.HashToken("real-token"), 1000);

        await using var peer = await TestPeer.ConnectAsync(harness.Server.TcpPort);
        await peer.SendAsync(Hello("phone-1", "wrong-token"));
        var reply = await peer.ReadAsync();
        Assert.Equal("pair_required", Wire.GetString(reply, "type"));
    }

    [Fact]
    public async Task Rapid_repeat_pause_and_custom_settings_flow_through_the_wire_protocol()
    {
        await using var harness = new ServerHarness();
        await using var peer = await TestPeer.ConnectAsync(harness.Server.TcpPort);
        await PairAsync(harness, peer, "phone-1");

        await peer.SendAsync(Scan("a1", "DUP-CODE"));
        Assert.Equal("ok", Wire.GetString(await peer.ReadAsync(), "status"));

        await peer.SendAsync(Scan("a2", "DUP-CODE"));
        var dup = await peer.ReadAsync();
        Assert.Equal("duplicate", Wire.GetString(dup, "status"));
        Assert.False(Wire.GetBool(dup, "injected"));
        Assert.Single(harness.Injector.Calls);

        harness.Time.Advance(TimeSpan.FromMilliseconds(450));
        await peer.SendAsync(Scan("a3", "DUP-CODE"));
        Assert.Equal("ok", Wire.GetString(await peer.ReadAsync(), "status"));
        Assert.Equal(2, harness.Injector.Calls.Count);

        harness.Repository.SaveSettings(new BridgeSettings { InjectionPaused = true });
        await peer.SendAsync(Scan("a4", "PAUSED-CODE", "DATA_MATRIX"));
        var paused = await peer.ReadAsync();
        Assert.Equal("paused", Wire.GetString(paused, "status"));
        Assert.False(Wire.GetBool(paused, "injected"));
        Assert.Equal(2, harness.Injector.Calls.Count);

        harness.Repository.SaveSettings(new BridgeSettings { AutoEnter = false, CharDelayMs = 9 });
        await peer.SendAsync(Scan("a5", "SLOW-CODE"));
        Assert.Equal("ok", Wire.GetString(await peer.ReadAsync(), "status"));
        Assert.Equal(("SLOW-CODE", false, 9), harness.Injector.Calls[2]);

        await peer.SendAsync(Scan("a6", ""));
        var invalid = await peer.ReadAsync();
        Assert.Equal("error", Wire.GetString(invalid, "status"));
        Assert.Equal("a6", Wire.GetString(invalid, "scanId"));
        Assert.Equal(3, harness.Injector.Calls.Count);

        Assert.Equal(5, harness.Repository.GetRecentScans().Count);
    }

    [Fact]
    public async Task Five_wrong_pair_attempts_close_only_that_connection()
    {
        await using var harness = new ServerHarness();
        var code = harness.Server.Pairing.GetSnapshot().Code;
        var wrong = WrongCode(code);

        await using (var peer = await TestPeer.ConnectAsync(harness.Server.TcpPort))
        {
            await peer.SendAsync(Hello("phone-1"));
            Assert.Equal("pair_required", Wire.GetString(await peer.ReadAsync(), "type"));

            for (var attempt = 1; attempt <= 5; attempt++)
            {
                await peer.SendAsync(new JsonObject { ["type"] = "pair", ["code"] = wrong });
                var error = await peer.ReadAsync();
                Assert.Equal("pair_error", Wire.GetString(error, "type"));
                Assert.False(string.IsNullOrWhiteSpace(Wire.GetString(error, "message")));
                Assert.Equal(5 - attempt, Wire.GetInt(error, "attemptsRemaining"));
            }

            Assert.Null(await peer.ReadOrNullAsync());
        }

        // Five failures on one connection do not lock out a legitimate phone on another connection.
        await using (var peer = await TestPeer.ConnectAsync(harness.Server.TcpPort))
        {
            await PeerHelloAsync(peer, "phone-2");
            await peer.SendAsync(new JsonObject { ["type"] = "pair", ["code"] = code });
            var ok = await peer.ReadAsync();
            Assert.Equal("pair_ok", Wire.GetString(ok, "type"));
        }
    }

    [Fact]
    public async Task Repeated_failures_across_connections_trigger_temporary_lockout()
    {
        await using var harness = new ServerHarness();
        var code = harness.Server.Pairing.GetSnapshot().Code;
        var wrong = WrongCode(code);

        await using (var first = await TestPeer.ConnectAsync(harness.Server.TcpPort))
        {
            await first.SendAsync(Hello("attacker"));
            Assert.Equal("pair_required", Wire.GetString(await first.ReadAsync(), "type"));
            for (var i = 0; i < 5; i++)
            {
                await first.SendAsync(new JsonObject { ["type"] = "pair", ["code"] = wrong });
                await first.ReadAsync();
            }

            Assert.Null(await first.ReadOrNullAsync());
        }

        long retryAfterMs;
        await using (var second = await TestPeer.ConnectAsync(harness.Server.TcpPort))
        {
            await second.SendAsync(Hello("attacker"));
            Assert.Equal("pair_required", Wire.GetString(await second.ReadAsync(), "type"));
            JsonObject last = null!;
            for (var i = 0; i < 3; i++)
            {
                await second.SendAsync(new JsonObject { ["type"] = "pair", ["code"] = wrong });
                last = await second.ReadAsync();
            }

            Assert.Equal("pair_error", Wire.GetString(last, "type"));
            retryAfterMs = Wire.GetLong(last, "retryAfterMs") ?? 0;
            Assert.True(retryAfterMs > 0);
        }

        await using (var third = await TestPeer.ConnectAsync(harness.Server.TcpPort))
        {
            await third.SendAsync(Hello("phone-1"));
            Assert.Equal("pair_required", Wire.GetString(await third.ReadAsync(), "type"));
            await third.SendAsync(new JsonObject { ["type"] = "pair", ["code"] = code });
            var locked = await third.ReadAsync();
            Assert.Equal("pair_error", Wire.GetString(locked, "type"));
            Assert.True((Wire.GetLong(locked, "retryAfterMs") ?? 0) > 0);

            harness.Time.Advance(TimeSpan.FromMilliseconds(retryAfterMs + 10));
            await third.SendAsync(new JsonObject { ["type"] = "pair", ["code"] = code });
            var ok = await third.ReadAsync();
            Assert.Equal("pair_ok", Wire.GetString(ok, "type"));
        }
    }

    [Fact]
    public async Task Invalid_initial_messages_are_rejected()
    {
        await using var harness = new ServerHarness();

        await using (var peer = await TestPeer.ConnectAsync(harness.Server.TcpPort))
        {
            await peer.SendAsync(Scan("s1", "CODE"));
            var error = await peer.ReadAsync();
            Assert.Equal("expected_hello", Wire.GetString(error, "code"));
            Assert.Null(await peer.ReadOrNullAsync());
        }

        await using (var peer = await TestPeer.ConnectAsync(harness.Server.TcpPort))
        {
            await peer.SendAsync(new JsonObject
            {
                ["type"] = "hello",
                ["protocol"] = 99,
                ["deviceId"] = "phone-1",
                ["deviceName"] = "Pixel 10",
            });
            var error = await peer.ReadAsync();
            Assert.Equal("bad_hello", Wire.GetString(error, "code"));
            Assert.Null(await peer.ReadOrNullAsync());
        }

        await using (var peer = await TestPeer.ConnectAsync(harness.Server.TcpPort))
        {
            await peer.SendAsync(new JsonObject { ["type"] = "hello", ["protocol"] = 1, ["deviceId"] = "bad id with spaces" });
            var error = await peer.ReadAsync();
            Assert.Equal("bad_hello", Wire.GetString(error, "code"));
        }
    }

    [Fact]
    public async Task Oversized_frame_is_rejected_without_crashing_the_server()
    {
        await using var harness = new ServerHarness();
        await using (var peer = await TestPeer.ConnectAsync(harness.Server.TcpPort))
        {
            var huge = "{\"type\":\"hello\",\"padding\":\"" + new string('x', BridgeConstants.MaxMessageBytes + 100) + "\"}\n";
            await peer.SendRawAsync(huge);
            Assert.Null(await peer.ReadOrNullAsync());
        }

        await using var healthy = await TestPeer.ConnectAsync(harness.Server.TcpPort);
        await PeerHelloAsync(healthy, "phone-1");
    }

    // ------------------------------------------------------------------ helpers

    private static JsonObject Hello(string deviceId, string? token = null)
    {
        var hello = new JsonObject
        {
            ["type"] = "hello",
            ["protocol"] = BridgeConstants.ProtocolVersion,
            ["deviceId"] = deviceId,
            ["deviceName"] = deviceId == "phone-1" ? "Pixel 10" : "Android Device",
            ["appVersion"] = "1.0.0",
        };
        if (token is not null)
        {
            hello["token"] = token;
        }

        return hello;
    }

    private static JsonObject Scan(string scanId, string code, string format = "QR_CODE", long? scannedAt = null)
    {
        var scan = new JsonObject
        {
            ["type"] = "scan",
            ["scanId"] = scanId,
            ["code"] = code,
            ["format"] = format,
        };
        if (scannedAt.HasValue)
        {
            scan["scannedAt"] = scannedAt.Value;
        }

        return scan;
    }

    private static string WrongCode(string code) => code == "000000" ? "111111" : "000000";

    private static async Task PeerHelloAsync(TestPeer peer, string deviceId)
    {
        await peer.SendAsync(Hello(deviceId));
        var reply = await peer.ReadAsync();
        Assert.Equal("pair_required", Wire.GetString(reply, "type"));
    }

    private static async Task PairAsync(ServerHarness harness, TestPeer peer, string deviceId)
    {
        await peer.SendAsync(Hello(deviceId));
        Assert.Equal("pair_required", Wire.GetString(await peer.ReadAsync(), "type"));
        await peer.SendAsync(new JsonObject { ["type"] = "pair", ["code"] = harness.Server.Pairing.GetSnapshot().Code });
        var ok = await peer.ReadAsync();
        Assert.Equal("pair_ok", Wire.GetString(ok, "type"));
    }

    private static async Task<JsonObject?> ProbeAsync(int port, string deviceId)
    {
        using var udp = new UdpClient(AddressFamily.InterNetwork);
        var request = new JsonObject
        {
            ["magic"] = BridgeConstants.DiscoveryMagic,
            ["type"] = "discover",
            ["protocol"] = BridgeConstants.ProtocolVersion,
            ["deviceId"] = deviceId,
            ["deviceName"] = "Pixel 10",
        };
        var payload = Encoding.UTF8.GetBytes(Wire.Serialize(request));
        await udp.SendAsync(payload, payload.Length, new IPEndPoint(IPAddress.Loopback, port));
        using var cts = new CancellationTokenSource(3000);
        var response = await udp.ReceiveAsync(cts.Token);
        return Wire.TryParseObject(Encoding.UTF8.GetString(response.Buffer));
    }

    private static async Task WaitUntilAsync(Func<bool> condition, int timeoutMs = 3000)
    {
        var stopwatch = Stopwatch.StartNew();
        while (!condition())
        {
            if (stopwatch.ElapsedMilliseconds > timeoutMs)
            {
                throw new TimeoutException("Condition was not met in time.");
            }

            await Task.Delay(20);
        }
    }

    private sealed class ServerHarness : IAsyncDisposable
    {
        public TestDatabase Db { get; } = new();
        public ManualTimeProvider Time { get; } = new();
        public FakeInjector Injector { get; } = new();
        public ScanCoordinator Coordinator { get; }
        public BridgeServer Server { get; }
        public BridgeRepository Repository => Db.Repository;

        public ServerHarness()
        {
            Coordinator = new ScanCoordinator(Repository, Injector, Time);
            Server = new BridgeServer(
                Repository,
                Coordinator,
                new BridgeOptions
                {
                    ServerName = "Test-PC",
                    InstanceId = "inst-test",
                    DiscoveryPort = 0,
                    TcpPort = 0,
                },
                Time);
            Server.Start();
        }

        public async ValueTask DisposeAsync()
        {
            await Server.StopAsync();
            Db.Dispose();
        }
    }

    private sealed class TestPeer : IAsyncDisposable
    {
        private readonly TcpClient _client;
        private readonly NetworkStream _stream;
        private readonly JsonLineReader _reader;

        private TestPeer(TcpClient client)
        {
            _client = client;
            _stream = client.GetStream();
            _reader = new JsonLineReader(_stream, BridgeConstants.MaxMessageBytes * 2);
        }

        public static async Task<TestPeer> ConnectAsync(int port)
        {
            var client = new TcpClient { NoDelay = true };
            using var cts = new CancellationTokenSource(3000);
            await client.ConnectAsync(IPAddress.Loopback, port, cts.Token);
            return new TestPeer(client);
        }

        public async Task SendAsync(JsonObject message)
        {
            using var cts = new CancellationTokenSource(3000);
            await JsonLineWriter.WriteObjectAsync(_stream, message, cts.Token);
        }

        public async Task SendRawAsync(string raw)
        {
            var bytes = Encoding.UTF8.GetBytes(raw);
            using var cts = new CancellationTokenSource(3000);
            await _stream.WriteAsync(bytes, cts.Token);
            await _stream.FlushAsync(cts.Token);
        }

        public async Task<JsonObject> ReadAsync(int timeoutMs = 3000)
        {
            using var cts = new CancellationTokenSource(timeoutMs);
            string? line;
            try
            {
                line = await _reader.ReadLineAsync(cts.Token);
            }
            catch (OperationCanceledException)
            {
                throw new TimeoutException("Timed out waiting for a server message.");
            }

            if (line is null)
            {
                throw new EndOfStreamException("The server closed the connection.");
            }

            return Wire.TryParseObject(line) ?? throw new InvalidOperationException("Server sent invalid JSON: " + line);
        }

        public async Task<JsonObject?> ReadOrNullAsync(int timeoutMs = 3000)
        {
            using var cts = new CancellationTokenSource(timeoutMs);
            try
            {
                var line = await _reader.ReadLineAsync(cts.Token);
                return line is null ? null : Wire.TryParseObject(line);
            }
            catch (OperationCanceledException)
            {
                throw new TimeoutException("Timed out waiting for the server to close the connection.");
            }
            catch (IOException)
            {
                return null;
            }
            catch (SocketException)
            {
                return null;
            }
        }

        public ValueTask DisposeAsync()
        {
            _stream.Dispose();
            _client.Dispose();
            return ValueTask.CompletedTask;
        }
    }
}
