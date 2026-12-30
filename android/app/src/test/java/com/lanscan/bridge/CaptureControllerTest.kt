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
    fun resetStopsSingleAndContinuousCapture() {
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
    }
}
