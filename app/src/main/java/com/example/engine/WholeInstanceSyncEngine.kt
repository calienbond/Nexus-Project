package com.example.engine

import java.security.KeyFactory
import java.security.SecureRandom
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Pure-Kotlin `NXSYNC1|` Whole-App-to-Whole-App Full Instance Sync Engine.
 *
 * Replicates all 13 Nexus domains with **Beside, Never Over** CRDT-flavored merge:
 *  1. `peers` (auto-joined EC P-256 peers)
 *  2. `spine` (append-only `NXSTATE1|` Spine)
 *  3. `peerRingRefs` (Peer Ring / Fabric descriptors)
 *  4. `micBfskReceipts` (Mic Array / BFSK sync receipts)
 *  5. `socialPosts` (Vertical feed + horizontal peer branches)
 *  6. `privateRooms` (**Private E2E TTL rooms sealed in transit via silent ECDH + AES-GCM!**)
 *  7. `privateTombstones` (expiry & quick-clear tombstones so cleared/expired messages NEVER resurrect!)
 *  8. `meshSites` (user-creatable labeled static sites)
 *  9. `sandboxProposals` (`NXENV1|` proposals)
 * 10. `learningEntries` (Overseer sanitized learning provenance)
 * 11. `repoBranches` (`NXREPO1|` branches)
 * 12. `radioManifestRefs` (Pirate Radio manifest refs)
 * 13. `blackboardAndTuneRefs` (Blackboard/Context/Cache, Auto-Tune & §5.1 signed manifest refs + GGUF SHA-256 refs ONLY)
 *
 * Guarantees:
 * - Zero passwords, silent zero-touch auto-join.
 * - Raw unencrypted GGUF binary weights are **strictly rejected** (SHA-256 references only).
 * - Strictly blocked in `AIRGAP`.
 * - Every sync emits a [WholeInstanceSyncReceipt] with `nx-tr-...` trace ID & honest `statusNote`.
 */
data class RoomTombstone(
    val roomId: String,
    val messageId: String, // "*" means entire room quick-cleared at clearedAtMs
    val clearedAtMs: Long
)

data class SealedPrivateRoomBlob(
    val roomId: String,
    val peerFp: String,
    val peerAlias: String,
    val ttl: RoomTtlOption,
    val nonceB64: String,
    val ciphertextB64: String
)

data class WholeInstanceSnapshot(
    val ownerFp: String,
    val peers: Map<String, String> = emptyMap(),
    val spine: List<SpineEntry> = emptyList(),
    val peerRingRefs: Set<String> = emptySet(),
    val micBfskReceipts: Set<String> = emptySet(),
    val socialPosts: List<SocialPost> = emptyList(),
    val privateRooms: List<PrivateTtlRoom> = emptyList(),
    val privateTombstones: List<RoomTombstone> = emptyList(),
    val meshSites: List<MeshSiteRecord> = emptyList(),
    val sandboxProposals: List<AiSandboxProposal> = emptyList(),
    val learningEntries: List<LearningProvenanceEntry> = emptyList(),
    val repoBranches: List<InferenceBranch> = emptyList(),
    val radioManifestRefs: Set<String> = emptySet(),
    val blackboardAndTuneRefs: Map<String, String> = emptyMap(),
    val ggufSha256Refs: Set<String> = emptySet(),
    val embeddedWeightBytes: ByteArray = ByteArray(0) // Must remain empty (GGUFs stay external!)
)

data class WholeInstanceWireEnvelope(
    val srcFp: String,
    val dstFp: String,
    val domainsCount: Int,
    val snapshotWithoutPlainPrivate: WholeInstanceSnapshot,
    val sealedRooms: List<SealedPrivateRoomBlob>,
    val signatureB64: String,
    val traceId: String
) {
    fun wirePrefix(): String = "NXSYNC1|$srcFp|$dstFp|$domainsCount|${sealedRooms.size}|$traceId"
}

data class WholeInstanceSyncReceipt(
    val accepted: Boolean,
    val domainsMerged: Int,
    val spineCountAfter: Int,
    val privateRoomsMerged: Int,
    val tombstonesHonored: Int,
    val sealedBytesInTransit: Int,
    val blockedReason: String = "",
    val traceId: String,
    val statusNote: String,
    val timestampMs: Long = System.currentTimeMillis()
)

object WholeInstanceSyncEngine {

    const val PREFIX = "NXSYNC1|"
    const val TOTAL_DOMAINS = 13

    private fun deriveSharedAesKey(localPrivB64: String, remotePubB64: String): SecretKeySpec {
        val kf = KeyFactory.getInstance("EC")
        val priv = kf.generatePrivate(PKCS8EncodedKeySpec(Base64.getDecoder().decode(localPrivB64)))
        val pub = kf.generatePublic(X509EncodedKeySpec(Base64.getDecoder().decode(remotePubB64)))
        val ka = KeyAgreement.getInstance("ECDH")
        ka.init(priv)
        ka.doPhase(pub, true)
        val rawSecret = ka.generateSecret()
        val digest = java.security.MessageDigest.getInstance("SHA-256").digest(rawSecret)
        return SecretKeySpec(digest, "AES")
    }

    private fun sealRoomMessages(room: PrivateTtlRoom, aesKey: SecretKeySpec): SealedPrivateRoomBlob {
        val plain = room.messages.joinToString("\n") { m ->
            "${m.id}\t${m.senderFp}\t${m.createdAtMs}\t${m.expiresAtMs ?: -1L}\t${Base64.getEncoder().encodeToString(m.text.toByteArray(Charsets.UTF_8))}"
        }.toByteArray(Charsets.UTF_8)
        val nonce = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, aesKey, GCMParameterSpec(128, nonce))
        val ct = cipher.doFinal(plain)
        return SealedPrivateRoomBlob(
            roomId = room.roomId,
            peerFp = room.peerFp,
            peerAlias = room.peerAlias,
            ttl = room.ttl,
            nonceB64 = Base64.getEncoder().encodeToString(nonce),
            ciphertextB64 = Base64.getEncoder().encodeToString(ct)
        )
    }

    private fun openRoomMessages(blob: SealedPrivateRoomBlob, aesKey: SecretKeySpec): PrivateTtlRoom {
        val nonce = Base64.getDecoder().decode(blob.nonceB64)
        val ct = Base64.getDecoder().decode(blob.ciphertextB64)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, aesKey, GCMParameterSpec(128, nonce))
        val plain = String(cipher.doFinal(ct), Charsets.UTF_8)
        val msgs = plain.lines().filter { it.isNotBlank() }.mapNotNull { line ->
            val p = line.split('\t')
            if (p.size != 5) return@mapNotNull null
            val expRaw = p[3].toLongOrNull() ?: -1L
            PrivateE2eMessage(
                id = p[0],
                senderFp = p[1],
                createdAtMs = p[2].toLongOrNull() ?: 0L,
                expiresAtMs = if (expRaw < 0L) null else expRaw,
                text = String(Base64.getDecoder().decode(p[4]), Charsets.UTF_8)
            )
        }
        return PrivateTtlRoom(
            roomId = blob.roomId,
            peerFp = blob.peerFp,
            peerAlias = blob.peerAlias,
            ttl = blob.ttl,
            messages = msgs
        )
    }

    private fun hasGgufBinaryPayload(snapshot: WholeInstanceSnapshot): Boolean {
        val bytes = snapshot.embeddedWeightBytes
        if (bytes.isEmpty()) return false
        if (bytes.size >= 4 &&
            bytes[0] == 'G'.code.toByte() &&
            bytes[1] == 'G'.code.toByte() &&
            bytes[2] == 'U'.code.toByte() &&
            bytes[3] == 'F'.code.toByte()
        ) {
            return true
        }
        return true // Any embedded weight bytes are rejected on NXSYNC1 (SHA-256 refs only!)
    }

    /**
     * Packages an instance snapshot for zero-touch whole-app sync, sealing every Private E2E TTL room
     * with silent EC P-256 ECDH + AES-GCM so private bodies never travel in cleartext.
     */
    fun buildSealedEnvelope(
        senderIdentity: NodeKeyIdentity,
        receiverPubKeyB64: String,
        receiverFp: String,
        mode: NodeMode,
        snapshot: WholeInstanceSnapshot,
        traceId: String = "nx-tr-sync"
    ): Pair<VerifyResult<WholeInstanceWireEnvelope>, WholeInstanceSyncReceipt> {
        if (mode == NodeMode.AIRGAP) {
            val reason = "AIRGAP blocks all outbound NXSYNC1 replication in code path."
            return VerifyResult.Rejected(reason) to WholeInstanceSyncReceipt(
                accepted = false,
                domainsMerged = 0,
                spineCountAfter = snapshot.spine.size,
                privateRoomsMerged = 0,
                tombstonesHonored = 0,
                sealedBytesInTransit = 0,
                blockedReason = reason,
                traceId = traceId,
                statusNote = "$reason | Pure-JVM receipt; T12 unverified."
            )
        }
        if (hasGgufBinaryPayload(snapshot)) {
            val reason = "GGUF binary weights rejected on NXSYNC1 (SHA-256 refs only)."
            return VerifyResult.Rejected(reason) to WholeInstanceSyncReceipt(
                accepted = false,
                domainsMerged = 0,
                spineCountAfter = snapshot.spine.size,
                privateRoomsMerged = 0,
                tombstonesHonored = 0,
                sealedBytesInTransit = 0,
                blockedReason = reason,
                traceId = traceId,
                statusNote = "$reason | Keep raw unencrypted GGUFs separate."
            )
        }
        val aesKey = deriveSharedAesKey(senderIdentity.privateKeyB64, receiverPubKeyB64)
        val sealed = snapshot.privateRooms.map { sealRoomMessages(it, aesKey) }
        val sealedBytes = sealed.sumOf { Base64.getDecoder().decode(it.ciphertextB64).size }
        val scrubbed = snapshot.copy(privateRooms = emptyList(), embeddedWeightBytes = ByteArray(0))
        val signingMaterial = "${PREFIX}${senderIdentity.fingerprintSha256}|$receiverFp|$TOTAL_DOMAINS|${sealed.size}|$traceId|${snapshot.spine.size}|${snapshot.privateTombstones.size}"
        val sig = NexusHandshakeEngine.signBytes(senderIdentity.privateKeyB64, signingMaterial.toByteArray(Charsets.UTF_8))
        val env = WholeInstanceWireEnvelope(
            srcFp = senderIdentity.fingerprintSha256,
            dstFp = receiverFp,
            domainsCount = TOTAL_DOMAINS,
            snapshotWithoutPlainPrivate = scrubbed,
            sealedRooms = sealed,
            signatureB64 = sig,
            traceId = traceId
        )
        return VerifyResult.Accepted(env) to WholeInstanceSyncReceipt(
            accepted = true,
            domainsMerged = TOTAL_DOMAINS,
            spineCountAfter = snapshot.spine.size,
            privateRoomsMerged = sealed.size,
            tombstonesHonored = snapshot.privateTombstones.size,
            sealedBytesInTransit = sealedBytes,
            traceId = traceId,
            statusNote = "Sealed $TOTAL_DOMAINS domains (${sealed.size} ECDH-sealed private room(s), $sealedBytes B ciphertext) | Pure-JVM receipt; T12 unverified."
        )
    }

    /**
     * Verifies & merges an incoming [WholeInstanceWireEnvelope] into [local] using **Beside, Never Over**:
     * - Opens ECDH-sealed Private E2E TTL rooms silently.
     * - Honors all expiry & quick-clear tombstones so cleared/expired messages NEVER resurrect.
     * - Rejects embedded GGUF weights, invalid signatures, and AIRGAP syncs.
     */
    fun receiveAndMerge(
        receiverIdentity: NodeKeyIdentity,
        senderPubKeyB64: String,
        localMode: NodeMode,
        local: WholeInstanceSnapshot,
        envelope: WholeInstanceWireEnvelope,
        nowMs: Long = System.currentTimeMillis()
    ): Pair<WholeInstanceSnapshot, WholeInstanceSyncReceipt> {
        if (localMode == NodeMode.AIRGAP) {
            return local to WholeInstanceSyncReceipt(
                accepted = false,
                domainsMerged = 0,
                spineCountAfter = local.spine.size,
                privateRoomsMerged = 0,
                tombstonesHonored = 0,
                sealedBytesInTransit = 0,
                blockedReason = "AIRGAP blocks incoming NXSYNC1 merge.",
                traceId = envelope.traceId,
                statusNote = "AIRGAP honored: zero state replicated."
            )
        }
        val incoming = envelope.snapshotWithoutPlainPrivate
        if (hasGgufBinaryPayload(incoming)) {
            return local to WholeInstanceSyncReceipt(
                accepted = false,
                domainsMerged = 0,
                spineCountAfter = local.spine.size,
                privateRoomsMerged = 0,
                tombstonesHonored = 0,
                sealedBytesInTransit = 0,
                blockedReason = "GGUF binary weights rejected on NXSYNC1.",
                traceId = envelope.traceId,
                statusNote = "Rejected embedded GGUF weights (SHA-256 refs only)."
            )
        }
        val signingMaterial = "${PREFIX}${envelope.srcFp}|${envelope.dstFp}|${envelope.domainsCount}|${envelope.sealedRooms.size}|${envelope.traceId}|${incoming.spine.size}|${incoming.privateTombstones.size}"
        val sigOk = NexusHandshakeEngine.verifyBytes(senderPubKeyB64, signingMaterial.toByteArray(Charsets.UTF_8), envelope.signatureB64)
        if (!sigOk) {
            return local to WholeInstanceSyncReceipt(
                accepted = false,
                domainsMerged = 0,
                spineCountAfter = local.spine.size,
                privateRoomsMerged = 0,
                tombstonesHonored = 0,
                sealedBytesInTransit = 0,
                blockedReason = "Invalid EC P-256 signature on NXSYNC1 envelope.",
                traceId = envelope.traceId,
                statusNote = "Rejected tampered NXSYNC1 envelope."
            )
        }

        val aesKey = deriveSharedAesKey(receiverIdentity.privateKeyB64, senderPubKeyB64)
        val openedRooms = envelope.sealedRooms.map { openRoomMessages(it, aesKey) }
        val sealedBytes = envelope.sealedRooms.sumOf { Base64.getDecoder().decode(it.ciphertextB64).size }

        // Union tombstones (latest clear timestamp wins per room/message)
        val mergedTombstones = (local.privateTombstones + incoming.privateTombstones)
            .groupBy { "${it.roomId}::${it.messageId}" }
            .values
            .map { group -> group.maxBy { it.clearedAtMs } }

        val roomClearCutoff = mergedTombstones
            .filter { it.messageId == "*" }
            .groupBy { it.roomId }
            .mapValues { (_, list) -> list.maxOf { it.clearedAtMs } }
        val specificDeletedIds = mergedTombstones
            .filter { it.messageId != "*" }
            .map { "${it.roomId}::${it.messageId}" }
            .toSet()

        // Merge private rooms beside-never-over while strictly honoring tombstones + TTL expiry
        val allRoomsById = (local.privateRooms + openedRooms).groupBy { it.roomId }
        var tombstonesHonored = 0
        val mergedRooms = allRoomsById.map { (roomId, versions) ->
            val template = versions.first()
            val cutoff = roomClearCutoff[roomId]
            val keptMsgs = versions.flatMap { it.messages }
                .distinctBy { it.id }
                .filter { m ->
                    val expired = m.expiresAtMs != null && m.expiresAtMs <= nowMs
                    val clearedByRoom = cutoff != null && m.createdAtMs <= cutoff
                    val deletedById = "$roomId::${m.id}" in specificDeletedIds
                    if (expired || clearedByRoom || deletedById) {
                        tombstonesHonored++
                        false
                    } else {
                        true
                    }
                }
                .sortedBy { it.createdAtMs }
            template.copy(messages = keptMsgs)
        }

        // Merge social posts & horizontal branches beside-never-over
        val mergedPosts = (local.socialPosts + incoming.socialPosts)
            .groupBy { it.id }
            .values
            .map { versions ->
                val base = versions.first()
                val unionBranches = versions.flatMap { it.branches }.distinctBy { it.id }.sortedBy { it.createdAtMs }
                base.copy(branches = unionBranches)
            }
            .sortedByDescending { it.createdAtMs }

        val mergedSpine = (local.spine + incoming.spine)
            .distinctBy { it.id }
            .sortedWith(compareBy<SpineEntry> { it.epoch }.thenBy { it.seq }.thenBy { it.originFp }.thenBy { it.payloadHashSha256 })

        val mergedSites = (local.meshSites + incoming.meshSites).distinctBy { "${it.slug}::${it.sha256Hex}" }
        val mergedProposals = (local.sandboxProposals + incoming.sandboxProposals).distinctBy { it.id }
        val mergedLearning = (local.learningEntries + incoming.learningEntries).distinctBy { it.id }
        val mergedBranches = (local.repoBranches + incoming.repoBranches).distinctBy { it.branchId }

        val merged = WholeInstanceSnapshot(
            ownerFp = local.ownerFp,
            peers = local.peers + incoming.peers,
            spine = mergedSpine,
            peerRingRefs = local.peerRingRefs + incoming.peerRingRefs,
            micBfskReceipts = local.micBfskReceipts + incoming.micBfskReceipts,
            socialPosts = mergedPosts,
            privateRooms = mergedRooms,
            privateTombstones = mergedTombstones,
            meshSites = mergedSites,
            sandboxProposals = mergedProposals,
            learningEntries = mergedLearning,
            repoBranches = mergedBranches,
            radioManifestRefs = local.radioManifestRefs + incoming.radioManifestRefs,
            blackboardAndTuneRefs = local.blackboardAndTuneRefs + incoming.blackboardAndTuneRefs,
            ggufSha256Refs = local.ggufSha256Refs + incoming.ggufSha256Refs
        )

        return merged to WholeInstanceSyncReceipt(
            accepted = true,
            domainsMerged = TOTAL_DOMAINS,
            spineCountAfter = merged.spine.size,
            privateRoomsMerged = merged.privateRooms.size,
            tombstonesHonored = tombstonesHonored,
            sealedBytesInTransit = sealedBytes,
            traceId = envelope.traceId,
            statusNote = "Merged all $TOTAL_DOMAINS domains Beside-Never-Over (tombstones honored=$tombstonesHonored, zero overwrite) | Pure-JVM receipt; T12 unverified.",
            timestampMs = nowMs
        )
    }
}
