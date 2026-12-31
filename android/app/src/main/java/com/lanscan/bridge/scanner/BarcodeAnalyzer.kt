package com.lanscan.bridge.scanner

import android.annotation.SuppressLint
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import java.util.concurrent.Executor

/**
 * CameraX analyzer backed by ML Kit on-device barcode scanning. All common 1D and 2D symbologies
 * are enabled. Every completed frame is reported through [onFrame] on [executor], including
 * frames without any barcode, so callers can distinguish "still in view" from "gone".
 * Each code carries its bounding box normalised to the upright camera frame so the UI can place
 * tappable markers over the preview when several codes are visible at once.
 *
 * Multi-code freeze: when a frame shows two or more distinct codes (and no previously scanned code
 * is being held in view, see [heldCode]), the analyzer starts a short burst over the next frames,
 * keeps the frame with the highest [multiCodeScore] together with a pixel copy of that frame, and
 * reports it once through [onFrozen]. From then on live frames are dropped without decoding (the
 * UI shows the frozen still) until the caller ends the selection via [releaseFrozen] or capture
 * is switched off. That way the picture and the marker positions stay fixed no matter how the
 * phone moves while the user is choosing a code.
 *
 * Single-code confirmation: a frame that decodes only one code is held back by [SingleCodeGate]
 * for a few frames (at least [SingleCodeGate.DEFAULT_MIN_MS]) before it is reported through
 * [onFrame]. ML Kit often reports only one of several visible codes in the first frames, so this
 * short pause lets a multi-code frame take over instead of committing the lone code and disarming
 * single capture. Empty frames and frames containing the held code bypass the gate.
 */
class BarcodeAnalyzer(
    private val executor: Executor,
    private val isActive: () -> Boolean = { true },
    private val heldCode: () -> String? = { null },
    private val onFrame: (FrameScan) -> Unit,
    private val onFrozen: (FrozenMultiFrame) -> Unit,
) : ImageAnalysis.Analyzer {

    private val scanner: BarcodeScanner = BarcodeScanning.getClient(
        BarcodeScannerOptions.Builder()
            .setBarcodeFormats(Barcode.FORMAT_ALL_FORMATS)
            .build()
    )

    private val timer = Handler(Looper.getMainLooper())
    private val picker = MultiCodeFramePicker<RawFrame?>(
        maxFrames = BURST_MAX_FRAMES,
        maxWaitMs = BURST_MAX_WAIT_MS,
    )
    private val singleGate = SingleCodeGate<FrameScan>()

    /** True while a multi-code burst is collecting frames (on the analyzer executor). */
    private var burstActive = false

    /** Incremented whenever a burst starts or ends, so stale timers do not end a newer burst. */
    private var burstToken = 0

    /** True while the picked still frame is frozen and live decoding is paused. */
    private var holding = false

    @SuppressLint("UnsafeOptInUsageError")
    override fun analyze(imageProxy: ImageProxy) {
        if (!isActive()) {
            // Capture key is idle: drop any frozen still and release the frame without decoding.
            resetFrozen()
            imageProxy.close()
            return
        }
        val mediaImage = imageProxy.image
        if (mediaImage == null || holding) {
            // A frozen still is on screen: frames are released without spending CPU on ML Kit.
            imageProxy.close()
            return
        }
        // ML Kit reports bounding boxes in the upright (rotation-applied) image, whose width and
        // height swap when the sensor frame is rotated by 90 or 270 degrees.
        val rotation = imageProxy.imageInfo.rotationDegrees
        val quarterTurn = rotation == 90 || rotation == 270
        val uprightWidth = if (quarterTurn) imageProxy.height else imageProxy.width
        val uprightHeight = if (quarterTurn) imageProxy.width else imageProxy.height
        val input = InputImage.fromMediaImage(mediaImage, rotation)
        scanner.process(input)
            .addOnSuccessListener(executor) { barcodes ->
                onDecoded(imageProxy, barcodes, uprightWidth, uprightHeight)
            }
            .addOnCompleteListener(executor) { imageProxy.close() }
    }

    private fun onDecoded(
        imageProxy: ImageProxy,
        barcodes: List<Barcode>,
        uprightWidth: Int,
        uprightHeight: Int,
    ) {
        val found = ArrayList<ScannedCode>(barcodes.size)
        for (barcode in barcodes) {
            val value = barcode.rawValue?.takeIf { it.isNotEmpty() } ?: continue
            val box = barcode.boundingBox?.let { rect ->
                normalizeBoundingBox(
                    rect.left, rect.top, rect.right, rect.bottom,
                    uprightWidth, uprightHeight,
                )
            }
            found += ScannedCode(value, formatName(barcode.format), box)
        }
        val aspect = if (uprightHeight > 0) uprightWidth.toFloat() / uprightHeight else 1f
        val now = SystemClock.elapsedRealtime()

        if (burstActive) {
            val windowOpen = picker.consider(found, aspect, now) { copyFrame(imageProxy) }
            if (!windowOpen) finishBurst()
            return
        }

        val usable = multiCodeCandidates(found)
        val held = heldCode()
        val suppressed = held != null && found.any { it.code == held }
        if (usable.size >= MultiCodeChooser.MIN_CANDIDATES && !suppressed) {
            singleGate.reset()
            startBurst(found, aspect, now, imageProxy)
            return
        }
        val frame = FrameScan(found, aspect)
        if (found.isEmpty() || suppressed) {
            // No code in view (lets the debounce re-arm) or the held code is still visible (its
            // frames are ignored anyway): report at once without touching the gate.
            singleGate.reset()
            onFrame(frame)
            return
        }
        // A lone code: hold it for a short confirmation so a frame that also shows other codes
        // gets the chance to open the frozen multi-code selection before this code is committed.
        val confirmed = singleGate.consider(frame, now)
        if (confirmed != null) onFrame(confirmed)
    }

    private fun startBurst(
        found: List<ScannedCode>,
        aspect: Float,
        now: Long,
        imageProxy: ImageProxy,
    ) {
        picker.start(now)
        burstActive = true
        val token = ++burstToken
        val windowOpen = picker.consider(found, aspect, now) { copyFrame(imageProxy) }
        if (!windowOpen) {
            finishBurst()
            return
        }
        timer.postDelayed({
            runCatching {
                executor.execute {
                    if (burstActive && burstToken == token) finishBurst()
                }
            }
        }, BURST_MAX_WAIT_MS)
    }

    /** Ends the burst, turns the best frame into an upright still and freezes live decoding. */
    private fun finishBurst() {
        if (!burstActive) return
        burstActive = false
        burstToken += 1
        val picked = picker.finish() ?: return
        val raw = picked.payload ?: return
        holding = true
        val bitmap = rawFrameToBitmap(raw)
        if (bitmap == null) {
            holding = false
            return
        }
        onFrozen(FrozenMultiFrame(picked.candidates, picked.imageAspect, bitmap))
    }

    /** Drops the frozen still and any burst so live decoding resumes on the next frame. */
    private fun resetFrozen() {
        holding = false
        burstActive = false
        burstToken += 1
        picker.reset()
        singleGate.reset()
    }

    /** Called by the UI once the selection overlay is dismissed: resume live decoding. */
    fun releaseFrozen() {
        runCatching { executor.execute { resetFrozen() } }
    }

    fun close() {
        timer.removeCallbacksAndMessages(null)
        burstToken += 1
        burstActive = false
        holding = false
        picker.reset()
        singleGate.reset()
        runCatching { scanner.close() }
    }

    companion object {
        /** Frames collected per multi-code burst before the best one is frozen. */
        const val BURST_MAX_FRAMES = 3

        /** Maximum time a multi-code burst waits for better frames before freezing. */
        const val BURST_MAX_WAIT_MS = 450L

        /** Maps ML Kit's integer format constants to the canonical upper-case names used by the protocol. */
        fun formatName(raw: Int): String = when (raw) {
            Barcode.FORMAT_QR_CODE -> "QR_CODE"
            Barcode.FORMAT_CODE_128 -> "CODE_128"
            Barcode.FORMAT_CODE_39 -> "CODE_39"
            Barcode.FORMAT_CODE_93 -> "CODE_93"
            Barcode.FORMAT_CODABAR -> "CODABAR"
            Barcode.FORMAT_ITF -> "ITF"
            Barcode.FORMAT_EAN_13 -> "EAN_13"
            Barcode.FORMAT_EAN_8 -> "EAN_8"
            Barcode.FORMAT_UPC_A -> "UPC_A"
            Barcode.FORMAT_UPC_E -> "UPC_E"
            Barcode.FORMAT_PDF417 -> "PDF_417"
            Barcode.FORMAT_AZTEC -> "AZTEC"
            Barcode.FORMAT_DATA_MATRIX -> "DATA_MATRIX"
            else -> "UNKNOWN"
        }
    }
}
