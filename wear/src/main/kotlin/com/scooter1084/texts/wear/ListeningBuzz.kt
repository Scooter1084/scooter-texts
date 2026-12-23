package com.scooter1084.texts.wear

import android.content.Context
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator

/**
 * The short buzz that says "start talking", for Talk in a chat and the full listening screen. It counts as an alert,
 * not as touch feedback, so it's still felt when the watch's touch vibration is off.
 */
object ListeningBuzz {
    private const val BUZZ_MS = 100L

    fun play(context: Context) {
        try {
            val vibrator = context.getSystemService(Vibrator::class.java) ?: return
            if (!vibrator.hasVibrator()) return
            val buzz = VibrationEffect.createOneShot(BUZZ_MS, VibrationEffect.DEFAULT_AMPLITUDE)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                vibrator.vibrate(buzz, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_NOTIFICATION))
            } else {
                vibrator.vibrate(buzz)
            }
        } catch (_: RuntimeException) {
            // no buzz: listening goes on without it
        }
    }
}
