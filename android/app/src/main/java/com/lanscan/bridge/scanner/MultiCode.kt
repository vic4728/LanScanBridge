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
 * The still frame picked among a burst of multi-code frames, ready to be frozen on screen.
 * [candidates] are the distinct codes the picked frame showed, [payload] is the captured pixels
 * belonging to that same frame and [score] is its [multiCodeScore].
 */
data class MultiCodeFrame<T>(
    val candidates: List<ScannedCode>,
    val imageAspect: Float,
    val payload: T,
    val score: Float,
)

/** Score bonus per recognised code, so a frame with more codes always beats one with fewer. */
private const val CODE_SCORE = 1000f

/**
 * Returns the distinct codes of [codes] that carry a usable bounding box (non-empty content and a
 * positive-area rectangle), keeping the first occurrence of duplicates.
 */
fun multiCodeCandidates(codes: List<ScannedCode>): List<ScannedCode> {
    val seen = HashSet<String>()
    val result = ArrayList<ScannedCode>(codes.size)
    for (item in codes) {
        val box = item.box ?: continue
        if (box.width <= 0f || box.height <= 0f) continue
        if (!seen.add(item.code)) continue
        result += item
    }
    return result
}

/**
 * Recognition score of a frame used to keep the most reliable still. Frames with fewer than two
 * usable codes score 0 (not eligible as a multi-code still). Otherwise the number of distinct
 * recognised codes dominates, and the summed bounding-box area breaks ties in favour of the frame
 * where the codes were seen larger (closer / sharper, which decodes more reliably).
 */
fun multiCodeScore(codes: List<ScannedCode>): Float {
    val usable = multiCodeCandidates(codes)
    if (usable.size < MultiCodeChooser.MIN_CANDIDATES) return 0f
    var area = 0f
    for (item in usable) {
        val box = item.box ?: continue
        area += box.width * box.height
    }
    return usable.size * CODE_SCORE + area
}

/**
 * Watches a short burst of analysed frames that show several codes and keeps the single frame
 * with the highest [multiCodeScore]. Callers pass a `snapshot` lambda that is only invoked when a
 * frame becomes the new best, so frames that do not improve the score never pay the cost of
 * copying their pixels.
 *
 *  - [start] opens a burst; [consider] consumes each following frame and returns whether the
 *    window is still open (bounded by [maxFrames] and [maxWaitMs]).
 *  - [finish] ends the burst and returns the best frame seen, or null when no frame showed at
 *    least two usable codes. [reset] discards the burst without producing a frame.
 */
class MultiCodeFramePicker<T>(
    private val maxFrames: Int = DEFAULT_MAX_FRAMES,
    private val maxWaitMs: Long = DEFAULT_MAX_WAIT_MS,
) {
    private var best: MultiCodeFrame<T>? = null
    private var frames = 0
    private var startedAtMs = 0L

    var active: Boolean = false
        private set

    /** Starts a new burst at [nowMs] (a monotonic clock in milliseconds). */
    fun start(nowMs: Long) {
        active = true
        frames = 0
        startedAtMs = nowMs
        best = null
    }

    /**
     * Consumes one frame of the burst. Frames without at least two usable codes never replace the
     * current best. Returns true while the burst window (frame count / elapsed time) is still open.
     */
    fun consider(
        codes: List<ScannedCode>,
        aspect: Float,
        nowMs: Long,
        snapshot: () -> T,
    ): Boolean {
        if (!active) return false
        frames += 1
        val usable = multiCodeCandidates(codes)
        if (usable.size >= MultiCodeChooser.MIN_CANDIDATES) {
            val score = multiCodeScore(usable)
            val current = best
            if (current == null || score > current.score) {
                best = MultiCodeFrame(usable, aspect, snapshot(), score)
            }
        }
        return !isComplete(nowMs)
    }

    /** True once the burst window is closed at [nowMs] (enough frames or enough time elapsed). */
    fun isComplete(nowMs: Long): Boolean =
        active && (frames >= maxFrames || nowMs - startedAtMs >= maxWaitMs)

    /** Ends the burst and returns the best frame, or null when no frame showed several codes. */
    fun finish(): MultiCodeFrame<T>? {
        val picked = best
        active = false
        frames = 0
        best = null
        return picked
    }

    /** Abandons the current burst without returning anything. */
    fun reset() {
        active = false
        frames = 0
        best = null
    }

    companion object {
        const val DEFAULT_MAX_FRAMES = 3
        const val DEFAULT_MAX_WAIT_MS = 300L
    }
}

/**
 * Holds a lone-code frame back for a short confirmation window so a frame showing several codes
 * can take over before a single-code scan is committed.
 *
 * ML Kit does not always decode every barcode of a scene in the first frames after aiming (or
 * right after capture is armed): those frames often report only one of several visible codes.
 * Reporting such a frame at once emits that code and, in single-capture mode, disarms capture
 * before the multi-code frame ever arrives, so the frozen selection only opened after several
 * taps. The gate therefore keeps a lone-code frame until at least [minFrames] consecutive frames
 * spanning at least [minMs] confirm it, always forwarding the latest frame. The analyzer drops
 * the pending frame as soon as a multi-code frame, an empty frame or a frozen selection takes
 * over.
 */
class SingleCodeGate<T>(
    private val minFrames: Int = DEFAULT_MIN_FRAMES,
    private val minMs: Long = DEFAULT_MIN_MS,
) {
    private var pending: T? = null
    private var frames = 0
    private var startedAtMs = 0L

    val hasPending: Boolean
        get() = pending != null

    /**
     * Consumes a lone-code frame observed at [nowMs]. Returns the confirmed frame to report, or
     * null while the confirmation window is still open.
     */
    fun consider(frame: T, nowMs: Long): T? {
        if (pending == null) {
            pending = frame
            frames = 1
            startedAtMs = nowMs
            return null
        }
        frames += 1
        pending = frame
        if (frames >= minFrames && nowMs - startedAtMs >= minMs) {
            pending = null
            frames = 0
            return frame
        }
        return null
    }

    /** Forgets a pending lone-code frame without reporting it. */
    fun reset() {
        pending = null
        frames = 0
    }

    companion object {
        /** Frames a lone code must persist for; the first frame is held, the next one confirms. */
        const val DEFAULT_MIN_FRAMES = 2

        /** Minimum time a lone code must persist so at least one more frame can reveal other codes. */
        const val DEFAULT_MIN_MS = 120L
    }
}

/**
 * Holds the codes of one frozen still frame while the user decides which one to enter. The
 * candidates and their boxes are captured once and never updated by later camera frames, so
 * moving the phone cannot shift, drop or flicker the selection markers; the chooser stays open
 * until the user picks a code, cancels, or capture stops ([close]).
 *
 * [open] with fewer than [MIN_CANDIDATES] usable codes stays inactive.
 */
class MultiCodeChooser {
    private var items: List<ScannedCode> = emptyList()

    var active: Boolean = false
        private set

    var imageAspect: Float = DEFAULT_IMAGE_ASPECT
        private set

    val candidates: List<ScannedCode>
        get() = items

    /** Freezes the candidates of a still frame. */
    fun open(codes: List<ScannedCode>, aspect: Float) {
        val usable = multiCodeCandidates(codes)
        if (usable.size < MIN_CANDIDATES) {
            close()
            return
        }
        items = usable
        imageAspect = aspect
        active = true
    }

    /** Ends the selection (user picked a code, capture stopped, or the chooser was dismissed). */
    fun close() {
        active = false
        items = emptyList()
        imageAspect = DEFAULT_IMAGE_ASPECT
    }

    companion object {
        const val MIN_CANDIDATES = 2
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
 * frame fills the view with centre-crop scaling (CameraX `PreviewView.ScaleType.FILL_CENTER`,
 * and Compose `ContentScale.Crop` for the frozen still image): the frame is scaled uniformly so
 * it covers the view and the overflow is split evenly.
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
