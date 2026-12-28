package com.example.engine

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

enum class VoicePersonaChannel(
    val key: String,
    val label: String,
    val subtitle: String,
    val ttsPitch: Float,
    val ttsRate: Float,
    val ambientPreset: HarmonyPreset?,
    val creativeSystemDirective: String?
) {
    STANDARD(
        key = "standard",
        label = "Standard Voice",
        subtitle = "Direct local GGUF voice I/O",
        ttsPitch = 1.0f,
        ttsRate = 1.02f,
        ambientPreset = null,
        creativeSystemDirective = null
    ),
    ELECTRICITY(
        key = "electricity",
        label = "Electricity (60Hz)",
        subtitle = "Creative physics persona + 60Hz hum synth",
        ttsPitch = 0.86f,
        ttsRate = 1.08f,
        ambientPreset = HarmonyPreset.ELECTRICITY_60HZ,
        creativeSystemDirective = "Creative Persona Mode (Fictional Roleplay): Adopt an expressive, playful first-person creative voice inspired by electrical physics—voltage, current, frequency, circuits, and electromagnetic fields. Keep answers concise for spoken playback, stay helpful, and remain grounded in real science when asked factual questions."
    )
}

enum class VoiceModPreset(
    val key: String,
    val label: String,
    val pitch: Float,
    val rate: Float
) {
    NATURAL("natural", "Natural", 1.00f, 1.02f),
    WARM("warm", "Warm", 0.90f, 0.94f),
    CRISP("crisp", "Crisp Fast", 1.08f, 1.22f),
    DEEP_SYNTH("deep", "Deep Synth", 0.72f, 0.96f),
    ELECTRIC_60HZ("electric", "60Hz Current", 0.86f, 1.08f),
    RECURSIVE("recursive", "Recursive", 0.95f, 1.12f)
}

data class SystemVoiceOption(
    val name: String,
    val label: String,
    val isOffline: Boolean
)

data class VoiceChannelState(
    val channel: VoicePersonaChannel = VoicePersonaChannel.STANDARD,
    val modPreset: VoiceModPreset = VoiceModPreset.NATURAL,
    val pitch: Float = 1.0f,
    val speechRate: Float = 1.02f,
    val autoTuneWithNcm: Boolean = true,
    val autoSpeakReplies: Boolean = false,
    val ambientAudioOn: Boolean = false,
    val isListening: Boolean = false,
    val isSpeaking: Boolean = false,
    val partialTranscript: String = "",
    val ttsReady: Boolean = false,
    val selectedVoiceName: String? = null,
    val availableVoices: List<SystemVoiceOption> = emptyList(),
    val lastError: String? = null
)

/**
 * On-device Voice Channel combining Android SpeechRecognizer (mic input) and
 * Android TextToSpeech (spoken output) so users can speak to and hear local GGUF models.
 */
class VoiceChannelEngine(private val context: Context) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val _state = MutableStateFlow(VoiceChannelState())
    val state: StateFlow<VoiceChannelState> = _state.asStateFlow()

    private var tts: TextToSpeech? = null
    private var recognizer: SpeechRecognizer? = null

    init {
        initTts()
    }

    private fun initTts() {
        runCatching {
            tts = TextToSpeech(context.applicationContext) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    runCatching { tts?.language = Locale.getDefault() }
                    tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {
                            _state.value = _state.value.copy(isSpeaking = true)
                        }

                        override fun onDone(utteranceId: String?) {
                            _state.value = _state.value.copy(isSpeaking = false)
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            _state.value = _state.value.copy(isSpeaking = false)
                        }
                    })
                    val installed = runCatching {
                        val defLang = Locale.getDefault().language
                        tts?.voices
                            ?.filter { !defLang.isNotBlank() || it.locale.language == defLang }
                            ?.sortedByDescending { !it.isNetworkConnectionRequired }
                            ?.take(12)
                            ?.map { v ->
                                val short = v.name.substringAfterLast('-').substringAfterLast('#').take(14)
                                val tag = if (!v.isNetworkConnectionRequired) "Offline" else "Net"
                                SystemVoiceOption(
                                    name = v.name,
                                    label = "$short ($tag)",
                                    isOffline = !v.isNetworkConnectionRequired
                                )
                            }.orEmpty()
                    }.getOrDefault(emptyList())
                    _state.value = _state.value.copy(
                        ttsReady = true,
                        availableVoices = installed,
                        selectedVoiceName = _state.value.selectedVoiceName ?: installed.firstOrNull()?.name
                    )
                }
            }
        }
    }

    fun selectSystemVoice(voiceName: String) {
        val engine = tts
        runCatching {
            val match = engine?.voices?.firstOrNull { it.name == voiceName }
            if (match != null) {
                engine.voice = match
                _state.value = _state.value.copy(selectedVoiceName = match.name)
            }
        }
    }

    fun selectChannel(channel: VoicePersonaChannel) {
        val current = _state.value
        val preset = if (channel == VoicePersonaChannel.ELECTRICITY) VoiceModPreset.ELECTRIC_60HZ else current.modPreset
        _state.value = current.copy(
            channel = channel,
            modPreset = preset,
            pitch = channel.ttsPitch,
            speechRate = channel.ttsRate,
            autoSpeakReplies = if (channel == VoicePersonaChannel.ELECTRICITY) true else current.autoSpeakReplies,
            lastError = null
        )
    }

    fun selectModPreset(preset: VoiceModPreset) {
        _state.value = _state.value.copy(
            modPreset = preset,
            pitch = preset.pitch,
            speechRate = preset.rate
        )
    }

    fun setPitch(value: Float) {
        _state.value = _state.value.copy(pitch = value.coerceIn(0.55f, 1.65f))
    }

    fun setSpeechRate(value: Float) {
        _state.value = _state.value.copy(speechRate = value.coerceIn(0.60f, 1.85f))
    }

    fun setAutoTuneWithNcm(enabled: Boolean) {
        _state.value = _state.value.copy(autoTuneWithNcm = enabled)
    }

    /** Recursively modulates voice cadence subtly from NCM resonance/coherence when enabled. */
    fun updateFromNcm(resonance: Float, coherence: Float) {
        val st = _state.value
        if (!st.autoTuneWithNcm) return
        val base = st.modPreset
        val pitchShift = (resonance - 0.65f) * 0.14f
        val rateShift = (coherence - 0.65f) * 0.16f
        _state.value = st.copy(
            pitch = (base.pitch + pitchShift).coerceIn(0.55f, 1.65f),
            speechRate = (base.rate + rateShift).coerceIn(0.60f, 1.85f)
        )
    }

    fun testVoice() {
        val st = _state.value
        val sample = if (st.channel == VoicePersonaChannel.ELECTRICITY) {
            "Current online at sixty hertz. Pitch ${String.format(Locale.US, "%.2f", st.pitch)}, rate ${String.format(Locale.US, "%.2f", st.speechRate)}."
        } else {
            "LocalForge voice online. Mod preset ${st.modPreset.label}, pitch ${String.format(Locale.US, "%.2f", st.pitch)}, speed ${String.format(Locale.US, "%.2f", st.speechRate)}."
        }
        speak(sample)
    }

    fun setAutoSpeak(enabled: Boolean) {
        _state.value = _state.value.copy(autoSpeakReplies = enabled)
        if (!enabled) stopSpeaking()
    }

    fun setAmbientFlag(active: Boolean) {
        _state.value = _state.value.copy(ambientAudioOn = active)
    }

    private val speechQueue = EmergentSpeechAndUpdateQueue()

    fun speakQueued(text: String, source: SpeechSource = SpeechSource.AI_REPLY, flush: Boolean = false) {
        val engine = tts ?: return
        if (!_state.value.ttsReady) return
        val clean = sanitizeForSpeech(text)
        if (clean.isBlank()) return
        if (!flush) {
            speechQueue.enqueue(source, clean)
        }
        val st = _state.value
        val mode = if (flush) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
        mainHandler.post {
            runCatching {
                st.selectedVoiceName?.let { chosen ->
                    engine.voices?.firstOrNull { it.name == chosen }?.let { engine.voice = it }
                }
                engine.setPitch(st.pitch.coerceIn(0.55f, 1.65f))
                engine.setSpeechRate(st.speechRate.coerceIn(0.60f, 1.85f))
                engine.speak(clean, mode, null, "nexus_${source.name.lowercase()}_${System.currentTimeMillis()}")
            }
        }
    }

    fun speak(text: String) {
        // Default QUEUE_ADD so emergent speech & AI replies mesh cleanly without canceling each other.
        speakQueued(text, source = SpeechSource.AI_REPLY, flush = false)
    }

    fun stopSpeaking() {
        speechQueue.clearAll()
        mainHandler.post {
            runCatching { tts?.stop() }
            _state.value = _state.value.copy(isSpeaking = false)
        }
    }

    fun startListening(onFinalTranscript: (String) -> Unit) {
        mainHandler.post {
            if (!SpeechRecognizer.isRecognitionAvailable(context)) {
                _state.value = _state.value.copy(
                    isListening = false,
                    lastError = "No on-device speech recognizer found on this Android device"
                )
                return@post
            }

            stopSpeaking()
            stopListeningInternal()

            val sr = SpeechRecognizer.createSpeechRecognizer(context.applicationContext)
            recognizer = sr
            sr.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    _state.value = _state.value.copy(isListening = true, partialTranscript = "", lastError = null)
                }

                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}

                override fun onEndOfSpeech() {
                    _state.value = _state.value.copy(isListening = false)
                }

                override fun onError(error: Int) {
                    val label = when (error) {
                        SpeechRecognizer.ERROR_AUDIO -> "Audio capture error"
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission required"
                        SpeechRecognizer.ERROR_NO_MATCH -> "Didn't catch that — tap mic and try again"
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "No speech detected"
                        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                            "Speech service needs offline language pack or network"
                        else -> "Speech recognizer stopped ($error)"
                    }
                    _state.value = _state.value.copy(isListening = false, partialTranscript = "", lastError = label)
                }

                override fun onResults(results: Bundle?) {
                    val text = results
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        ?.trim()
                        .orEmpty()
                    _state.value = _state.value.copy(isListening = false, partialTranscript = "", lastError = null)
                    if (text.isNotEmpty()) {
                        onFinalTranscript(text)
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    val partial = partialResults
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        ?.trim()
                        .orEmpty()
                    if (partial.isNotEmpty()) {
                        _state.value = _state.value.copy(partialTranscript = partial)
                    }
                }

                override fun onEvent(eventType: Int, params: Bundle?) {}
            })

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            }
            runCatching { sr.startListening(intent) }.onFailure { err ->
                _state.value = _state.value.copy(isListening = false, lastError = err.message)
            }
        }
    }

    fun stopListening() {
        mainHandler.post { stopListeningInternal() }
    }

    private fun stopListeningInternal() {
        runCatching { recognizer?.stopListening() }
        runCatching { recognizer?.cancel() }
        runCatching { recognizer?.destroy() }
        recognizer = null
        _state.value = _state.value.copy(isListening = false, partialTranscript = "")
    }

    fun release() {
        mainHandler.post {
            stopListeningInternal()
            runCatching { tts?.stop() }
            runCatching { tts?.shutdown() }
            tts = null
        }
    }

    private fun sanitizeForSpeech(raw: String): String {
        return raw
            .replace(Regex("```[\\s\\S]*?```"), " [code block] ")
            .replace(Regex("<think>[\\s\\S]*?</think>", RegexOption.IGNORE_CASE), "")
            .replace(Regex("[*_#`~>|]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(1200)
    }
}
