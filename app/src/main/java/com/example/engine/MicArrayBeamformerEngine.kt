package com.example.engine

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.concurrent.thread
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

enum class BeamformerArrayMode(val label: String) {
    STANDBY("Standby"),
    STEREO_ARRAY("Stereo Delay-and-Sum"),
    SINGLE_MIC_FALLBACK("Single-Mic Fallback (Mono)"),
    PERMISSION_DENIED("Mic Permission Needed")
}

data class BeamformedFrame(
    val outputPcm: ShortArray,
    val beamRms: Float,
    val broadsideRms: Float,
    val nullDiffRms: Float,
    val spatialGainDb: Float,
    val snrEstimateDb: Float,
    val estimatedDoaDeg: Float?,
    val polarResponse: List<Float>,
    val isStereo: Boolean
)

data class BeamformerState(
    val isRunning: Boolean = false,
    val isMuted: Boolean = false,
    val arrayMode: BeamformerArrayMode = BeamformerArrayMode.STANDBY,
    val steeringAngleDeg: Float = 0f,
    val micSpacingCm: Float = 8f,
    val sampleRateHz: Int = 16_000,
    val beamRms: Float = 0f,
    val noiseFloorRms: Float = 0.005f,
    val spatialGainDb: Float = 0f,
    val snrEstimateDb: Float = 0f,
    val estimatedDoaDeg: Float? = null,
    val polarResponse: List<Float> = List(13) { 1f },
    val framesProcessed: Long = 0L,
    val lastNote: String = "Standby — opt-in only (zero capture until enabled)."
)

/**
 * Pure-Kotlin delay-and-sum microphone array beamforming DSP math (100% JVM-testable).
 *
 * Implements physical inter-element time-of-arrival delay:
 *   tau = (d * sin(theta)) / c,  c = 343 m/s
 * with linear fractional-sample interpolation on stereo PCM, GCC-style lag sweep DOA
 * estimation, and honest mono fallback (never fakes spatial gain on a single mic).
 */
object BeamformerDsp {

    const val SPEED_OF_SOUND_M_S = 343.0
    const val DEFAULT_MIC_SPACING_M = 0.08
    const val MIN_ACTIVE_RMS = 0.008f
    private const val POLAR_POINTS = 13 // -90°..+90° in 15° steps

    fun computeDelaySamples(
        steeringAngleDeg: Float,
        micSpacingMeters: Double,
        sampleRateHz: Int
    ): Double {
        val clampedAngle = steeringAngleDeg.coerceIn(-90f, 90f).toDouble()
        val spacing = micSpacingMeters.coerceIn(0.02, 0.30)
        val rad = clampedAngle * PI / 180.0
        val tauSec = (spacing * sin(rad)) / SPEED_OF_SOUND_M_S
        return tauSec * sampleRateHz
    }

    /**
     * Theoretical normalized array factor curve across -90°..+90° (13 points) for a
     * 2-element endfire/broadside linear array steered to [steeringAngleDeg].
     */
    fun computePolarResponse(
        steeringAngleDeg: Float,
        micSpacingMeters: Double,
        probeFrequencyHz: Double = 2_000.0
    ): List<Float> {
        val d = micSpacingMeters.coerceIn(0.02, 0.30)
        val theta0 = steeringAngleDeg.coerceIn(-90f, 90f).toDouble() * PI / 180.0
        val wavelength = SPEED_OF_SOUND_M_S / probeFrequencyHz.coerceAtLeast(200.0)
        return List(POLAR_POINTS) { idx ->
            val deg = -90.0 + idx * 15.0
            val theta = deg * PI / 180.0
            val phaseDiff = (2.0 * PI * d / wavelength) * (sin(theta) - sin(theta0))
            // 2-element uniform array magnitude |cos(Δφ / 2)|
            abs(cos(phaseDiff / 2.0)).toFloat().coerceIn(0.05f, 1f)
        }
    }

    fun delayAndSumStereo(
        left: ShortArray,
        right: ShortArray,
        steeringAngleDeg: Float,
        micSpacingMeters: Double = DEFAULT_MIC_SPACING_M,
        sampleRateHz: Int = 16_000,
        prevNoiseFloor: Float = 0.005f
    ): BeamformedFrame {
        val n = minOf(left.size, right.size)
        if (n <= 0) {
            return BeamformedFrame(
                outputPcm = ShortArray(0),
                beamRms = 0f,
                broadsideRms = 0f,
                nullDiffRms = 0f,
                spatialGainDb = 0f,
                snrEstimateDb = 0f,
                estimatedDoaDeg = null,
                polarResponse = computePolarResponse(steeringAngleDeg, micSpacingMeters),
                isStereo = true
            )
        }

        val delay = computeDelaySamples(steeringAngleDeg, micSpacingMeters, sampleRateHz)
        val out = ShortArray(n)
        var beamSumSq = 0.0
        var broadsideSumSq = 0.0
        var diffSumSq = 0.0

        for (i in 0 until n) {
            val lSample = left[i].toDouble()
            // Shift right channel by +delay when delay >= 0, or left logically by shifting right -delay
            val rPos = i - delay
            val rSample = sampleLinear(right, rPos)
            val steered = ((lSample + rSample) * 0.5).coerceIn(Short.MIN_VALUE.toDouble(), Short.MAX_VALUE.toDouble())
            val nullDiff = (lSample - rSample) * 0.5
            val broadside = (lSample + right[i].toDouble()) * 0.5

            out[i] = steered.roundToInt().toShort()
            val normBeam = steered / 32768.0
            val normBroad = broadside / 32768.0
            val normDiff = nullDiff / 32768.0
            beamSumSq += normBeam * normBeam
            broadsideSumSq += normBroad * normBroad
            diffSumSq += normDiff * normDiff
        }

        val beamRms = sqrt(beamSumSq / n).toFloat().coerceIn(0f, 1f)
        val broadsideRms = sqrt(broadsideSumSq / n).toFloat().coerceIn(0f, 1f)
        val nullDiffRms = sqrt(diffSumSq / n).toFloat().coerceIn(0f, 1f)

        val spatialGainDb = (20.0 * log10((beamRms + 1e-4) / (nullDiffRms + 1e-4)))
            .toFloat()
            .coerceIn(-18f, 18f)
        val snrDb = (20.0 * log10((beamRms + 1e-4) / (prevNoiseFloor.coerceAtLeast(0.002f) + 1e-4)))
            .toFloat()
            .coerceIn(0f, 60f)

        val doa = if (beamRms >= MIN_ACTIVE_RMS) {
            estimateDoaCrossCorr(left, right, micSpacingMeters, sampleRateHz)
        } else {
            null
        }

        return BeamformedFrame(
            outputPcm = out,
            beamRms = beamRms,
            broadsideRms = broadsideRms,
            nullDiffRms = nullDiffRms,
            spatialGainDb = spatialGainDb,
            snrEstimateDb = snrDb,
            estimatedDoaDeg = doa,
            polarResponse = computePolarResponse(steeringAngleDeg, micSpacingMeters),
            isStereo = true
        )
    }

    /**
     * Sweeps physical delay lags to find the maximum normalized cross-correlation peak
     * and maps it to an estimated arrival angle in `-90°..+90°`.
     */
    fun estimateDoaCrossCorr(
        left: ShortArray,
        right: ShortArray,
        micSpacingMeters: Double = DEFAULT_MIC_SPACING_M,
        sampleRateHz: Int = 16_000
    ): Float? {
        val n = minOf(left.size, right.size)
        if (n < 32) return null
        val maxLag = max(1, ((micSpacingMeters.coerceIn(0.02, 0.30) / SPEED_OF_SOUND_M_S) * sampleRateHz).roundToInt())
        var bestLag = 0
        var bestScore = Double.NEGATIVE_INFINITY
        var totalEnergy = 0.0

        for (i in maxLag until (n - maxLag)) {
            val v = left[i].toDouble()
            totalEnergy += v * v
        }
        if (totalEnergy < 1e-2) return null

        for (lag in -maxLag..maxLag) {
            var corr = 0.0
            for (i in maxLag until (n - maxLag)) {
                corr += left[i].toDouble() * right[i - lag].toDouble()
            }
            if (corr > bestScore) {
                bestScore = corr
                bestLag = lag
            }
        }

        val maxPossibleDelay = (micSpacingMeters.coerceIn(0.02, 0.30) / SPEED_OF_SOUND_M_S) * sampleRateHz
        if (maxPossibleDelay <= 0.0) return 0f
        val sinTheta = (bestLag / maxPossibleDelay).coerceIn(-1.0, 1.0)
        return (kotlin.math.asin(sinTheta) * 180.0 / PI).toFloat().coerceIn(-90f, 90f)
    }

    /**
     * Honest single-microphone fallback: applies DC-blocking high-pass filter and computes
     * real RMS & SNR without fabricating stereo DOA or spatial suppression gain.
     */
    fun processMonoFallback(
        mono: ShortArray,
        prevNoiseFloor: Float = 0.005f
    ): BeamformedFrame {
        if (mono.isEmpty()) {
            return BeamformedFrame(
                outputPcm = ShortArray(0),
                beamRms = 0f,
                broadsideRms = 0f,
                nullDiffRms = 0f,
                spatialGainDb = 0f,
                snrEstimateDb = 0f,
                estimatedDoaDeg = null,
                polarResponse = List(POLAR_POINTS) { 1f },
                isStereo = false
            )
        }
        val out = ShortArray(mono.size)
        var prevIn = 0.0
        var prevOut = 0.0
        var sumSq = 0.0
        val alpha = 0.96
        for (i in mono.indices) {
            val x = mono[i].toDouble()
            val y = (x - prevIn + alpha * prevOut).coerceIn(Short.MIN_VALUE.toDouble(), Short.MAX_VALUE.toDouble())
            prevIn = x
            prevOut = y
            out[i] = y.roundToInt().toShort()
            val norm = y / 32768.0
            sumSq += norm * norm
        }
        val rms = sqrt(sumSq / mono.size).toFloat().coerceIn(0f, 1f)
        val snrDb = (20.0 * log10((rms + 1e-4) / (prevNoiseFloor.coerceAtLeast(0.002f) + 1e-4)))
            .toFloat()
            .coerceIn(0f, 60f)
        return BeamformedFrame(
            outputPcm = out,
            beamRms = rms,
            broadsideRms = rms,
            nullDiffRms = 0f,
            spatialGainDb = 0f,
            snrEstimateDb = snrDb,
            estimatedDoaDeg = null,
            polarResponse = List(POLAR_POINTS) { 1f },
            isStereo = false
        )
    }

    /** De-interleaves Android PCM_16BIT stereo samples `[L0, R0, L1, R1, ...]`. */
    fun deinterleaveStereo(interleaved: ShortArray, sampleCount: Int): Pair<ShortArray, ShortArray> {
        val pairs = (minOf(sampleCount, interleaved.size)) / 2
        val left = ShortArray(pairs)
        val right = ShortArray(pairs)
        for (i in 0 until pairs) {
            left[i] = interleaved[i * 2]
            right[i] = interleaved[i * 2 + 1]
        }
        return left to right
    }

    private fun sampleLinear(arr: ShortArray, pos: Double): Double {
        if (arr.isEmpty()) return 0.0
        val clamped = pos.coerceIn(0.0, (arr.size - 1).toDouble())
        val idx = clamped.toInt()
        val frac = clamped - idx
        val s0 = arr[idx].toDouble()
        val s1 = arr[minOf(idx + 1, arr.lastIndex)].toDouble()
        return s0 + (s1 - s0) * frac
    }
}

/**
 * Android hardware-backed opt-in Microphone Array Beamformer controller.
 * - Never captures audio until user explicitly calls [start] AND grants `RECORD_AUDIO`.
 * - Attempts stereo `CHANNEL_IN_STEREO` capture first; honestly falls back to mono if
 *   the handset's audio HAL exposes only a single channel.
 * - Hard Stop immediately releases [AudioRecord].
 */
class MicArrayBeamformerEngine(
    private val context: Context,
    private val onSignalFrame: (BeamformedFrame, BeamformerState) -> Unit = { _, _ -> }
) {
    private val _state = MutableStateFlow(BeamformerState())
    val state: StateFlow<BeamformerState> = _state.asStateFlow()

    @Volatile
    private var running = false
    @Volatile
    private var worker: Thread? = null
    @Volatile
    private var activeRecorder: AudioRecord? = null

    fun setSteeringAngle(angleDeg: Float) {
        val clamped = angleDeg.coerceIn(-90f, 90f)
        val cur = _state.value
        val spacingM = cur.micSpacingCm / 100.0
        _state.value = cur.copy(
            steeringAngleDeg = clamped,
            polarResponse = if (cur.arrayMode == BeamformerArrayMode.SINGLE_MIC_FALLBACK) {
                List(13) { 1f }
            } else {
                BeamformerDsp.computePolarResponse(clamped, spacingM)
            }
        )
    }

    fun setMicSpacingCm(spacingCm: Float) {
        val clamped = spacingCm.coerceIn(3f, 25f)
        val cur = _state.value
        _state.value = cur.copy(
            micSpacingCm = clamped,
            polarResponse = BeamformerDsp.computePolarResponse(cur.steeringAngleDeg, clamped / 100.0)
        )
    }

    fun hasMicPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    fun start() {
        if (running) return
        if (!hasMicPermission()) {
            _state.value = _state.value.copy(
                isRunning = false,
                arrayMode = BeamformerArrayMode.PERMISSION_DENIED,
                lastNote = "Grant RECORD_AUDIO permission to run local beamforming."
            )
            return
        }
        running = true
        _state.value = _state.value.copy(
            isRunning = true,
            isMuted = false,
            lastNote = "Opening local audio array…"
        )
        worker = thread(start = true, isDaemon = true, name = "NexusBeamformer") {
            var recorder: AudioRecord? = null
            var isStereo = true
            var chosenRate = 16_000

            try {
                // Attempt stereo first for genuine delay-and-sum array processing
                val attempts = listOf(
                    Triple(16_000, AudioFormat.CHANNEL_IN_STEREO, true),
                    Triple(48_000, AudioFormat.CHANNEL_IN_STEREO, true),
                    Triple(16_000, AudioFormat.CHANNEL_IN_MONO, false)
                )
                for ((rate, channelCfg, stereoFlag) in attempts) {
                    val minBuf = AudioRecord.getMinBufferSize(rate, channelCfg, AudioFormat.ENCODING_PCM_16BIT)
                    if (minBuf <= 0) continue
                    val candidate = runCatching {
                        AudioRecord(
                            MediaRecorder.AudioSource.UNPROCESSED,
                            rate,
                            channelCfg,
                            AudioFormat.ENCODING_PCM_16BIT,
                            max(minBuf * 2, 2048)
                        )
                    }.getOrNull()?.takeIf { it.state == AudioRecord.STATE_INITIALIZED }
                        ?: runCatching {
                            AudioRecord(
                                MediaRecorder.AudioSource.MIC,
                                rate,
                                channelCfg,
                                AudioFormat.ENCODING_PCM_16BIT,
                                max(minBuf * 2, 2048)
                            )
                        }.getOrNull()?.takeIf { it.state == AudioRecord.STATE_INITIALIZED }
                    if (candidate != null) {
                        recorder = candidate
                        chosenRate = rate
                        isStereo = stereoFlag
                        break
                    }
                }

                if (recorder == null) {
                    _state.value = _state.value.copy(
                        isRunning = false,
                        arrayMode = BeamformerArrayMode.STANDBY,
                        lastNote = "AudioRecord unavailable on this device."
                    )
                    running = false
                    return@thread
                }

                activeRecorder = recorder
                recorder.startRecording()
                val mode = if (isStereo) BeamformerArrayMode.STEREO_ARRAY else BeamformerArrayMode.SINGLE_MIC_FALLBACK
                _state.value = _state.value.copy(
                    isRunning = true,
                    arrayMode = mode,
                    sampleRateHz = chosenRate,
                    lastNote = if (isStereo) {
                        "Active stereo array @ ${chosenRate / 1000} kHz — steering locally."
                    } else {
                        "Device exposes mono mic only — running DC-filtered RMS/SNR fallback."
                    }
                )

                val chunkSize = if (isStereo) 1024 else 512
                val buf = ShortArray(chunkSize)
                var noiseFloor = 0.005f
                var frameCount = 0L

                while (running) {
                    val read = recorder.read(buf, 0, buf.size)
                    if (read <= 0) continue
                    val cur = _state.value
                    val frame = if (isStereo) {
                        val (l, r) = BeamformerDsp.deinterleaveStereo(buf, read)
                        BeamformerDsp.delayAndSumStereo(
                            left = l,
                            right = r,
                            steeringAngleDeg = cur.steeringAngleDeg,
                            micSpacingMeters = cur.micSpacingCm / 100.0,
                            sampleRateHz = chosenRate,
                            prevNoiseFloor = noiseFloor
                        )
                    } else {
                        BeamformerDsp.processMonoFallback(buf.copyOf(read), noiseFloor)
                    }
                    // Adaptive slow noise floor tracker (tracks quiet troughs only)
                    noiseFloor = if (frame.beamRms < noiseFloor * 1.4f) {
                        (noiseFloor * 0.90f + frame.beamRms * 0.10f).coerceIn(0.002f, 0.25f)
                    } else {
                        (noiseFloor * 0.995f + frame.beamRms * 0.005f).coerceIn(0.002f, 0.25f)
                    }
                    frameCount++
                    val updated = cur.copy(
                        beamRms = frame.beamRms,
                        noiseFloorRms = noiseFloor,
                        spatialGainDb = frame.spatialGainDb,
                        snrEstimateDb = frame.snrEstimateDb,
                        estimatedDoaDeg = frame.estimatedDoaDeg,
                        polarResponse = frame.polarResponse,
                        framesProcessed = frameCount
                    )
                    _state.value = updated
                    if (frameCount % 6L == 0L) {
                        onSignalFrame(frame, updated)
                    }
                }
            } catch (t: Throwable) {
                _state.value = _state.value.copy(
                    lastNote = "Beamformer stopped: ${t.message ?: "audio error"}"
                )
            } finally {
                running = false
                runCatching { recorder?.stop() }
                runCatching { recorder?.release() }
                activeRecorder = null
                _state.value = _state.value.copy(
                    isRunning = false,
                    arrayMode = if (_state.value.arrayMode == BeamformerArrayMode.PERMISSION_DENIED) {
                        BeamformerArrayMode.PERMISSION_DENIED
                    } else {
                        BeamformerArrayMode.STANDBY
                    }
                )
            }
        }
    }

    fun hardStop() {
        running = false
        runCatching { activeRecorder?.stop() }
        runCatching { activeRecorder?.release() }
        activeRecorder = null
        worker = null
        _state.value = _state.value.copy(
            isRunning = false,
            isMuted = true,
            arrayMode = BeamformerArrayMode.STANDBY,
            beamRms = 0f,
            spatialGainDb = 0f,
            estimatedDoaDeg = null,
            lastNote = "Hard Stop — microphone array released."
        )
    }
}
