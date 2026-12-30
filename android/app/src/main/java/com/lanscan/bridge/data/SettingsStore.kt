package com.lanscan.bridge.data

import android.content.Context
import android.os.Build
import java.util.UUID

data class AppSettings(
    val deviceName: String,
    val soundEnabled: Boolean,
    val vibrationEnabled: Boolean,
    val autoConnect: Boolean,
    val duplicateIntervalMs: Long,
)

class SettingsStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("lanscan_settings", Context.MODE_PRIVATE)

    val deviceId: String
        get() {
            prefs.getString(KEY_DEVICE_ID, null)?.let { return it }
            val created = UUID.randomUUID().toString()
            prefs.edit().putString(KEY_DEVICE_ID, created).apply()
            return created
        }

    var deviceName: String
        get() = sanitizeDeviceName(prefs.getString(KEY_DEVICE_NAME, null) ?: Build.MODEL.orEmpty())
        set(value) {
            prefs.edit().putString(KEY_DEVICE_NAME, sanitizeDeviceName(value)).apply()
        }

    var soundEnabled: Boolean
        get() = prefs.getBoolean(KEY_SOUND, true)
        set(value) {
            prefs.edit().putBoolean(KEY_SOUND, value).apply()
        }

    var vibrationEnabled: Boolean
        get() = prefs.getBoolean(KEY_VIBRATION, true)
        set(value) {
            prefs.edit().putBoolean(KEY_VIBRATION, value).apply()
        }

    var autoConnect: Boolean
        get() = prefs.getBoolean(KEY_AUTO_CONNECT, true)
        set(value) {
            prefs.edit().putBoolean(KEY_AUTO_CONNECT, value).apply()
        }

    var duplicateIntervalMs: Long
        get() = prefs.getLong(KEY_DUPLICATE_INTERVAL, DEFAULT_DUPLICATE_INTERVAL_MS)
            .takeIf { it in ALLOWED_DUPLICATE_INTERVALS } ?: DEFAULT_DUPLICATE_INTERVAL_MS
        set(value) {
            val safe = value.takeIf { it in ALLOWED_DUPLICATE_INTERVALS } ?: DEFAULT_DUPLICATE_INTERVAL_MS
            prefs.edit().putLong(KEY_DUPLICATE_INTERVAL, safe).apply()
        }

    fun snapshot(): AppSettings = AppSettings(
        deviceName = deviceName,
        soundEnabled = soundEnabled,
        vibrationEnabled = vibrationEnabled,
        autoConnect = autoConnect,
        duplicateIntervalMs = duplicateIntervalMs,
    )

    companion object {
        const val DEFAULT_DUPLICATE_INTERVAL_MS = 1_000L
        val ALLOWED_DUPLICATE_INTERVALS = setOf(500L, 1_000L, 2_000L)

        fun sanitizeDeviceName(raw: String): String {
            val cleaned = raw.trim().filter { !it.isISOControl() }.take(48)
            return cleaned.ifEmpty { "Android 手机" }
        }

        private const val KEY_DEVICE_ID = "device_id"
        private const val KEY_DEVICE_NAME = "device_name"
        private const val KEY_SOUND = "sound_enabled"
        private const val KEY_VIBRATION = "vibration_enabled"
        private const val KEY_AUTO_CONNECT = "auto_connect"
        private const val KEY_DUPLICATE_INTERVAL = "duplicate_interval_ms"
    }
}
