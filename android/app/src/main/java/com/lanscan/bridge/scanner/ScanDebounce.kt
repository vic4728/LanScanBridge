package com.lanscan.bridge.scanner

/**
 * Decides which camera detections become scans.
 *
 * ML Kit reports a barcode on every analysed camera frame while it remains in view, but an
 * occasional frame can miss it, and on slow devices consecutive frames may be more than a second
 * apart. The gate is therefore frame-based rather than purely time-based:
 *
 *  - The first code seen is emitted immediately and becomes "locked".
 *  - While the locked code is present in analysed frames, nothing is emitted, no matter how much
 *    time passes or which other codes appear in the same view.
 *  - Once the locked code stops appearing, the scanner re-arms only after at least
 *    [MIN_ABSENT_FRAMES] consecutive frames without it AND at least [intervalMs] since it was last
 *    seen. Requiring several absent frames keeps a single dropped detection from re-triggering the
 *    scanner on slow hardware, while on a 30 fps stream two frames are only ~66 ms.
 *  - After re-arming, the next code seen is emitted and locked.
 *
 * Rescanning the same item is done by moving the camera away for about [intervalMs]. A manual
 * submission can be recorded with [noteManual] so the camera does not immediately resend it.
 */
class ScanDebounce(intervalMs: Long) {
    var intervalMs: Long = intervalMs

    @Volatile
    private var lockedCode: String? = null

    /**
     * The code currently suppressing camera output, if any. Written on the main thread and read
     * by the camera analyzer so frames containing it do not reopen the multi-code selection.
     */
    val heldCode: String?
        get() = lockedCode
    private var absentSinceMs: Long? = null
    private var absentFrames: Int = 0

    /**
     * Consumes one analysed frame containing every code detected in it (empty when none) and
     * returns the code to emit for this frame, or null when nothing should be sent.
     */
    fun onFrame(codes: List<String>, nowMs: Long): String? {
        val locked = lockedCode
        if (locked == null) {
            if (codes.isEmpty()) return null
            lockedCode = codes.first()
            resetAbsence()
            return lockedCode
        }
        if (codes.contains(locked)) {
            // Still in view: keep suppressing until it actually leaves the frame.
            resetAbsence()
            return null
        }
        if (absentSinceMs == null) {
            absentSinceMs = nowMs
            absentFrames = 1
            return null
        }
        absentFrames += 1
        val waitedLongEnough = nowMs - absentSinceMs!! >= intervalMs.coerceAtLeast(0L)
        if (absentFrames < MIN_ABSENT_FRAMES || !waitedLongEnough) {
            return null
        }
        // The previously locked code has been gone long enough: re-arm.
        if (codes.isEmpty()) {
            lockedCode = null
            resetAbsence()
            return null
        }
        lockedCode = codes.first()
        resetAbsence()
        return lockedCode
    }

    /**
     * True while a locked code is still present in [codes]; in that state the scanner stays
     * suppressed, so multiple visible codes must not open the multi-code chooser either.
     */
    fun isHoldingInView(codes: List<String>): Boolean {
        val locked = lockedCode ?: return false
        return codes.contains(locked)
    }

    /** Remembers a manually submitted code so the camera does not resend it while it stays in view. */
    fun noteManual(code: String, nowMs: Long) {
        lockedCode = code
        resetAbsence()
    }

    fun reset() {
        lockedCode = null
        resetAbsence()
    }

    private fun resetAbsence() {
        absentSinceMs = null
        absentFrames = 0
    }

    companion object {
        const val MIN_ABSENT_FRAMES = 2
    }
}
