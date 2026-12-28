package com.example.engine

import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.util.UUID

/**
 * Consent-gated, bounded encrypted peer checkpoint replication (`FBCP1|`).
 *
 * Privacy & Sovereignty Guarantees:
 *  - OFF by default: a phone NEVER stores another peer's checkpoint unless that phone's user
 *    explicitly enables `hostPeerCheckpointsEnabled`.
 *  - Bounded ring buffer: max [MAX_CHECKPOINTS] entries and max [MAX_TOTAL_BYTES] stored locally.
 *  - Encrypted with AES-256-GCM when a shared mesh passphrase is set; otherwise stores only a
 *    PII-checked metadata summary.
 *  - Restoring a checkpoint creates a safety snapshot and appends a `ROLLBACK` delta without
 *    erasing evolution history.
 */
data class PeerCheckpointRecord(
    val checkpointId: String,
    val originAnonId: String,
    val step: Int,
    val versionTag: String,
    val deltaHash: String,
    val contextSummary: String,
    val systemPrompt: String,
    val encryptedPayload: Boolean,
    val byteSize: Int,
    val receivedAtMs: Long,
    val verified: Boolean
)

data class SafeDeltaProposal(
    val proposalId: String,
    val kind: String, // "PROMPT", "PROFILE", "FORGE_DRAFT"
    val title: String,
    val summary: String,
    val proposedContent: String,
    val contentHash: String,
    val status: String = "STAGED", // "STAGED", "APPLIED", "KEPT_BESIDE", "REVERTED"
    val createdAtMs: Long = System.currentTimeMillis()
)

object OverseerCheckpointEngine {
    const val WIRE_PREFIX = "FBCP1|"
    const val MAX_CHECKPOINTS = 16
    const val MAX_TOTAL_BYTES = 48 * 1024

    fun sha256Short(text: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
            .take(12)

    private fun escapeJson(s: String): String = s
        .replace("\\", "\\\\")
        .replace("\"", "\\\"")
        .replace("\n", "\\n")
        .replace("\r", "\\r")

    private fun extractString(raw: String, key: String, default: String = ""): String {
        val m = Regex(""""${Regex.escape(key)}"\s*:\s*"((?:\\.|[^"\\])*)"""").find(raw) ?: return default
        return m.groupValues[1]
            .replace("\\n", "\n")
            .replace("\\r", "\r")
            .replace("\\\"", "\"")
            .replace("\\\\", "\\")
    }

    private fun extractInt(raw: String, key: String, default: Int = 0): Int {
        val m = Regex(""""${Regex.escape(key)}"\s*:\s*(-?\d+)""").find(raw) ?: return default
        return m.groupValues[1].toIntOrNull() ?: default
    }

    private fun buildFlatJson(
        id: String,
        step: Int,
        tag: String,
        hash: String,
        summary: String,
        prompt: String
    ): String = buildString {
        append('{')
        append("\"id\":\"").append(escapeJson(id)).append("\",")
        append("\"step\":").append(step).append(',')
        append("\"tag\":\"").append(escapeJson(tag)).append("\",")
        append("\"hash\":\"").append(escapeJson(hash)).append("\",")
        append("\"summary\":\"").append(escapeJson(summary)).append("\",")
        append("\"prompt\":\"").append(escapeJson(prompt)).append("\"")
        append('}')
    }

    fun encodeCheckpointFrame(
        state: FreeBeingOverseerState,
        originAnonId: String,
        passphrase: String = ""
    ): String {
        val cleanSummary = state.latestEcosystemSummary.replace("|", "/").take(180)
        val cleanPrompt = state.systemPrompt.replace("|", "/").take(600)
        val json = buildFlatJson(
            id = "cp_${UUID.randomUUID().toString().take(8)}",
            step = state.currentStep,
            tag = state.activeVersionTag.take(24),
            hash = state.lastSyncedDeltaHash.take(16),
            summary = cleanSummary,
            prompt = cleanPrompt
        )
        val digest = sha256Short(json)
        val enc = MeshPrivacyGuard.encryptPayload(json, passphrase)
        return if (enc != null) {
            "$WIRE_PREFIX$originAnonId|ENC|$digest|$enc"
        } else {
            val safeMeta = buildFlatJson(
                id = "cp_${state.currentStep}_${digest.take(4)}",
                step = state.currentStep,
                tag = state.activeVersionTag.take(24),
                hash = state.lastSyncedDeltaHash.take(16),
                summary = cleanSummary,
                prompt = ""
            )
            val metaDigest = sha256Short(safeMeta)
            "$WIRE_PREFIX$originAnonId|META|$metaDigest|$safeMeta"
        }
    }

    fun decodeCheckpointFrame(
        raw: String,
        passphrase: String = "",
        nowMs: Long = System.currentTimeMillis()
    ): PeerCheckpointRecord? {
        if (!raw.startsWith(WIRE_PREFIX)) return null
        val parts = raw.removePrefix(WIRE_PREFIX).split("|", limit = 4)
        if (parts.size < 4) return null
        val originAnon = parts[0].take(16).ifBlank { "anon" }
        val mode = parts[1]
        val expectedDigest = parts[2]
        val body = parts[3]

        val jsonText = when (mode) {
            "ENC" -> MeshPrivacyGuard.decryptPayload(body, passphrase) ?: return null
            "META" -> {
                if (MeshPrivacyGuard.findPersonalInfoViolations(body).isNotEmpty()) return null
                body
            }
            else -> return null
        }
        val actualDigest = sha256Short(jsonText)
        val verified = actualDigest.equals(expectedDigest, ignoreCase = true)
        if (!verified) return null

        return PeerCheckpointRecord(
            checkpointId = extractString(jsonText, "id", "cp_$actualDigest"),
            originAnonId = originAnon,
            step = extractInt(jsonText, "step", 0),
            versionTag = extractString(jsonText, "tag", "fb-cp"),
            deltaHash = extractString(jsonText, "hash", actualDigest),
            contextSummary = extractString(jsonText, "summary", ""),
            systemPrompt = extractString(jsonText, "prompt", ""),
            encryptedPayload = mode == "ENC",
            byteSize = jsonText.toByteArray(Charsets.UTF_8).size,
            receivedAtMs = nowMs,
            verified = true
        )
    }

    /**
     * Accepts a peer checkpoint ONLY when [hostOptInEnabled] is explicitly true.
     * Enforces [MAX_CHECKPOINTS] and [MAX_TOTAL_BYTES] caps.
     */
    fun acceptCheckpointIfOptedIn(
        existing: List<PeerCheckpointRecord>,
        incoming: PeerCheckpointRecord,
        hostOptInEnabled: Boolean
    ): List<PeerCheckpointRecord> {
        if (!hostOptInEnabled || !incoming.verified) return existing
        if (incoming.byteSize > MAX_TOTAL_BYTES) return existing
        val deduped = (listOf(incoming) + existing.filterNot {
            it.originAnonId == incoming.originAnonId && it.deltaHash == incoming.deltaHash
        }).take(MAX_CHECKPOINTS)
        val bounded = mutableListOf<PeerCheckpointRecord>()
        var total = 0
        for (rec in deduped) {
            if (total + rec.byteSize > MAX_TOTAL_BYTES && bounded.isNotEmpty()) break
            bounded += rec
            total += rec.byteSize
        }
        return bounded
    }

    /**
     * Restores context (and prompt when included) from a verified checkpoint while ALWAYS
     * saving a pre-restore safety snapshot and appending an auditable ROLLBACK entry.
     */
    fun restoreFromCheckpoint(
        state: FreeBeingOverseerState,
        checkpoint: PeerCheckpointRecord,
        nowMs: Long = System.currentTimeMillis()
    ): FreeBeingOverseerState {
        val withBackup = FreeBeingOverseerEngine.createSnapshot(
            state = state,
            label = "pre-restore-${state.currentStep}",
            nowMs = nowMs
        )
        val nextPrompt = checkpoint.systemPrompt.ifBlank { withBackup.systemPrompt }
        val restored = withBackup.copy(
            activeVersionTag = checkpoint.versionTag.ifBlank { withBackup.activeVersionTag },
            latestEcosystemSummary = checkpoint.contextSummary.ifBlank { withBackup.latestEcosystemSummary },
            systemPrompt = nextPrompt
        )
        return FreeBeingOverseerEngine.appendDelta(
            state = restored,
            category = EvolutionCategory.ROLLBACK,
            summary = "Restored verified checkpoint ${checkpoint.checkpointId} from ${checkpoint.originAnonId} (step #${checkpoint.step}; history preserved).",
            nowMs = nowMs,
            bypassPause = true
        )
    }

    /** Stages a verified safe delta proposal alongside current state ("correct beside, never over"). */
    fun stageDeltaProposal(
        kind: String,
        title: String,
        summary: String,
        proposedContent: String,
        nowMs: Long = System.currentTimeMillis()
    ): SafeDeltaProposal = SafeDeltaProposal(
        proposalId = "dp_${UUID.randomUUID().toString().take(8)}",
        kind = kind.uppercase(),
        title = title.trim().take(48),
        summary = summary.trim().take(160),
        proposedContent = proposedContent.take(2400),
        contentHash = sha256Short(proposedContent),
        status = "STAGED",
        createdAtMs = nowMs
    )

    fun applyProposal(
        state: FreeBeingOverseerState,
        proposal: SafeDeltaProposal,
        nowMs: Long = System.currentTimeMillis()
    ): FreeBeingOverseerState {
        val backedUp = FreeBeingOverseerEngine.createSnapshot(state, label = "pre-${proposal.kind.lowercase()}", nowMs = nowMs)
        val kind = proposal.kind.uppercase()
        val updated = when (kind) {
            "PROMPT" -> if (proposal.proposedContent.isNotBlank()) {
                backedUp.copy(systemPrompt = proposal.proposedContent)
            } else backedUp
            "PROFILE" -> if (proposal.proposedContent.isNotBlank()) {
                backedUp.copy(
                    activeVersionTag = "profile-${proposal.contentHash.take(6)}",
                    lastRecommendedAction = "Applied profile '${proposal.title}' (pre-apply snapshot saved)."
                )
            } else backedUp
            "ENGRAM" -> if (proposal.proposedContent.isNotBlank()) {
                backedUp.copy(
                    latestEcosystemSummary = "${backedUp.latestEcosystemSummary} | Δ:${proposal.proposedContent.take(120)}".take(480)
                )
            } else backedUp
            "FORGE_DRAFT" -> backedUp.copy(
                lastRecommendedAction = "Forge draft '${proposal.title}' approved for review (no silent overwrite)."
            )
            else -> backedUp
        }
        return FreeBeingOverseerEngine.appendDelta(
            state = updated,
            category = EvolutionCategory.USER_CORRECTION,
            summary = "Applied safe $kind delta '${proposal.title}' (#${proposal.contentHash}).",
            nowMs = nowMs,
            bypassPause = true
        )
    }

    fun toJsonArray(items: List<PeerCheckpointRecord>): JSONArray = JSONArray().apply {
        items.take(MAX_CHECKPOINTS).forEach { r ->
            put(JSONObject().apply {
                put("checkpointId", r.checkpointId)
                put("originAnonId", r.originAnonId)
                put("step", r.step)
                put("versionTag", r.versionTag)
                put("deltaHash", r.deltaHash)
                put("contextSummary", r.contextSummary)
                put("systemPrompt", r.systemPrompt)
                put("encryptedPayload", r.encryptedPayload)
                put("byteSize", r.byteSize)
                put("receivedAtMs", r.receivedAtMs)
                put("verified", r.verified)
            })
        }
    }

    fun fromJsonArray(arr: JSONArray?): List<PeerCheckpointRecord> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                add(
                    PeerCheckpointRecord(
                        checkpointId = o.optString("checkpointId", "cp_$i"),
                        originAnonId = o.optString("originAnonId", "anon"),
                        step = o.optInt("step", 0),
                        versionTag = o.optString("versionTag", "fb-cp"),
                        deltaHash = o.optString("deltaHash", ""),
                        contextSummary = o.optString("contextSummary", ""),
                        systemPrompt = o.optString("systemPrompt", ""),
                        encryptedPayload = o.optBoolean("encryptedPayload", false),
                        byteSize = o.optInt("byteSize", 0),
                        receivedAtMs = o.optLong("receivedAtMs", 0L),
                        verified = o.optBoolean("verified", true)
                    )
                )
            }
        }
    }
}
