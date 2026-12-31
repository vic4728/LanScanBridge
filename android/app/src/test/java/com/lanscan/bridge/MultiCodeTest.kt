package com.lanscan.bridge

import com.lanscan.bridge.scanner.MultiCodeChooser
import com.lanscan.bridge.scanner.MultiCodeFramePicker
import com.lanscan.bridge.scanner.NormalizedBox
import com.lanscan.bridge.scanner.ScanDebounce
import com.lanscan.bridge.scanner.ScannedCode
import com.lanscan.bridge.scanner.SingleCodeGate
import com.lanscan.bridge.scanner.mapBoxToPreview
import com.lanscan.bridge.scanner.multiCodeCandidates
import com.lanscan.bridge.scanner.multiCodeScore
import com.lanscan.bridge.scanner.normalizeBoundingBox
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MultiCodeTest {
    private val qrBox = NormalizedBox(0.05f, 0.30f, 0.25f, 0.50f)
    private val barBox = NormalizedBox(0.45f, 0.35f, 0.90f, 0.55f)
    private val pdfBox = NormalizedBox(0.60f, 0.60f, 0.80f, 0.80f)
    private val bigQrBox = NormalizedBox(0.02f, 0.20f, 0.42f, 0.60f)
    private val bigBarBox = NormalizedBox(0.45f, 0.20f, 0.98f, 0.70f)

    @Test
    fun pickerKeepsTheFrameWithTheMostRecognisedCodes() {
        val picker = MultiCodeFramePicker<String>(maxFrames = 4, maxWaitMs = 500)
        picker.start(0L)
        assertTrue(picker.consider(listOf(ScannedCode("QR-1", "QR_CODE", qrBox), ScannedCode("BAR-1", "EAN_13", barBox)), 0.75f, 10L) { "two" })
        assertTrue(
            picker.consider(
                listOf(
                    ScannedCode("QR-1", "QR_CODE", qrBox),
                    ScannedCode("BAR-1", "EAN_13", barBox),
                    ScannedCode("PDF-1", "PDF_417", pdfBox),
                ),
                0.75f,
                40L,
            ) { "three" }
        )
        // A later frame with fewer codes must not replace the three-code frame.
        assertTrue(picker.consider(listOf(ScannedCode("QR-1", "QR_CODE", qrBox), ScannedCode("BAR-1", "EAN_13", barBox)), 0.75f, 80L) { "two-again" })

        val picked = picker.finish()
        assertNotNull(picked)
        assertEquals(listOf("QR-1", "BAR-1", "PDF-1"), picked!!.candidates.map { it.code })
        assertEquals("three", picked.payload)
        assertFalse(picker.active)
    }

    @Test
    fun pickerPrefersLargerDetectionAreaWhenCodeCountTiesAndSnapshotsOnlyImprovements() {
        val picker = MultiCodeFramePicker<String>(maxFrames = 5, maxWaitMs = 500)
        var snapshots = 0
        picker.start(0L)
        // Two codes with small boxes.
        assertTrue(picker.consider(listOf(ScannedCode("QR-1", "QR_CODE", qrBox), ScannedCode("BAR-1", "EAN_13", barBox)), 0.75f, 10L) {
            snapshots += 1
            "small"
        })
        // Same two codes, larger boxes (closer / sharper): higher score replaces the best.
        assertTrue(
            picker.consider(
                listOf(ScannedCode("QR-1", "QR_CODE", bigQrBox), ScannedCode("BAR-1", "EAN_13", bigBarBox)),
                0.75f,
                20L,
            ) {
                snapshots += 1
                "big"
            }
        )
        // Worse frame: no pixel snapshot is taken.
        assertTrue(picker.consider(listOf(ScannedCode("QR-1", "QR_CODE", qrBox), ScannedCode("BAR-1", "EAN_13", barBox)), 0.75f, 30L) {
            snapshots += 1
            "worse"
        })

        val picked = picker.finish()
        assertEquals("big", picked!!.payload)
        assertEquals(2, snapshots)
        assertEquals(listOf("QR-1", "BAR-1"), picked.candidates.map { it.code })
    }

    @Test
    fun pickerIgnoresSingleCodeAndDuplicateFrames() {
        val picker = MultiCodeFramePicker<String>(maxFrames = 2, maxWaitMs = 100)
        var snapshots = 0
        picker.start(100L)
        assertTrue(picker.consider(listOf(ScannedCode("NO-BOX", "CODE_128", null)), 0.75f, 105L) {
            snapshots += 1
            "boxless"
        })
        // A duplicate reading collapses to one usable code, so it is not a multi-code frame.
        assertFalse(
            picker.consider(
                listOf(ScannedCode("QR-1", "QR_CODE", qrBox), ScannedCode("QR-1", "QR_CODE", barBox)),
                0.75f,
                110L,
            ) {
                snapshots += 1
                "duplicate"
            }
        )
        assertNull(picker.finish())
        assertEquals(0, snapshots)
    }

    @Test
    fun pickerFinishesOnMaxWaitAndKeepsTheFirstOfEqualFrames() {
        val picker = MultiCodeFramePicker<String>(maxFrames = 5, maxWaitMs = 300)
        picker.start(1_000L)
        val frame = listOf(ScannedCode("QR-1", "QR_CODE", qrBox), ScannedCode("BAR-1", "EAN_13", barBox))
        assertTrue(picker.consider(frame, 0.75f, 1_050L) { "one" })
        assertTrue(picker.consider(frame, 0.75f, 1_299L) { "two" })
        assertFalse(picker.isComplete(1_299L))
        assertTrue(picker.isComplete(1_300L))

        // Equal scores do not replace the current best; the window still ends at the deadline.
        val picked = picker.finish()
        assertEquals("one", picked!!.payload)
        assertFalse(picker.active)
    }

    @Test
    fun chooserFreezesCandidatesAndStaysUntilClosed() {
        val chooser = MultiCodeChooser()
        chooser.open(
            listOf(
                ScannedCode("QR-1", "QR_CODE", qrBox),
                ScannedCode("QR-1", "QR_CODE", barBox),
                ScannedCode("BAR-1", "EAN_13", pdfBox),
                ScannedCode("NO-BOX", "CODE_128", null),
            ),
            0.75f,
        )
        assertTrue(chooser.active)
        assertEquals(0.75f, chooser.imageAspect)
        assertEquals(listOf("QR-1", "BAR-1"), chooser.candidates.map { it.code })
        // The first reading's box wins for duplicates; box-less readings never become markers.
        assertEquals(qrBox, chooser.candidates[0].box)
        assertEquals(pdfBox, chooser.candidates[1].box)
        assertEquals(2, chooser.candidates.size)
    }

    @Test
    fun chooserWithFewerThanTwoUsableCodesStaysInactive() {
        val chooser = MultiCodeChooser()
        chooser.open(listOf(ScannedCode("QR-1", "QR_CODE", qrBox), ScannedCode("NO-BOX", "CODE_128", null)), 0.75f)
        assertFalse(chooser.active)
        assertTrue(chooser.candidates.isEmpty())
    }

    @Test
    fun chooserCloseResetsEverything() {
        val chooser = MultiCodeChooser()
        chooser.open(
            listOf(ScannedCode("QR-1", "QR_CODE", qrBox), ScannedCode("BAR-1", "EAN_13", barBox)),
            0.75f,
        )
        chooser.close()
        assertFalse(chooser.active)
        assertTrue(chooser.candidates.isEmpty())
        assertEquals(3f / 4f, chooser.imageAspect)
    }

    @Test
    fun scorePrefersMoreCodesThenLargerArea() {
        assertEquals(0f, multiCodeScore(listOf(ScannedCode("QR-1", "QR_CODE", qrBox))), 0.0001f)

        val two = multiCodeScore(listOf(ScannedCode("QR-1", "QR_CODE", qrBox), ScannedCode("BAR-1", "EAN_13", barBox)))
        val three = multiCodeScore(
            listOf(
                ScannedCode("QR-1", "QR_CODE", qrBox),
                ScannedCode("BAR-1", "EAN_13", barBox),
                ScannedCode("PDF-1", "PDF_417", pdfBox),
            )
        )
        val bigger = multiCodeScore(
            listOf(ScannedCode("QR-1", "QR_CODE", bigQrBox), ScannedCode("BAR-1", "EAN_13", bigBarBox))
        )
        assertTrue(three > two)
        assertTrue(bigger > two)

        val candidates = multiCodeCandidates(
            listOf(
                ScannedCode("QR-1", "QR_CODE", qrBox),
                ScannedCode("QR-1", "QR_CODE", barBox),
                ScannedCode("BAR-1", "EAN_13", barBox),
                ScannedCode("NO-BOX", "CODE_128", null),
            )
        )
        assertEquals(listOf("QR-1", "BAR-1"), candidates.map { it.code })
    }

    @Test
    fun boxMappingMatchesCentreCroppedPortraitPreview() {
        // Portrait frame aspect 3:4 (0.75) shown in a 1080 x 2000 preview with FILL_CENTER:
        // scale = max(1080 / 0.75, 2000) = 2000, displayed 1500 x 2000, centred with x offset -210.
        val centre = NormalizedBox(0.45f, 0.45f, 0.55f, 0.55f)
        val mapped = mapBoxToPreview(centre, 0.75f, 1080f, 2000f)
        assertEquals(540f, mapped.centerX, 0.01f)
        assertEquals(1000f, mapped.centerY, 0.01f)
        assertEquals(150f, mapped.width, 0.01f)
        assertEquals(200f, mapped.height, 0.01f)

        // The QR marker in the sample layout (left third, middle height) and the barcode marker
        // (right side) land on opposite halves of the preview.
        val left = mapBoxToPreview(NormalizedBox(0.05f, 0.30f, 0.25f, 0.50f), 0.75f, 1080f, 2000f)
        val right = mapBoxToPreview(NormalizedBox(0.45f, 0.35f, 0.90f, 0.55f), 0.75f, 1080f, 2000f)
        assertEquals(-210f + 0.15f * 1500f, left.centerX, 0.01f)
        assertEquals(0.40f * 2000f, left.centerY, 0.01f)
        assertEquals(-210f + 0.675f * 1500f, right.centerX, 0.01f)
        assertEquals(0.45f * 2000f, right.centerY, 0.01f)
    }

    @Test
    fun boxMappingFillsWidthForALandscapePreview() {
        // Landscape 4:3 frame (aspect 1.333) in a 1600 x 600 preview: width-bound scale = 1200.
        val mapped = mapBoxToPreview(NormalizedBox(0.25f, 0.25f, 0.75f, 0.75f), 4f / 3f, 1600f, 600f)
        assertEquals(800f, mapped.centerX, 0.01f)
        assertEquals(300f, mapped.centerY, 0.01f)
        assertEquals(800f, mapped.width, 0.01f)
        assertEquals(600f, mapped.height, 0.01f)
    }

    @Test
    fun boundingBoxNormalisationClampsAndSkipsDegenerateRects() {
        val box = normalizeBoundingBox(64, 48, 128, 96, 320, 240)
        assertNotNull(box)
        assertEquals(0.2f, box!!.left, 0.0001f)
        assertEquals(0.2f, box.top, 0.0001f)
        assertEquals(0.4f, box.right, 0.0001f)
        assertEquals(0.4f, box.bottom, 0.0001f)

        // Partly outside the frame is clamped.
        val clamped = normalizeBoundingBox(-20, -10, 400, 300, 320, 240)
        assertEquals(NormalizedBox(0f, 0f, 1f, 1f), clamped)

        // Completely outside or empty is rejected.
        assertNull(normalizeBoundingBox(320, 10, 400, 80, 320, 240))
        assertNull(normalizeBoundingBox(100, 100, 100, 120, 320, 240))
        assertNull(normalizeBoundingBox(0, 0, 10, 10, 0, 240))
    }

    @Test
    fun singleCodeGateHoldsTheFirstLoneFrameUntilAConfirmationFrame() {
        val gate = SingleCodeGate<String>(minFrames = 2, minMs = 100)
        assertFalse(gate.hasPending)
        // The first lone-code frame is held back so a multi-code frame can still take over.
        assertNull(gate.consider("lone-1", 1_000))
        assertTrue(gate.hasPending)
        // A second frame after the confirmation window reports the latest frame and starts over.
        assertEquals("lone-2", gate.consider("lone-2", 1_120))
        assertFalse(gate.hasPending)
        assertNull(gate.consider("next-lone-1", 1_200))
    }

    @Test
    fun singleCodeGateKeepsWaitingUntilTheConfirmationTimeElapses() {
        val gate = SingleCodeGate<String>(minFrames = 2, minMs = 100)
        assertNull(gate.consider("f1", 0))
        // Enough frames, but a 30 fps burst is still too fast to rule out another code showing up.
        assertNull(gate.consider("f2", 33))
        assertNull(gate.consider("f3", 66))
        assertNull(gate.consider("f4", 99))
        assertEquals("f5", gate.consider("f5", 100))
        assertFalse(gate.hasPending)
    }

    @Test
    fun singleCodeGateDropsPendingFrameOnReset() {
        val gate = SingleCodeGate<String>(minFrames = 2, minMs = 0)
        assertNull(gate.consider("A", 10))
        assertTrue(gate.hasPending)
        gate.reset()
        assertFalse(gate.hasPending)
        // After a reset (multi-code frame / capture stopped) the next lone code needs confirming again.
        assertNull(gate.consider("A", 20))
        assertEquals("A", gate.consider("A", 30))
    }

    @Test
    fun debounceReportsWhileALockedCodeIsStillInView() {
        val debounce = ScanDebounce(intervalMs = 1_500)
        assertNull(debounce.heldCode)
        assertFalse(debounce.isHoldingInView(listOf("A")))
        assertEquals("A", debounce.onFrame(listOf("A"), 1_000))
        assertEquals("A", debounce.heldCode)
        assertTrue(debounce.isHoldingInView(listOf("A", "B")))
        assertFalse(debounce.isHoldingInView(listOf("B")))

        // Selecting B from the chooser locks B just like a normal accepted scan.
        debounce.noteManual("B", 1_100)
        assertEquals("B", debounce.heldCode)
        assertTrue(debounce.isHoldingInView(listOf("B", "C")))
        assertNull(debounce.onFrame(listOf("B", "C"), 1_200))

        debounce.reset()
        assertNull(debounce.heldCode)
    }
}
