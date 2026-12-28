package com.example.engine

import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

/**
 * Pure-Kotlin v11.2 Sovereign Handshake (`NXHAND1|`) & Append-Only State Transceiver (`NXSTATE1|`).
 *
 * Guarantees:
 * - Zero passwords, zero accounts, zero servers, zero cost, silent zero-touch pairing.
 * - EC P-256 identity keys (reuses Watchdog key ring) silently auto-join (`AUTO_JOINED`) on discovery
 *   outside `AIRGAP`, while still auto-quarantining key swaps without stalling healthy peers.
 * - `AIRGAP` mode denies outbound initiation directly in the code path (never a cosmetic toggle).
 * - Strict `StateKind` whitelist: GGUF weights are **rejected by design** on state channels.
 * - Payload SHA-256 verified at the door; incoming deltas land in a reviewable inbox journal first,
 *   then merge **Beside, Never Over** (append-both CRDT-flavored ordering, zero data loss).
 * - Every sync emits a [SyncReceipt] with bytes in/out, accepted/rejected counts, trace ID, and honest `status_note`.
 */
enum class NodeMode {
    AIRGAP,
    LAN_ONLY,
    OPEN
}

enum class StateKind {
    SPINE_DELTA,
    ENGRAM,
    LEDGER_DELTA,
    TRUST_RECORD,
    SNAPSHOT_MANIFEST,
    RECEIPT,
    UPDATE_MANIFEST
}

enum class RadioLadderTier(val label: String, val priority: Int, val maxRecommendedBytes: Int) {
    WIFI_DIRECT_LAN_TCP("Wi-Fi Direct / LAN TCP", 1, 8 * 1024 * 1024),
    MESH_P2P2P_RELAY("Mesh Relay (p2p2p TTL)", 2, 64 * 1024),
    BLE_TRICKLE("Bluetooth LE Trickle", 3, 2 * 1024),
    QR_VISION_LAB("QR (Vision Lab Seed)", 4, 1_800)
}

data class NodeKeyIdentity(
    val alias: String,
    val publicKeyB64: String,
    val privateKeyB64: String,
    val fingerprintSha256: String
)

data class HandshakePacket(
    val nodeFingerprint: String,
    val alias: String,
    val zoneCell: String,
    val mode: NodeMode,
    val caps: Set<String>,
    val surplus: Set<String>,
    val needs: Set<String>,
    val signatureB64: String,
    val publicKeyB64: String = ""
) {
    val bridgeAdvertised: Boolean get() = caps.contains("BRIDGE:yes") && mode != NodeMode.AIRGAP
    val uplinkAdvertised: Boolean get() = caps.contains("UPLINK:yes") && mode != NodeMode.AIRGAP
    val autoJoinStatus: String get() = if (mode == NodeMode.AIRGAP) "AIRGAP_MUTED" else "AUTO_JOINED"

    fun canonicalUnsigned(): String {
        val c = caps.toSortedSet().joinToString(",")
        val s = surplus.toSortedSet().joinToString(",")
        val n = needs.toSortedSet().joinToString(",")
        return "NXHAND1|$nodeFingerprint|${alias.replace('|', '_')}|${zoneCell.replace('|', '_')}|${mode.name}|$c|$s|$n"
    }

    fun toWireString(): String = "${canonicalUnsigned()}|$signatureB64"
}

data class StatePacket(
    val srcFp: String,
    val dstFp: String,
    val epoch: Long,
    val seq: Long,
    val kind: String,
    val payloadHashSha256: String,
    val signatureB64: String,
    val payloadBytes: ByteArray = ByteArray(0)
) {
    fun canonicalUnsigned(): String =
        "NXSTATE1|$srcFp|$dstFp|$epoch|$seq|$kind|$payloadHashSha256"

    fun toWireString(): String = "${canonicalUnsigned()}|$signatureB64"
}

data class SpineEntry(
    val originFp: String,
    val epoch: Long,
    val seq: Long,
    val kind: StateKind,
    val payloadHashSha256: String,
    val payloadText: String
) {
    val id: String get() = "$originFp:$epoch:$seq:$payloadHashSha256"
}

data class QuarantineLogEntry(
    val wirePrefix: String,
    val reason: String,
    val timestampMs: Long
)

data class SyncReceipt(
    val bytesIn: Long,
    val bytesOut: Long,
    val acceptedCount: Int,
    val rejectedCount: Int,
    val duplicateCount: Int,
    val transportTier: RadioLadderTier,
    val statusNote: String,
    val traceId: String = "",
    val timestampMs: Long = System.currentTimeMillis()
)

data class BleTricklePendingItem(
    val packet: StatePacket,
    val queuedAtMs: Long,
    val attemptCount: Int = 0
)

data class StateNodeStore(
    val mode: NodeMode = NodeMode.LAN_ONLY,
    val pinnedPeers: Map<String, String> = emptyMap(), // fp -> pubKeyB64
    val inboxJournal: List<StatePacket> = emptyList(),
    val spine: List<SpineEntry> = emptyList(),
    val quarantine: List<QuarantineLogEntry> = emptyList(),
    val seenIds: Set<String> = emptySet(),
    val bleOutbox: List<BleTricklePendingItem> = emptyList(),
    val receipts: List<SyncReceipt> = emptyList()
)

sealed interface VerifyResult<out T> {
    data class Accepted<T>(val value: T) : VerifyResult<T>
    data class Rejected(val reason: String) : VerifyResult<Nothing>
}

object NexusHandshakeEngine {

    val POSITIVE_SURPLUS_TAGS = setOf(
        "VISION_OCR",
        "BIG_RIG_GGUF",
        "STORAGE_VAULT",
        "SOLAR_RELAY",
        "REASONING_GGUF",
        "VOICE_OPUS_24K"
    )

    const val DEFAULT_STATUS_NOTE =
        "Pure-JVM verified; live physical A16 / GrapheneOS second-phone handshake (T12) unverified."

    fun generateIdentity(alias: String): NodeKeyIdentity {
        val kpg = KeyPairGenerator.getInstance("EC")
        kpg.initialize(ECGenParameterSpec("secp256r1"))
        val pair = kpg.generateKeyPair()
        val pubB64 = Base64.getEncoder().encodeToString(pair.public.encoded)
        val privB64 = Base64.getEncoder().encodeToString(pair.private.encoded)
        val fp = sha256Hex(pair.public.encoded)
        return NodeKeyIdentity(
            alias = alias.ifBlank { "nexus-node" }.replace('|', '_'),
            publicKeyB64 = pubB64,
            privateKeyB64 = privB64,
            fingerprintSha256 = fp
        )
    }

    fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }


    fun signBytes(privateKeyB64: String, data: ByteArray): String {
        val kf = KeyFactory.getInstance("EC")
        val priv = kf.generatePrivate(PKCS8EncodedKeySpec(Base64.getDecoder().decode(privateKeyB64)))
        val sig = Signature.getInstance("SHA256withECDSA")
        sig.initSign(priv)
        sig.update(data)
        return Base64.getEncoder().encodeToString(sig.sign())
    }

    fun verifyBytes(publicKeyB64: String, data: ByteArray, signatureB64: String): Boolean =
        runCatching {
            val kf = KeyFactory.getInstance("EC")
            val pub = kf.generatePublic(X509EncodedKeySpec(Base64.getDecoder().decode(publicKeyB64)))
            val sig = Signature.getInstance("SHA256withECDSA")
            sig.initVerify(pub)
            sig.update(data)
            sig.verify(Base64.getDecoder().decode(signatureB64))
        }.getOrDefault(false)

    /** AIRGAP default-deny gate enforced strictly in the code path (T3). */
    fun canInitiateOutbound(mode: NodeMode): Boolean = mode != NodeMode.AIRGAP

    fun buildSignedHandshake(
        identity: NodeKeyIdentity,
        zoneCell: String,
        mode: NodeMode,
        uplinkAvailable: Boolean,
        bridgeEnabled: Boolean = true,
        orbotLive: Boolean = false,
        extraCaps: Set<String> = emptySet(),
        surplus: Set<String> = emptySet(),
        needs: Set<String> = emptySet()
    ): HandshakePacket {
        // Never advertise Tor if Orbot listener is absent (T16); never advertise bridge/uplink in AIRGAP (T3)
        val caps = buildSet {
            add("UPLINK:${if (uplinkAvailable && mode != NodeMode.AIRGAP) "yes" else "no"}")
            add("BRIDGE:${if (bridgeEnabled && mode != NodeMode.AIRGAP) "yes" else "no"}")
            if (orbotLive && mode != NodeMode.AIRGAP) add("TOR:yes")
            addAll(extraCaps.filterNot { it == "TOR:yes" && (!orbotLive || mode == NodeMode.AIRGAP) })
        }
        val unsigned = HandshakePacket(
            nodeFingerprint = identity.fingerprintSha256,
            alias = identity.alias,
            zoneCell = zoneCell.ifBlank { "cell-0-0" },
            mode = mode,
            caps = caps,
            surplus = surplus,
            needs = needs,
            signatureB64 = "",
            publicKeyB64 = identity.publicKeyB64
        )
        val sig = signBytes(identity.privateKeyB64, unsigned.canonicalUnsigned().toByteArray(Charsets.UTF_8))
        return unsigned.copy(signatureB64 = sig)
    }

    fun parseHandshakeWire(wire: String): HandshakePacket? {
        val parts = wire.trim().split('|')
        if (parts.size != 9 || parts[0] != "NXHAND1") return null
        val mode = runCatching { NodeMode.valueOf(parts[4]) }.getOrNull() ?: return null
        return HandshakePacket(
            nodeFingerprint = parts[1],
            alias = parts[2],
            zoneCell = parts[3],
            mode = mode,
            caps = parts[5].split(',').filter { it.isNotBlank() }.toSet(),
            surplus = parts[6].split(',').filter { it.isNotBlank() }.toSet(),
            needs = parts[7].split(',').filter { it.isNotBlank() }.toSet(),
            signatureB64 = parts[8]
        )
    }

    fun verifyHandshake(
        packet: HandshakePacket,
        publicKeyB64: String,
        store: StateNodeStore,
        nowMs: Long = System.currentTimeMillis()
    ): Pair<StateNodeStore, VerifyResult<HandshakePacket>> {
        val existingKey = store.pinnedPeers[packet.nodeFingerprint]
        if (existingKey != null && existingKey != publicKeyB64) {
            val q = QuarantineLogEntry("NXHAND1", "Key-swap detected and auto-quarantined for ${packet.alias}", nowMs)
            return store.copy(quarantine = store.quarantine + q) to VerifyResult.Rejected(q.reason)
        }
        val keyFp = sha256Hex(Base64.getDecoder().decode(publicKeyB64))
        if (keyFp != packet.nodeFingerprint) {
            val q = QuarantineLogEntry("NXHAND1", "Fingerprint mismatch for ${packet.alias}", nowMs)
            return store.copy(quarantine = store.quarantine + q) to VerifyResult.Rejected(q.reason)
        }
        val ok = verifyBytes(
            publicKeyB64,
            packet.canonicalUnsigned().toByteArray(Charsets.UTF_8),
            packet.signatureB64
        )
        return if (ok) {
            store.copy(
                pinnedPeers = store.pinnedPeers + (packet.nodeFingerprint to publicKeyB64)
            ) to VerifyResult.Accepted(packet.copy(publicKeyB64 = publicKeyB64))
        } else {
            val q = QuarantineLogEntry("NXHAND1", "Bad EC P-256 signature from ${packet.alias}", nowMs)
            store.copy(quarantine = store.quarantine + q) to VerifyResult.Rejected(q.reason)
        }
    }

    /** Multi-path Radio Ladder selector: picks fastest live link that fits the payload. */
    fun selectBestRadioTier(
        availableTiers: Set<RadioLadderTier>,
        mode: NodeMode,
        payloadBytes: Int
    ): RadioLadderTier? {
        if (!canInitiateOutbound(mode)) return null
        return availableTiers
            .filter { payloadBytes <= it.maxRecommendedBytes }
            .minByOrNull { it.priority }
    }
}

object NexusStateTransceiverEngine {

    private val ALLOWED_KINDS = StateKind.entries.map { it.name }.toSet()

    fun buildSignedStatePacket(
        identity: NodeKeyIdentity,
        dstFp: String,
        epoch: Long,
        seq: Long,
        kind: StateKind,
        payloadBytes: ByteArray
    ): StatePacket {
        val hash = NexusHandshakeEngine.sha256Hex(payloadBytes)
        val unsigned = StatePacket(
            srcFp = identity.fingerprintSha256,
            dstFp = dstFp,
            epoch = epoch,
            seq = seq,
            kind = kind.name,
            payloadHashSha256 = hash,
            signatureB64 = "",
            payloadBytes = payloadBytes
        )
        val sig = NexusHandshakeEngine.signBytes(
            identity.privateKeyB64,
            unsigned.canonicalUnsigned().toByteArray(Charsets.UTF_8)
        )
        return unsigned.copy(signatureB64 = sig)
    }

    /**
     * Outbound initiation guard: AIRGAP returns null immediately (zero egress in code path, T3).
     */
    fun prepareOutbound(
        store: StateNodeStore,
        packet: StatePacket
    ): VerifyResult<StatePacket> {
        if (!NexusHandshakeEngine.canInitiateOutbound(store.mode)) {
            return VerifyResult.Rejected("AIRGAP mode blocks outbound NXSTATE1 initiation.")
        }
        if (isGgufPayloadOrKind(packet)) {
            return VerifyResult.Rejected("GGUF weights are rejected on NXSTATE1 state channels by design (T9).")
        }
        return VerifyResult.Accepted(packet)
    }

    private fun isGgufPayloadOrKind(packet: StatePacket): Boolean {
        val kindUpper = packet.kind.uppercase()
        if (kindUpper.contains("GGUF") || kindUpper.contains("WEIGHT") || kindUpper !in ALLOWED_KINDS) {
            return true
        }
        // Check GGUF magic header bytes ('G','G','U','F') on raw payload
        if (packet.payloadBytes.size >= 4 &&
            packet.payloadBytes[0] == 'G'.code.toByte() &&
            packet.payloadBytes[1] == 'G'.code.toByte() &&
            packet.payloadBytes[2] == 'U'.code.toByte() &&
            packet.payloadBytes[3] == 'F'.code.toByte()
        ) {
            return true
        }
        return false
    }

    /**
     * Verifies packet kind whitelist (T9), payload SHA-256 (T4), and EC P-256 signature (T2/T8).
     * Stages accepted packets into the reviewable **inbox journal** first (Beside, Never Over).
     */
    fun receiveStatePacket(
        store: StateNodeStore,
        packet: StatePacket,
        transportTier: RadioLadderTier = RadioLadderTier.WIFI_DIRECT_LAN_TCP,
        nowMs: Long = System.currentTimeMillis()
    ): Pair<StateNodeStore, VerifyResult<StatePacket>> {
        val bytesIn = packet.toWireString().toByteArray(Charsets.UTF_8).size.toLong() + packet.payloadBytes.size

        fun reject(reason: String): Pair<StateNodeStore, VerifyResult<StatePacket>> {
            val q = QuarantineLogEntry("NXSTATE1:${packet.kind}", reason, nowMs)
            val receipt = SyncReceipt(
                bytesIn = bytesIn,
                bytesOut = 0L,
                acceptedCount = 0,
                rejectedCount = 1,
                duplicateCount = 0,
                transportTier = transportTier,
                statusNote = "Rejected: $reason | ${NexusHandshakeEngine.DEFAULT_STATUS_NOTE}",
                timestampMs = nowMs
            )
            return store.copy(
                quarantine = store.quarantine + q,
                receipts = store.receipts + receipt
            ) to VerifyResult.Rejected(reason)
        }

        if (isGgufPayloadOrKind(packet)) {
            return reject("GGUF or disallowed kind '${packet.kind}' rejected on state channel (T9).")
        }
        val actualHash = NexusHandshakeEngine.sha256Hex(packet.payloadBytes)
        if (actualHash != packet.payloadHashSha256) {
            return reject("Payload SHA-256 mismatch at door (T4).")
        }
        val senderPubKey = store.pinnedPeers[packet.srcFp]
            ?: return reject("Unknown/unpinned sender key for ${packet.srcFp.take(12)}.")
        val sigOk = NexusHandshakeEngine.verifyBytes(
            senderPubKey,
            packet.canonicalUnsigned().toByteArray(Charsets.UTF_8),
            packet.signatureB64
        )
        if (!sigOk) {
            return reject("Invalid EC P-256 signature for ${packet.kind} (T2/T8).")
        }

        val entryId = "${packet.srcFp}:${packet.epoch}:${packet.seq}:${packet.payloadHashSha256}"
        if (entryId in store.seenIds) {
            val receipt = SyncReceipt(
                bytesIn = bytesIn,
                bytesOut = 0L,
                acceptedCount = 0,
                rejectedCount = 0,
                duplicateCount = 1,
                transportTier = transportTier,
                statusNote = "Idempotent duplicate ignored (T6) | ${NexusHandshakeEngine.DEFAULT_STATUS_NOTE}",
                timestampMs = nowMs
            )
            return store.copy(receipts = store.receipts + receipt) to VerifyResult.Accepted(packet)
        }

        val receipt = SyncReceipt(
            bytesIn = bytesIn,
            bytesOut = 0L,
            acceptedCount = 1,
            rejectedCount = 0,
            duplicateCount = 0,
            transportTier = transportTier,
            statusNote = "Staged in inbox journal (Beside, Never Over) | ${NexusHandshakeEngine.DEFAULT_STATUS_NOTE}",
            timestampMs = nowMs
        )
        return store.copy(
            inboxJournal = store.inboxJournal + packet,
            seenIds = store.seenIds + entryId,
            receipts = store.receipts + receipt
        ) to VerifyResult.Accepted(packet)
    }

    /**
     * Merges inbox journal entries into the local Spine **append-both** (CRDT-flavored causal ordering).
     * Never overwrites, never loses forked histories (`T5`), and orders out-of-order packets idempotently (`T6`).
     */
    fun flushInboxToSpine(store: StateNodeStore): StateNodeStore {
        if (store.inboxJournal.isEmpty()) return store
        val existingById = store.spine.associateBy { it.id }.toMutableMap()
        store.inboxJournal.forEach { pkt ->
            val kind = runCatching { StateKind.valueOf(pkt.kind) }.getOrNull() ?: return@forEach
            val entry = SpineEntry(
                originFp = pkt.srcFp,
                epoch = pkt.epoch,
                seq = pkt.seq,
                kind = kind,
                payloadHashSha256 = pkt.payloadHashSha256,
                payloadText = String(pkt.payloadBytes, Charsets.UTF_8)
            )
            existingById.putIfAbsent(entry.id, entry)
        }
        val merged = existingById.values.sortedWith(
            compareBy<SpineEntry> { it.epoch }
                .thenBy { it.seq }
                .thenBy { it.originFp }
                .thenBy { it.payloadHashSha256 }
        )
        return store.copy(inboxJournal = emptyList(), spine = merged)
    }

    /** Append-only bidirectional fork-heal between Node A and Node B (T5). */
    fun healForkedSpines(local: StateNodeStore, remote: StateNodeStore): Pair<StateNodeStore, StateNodeStore> {
        val union = (local.spine + remote.spine)
            .distinctBy { it.id }
            .sortedWith(
                compareBy<SpineEntry> { it.epoch }
                    .thenBy { it.seq }
                    .thenBy { it.originFp }
                    .thenBy { it.payloadHashSha256 }
            )
        val mergedIds = union.map { it.id }.toSet()
        val now = System.currentTimeMillis()
        val bytes = union.sumOf { it.payloadText.toByteArray(Charsets.UTF_8).size.toLong() }
        val rA = SyncReceipt(bytes, bytes, union.size - local.spine.size, 0, 0, RadioLadderTier.WIFI_DIRECT_LAN_TCP, "Fork-heal complete (zero loss) | ${NexusHandshakeEngine.DEFAULT_STATUS_NOTE}", timestampMs = now)
        val rB = SyncReceipt(bytes, bytes, union.size - remote.spine.size, 0, 0, RadioLadderTier.WIFI_DIRECT_LAN_TCP, "Fork-heal complete (zero loss) | ${NexusHandshakeEngine.DEFAULT_STATUS_NOTE}", timestampMs = now)
        return local.copy(spine = union, seenIds = local.seenIds + mergedIds, receipts = local.receipts + rA) to
            remote.copy(spine = union, seenIds = remote.seenIds + mergedIds, receipts = remote.receipts + rB)
    }

    /** BLE Trickle store-and-forward queue that survives disconnects mid-sync (T7). */
    fun queueBleTrickle(store: StateNodeStore, packet: StatePacket, nowMs: Long): StateNodeStore =
        store.copy(bleOutbox = store.bleOutbox + BleTricklePendingItem(packet, nowMs, 0))

    fun flushBleTrickle(
        sender: StateNodeStore,
        receiver: StateNodeStore,
        linkConnected: Boolean,
        nowMs: Long
    ): Pair<StateNodeStore, StateNodeStore> {
        if (!linkConnected || !NexusHandshakeEngine.canInitiateOutbound(sender.mode)) {
            return sender.copy(
                bleOutbox = sender.bleOutbox.map { it.copy(attemptCount = it.attemptCount + 1) }
            ) to receiver
        }
        var rx = receiver
        var bytesOut = 0L
        var accepted = 0
        sender.bleOutbox.forEach { item ->
            val (nextRx, res) = receiveStatePacket(rx, item.packet, RadioLadderTier.BLE_TRICKLE, nowMs)
            rx = nextRx
            bytesOut += item.packet.payloadBytes.size
            if (res is VerifyResult.Accepted) accepted++
        }
        val receipt = SyncReceipt(
            bytesIn = 0L,
            bytesOut = bytesOut,
            acceptedCount = accepted,
            rejectedCount = sender.bleOutbox.size - accepted,
            duplicateCount = 0,
            transportTier = RadioLadderTier.BLE_TRICKLE,
            statusNote = "BLE trickle resumed after disconnect (T7) | ${NexusHandshakeEngine.DEFAULT_STATUS_NOTE}",
            timestampMs = nowMs
        )
        return sender.copy(bleOutbox = emptyList(), receipts = sender.receipts + receipt) to flushInboxToSpine(rx)
    }
}
