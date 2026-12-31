package com.example.engine

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.concurrent.thread
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

enum class AcousticBand(
    val key: String,
    val label: String,
    val preambleHz: Double,
    val markHz: Double,  // bit 1
    val spaceHz: Double  // bit 0
) {
    AUDIBLE_CHIME("audible", "Audible (1.35/1.85 kHz)", 2200.0, 1850.0, 1350.0),
    HIGH_CHIRP("chirp", "High Chirp (3.4/4.2 kHz)", 4800.0, 4200.0, 3400.0),
    HARMONIC_LOW("low", "Low Room (720/980 Hz)", 1240.0, 980.0, 720.0)
}

data class AcousticModemState(
    val band: AcousticBand = AcousticBand.AUDIBLE_CHIME,
    val isTransmitting: Boolean = false,
    val isListening: Boolean = false,
    val lastSentText: String = "",
    val lastReceivedText: String = "",
    val lastSignalRatio: Float = 0f,
    val statusNote: String = "Ready — zero-internet BFSK acoustic link between phones."
)

/**
 * Real offline acoustic BFSK modem (speaker AudioTrack TX + mic AudioRecord RX with Goertzel detection).
 * Lets two phones (e.g. two Galaxy A16 5Gs) exchange short UTF-8 messages, swarm pings, or sync keys
 * purely over modulated sound waves — no Wi-Fi, no Bluetooth pairing, no cloud, zero new dependencies.
 */
class AcousticModemEngine(
    private val context: Context? = null
) {

    @Volatile
    private var activeRecorder: AudioRecord? = null

    fun hasMicPermission(): Boolean =
        context == null || AudioInputProbe.hasMicPermission(context)

    companion object {
        const val SAMPLE_RATE = 44100
        const val BIT_SAMPLES = 2205       // 50 ms per bit (~20 baud, ultra-reliable across phone speakers/mics)
        const val MAX_PAYLOAD_BYTES = 48
        private const val SYNC_BYTE = 0xA5
        private const val PREAMBLE_BITS = 6

        /** Simple CRC-8 (poly 0x07) to reject noise & partial frames. */
        fun crc8(bytes: ByteArray): Int {
            var crc = 0
            for (b in bytes) {
                crc = crc xor (b.toInt() and 0xFF)
                repeat(8) {
                    crc = if ((crc and 0x80) != 0) ((crc shl 1) xor 0x07) and 0xFF else (crc shl 1) and 0xFF
                }
            }
            return crc and 0xFF
        }

        /** Encodes UTF-8 text into framed bits: [Sync 0xA5][Len][Payload...][CRC-8]. */
        fun buildFrameBytes(text: String): ByteArray {
            val payload = text.trim().toByteArray(Charsets.UTF_8).let {
                if (it.size > MAX_PAYLOAD_BYTES) it.copyOf(MAX_PAYLOAD_BYTES) else it
            }
            val crc = crc8(payload)
            val out = ByteArray(3 + payload.size)
            out[0] = SYNC_BYTE.toByte()
            out[1] = payload.size.toByte()
            System.arraycopy(payload, 0, out, 2, payload.size)
            out[2 + payload.size] = crc.toByte()
            return out
        }

        /** Synthesizes continuous-phase BFSK PCM16 samples (with soft envelope to prevent clicks). */
        fun modulateFrame(text: String, band: AcousticBand): ShortArray {
            val frame = buildFrameBytes(text)
            val totalBits = PREAMBLE_BITS + (frame.size * 8) + 2
            val out = ShortArray(totalBits * BIT_SAMPLES)
            var phase = 0.0
            var cursor = 0

            fun writeTone(freqHz: Double, amp: Double) {
                val inc = 2.0 * PI * freqHz / SAMPLE_RATE
                val fade = (BIT_SAMPLES / 10).coerceAtLeast(16)
                for (i in 0 until BIT_SAMPLES) {
                    val env = when {
                        i < fade -> i.toDouble() / fade
                        i >= BIT_SAMPLES - fade -> (BIT_SAMPLES - 1 - i).toDouble() / fade
                        else -> 1.0
                    }
                    out[cursor++] = (sin(phase) * env * amp * 30000.0).toInt().coerceIn(-32767, 32767).toShort()
                    phase = (phase + inc) % (2.0 * PI)
                }
            }

            // Preamble alternating/carrier tone so receiver detects incoming frame cleanly
            repeat(PREAMBLE_BITS) {
                writeTone(band.preambleHz, 0.72)
            }
            for (b in frame) {
                val v = b.toInt() and 0xFF
                for (bit in 7 downTo 0) {
                    val isOne = ((v shr bit) and 1) == 1
                    writeTone(if (isOne) band.markHz else band.spaceHz, 0.78)
                }
            }
            // Tail silence tones
            writeTone(band.preambleHz, 0.15)
            writeTone(band.preambleHz, 0.0)
            return out
        }

        /** Single-bin Goertzel power detector (zero allocations, super fast on ARM). */
        fun goertzelPower(samples: ShortArray, offset: Int, count: Int, targetHz: Double): Double {
            val k = (0.5 + (count * targetHz) / SAMPLE_RATE).toInt()
            val omega = (2.0 * PI * k) / count
            val coeff = 2.0 * cos(omega)
            var q0: Double
            var q1 = 0.0
            var q2 = 0.0
            val end = minOf(offset + count, samples.size)
            for (i in offset until end) {
                q0 = coeff * q1 - q2 + (samples[i].toDouble() / 32768.0)
                q2 = q1
                q1 = q0
            }
            return q1 * q1 + q2 * q2 - q1 * q2 * coeff
        }

        /**
         * Pure DSP demodulator for testing or buffered capture.
         * Decodes a modulated PCM16 array back into the original UTF-8 text (CRC-checked).
         */
        fun demodulateBuffer(pcm: ShortArray, band: AcousticBand): String? {
            // Find start of first non-preamble bit after preamble tones
            var pos = 0
            var sawPreamble = 0
            while (pos + BIT_SAMPLES <= pcm.size) {
                val pPre = goertzelPower(pcm, pos, BIT_SAMPLES, band.preambleHz)
                val pMark = goertzelPower(pcm, pos, BIT_SAMPLES, band.markHz)
                val pSpace = goertzelPower(pcm, pos, BIT_SAMPLES, band.spaceHz)
                if (pPre > pMark * 1.4 && pPre > pSpace * 1.4 && pPre > 1.0) {
                    sawPreamble++
                } else if (sawPreamble >= 3) {
                    break
                }
                pos += BIT_SAMPLES
            }
            if (sawPreamble < 3) return null

            val bits = ArrayList<Int>(480)
            while (pos + BIT_SAMPLES <= pcm.size && bits.size < (MAX_PAYLOAD_BYTES + 3) * 8) {
                val pMark = goertzelPower(pcm, pos, BIT_SAMPLES, band.markHz)
                val pSpace = goertzelPower(pcm, pos, BIT_SAMPLES, band.spaceHz)
                bits += if (pMark >= pSpace) 1 else 0
                pos += BIT_SAMPLES
            }
            return decodeFrameBits(bits)
        }

        fun decodeFrameBits(bits: List<Int>): String? {
            if (bits.size < 24) return null
            fun readByte(byteIdx: Int): Int {
                var v = 0
                val base = byteIdx * 8
                for (b in 0 until 8) {
                    v = (v shl 1) or (bits[base + b] and 1)
                }
                return v
            }
            val sync = readByte(0)
            if (sync != SYNC_BYTE) return null
            val len = readByte(1)
            if (len !in 1..MAX_PAYLOAD_BYTES) return null
            if (bits.size < (len + 3) * 8) return null
            val payload = ByteArray(len)
            for (i in 0 until len) {
                payload[i] = readByte(2 + i).toByte()
            }
            val receivedCrc = readByte(2 + len)
            if (crc8(payload) != receivedCrc) return null
            return String(payload, Charsets.UTF_8)
        }
    }

    private val _state = MutableStateFlow(AcousticModemState())
    val state: StateFlow<AcousticModemState> = _state.asStateFlow()

    @Volatile
    private var listeningActive = false
    private var listenThread: Thread? = null

    fun selectBand(band: AcousticBand) {
        _state.value = _state.value.copy(
            band = band,
            statusNote = "Band set to ${band.label}"
        )
    }

    fun transmit(text: String, onComplete: (Boolean) -> Unit = {}) {
        val clean = text.trim()
        if (clean.isEmpty() || _state.value.isTransmitting) return
        val band = _state.value.band
        _state.value = _state.value.copy(
            isTransmitting = true,
            statusNote = "Transmitting ${clean.length} chars over ${band.label}…"
        )

        thread(start = true, isDaemon = true, name = "LocalForgeBfskTx") {
            var track: AudioTrack? = null
            var ok = false
            try {
                val pcm = modulateFrame(clean, band)
                val minBytes = AudioTrack.getMinBufferSize(
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                ).coerceAtLeast(BIT_SAMPLES * 4)

                track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(SAMPLE_RATE)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(maxOf(minBytes, pcm.size * 2))
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()

                track.write(pcm, 0, pcm.size)
                track.play()
                val durationMs = ((pcm.size.toLong() * 1000L) / SAMPLE_RATE) + 120L
                Thread.sleep(durationMs)
                ok = true
                _state.value = _state.value.copy(
                    isTransmitting = false,
                    lastSentText = clean,
                    statusNote = "Sent via ${band.label} (${pcm.size / BIT_SAMPLES} symbols)"
                )
            } catch (t: Throwable) {
                _state.value = _state.value.copy(
                    isTransmitting = false,
                    statusNote = "TX error: ${t.message ?: "Audio unavailable"}"
                )
            } finally {
                runCatching { track?.stop() }
                runCatching { track?.release() }
                onComplete(ok)
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun startListening(onPacketReceived: (String) -> Unit) {
        if (listeningActive) return
        if (context != null && !AudioInputProbe.hasMicPermission(context)) {
            _state.value = _state.value.copy(
                isListening = false,
                statusNote = "Grant RECORD_AUDIO permission to listen on the acoustic link."
            )
            return
        }
        listeningActive = true
        val band = _state.value.band
        _state.value = _state.value.copy(
            isListening = true,
            statusNote = "Listening on ${band.label}… play signal from other A16"
        )

        listenThread = thread(start = true, isDaemon = true, name = "LocalForgeBfskRx") {
            var recorder: AudioRecord? = null
            try {
                val opened = AudioInputProbe.openFirstAvailable(
                    context = context,
                    attempts = listOf(
                        AudioCaptureAttempt(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, false)
                    ),
                    preferRaw = false,
                    minBufferFloorBytes = BIT_SAMPLES * 4
                )
                when (opened) {
                    is AudioOpenResult.Failed -> {
                        _state.value = _state.value.copy(
                            isListening = false,
                            statusNote = opened.reason
                        )
                        listeningActive = false
                        return@thread
                    }
                    is AudioOpenResult.Ready -> recorder = opened.recorder
                }
                if (!listeningActive) {
                    return@thread
                }
                activeRecorder = recorder
                recorder.startRecording()
                if (recorder.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                    _state.value = _state.value.copy(
                        isListening = false,
                        statusNote = "Mic busy or unavailable — could not start acoustic RX."
                    )
                    listeningActive = false
                    return@thread
                }

                val chunk = ShortArray(BIT_SAMPLES)
                var preambleHits = 0
                var collecting = false
                val collectedBits = ArrayList<Int>(480)
                var expectedTotalBits = (MAX_PAYLOAD_BYTES + 3) * 8

                while (listeningActive) {
                    val read = recorder.read(chunk, 0, BIT_SAMPLES)
                    if (read < BIT_SAMPLES / 2) continue

                    val pPre = goertzelPower(chunk, 0, read, band.preambleHz)
                    val pMark = goertzelPower(chunk, 0, read, band.markHz)
                    val pSpace = goertzelPower(chunk, 0, read, band.spaceHz)
                    val peak = maxOf(pPre, pMark, pSpace)
                    val noiseFloor = (pPre + pMark + pSpace) / 3.0 + 0.0001
                    val ratio = (peak / noiseFloor).toFloat().coerceIn(0f, 3f) / 3f

                    _state.value = _state.value.copy(lastSignalRatio = ratio)

                    if (!collecting) {
                        if (pPre > pMark * 1.45 && pPre > pSpace * 1.45 && pPre > 0.35) {
                            preambleHits++
                        } else if (preambleHits >= 3) {
                            collecting = true
                            collectedBits.clear()
                            collectedBits += if (pMark >= pSpace) 1 else 0
                            expectedTotalBits = (MAX_PAYLOAD_BYTES + 3) * 8
                        } else {
                            preambleHits = 0
                        }
                    } else {
                        collectedBits += if (pMark >= pSpace) 1 else 0
                        // Early stop as soon as we know framed payload length
                        if (collectedBits.size == 16) {
                            var len = 0
                            for (b in 8 until 16) len = (len shl 1) or collectedBits[b]
                            if (len in 1..MAX_PAYLOAD_BYTES) {
                                expectedTotalBits = (len + 3) * 8
                            } else {
                                collecting = false
                                preambleHits = 0
                                collectedBits.clear()
                            }
                        }
                        if (collectedBits.size >= expectedTotalBits) {
                            val decoded = decodeFrameBits(collectedBits)
                            collecting = false
                            preambleHits = 0
                            collectedBits.clear()
                            if (decoded != null) {
                                _state.value = _state.value.copy(
                                    lastReceivedText = decoded,
                                    statusNote = "RX decoded: \"$decoded\""
                                )
                                onPacketReceived(decoded)
                            }
                        }
                    }
                }
            } catch (t: Throwable) {
                _state.value = _state.value.copy(
                    statusNote = "RX stopped: ${t.message ?: "Mic error"}"
                )
            } finally {
                listeningActive = false
                if (activeRecorder === recorder) activeRecorder = null
                runCatching { recorder?.stop() }
                runCatching { recorder?.release() }
                _state.value = _state.value.copy(isListening = false)
            }
        }
    }

    fun stopListening() {
        listeningActive = false
        val rec = activeRecorder
        activeRecorder = null
        runCatching { rec?.stop() }
        runCatching { rec?.release() }
        _state.value = _state.value.copy(
            isListening = false,
            statusNote = "RX standby"
        )
        listenThread = null
    }
}
