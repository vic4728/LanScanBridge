package com.lanscan.bridge

import com.lanscan.bridge.scanner.CaptureController
import com.lanscan.bridge.scanner.CaptureMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CaptureControllerTest {
    @Test
    fun startsIdleSoTheCameraCannotSendAccidentally() {
        val controller = CaptureController()
        assertEquals(CaptureMode.IDLE, controller.mode)
        assertFalse(controller.isActive)
    }

    @Test
    fun tapArmsSingleScanAndSecondTapCancels() {
        val controller = CaptureController()
        assertEquals(CaptureMode.SINGLE, controller.onTap())
        assertTrue(controller.isActive)
        assertEquals(CaptureMode.IDLE, controller.onTap())
        assertFalse(controller.isActive)
    }

    @Test
    fun singleScanDisarmsAfterFirstAcceptedDetection() {
        val controller = CaptureController()
        controller.onTap()
        controller.onDetectionAccepted()
        assertEquals(CaptureMode.IDLE, controller.mode)
        // A second detection arriving after the single scan must not be accepted.
        controller.onDetectionAccepted()
        assertEquals(CaptureMode.IDLE, controller.mode)
    }

    @Test
    fun holdingKeepsContinuousCaptureActiveAcrossDetections() {
        val controller = CaptureController()
        assertTrue(controller.onHoldStart())
        assertEquals(CaptureMode.CONTINUOUS, controller.mode)
        repeat(5) { controller.onDetectionAccepted() }
        assertEquals(CaptureMode.CONTINUOUS, controller.mode)
        assertTrue(controller.isActive)
    }

    @Test
    fun tapStopsStaleContinuousCapture() {
        val controller = CaptureController()
        controller.onHoldStart()
        // A tap can only be recognised after the finger is up; while continuous mode is still
        // active it means the previous release was lost, so the tap stops the capture.
        assertEquals(CaptureMode.IDLE, controller.onTap())
        assertFalse(controller.isActive)
    }

    @Test
    fun releasingHoldStopsContinuousCapture() {
        val controller = CaptureController()
        controller.onHoldStart()
        controller.onHoldEnd()
        assertEquals(CaptureMode.IDLE, controller.mode)
        // A late release when nothing is held must stay idle.
        controller.onHoldEnd()
        assertEquals(CaptureMode.IDLE, controller.mode)
    }

    @Test
    fun holdFromSingleScanSwitchesToContinuousUntilReleased() {
        val controller = CaptureController()
        controller.onTap()
        assertEquals(CaptureMode.SINGLE, controller.mode)
        assertTrue(controller.onHoldStart())
        assertEquals(CaptureMode.CONTINUOUS, controller.mode)
        assertEquals(false, controller.onHoldStart())
        controller.onHoldEnd()
        assertEquals(CaptureMode.IDLE, controller.mode)
    }

    @Test
    fun holdForFiveSecondsLocksContinuousCaptureAcrossReleaseAndDetections() {
        val controller = CaptureController()
        controller.onHoldStart()
        assertTrue(controller.onHoldLock())
        assertEquals(CaptureMode.LOCKED, controller.mode)
        assertTrue(controller.isActive)
        // Releasing the key must not stop the locked continuous scan.
        controller.onHoldEnd()
        assertEquals(CaptureMode.LOCKED, controller.mode)
        repeat(4) { controller.onDetectionAccepted() }
        assertEquals(CaptureMode.LOCKED, controller.mode)
        // Holding again while locked does nothing.
        assertFalse(controller.onHoldStart())
        assertFalse(controller.onHoldLock())
        assertEquals(CaptureMode.LOCKED, controller.mode)
    }

    @Test
    fun tappingLockedContinuousCaptureUnlocksToIdle() {
        val controller = CaptureController()
        controller.onHoldStart()
        controller.onHoldLock()
        assertEquals(CaptureMode.LOCKED, controller.mode)
        assertEquals(CaptureMode.IDLE, controller.onTap())
        assertFalse(controller.isActive)
    }

    @Test
    fun onlyAHeldContinuousCaptureCanBeLocked() {
        val controller = CaptureController()
        assertFalse(controller.onHoldLock())
        assertEquals(CaptureMode.IDLE, controller.mode)

        controller.onTap()
        assertFalse(controller.onHoldLock())
        assertEquals(CaptureMode.SINGLE, controller.mode)
        assertTrue(controller.isActive)
    }

    @Test
    fun resetStopsSingleContinuousAndLockedCapture() {
        val controller = CaptureController()
        controller.onTap()
        controller.reset()
        assertEquals(CaptureMode.IDLE, controller.mode)

        controller.onHoldStart()
        controller.reset()
        assertEquals(CaptureMode.IDLE, controller.mode)
        // Release after reset must not change anything.
        controller.onHoldEnd()
        assertEquals(CaptureMode.IDLE, controller.mode)

        controller.onHoldStart()
        controller.onHoldLock()
        controller.reset()
        assertEquals(CaptureMode.IDLE, controller.mode)
        controller.onHoldEnd()
        assertEquals(CaptureMode.IDLE, controller.mode)
        controller.onDetectionAccepted()
        assertEquals(CaptureMode.IDLE, controller.mode)
    }
}
