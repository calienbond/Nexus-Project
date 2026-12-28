package com.example.engine

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

enum class RingTaskKind(val code: String, val label: String) {
    MATH_EVAL("MATH", "Math Eval"),
    PHASE_SYNC("SYNC", "Phase Check"),
    SHA256_CHECK("HASH", "SHA-256 Digest");

    companion object {
        fun fromCode(code: String): RingTaskKind =
            entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: MATH_EVAL
    }
}

enum class RingTaskStatus(val label: String) {
    LOCAL_DONE("Local"),
    BROADCAST("Ring Sent"),
    VERIFIED("Verified"),
    DECLINED_THERMAL("Held (Thermal)")
}

data class RingMirrorSnapshot(
    val peerId: String,
    val displayName: String,
    val coarseGeohash: String = "",
    val postureLabel: String = "Balanced",
    val swarmOrderR: Float = 0.5f,
    val freeRamMb: Int = 0,
    val thermalLabel: String = "Cool",
    val shareCompute: Boolean = true,
    val isSource: Boolean = false,
    val lastSeenMs: Long = System.currentTimeMillis()
)

data class RingNodeLink(
    val node: RingMirrorSnapshot,
    val ringIndex: Int,
    val predecessorId: String,
    val successorId: String
)

data class RingComputeTask(
    val id: String,
    val kind: RingTaskKind,
    val expression: String,
    val originPeerId: String,
    val originLabel: String,
    val localOutput: String = "",
    val digest8: String = "",
    val contributorPeerIds: List<String> = emptyList(),
    val status: RingTaskStatus = RingTaskStatus.LOCAL_DONE,
    val timestampMs: Long = System.currentTimeMillis()
)

sealed class ParsedRingPacket {
    data class Mirror(val snapshot: RingMirrorSnapshot) : ParsedRingPacket()
    data class Task(
        val taskId: String,
        val kind: RingTaskKind,
        val expression: String
    ) : ParsedRingPacket()
    data class Result(
        val taskId: String,
        val workerPeerId: String,
        val digest8: String,
        val output: String
    ) : ParsedRingPacket()
}

data class PeerRingState(
    val shareComputeEnabled: Boolean = false,
    val shareMirrorPulse: Boolean = true,
    val respectSourceAnchor: Boolean = true,
    val localVideoRoomUrl: String = "",
    val mirrors: List<RingMirrorSnapshot> = emptyList(),
    val tasks: List<RingComputeTask> = emptyList(),
    val tasksExecutedForPeers: Int = 0,
    val lastRingNote: String = "Zero-cloud, source-anchored ring standby — all phones act as consenting equals."
)

/**
 * 100% offline-first, zero-Firebase, user-owned Ring Mesh & Cooperative Compute Share engine.
 *
 * Design principles:
 * - Zero cloud accounts, zero Firebase, zero Terms-of-Service lock-in.
 * - Source-anchored equal ring: your phone anchors the ring as Source while every participating
 *   phone acts as a consenting equal (explicit opt-in to share compute or mirror state).
 * - Honest engineering: executes real deterministic offline workloads (OfflineMathEngine,
 *   Kuramoto phase checks, SHA-256 digests) with SHA-256 verification — zero fabricated peers,
 *   zero simulated remote compute, and zero claims of quantum hardware on phones.
 * - Thermal & RAM respectful: refuses remote workloads when thermal state is CRITICAL or
 *   when the user turns off "Share My Phone's Compute".
 */
object PeerRingComputeEngine {
    const val WIRE_PREFIX = "NEXUS_RING|"
    private const val STORE_FILE = "peer_ring_state.json"
    private const val MAX_TASKS = 30
    private const val MAX_MIRRORS = 16

    fun isSafeVideoUrl(raw: String): Boolean {
        val clean = raw.trim()
        if (clean.isEmpty() || clean.length > 220) return false
        if (!clean.startsWith("https://", ignoreCase = true) || clean.contains(" ")) return false
        val afterScheme = clean.substring(8)
        val host = afterScheme.substringBefore("/").substringBefore("?").substringBefore("#").substringBefore(":")
        return host.contains(".") && !host.startsWith(".") && !host.endsWith(".")
    }

    fun normalizeVideoUrl(raw: String): String {
        val clean = raw.trim()
        if (clean.isEmpty()) return ""
        val hasScheme = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:").containsMatchIn(clean)
        if (hasScheme && !clean.startsWith("https://", ignoreCase = true)) {
            return ""
        }
        val candidate = if (hasScheme) clean else "https://$clean"
        return if (isSafeVideoUrl(candidate)) candidate else ""
    }

    fun sanitizeField(raw: String, maxLen: Int = 120): String =
        raw.replace("|", "/").replace("\n", " ").trim().take(maxLen)

    fun encodeMirrorWire(snapshot: RingMirrorSnapshot): String {
        val computeFlag = if (snapshot.shareCompute) "1" else "0"
        val sourceFlag = if (snapshot.isSource) "1" else "0"
        val rInt = (snapshot.swarmOrderR.coerceIn(0f, 1f) * 100f).toInt()
        return buildString {
            append(WIRE_PREFIX).append("MIR|")
            append(sanitizeField(snapshot.displayName, 24)).append("|")
            append(sanitizeField(snapshot.coarseGeohash, 4)).append("|")
            append(sanitizeField(snapshot.postureLabel, 16)).append("|")
            append(rInt).append("|")
            append(snapshot.freeRamMb.coerceAtLeast(0)).append("|")
            append(sanitizeField(snapshot.thermalLabel, 12)).append("|")
            append(computeFlag).append("|")
            append(sourceFlag)
        }
    }

    fun encodeTaskWire(taskId: String, kind: RingTaskKind, expression: String): String =
        "${WIRE_PREFIX}TASK|${sanitizeField(taskId, 16)}|${kind.code}|${sanitizeField(expression, 120)}"

    fun encodeResultWire(taskId: String, workerPeerId: String, digest8: String, output: String): String =
        "${WIRE_PREFIX}RES|${sanitizeField(taskId, 16)}|${sanitizeField(workerPeerId, 16)}|${sanitizeField(digest8, 8)}|${sanitizeField(output, 110)}"

    fun decodeWire(raw: String, senderPeerId: String, timestampMs: Long = System.currentTimeMillis()): ParsedRingPacket? {
        if (!raw.startsWith(WIRE_PREFIX)) return null
        val parts = raw.removePrefix(WIRE_PREFIX).split("|")
        if (parts.isEmpty()) return null
        return when (parts[0].uppercase()) {
            "MIR" -> {
                if (parts.size < 9) return null
                ParsedRingPacket.Mirror(
                    RingMirrorSnapshot(
                        peerId = senderPeerId,
                        displayName = parts[1].ifBlank { "Ring Peer" },
                        coarseGeohash = parts[2].take(4),
                        postureLabel = parts[3].ifBlank { "Balanced" },
                        swarmOrderR = (parts[4].toIntOrNull() ?: 50).coerceIn(0, 100) / 100f,
                        freeRamMb = (parts[5].toIntOrNull() ?: 0).coerceAtLeast(0),
                        thermalLabel = parts[6].ifBlank { "Cool" },
                        shareCompute = parts[7] == "1",
                        isSource = parts[8] == "1",
                        lastSeenMs = timestampMs
                    )
                )
            }
            "TASK" -> {
                if (parts.size < 4) return null
                val tid = parts[1].trim()
                val expr = parts[3].trim()
                if (tid.isBlank() || expr.isBlank()) return null
                ParsedRingPacket.Task(
                    taskId = tid,
                    kind = RingTaskKind.fromCode(parts[2]),
                    expression = expr
                )
            }
            "RES" -> {
                if (parts.size < 5) return null
                val tid = parts[1].trim()
                val worker = parts[2].trim().ifBlank { senderPeerId }
                val digest = parts[3].trim()
                val out = parts.drop(4).joinToString("|").trim()
                if (tid.isBlank() || digest.isBlank()) return null
                ParsedRingPacket.Result(
                    taskId = tid,
                    workerPeerId = worker,
                    digest8 = digest,
                    output = out
                )
            }
            else -> null
        }
    }

    /**
     * Checks whether this device consents and has safe headroom to run a peer's compute request.
     */
    fun canAcceptRemoteTask(
        state: PeerRingState,
        thermalLevel: ThermalLevel,
        availableRamMb: Int
    ): Boolean {
        if (!state.shareComputeEnabled) return false
        if (thermalLevel == ThermalLevel.CRITICAL) return false
        if (availableRamMb in 1..255) return false
        return true
    }

    /**
     * Executes a deterministic, bounded, zero-side-effect local workload and returns (output, sha256_8).
     */
    fun executeTaskLocally(kind: RingTaskKind, expression: String, localSwarmOrderR: Float = 0.5f): Pair<String, String> {
        val clean = expression.trim().take(120)
        val out = when (kind) {
            RingTaskKind.MATH_EVAL -> {
                val res = OfflineMathEngine.evaluate(clean)
                if (res.isError) "ERR: ${res.output.take(80)}" else res.output.take(100)
            }
            RingTaskKind.PHASE_SYNC -> {
                val pct = (localSwarmOrderR.coerceIn(0f, 1f) * 100f).toInt()
                val kHint = clean.toFloatOrNull()?.coerceIn(0f, 4f) ?: 1.0f
                val projected = (localSwarmOrderR + 0.08f * (kHint - localSwarmOrderR)).coerceIn(0f, 1f)
                "R=${pct}% -> ${(projected * 100f).toInt()}% (K=${"%.2f".format(kHint)})"
            }
            RingTaskKind.SHA256_CHECK -> {
                MeshSecurityAndGeo.sha256Hex(clean, 16)
            }
        }
        val digest8 = MeshSecurityAndGeo.sha256Hex("$kind|$clean|$out", 8)
        return out to digest8
    }

    /**
     * Builds a deterministic source-anchored ring ordering.
     * Index 0 is ALWAYS the user's phone (Source anchor) when respectSourceAnchor is true.
     * Equal peers follow sorted by peerId so every phone converges on the same ring order.
     */
    fun buildRingTopology(
        source: RingMirrorSnapshot,
        mirrors: List<RingMirrorSnapshot>,
        meshPeers: List<MeshPeer>
    ): List<RingNodeLink> {
        val byId = LinkedHashMap<String, RingMirrorSnapshot>()
        byId[source.peerId] = source.copy(isSource = true)

        mirrors.filter { it.peerId != source.peerId }.forEach { m ->
            byId[m.peerId] = m.copy(isSource = false)
        }
        meshPeers.filter { it.peerId != source.peerId }.forEach { p ->
            if (!byId.containsKey(p.peerId)) {
                byId[p.peerId] = RingMirrorSnapshot(
                    peerId = p.peerId,
                    displayName = p.label,
                    coarseGeohash = p.geohash,
                    swarmOrderR = p.swarmOrderR,
                    shareCompute = false,
                    isSource = false,
                    lastSeenMs = p.lastSeenMs
                )
            }
        }

        val orderedPeers = byId.values.filter { it.peerId != source.peerId }.sortedBy { it.peerId }
        val ring = listOf(byId.getValue(source.peerId)) + orderedPeers
        val n = ring.size
        return ring.mapIndexed { idx, node ->
            val pred = ring[(idx - 1 + n) % n].peerId
            val succ = ring[(idx + 1) % n].peerId
            RingNodeLink(node = node, ringIndex = idx, predecessorId = pred, successorId = succ)
        }
    }

    fun upsertMirror(
        current: List<RingMirrorSnapshot>,
        incoming: RingMirrorSnapshot
    ): List<RingMirrorSnapshot> {
        val rest = current.filterNot { it.peerId == incoming.peerId }
        return (listOf(incoming) + rest).take(MAX_MIRRORS)
    }

    fun upsertTask(
        current: List<RingComputeTask>,
        task: RingComputeTask
    ): List<RingComputeTask> {
        val rest = current.filterNot { it.id == task.id }
        return (listOf(task) + rest).take(MAX_TASKS)
    }

    fun applyPeerResult(
        state: PeerRingState,
        res: ParsedRingPacket.Result
    ): PeerRingState {
        val updated = state.tasks.map { task ->
            if (task.id != res.taskId) return@map task
            val matches = task.digest8.isNotBlank() && task.digest8.equals(res.digest8, ignoreCase = true)
            val contributors = (task.contributorPeerIds + res.workerPeerId).distinct()
            task.copy(
                contributorPeerIds = contributors,
                status = if (matches) RingTaskStatus.VERIFIED else task.status
            )
        }
        val matched = updated.any { it.id == res.taskId && it.status == RingTaskStatus.VERIFIED }
        return state.copy(
            tasks = updated,
            lastRingNote = if (matched) {
                "Verified peer result for #${res.taskId} from ${res.workerPeerId} (${res.digest8})"
            } else {
                "Received result for #${res.taskId} from ${res.workerPeerId}"
            }
        )
    }

    fun newTaskId(): String = UUID.randomUUID().toString().take(8)

    fun save(context: Context, state: PeerRingState) {
        runCatching {
            val root = JSONObject().apply {
                put("shareComputeEnabled", state.shareComputeEnabled)
                put("shareMirrorPulse", state.shareMirrorPulse)
                put("respectSourceAnchor", state.respectSourceAnchor)
                put("localVideoRoomUrl", state.localVideoRoomUrl)
                put("tasksExecutedForPeers", state.tasksExecutedForPeers)
                put("lastRingNote", state.lastRingNote)
                put("mirrors", JSONArray().apply {
                    state.mirrors.take(MAX_MIRRORS).forEach { m ->
                        put(JSONObject().apply {
                            put("peerId", m.peerId)
                            put("displayName", m.displayName)
                            put("coarseGeohash", m.coarseGeohash)
                            put("postureLabel", m.postureLabel)
                            put("swarmOrderR", m.swarmOrderR.toDouble())
                            put("freeRamMb", m.freeRamMb)
                            put("thermalLabel", m.thermalLabel)
                            put("shareCompute", m.shareCompute)
                            put("isSource", m.isSource)
                            put("lastSeenMs", m.lastSeenMs)
                        })
                    }
                })
                put("tasks", JSONArray().apply {
                    state.tasks.take(MAX_TASKS).forEach { t ->
                        put(JSONObject().apply {
                            put("id", t.id)
                            put("kind", t.kind.code)
                            put("expression", t.expression)
                            put("originPeerId", t.originPeerId)
                            put("originLabel", t.originLabel)
                            put("localOutput", t.localOutput)
                            put("digest8", t.digest8)
                            put("status", t.status.name)
                            put("timestampMs", t.timestampMs)
                            put("contributors", JSONArray().apply {
                                t.contributorPeerIds.forEach { put(it) }
                            })
                        })
                    }
                })
            }
            AtomicFileStore.writeTextAtomic(File(context.filesDir, STORE_FILE), root.toString(), Charsets.UTF_8)
        }
    }

    fun load(context: Context): PeerRingState = runCatching {
        val f = File(context.filesDir, STORE_FILE)
        val raw = AtomicFileStore.readTextValidated(f, Charsets.UTF_8) {
            AtomicFileStore.looksLikeCompleteJson(it)
        }.content ?: return PeerRingState()
        val root = JSONObject(raw)
        val mirrors = mutableListOf<RingMirrorSnapshot>()
        root.optJSONArray("mirrors")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                mirrors += RingMirrorSnapshot(
                    peerId = o.optString("peerId", ""),
                    displayName = o.optString("displayName", "Ring Peer"),
                    coarseGeohash = o.optString("coarseGeohash", ""),
                    postureLabel = o.optString("postureLabel", "Balanced"),
                    swarmOrderR = o.optDouble("swarmOrderR", 0.5).toFloat().coerceIn(0f, 1f),
                    freeRamMb = o.optInt("freeRamMb", 0),
                    thermalLabel = o.optString("thermalLabel", "Cool"),
                    shareCompute = o.optBoolean("shareCompute", false),
                    isSource = o.optBoolean("isSource", false),
                    lastSeenMs = o.optLong("lastSeenMs", 0L)
                )
            }
        }
        val tasks = mutableListOf<RingComputeTask>()
        root.optJSONArray("tasks")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val status = runCatching { RingTaskStatus.valueOf(o.optString("status", "LOCAL_DONE")) }
                    .getOrDefault(RingTaskStatus.LOCAL_DONE)
                val contribs = mutableListOf<String>()
                o.optJSONArray("contributors")?.let { ca ->
                    for (j in 0 until ca.length()) {
                        val id = ca.optString(j)
                        if (id.isNotBlank()) contribs += id
                    }
                }
                tasks += RingComputeTask(
                    id = o.optString("id", newTaskId()),
                    kind = RingTaskKind.fromCode(o.optString("kind", "MATH")),
                    expression = o.optString("expression", ""),
                    originPeerId = o.optString("originPeerId", ""),
                    originLabel = o.optString("originLabel", "Source"),
                    localOutput = o.optString("localOutput", ""),
                    digest8 = o.optString("digest8", ""),
                    contributorPeerIds = contribs,
                    status = status,
                    timestampMs = o.optLong("timestampMs", 0L)
                )
            }
        }
        PeerRingState(
            shareComputeEnabled = root.optBoolean("shareComputeEnabled", false),
            shareMirrorPulse = root.optBoolean("shareMirrorPulse", true),
            respectSourceAnchor = root.optBoolean("respectSourceAnchor", true),
            localVideoRoomUrl = root.optString("localVideoRoomUrl", ""),
            mirrors = mirrors,
            tasks = tasks,
            tasksExecutedForPeers = root.optInt("tasksExecutedForPeers", 0),
            lastRingNote = root.optString("lastRingNote", PeerRingState().lastRingNote)
        )
    }.getOrDefault(PeerRingState())
}
