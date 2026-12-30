using System.Text.Json;
using System.Text.Json.Nodes;

namespace LanScanBridge.Core;

/// <summary>Defensive helpers for reading flat JSON protocol objects.</summary>
public static class Wire
{
    private static readonly JsonSerializerOptions SerializerOptions = new()
    {
        WriteIndented = false,
    };

    public static string Serialize(JsonObject value) => value.ToJsonString(SerializerOptions);

    public static JsonObject? TryParseObject(string json)
    {
        if (string.IsNullOrWhiteSpace(json))
        {
            return null;
        }

        try
        {
            return JsonNode.Parse(json) as JsonObject;
        }
        catch (JsonException)
        {
            return null;
        }
    }

    public static string? GetString(JsonObject obj, string key)
    {
        if (!obj.TryGetPropertyValue(key, out var node) || node is null)
        {
            return null;
        }

        try
        {
            return node is JsonValue value && value.TryGetValue<string>(out var text) ? text : null;
        }
        catch (InvalidOperationException)
        {
            return null;
        }
    }

    public static long? GetLong(JsonObject obj, string key)
    {
        if (!obj.TryGetPropertyValue(key, out var node) || node is null)
        {
            return null;
        }

        try
        {
            return node is JsonValue value && value.TryGetValue<long>(out var number) ? number : null;
        }
        catch (InvalidOperationException)
        {
            return null;
        }
    }

    public static int? GetInt(JsonObject obj, string key)
    {
        var value = GetLong(obj, key);
        return value is >= int.MinValue and <= int.MaxValue ? (int)value.Value : null;
    }

    public static bool? GetBool(JsonObject obj, string key)
    {
        if (!obj.TryGetPropertyValue(key, out var node) || node is null)
        {
            return null;
        }

        try
        {
            return node is JsonValue value && value.TryGetValue<bool>(out var flag) ? flag : null;
        }
        catch (InvalidOperationException)
        {
            return null;
        }
    }
}
