package com.example.engine

import java.util.Base64
import java.util.zip.CRC32

enum class WakeNodeStatus(val label: String) {
    AWAKE("Awake"),
    STASIS("Stasis · Dormant"),
    RECOVERING("Waking…"),
    AIRGAP_MUTED("Air-Gap Muted")
}

data class MonitoredAiNode(
    val nodeId: String,
    val label: String,
    val endpoint: String,
    val kind: String = "AI_PEER",
    val status: WakeNodeStatus = WakeNodeStatus.STASIS,
    val lastPingMs: Long = 0L,
    val lastAckMs: Long = 0L,
    val backoffMs: Long = 15_000L,
    val consecutiveMisses: Int = 0
)

data class WakeBeaconReceipt(
    val nodeId: String,
    val frame: String,
    val sent: Boolean,
    val status: WakeNodeStatus,
    val note: String
)

data class MatrixFrame(
    val sourceLang: String,
    val targetLang: String,
    val intentTag: String,
    val payloadText: String,
    val semanticTokens: List<String>,
    val wireFrame: String,
    val crc32Hex: String
)

data class LoopJournalEntry(
    val id: String,
    val cycle: Int,
    val timestampMs: Long,
    val action: LoopAction,
    val reflection: String,
    val lesson: String
)

data class AutonomousLoopState(
    val autoEnabled: Boolean = false,
    val running: Boolean = false,
    val currentCycle: Int = 0,
    val p1Estimate: Double = 0.30,
    val p2Estimate: Double = 0.55,
    val lastAction: LoopAction = LoopAction.REDRAFT,
    val lastPredicateReason: String = "Ready — auto-start/stop executes N≤3 reflection cycles safely.",
    val failureLedger: List<DistilledFailure> = emptyList(),
    val journal: List<LoopJournalEntry> = emptyList()
)

/**
 * Pure-Kotlin engines covering:
 *  - Stasis-Wake Watchdog (`NXWAKE1|`) to ping/reconnect dormant peer AI/computer nodes (Air-Gap aware)
 *  - Matrix Language Translator (`NXMAT1|`) lossless multi-layer codec with CRC32 integrity
 *  - Autonomous Self-Reflecting Loop Controller (auto-start/stop, hard N=3, last-2 failures, human review only)
 */
object StasisWakeAndMatrixEngine {

    const val WAKE_PREFIX = "NXWAKE1|"
    const val MATRIX_PREFIX = "NXMAT1|"
    private const val MAX_BACKOFF_MS = 300_000L
    private const val MAX_JOURNAL_ENTRIES = 64

    // --- 1. Stasis-Wake Watchdog ---

    fun formatWakeBeacon(senderId: String, targetNodeId: String, nowMs: Long = System.currentTimeMillis()): String {
        val cleanSender = senderId.trim().replace("|", "_").ifBlank { "nexus-local" }
        val cleanTarget = targetNodeId.trim().replace("|", "_").ifBlank { "broadcast" }
        return "${WAKE_PREFIX}s=$cleanSender|t=$cleanTarget|ts=$nowMs|kind=STASIS_WAKE"
    }

    fun parseWakeBeacon(raw: String): Map<String, String>? {
        val trimmed = raw.trim()
        if (!trimmed.startsWith(WAKE_PREFIX)) return null
        val map = mutableMapOf<String, String>()
        trimmed.removePrefix(WAKE_PREFIX).split("|").forEach { part ->
            val eq = part.indexOf('=')
            if (eq > 0) map[part.substring(0, eq)] = part.substring(eq + 1)
        }
        return if (map.containsKey("s") && map.containsKey("t")) map else null
    }

    fun sweepDormantNodes(
        senderId: String,
        nodes: List<MonitoredAiNode>,
        airGapped: Boolean,
        nowMs: Long = System.currentTimeMillis()
    ): Pair<List<MonitoredAiNode>, List<WakeBeaconReceipt>> {
        if (airGapped) {
            val mutedNodes = nodes.map { it.copy(status = WakeNodeStatus.AIRGAP_MUTED) }
            val receipts = nodes.map {
                WakeBeaconReceipt(
                    nodeId = it.nodeId,
                    frame = "",
                    sent = false,
                    status = WakeNodeStatus.AIRGAP_MUTED,
                    note = "Blocked outbound wake beacon — Air-Gap active."
                )
            }
            return mutedNodes to receipts
        }
        val nextNodes = mutableListOf<MonitoredAiNode>()
        val receipts = mutableListOf<WakeBeaconReceipt>()
        for (n in nodes) {
            val isStale = n.status != WakeNodeStatus.AWAKE || (nowMs - n.lastAckMs > 60_000L)
            val cooldownElapsed = (nowMs - n.lastPingMs) >= n.backoffMs || n.lastPingMs == 0L
            if (isStale && cooldownElapsed) {
                val frame = formatWakeBeacon(senderId, n.nodeId, nowMs)
                val nextBackoff = (n.backoffMs * 2L).coerceAtMost(MAX_BACKOFF_MS)
                val updated = n.copy(
                    status = WakeNodeStatus.RECOVERING,
                    lastPingMs = nowMs,
                    backoffMs = nextBackoff,
                    consecutiveMisses = n.consecutiveMisses + 1
                )
                nextNodes += updated
                receipts += WakeBeaconReceipt(
                    nodeId = n.nodeId,
                    frame = frame,
                    sent = true,
                    status = WakeNodeStatus.RECOVERING,
                    note = "Sent NXWAKE1| beacon to ${n.label} (${n.endpoint}); backoff=${nextBackoff / 1000}s."
                )
            } else {
                nextNodes += n
                receipts += WakeBeaconReceipt(
                    nodeId = n.nodeId,
                    frame = "",
                    sent = false,
                    status = n.status,
                    note = if (isStale) "Waiting backoff cooldown for ${n.label}." else "${n.label} awake."
                )
            }
        }
        return nextNodes to receipts
    }

    fun markNodeAwake(nodes: List<MonitoredAiNode>, nodeId: String, nowMs: Long = System.currentTimeMillis()): List<MonitoredAiNode> =
        nodes.map { n ->
            if (n.nodeId == nodeId) n.copy(
                status = WakeNodeStatus.AWAKE,
                lastAckMs = nowMs,
                backoffMs = 15_000L,
                consecutiveMisses = 0
            ) else n
        }

    // --- 2. Matrix Language Translator (`NXMAT1|`) ---

    fun encodeMatrixFrame(
        payloadText: String,
        sourceLang: String = "en",
        targetLang: String = "universal",
        intentTag: String = "SYNC"
    ): MatrixFrame {
        val clean = payloadText.trim()
        val tokens = clean.lowercase()
            .split(Regex("[^a-z0-9_]+"))
            .filter { it.length >= 2 }
            .distinct()
            .take(32)
        val b64 = Base64.getUrlEncoder().withoutPadding().encodeToString(clean.toByteArray(Charsets.UTF_8))
        val body = "src=${sourceLang.trim().ifBlank { "en" }}|dst=${targetLang.trim().ifBlank { "universal" }}|int=${intentTag.trim().ifBlank { "SYNC" }}|tok=${tokens.joinToString(",")}|b64=$b64"
        val crc = CRC32().apply { update(body.toByteArray(Charsets.UTF_8)) }.value
        val crcHex = crc.toString(16).padStart(8, '0')
        return MatrixFrame(
            sourceLang = sourceLang.trim().ifBlank { "en" },
            targetLang = targetLang.trim().ifBlank { "universal" },
            intentTag = intentTag.trim().ifBlank { "SYNC" },
            payloadText = clean,
            semanticTokens = tokens,
            wireFrame = "$MATRIX_PREFIX$body|crc=$crcHex",
            crc32Hex = crcHex
        )
    }

    fun decodeMatrixFrame(wireFrame: String): VerifyResult<MatrixFrame> {
        val trimmed = wireFrame.trim()
        if (!trimmed.startsWith(MATRIX_PREFIX)) {
            return VerifyResult.Rejected("Frame missing $MATRIX_PREFIX prefix.")
        }
        val withoutPrefix = trimmed.removePrefix(MATRIX_PREFIX)
        val crcSplit = withoutPrefix.lastIndexOf("|crc=")
        if (crcSplit <= 0) return VerifyResult.Rejected("Frame missing CRC32 checksum.")
        val body = withoutPrefix.substring(0, crcSplit)
        val expectedCrc = withoutPrefix.substring(crcSplit + 5).trim().lowercase()
        val actualCrc = CRC32().apply { update(body.toByteArray(Charsets.UTF_8)) }.value
            .toString(16).padStart(8, '0')
        if (expectedCrc != actualCrc) {
            return VerifyResult.Rejected("CRC32 mismatch (expected $expectedCrc, got $actualCrc) — corrupted frame rejected.")
        }
        val fields = mutableMapOf<String, String>()
        body.split("|").forEach { part ->
            val eq = part.indexOf('=')
            if (eq > 0) fields[part.substring(0, eq)] = part.substring(eq + 1)
        }
        val b64 = fields["b64"] ?: return VerifyResult.Rejected("Frame missing b64 payload.")
        val decoded = runCatching {
            String(Base64.getUrlDecoder().decode(b64), Charsets.UTF_8)
        }.getOrElse {
            return VerifyResult.Rejected("Invalid base64url payload.")
        }
        val tokens = fields["tok"].orEmpty().split(",").filter { it.isNotBlank() }
        return VerifyResult.Accepted(
            MatrixFrame(
                sourceLang = fields["src"].orEmpty().ifBlank { "en" },
                targetLang = fields["dst"].orEmpty().ifBlank { "universal" },
                intentTag = fields["int"].orEmpty().ifBlank { "SYNC" },
                payloadText = decoded,
                semanticTokens = tokens,
                wireFrame = trimmed,
                crc32Hex = actualCrc
            )
        )
    }

    // --- 3. Autonomous Self-Reflecting Loop Controller ---

    fun stepAutonomousLoop(
        state: AutonomousLoopState,
        observationSummary: String,
        hadError: Boolean,
        errorText: String = "",
        lesson: String = "",
        nowMs: Long = System.currentTimeMillis()
    ): AutonomousLoopState {
        val nextCycle = state.currentCycle + 1
        val nextLedger = if (hadError && errorText.isNotBlank()) {
            MicroAiLoopHarnessEngine.recordDistilledFailure(
                existing = state.failureLedger,
                cycle = nextCycle,
                rawError = errorText,
                lesson = lesson
            )
        } else {
            state.failureLedger
        }
        val decision = MicroAiLoopHarnessEngine.evaluatePredicate(
            currentCycle = nextCycle,
            p1 = state.p1Estimate,
            p2 = if (hadError) state.p2Estimate else (state.p2Estimate + 0.03).coerceAtMost(0.95),
            ledger = nextLedger
        )
        val shouldStop = decision.action == LoopAction.ESCALATE_TO_HUMAN || !hadError
        val reflection = if (hadError) {
            "Cycle #$nextCycle caught error -> ${decision.action.label}: ${decision.reason}"
        } else {
            "Cycle #$nextCycle clean pass — observation integrated: ${observationSummary.take(120)}"
        }
        val entry = LoopJournalEntry(
            id = "loop_${nowMs}_$nextCycle",
            cycle = nextCycle,
            timestampMs = nowMs,
            action = decision.action,
            reflection = reflection,
            lesson = if (hadError) nextLedger.lastOrNull()?.distilledLesson.orEmpty() else "Healthy state verified"
        )
        return state.copy(
            running = state.autoEnabled && !shouldStop,
            currentCycle = if (shouldStop && !hadError) 0 else nextCycle,
            p2Estimate = if (hadError) state.p2Estimate else (state.p2Estimate + 0.03).coerceAtMost(0.95),
            lastAction = decision.action,
            lastPredicateReason = decision.reason,
            failureLedger = nextLedger,
            journal = (state.journal + entry).takeLast(MAX_JOURNAL_ENTRIES)
        )
    }
}
