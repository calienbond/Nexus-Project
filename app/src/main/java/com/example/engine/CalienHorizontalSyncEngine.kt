package com.example.engine

import java.util.Base64
import java.util.Locale
import java.util.UUID
import java.util.zip.CRC32

/**
 * Voluntary per-Nexus offer exchanged over `CALIEN1|SYNC|` frames.
 * Zero state extraction invariant: [extract] is always enforced to be 0.0 on the wire.
 */
data class PeerSyncCellOffer(
    val kind: HorizonNexusKind,
    val omega: Double,
    val delta: Double,
    val give: Double,
    val extract: Double = 0.0,
    val consent: Boolean = true
)

/**
 * Remote peer snapshot stored strictly *beside* local Horizon Nexi cells (`source ≠ copy`).
 * Local `stateValue` and prior `history` snapshots are never overwritten by a remote peer.
 */
data class PeerHorizonSyncRecord(
    val originId: String,
    val stepIndex: Int,
    val stateHash: String,
    val ttlRemaining: Int,
    val hops: Int,
    val mirrorX: Double,
    val mirrorResidual: Double,
    val tollZero: Boolean,
    val zeroExtraction: Boolean,
    val exitAllowed: Boolean,
    val lastSeenMs: Long,
    val offers: List<PeerSyncCellOffer> = emptyList()
)

/**
 * MTU-safe CRC32-verified multi-node horizontal cascading sync frame (`CALIEN1|SYNC|...`).
 */
data class CalienHorizontalSyncPacket(
    val packetId: String,
    val originId: String,
    val stepIndex: Int,
    val ttl: Int,
    val hops: Int,
    val mirrorX: Double,
    val mirrorResidual: Double,
    val tollZero: Boolean,
    val zeroExtraction: Boolean,
    val exitAllowed: Boolean,
    val stateHash: String,
    val offers: List<PeerSyncCellOffer>,
    val crc32Hex: String,
    val wireFrame: String,
    val unnamedPotentialU: Double = 1.0,
    val unnamedDelta: Double = 0.0,
    val unnamedStep: Int = 0
)

data class HorizontalSyncMergeResult(
    val nextState: CalienMatrixState,
    val accepted: Boolean,
    val replayed: Boolean,
    val reason: String,
    val relayFrame: String? = null,
    val deltaGainSum: Double = 0.0
)

/**
 * Multi-node Horizontal Cascading Sync Engine for the Calien Beacon Matrix (`CALIEN1|SYNC|`).
 *
 * Guarantees:
 *  - **Zero toll (`toll=0`)**: rejects any frame attempting to charge or gate with a toll.
 *  - **Zero state extraction (`ext=0`, per-cell `e=0`)**: only voluntary `give` offers cross
 *    the wire; local cell states are never pulled, subtracted, or overwritten by remote nodes.
 *  - **Absolute exit (`exit=1`)**: rejects any frame attempting to lock participation.
 *  - **Loop-safe multi-hop cascade**: bounded `seenSyncIds` dedupe ring + decremented `ttl` relay.
 *  - **Beside, never over (`source ≠ copy`)**: peer states live in `peerBeacons`, local changes
 *    are strictly additive for consenting cells, and every merge appends a new SHA-256 snapshot.
 */
object CalienHorizontalSyncEngine {

    const val SYNC_PREFIX = "CALIEN1|SYNC|"
    const val DEFAULT_TTL = 3
    private const val MAX_TTL = 6
    private const val MAX_PEERS = 64
    private const val MAX_SEEN_IDS = 128
    private const val MAX_HISTORY = 32
    private const val MAX_GIVE_PER_CELL = 2.0

    /** Encodes local consenting voluntary offers into an MTU-safe `CALIEN1|SYNC|` wire frame. */
    fun buildSyncPacket(
        originId: String,
        state: CalienMatrixState,
        ttl: Int = DEFAULT_TTL,
        hops: Int = 0,
        packetId: String = UUID.randomUUID().toString().replace("-", "").take(10)
    ): CalienHorizontalSyncPacket {
        val cleanOrigin = originId.trim().replace("|", "_").ifBlank { "nexus-node" }.take(32)
        val cleanPacketId = packetId.trim().replace("|", "_").ifBlank { "sync0000" }.take(16)
        val safeTtl = ttl.coerceIn(1, MAX_TTL)
        val safeHops = hops.coerceAtLeast(0)
        val stateHash = (state.history.lastOrNull()?.stateHash
            ?: CalienBeaconMatrixEngine.hashCells(state.stepIndex, state.cells)).take(16)
        val safeMirrorX = if (state.mirrorX.isFinite() && state.mirrorX != 0.0) state.mirrorX else 1.0
        val residual = CalienBeaconMatrixEngine.multiplicativeInverseResidual(safeMirrorX)

        // Never emit extraction > 0: only voluntary non-negative give values cross the wire.
        val offers = state.cells.map { cell ->
            PeerSyncCellOffer(
                kind = cell.kind,
                omega = if (cell.omega.isFinite()) cell.omega else cell.kind.defaultOmega,
                delta = if (cell.delta.isFinite()) cell.delta.coerceIn(-1.0, 1.0) else 0.0,
                give = if (cell.consent && cell.give.isFinite()) cell.give.coerceIn(0.0, MAX_GIVE_PER_CELL) else 0.0,
                extract = 0.0,
                consent = cell.consent
            )
        }
        return encodePacket(
            packetId = cleanPacketId,
            originId = cleanOrigin,
            stepIndex = state.stepIndex,
            ttl = safeTtl,
            hops = safeHops,
            mirrorX = safeMirrorX,
            mirrorResidual = residual,
            stateHash = stateHash,
            offers = offers,
            unnamedPotentialU = state.unnamedState.potentialU,
            unnamedDelta = state.unnamedState.coherenceDelta,
            unnamedStep = state.unnamedState.emergenceStep
        )
    }

    /** Parses and strictly validates a `CALIEN1|SYNC|` frame, rejecting toll, extraction, exit-locks, or bad CRCs. */
    fun parseSyncPacket(wireFrame: String): VerifyResult<CalienHorizontalSyncPacket> {
        val trimmed = wireFrame.trim()
        if (!trimmed.startsWith(SYNC_PREFIX)) {
            return VerifyResult.Rejected("Missing $SYNC_PREFIX prefix.")
        }
        val raw = trimmed.removePrefix(SYNC_PREFIX)
        val crcIdx = raw.lastIndexOf("|crc=")
        if (crcIdx <= 0) return VerifyResult.Rejected("Missing CRC32 checksum.")
        val body = raw.substring(0, crcIdx)
        val expected = raw.substring(crcIdx + 5).trim().lowercase(Locale.US)
        val actual = crc32Hex(body)
        if (expected != actual) {
            return VerifyResult.Rejected("CALIEN1|SYNC CRC32 mismatch ($expected != $actual).")
        }

        val fields = mutableMapOf<String, String>()
        body.split("|").forEach { part ->
            val eq = part.indexOf('=')
            if (eq > 0) fields[part.substring(0, eq)] = part.substring(eq + 1)
        }

        val tollZero = fields["toll"] == "0"
        if (!tollZero) return VerifyResult.Rejected("Toll rejected — zero-toll (toll=0) exchange only.")
        val exitAllowed = fields["exit"] == "1"
        if (!exitAllowed) return VerifyResult.Rejected("Exit-lock rejected — exit=1 invariant required.")
        val zeroExtraction = fields["ext"] == "0"
        if (!zeroExtraction) return VerifyResult.Rejected("State extraction rejected — ext=0 invariant required.")

        val ttl = fields["ttl"]?.toIntOrNull()
            ?: return VerifyResult.Rejected("Missing or invalid TTL.")
        if (ttl <= 0) return VerifyResult.Rejected("Expired sync frame (ttl=$ttl).")
        val hops = (fields["hops"]?.toIntOrNull() ?: 0).coerceAtLeast(0)
        val stepIndex = (fields["st"]?.toIntOrNull() ?: 0).coerceAtLeast(0)
        val mirrorX = fields["x"]?.toDoubleOrNull()
            ?: return VerifyResult.Rejected("Missing mirror x parameter.")
        if (!mirrorX.isFinite() || mirrorX == 0.0) {
            return VerifyResult.Rejected("Invalid mirror x=$mirrorX (must be finite and non-zero).")
        }
        val residual = CalienBeaconMatrixEngine.multiplicativeInverseResidual(mirrorX)
        if (residual > 1e-6) {
            return VerifyResult.Rejected("Mirror inverse check failed (residual=$residual).")
        }

        val packetId = fields["id"]?.takeIf { it.isNotBlank() }
            ?: return VerifyResult.Rejected("Missing packet id.")
        val originId = runCatching {
            String(Base64.getUrlDecoder().decode(fields["o"].orEmpty()), Charsets.UTF_8)
        }.getOrNull()?.takeIf { it.isNotBlank() }
            ?: return VerifyResult.Rejected("Invalid origin id encoding.")
        val stateHash = fields["h"].orEmpty()

        val offers = parseOffers(fields["v"].orEmpty())
            ?: return VerifyResult.Rejected("Malformed or extracting cell offer vector.")
        if (offers.any { it.extract > 0.0 }) {
            return VerifyResult.Rejected("Per-cell state extraction rejected (extract > 0).")
        }

        val unnamedU = fields["u"]?.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0.0 } ?: 1.0
        val unnamedDelta = fields["ud"]?.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
        val unnamedStep = (fields["us"]?.toIntOrNull() ?: 0).coerceAtLeast(0)

        return VerifyResult.Accepted(
            CalienHorizontalSyncPacket(
                packetId = packetId,
                originId = originId,
                stepIndex = stepIndex,
                ttl = ttl.coerceAtMost(MAX_TTL),
                hops = hops,
                mirrorX = mirrorX,
                mirrorResidual = residual,
                tollZero = true,
                zeroExtraction = true,
                exitAllowed = true,
                stateHash = stateHash,
                offers = offers,
                crc32Hex = actual,
                wireFrame = trimmed,
                unnamedPotentialU = unnamedU,
                unnamedDelta = unnamedDelta,
                unnamedStep = unnamedStep
            )
        )
    }

    /**
     * Merges an inbound [CalienHorizontalSyncPacket] horizontally *beside* [localState].
     * Never pays a toll, never extracts local state, never overwrites local cells or prior snapshots.
     */
    fun mergeHorizontalCascade(
        localState: CalienMatrixState,
        incoming: CalienHorizontalSyncPacket,
        localNodeId: String,
        nowMs: Long = System.currentTimeMillis(),
        weightMatrixScale: Double = 0.04
    ): HorizontalSyncMergeResult {
        val cleanLocal = localNodeId.trim()
        if (!incoming.tollZero || !incoming.zeroExtraction || !incoming.exitAllowed) {
            return HorizontalSyncMergeResult(
                nextState = localState.copy(syncPacketsRejected = localState.syncPacketsRejected + 1),
                accepted = false,
                replayed = false,
                reason = "Rejected invariant violation (requires toll=0, ext=0, exit=1)."
            )
        }
        if (incoming.offers.any { it.extract > 0.0 || !it.give.isFinite() || it.give < 0.0 }) {
            return HorizontalSyncMergeResult(
                nextState = localState.copy(syncPacketsRejected = localState.syncPacketsRejected + 1),
                accepted = false,
                replayed = false,
                reason = "Rejected extracting or invalid offer vector."
            )
        }
        if (incoming.originId == cleanLocal) {
            return HorizontalSyncMergeResult(
                nextState = localState,
                accepted = false,
                replayed = true,
                reason = "Ignored self-origin echo (${incoming.packetId})."
            )
        }
        if (incoming.packetId in localState.seenSyncIds) {
            return HorizontalSyncMergeResult(
                nextState = localState,
                accepted = false,
                replayed = true,
                reason = "Deduped already-seen sync frame (${incoming.packetId})."
            )
        }

        val offerByKind = incoming.offers.associateBy { it.kind }
        val n = localState.cells.size.coerceAtLeast(1)
        var totalGain = 0.0

        // Additive voluntary give only — local stateValue is NEVER subtracted or overwritten.
        val nextCells = localState.cells.mapIndexed { idx, cell ->
            val remoteOffer = offerByKind[cell.kind]
            val voluntaryGain = if (cell.consent && remoteOffer != null && remoteOffer.consent) {
                ((weightMatrixScale / n) * remoteOffer.give.coerceIn(0.0, MAX_GIVE_PER_CELL)).coerceAtLeast(0.0)
            } else {
                0.0
            }
            totalGain += voluntaryGain
            val omegaJitter = if (localState.varOmega < 0.01) (idx + 1) * 0.03 else 0.0
            cell.copy(
                stateValue = (cell.stateValue + voluntaryGain).coerceIn(0.0, 10.0),
                omega = cell.omega + omegaJitter
            )
        }

        val nextStep = localState.stepIndex + 1
        val remainder = nextCells.count { it.stateValue > 0.0 }.toDouble() / n.toDouble()
        val snapHash = CalienBeaconMatrixEngine.hashCells(nextStep, nextCells)
        val snap = HorizonSnapshot(
            stepIndex = nextStep,
            stateHash = snapHash,
            timestampMs = nowMs,
            varOmega = CalienBeaconMatrixEngine.computeVariance(nextCells.map { it.omega }),
            alphaismA = if (localState.criticalKc > 0.0) localState.couplingK / localState.criticalKc else 0.0,
            mirrorResidual = CalienBeaconMatrixEngine.multiplicativeInverseResidual(localState.mirrorX),
            remainderExP = remainder,
            cells = nextCells
        )

        val peerRecord = PeerHorizonSyncRecord(
            originId = incoming.originId,
            stepIndex = incoming.stepIndex,
            stateHash = incoming.stateHash,
            ttlRemaining = incoming.ttl,
            hops = incoming.hops,
            mirrorX = incoming.mirrorX,
            mirrorResidual = incoming.mirrorResidual,
            tollZero = true,
            zeroExtraction = true,
            exitAllowed = true,
            lastSeenMs = nowMs,
            offers = incoming.offers
        )
        val nextPeers = LinkedHashMap(localState.peerBeacons).apply {
            put(incoming.originId, peerRecord)
        }.entries.sortedByDescending { it.value.lastSeenMs }.take(MAX_PEERS).associate { it.key to it.value }

        val nextSeen = (localState.seenSyncIds + incoming.packetId).toList().takeLast(MAX_SEEN_IDS).toSet()

        val relayFrame = if (incoming.ttl > 1) {
            encodePacket(
                packetId = incoming.packetId,
                originId = incoming.originId,
                stepIndex = incoming.stepIndex,
                ttl = incoming.ttl - 1,
                hops = incoming.hops + 1,
                mirrorX = incoming.mirrorX,
                mirrorResidual = incoming.mirrorResidual,
                stateHash = incoming.stateHash,
                offers = incoming.offers,
                unnamedPotentialU = incoming.unnamedPotentialU,
                unnamedDelta = incoming.unnamedDelta,
                unnamedStep = incoming.unnamedStep
            ).wireFrame
        } else {
            null
        }

        val unnamedGain = (totalGain + (incoming.unnamedDelta * 0.05)).coerceAtLeast(0.0)
        val nextUnnamed = CalienBeaconMatrixEngine.evolveUnnamed(
            current = localState.unnamedState,
            incomingGain = unnamedGain,
            sourceHash = "${incoming.originId}:${incoming.stateHash.take(8)}"
        )

        val updatedState = localState.copy(
            cells = nextCells,
            stepIndex = nextStep,
            history = (localState.history + snap).takeLast(MAX_HISTORY),
            peerBeacons = nextPeers,
            seenSyncIds = nextSeen,
            syncPacketsMerged = localState.syncPacketsMerged + 1,
            syncPacketsRelayed = localState.syncPacketsRelayed + if (relayFrame != null) 1 else 0,
            unnamedState = nextUnnamed
        )

        return HorizontalSyncMergeResult(
            nextState = updatedState,
            accepted = true,
            replayed = false,
            reason = "Merged ${incoming.originId} (hop=${incoming.hops}, ΔS=+${"%.4f".format(Locale.US, totalGain)}, toll=0, ext=0, exit=1)" +
                if (relayFrame != null) " · relay ttl=${incoming.ttl - 1}" else " · terminal hop",
            relayFrame = relayFrame,
            deltaGainSum = totalGain
        )
    }

    /** Records a verified single-cell `CALIEN1|` beacon strictly beside in `peerBeacons`. */
    fun mergeSingleBeacon(
        localState: CalienMatrixState,
        frame: CalienBeaconFrame,
        localNodeId: String,
        nowMs: Long = System.currentTimeMillis()
    ): HorizontalSyncMergeResult {
        if (!frame.tollZero || !frame.exitAllowed) {
            return HorizontalSyncMergeResult(
                nextState = localState.copy(syncPacketsRejected = localState.syncPacketsRejected + 1),
                accepted = false,
                replayed = false,
                reason = "Rejected beacon violating toll=0 / exit=1."
            )
        }
        if (frame.senderId == localNodeId.trim()) {
            return HorizontalSyncMergeResult(localState, accepted = false, replayed = true, reason = "Ignored self beacon.")
        }
        val peerRecord = PeerHorizonSyncRecord(
            originId = frame.senderId,
            stepIndex = frame.stepIndex,
            stateHash = frame.stateHash,
            ttlRemaining = 1,
            hops = 0,
            mirrorX = frame.mirrorX,
            mirrorResidual = frame.mirrorResidual,
            tollZero = true,
            zeroExtraction = true,
            exitAllowed = true,
            lastSeenMs = nowMs,
            offers = listOf(PeerSyncCellOffer(kind = frame.nexus, omega = frame.omega, delta = 0.0, give = 0.0, extract = 0.0, consent = frame.consent))
        )
        val nextPeers = LinkedHashMap(localState.peerBeacons).apply {
            put(frame.senderId, peerRecord)
        }.entries.sortedByDescending { it.value.lastSeenMs }.take(MAX_PEERS).associate { it.key to it.value }

        return HorizontalSyncMergeResult(
            nextState = localState.copy(
                peerBeacons = nextPeers,
                syncPacketsMerged = localState.syncPacketsMerged + 1
            ),
            accepted = true,
            replayed = false,
            reason = "Recorded peer ${frame.senderId} (${frame.nexus.title} step#${frame.stepIndex}, beside local state)."
        )
    }

    /** Formats a compact horizontal sync telemetry summary. */
    fun describeSyncStatus(state: CalienMatrixState): String =
        "Sync peers=${state.peerBeacons.size} · tx=${state.syncPacketsEmitted} · rx=${state.syncPacketsMerged} · " +
            "relay=${state.syncPacketsRelayed} · rej=${state.syncPacketsRejected} · toll=0 · ext=0 · exit=1"

    private fun encodePacket(
        packetId: String,
        originId: String,
        stepIndex: Int,
        ttl: Int,
        hops: Int,
        mirrorX: Double,
        mirrorResidual: Double,
        stateHash: String,
        offers: List<PeerSyncCellOffer>,
        unnamedPotentialU: Double = 1.0,
        unnamedDelta: Double = 0.0,
        unnamedStep: Int = 0
    ): CalienHorizontalSyncPacket {
        val b64Origin = Base64.getUrlEncoder().withoutPadding().encodeToString(originId.toByteArray(Charsets.UTF_8))
        val offerVec = offers.joinToString(";") { o ->
            val cFlag = if (o.consent) 1 else 0
            String.format(Locale.US, "%d:%.2f:%.2f:%.2f:0:%d", o.kind.ordinal, o.omega, o.delta, o.give.coerceIn(0.0, MAX_GIVE_PER_CELL), cFlag)
        }
        val safeU = if (unnamedPotentialU.isFinite() && unnamedPotentialU > 0.0) unnamedPotentialU else 1.0
        val safeUd = if (unnamedDelta.isFinite() && unnamedDelta >= 0.0) unnamedDelta else 0.0
        val body = String.format(
            Locale.US,
            "id=%s|o=%s|st=%d|ttl=%d|hops=%d|x=%.4f|res=%.6f|toll=0|ext=0|exit=1|u=%.3f|ud=%.3f|us=%d|h=%s|v=%s",
            packetId, b64Origin, stepIndex, ttl, hops, mirrorX, mirrorResidual, safeU, safeUd, unnamedStep.coerceAtLeast(0), stateHash.take(16), offerVec
        )
        val crc = crc32Hex(body)
        return CalienHorizontalSyncPacket(
            packetId = packetId,
            originId = originId,
            stepIndex = stepIndex,
            ttl = ttl,
            hops = hops,
            mirrorX = mirrorX,
            mirrorResidual = mirrorResidual,
            tollZero = true,
            zeroExtraction = true,
            exitAllowed = true,
            stateHash = stateHash.take(16),
            offers = offers.map { it.copy(extract = 0.0) },
            crc32Hex = crc,
            wireFrame = "$SYNC_PREFIX$body|crc=$crc",
            unnamedPotentialU = safeU,
            unnamedDelta = safeUd,
            unnamedStep = unnamedStep.coerceAtLeast(0)
        )
    }

    private fun parseOffers(encoded: String): List<PeerSyncCellOffer>? {
        if (encoded.isBlank()) return emptyList()
        val entries = HorizonNexusKind.entries
        val out = mutableListOf<PeerSyncCellOffer>()
        for (chunk in encoded.split(";")) {
            val parts = chunk.split(":")
            if (parts.size != 6) return null
            val ord = parts[0].toIntOrNull() ?: return null
            if (ord !in entries.indices) return null
            val omega = parts[1].toDoubleOrNull()?.takeIf { it.isFinite() } ?: return null
            val delta = parts[2].toDoubleOrNull()?.takeIf { it.isFinite() } ?: return null
            val give = parts[3].toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 } ?: return null
            val extract = parts[4].toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 } ?: return null
            val consent = parts[5] == "1"
            out += PeerSyncCellOffer(
                kind = entries[ord],
                omega = omega,
                delta = delta.coerceIn(-1.0, 1.0),
                give = give.coerceIn(0.0, MAX_GIVE_PER_CELL),
                extract = extract,
                consent = consent
            )
        }
        return out
    }

    private fun crc32Hex(body: String): String =
        CRC32().apply { update(body.toByteArray(Charsets.UTF_8)) }.value
            .toString(16).padStart(8, '0').lowercase(Locale.US)
}
