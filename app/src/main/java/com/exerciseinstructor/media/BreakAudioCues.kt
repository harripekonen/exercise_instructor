package com.exerciseinstructor.media

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

class BreakAudioCues(private val context: Context) {

    fun playStart(soundEnabled: Boolean, vibrationEnabled: Boolean) {
        if (soundEnabled) playTone(ToneGenerator.TONE_PROP_BEEP, 160)
        if (vibrationEnabled) vibrate(longArrayOf(0, 80))
    }

    fun playSwitchSides(soundEnabled: Boolean, vibrationEnabled: Boolean) {
        if (soundEnabled) playTone(ToneGenerator.TONE_PROP_BEEP2, 260)
        if (vibrationEnabled) vibrate(longArrayOf(0, 120, 90, 160))
    }

    fun playCountdownTick(soundEnabled: Boolean, vibrationEnabled: Boolean) {
        if (soundEnabled) playTone(ToneGenerator.TONE_PROP_ACK, 90)
        if (vibrationEnabled) vibrate(longArrayOf(0, 40))
    }

    fun playExerciseComplete(soundEnabled: Boolean, vibrationEnabled: Boolean) {
        if (soundEnabled) playTone(ToneGenerator.TONE_PROP_PROMPT, 320)
        if (vibrationEnabled) vibrate(longArrayOf(0, 100, 70, 180))
    }

    private fun playTone(toneType: Int, durationMs: Int) {
        runCatching {
            val generator = ToneGenerator(AudioManager.STREAM_MUSIC, 75)
            generator.startTone(toneType, durationMs)
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(
                { runCatching { generator.release() } },
                durationMs + 150L
            )
        }
    }

    private fun vibrate(pattern: LongArray) {
        runCatching {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val manager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                manager.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            }
            if (!vibrator.hasVibrator()) return
            vibrator.vibrate(VibrationEffect.createWaveform(pattern, -1))
        }
    }
}
