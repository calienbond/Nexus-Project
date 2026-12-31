package com.example.engine

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.core.content.ContextCompat
import kotlin.math.max

/**
 * Result of safely probing/opening a native [AudioRecord] track.
 */
sealed class AudioOpenResult {
    data class Ready(
        val recorder: AudioRecord,
        val sampleRateHz: Int,
        val channelConfig: Int,
        val isStereo: Boolean,
        val audioSource: Int
    ) : AudioOpenResult()

    data class Failed(
        val reason: String,
        val permissionDenied: Boolean = false,
        val noInputDevice: Boolean = false
    ) : AudioOpenResult()
}

data class AudioCaptureAttempt(
    val sampleRateHz: Int,
    val channelConfig: Int,
    val isStereo: Boolean
)

/**
 * Shared safe probe for Android [AudioRecord] initialization.
 *
 * Prevents `AudioFlinger::createRecord_l(0) status: -1` and native `-20` init failures caused by:
 *  - Missing runtime `RECORD_AUDIO` permission
 *  - Absent hardware/virtual microphone input devices
 *  - Requesting `UNPROCESSED` on devices that do not advertise support
 *  - Invalid/negative `getMinBufferSize` results
 *  - Leaking uninitialized native [AudioRecord] instances across fallback retries
 */
object AudioInputProbe {

    fun hasMicPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    /**
     * Returns `true` when Android reports at least one microphone/capture input device.
     * Falls back to `true` only if `AudioManager` is unavailable on older/mocked contexts.
     */
    fun hasInputDevice(context: Context): Boolean {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return true
        val inputs = runCatching { am.getDevices(AudioManager.GET_DEVICES_INPUTS) }.getOrNull()
            ?: return true
        return inputs.any { device ->
            device.isSource && device.type != AudioDeviceInfo.TYPE_TELEPHONY
        }
    }

    /**
     * Checks whether the device explicitly advertises `UNPROCESSED` audio source support.
     * Avoids guaranteed `status: -1` / error `-20` on emulators and budget SoCs.
     */
    fun supportsUnprocessedSource(context: Context): Boolean {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return false
        return runCatching {
            am.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED) == "true"
        }.getOrDefault(false)
    }

    /**
     * Returns ordered [MediaRecorder.AudioSource] candidates for this device.
     * Only includes [MediaRecorder.AudioSource.UNPROCESSED] when explicitly supported.
     */
    fun preferredSources(preferRaw: Boolean, supportsUnprocessed: Boolean): List<Int> =
        buildList {
            if (preferRaw && supportsUnprocessed) {
                add(MediaRecorder.AudioSource.UNPROCESSED)
            }
            add(MediaRecorder.AudioSource.MIC)
            add(MediaRecorder.AudioSource.VOICE_RECOGNITION)
        }

    /**
     * Safely opens the first valid [AudioRecord] matching [attempts], releasing any uninitialized
     * candidate immediately and stopping right away on `SecurityException`.
     */
    @SuppressLint("MissingPermission")
    fun openFirstAvailable(
        context: Context?,
        attempts: List<AudioCaptureAttempt>,
        preferRaw: Boolean = false,
        minBufferFloorBytes: Int = 2048
    ): AudioOpenResult {
        if (context != null) {
            if (!hasMicPermission(context)) {
                return AudioOpenResult.Failed(
                    reason = "Grant RECORD_AUDIO permission to use the microphone.",
                    permissionDenied = true
                )
            }
            if (!hasInputDevice(context)) {
                return AudioOpenResult.Failed(
                    reason = "No microphone input device available on this device.",
                    noInputDevice = true
                )
            }
        }

        val supportsRaw = context?.let { supportsUnprocessedSource(it) } ?: false
        val sources = preferredSources(preferRaw = preferRaw, supportsUnprocessed = supportsRaw)
        var lastError = "AudioRecord unavailable on this device."

        for (attempt in attempts) {
            val minBuf = runCatching {
                AudioRecord.getMinBufferSize(
                    attempt.sampleRateHz,
                    attempt.channelConfig,
                    AudioFormat.ENCODING_PCM_16BIT
                )
            }.getOrDefault(AudioRecord.ERROR_BAD_VALUE)
            if (minBuf <= 0) {
                lastError = "Unsupported audio format (${attempt.sampleRateHz} Hz)."
                continue
            }
            val bufferSize = max(minBuf * 2, minBufferFloorBytes)
            for (source in sources) {
                var candidate: AudioRecord? = null
                try {
                    candidate = AudioRecord(
                        source,
                        attempt.sampleRateHz,
                        attempt.channelConfig,
                        AudioFormat.ENCODING_PCM_16BIT,
                        bufferSize
                    )
                    if (candidate.state == AudioRecord.STATE_INITIALIZED) {
                        return AudioOpenResult.Ready(
                            recorder = candidate,
                            sampleRateHz = attempt.sampleRateHz,
                            channelConfig = attempt.channelConfig,
                            isStereo = attempt.isStereo,
                            audioSource = source
                        )
                    }
                    // Release failed native track immediately so AudioFlinger slots never leak.
                    runCatching { candidate.release() }
                    candidate = null
                    lastError = "Microphone could not initialize (${attempt.sampleRateHz} Hz)."
                } catch (_: SecurityException) {
                    runCatching { candidate?.release() }
                    return AudioOpenResult.Failed(
                        reason = "Microphone permission denied by system (RECORD_AUDIO).",
                        permissionDenied = true
                    )
                } catch (t: Throwable) {
                    runCatching { candidate?.release() }
                    lastError = t.message ?: "Microphone unavailable."
                }
            }
        }
        return AudioOpenResult.Failed(reason = lastError)
    }
}
