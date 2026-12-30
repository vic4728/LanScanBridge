package com.lanscan.bridge

import com.lanscan.bridge.net.FormatLabels
import com.lanscan.bridge.net.JsonLineReader
import com.lanscan.bridge.net.Protocol
import com.lanscan.bridge.net.ServerMessage
import com.lanscan.bridge.scanner.ScanDebounce
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.IOException

class ProtocolTest {
    @Test
    fun discoverPacketHasMagicTypeProtocolAndDevice() {
        val json = JSONObject(Protocol.buildDiscover("phone-1", "Pixel 10"))
        assertEquals("LSB1", json.getString("magic"))
        assertEquals("discover", json.getString("type"))
        assertEquals(1, json.getInt("protocol"))
        assertEquals("phone-1", json.getString("deviceId"))
        assertEquals("Pixel 10", json.getString("deviceName"))
    }

    @Test
    fun validOfferIsParsedWithSourceAddress() {
        val offer = Protocol.parseOffer(
            """{"magic":"LSB1","type":"offer","protocol":1,"instanceId":"abc123","name":"OFFICE-PC","port":45679,"paired":true}""",
            "192.168.1.20",
        )
        assertNotNull(offer)
        assertEquals("abc123", offer!!.instanceId)
        assertEquals("OFFICE-PC", offer.name)
        assertEquals(45679, offer.port)
        assertTrue(offer.paired)
        assertEquals("192.168.1.20", offer.address)
    }

    @Test
    fun invalidOffersAreRejected() {
        val valid = mapOf(
            "magic" to "LSB1", "type" to "offer", "protocol" to 1,
            "instanceId" to "abc", "name" to "PC", "port" to 45679, "paired" to false,
        )
        fun json(overrides: Map<String, Any?>) = JSONObject((valid + overrides).filterValues { it != null }).toString()

        assertNull(Protocol.parseOffer("not json", "1.2.3.4"))
        assertNull(Protocol.parseOffer(json(mapOf("magic" to "XXXX")), "1.2.3.4"))
        assertNull(Protocol.parseOffer(json(mapOf("type" to "discover")), "1.2.3.4"))
        assertNull(Protocol.parseOffer(json(mapOf("protocol" to 2)), "1.2.3.4"))
        assertNull(Protocol.parseOffer(json(mapOf("instanceId" to "")), "1.2.3.4"))
        assertNull(Protocol.parseOffer(json(mapOf("port" to 0)), "1.2.3.4"))
        assertNull(Protocol.parseOffer(json(mapOf("port" to 70000)), "1.2.3.4"))
        assertNull(Protocol.parseOffer("[1,2,3]", "1.2.3.4"))

        val fallbackName = Protocol.parseOffer(json(mapOf("name" to "  ")), "1.2.3.4")
        assertEquals("电脑", fallbackName!!.name)
    }

    @Test
    fun helloContainsTokenOnlyWhenPresent() {
        val paired = JSONObject(Protocol.buildHello("d1", "Pixel", "1.0.0", "secret-token"))
        assertEquals("hello", paired.getString("type"))
        assertEquals(1, paired.getInt("protocol"))
        assertEquals("secret-token", paired.getString("token"))
        assertEquals("1.0.0", paired.getString("appVersion"))

        val unpaired = JSONObject(Protocol.buildHello("d1", "Pixel", "1.0.0", null))
        assertFalse(unpaired.has("token"))
    }

    @Test
    fun scanAndPairPacketsAreBuiltCorrectly() {
        val scan = JSONObject(Protocol.buildScan("scan-1", "6901234567890", "EAN_13", 123456L))
        assertEquals("scan", scan.getString("type"))
        assertEquals("scan-1", scan.getString("scanId"))
        assertEquals("6901234567890", scan.getString("code"))
        assertEquals("EAN_13", scan.getString("format"))
        assertEquals(123456L, scan.getLong("scannedAt"))
        assertEquals("pair", JSONObject(Protocol.buildPair("123456")).getString("type"))
        assertEquals("ping", JSONObject(Protocol.buildPing()).getString("type"))
    }

    @Test
    fun serverMessagesAreParsed() {
        val helloOk = Protocol.parseServerMessage("""{"type":"hello_ok","serverName":"PC","instanceId":"id-1","autoEnter":false}""") as ServerMessage.HelloOk
        assertEquals("PC", helloOk.serverName)
        assertEquals("id-1", helloOk.instanceId)
        assertFalse(helloOk.autoEnter)

        val pairRequired = Protocol.parseServerMessage("""{"type":"pair_required","serverName":"OFFICE","instanceId":"id-2"}""") as ServerMessage.PairRequired
        assertEquals("OFFICE", pairRequired.serverName)
        assertEquals("id-2", pairRequired.instanceId)

        val pairOk = Protocol.parseServerMessage("""{"type":"pair_ok","serverName":"OFFICE","instanceId":"i","autoEnter":true,"token":"tok_123"}""") as ServerMessage.PairOk
        assertEquals("tok_123", pairOk.token)
        assertEquals("i", pairOk.instanceId)

        val pairError = Protocol.parseServerMessage("""{"type":"pair_error","message":"wrong","retryAfterMs":0,"attemptsRemaining":3}""") as ServerMessage.PairError
        assertEquals("wrong", pairError.message)
        assertEquals(3, pairError.attemptsRemaining)

        val noRemaining = Protocol.parseServerMessage("""{"type":"pair_error","message":"locked","retryAfterMs":60000}""") as ServerMessage.PairError
        assertNull(noRemaining.attemptsRemaining)
        assertEquals(60000L, noRemaining.retryAfterMs)

        val ack = Protocol.parseServerMessage("""{"type":"scan_ack","scanId":"s1","status":"ok","injected":true}""") as ServerMessage.ScanAck
        assertEquals("s1", ack.scanId)
        assertEquals("ok", ack.status)
        assertTrue(ack.injected)
        assertNull(ack.message)

        val dup = Protocol.parseServerMessage("""{"type":"scan_ack","scanId":"s2","status":"duplicate","injected":false,"message":"重复"}""") as ServerMessage.ScanAck
        assertEquals("duplicate", dup.status)
        assertEquals("重复", dup.message)

        val error = Protocol.parseServerMessage("""{"type":"error","code":"not_authenticated","message":"no"}""") as ServerMessage.ErrorMessage
        assertEquals("not_authenticated", error.code)

        assertEquals(ServerMessage.Pong, Protocol.parseServerMessage("""{"type":"pong"}"""))
        assertEquals(ServerMessage.Unknown("future"), Protocol.parseServerMessage("""{"type":"future"}"""))
    }

    @Test
    fun malformedServerMessagesReturnNull() {
        assertNull(Protocol.parseServerMessage("nope"))
        assertNull(Protocol.parseServerMessage("[]"))
        assertNull(Protocol.parseServerMessage("""{"type":"pair_ok","serverName":"PC"}"""))
        assertNull(Protocol.parseServerMessage("""{"type":"scan_ack","scanId":"s1"}"""))
    }

    @Test
    fun lineReaderHandlesMultipleLinesCrlfAndTrailingLine() {
        val input = ByteArrayInputStream("{\"a\":1}\r\n{\"b\":2}\n{\"c\":3}".toByteArray())
        val reader = JsonLineReader(input, 1024)
        assertEquals("{\"a\":1}", reader.readLine())
        assertEquals("{\"b\":2}", reader.readLine())
        assertEquals("{\"c\":3}", reader.readLine())
        assertNull(reader.readLine())
    }

    @Test
    fun lineReaderRejectsOverlongLine() {
        val input = ByteArrayInputStream(("x".repeat(20) + "\n").toByteArray())
        val reader = JsonLineReader(input, 10)
        try {
            reader.readLine()
            throw AssertionError("Expected IOException")
        } catch (expected: IOException) {
            assertTrue(expected.message!!.contains("上限"))
        }
    }

    @Test
    fun debounceEmitsCodeOnceWhileItStaysInView() {
        val debounce = ScanDebounce(1_000)
        assertEquals("ABC", debounce.onFrame(listOf("ABC"), 1_000))
        assertNull(debounce.onFrame(listOf("ABC"), 1_100))
        // Even when slow frames arrive seconds apart, the code is still in view.
        assertNull(debounce.onFrame(listOf("ABC"), 2_500))
        assertNull(debounce.onFrame(listOf("ABC", "XYZ"), 2_600))

        // Code leaves the view: re-arms only after intervalMs of continuous absence.
        assertNull(debounce.onFrame(emptyList(), 3_000))
        assertNull(debounce.onFrame(emptyList(), 3_500))
        assertNull(debounce.onFrame(emptyList(), 3_800))
        // A frame still showing the code mid-absence resets the absence timer.
        assertNull(debounce.onFrame(listOf("ABC"), 3_900))
        assertNull(debounce.onFrame(emptyList(), 4_000))
        assertNull(debounce.onFrame(emptyList(), 4_900))
        assertNull(debounce.onFrame(emptyList(), 5_000))
        assertEquals("ABC", debounce.onFrame(listOf("ABC"), 5_050))
        assertNull(debounce.onFrame(listOf("ABC"), 5_100))

        // Switching straight to another code while it is absent: accepted after the dwell time.
        assertNull(debounce.onFrame(listOf("XYZ"), 5_200))
        assertNull(debounce.onFrame(listOf("XYZ"), 6_000))
        assertEquals("XYZ", debounce.onFrame(listOf("XYZ"), 6_300))

        // A manually submitted code is not resent by the camera while it stays in view.
        debounce.noteManual("MANUAL-1", 7_000)
        assertNull(debounce.onFrame(listOf("MANUAL-1"), 7_100))
        assertNull(debounce.onFrame(emptyList(), 7_200))
        assertNull(debounce.onFrame(listOf("MANUAL-1"), 7_300))

        // intervalMs = 0 re-arms as soon as a frame without the code is analysed.
        debounce.intervalMs = 0
        debounce.reset()
        assertEquals("A", debounce.onFrame(listOf("A"), 8_000))
        assertNull(debounce.onFrame(emptyList(), 8_001))
        assertNull(debounce.onFrame(emptyList(), 8_002))
        assertEquals("A", debounce.onFrame(listOf("A"), 8_003))
    }

    @Test
    fun formatLabelsAndStatusLabels() {
        assertEquals("QR 二维码", FormatLabels.label("QR_CODE"))
        assertEquals("EAN-13", FormatLabels.label("ean_13"))
        assertEquals("其他条码", FormatLabels.label("SOMETHING_NEW"))
        assertEquals("已键入", FormatLabels.statusLabel("ok"))
        assertEquals("已拦截", FormatLabels.statusLabel("duplicate"))
        assertEquals("已暂停", FormatLabels.statusLabel("paused"))
        assertEquals("未送达", FormatLabels.statusLabel("unsent"))
    }
}
