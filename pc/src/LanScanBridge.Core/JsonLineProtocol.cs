using System.Text;
using System.Text.Json.Nodes;

namespace LanScanBridge.Core;

public sealed class ProtocolException : Exception
{
    public ProtocolException(string message) : base(message)
    {
    }
}

/// <summary>
/// Reads newline-delimited UTF-8 JSON messages. A line larger than the configured limit is
/// rejected without buffering it, which keeps a misbehaving peer from exhausting memory.
/// </summary>
public sealed class JsonLineReader
{
    private readonly Stream _stream;
    private readonly int _maxLineBytes;
    private readonly byte[] _readBuffer = new byte[4096];
    private readonly MemoryStream _line = new();
    private int _position;
    private int _length;
    private bool _eof;

    public JsonLineReader(Stream stream, int maxLineBytes = BridgeConstants.MaxMessageBytes)
    {
        _stream = stream ?? throw new ArgumentNullException(nameof(stream));
        if (maxLineBytes <= 0)
        {
            throw new ArgumentOutOfRangeException(nameof(maxLineBytes));
        }

        _maxLineBytes = maxLineBytes;
    }

    public async ValueTask<string?> ReadLineAsync(CancellationToken cancellationToken = default)
    {
        while (true)
        {
            if (_position < _length)
            {
                var newline = Array.IndexOf(_readBuffer, (byte)'\n', _position, _length - _position);
                if (newline >= 0)
                {
                    var count = newline - _position;
                    if (_line.Length + count > _maxLineBytes)
                    {
                        throw new ProtocolException("消息长度超过上限。");
                    }

                    _line.Write(_readBuffer, _position, count);
                    _position = newline + 1;
                    return TakeLine();
                }

                var remaining = _length - _position;
                if (_line.Length + remaining > _maxLineBytes)
                {
                    throw new ProtocolException("消息长度超过上限。");
                }

                _line.Write(_readBuffer, _position, remaining);
                _position = _length;
            }

            if (_eof)
            {
                return _line.Length == 0 ? null : TakeLine();
            }

            _length = await _stream.ReadAsync(_readBuffer.AsMemory(), cancellationToken).ConfigureAwait(false);
            _position = 0;
            if (_length == 0)
            {
                _eof = true;
            }
        }
    }

    private string TakeLine()
    {
        var bytes = _line.ToArray();
        _line.SetLength(0);
        var length = bytes.Length;
        if (length > 0 && bytes[length - 1] == (byte)'\r')
        {
            length--;
        }

        return Encoding.UTF8.GetString(bytes, 0, length);
    }
}

public static class JsonLineWriter
{
    public static async Task WriteObjectAsync(Stream stream, JsonObject value, CancellationToken cancellationToken = default)
    {
        var payload = Encoding.UTF8.GetBytes(Wire.Serialize(value) + "\n");
        await stream.WriteAsync(payload, cancellationToken).ConfigureAwait(false);
        await stream.FlushAsync(cancellationToken).ConfigureAwait(false);
    }
}
