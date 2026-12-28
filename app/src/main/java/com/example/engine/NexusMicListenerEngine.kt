package com.example.engine

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.io.FileOutputStream
import kotlin.math.min

enum class MicListenerStatus(val label: String) {
    PAUSED("Paused"),
    LISTENING("Listening"),
    MUTED("Muted"),
    PERMISSION_NEEDED("Permission needed"),
    ERROR("Error")
}

data class ListenLogEntry(
    val timestampMs: Long,
    val nodeId: String,
    val text: String,
    val deltaHash: String = "",
    val source: String = "LOCAL" // "LOCAL" or "MESH_RX"
)

data class NexusMicListenerState(
    val status: MicListenerStatus = MicListenerStatus.PAUSED,
    val isEnabled: Boolean = false,
    val isMuted: Boolean = false,
    val offlinePreferred: Boolean = true,
    val latestHeardText: String = "",
    val partialText: String = "",
    val lastError: String? = null,
    val consecutiveErrors: Int = 0,
    val nextRetryDelayMs: Long = 0L,
    val totalHeardCount: Int = 0,
    val totalBroadcastCount: Int = 0,
    val shareTranscriptsOverMesh: Boolean = false,
    val isEncryptedBroadcastReady: Boolean = false,
    val recentEntries: List<ListenLogEntry> = emptyList(),
    val logEntryCount: Int = 0
)

/**
 * Pure-Kotlin protocol, backoff, and append-only log codec for the continuous
 * Nexus mic listener. Zero Android/org.json dependencies so it is 100% JVM-testable.
 */
object NexusMicProtocol {
    const val HEARD_PREFIX = "NEXUS_HEARD"
    const val UDP_PORT = OfflineMeshState.DEFAULT_PORT // 47470
    const val LOG_FILE_NAME = "nexus_listen_log.txt"

    /**
     * Exact wire format required for UDP :47470 mesh broadcast:
     * `NEXUS_HEARD|nodeId|text`
     */
    fun formatHeardPacket(nodeId: String, text: String): String {
        val cleanId = nodeId.trim().replace("|", "_").replace("\r", "").replace("\n", "").ifBlank { "node" }
        val cleanText = text.trim()
            .replace("\r", " ")
            .replace("\n", " ")
            .replace("|", "/")
            .replace(Regex("\\s+"), " ")
            .take(360)
        return "$HEARD_PREFIX|$cleanId|$cleanText"
    }

    /** Parses an incoming `NEXUS_HEARD|nodeId|text` frame strictly. */
    fun parseHeardPacket(raw: String): Pair<String, String>? {
        if (!raw.startsWith("$HEARD_PREFIX|")) return null
        val rest = raw.removePrefix("$HEARD_PREFIX|")
        val sep = rest.indexOf('|')
        if (sep <= 0) return null
        val nodeId = rest.substring(0, sep).trim()
        val text = rest.substring(sep + 1).trim()
        if (nodeId.isBlank() || text.isBlank()) return null
        return nodeId to text
    }

    /**
     * Calm retry/backoff delay (ms) to prevent busy-looping on SpeechRecognizer errors.
     * Returns `-1L` when recognition must halt until the user grants RECORD_AUDIO.
     */
    fun computeRetryDelayMs(errorCode: Int, consecutiveErrors: Int): Long {
        val attempt = consecutiveErrors.coerceAtLeast(1)
        return when (errorCode) {
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> -1L
            SpeechRecognizer.ERROR_NO_MATCH,
            SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> 900L
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
            SpeechRecognizer.ERROR_CLIENT -> min(1_800L * (1L shl min(attempt - 1, 2)), 8_000L)
            else -> min(1_500L * (1L shl min(attempt - 1, 4)), 30_000L)
        }
    }

    fun formatLogLine(entry: ListenLogEntry): String {
        val safeId = escapeField(entry.nodeId)
        val safeHash = escapeField(entry.deltaHash)
        val safeSource = escapeField(entry.source)
        val safeText = escapeField(entry.text)
        return "${entry.timestampMs}|$safeId|$safeHash|$safeSource|$safeText"
    }

    fun parseLogLine(line: String): ListenLogEntry? {
        if (line.isBlank()) return null
        val parts = line.split('|', limit = 5)
        if (parts.size < 5) return null
        val ts = parts[0].toLongOrNull() ?: return null
        val nodeId = unescapeField(parts[1]).trim()
        val deltaHash = unescapeField(parts[2]).trim()
        val source = unescapeField(parts[3]).trim().ifBlank { "LOCAL" }
        val text = unescapeField(parts[4]).trim()
        if (nodeId.isBlank() || text.isBlank()) return null
        return ListenLogEntry(
            timestampMs = ts,
            nodeId = nodeId,
            text = text,
            deltaHash = deltaHash,
            source = source
        )
    }

    private fun escapeField(raw: String): String = raw
        .replace("\\", "\\\\")
        .replace("|", "\\p")
        .replace("\r", " ")
        .replace("\n", "\\n")

    private fun unescapeField(raw: String): String {
        val sb = StringBuilder(raw.length)
        var i = 0
        while (i < raw.length) {
            val ch = raw[i]
            if (ch == '\\' && i + 1 < raw.length) {
                when (raw[i + 1]) {
                    '\\' -> sb.append('\\')
                    'p' -> sb.append('|')
                    'n' -> sb.append('\n')
                    else -> sb.append(raw[i + 1])
                }
                i += 2
            } else {
                sb.append(ch)
                i += 1
            }
        }
        return sb.toString()
    }

    /** Append-only writer — never truncates, overwrites, or clears previous entries. */
    fun appendToFile(file: File, entry: ListenLogEntry) {
        file.parentFile?.mkdirs()
        val line = formatLogLine(entry) + "\n"
        FileOutputStream(file, /* append = */ true).use { fos ->
            fos.write(line.toByteArray(Charsets.UTF_8))
            fos.flush()
        }
    }

    fun readRecentFromFile(file: File, maxEntries: Int = 50): Pair<List<ListenLogEntry>, Int> {
        if (!file.exists()) return emptyList<ListenLogEntry>() to 0
        val lines = file.readLines(Charsets.UTF_8).filter { it.isNotBlank() }
        val parsed = lines.mapNotNull(::parseLogLine)
        return parsed.takeLast(maxEntries).reversed() to parsed.size
    }
}

/**
 * Continuous offline-preferred microphone listener using Android [SpeechRecognizer]
 * with `EXTRA_PREFER_OFFLINE = true`.
 *
 * Offline fallback note:
 * On devices where Google/platform SpeechRecognizer is unavailable or lacks an installed
 * offline language pack (e.g. `ERROR_LANGUAGE_UNAVAILABLE` / `isRecognitionAvailable() == false`),
 * swap the capture backend with a local **Vosk** (`org.vosk:vosk-android` streaming model) or
 * **whisper.cpp** JNI library feeding audio frames from `AudioRecord` into the same
 * `handleFinalTranscript(...)` pipeline below — zero cloud APIs or paid services required.
 */
class NexusMicListenerEngine(
    private val context: Context,
    private val nodeIdProvider: () -> String,
    private val onTranscriptAccepted: (ListenLogEntry) -> Unit
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val logFile: File = File(context.filesDir, NexusMicProtocol.LOG_FILE_NAME)

    private val _state = MutableStateFlow(NexusMicListenerState())
    val state: StateFlow<NexusMicListenerState> = _state.asStateFlow()

    private var recognizer: SpeechRecognizer? = null

    @Volatile
    private var sessionGeneration: Long = 0L

    @Volatile
    private var loopEnabled: Boolean = false

    @Volatile
    private var hardMuted: Boolean = false

    private var consecutiveErrors: Int = 0

    init {
        val (recent, count) = runCatching { NexusMicProtocol.readRecentFromFile(logFile) }
            .getOrDefault(emptyList<ListenLogEntry>() to 0)
        _state.value = _state.value.copy(
            recentEntries = recent,
            logEntryCount = count,
            latestHeardText = recent.firstOrNull()?.text.orEmpty()
        )
    }

    fun hasRecordAudioPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    fun markPermissionDenied() {
        val gen = ++sessionGeneration
        loopEnabled = false
        mainHandler.post {
            if (gen != sessionGeneration) return@post
            mainHandler.removeCallbacksAndMessages(null)
            destroyRecognizer()
            _state.value = _state.value.copy(
                status = MicListenerStatus.PERMISSION_NEEDED,
                isEnabled = false,
                partialText = "",
                lastError = "Microphone permission (RECORD_AUDIO) is required. Grant it to listen offline."
            )
        }
    }

    /** Explicitly enables (or unmutes and starts) the continuous offline listen loop. */
    fun enableListening() {
        if (!hasRecordAudioPermission()) {
            markPermissionDenied()
            return
        }
        hardMuted = false
        loopEnabled = true
        consecutiveErrors = 0
        val gen = ++sessionGeneration
        mainHandler.post {
            if (gen != sessionGeneration || hardMuted || !loopEnabled) return@post
            mainHandler.removeCallbacksAndMessages(null)
            _state.value = _state.value.copy(
                status = MicListenerStatus.LISTENING,
                isEnabled = true,
                isMuted = false,
                lastError = null,
                consecutiveErrors = 0,
                nextRetryDelayMs = 0L
            )
            startRecognitionSession(gen)
        }
    }

    /** Soft pause: stops recognition loop cleanly without locking mute flag. */
    fun pauseListening() {
        loopEnabled = false
        val gen = ++sessionGeneration
        mainHandler.post {
            if (gen != sessionGeneration) return@post
            mainHandler.removeCallbacksAndMessages(null)
            destroyRecognizer()
            if (!hardMuted) {
                _state.value = _state.value.copy(
                    status = MicListenerStatus.PAUSED,
                    isEnabled = false,
                    partialText = "",
                    nextRetryDelayMs = 0L
                )
            }
        }
    }

    /**
     * Hard stop / mute: immediately cancels recognition, kills all pending retries,
     * and blocks all further broadcasts and GGUF context updates until explicitly re-enabled.
     */
    fun hardStopMute() {
        hardMuted = true
        loopEnabled = false
        consecutiveErrors = 0
        ++sessionGeneration
        mainHandler.post {
            mainHandler.removeCallbacksAndMessages(null)
            destroyRecognizer()
            _state.value = _state.value.copy(
                status = MicListenerStatus.MUTED,
                isEnabled = false,
                isMuted = true,
                partialText = "",
                lastError = null,
                consecutiveErrors = 0,
                nextRetryDelayMs = 0L
            )
        }
    }

    /** Explicit user opt-in for broadcasting heard transcripts (default = false / private). */
    fun setShareTranscriptsOverMesh(enabled: Boolean) {
        _state.value = _state.value.copy(shareTranscriptsOverMesh = enabled)
    }

    fun setEncryptedBroadcastReady(ready: Boolean) {
        _state.value = _state.value.copy(isEncryptedBroadcastReady = ready)
    }

    /** Appends a transcript received from another mesh peer (`NEXUS_HEARD|nodeId|text`). */
    fun recordRemoteHeard(peerNodeId: String, text: String) {
        if (hardMuted) return
        val entry = ListenLogEntry(
            timestampMs = System.currentTimeMillis(),
            nodeId = peerNodeId,
            text = text,
            source = "MESH_RX"
        )
        appendEntryInternal(entry)
    }

    fun markBroadcastSent() {
        _state.value = _state.value.copy(totalBroadcastCount = _state.value.totalBroadcastCount + 1)
    }

    /** Attaches the computed recursive context delta hash to the latest UI entry without altering the log file history. */
    fun updateLatestDeltaHash(entryTimestampMs: Long, deltaHash: String) {
        val cur = _state.value
        val updated = cur.recentEntries.map {
            if (it.timestampMs == entryTimestampMs && it.deltaHash.isBlank()) it.copy(deltaHash = deltaHash) else it
        }
        _state.value = cur.copy(recentEntries = updated)
    }

    fun release() {
        hardStopMute()
    }

    private fun startRecognitionSession(gen: Long) {
        if (gen != sessionGeneration || hardMuted || !loopEnabled) return
        if (!hasRecordAudioPermission()) {
            markPermissionDenied()
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            _state.value = _state.value.copy(
                status = MicListenerStatus.ERROR,
                isEnabled = false,
                lastError = "No on-device SpeechRecognizer available (fallback: integrate Vosk or whisper.cpp offline engine)."
            )
            loopEnabled = false
            return
        }

        destroyRecognizer()
        val sr = runCatching { SpeechRecognizer.createSpeechRecognizer(context.applicationContext) }.getOrNull()
        if (sr == null) {
            scheduleRestart(gen, 2_500L, "Could not create SpeechRecognizer")
            return
        }
        recognizer = sr
        sr.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                if (gen != sessionGeneration || hardMuted || !loopEnabled) return
                _state.value = _state.value.copy(
                    status = MicListenerStatus.LISTENING,
                    isEnabled = true,
                    partialText = "",
                    lastError = null
                )
            }

            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}

            override fun onError(error: Int) {
                if (gen != sessionGeneration || hardMuted || !loopEnabled) return
                val delayMs = NexusMicProtocol.computeRetryDelayMs(error, consecutiveErrors + 1)
                val label = when (error) {
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission required"
                    SpeechRecognizer.ERROR_NO_MATCH -> "Listening (no speech matched)"
                    SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Listening (silence timeout)"
                    SpeechRecognizer.ERROR_AUDIO -> "Audio capture error — retrying"
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Recognizer busy — backing off"
                    SpeechRecognizer.ERROR_NETWORK,
                    SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                        "Offline speech pack unavailable (install offline pack or use Vosk/whisper.cpp)"
                    else -> "Recognizer error $error — backing off"
                }
                if (delayMs < 0L) {
                    markPermissionDenied()
                    return
                }
                if (error != SpeechRecognizer.ERROR_NO_MATCH && error != SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                    consecutiveErrors += 1
                }
                scheduleRestart(gen, delayMs, label, isQuietTimeout = error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT)
            }

            override fun onResults(results: Bundle?) {
                if (gen != sessionGeneration || hardMuted || !loopEnabled) return
                val text = results
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                    ?.trim()
                    .orEmpty()
                consecutiveErrors = 0
                if (text.isNotEmpty() && !hardMuted && loopEnabled) {
                    val entry = ListenLogEntry(
                        timestampMs = System.currentTimeMillis(),
                        nodeId = nodeIdProvider().ifBlank { "node" },
                        text = text,
                        source = "LOCAL"
                    )
                    appendEntryInternal(entry)
                    onTranscriptAccepted(entry)
                }
                // Automatic continuous restart with short calm gap (prevents busy-loop)
                scheduleRestart(gen, 350L, null, isQuietTimeout = true)
            }

            override fun onPartialResults(partialResults: Bundle?) {
                if (gen != sessionGeneration || hardMuted || !loopEnabled) return
                val partial = partialResults
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                    ?.trim()
                    .orEmpty()
                if (partial.isNotEmpty()) {
                    _state.value = _state.value.copy(partialText = partial)
                }
            }

            override fun onEvent(eventType: Int, params: Bundle?) {}
        })

        // Prefer offline recognition; no paid cloud API is configured.
        // Fallback note: if this device lacks an offline Android SpeechRecognizer pack,
        // swap in Vosk or whisper.cpp local inference reading PCM from AudioRecord.
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
        runCatching { sr.startListening(intent) }.onFailure { err ->
            consecutiveErrors += 1
            scheduleRestart(gen, 2_500L, err.message ?: "Failed to start SpeechRecognizer")
        }
    }

    private fun scheduleRestart(
        gen: Long,
        delayMs: Long,
        note: String?,
        isQuietTimeout: Boolean = false
    ) {
        if (gen != sessionGeneration || hardMuted || !loopEnabled) return
        destroyRecognizer()
        _state.value = _state.value.copy(
            status = if (isQuietTimeout) MicListenerStatus.LISTENING else MicListenerStatus.ERROR,
            partialText = "",
            lastError = if (isQuietTimeout) null else note,
            consecutiveErrors = consecutiveErrors,
            nextRetryDelayMs = delayMs
        )
        mainHandler.postDelayed({
            if (gen == sessionGeneration && !hardMuted && loopEnabled) {
                startRecognitionSession(gen)
            }
        }, delayMs.coerceAtLeast(350L))
    }

    private fun appendEntryInternal(entry: ListenLogEntry) {
        runCatching { NexusMicProtocol.appendToFile(logFile, entry) }
        val cur = _state.value
        _state.value = cur.copy(
            latestHeardText = entry.text,
            partialText = "",
            totalHeardCount = if (entry.source == "LOCAL") cur.totalHeardCount + 1 else cur.totalHeardCount,
            logEntryCount = cur.logEntryCount + 1,
            recentEntries = (listOf(entry) + cur.recentEntries).take(50)
        )
    }

    private fun destroyRecognizer() {
        runCatching { recognizer?.stopListening() }
        runCatching { recognizer?.cancel() }
        runCatching { recognizer?.destroy() }
        recognizer = null
    }
}
