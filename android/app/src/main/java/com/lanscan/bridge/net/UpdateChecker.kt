package com.lanscan.bridge.net

import com.lanscan.bridge.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** Latest release metadata published by qr.viclai.top. */
data class UpdateInfo(
    val platform: String,
    val version: String,
    val versionCode: Int,
    val url: String,
    val size: Long,
    val sha256: String,
    val notes: String,
    val mandatory: Boolean,
    val publishedAt: String,
) {
    companion object {
        fun parse(json: String): UpdateInfo {
            val root = JSONObject(json)
            val platform = root.optString("platform", "")
            val version = root.optString("version", "")
            val url = root.optString("url", "")
            val sha256 = root.optString("sha256", "").trim().lowercase()
            if (platform.isEmpty() || version.isEmpty() || url.isEmpty() || sha256.isEmpty()) {
                throw IllegalArgumentException("更新信息缺少必要字段")
            }
            return UpdateInfo(
                platform = platform,
                version = version,
                versionCode = root.optInt("versionCode", 0),
                url = url,
                size = root.optLong("size", 0L),
                sha256 = sha256,
                notes = root.optString("notes", ""),
                mandatory = root.optBoolean("mandatory", false),
                publishedAt = root.optString("publishedAt", ""),
            )
        }
    }
}

object UpdateVersions {
    fun compare(left: String, right: String): Int {
        val a = parts(left)
        val b = parts(right)
        val length = maxOf(a.size, b.size)
        for (index in 0 until length) {
            val x = a.getOrElse(index) { 0 }
            val y = b.getOrElse(index) { 0 }
            if (x != y) return if (x < y) -1 else 1
        }
        return 0
    }

    fun isNewer(candidate: String, current: String): Boolean = compare(candidate, current) > 0

    private fun parts(version: String): List<Int> {
        var text = version.trim().removePrefix("v").removePrefix("V")
        val cut = text.indexOfFirst { it == '-' || it == '+' || it == ' ' }
        if (cut >= 0) text = text.substring(0, cut)
        return text.split('.').map { it.toIntOrNull() ?: 0 }
    }
}

/**
 * Talks to the update service at qr.viclai.top: version check on /api/version/android and APK
 * download from the HTTPS URL in the metadata. Downloaded files are verified against the
 * published SHA-256 before they are handed to the system installer.
 */
class UpdateClient(
    private val baseUrl: String = DEFAULT_BASE_URL,
    private val userAgent: String = "LanScanBridge/${BuildConfig.VERSION_NAME} (Android)",
) {
    suspend fun check(currentVersion: String, currentVersionCode: Int): UpdateInfo? = withContext(Dispatchers.IO) {
        val connection = (URL("${baseUrl.trimEnd('/')}/api/version/android").openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15_000
            readTimeout = 20_000
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", userAgent)
        }
        try {
            val code = connection.responseCode
            if (code !in 200..299) throw IllegalStateException("服务器返回 HTTP $code")
            val text = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val info = UpdateInfo.parse(text)
            val newer = if (info.versionCode > 0 && currentVersionCode > 0) {
                info.versionCode > currentVersionCode
            } else {
                UpdateVersions.isNewer(info.version, currentVersion)
            }
            if (newer) info else null
        } finally {
            connection.disconnect()
        }
    }

    suspend fun download(info: UpdateInfo, destination: File, onProgress: (Int) -> Unit): File = withContext(Dispatchers.IO) {
        val uri = URL(info.url)
        if (uri.protocol != "https") throw IllegalStateException("更新下载地址必须使用 HTTPS")
        destination.parentFile?.mkdirs()
        val part = File(destination.parentFile, destination.name + ".part")
        if (part.exists()) part.delete()

        val connection = (uri.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", userAgent)
        }
        try {
            val code = connection.responseCode
            if (code !in 200..299) throw IllegalStateException("下载失败：HTTP $code")
            val total = connection.contentLengthLong.takeIf { it > 0 } ?: info.size
            val digest = MessageDigest.getInstance("SHA-256")
            var received = 0L
            var lastPercent = -1

            connection.inputStream.use { input ->
                FileOutputStream(part).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        digest.update(buffer, 0, read)
                        received += read
                        if (total > 0) {
                            val percent = ((received * 100) / total).toInt().coerceIn(0, 100)
                            if (percent != lastPercent) {
                                lastPercent = percent
                                onProgress(percent)
                            }
                        }
                    }
                }
            }

            val actual = digest.digest().joinToString("") { byte -> (byte.toInt() and 0xFF).toString(16).padStart(2, '0') }
            if (!actual.equals(info.sha256, ignoreCase = true)) {
                part.delete()
                throw IllegalStateException("升级包校验失败（SHA-256 不匹配），已删除下载文件")
            }

            if (destination.exists()) destination.delete()
            if (!part.renameTo(destination)) {
                part.copyTo(destination, overwrite = true)
                part.delete()
            }
            onProgress(100)
            destination
        } catch (t: Throwable) {
            if (part.exists()) part.delete()
            throw t
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://qr.viclai.top"
    }
}
