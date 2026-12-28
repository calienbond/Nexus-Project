package com.example.engine

import java.io.File
import java.util.UUID

/**
 * Local signed technical-event moderation engine (zero public shaming, zero mocking,
 * zero mass shunning, zero PII).
 *
 * Every node independently controls its own block/mute/cooldown list, can unblock/appeal
 * at any time, and may optionally export a signed technical event strictly to trusted
 * paired peers (who verify independently before acting).
 */
enum class TechnicalViolationType {
    SPAM_FLOOD,
    BAD_SIGNATURE,
    BAD_HASH,
    OVERSIZE,
    EXPIRED,
    UNKEYED_PRIVATE_PLAINTEXT
}

data class ModerationEventRecord(
    val eventId: String,
    val peerKeyHash: String,
    val violationType: TechnicalViolationType,
    val packetHash: String,
    val timestampMs: Long,
    val signatureB64: String,
    val signerPubKeyB64: String
) {
    fun canonical(): String =
        "MOD1|$eventId|$peerKeyHash|${violationType.name}|$packetHash|$timestampMs"
}

data class LocalModerationState(
    val events: List<ModerationEventRecord> = emptyList(),
    val blockedPeerHashes: Set<String> = emptySet(),
    val mutedPeerHashes: Set<String> = emptySet(),
    val cooldownUntilMsByPeer: Map<String, Long> = emptyMap(),
    val appealedPeerHashes: Set<String> = emptySet()
)

object LocalModerationEngine {

    const val STORE_FILE = "nexus_local_moderation_v11.txt"
    const val MAX_EVENTS = 200
    const val DEFAULT_COOLDOWN_MS = 60_000L

    fun recordTechnicalViolation(
        state: LocalModerationState,
        peerKeyHash: String,
        violationType: TechnicalViolationType,
        packetHash: String,
        identity: DeviceSigningIdentity,
        nowMs: Long = System.currentTimeMillis()
    ): Pair<LocalModerationState, ModerationEventRecord> {
        val cleanPeer = MeshIdentityEngine.fingerprintOf(peerKeyHash)
        val cleanPacket = packetHash.trim().take(32)
        val eventId = "ev_${UUID.randomUUID().toString().take(8)}"
        val unsigned = ModerationEventRecord(
            eventId = eventId,
            peerKeyHash = cleanPeer,
            violationType = violationType,
            packetHash = cleanPacket,
            timestampMs = nowMs,
            signatureB64 = "",
            signerPubKeyB64 = identity.publicKeyB64
        )
        val signed = unsigned.copy(
            signatureB64 = MeshIdentityEngine.signPayload(unsigned.canonical(), identity)
        )
        val next = state.copy(
            events = (listOf(signed) + state.events).take(MAX_EVENTS)
        )
        return next to signed
    }

    fun blockPeer(state: LocalModerationState, peerKeyHash: String): LocalModerationState {
        val fp = normalizeHash(peerKeyHash)
        return state.copy(
            blockedPeerHashes = state.blockedPeerHashes + fp,
            appealedPeerHashes = state.appealedPeerHashes - fp
        )
    }

    fun mutePeer(state: LocalModerationState, peerKeyHash: String): LocalModerationState =
        state.copy(mutedPeerHashes = state.mutedPeerHashes + normalizeHash(peerKeyHash))

    fun applyCooldown(
        state: LocalModerationState,
        peerKeyHash: String,
        durationMs: Long = DEFAULT_COOLDOWN_MS,
        nowMs: Long = System.currentTimeMillis()
    ): LocalModerationState {
        val fp = normalizeHash(peerKeyHash)
        return state.copy(
            cooldownUntilMsByPeer = state.cooldownUntilMsByPeer + (fp to (nowMs + durationMs.coerceAtLeast(1_000L)))
        )
    }

    /** Unblocks/unmutes a peer and records an appeal locally. */
    fun unblockOrAppeal(state: LocalModerationState, peerKeyHash: String): LocalModerationState {
        val fp = normalizeHash(peerKeyHash)
        return state.copy(
            blockedPeerHashes = state.blockedPeerHashes - fp,
            mutedPeerHashes = state.mutedPeerHashes - fp,
            cooldownUntilMsByPeer = state.cooldownUntilMsByPeer - fp,
            appealedPeerHashes = state.appealedPeerHashes + fp
        )
    }

    fun isAllowed(
        state: LocalModerationState,
        peerKeyHash: String,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        val fp = normalizeHash(peerKeyHash)
        if (fp in state.blockedPeerHashes || fp in state.mutedPeerHashes) return false
        val until = state.cooldownUntilMsByPeer[fp] ?: 0L
        return nowMs >= until
    }

    /**
     * Exports a single signed technical event strictly for trusted paired peers (no PII, no mocking).
     * Returns null if PII patterns appear anywhere in the payload.
     */
    fun exportSignedTechnicalReport(record: ModerationEventRecord): String? {
        val wire = "NXMOD1|${record.eventId}|${record.peerKeyHash}|${record.violationType.name}|${record.packetHash}|${record.timestampMs}|${record.signatureB64}|${record.signerPubKeyB64}"
        if (MeshPrivacyGuard.findPersonalInfoViolations(wire).isNotEmpty()) return null
        return wire
    }

    fun verifyTechnicalReport(wire: String): ModerationEventRecord? {
        val parts = wire.split('|')
        if (parts.size != 8 || parts[0] != "NXMOD1") return null
        if (MeshPrivacyGuard.findPersonalInfoViolations(wire).isNotEmpty()) return null
        val type = runCatching { TechnicalViolationType.valueOf(parts[3]) }.getOrNull() ?: return null
        val ts = parts[5].toLongOrNull() ?: return null
        val rec = ModerationEventRecord(
            eventId = parts[1],
            peerKeyHash = parts[2],
            violationType = type,
            packetHash = parts[4],
            timestampMs = ts,
            signatureB64 = parts[6],
            signerPubKeyB64 = parts[7]
        )
        return if (MeshIdentityEngine.verifySignature(rec.canonical(), rec.signatureB64, rec.signerPubKeyB64)) rec else null
    }

    fun saveToFile(file: File, state: LocalModerationState): Result<Unit> {
        val lines = buildList {
            state.blockedPeerHashes.forEach { add("BLK|$it") }
            state.mutedPeerHashes.forEach { add("MUT|$it") }
            state.appealedPeerHashes.forEach { add("APL|$it") }
            state.cooldownUntilMsByPeer.forEach { (k, v) -> add("CLD|$k|$v") }
            state.events.take(MAX_EVENTS).forEach { e ->
                exportSignedTechnicalReport(e)?.let { add("EVT|$it") }
            }
        }
        return AtomicFileStore.writeTextAtomic(file, lines.joinToString("\n"), Charsets.UTF_8)
    }

    fun loadFromFile(file: File): LocalModerationState {
        val raw = AtomicFileStore.readTextOrBackup(file, Charsets.UTF_8) ?: return LocalModerationState()
        val blocked = mutableSetOf<String>()
        val muted = mutableSetOf<String>()
        val appealed = mutableSetOf<String>()
        val cooldowns = mutableMapOf<String, Long>()
        val events = mutableListOf<ModerationEventRecord>()
        raw.lines().forEach { line ->
            when {
                line.startsWith("BLK|") -> blocked += line.removePrefix("BLK|")
                line.startsWith("MUT|") -> muted += line.removePrefix("MUT|")
                line.startsWith("APL|") -> appealed += line.removePrefix("APL|")
                line.startsWith("CLD|") -> {
                    val p = line.split('|', limit = 3)
                    if (p.size == 3) p[2].toLongOrNull()?.let { cooldowns[p[1]] = it }
                }
                line.startsWith("EVT|") -> {
                    verifyTechnicalReport(line.removePrefix("EVT|"))?.let { events += it }
                }
            }
        }
        return LocalModerationState(events, blocked, muted, cooldowns, appealed)
    }

    private fun normalizeHash(raw: String): String {
        val clean = raw.trim()
        return if (clean.length == 16 && clean.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) {
            clean.lowercase()
        } else {
            MeshIdentityEngine.fingerprintOf(clean)
        }
    }
}
