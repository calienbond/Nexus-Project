package com.example.engine

/**
 * Pull-based resumable chunk transfer protocol (`FBCHK1|`) layered on top of [FreeBeingSeedChunker].
 * Enables consenting LAN/dongle peers to request missing chunk indices, verify every chunk SHA-256,
 * reject tampered/corrupt packets, retry cleanly, and verify the full-file SHA-256 before trust.
 */
data class ChunkTransferSession(
    val manifest: SeedManifest,
    val verifiedChunks: Set<Int> = emptySet(),
    val inflightIndices: Set<Int> = emptySet(),
    val rejectedCount: Int = 0,
    val retryCount: Int = 0,
    val status: TransferStatus = TransferStatus.IDLE,
    val lastNote: String = "Idle — select a discovered FBSEED1 manifest to pull verified chunks."
) {
    enum class TransferStatus(val label: String) {
        IDLE("Idle"),
        PULLING("Pulling…"),
        PAUSED("Paused"),
        COMPLETE_VERIFIED("Verified"),
        FAILED("Hash Mismatch")
    }

    val progressRatio: Float
        get() = if (manifest.totalChunks <= 0) 0f
        else (verifiedChunks.size.toFloat() / manifest.totalChunks.toFloat()).coerceIn(0f, 1f)

    val missingIndices: List<Int>
        get() = if (manifest.totalChunks <= 0) emptyList()
        else (0 until manifest.totalChunks).filterNot { it in verifiedChunks }
}

object OverseerChunkTransferEngine {
    const val WIRE_PREFIX = "FBCHK1|"
    const val MAX_BATCH_REQUEST = 4

    /** Builds a pull request for the next batch of missing chunks. */
    fun buildChunkRequestFrame(
        requesterAnonId: String,
        expectedSha256: String,
        indices: List<Int>
    ): String {
        val safeIndices = indices.filter { it >= 0 }.distinct().take(MAX_BATCH_REQUEST)
        return "${WIRE_PREFIX}REQ|$requesterAnonId|${expectedSha256.take(16)}|${safeIndices.joinToString(",")}"
    }

    /** Parses an incoming chunk pull request: returns (requesterAnon, hashPrefix, indices). */
    fun parseChunkRequestFrame(raw: String): Triple<String, String, List<Int>>? {
        if (!raw.startsWith("${WIRE_PREFIX}REQ|")) return null
        val parts = raw.removePrefix("${WIRE_PREFIX}REQ|").split("|")
        if (parts.size < 3) return null
        val indices = parts[2].split(",").mapNotNull { it.trim().toIntOrNull() }.filter { it >= 0 }
        return Triple(parts[0].take(16), parts[1].take(16), indices)
    }

    /** Encodes a single verified chunk packet for LAN/dongle transmission. */
    fun buildChunkDataFrame(hashPrefix: String, chunk: SeedChunk): String =
        "${WIRE_PREFIX}DATA|${hashPrefix.take(16)}|${chunk.index}|${chunk.totalChunks}|${chunk.byteLength}|${chunk.chunkSha256}|${chunk.payloadBase64}"

    /** Decodes a single incoming chunk data packet into `(hashPrefix, SeedChunk)`. */
    fun parseChunkDataFrame(raw: String): Pair<String, SeedChunk>? {
        if (!raw.startsWith("${WIRE_PREFIX}DATA|")) return null
        val parts = raw.removePrefix("${WIRE_PREFIX}DATA|").split("|", limit = 6)
        if (parts.size < 6) return null
        val idx = parts[1].toIntOrNull() ?: return null
        val total = parts[2].toIntOrNull() ?: return null
        val byteLen = parts[3].toIntOrNull() ?: return null
        return parts[0].take(16) to SeedChunk(
            index = idx,
            totalChunks = total,
            byteLength = byteLen,
            chunkSha256 = parts[4],
            payloadBase64 = parts[5]
        )
    }

    /** Builds a lightweight ACK frame confirming receipt of a verified chunk index. */
    fun buildChunkAckFrame(receiverAnonId: String, hashPrefix: String, chunkIndex: Int): String =
        "${WIRE_PREFIX}ACK|$receiverAnonId|${hashPrefix.take(16)}|$chunkIndex"

    /** Selects the next bounded batch of missing chunk indices to request. */
    fun nextBatchToRequest(session: ChunkTransferSession, batchSize: Int = MAX_BATCH_REQUEST): List<Int> =
        session.missingIndices.filterNot { it in session.inflightIndices }.take(batchSize.coerceIn(1, MAX_BATCH_REQUEST))

    /** Processes an incoming chunk against its SHA-256 and updates transfer session state cleanly. */
    fun ingestChunk(
        session: ChunkTransferSession,
        chunk: SeedChunk,
        storage: MutableMap<Int, ByteArray>
    ): Pair<ChunkTransferSession, Boolean> {
        val decoded = FreeBeingSeedChunker.verifyAndDecodeChunk(chunk, session.manifest)
        if (decoded == null) {
            return session.copy(
                inflightIndices = session.inflightIndices - chunk.index,
                rejectedCount = session.rejectedCount + 1,
                retryCount = session.retryCount + 1,
                lastNote = "Rejected corrupt chunk #${chunk.index} (SHA-256 mismatch)."
            ) to false
        }
        storage[chunk.index] = decoded
        val nextVerified = session.verifiedChunks + chunk.index
        val nextInflight = session.inflightIndices - chunk.index
        return if (nextVerified.size >= session.manifest.totalChunks && session.manifest.totalChunks > 0) {
            val (fullStatus, _) = FreeBeingSeedChunker.reassembleAndVerify(session.manifest, storage)
            val status = if (fullStatus == Sha256VerifyStatus.MATCH) {
                ChunkTransferSession.TransferStatus.COMPLETE_VERIFIED
            } else {
                ChunkTransferSession.TransferStatus.FAILED
            }
            session.copy(
                verifiedChunks = nextVerified,
                inflightIndices = emptySet(),
                status = status,
                lastNote = if (status == ChunkTransferSession.TransferStatus.COMPLETE_VERIFIED) {
                    "All ${session.manifest.totalChunks} chunks reassembled & SHA-256 verified!"
                } else {
                    "Full-file SHA-256 mismatch after reassembly — check source seed."
                }
            ) to true
        } else {
            session.copy(
                verifiedChunks = nextVerified,
                inflightIndices = nextInflight,
                status = ChunkTransferSession.TransferStatus.PULLING,
                lastNote = "Verified ${nextVerified.size}/${session.manifest.totalChunks} chunks."
            ) to true
        }
    }
}
