package com.lanscan.bridge.scanner

import android.graphics.Bitmap
import androidx.camera.core.ImageProxy

/**
 * A frozen multi-code frame ready for the selection overlay: the candidate codes and their boxes
 * in upright-frame coordinates, plus the upright still image captured from that very same frame
 * so the markers sit exactly on the codes in the picture.
 */
data class FrozenMultiFrame(
    val candidates: List<ScannedCode>,
    val imageAspect: Float,
    val bitmap: Bitmap,
)

/** Raw pixels copied out of a YUV_420_888 [ImageProxy] before the analyzer releases it. */
internal class RawFrame(
    val nv21: ByteArray,
    val width: Int,
    val height: Int,
    val rotationDegrees: Int,
)

/**
 * Copies the luminance and chroma planes of [imageProxy] into a tightly packed NV21 buffer
 * (width and height rounded down to even numbers). Copying is cheap compared with decoding, so it
 * happens while the frame is still held; the pixels are only turned into a Bitmap once the frame
 * has been selected as the best of the burst. Returns null when the frame cannot be read.
 */
internal fun copyFrame(imageProxy: ImageProxy): RawFrame? {
    val planes = imageProxy.planes
    val width = imageProxy.width and 1.inv()
    val height = imageProxy.height and 1.inv()
    if (width < 2 || height < 2 || planes.size < 3) return null
    return try {
        val yPlane = planes[0]
        val uPlane = planes[1]
        val vPlane = planes[2]
        val yBuf = yPlane.buffer
        val uBuf = uPlane.buffer
        val vBuf = vPlane.buffer
        val nv21 = ByteArray(width * height * 3 / 2)
        var pos = 0
        for (row in 0 until height) {
            var idx = row * yPlane.rowStride
            for (col in 0 until width) {
                nv21[pos++] = yBuf.get(idx)
                idx += yPlane.pixelStride
            }
        }
        val chromaWidth = width / 2
        val chromaHeight = height / 2
        for (row in 0 until chromaHeight) {
            var vIdx = row * vPlane.rowStride
            var uIdx = row * uPlane.rowStride
            for (col in 0 until chromaWidth) {
                nv21[pos++] = vBuf.get(vIdx)
                nv21[pos++] = uBuf.get(uIdx)
                vIdx += vPlane.pixelStride
                uIdx += uPlane.pixelStride
            }
        }
        RawFrame(nv21, width, height, imageProxy.imageInfo.rotationDegrees)
    } catch (_: Exception) {
        null
    }
}

/**
 * Converts a copied [RawFrame] into an upright ARGB_8888 [Bitmap] by rotating the pixels clockwise
 * by [RawFrame.rotationDegrees]. ML Kit reports bounding boxes in the same upright orientation,
 * so normalised boxes map straight onto this bitmap. Uses BT.601 YUV -> RGB conversion. Returns
 * null if the bitmap cannot be allocated.
 */
internal fun rawFrameToBitmap(frame: RawFrame): Bitmap? {
    val srcW = frame.width
    val srcH = frame.height
    val nv21 = frame.nv21
    val frameSize = srcW * srcH
    val rotation = ((frame.rotationDegrees % 360) + 360) % 360
    val rotated = rotation == 90 || rotation == 270
    val outW = if (rotated) srcH else srcW
    val outH = if (rotated) srcW else srcH
    val pixels = IntArray(srcW * srcH)
    for (y in 0 until srcH) {
        val yRow = y * srcW
        val chromaRow = frameSize + (y / 2) * srcW
        for (x in 0 until srcW) {
            val luminance = nv21[yRow + x].toInt() and 0xFF
            val chromaIndex = chromaRow + (x / 2) * 2
            val v = (nv21[chromaIndex].toInt() and 0xFF) - 128
            val u = (nv21[chromaIndex + 1].toInt() and 0xFF) - 128
            val r = clampByte(luminance + ((1436 * v) shr 10))
            val g = clampByte(luminance - ((352 * u + 731 * v) shr 10))
            val b = clampByte(luminance + ((1815 * u) shr 10))
            val argb = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            val ox: Int
            val oy: Int
            when (rotation) {
                90 -> {
                    ox = srcH - 1 - y
                    oy = x
                }
                180 -> {
                    ox = srcW - 1 - x
                    oy = srcH - 1 - y
                }
                270 -> {
                    ox = y
                    oy = srcW - 1 - x
                }
                else -> {
                    ox = x
                    oy = y
                }
            }
            pixels[oy * outW + ox] = argb
        }
    }
    return runCatching {
        Bitmap.createBitmap(pixels, outW, outH, Bitmap.Config.ARGB_8888)
    }.getOrNull()
}

private fun clampByte(value: Int): Int = when {
    value < 0 -> 0
    value > 255 -> 255
    else -> value
}
