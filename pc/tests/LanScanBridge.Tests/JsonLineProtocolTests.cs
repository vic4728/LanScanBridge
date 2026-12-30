using System.Text;
using LanScanBridge.Core;

namespace LanScanBridge.Tests;

public class JsonLineProtocolTests
{
    [Fact]
    public async Task Reads_split_and_coalesced_lines_and_handles_crlf()
    {
        var payload = Encoding.UTF8.GetBytes("{\"a\":1}\r\n{\"b\":2}\n");
        using var stream = new ChunkedStream(payload, chunkSize: 3);
        var reader = new JsonLineReader(stream, 1024);

        Assert.Equal("{\"a\":1}", await reader.ReadLineAsync());
        Assert.Equal("{\"b\":2}", await reader.ReadLineAsync());
        Assert.Null(await reader.ReadLineAsync());
    }

    [Fact]
    public async Task Returns_trailing_line_without_newline_at_eof()
    {
        using var stream = new MemoryStream(Encoding.UTF8.GetBytes("{\"last\":true}"));
        var reader = new JsonLineReader(stream, 1024);
        Assert.Equal("{\"last\":true}", await reader.ReadLineAsync());
        Assert.Null(await reader.ReadLineAsync());
    }

    [Fact]
    public async Task Rejects_lines_over_the_limit()
    {
        var oversized = new string('x', 40) + "\n{\"ok\":1}\n";
        using var stream = new MemoryStream(Encoding.UTF8.GetBytes(oversized));
        var reader = new JsonLineReader(stream, 20);
        await Assert.ThrowsAsync<ProtocolException>(async () => await reader.ReadLineAsync());
    }

    [Fact]
    public void Wire_getters_are_type_safe()
    {
        var obj = Wire.TryParseObject("{\"s\":\"text\",\"n\":42,\"b\":true,\"obj\":{},\"arr\":[]}");
        Assert.NotNull(obj);
        Assert.Equal("text", Wire.GetString(obj, "s"));
        Assert.Null(Wire.GetString(obj, "n"));
        Assert.Null(Wire.GetString(obj, "missing"));
        Assert.Null(Wire.GetString(obj, "obj"));
        Assert.Equal(42, Wire.GetInt(obj, "n"));
        Assert.Equal(42L, Wire.GetLong(obj, "n"));
        Assert.Null(Wire.GetInt(obj, "s"));
        Assert.True(Wire.GetBool(obj, "b"));
        Assert.Null(Wire.GetBool(obj, "n"));
        Assert.Null(Wire.TryParseObject("not json"));
        Assert.Null(Wire.TryParseObject("[1,2,3]"));
    }

    [Fact]
    public async Task WriteObjectAsync_appends_a_single_newline()
    {
        using var stream = new MemoryStream();
        await JsonLineWriter.WriteObjectAsync(stream, new System.Text.Json.Nodes.JsonObject { ["type"] = "ping" });
        var text = Encoding.UTF8.GetString(stream.ToArray());
        Assert.Equal("{\"type\":\"ping\"}\n", text);
    }

    private sealed class ChunkedStream : Stream
    {
        private readonly byte[] _data;
        private readonly int _chunkSize;
        private int _offset;

        public ChunkedStream(byte[] data, int chunkSize)
        {
            _data = data;
            _chunkSize = chunkSize;
        }

        public override bool CanRead => true;
        public override bool CanSeek => false;
        public override bool CanWrite => false;
        public override long Length => throw new NotSupportedException();
        public override long Position { get => throw new NotSupportedException(); set => throw new NotSupportedException(); }

        public override void Flush()
        {
        }

        public override int Read(byte[] buffer, int offset, int count)
        {
            var take = Math.Min(Math.Min(count, _chunkSize), _data.Length - _offset);
            if (take <= 0)
            {
                return 0;
            }

            Array.Copy(_data, _offset, buffer, offset, take);
            _offset += take;
            return take;
        }

        public override ValueTask<int> ReadAsync(Memory<byte> buffer, CancellationToken cancellationToken = default)
        {
            var take = Math.Min(Math.Min(buffer.Length, _chunkSize), _data.Length - _offset);
            if (take <= 0)
            {
                return ValueTask.FromResult(0);
            }

            _data.AsMemory(_offset, take).CopyTo(buffer);
            _offset += take;
            return ValueTask.FromResult(take);
        }

        public override long Seek(long offset, SeekOrigin origin) => throw new NotSupportedException();
        public override void SetLength(long value) => throw new NotSupportedException();
        public override void Write(byte[] buffer, int offset, int count) => throw new NotSupportedException();
    }
}
