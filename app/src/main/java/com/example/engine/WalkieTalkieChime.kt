package com.example.engine

import android.media.AudioManager
import android.media.ToneGenerator

/**
 * Lightweight acoustic walkie-talkie chime feedback (PTT press chirp + release roger beep).
 * Safely catches hardware/emulator audio initialization failures and releases immediately.
 */
object WalkieTalkieChime {

    fun playKeyDownChime(enabled: Boolean = true) {
        if (!enabled) return
        playTone(ToneGenerator.TONE_PROP_BEEP, durationMs = 70, volume = 58)
    }

    fun playRogerBeep(enabled: Boolean = true) {
        if (!enabled) return
        playTone(ToneGenerator.TONE_PROP_ACK, durationMs = 110, volume = 62)
    }

    private fun playTone(toneType: Int, durationMs: Int, volume: Int) {
        Thread {
            var gen: ToneGenerator? = null
            try {
                gen = ToneGenerator(AudioManager.STREAM_NOTIFICATION, volume.coerceIn(10, 85))
                gen.startTone(toneType, durationMs)
                Thread.sleep((durationMs + 45).toLong())
            } catch (_: Throwable) {
                // Gracefully no-op on devices/emulators without an audio sink
            } finally {
                runCatching { gen?.release() }
            }
        }.start()
    }
}
