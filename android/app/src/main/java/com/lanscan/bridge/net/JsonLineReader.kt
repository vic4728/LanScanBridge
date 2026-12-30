package com.lanscan.bridge.net

import java.io.IOException
import java.io.InputStream

/**
 * Reads newline-delimited UTF-8 frames with a hard upper bound per frame.
 * Works on plain JVM streams, which keeps it unit-testable without Android.
 */
class JsonLineReader(
    private val input: InputStream,
    private val maxBytes: Int = Protocol.MAX_LINE_BYTES,
) {
    private val buffer = ByteArray(maxBytes)

    @Throws(IOException::class)
    fun readLine(): String? {
        var length = 0
        while (true) {
            val value = input.read()
            if (value == -1) {
                return if (length == 0) null else String(buffer, 0, trimCarriageReturn(length), Charsets.UTF_8)
            }
            if (value == '\n'.code) {
                return String(buffer, 0, trimCarriageReturn(length), Charsets.UTF_8)
            }
            if (length >= maxBytes) {
                throw IOException("消息长度超过上限")
            }
            buffer[length++] = value.toByte()
        }
    }

    private fun trimCarriageReturn(length: Int): Int =
        if (length > 0 && buffer[length - 1] == '\r'.code.toByte()) length - 1 else length
}
