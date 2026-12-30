package com.lanscan.bridge.net

import org.json.JSONException
import org.json.JSONObject

data class DiscoveryOffer(
    val instanceId: String,
    val name: String,
    val port: Int,
    val paired: Boolean,
    val address: String,
)

sealed interface ServerMessage {
    data class HelloOk(
        val serverName: String,
        val instanceId: String?,
        val autoEnter: Boolean,
    ) : ServerMessage

    data class PairRequired(
        val serverName: String,
        val instanceId: String?,
    ) : ServerMessage

    data class PairOk(
        val serverName: String,
        val instanceId: String?,
        val token: String,
        val autoEnter: Boolean,
    ) : ServerMessage

    data class PairError(
        val message: String,
        val retryAfterMs: Long,
        val attemptsRemaining: Int?,
    ) : ServerMessage

    data class ScanAck(
        val scanId: String,
        val status: String,
        val injected: Boolean,
        val message: String?,
    ) : ServerMessage

    data class ErrorMessage(
        val code: String,
        val message: String,
    ) : ServerMessage

    data object Pong : ServerMessage

    data class Unknown(val type: String) : ServerMessage
}

/** Wire protocol shared with the C# desktop receiver (newline-delimited UTF-8 JSON). */
object Protocol {
    const val MAGIC = "LSB1"
    const val VERSION = 1
    const val DISCOVERY_PORT = 45678
    const val TCP_PORT = 45679
    const val MAX_LINE_BYTES = 64 * 1024
    const val MAX_CODE_LENGTH = 4096
    const val MAX_DEVICE_ID_LENGTH = 64
    const val MAX_DEVICE_NAME_LENGTH = 64
    const val CONNECT_TIMEOUT_MS = 4_000
    const val HEARTBEAT_INTERVAL_MS = 15_000L
    const val HEARTBEAT_TIMEOUT_MS = 8_000L

    fun buildDiscover(deviceId: String, deviceName: String): String = JSONObject().apply {
        put("magic", MAGIC)
        put("type", "discover")
        put("protocol", VERSION)
        put("deviceId", deviceId)
        put("deviceName", deviceName)
    }.toString()

    fun parseOffer(json: String, sourceAddress: String): DiscoveryOffer? {
        return try {
            val obj = JSONObject(json)
            if (obj.optString("magic") != MAGIC || obj.optString("type") != "offer") {
                return null
            }
            if (obj.optInt("protocol", -1) != VERSION) {
                return null
            }
            val instanceId = obj.optString("instanceId").trim()
            if (instanceId.isEmpty() || instanceId.length > 64) {
                return null
            }
            val port = obj.optInt("port", -1)
            if (port !in 1..65535) {
                return null
            }
            val name = obj.optString("name").trim().take(MAX_DEVICE_NAME_LENGTH).ifEmpty { "电脑" }
            DiscoveryOffer(
                instanceId = instanceId,
                name = name,
                port = port,
                paired = obj.optBoolean("paired", false),
                address = sourceAddress,
            )
        } catch (e: JSONException) {
            null
        }
    }

    fun buildHello(deviceId: String, deviceName: String, appVersion: String, token: String?): String =
        JSONObject().apply {
            put("type", "hello")
            put("protocol", VERSION)
            put("deviceId", deviceId)
            put("deviceName", deviceName)
            put("appVersion", appVersion)
            if (!token.isNullOrEmpty()) {
                put("token", token)
            }
        }.toString()

    fun buildPair(code: String): String = JSONObject().apply {
        put("type", "pair")
        put("code", code)
    }.toString()

    fun buildScan(scanId: String, code: String, format: String, scannedAt: Long): String =
        JSONObject().apply {
            put("type", "scan")
            put("scanId", scanId)
            put("code", code)
            put("format", format)
            put("scannedAt", scannedAt)
        }.toString()

    fun buildPing(): String = JSONObject().apply { put("type", "ping") }.toString()

    fun parseServerMessage(json: String): ServerMessage? {
        return try {
            val obj = JSONObject(json)
            when (val type = obj.optString("type")) {
                "hello_ok" -> ServerMessage.HelloOk(
                    serverName = obj.optString("serverName").ifBlank { "电脑" },
                    instanceId = obj.optStringOrNull("instanceId")?.take(64),
                    autoEnter = obj.optBoolean("autoEnter", true),
                )

                "pair_required" -> ServerMessage.PairRequired(
                    serverName = obj.optString("serverName").ifBlank { "电脑" },
                    instanceId = obj.optStringOrNull("instanceId")?.take(64),
                )

                "pair_ok" -> {
                    val token = obj.optStringOrNull("token")?.takeIf { it.isNotEmpty() } ?: return null
                    ServerMessage.PairOk(
                        serverName = obj.optString("serverName").ifBlank { "电脑" },
                        instanceId = obj.optStringOrNull("instanceId")?.take(64),
                        token = token,
                        autoEnter = obj.optBoolean("autoEnter", true),
                    )
                }

                "pair_error" -> ServerMessage.PairError(
                    message = obj.optStringOrNull("message") ?: "配对失败，请重试。",
                    retryAfterMs = obj.optLong("retryAfterMs", 0L),
                    attemptsRemaining = if (obj.has("attemptsRemaining") && !obj.isNull("attemptsRemaining")) {
                        obj.optInt("attemptsRemaining")
                    } else {
                        null
                    },
                )

                "scan_ack" -> {
                    val scanId = obj.optStringOrNull("scanId") ?: return null
                    val status = obj.optStringOrNull("status") ?: return null
                    ServerMessage.ScanAck(
                        scanId = scanId,
                        status = status,
                        injected = obj.optBoolean("injected", false),
                        message = obj.optStringOrNull("message")?.takeIf { it.isNotEmpty() },
                    )
                }

                "error" -> ServerMessage.ErrorMessage(
                    code = obj.optString("code").ifBlank { "error" },
                    message = obj.optString("message").ifBlank { "电脑端返回错误。" },
                )

                "pong" -> ServerMessage.Pong
                else -> ServerMessage.Unknown(type)
            }
        } catch (e: JSONException) {
            null
        }
    }

    private fun JSONObject.optStringOrNull(key: String): String? =
        if (!has(key) || isNull(key)) null else optString(key, "")
}
