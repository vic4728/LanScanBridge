package com.lanscan.bridge.scanner

import android.annotation.SuppressLint
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage

/** One recognised barcode: raw content plus the canonical symbology name used by the protocol. */
data class ScannedCode(val code: String, val format: String)

/**
 * CameraX analyzer backed by ML Kit on-device barcode scanning. All common 1D and 2D symbologies
 * are enabled. Every completed frame is reported through [onFrame] on ML Kit's callback thread,
 * including frames without any barcode, so callers can distinguish "still in view" from "gone".
 */
class BarcodeAnalyzer(
    private val isActive: () -> Boolean = { true },
    private val onFrame: (List<ScannedCode>) -> Unit,
) : ImageAnalysis.Analyzer {

    private val scanner: BarcodeScanner = BarcodeScanning.getClient(
        BarcodeScannerOptions.Builder()
            .setBarcodeFormats(Barcode.FORMAT_ALL_FORMATS)
            .build()
    )

    @SuppressLint("UnsafeOptInUsageError")
    override fun analyze(imageProxy: ImageProxy) {
        val mediaImage = imageProxy.image
        if (mediaImage == null || !isActive()) {
            // Capture key is idle: release the frame without spending CPU on ML Kit.
            imageProxy.close()
            return
        }
        val input = InputImage.fromMediaImage(mediaImage, imageProxy.imageInfo.rotationDegrees)
        scanner.process(input)
            .addOnSuccessListener { barcodes ->
                val found = ArrayList<ScannedCode>(barcodes.size)
                for (barcode in barcodes) {
                    val value = barcode.rawValue?.takeIf { it.isNotEmpty() } ?: continue
                    found += ScannedCode(value, formatName(barcode.format))
                }
                onFrame(found)
            }
            .addOnCompleteListener { imageProxy.close() }
    }

    fun close() {
        runCatching { scanner.close() }
    }

    companion object {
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
