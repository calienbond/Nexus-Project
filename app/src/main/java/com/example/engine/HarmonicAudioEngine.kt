package com.example.engine

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.concurrent.thread
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.sqrt

enum class HarmonyPreset(
    val key: String,
    val label: String,
    val baseHz: Float,
    val beatHz: Float,
    val subtitle: String
) {
    ALPHA_FLOW("alpha", "Alpha 10Hz", 216f, 10f, "Calm flow · 216 Hz + 10 Hz"),
    GAMMA_FOCUS("gamma", "Gamma 40Hz", 256f, 40f, "Sharp focus · 256 Hz + 40 Hz"),
    THETA_LUCID("theta", "Theta 6Hz", 174f, 6f, "Deep ideation · 174 Hz + 6 Hz"),
    SCHUMANN_528("schumann", "528 + 7.83Hz", 528f, 7.83f, "Schumann resonance · 528 Hz"),
    DELTA_GROUND("delta", "Delta 3.5Hz", 136.1f, 3.5f, "Earth Om · 136.1 Hz + 3.5 Hz"),
    ELECTRICITY_60HZ("electricity", "60Hz Electric", 60f, 120f, "60/120/180 Hz AC hum + subtle arc texture"),
    TIME_WARP("timewarp", "Time-Warp γ", 220f, 8f, "Lorentz γ carrier & pulse warp")
}

data class HarmonySynthState(
    val isPlaying: Boolean = false,
    val preset: HarmonyPreset = HarmonyPreset.ALPHA_FLOW,
    val velocityFractionC: Float = 0f, // 0.00c to 0.99c for relativistic Lorentz gamma dilation
    val volume: Float = 0.35f,
    val coupleNcmCoherence: Boolean = true,
    val ncmCoherenceR: Float = 0.72f,
    val sensorEnergy: Float = 0f,      // real live hardware EMF/light coupling (0 when standby)
    val thermalSkipFactor: Int = 1     // 1 = full harmonic stack, 2 = low-heat eco DSP
) {
    val lorentzGamma: Float
        get() {
            val v = velocityFractionC.coerceIn(0f, 0.99f)
            return (1.0 / sqrt((1.0 - v * v).coerceAtLeast(0.0001))).toFloat()
        }

    val effectiveCarrierHz: Float
        get() {
            val sensorShift = 1.0f + (sensorEnergy.coerceIn(0f, 1f) * 0.12f)
            val warped = (preset.baseHz * sensorShift) / sqrt(lorentzGamma.toDouble()).toFloat()
            return warped.coerceIn(55f, 1200f)
        }

    val effectiveBeatHz: Float
        get() {
            val ncmShift = if (coupleNcmCoherence) 0.85f + (ncmCoherenceR * 0.30f) else 1f
            val sensorMod = 1.0f + (sensorEnergy.coerceIn(0f, 1f) * 0.18f)
            val dilated = (preset.beatHz * ncmShift * sensorMod) / lorentzGamma
            return dilated.coerceIn(0.5f, 48f)
        }
}

/**
 * 100% offline, zero-permission native Android AudioTrack stereo PCM harmonic synthesizer.
 * Directly coupled to:
 * - NCM / Phase Swarm coherence R (overtone bloom & beat frequency)
 * - Real hardware sensor energy (magnetometer/light shift when Sensor Lab is active)
 * - Lorentz gamma relativistic pitch/pulse time-warp
 * - DeviceThermalGovernor skip factor (lowers DSP complexity when Galaxy A16 5G warms up)
 */
class HarmonicAudioEngine {

    private val _state = MutableStateFlow(HarmonySynthState())
    val state: StateFlow<HarmonySynthState> = _state.asStateFlow()

    @Volatile
    private var running = false

    private var synthThread: Thread? = null

    fun selectPreset(preset: HarmonyPreset) {
        _state.value = _state.value.copy(preset = preset)
    }

    fun setVelocityFractionC(vOverC: Float) {
        _state.value = _state.value.copy(velocityFractionC = vOverC.coerceIn(0f, 0.99f))
    }

    /** Converts a Lorentz gamma (>= 1.0) directly into v/c and updates the live synth. */
    fun applyLorentzGamma(gamma: Float) {
        val g = gamma.coerceIn(1.0f, 7.0f)
        val v = sqrt((1.0 - 1.0 / (g * g)).coerceAtLeast(0.0)).toFloat().coerceIn(0f, 0.99f)
        _state.value = _state.value.copy(velocityFractionC = v)
    }

    fun setVolume(volume: Float) {
        _state.value = _state.value.copy(volume = volume.coerceIn(0.05f, 0.9f))
    }

    fun setCoupleNcm(enabled: Boolean) {
        _state.value = _state.value.copy(coupleNcmCoherence = enabled)
    }

    fun updateNcmCoherence(coherenceR: Float) {
        _state.value = _state.value.copy(ncmCoherenceR = coherenceR.coerceIn(0f, 1f))
    }

    fun updateSensorEnergy(energy: Float) {
        _state.value = _state.value.copy(sensorEnergy = energy.coerceIn(0f, 1f))
    }

    fun applyThermalGovernor(profile: ThermalThrottleProfile) {
        _state.value = _state.value.copy(thermalSkipFactor = profile.pcmSkipFactor.coerceIn(1, 2))
    }

    fun togglePlayback() {
        if (running) stop() else start()
    }

    @Synchronized
    fun start() {
        if (running) return
        running = true
        _state.value = _state.value.copy(isPlaying = true)

        synthThread = thread(start = true, isDaemon = true, name = "LocalForgeHarmonyPCM") {
            val sampleRate = 44100
            val framesPerChunk = 1024
            val minBufBytes = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_STEREO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(framesPerChunk * 4)

            var track: AudioTrack? = null
            try {
                track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                            .build()
                    )
                    .setBufferSizeInBytes(minBufBytes * 2)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()

                track.play()

                val pcm = ShortArray(framesPerChunk * 2)
                var phaseL = 0.0
                var phaseR = 0.0
                var phaseFifth = 0.0
                var phasePulse = 0.0
                var phaseH3 = 0.0
                var smoothGain = 0.0
                val rng = kotlin.random.Random(60120)
                val twoPi = 2.0 * PI

                while (running) {
                    val s = _state.value
                    val ecoDsp = s.thermalSkipFactor >= 2
                    val isElectric = s.preset == HarmonyPreset.ELECTRICITY_60HZ
                    val carrierHz = s.effectiveCarrierHz.toDouble()
                    val beatHz = s.effectiveBeatHz.toDouble()
                    val targetGain = s.volume.toDouble() * 0.42
                    val fifthMix = if (s.coupleNcmCoherence) {
                        (0.08 + s.ncmCoherenceR * 0.22 + s.sensorEnergy * 0.08)
                    } else 0.10

                    val incL = twoPi * carrierHz / sampleRate
                    val incR = twoPi * (if (isElectric) carrierHz * 2.0 else (carrierHz + beatHz)) / sampleRate
                    val incFifth = twoPi * (carrierHz * 1.5) / sampleRate
                    val incH3 = twoPi * (carrierHz * 3.0) / sampleRate
                    val incPulse = twoPi * (if (isElectric) (3.2 + s.sensorEnergy * 2.8) else beatHz) / sampleRate

                    for (i in 0 until framesPerChunk) {
                        smoothGain += (targetGain - smoothGain) * 0.002
                        val sampleL: Double
                        val sampleR: Double
                        if (isElectric) {
                            val noise = (rng.nextDouble() * 2.0 - 1.0)
                            val arcPulse = if (!ecoDsp && rng.nextInt(1200) == 0) noise * 0.28 else noise * 0.012
                            val shimmer = 0.88 + 0.12 * sin(phasePulse)
                            val h3Term = if (ecoDsp) 0.0 else sin(phaseH3) * 0.14
                            sampleL = (sin(phaseL) * 0.56 + sin(phaseR) * 0.26 + h3Term + arcPulse) * shimmer * smoothGain
                            sampleR = (sin(phaseL + 0.16) * 0.56 + sin(phaseR + 0.32) * 0.26 + h3Term - arcPulse) * shimmer * smoothGain
                        } else {
                            val isoMod = 0.82 + 0.18 * sin(phasePulse)
                            val harmonicFifth = if (ecoDsp) 0.0 else sin(phaseFifth) * fifthMix
                            sampleL = (sin(phaseL) * 0.85 + harmonicFifth) * isoMod * smoothGain
                            sampleR = (sin(phaseR) * 0.85 + harmonicFifth) * isoMod * smoothGain
                        }

                        pcm[i * 2] = (sampleL.coerceIn(-1.0, 1.0) * 32767.0).toInt().toShort()
                        pcm[i * 2 + 1] = (sampleR.coerceIn(-1.0, 1.0) * 32767.0).toInt().toShort()

                        phaseL = (phaseL + incL) % twoPi
                        phaseR = (phaseR + incR) % twoPi
                        phaseFifth = (phaseFifth + incFifth) % twoPi
                        phaseH3 = (phaseH3 + incH3) % twoPi
                        phasePulse = (phasePulse + incPulse) % twoPi
                    }

                    track.write(pcm, 0, pcm.size)
                }
            } catch (_: Throwable) {
                // Gracefully exit audio loop if hardware output is unavailable
            } finally {
                runCatching { track?.pause() }
                runCatching { track?.flush() }
                runCatching { track?.release() }
                running = false
                _state.value = _state.value.copy(isPlaying = false)
            }
        }
    }

    @Synchronized
    fun stop() {
        running = false
        _state.value = _state.value.copy(isPlaying = false)
        synthThread = null
    }
}
