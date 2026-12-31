package com.lanscan.bridge

import com.lanscan.bridge.net.UpdateInfo
import com.lanscan.bridge.net.UpdateVersions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateTest {
    @Test
    fun comparesDottedNumericVersions() {
        assertTrue(UpdateVersions.isNewer("1.0.1", "1.0.0"))
        assertFalse(UpdateVersions.isNewer("1.0.0", "1.0.1"))
        assertFalse(UpdateVersions.isNewer("1.0.1", "1.0.1"))
        assertTrue(UpdateVersions.isNewer("1.10.0", "1.9.9"))
        assertTrue(UpdateVersions.isNewer("v2.0", "1.9.9"))
        assertEquals(0, UpdateVersions.compare("1.0.1+build7", "1.0.1"))
    }

    @Test
    fun parsesUpdateMetadata() {
        val json = """
            {
              "platform": "android",
              "version": "1.0.1",
              "versionCode": 2,
              "url": "https://qr.viclai.top/files/android/LanScanBridge-1.0.1.apk",
              "size": 41941413,
              "sha256": "ABC123",
              "notes": "扫码键支持 5 秒锁定连续扫码",
              "mandatory": false,
              "publishedAt": "2026-12-31T09:00:00Z"
            }
        """.trimIndent()

        val info = UpdateInfo.parse(json)
        assertEquals("android", info.platform)
        assertEquals("1.0.1", info.version)
        assertEquals(2, info.versionCode)
        assertEquals("https://qr.viclai.top/files/android/LanScanBridge-1.0.1.apk", info.url)
        assertEquals(41941413L, info.size)
        assertEquals("abc123", info.sha256)
        assertEquals("扫码键支持 5 秒锁定连续扫码", info.notes)
        assertFalse(info.mandatory)
    }

    @Test
    fun rejectsMetadataWithoutRequiredFields() {
        var failed = false
        try {
            UpdateInfo.parse("""{"platform":"android","version":"1.0.1"}""")
        } catch (e: IllegalArgumentException) {
            failed = true
        }
        assertTrue(failed)
    }
}
