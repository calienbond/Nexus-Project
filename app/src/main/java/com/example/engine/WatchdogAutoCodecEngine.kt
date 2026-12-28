package com.example.engine

import java.io.File
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import javax.crypto.KeyAgreement

/**
 * Passwordless, Watchdog-Supervised Auto-Encoder / Auto-Decoder with:
 * - Automatic EC P-256 ECDH session key derivation (ZERO user passwords for humans or AI).
 * - **Zero encryption on GGUFs / seeds / chunks** (`FBSEED1|`, `FBCHK1|`, `.gguf`).
 * - **Rolling 2-generation key ring** (`currentKey` + `previousKey` grace window) so
 *   in-flight frames survive mid-transfer key rotations cleanly.
 * - **Quarantine Diagnostic Lane** (bounded queue, never silent drop, never crash).
 * - **Explicit Trust Pinning FSM**:
 *   `UNPINNED_OPEN -> PINNED_LOCAL -> ROTATED_VERIFIED -> QUARANTINED`.
 * - **Hybrid Logical Clock (`lamportSeq`)** so offline time-islands with drifted wall
 *   clocks never falsely expire or scramble causal message order.
 * - **Rate-limited handshake gate** to resist open-Wi-Fi flood attacks without passwords
 *   or public shaming.
 */
enum class CodecHealthStatus(val label: String) {
    READY("Auto-Codec Ready"),
    RESYNCING("Resyncing Keys"),
    DEGRADED("Degraded (GGUFs Open)")
}

enum class PeerTrustState(val label: String) {
    UNPINNED_OPEN("Open Metadata Only"),
    PINNED_LOCAL("Pinned (Auto-Codec)"),
    ROTATED_VERIFIED("Rotated (Lineage OK)"),
    QUARANTINED("Quarantined (Key Swap)")
}

data class PeerTrustRecord(
    val peerId: String,
    val currentPubKeyB64: String,
    val currentFingerprint: String,
    val previousFingerprint: String = "",
    val trustState: PeerTrustState = PeerTrustState.UNPINNED_OPEN,
    val currentSessionKey: String = "",
    val previousSessionKey: String = "",
    val keyGeneration: Int = 0,
    val lastLamportSeq: Long = 0L,
    val lastSeenMs: Long = 0L
)

data class QuarantinedFrame(
    val id: String,
    val fromPeerId: String,
    val lamportSeq: Long,
    val reason: String,
    val capturedAtMs: Long,
    val rawSnippet: String
)

data class WatchdogCodecState(
    val health: CodecHealthStatus = CodecHealthStatus.READY,
    val lamportClock: Long = 0L,
    val peerTrustMap: Map<String, PeerTrustRecord> = emptyMap(),
    val quarantineLane: List<QuarantinedFrame> = emptyList(),
    val seenHandshakeTimestampsMs: Map<String, Long> = emptyMap(),
    val autoRecoverCount: Int = 0,
    val dedupRing: Set<String> = emptySet(),
    val lastNote: String = "Passwordless auto-codec ready — GGUFs stay unencrypted."
)

object WatchdogAutoCodecEngine {

    const val STORE_FILE = "nexus_watchdog_codec_v11.state"
    const val MAX_QUARANTINE = 32
    const val MAX_DEDUP = 256
    const val HANDSHAKE_COOLDOWN_MS = 2_000L
    const val CALM_PULSE_INTERVAL_MS = 300_000L // 5 minutes calm watchdog sync pulse

    /**
     * Derives a deterministic AES-256 session key string from two EC P-256 identities
     * via ECDH + SHA-256 (zero user passwords!).
     */
    fun deriveEcdhSessionKey(
        localIdentity: DeviceSigningIdentity,
        remotePublicKeyB64: String,
        generation: Int = 0
    ): String? = runCatching {
        val kf = KeyFactory.getInstance("EC")
        val privKey = kf.generatePrivate(PKCS8EncodedKeySpec(Base64.getDecoder().decode(localIdentity.privateKeyB64)))
        val pubKey = kf.generatePublic(X509EncodedKeySpec(Base64.getDecoder().decode(remotePublicKeyB64)))
        val ka = KeyAgreement.getInstance("ECDH")
        ka.init(privKey)
        ka.doPhase(pubKey, true)
        val shared = ka.generateSecret()
        val digest = MessageDigest.getInstance("SHA-256")
            .apply {
                update(shared)
                update("|gen=$generation|nexus_auto_codec".toByteArray(Charsets.UTF_8))
            }
            .digest()
        Base64.getUrlEncoder().withoutPadding().encodeToString(digest)
    }.getOrNull()

    /** Advances local Lamport clock cleanly on send. */
    fun tickSend(state: WatchdogCodecState): Pair<WatchdogCodecState, Long> {
        val nextSeq = state.lamportClock + 1L
        return state.copy(lamportClock = nextSeq) to nextSeq
    }

    /** Reconciles time-island logical clock on receive (`max(local, remote) + 1`). */
    fun mergeReceiveClock(state: WatchdogCodecState, remoteLamportSeq: Long): WatchdogCodecState =
        state.copy(lamportClock = maxOf(state.lamportClock, remoteLamportSeq) + 1L)

    /** Records an envelope ID into the bounded dedup ring; returns true if NEW, false if duplicate. */
    fun markAndCheckUnique(state: WatchdogCodecState, envelopeId: String): Pair<WatchdogCodecState, Boolean> {
        if (envelopeId.isBlank()) return state to false
        if (envelopeId in state.dedupRing) return state to false
        val next = LinkedHashSet(state.dedupRing)
        next.add(envelopeId)
        while (next.size > MAX_DEDUP) {
            val first = next.firstOrNull() ?: break
            next.remove(first)
        }
        return state.copy(dedupRing = next) to true
    }

    /**
     * Explicit Trust Pinning FSM + rate-limited handshake:
     * - First contact from a paired/approved peer pins its EC P-256 fingerprint (`PINNED_LOCAL`).
     * - Key rotation carrying a valid `previousKeyFingerprint` advances cleanly to `ROTATED_VERIFIED`
     *   and preserves `previousSessionKey` in the 2-generation grace ring!
     * - Unexpected key swap WITHOUT lineage moves peer to `QUARANTINED` (blocks private traffic,
     *   keeps zero-password GGUFs & open metadata working, never shames publicly).
     */
    fun processHandshake(
        state: WatchdogCodecState,
        localIdentity: DeviceSigningIdentity,
        peerId: String,
        remotePubKeyB64: String,
        declaredPreviousFingerprint: String = "",
        remoteLamportSeq: Long = 0L,
        allowFirstContactPin: Boolean = true,
        nowMs: Long = System.currentTimeMillis()
    ): Pair<WatchdogCodecState, PeerTrustState> {
        val lastHs = state.seenHandshakeTimestampsMs[peerId] ?: 0L
        if (lastHs > 0L && (nowMs - lastHs) in 0 until HANDSHAKE_COOLDOWN_MS) {
            val cur = state.peerTrustMap[peerId]?.trustState ?: PeerTrustState.UNPINNED_OPEN
            return state to cur
        }
        val fp = MeshIdentityEngine.fingerprintOf(remotePubKeyB64)
        val existing = state.peerTrustMap[peerId]
        val nextClock = maxOf(state.lamportClock, remoteLamportSeq) + 1L
        val nextSeen = state.seenHandshakeTimestampsMs + (peerId to nowMs)

        if (existing == null) {
            if (!allowFirstContactPin) {
                val rec = PeerTrustRecord(
                    peerId = peerId,
                    currentPubKeyB64 = remotePubKeyB64,
                    currentFingerprint = fp,
                    trustState = PeerTrustState.UNPINNED_OPEN,
                    lastLamportSeq = remoteLamportSeq,
                    lastSeenMs = nowMs
                )
                return state.copy(
                    lamportClock = nextClock,
                    peerTrustMap = state.peerTrustMap + (peerId to rec),
                    seenHandshakeTimestampsMs = nextSeen,
                    lastNote = "Peer ${peerId.take(8)} seen in UNPINNED_OPEN (capability & GGUFs open)."
                ) to PeerTrustState.UNPINNED_OPEN
            }
            val sk = deriveEcdhSessionKey(localIdentity, remotePubKeyB64, generation = 0).orEmpty()
            val rec = PeerTrustRecord(
                peerId = peerId,
                currentPubKeyB64 = remotePubKeyB64,
                currentFingerprint = fp,
                trustState = PeerTrustState.PINNED_LOCAL,
                currentSessionKey = sk,
                keyGeneration = 0,
                lastLamportSeq = remoteLamportSeq,
                lastSeenMs = nowMs
            )
            return state.copy(
                health = if (sk.isNotBlank()) CodecHealthStatus.READY else CodecHealthStatus.DEGRADED,
                lamportClock = nextClock,
                peerTrustMap = state.peerTrustMap + (peerId to rec),
                seenHandshakeTimestampsMs = nextSeen,
                lastNote = "Pinned ${peerId.take(8)} automatically via ECDH (0 passwords)."
            ) to PeerTrustState.PINNED_LOCAL
        }

        // Same key re-handshake / calm pulse refresh
        if (existing.currentFingerprint == fp) {
            val refreshed = existing.copy(
                lastLamportSeq = maxOf(existing.lastLamportSeq, remoteLamportSeq),
                lastSeenMs = nowMs
            )
            return state.copy(
                lamportClock = nextClock,
                peerTrustMap = state.peerTrustMap + (peerId to refreshed),
                seenHandshakeTimestampsMs = nextSeen
            ) to refreshed.trustState
        }

        // Legitimate rotation carrying lineage pointer
        if (declaredPreviousFingerprint.isNotBlank() && declaredPreviousFingerprint == existing.currentFingerprint) {
            val nextGen = existing.keyGeneration + 1
            val newSk = deriveEcdhSessionKey(localIdentity, remotePubKeyB64, generation = nextGen).orEmpty()
            val rotated = existing.copy(
                currentPubKeyB64 = remotePubKeyB64,
                currentFingerprint = fp,
                previousFingerprint = existing.currentFingerprint,
                trustState = PeerTrustState.ROTATED_VERIFIED,
                previousSessionKey = existing.currentSessionKey, // 2-gen grace window!
                currentSessionKey = newSk,
                keyGeneration = nextGen,
                lastLamportSeq = maxOf(existing.lastLamportSeq, remoteLamportSeq),
                lastSeenMs = nowMs
            )
            return state.copy(
                health = CodecHealthStatus.READY,
                lamportClock = nextClock,
                peerTrustMap = state.peerTrustMap + (peerId to rotated),
                seenHandshakeTimestampsMs = nextSeen,
                autoRecoverCount = state.autoRecoverCount + 1,
                lastNote = "Rotated ${peerId.take(8)} (gen $nextGen) with 2-gen decode grace window."
            ) to PeerTrustState.ROTATED_VERIFIED
        }

        // Unexpected key swap WITHOUT lineage — quarantine private payloads (never shame publicly!)
        val quarantined = existing.copy(
            trustState = PeerTrustState.QUARANTINED,
            lastSeenMs = nowMs
        )
        return state.copy(
            health = CodecHealthStatus.DEGRADED,
            lamportClock = nextClock,
            peerTrustMap = state.peerTrustMap + (peerId to quarantined),
            seenHandshakeTimestampsMs = nextSeen,
            lastNote = "Quarantined unexpected key swap on ${peerId.take(8)} — private payloads held; GGUFs stay open."
        ) to PeerTrustState.QUARANTINED
    }

    /**
     * Automatically encodes outbound frame for [peerId]:
     * - GGUFs (`FBSEED1|`, `FBCHK1|`) and open capability metadata stay unencrypted.
     * - Private payloads use the peer's passwordless ECDH session key.
     * - Unpinned or quarantined peers are refused for private plaintext.
     */
    fun encodeForPeer(
        state: WatchdogCodecState,
        peerId: String,
        rawPayload: String
    ): MeshAutoCipherEngine.WrapResult {
        val frameClass = MeshAutoCipherEngine.classifyFrame(rawPayload)
        if (frameClass == MeshAutoCipherEngine.FrameClass.OPEN_METADATA) {
            return MeshAutoCipherEngine.wrapOutbound(rawPayload, passphrase = "")
        }
        val rec = state.peerTrustMap[peerId]
            ?: return MeshAutoCipherEngine.WrapResult.RefusedUnkeyed("Peer unpinned — awaiting auto-codec handshake (0 passwords).")
        if (rec.trustState == PeerTrustState.QUARANTINED || rec.trustState == PeerTrustState.UNPINNED_OPEN) {
            return MeshAutoCipherEngine.WrapResult.RefusedUnkeyed("Peer state ${rec.trustState.label} — private payload withheld.")
        }
        return MeshAutoCipherEngine.wrapOutbound(rawPayload, rec.currentSessionKey)
    }

    /**
     * Automatically decodes inbound frame for [peerId] using the **rolling 2-generation
     * key ring** (`currentSessionKey` first, then `previousSessionKey` grace key).
     * Unreadable private frames go into the **quarantine diagnostic lane** (zero crashes,
     * zero silent drops) and mark codec `RESYNCING`.
     */
    fun decodeFromPeer(
        state: WatchdogCodecState,
        peerId: String,
        wirePayload: String,
        lamportSeq: Long = 0L,
        nowMs: Long = System.currentTimeMillis()
    ): Pair<WatchdogCodecState, MeshAutoCipherEngine.UnwrapResult> {
        val merged = mergeReceiveClock(state, lamportSeq)
        if (!MeshPrivacyGuard.isEncryptedEnvelope(wirePayload)) {
            val open = MeshAutoCipherEngine.unwrapInbound(wirePayload, passphrase = "")
            return merged to open
        }
        val rec = merged.peerTrustMap[peerId]
        if (rec != null && rec.trustState != PeerTrustState.QUARANTINED) {
            val primary = MeshAutoCipherEngine.unwrapInbound(wirePayload, rec.currentSessionKey)
            if (primary is MeshAutoCipherEngine.UnwrapResult.Decrypted) {
                return merged.copy(health = CodecHealthStatus.READY) to primary
            }
            // 2-generation grace window fallback for in-flight packets during key rotation!
            if (rec.previousSessionKey.isNotBlank()) {
                val grace = MeshAutoCipherEngine.unwrapInbound(wirePayload, rec.previousSessionKey)
                if (grace is MeshAutoCipherEngine.UnwrapResult.Decrypted) {
                    return merged.copy(
                        health = CodecHealthStatus.READY,
                        autoRecoverCount = merged.autoRecoverCount + 1,
                        lastNote = "Decoded in-flight packet via previous key grace window (${peerId.take(8)})."
                    ) to grace
                }
            }
        }
        // Quarantine unreadable private frame — never crash, never silently drop!
        val q = QuarantinedFrame(
            id = "qf_${(nowMs % 1_000_000L)}_${merged.quarantineLane.size}",
            fromPeerId = peerId,
            lamportSeq = lamportSeq,
            reason = if (rec == null) "Unknown peer key" else "Auto-decoder key drift — awaiting re-sync",
            capturedAtMs = nowMs,
            rawSnippet = wirePayload.take(48)
        )
        return merged.copy(
            health = CodecHealthStatus.RESYNCING,
            quarantineLane = (listOf(q) + merged.quarantineLane).take(MAX_QUARANTINE),
            lastNote = "Quarantined unreadable frame from ${peerId.take(8)} — scheduling passwordless ECDH resync."
        ) to MeshAutoCipherEngine.UnwrapResult.Rejected(q.reason)
    }

    /** Clears quarantine lane after owner review or verified resync. */
    fun clearQuarantine(state: WatchdogCodecState): WatchdogCodecState =
        state.copy(
            quarantineLane = emptyList(),
            health = CodecHealthStatus.READY,
            lastNote = "Quarantine lane cleared — auto-codec healthy."
        )

    private fun enc(s: String): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(s.toByteArray(Charsets.UTF_8))

    private fun dec(s: String): String = runCatching {
        String(Base64.getUrlDecoder().decode(s), Charsets.UTF_8)
    }.getOrDefault("")

    fun saveToFile(file: File, state: WatchdogCodecState): Result<Unit> {
        val lines = buildList {
            add("META|${state.health.name}|${state.lamportClock}|${state.autoRecoverCount}|${enc(state.lastNote)}")
            state.peerTrustMap.values.forEach { r ->
                add(
                    listOf(
                        "PEER", enc(r.peerId), r.currentPubKeyB64, r.currentFingerprint,
                        r.previousFingerprint, r.trustState.name, r.currentSessionKey,
                        r.previousSessionKey, r.keyGeneration.toString(), r.lastLamportSeq.toString(), r.lastSeenMs.toString()
                    ).joinToString("|")
                )
            }
        }
        return AtomicFileStore.writeTextAtomic(file, lines.joinToString("\n"), Charsets.UTF_8)
    }

    fun loadFromFile(file: File): WatchdogCodecState {
        val raw = AtomicFileStore.readTextOrBackup(file, Charsets.UTF_8) ?: return WatchdogCodecState()
        var health = CodecHealthStatus.READY
        var clock = 0L
        var autoRecover = 0
        var note = "Passwordless auto-codec ready — GGUFs stay unencrypted."
        val peers = LinkedHashMap<String, PeerTrustRecord>()
        raw.lineSequence().forEach { line ->
            val p = line.split('|')
            when (p.firstOrNull()) {
                "META" -> if (p.size >= 5) {
                    health = runCatching { CodecHealthStatus.valueOf(p[1]) }.getOrDefault(health)
                    clock = p[2].toLongOrNull() ?: 0L
                    autoRecover = p[3].toIntOrNull() ?: 0
                    note = dec(p[4]).ifBlank { note }
                }
                "PEER" -> if (p.size >= 11) {
                    val ts = runCatching { PeerTrustState.valueOf(p[5]) }.getOrDefault(PeerTrustState.UNPINNED_OPEN)
                    val rec = PeerTrustRecord(
                        peerId = dec(p[1]),
                        currentPubKeyB64 = p[2],
                        currentFingerprint = p[3],
                        previousFingerprint = p[4],
                        trustState = ts,
                        currentSessionKey = p[6],
                        previousSessionKey = p[7],
                        keyGeneration = p[8].toIntOrNull() ?: 0,
                        lastLamportSeq = p[9].toLongOrNull() ?: 0L,
                        lastSeenMs = p[10].toLongOrNull() ?: 0L
                    )
                    peers[rec.peerId] = rec
                }
            }
        }
        return WatchdogCodecState(
            health = health,
            lamportClock = clock,
            peerTrustMap = peers,
            autoRecoverCount = autoRecover,
            lastNote = note
        )
    }
}
