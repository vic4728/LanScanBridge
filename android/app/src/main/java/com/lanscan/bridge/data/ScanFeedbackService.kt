package com.lanscan.bridge.data

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/** Audible + haptic confirmation, mirroring the beep of a hardware barcode scanner. */
class ScanFeedbackService(context: Context) {
    private val appContext = context.applicationContext
    private val toneGenerator: ToneGenerator? = runCatching {
        ToneGenerator(AudioManager.STREAM_MUSIC, 85)
    }.getOrNull()

    private val vibrator: Vibrator? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (appContext.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            appContext.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }.getOrNull()

    fun success(sound: Boolean, vibration: Boolean) {
        if (sound) {
            runCatching { toneGenerator?.startTone(ToneGenerator.TONE_PROP_BEEP, 90) }
        }
        if (vibration) {
            vibrate(35)
        }
    }

    fun warning(sound: Boolean, vibration: Boolean) {
        if (sound) {
            runCatching { toneGenerator?.startTone(ToneGenerator.TONE_PROP_NACK, 160) }
        }
        if (vibration) {
            vibrate(90)
        }
    }

    private fun vibrate(durationMs: Long) {
        runCatching {
            vibrator?.vibrate(
                VibrationEffect.createOneShot(durationMs, VibrationEffect.DEFAULT_AMPLITUDE)
            )
        }
    }

    fun release() {
        runCatching { toneGenerator?.release() }
    }
}
