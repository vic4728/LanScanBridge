package com.lanscan.bridge.scanner

/**
 * A rectangle normalised to the upright camera frame: every value is 0..1, with x measured from
 * the left edge and y from the top edge.
 */
data class NormalizedBox(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f
}

/** One recognised barcode: raw content, protocol symbology name and its box in the frame. */
data class ScannedCode(
    val code: String,
    val format: String,
    val box: NormalizedBox? = null,
)

/**
 * All codes recognised in one analysed frame, together with the upright frame aspect ratio
 * (width / height), which the UI needs to place markers over the camera preview.
 */
data class FrameScan(
    val codes: List<ScannedCode>,
    val imageAspect: Float,
)

/**
 * A frame with several distinct codes is waiting for the user to tap the one to enter. [candidates]
 * are the codes currently in view, each carrying its box in normalised frame coordinates.
 */
data class MultiSelectUi(
    val imageAspect: Float,
    val candidates: List<ScannedCode>,
)

/**
 * Keeps the set of codes offered for manual selection while several codes are visible at once.
 *
 *  - [open] is called with the codes of the first frame that showed more than one code.
 *  - [onFrame] updates the boxes as the camera moves. A code that is missing from one analysed
 *    frame is kept at its last known box for up to [MAX_MISSED_FRAMES] frames so a single dropped
 *    ML Kit detection does not make its marker flicker.
 *  - Returns false (and closes) once no candidate has been seen for [emptyFramesToDismiss]
 *    consecutive frames, meaning the user moved the camera away from all of them.
 *  - Selection itself is handled by the caller; call [close] afterwards.
 */
class MultiCodeChooser(
    private val emptyFramesToDismiss: Int = DEFAULT_EMPTY_FRAMES,
) {
    private data class Tracked(
        val code: String,
        val format: String,
        val box: NormalizedBox,
        val missed: Int = 0,
    )

    private var tracked: List<Tracked> = emptyList()
    private var emptyFrames = 0

    var active: Boolean = false
        private set

    var imageAspect: Float = DEFAULT_IMAGE_ASPECT
        private set

    val candidates: List<ScannedCode>
        get() = tracked.map { ScannedCode(it.code, it.format, it.box) }

    /** Starts offering the codes of a frame that contains several distinct barcodes. */
    fun open(codes: List<ScannedCode>, aspect: Float) {
        tracked = dedupe(codes)
        imageAspect = aspect
        emptyFrames = 0
        active = tracked.isNotEmpty()
    }

    /**
     * Consumes a later analysed frame. Returns true while the chooser stays active, false when
     * all candidates have left the viewfinder and the chooser was closed.
     */
    fun onFrame(codes: List<ScannedCode>, aspect: Float): Boolean {
        if (!active) return false
        imageAspect = aspect
        val fresh = dedupe(codes)
        if (fresh.isEmpty()) {
            emptyFrames += 1
            if (emptyFrames >= emptyFramesToDismiss) {
                close()
                return false
            }
            return true
        }
        emptyFrames = 0
        val freshByCode = fresh.associateBy { it.code }
        val next = ArrayList<Tracked>(fresh.size + tracked.size)
        val used = HashSet<String>()
        // Keep the existing order for codes that are still visible (stable marker positions),
        // refresh their boxes, and let briefly missing codes linger for a frame or two.
        for (item in tracked) {
            val seen = freshByCode[item.code]
            when {
                seen != null -> {
                    next += Tracked(seen.code, seen.format, seen.box!!, missed = 0)
                    used += seen.code
                }
                item.missed < MAX_MISSED_FRAMES -> {
                    next += item.copy(missed = item.missed + 1)
                    used += item.code
                }
            }
        }
        // Newly appearing codes join at the end.
        for (item in fresh) {
            if (item.code !in used) next += item
        }
        tracked = next
        return true
    }

    /** Ends the selection (user picked a code, capture stopped, or nothing is visible anymore). */
    fun close() {
        active = false
        tracked = emptyList()
        emptyFrames = 0
    }

    private fun dedupe(codes: List<ScannedCode>): List<Tracked> {
        val seen = HashSet<String>()
        val result = ArrayList<Tracked>(codes.size)
        for (item in codes) {
            val box = item.box ?: continue
            if (box.width <= 0f || box.height <= 0f) continue
            if (!seen.add(item.code)) continue
            result += Tracked(item.code, item.format, box)
        }
        return result
    }

    companion object {
        const val DEFAULT_EMPTY_FRAMES = 3
        const val MAX_MISSED_FRAMES = 2
        const val DEFAULT_IMAGE_ASPECT = 3f / 4f
    }
}

/** Pixel position and size of a marker inside the preview view. */
data class PreviewMarker(
    val centerX: Float,
    val centerY: Float,
    val width: Float,
    val height: Float,
)

/**
 * Maps a normalised box from the upright camera frame into preview-view pixels, assuming the
 * preview fills the view with centre-crop scaling (CameraX `PreviewView.ScaleType.FILL_CENTER`):
 * the frame is scaled uniformly so it covers the view and the overflow is split evenly.
 */
fun mapBoxToPreview(
    box: NormalizedBox,
    imageAspect: Float,
    viewWidth: Float,
    viewHeight: Float,
): PreviewMarker {
    val frameWidth = imageAspect.coerceAtLeast(0.01f)
    val frameHeight = 1f
    val scale = maxOf(viewWidth / frameWidth, viewHeight / frameHeight)
    val displayedWidth = frameWidth * scale
    val displayedHeight = frameHeight * scale
    val offsetX = (viewWidth - displayedWidth) / 2f
    val offsetY = (viewHeight - displayedHeight) / 2f
    return PreviewMarker(
        centerX = offsetX + box.centerX * displayedWidth,
        centerY = offsetY + box.centerY * displayedHeight,
        width = box.width * displayedWidth,
        height = box.height * displayedHeight,
    )
}

/**
 * Converts an ML Kit bounding box (pixels of the upright frame) into a [NormalizedBox] clamped to
 * the frame. Returns null when the rectangle lies completely outside the frame.
 */
fun normalizeBoundingBox(
    left: Int,
    top: Int,
    right: Int,
    bottom: Int,
    frameWidth: Int,
    frameHeight: Int,
): NormalizedBox? {
    if (frameWidth <= 0 || frameHeight <= 0) return null
    val l = left.toFloat().coerceIn(0f, frameWidth.toFloat()) / frameWidth
    val t = top.toFloat().coerceIn(0f, frameHeight.toFloat()) / frameHeight
    val r = right.toFloat().coerceIn(0f, frameWidth.toFloat()) / frameWidth
    val b = bottom.toFloat().coerceIn(0f, frameHeight.toFloat()) / frameHeight
    if (r <= l || b <= t) return null
    return NormalizedBox(l, t, r, b)
}
