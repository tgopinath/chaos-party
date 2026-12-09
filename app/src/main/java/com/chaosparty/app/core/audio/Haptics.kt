package com.chaosparty.app.core.audio

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

enum class HapticKind { TAP, SUCCESS, ERROR, HEAVY }

@Singleton
class Haptics @Inject constructor(@ApplicationContext context: Context) {
    @Volatile var enabled = true
    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= 31)
        (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
    else @Suppress("DEPRECATION") (context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator)

    fun perform(kind: HapticKind) {
        val v = vibrator ?: return
        if (!enabled || !v.hasVibrator()) return
        val effect = when (kind) {
            HapticKind.TAP -> VibrationEffect.createOneShot(12, 80)
            HapticKind.SUCCESS -> VibrationEffect.createWaveform(longArrayOf(0, 20, 60, 30), intArrayOf(0, 120, 0, 200), -1)
            HapticKind.ERROR -> VibrationEffect.createWaveform(longArrayOf(0, 40, 50, 40), intArrayOf(0, 200, 0, 200), -1)
            HapticKind.HEAVY -> VibrationEffect.createOneShot(60, 255)
        }
        v.vibrate(effect)
    }
}
