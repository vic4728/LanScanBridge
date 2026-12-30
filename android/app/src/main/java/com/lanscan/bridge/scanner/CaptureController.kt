package com.lanscan.bridge.scanner

/**
 * Camera capture state driven by the capture key on the scan screen.
 *
 * The camera preview always runs, but barcode frames are only forwarded to the PC while capture
 * is active, so pointing the phone at an unrelated barcode no longer sends anything by accident.
 */
enum class CaptureMode {
    /** Capture disabled: camera frames are not decoded for output at all (prevents accidental scans). */
    IDLE,

    /** Single scan: armed by a tap, disarms automatically after one barcode is accepted. */
    SINGLE,

    /** Continuous scan: active while the capture key is held down, stops when it is released. */
    CONTINUOUS,
}

/**
 * Pure state machine behind the capture key:
 *
 *  - Tap while [CaptureMode.IDLE] -> [CaptureMode.SINGLE] (one barcode, then back to idle).
 *  - Tap while [CaptureMode.SINGLE] -> [CaptureMode.IDLE] (cancels the pending single scan).
 *  - Tap while [CaptureMode.CONTINUOUS] -> [CaptureMode.IDLE] (stops a stale continuous capture
 *    whose release event was lost).
 *  - Hold -> [CaptureMode.CONTINUOUS]; releasing the key ([onHoldEnd]) returns to idle.
 *  - Each accepted camera detection in [CaptureMode.SINGLE] disarms ([onDetectionAccepted]);
 *    continuous mode keeps accepting detections until the key is released.
 */
class CaptureController {
    var mode: CaptureMode = CaptureMode.IDLE
        private set

    val isActive: Boolean
        get() = mode != CaptureMode.IDLE

    /** Short tap on the capture key. Returns the resulting mode. */
    fun onTap(): CaptureMode {
        mode = when (mode) {
            CaptureMode.IDLE -> CaptureMode.SINGLE
            CaptureMode.SINGLE, CaptureMode.CONTINUOUS -> CaptureMode.IDLE
        }
        return mode
    }

    /** Long press started. Returns true when continuous capture became active. */
    fun onHoldStart(): Boolean {
        if (mode == CaptureMode.CONTINUOUS) return false
        mode = CaptureMode.CONTINUOUS
        return true
    }

    /** The key was released (or the gesture was cancelled); continuous capture stops. */
    fun onHoldEnd() {
        if (mode == CaptureMode.CONTINUOUS) mode = CaptureMode.IDLE
    }

    /** A camera barcode was accepted for sending: single-shot disarms, continuous stays active. */
    fun onDetectionAccepted() {
        if (mode == CaptureMode.SINGLE) mode = CaptureMode.IDLE
    }

    fun reset() {
        mode = CaptureMode.IDLE
    }
}
