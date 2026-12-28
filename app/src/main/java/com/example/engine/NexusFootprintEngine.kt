package com.example.engine

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.example.data.model.EngramDomain
import com.example.data.model.EngramEntity
import com.example.forge.PhoneFolderBridge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.math.abs

data class NexusSourceCounters(
    val folderFileCount: Int = 0,
    val folderTotalBytes: Long = 0L,
    val workspaceCount: Int = 0,
    val workspaceFileCount: Int = 0,
    val specimenCount: Int = 0,
    val engramCount: Int = 0,
    val blackboardCount: Int = 0,
    val chatMessageCount: Int = 0,
    val modelCount: Int = 0,
    val sensorEnergy: Float = 0f,
    val swarmOrderR: Float = 0.68f,
    val batteryPct: Int = 100,
    val thermalLevel: String = ThermalLevel.NORMAL.name,
    val lastAirLinkRx: String = "",
    val importedFootprintCount: Int = 0
)

data class NexusState(
    val autoUpdateEnabled: Boolean = true,
    val pulseCount: Int = 0,
    val lastPulseMs: Long = 0L,
    val fingerprintHash: String = "00000000",
    val noveltyScore: Float = 0f,
    val lastDeltaSummary: String = "Nexus online — awaiting first authorized pulse.",
    val importedCount: Int = 0,
    val timeline: List<String> = emptyList(),
    val lastCounters: NexusSourceCounters = NexusSourceCounters()
) {
    fun authorizedSourcesLabel(): String = buildString {
        append("Folder ${lastCounters.folderFileCount}")
        append(" · Workspaces ${lastCounters.workspaceCount}")
        append(" · Engrams ${lastCounters.engramCount}")
        append(" · Photos ${lastCounters.specimenCount}")
        append(" · Exports $importedCount")
    }
}

data class NexusPulseResult(
    val nextState: NexusState,
    val hasMaterialChange: Boolean,
    val blackboardSummary: String?,
    val curiosityNudge: Float,
    val coherenceNudge: Float
)

data class ParsedFootprintExport(
    val fileName: String,
    val kindLabel: String,
    val itemCount: Int,
    val topKeywords: List<String>,
    val summary: String,
    val byteSize: Int
)

/**
 * The Nexus Real-Time Self-Updating Footprint Engine.
 * Continuously fuses ONLY user-authorized, on-device sources inside LocalForge:
 *   • Granted phone folder (zero-permission SAF OpenDocumentTree)
 *   • User-imported digital footprint exports (JSON/CSV/HTML bookmarks/ICS/TXT/MD via OpenDocument)
 *   • App Forge workspaces, Engram memory graph, Photo Lab specimens, Router Chat, Shared Blackboard
 *   • Live RAM/battery/thermal telemetry, hardware sensors (when toggled), Phase Swarm, and Acoustic Air-Link
 *
 * Strictly zero prohibited permissions — never scrapes SMS, call logs, contacts, notifications, or other apps.
 */
object NexusFootprintEngine {

    private const val STORE_FILE = "nexus_state.json"
    private const val MAX_TIMELINE = 12
    private const val MAX_IMPORT_BYTES = 256 * 1024

    private val STOP_WORDS = setOf(
        "the", "and", "for", "that", "this", "with", "from", "have", "your", "about",
        "http", "https", "www", "com", "org", "html", "href", "true", "false", "null",
        "type", "name", "date", "time", "text", "item", "data", "json", "meta", "title",
        "into", "over", "when", "what", "will", "just", "also", "more", "some", "been",
        "were", "they", "their", "there", "which", "would", "could", "should", "href",
        "class", "style", "span", "body", "head", "add_date", "last_modified"
    )

    fun pulseIntervalMs(level: ThermalLevel): Long = when (level) {
        ThermalLevel.NORMAL -> 6_000L
        ThermalLevel.WARM -> 12_000L
        ThermalLevel.THROTTLED -> 24_000L
        ThermalLevel.CRITICAL -> 45_000L
    }

    fun computeFingerprint(c: NexusSourceCounters): String {
        val raw = buildString {
            append(c.folderFileCount).append(':')
            append(c.folderTotalBytes).append(':')
            append(c.workspaceCount).append(':')
            append(c.workspaceFileCount).append(':')
            append(c.specimenCount).append(':')
            append(c.engramCount).append(':')
            append(c.blackboardCount).append(':')
            append(c.chatMessageCount).append(':')
            append(c.modelCount).append(':')
            append((c.sensorEnergy * 20).toInt()).append(':')
            append((c.swarmOrderR * 20).toInt()).append(':')
            append(c.thermalLevel).append(':')
            append(c.lastAirLinkRx).append(':')
            append(c.importedFootprintCount)
        }
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return digest.take(4).joinToString("") { "%02x".format(it) }
    }

    /**
     * Evaluates a live Nexus pulse against the previous snapshot.
     * Emits real deltas only — never fabricates activity when nothing changed.
     */
    fun evaluatePulse(
        prev: NexusState,
        current: NexusSourceCounters,
        nowMs: Long = System.currentTimeMillis()
    ): NexusPulseResult {
        val nextHash = computeFingerprint(current)
        val p = prev.lastCounters
        val deltas = mutableListOf<String>()
        var novelty = 0f

        if (prev.pulseCount > 0) {
            val dFolder = current.folderFileCount - p.folderFileCount
            if (dFolder != 0) {
                deltas += if (dFolder > 0) "+$dFolder folder file(s)" else "$dFolder folder file(s)"
                novelty += 0.25f
            } else if (current.folderTotalBytes != p.folderTotalBytes) {
                deltas += "folder updated"
                novelty += 0.15f
            }
            val dImports = current.importedFootprintCount - p.importedFootprintCount
            if (dImports > 0) {
                deltas += "+$dImports footprint export(s)"
                novelty += 0.45f
            }
            val dEngrams = current.engramCount - p.engramCount
            if (dEngrams != 0) {
                deltas += if (dEngrams > 0) "+$dEngrams engram(s)" else "$dEngrams engram(s)"
                novelty += 0.25f
            }
            val dSpecs = current.specimenCount - p.specimenCount
            if (dSpecs > 0) {
                deltas += "+$dSpecs photo specimen(s)"
                novelty += 0.25f
            }
            val dWsFiles = current.workspaceFileCount - p.workspaceFileCount
            if (dWsFiles != 0) {
                deltas += if (dWsFiles > 0) "+$dWsFiles forge file(s)" else "$dWsFiles forge file(s)"
                novelty += 0.20f
            }
            val dChat = current.chatMessageCount - p.chatMessageCount
            if (dChat > 0) {
                deltas += "+$dChat chat turn(s)"
                novelty += 0.15f
            }
            if (current.lastAirLinkRx.isNotBlank() && current.lastAirLinkRx != p.lastAirLinkRx) {
                deltas += "Air-Link RX"
                novelty += 0.35f
            }
            val dSensor = abs(current.sensorEnergy - p.sensorEnergy)
            if (dSensor >= 0.18f) {
                deltas += "sensor ${(current.sensorEnergy * 100).toInt()}%"
                novelty += 0.18f
            }
            if (current.thermalLevel != p.thermalLevel) {
                deltas += "thermal→${current.thermalLevel}"
                novelty += 0.12f
            }
            val dSwarm = abs(current.swarmOrderR - p.swarmOrderR)
            if (dSwarm >= 0.12f) {
                deltas += "swarm R=${String.format(Locale.US, "%.2f", current.swarmOrderR)}"
                novelty += 0.18f
            }
        } else {
            deltas += "baseline captured (${current.engramCount} engrams, ${current.folderFileCount} folder files)"
            novelty = 0.20f
        }

        val hasChange = prev.pulseCount == 0 || (nextHash != prev.fingerprintHash && deltas.isNotEmpty())
        val clampedNovelty = novelty.coerceIn(0f, 1f)
        val deltaText = if (hasChange) {
            deltas.take(4).joinToString(" · ")
        } else {
            "Steady state (#$nextHash)"
        }
        val stamp = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(nowMs))
        val nextTimeline = if (hasChange) {
            (listOf("[$stamp #$nextHash] $deltaText") + prev.timeline).take(MAX_TIMELINE)
        } else {
            prev.timeline
        }

        val curiosityNudge = if (hasChange && clampedNovelty >= 0.25f) 0.03f else -0.01f
        val coherenceNudge = if (hasChange) 0.01f else 0.02f

        val nextState = prev.copy(
            pulseCount = prev.pulseCount + 1,
            lastPulseMs = nowMs,
            fingerprintHash = nextHash,
            noveltyScore = if (hasChange) clampedNovelty else (prev.noveltyScore * 0.7f),
            lastDeltaSummary = deltaText,
            importedCount = current.importedFootprintCount,
            timeline = nextTimeline,
            lastCounters = current
        )

        return NexusPulseResult(
            nextState = nextState,
            hasMaterialChange = hasChange,
            blackboardSummary = if (hasChange) "Nexus #$nextHash: $deltaText" else null,
            curiosityNudge = curiosityNudge,
            coherenceNudge = coherenceNudge
        )
    }

    /** Re-indexes the user-granted SAF folder (if any) without requesting new permissions. */
    fun refreshGrantedFolderIfAny(context: Context, currentTreeUri: String): com.example.forge.GrantedFolderState? {
        if (currentTreeUri.isBlank()) return null
        return runCatching {
            PhoneFolderBridge.indexTree(context, Uri.parse(currentTreeUri))
        }.getOrNull()
    }

    /** Reads and parses a user-selected digital footprint export file (JSON, CSV, HTML, ICS, TXT, MD). */
    suspend fun ingestFootprintUri(context: Context, uri: Uri): Result<ParsedFootprintExport> = withContext(Dispatchers.IO) {
        runCatching {
            var name = "footprint_export"
            runCatching {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst() && !c.isNull(0)) name = c.getString(0) ?: name
                }
            }
            val bytes = context.contentResolver.openInputStream(uri)?.use { stream ->
                val buffer = ByteArray(MAX_IMPORT_BYTES)
                var readTotal = 0
                while (readTotal < MAX_IMPORT_BYTES) {
                    val n = stream.read(buffer, readTotal, MAX_IMPORT_BYTES - readTotal)
                    if (n <= 0) break
                    readTotal += n
                }
                buffer.copyOf(readTotal)
            } ?: throw IllegalStateException("Unable to read selected file")

            parseFootprintExport(name, String(bytes, Charsets.UTF_8))
        }
    }

    fun parseFootprintExport(fileName: String, content: String): ParsedFootprintExport {
        val lower = fileName.lowercase(Locale.US)
        val trimmed = content.trim()
        val (kind, count) = when {
            lower.endsWith(".json") || trimmed.startsWith("[") || trimmed.startsWith("{") -> {
                val items = runCatching {
                    when {
                        trimmed.startsWith("[") -> JSONArray(trimmed).length()
                        else -> JSONObject(trimmed).length()
                    }
                }.getOrDefault(trimmed.lineSequence().count { it.isNotBlank() })
                "JSON Archive" to items
            }
            lower.endsWith(".html") || lower.endsWith(".htm") -> {
                val links = Regex("(?i)<a\\s[^>]*href=").findAll(trimmed).count()
                "HTML Bookmarks" to if (links > 0) links else trimmed.lineSequence().count { it.isNotBlank() }
            }
            lower.endsWith(".ics") -> {
                val events = Regex("(?i)BEGIN:VEVENT").findAll(trimmed).count()
                "Calendar ICS" to events
            }
            lower.endsWith(".csv") -> {
                val rows = trimmed.lineSequence().count { it.isNotBlank() }.let { if (it > 1) it - 1 else it }
                "CSV Table" to rows
            }
            else -> {
                "Text / Notes" to trimmed.lineSequence().count { it.isNotBlank() }
            }
        }

        val freq = HashMap<String, Int>()
        Regex("[a-zA-Z]{4,}").findAll(trimmed.take(60_000)).forEach { match ->
            val word = match.value.lowercase(Locale.US)
            if (word !in STOP_WORDS) {
                freq[word] = (freq[word] ?: 0) + 1
            }
        }
        val topKeywords = freq.entries
            .sortedByDescending { it.value }
            .take(10)
            .map { it.key }

        val summary = buildString {
            append("$kind '$fileName' ($count entries)")
            if (topKeywords.isNotEmpty()) {
                append(" · topics: ").append(topKeywords.take(6).joinToString(", "))
            }
        }

        return ParsedFootprintExport(
            fileName = fileName,
            kindLabel = kind,
            itemCount = count,
            topKeywords = topKeywords,
            summary = summary,
            byteSize = content.toByteArray(Charsets.UTF_8).size
        )
    }

    fun toEngram(parsed: ParsedFootprintExport): EngramEntity = EngramEntity(
        id = UUID.randomUUID().toString(),
        title = "Nexus Footprint: ${parsed.fileName.take(44)}",
        summary = SharedBlackboard.compress(parsed.summary, 280),
        domain = EngramDomain.ARCHITECTURE.key,
        keywords = parsed.topKeywords.joinToString(", "),
        salience = 0.88f,
        evolutionCount = 1,
        sourceRole = "nexus"
    )

    fun save(context: Context, state: NexusState) {
        runCatching {
            val tl = JSONArray().apply { state.timeline.forEach { put(it) } }
            val c = state.lastCounters
            val co = JSONObject().apply {
                put("folderFileCount", c.folderFileCount)
                put("folderTotalBytes", c.folderTotalBytes)
                put("workspaceCount", c.workspaceCount)
                put("workspaceFileCount", c.workspaceFileCount)
                put("specimenCount", c.specimenCount)
                put("engramCount", c.engramCount)
                put("blackboardCount", c.blackboardCount)
                put("chatMessageCount", c.chatMessageCount)
                put("modelCount", c.modelCount)
                put("sensorEnergy", c.sensorEnergy.toDouble())
                put("swarmOrderR", c.swarmOrderR.toDouble())
                put("batteryPct", c.batteryPct)
                put("thermalLevel", c.thermalLevel)
                put("lastAirLinkRx", c.lastAirLinkRx)
                put("importedFootprintCount", c.importedFootprintCount)
            }
            val json = JSONObject().apply {
                put("autoUpdateEnabled", state.autoUpdateEnabled)
                put("pulseCount", state.pulseCount)
                put("lastPulseMs", state.lastPulseMs)
                put("fingerprintHash", state.fingerprintHash)
                put("noveltyScore", state.noveltyScore.toDouble())
                put("lastDeltaSummary", state.lastDeltaSummary)
                put("importedCount", state.importedCount)
                put("timeline", tl)
                put("lastCounters", co)
            }.toString()
            AtomicFileStore.writeTextAtomic(File(context.filesDir, STORE_FILE), json, Charsets.UTF_8)
        }
    }

    fun load(context: Context): NexusState = runCatching {
        val f = File(context.filesDir, STORE_FILE)
        val raw = AtomicFileStore.readTextValidated(f, Charsets.UTF_8) {
            AtomicFileStore.looksLikeCompleteJson(it)
        }.content ?: return NexusState()
        val o = JSONObject(raw)
        val tlArr = o.optJSONArray("timeline") ?: JSONArray()
        val tl = List(tlArr.length()) { tlArr.optString(it) }.filter { it.isNotBlank() }
        val co = o.optJSONObject("lastCounters")
        val counters = if (co != null) {
            NexusSourceCounters(
                folderFileCount = co.optInt("folderFileCount", 0),
                folderTotalBytes = co.optLong("folderTotalBytes", 0L),
                workspaceCount = co.optInt("workspaceCount", 0),
                workspaceFileCount = co.optInt("workspaceFileCount", 0),
                specimenCount = co.optInt("specimenCount", 0),
                engramCount = co.optInt("engramCount", 0),
                blackboardCount = co.optInt("blackboardCount", 0),
                chatMessageCount = co.optInt("chatMessageCount", 0),
                modelCount = co.optInt("modelCount", 0),
                sensorEnergy = co.optDouble("sensorEnergy", 0.0).toFloat(),
                swarmOrderR = co.optDouble("swarmOrderR", 0.68).toFloat(),
                batteryPct = co.optInt("batteryPct", 100),
                thermalLevel = co.optString("thermalLevel", ThermalLevel.NORMAL.name),
                lastAirLinkRx = co.optString("lastAirLinkRx", ""),
                importedFootprintCount = co.optInt("importedFootprintCount", 0)
            )
        } else NexusSourceCounters()

        NexusState(
            autoUpdateEnabled = o.optBoolean("autoUpdateEnabled", true),
            pulseCount = o.optInt("pulseCount", 0),
            lastPulseMs = o.optLong("lastPulseMs", 0L),
            fingerprintHash = o.optString("fingerprintHash", "00000000"),
            noveltyScore = o.optDouble("noveltyScore", 0.0).toFloat(),
            lastDeltaSummary = o.optString("lastDeltaSummary", "Nexus online — awaiting pulse."),
            importedCount = o.optInt("importedCount", 0),
            timeline = tl,
            lastCounters = counters
        )
    }.getOrDefault(NexusState())
}
