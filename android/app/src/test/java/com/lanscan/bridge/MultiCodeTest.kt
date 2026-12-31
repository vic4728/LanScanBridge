package com.lanscan.bridge

import com.lanscan.bridge.scanner.MultiCodeChooser
import com.lanscan.bridge.scanner.NormalizedBox
import com.lanscan.bridge.scanner.ScanDebounce
import com.lanscan.bridge.scanner.ScannedCode
import com.lanscan.bridge.scanner.mapBoxToPreview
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

    @Test
    fun chooserOpensWithEveryVisibleCodeAndKeepsStableOrderAcrossFrames() {
        val chooser = MultiCodeChooser()
        chooser.open(
            listOf(ScannedCode("QR-1", "QR_CODE", qrBox), ScannedCode("BAR-1", "EAN_13", barBox)),
            0.75f,
        )
        assertTrue(chooser.active)
        assertEquals(0.75f, chooser.imageAspect)
        assertEquals(listOf("QR-1", "BAR-1"), chooser.candidates.map { it.code })

        // Camera moves: boxes follow the codes, order stays the same even if ML Kit swaps them.
        val movedQr = NormalizedBox(0.08f, 0.32f, 0.28f, 0.52f)
        val movedBar = NormalizedBox(0.40f, 0.36f, 0.85f, 0.56f)
        assertTrue(chooser.onFrame(listOf(ScannedCode("BAR-1", "EAN_13", movedBar), ScannedCode("QR-1", "QR_CODE", movedQr)), 0.75f))
        assertEquals(listOf("QR-1", "BAR-1"), chooser.candidates.map { it.code })
        assertEquals(movedQr, chooser.candidates[0].box)
        assertEquals(movedBar, chooser.candidates[1].box)
    }

    @Test
    fun singleDroppedFrameDoesNotRemoveAMarker() {
        val chooser = MultiCodeChooser()
        chooser.open(
            listOf(ScannedCode("QR-1", "QR_CODE", qrBox), ScannedCode("BAR-1", "EAN_13", barBox)),
            0.75f,
        )
        // One frame only reports BAR-1; QR-1 lingers at its last box.
        assertTrue(chooser.onFrame(listOf(ScannedCode("BAR-1", "EAN_13", barBox)), 0.75f))
        assertEquals(listOf("QR-1", "BAR-1"), chooser.candidates.map { it.code })
        assertEquals(qrBox, chooser.candidates[0].box)

        // Missing for more than MAX_MISSED_FRAMES frames drops it.
        assertTrue(chooser.onFrame(listOf(ScannedCode("BAR-1", "EAN_13", barBox)), 0.75f))
        assertTrue(chooser.onFrame(listOf(ScannedCode("BAR-1", "EAN_13", barBox)), 0.75f))
        assertTrue(chooser.onFrame(listOf(ScannedCode("BAR-1", "EAN_13", barBox)), 0.75f))
        assertEquals(listOf("BAR-1"), chooser.candidates.map { it.code })
    }

    @Test
    fun chooserClosesWhenAllCodesLeaveTheViewfinder() {
        val chooser = MultiCodeChooser(emptyFramesToDismiss = 3)
        chooser.open(
            listOf(ScannedCode("QR-1", "QR_CODE", qrBox), ScannedCode("BAR-1", "EAN_13", barBox)),
            0.75f,
        )
        // A couple of empty frames (e.g. camera shake) keep the chooser open.
        assertTrue(chooser.onFrame(emptyList(), 0.75f))
        assertTrue(chooser.onFrame(emptyList(), 0.75f))
        assertTrue(chooser.active)
        // Third empty frame dismisses it.
        assertFalse(chooser.onFrame(emptyList(), 0.75f))
        assertFalse(chooser.active)
        assertTrue(chooser.candidates.isEmpty())
        // Further frames stay inactive.
        assertFalse(chooser.onFrame(listOf(ScannedCode("QR-1", "QR_CODE", qrBox)), 0.75f))
    }

    @Test
    fun newCodeInViewJoinsTheChooserAndDuplicatesAreCollapsed() {
        val chooser = MultiCodeChooser()
        chooser.open(
            listOf(
                ScannedCode("QR-1", "QR_CODE", qrBox),
                ScannedCode("QR-1", "QR_CODE", barBox),
                ScannedCode("NO-BOX", "CODE_128", null),
            ),
            0.75f,
        )
        assertEquals(listOf("QR-1"), chooser.candidates.map { it.code })
        assertTrue(chooser.active)

        val third = NormalizedBox(0.60f, 0.60f, 0.80f, 0.80f)
        assertTrue(
            chooser.onFrame(
                listOf(
                    ScannedCode("QR-1", "QR_CODE", qrBox),
                    ScannedCode("BAR-1", "EAN_13", barBox),
                    ScannedCode("PDF-1", "PDF_417", third),
                ),
                0.75f,
            )
        )
        assertEquals(listOf("QR-1", "BAR-1", "PDF-1"), chooser.candidates.map { it.code })
    }

    @Test
    fun openWithoutUsableBoxesStaysInactive() {
        val chooser = MultiCodeChooser()
        chooser.open(listOf(ScannedCode("NO-BOX", "CODE_128", null)), 0.75f)
        assertFalse(chooser.active)
        assertTrue(chooser.candidates.isEmpty())
    }

    @Test
    fun closeResetsEverything() {
        val chooser = MultiCodeChooser()
        chooser.open(
            listOf(ScannedCode("QR-1", "QR_CODE", qrBox), ScannedCode("BAR-1", "EAN_13", barBox)),
            0.75f,
        )
        chooser.close()
        assertFalse(chooser.active)
        assertTrue(chooser.candidates.isEmpty())
        assertFalse(chooser.onFrame(emptyList(), 0.75f))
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
    fun debounceReportsWhileALockedCodeIsStillInView() {
        val debounce = ScanDebounce(intervalMs = 1_500)
        assertFalse(debounce.isHoldingInView(listOf("A")))
        assertEquals("A", debounce.onFrame(listOf("A"), 1_000))
        assertTrue(debounce.isHoldingInView(listOf("A", "B")))
        assertFalse(debounce.isHoldingInView(listOf("B")))

        // Selecting B from the chooser locks B just like a normal accepted scan.
        debounce.noteManual("B", 1_100)
        assertTrue(debounce.isHoldingInView(listOf("B", "C")))
        assertNull(debounce.onFrame(listOf("B", "C"), 1_200))
    }
}
