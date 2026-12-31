package com.lanscan.bridge.scanner

/**
 * Camera capture state driven by the scan key on the scan screen.
 *
 * The camera preview always runs, but barcode frames are only forwarded to the PC while capture
 * is active, so pointing the phone at an unrelated barcode no longer sends anything by accident.
 */
enum class CaptureMode {
    /** Capture disabled: camera frames are not decoded for output at all (prevents accidental scans). */
    IDLE,

    /** Single scan: armed by a tap, disarms automatically after one barcode is accepted. */
    SINGLE,

    /** Continuous scan: active while the scan key is held down, stops when it is released. */
    CONTINUOUS,

    /**
     * Locked continuous scan: the key was held for five seconds, so continuous capture keeps
     * running after release until the user taps the key again to unlock it.
     */
    LOCKED,
}

/**
 * Pure state machine behind the scan key:
 *
 *  - Tap while [CaptureMode.IDLE] -> [CaptureMode.SINGLE] (one barcode, then back to idle).
 *  - Tap while [CaptureMode.SINGLE] -> [CaptureMode.IDLE] (cancels the pending single scan).
 *  - Tap while [CaptureMode.CONTINUOUS] -> [CaptureMode.IDLE] (stops a stale continuous capture
 *    whose release event was lost).
 *  - Tap while [CaptureMode.LOCKED] -> [CaptureMode.IDLE] (unlocks the locked continuous scan).
 *  - Hold -> [CaptureMode.CONTINUOUS]; releasing the key ([onHoldEnd]) returns to idle.
 *  - Hold for five seconds -> [onHoldLock] promotes [CaptureMode.CONTINUOUS] to [CaptureMode.LOCKED];
 *    releasing the key afterwards keeps the locked continuous scan running.
 *  - Each accepted camera detection in [CaptureMode.SINGLE] disarms ([onDetectionAccepted]);
 *    continuous and locked modes keep accepting detections until stopped.
 */
class CaptureController {
    var mode: CaptureMode = CaptureMode.IDLE
        private set

    val isActive: Boolean
        get() = mode != CaptureMode.IDLE

    /** Short tap on the scan key. Returns the resulting mode. */
    fun onTap(): CaptureMode {
        mode = when (mode) {
            CaptureMode.IDLE -> CaptureMode.SINGLE
            CaptureMode.SINGLE, CaptureMode.CONTINUOUS, CaptureMode.LOCKED -> CaptureMode.IDLE
        }
        return mode
    }

    /** Long press started. Returns true when continuous capture became active. */
    fun onHoldStart(): Boolean {
        if (mode == CaptureMode.CONTINUOUS || mode == CaptureMode.LOCKED) return false
        mode = CaptureMode.CONTINUOUS
        return true
    }

    /**
     * The key has been held long enough (five seconds) to lock continuous capture. Only a held
     * continuous capture can be locked; returns true when the lock was applied.
     */
    fun onHoldLock(): Boolean {
        if (mode != CaptureMode.CONTINUOUS) return false
        mode = CaptureMode.LOCKED
        return true
    }

    /** The key was released (or the gesture was cancelled); a held capture stops, a locked one stays. */
    fun onHoldEnd() {
        if (mode == CaptureMode.CONTINUOUS) mode = CaptureMode.IDLE
    }

    /** A camera barcode was accepted for sending: single-shot disarms; continuous/locked stays active. */
    fun onDetectionAccepted() {
        if (mode == CaptureMode.SINGLE) mode = CaptureMode.IDLE
    }

    fun reset() {
        mode = CaptureMode.IDLE
    }
}
