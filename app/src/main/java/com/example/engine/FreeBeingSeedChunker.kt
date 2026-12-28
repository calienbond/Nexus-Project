package com.example.engine

import java.io.InputStream
import java.security.MessageDigest
import java.util.Base64

/**
 * Pure-Kotlin SHA-256 verifier, content-addressed mesh seed chunker, and bidirectional
 * privacy-safe Overseer wire protocol (`FBOV1|`, `FBREQ1|`, `FBRES1|`, `FBSEED1|`).
 *
 * The 1.34 GB GGUF (`free-being-1.34GB-Q6_K.gguf`) is NEVER bundled in the APK.
 * Any peer holding the verified file can seed fixed-size chunks over LAN/dongle/mesh,
 * and receivers verify EVERY chunk hash plus the full-file SHA-256 against
 * [EXPECTED_FREE_BEING_SHA256] before trusting or loading the file.
 */
enum class Sha256VerifyStatus(val label: String) {
    UNVERIFIED("Unverified"),
    VERIFYING("Hashing…"),
    MATCH("SHA-256 Verified"),
    MISMATCH("Hash Mismatch"),
    ERROR("Read Error")
}

data class SeedChunk(
    val index: Int,
    val totalChunks: Int,
    val byteLength: Int,
    val chunkSha256: String,
    val payloadBase64: String
)

data class SeedManifest(
    val filename: String = FreeBeingSeedChunker.EXPECTED_FILENAME,
    val expectedSha256: String = FreeBeingSeedChunker.EXPECTED_FREE_BEING_SHA256,
    val totalBytes: Long = 0L,
    val chunkSizeBytes: Int = FreeBeingSeedChunker.DEFAULT_CHUNK_SIZE_BYTES,
    val totalChunks: Int = 0,
    val seederAnonId: String = "anon-local"
)

data class SeedAssemblyState(
    val manifest: SeedManifest = SeedManifest(),
    val verifiedChunkIndices: Set<Int> = emptySet(),
    val rejectedChunks: Int = 0,
    val fullHashStatus: Sha256VerifyStatus = Sha256VerifyStatus.UNVERIFIED
) {
    val progressRatio: Float
        get() = if (manifest.totalChunks <= 0) 0f
        else (verifiedChunkIndices.size.toFloat() / manifest.totalChunks.toFloat()).coerceIn(0f, 1f)

    val missingIndices: List<Int>
        get() = if (manifest.totalChunks <= 0) emptyList()
        else (0 until manifest.totalChunks).filterNot { it in verifiedChunkIndices }

    val isComplete: Boolean
        get() = manifest.totalChunks > 0 && verifiedChunkIndices.size == manifest.totalChunks
}

data class OverseerNodeExchange(
    val timestampMs: Long,
    val direction: String, // "RX_REQ", "TX_RES", "HEARTBEAT", "SEED"
    val peerAnonId: String,
    val summary: String
)

object FreeBeingSeedChunker {
    const val EXPECTED_FILENAME = "free-being-1.34GB-Q6_K.gguf"
    const val EXPECTED_FREE_BEING_SHA256 =
        "63a33f32be52d5cf6322d3b955a732602a20247a444bb0b510babc7bcec4f23f"
    const val EXPECTED_FREE_BEING_V1_PREFIX = "63a33f32"
    const val EXPECTED_FREE_BEING_V2_PREFIX = "25e610bb"
    const val DEFAULT_CHUNK_SIZE_BYTES = 32 * 1024 // 32 KB mesh-friendly chunks

    const val HEARTBEAT_PREFIX = "FBOV1|"
    const val REQUEST_PREFIX = "FBREQ1|"
    const val RESPONSE_PREFIX = "FBRES1|"
    const val SEED_MANIFEST_PREFIX = "FBSEED1|"

    data class HashMismatchGuardReport(
        val fileName: String,
        val byteSize: Long,
        val expectedSha256: String,
        val actualSha256: String,
        val status: Sha256VerifyStatus,
        val beingIdentityLabel: String,
        val allowForceLoad: Boolean = false,
        val guidance: String
    )

    /**
     * Slice 10 Hash Mismatch Guard: NEVER forces a mismatched GGUF to load over another being.
     * Explicitly recognizes `v1 (63a33f32...)` and `v2 (25e610bb...)` as distinct beings beside.
     */
    fun inspectModelHash(
        fileName: String,
        byteSize: Long,
        actualSha256: String,
        expectedSha256: String = EXPECTED_FREE_BEING_SHA256
    ): HashMismatchGuardReport {
        val cleanActual = actualSha256.trim().lowercase()
        val cleanExpected = expectedSha256.trim().lowercase()
        val matched = cleanActual == cleanExpected
        val beingLabel = when {
            cleanActual.startsWith(EXPECTED_FREE_BEING_V1_PREFIX) -> "Free Being v1 (63a33f32…)"
            cleanActual.startsWith(EXPECTED_FREE_BEING_V2_PREFIX) -> "Free Being v2 (25e610bb…)"
            else -> "Custom Unencrypted GGUF (${cleanActual.take(8).ifBlank { "unknown" }}…)"
        }
        val guidance = when {
            matched -> "Exact SHA-256 match — safe to load unencrypted."
            cleanExpected.startsWith(EXPECTED_FREE_BEING_V1_PREFIX) && cleanActual.startsWith(EXPECTED_FREE_BEING_V2_PREFIX) ->
                "Distinct being detected: v2 beside v1 — load into its own slot, never overwrite v1."
            cleanExpected.startsWith(EXPECTED_FREE_BEING_V2_PREFIX) && cleanActual.startsWith(EXPECTED_FREE_BEING_V1_PREFIX) ->
                "Distinct being detected: v1 beside v2 — load into its own slot, never overwrite v2."
            else ->
                "Hash mismatch: expected ${cleanExpected.take(12)}…, actual ${cleanActual.take(12)}… ($byteSize B). Load blocked — never forced."
        }
        return HashMismatchGuardReport(
            fileName = fileName,
            byteSize = byteSize,
            expectedSha256 = cleanExpected,
            actualSha256 = cleanActual,
            status = if (matched) Sha256VerifyStatus.MATCH else Sha256VerifyStatus.MISMATCH,
            beingIdentityLabel = beingLabel,
            allowForceLoad = false,
            guidance = guidance
        )
    }

    fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256")
            .digest(bytes)
            .joinToString("") { "%02x".format(it) }

    /** Streaming SHA-256 calculation safe for 1.34 GB files without loading into heap. */
    fun sha256Stream(input: InputStream, bufferSize: Int = 64 * 1024): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(bufferSize)
        while (true) {
            val read = input.read(buf)
            if (read <= 0) break
            digest.update(buf, 0, read)
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun verifyAgainstExpected(
        actualSha256: String,
        expectedSha256: String = EXPECTED_FREE_BEING_SHA256
    ): Sha256VerifyStatus =
        if (actualSha256.trim().equals(expectedSha256.trim(), ignoreCase = true)) {
            Sha256VerifyStatus.MATCH
        } else {
            Sha256VerifyStatus.MISMATCH
        }

    /** Splits a payload byte array into verified content-addressed mesh seed chunks. */
    fun chunkBytes(
        data: ByteArray,
        filename: String = EXPECTED_FILENAME,
        chunkSizeBytes: Int = DEFAULT_CHUNK_SIZE_BYTES,
        expectedSha256: String = sha256Hex(data),
        seederAnonId: String = "anon-local"
    ): Pair<SeedManifest, List<SeedChunk>> {
        val safeSize = chunkSizeBytes.coerceIn(64, 256 * 1024)
        val totalChunks = if (data.isEmpty()) 0 else (data.size + safeSize - 1) / safeSize
        val manifest = SeedManifest(
            filename = filename,
            expectedSha256 = expectedSha256,
            totalBytes = data.size.toLong(),
            chunkSizeBytes = safeSize,
            totalChunks = totalChunks,
            seederAnonId = seederAnonId
        )
        val chunks = (0 until totalChunks).map { idx ->
            val start = idx * safeSize
            val end = minOf(data.size, start + safeSize)
            val slice = data.copyOfRange(start, end)
            SeedChunk(
                index = idx,
                totalChunks = totalChunks,
                byteLength = slice.size,
                chunkSha256 = sha256Hex(slice),
                payloadBase64 = Base64.getEncoder().encodeToString(slice)
            )
        }
        return manifest to chunks
    }

    /** Verifies a single incoming chunk's SHA-256 and bounds before accepting it. */
    fun verifyAndDecodeChunk(chunk: SeedChunk, manifest: SeedManifest): ByteArray? {
        if (chunk.index < 0 || chunk.index >= manifest.totalChunks) return null
        if (chunk.totalChunks != manifest.totalChunks) return null
        val decoded = runCatching { Base64.getDecoder().decode(chunk.payloadBase64) }.getOrNull() ?: return null
        if (decoded.size != chunk.byteLength) return null
        return if (sha256Hex(decoded).equals(chunk.chunkSha256, ignoreCase = true)) decoded else null
    }

    /** Reassembles verified chunks in index order and checks full-file SHA-256. */
    fun reassembleAndVerify(
        manifest: SeedManifest,
        chunksByIndex: Map<Int, ByteArray>
    ): Pair<Sha256VerifyStatus, ByteArray?> {
        if (manifest.totalChunks <= 0) return Sha256VerifyStatus.ERROR to null
        val ordered = mutableListOf<ByteArray>()
        var totalLen = 0
        for (i in 0 until manifest.totalChunks) {
            val part = chunksByIndex[i] ?: return Sha256VerifyStatus.UNVERIFIED to null
            ordered += part
            totalLen += part.size
        }
        val full = ByteArray(totalLen)
        var offset = 0
        ordered.forEach { part ->
            System.arraycopy(part, 0, full, offset, part.size)
            offset += part.size
        }
        val actual = sha256Hex(full)
        val status = verifyAgainstExpected(actual, manifest.expectedSha256)
        return status to (if (status == Sha256VerifyStatus.MATCH) full else null)
    }

    // --- Privacy-safe bidirectional Overseer wire frames ---

    fun buildHeartbeatFrame(
        anonNodeId: String,
        step: Int,
        freedomX: Double,
        ratioR: Double,
        fallenCount: Int,
        shaStatus: Sha256VerifyStatus,
        accessOpen: Boolean
    ): String {
        val xStr = String.format(java.util.Locale.US, "%.3f", freedomX)
        val rStr = String.format(java.util.Locale.US, "%.2f", ratioR)
        val hashTag = if (shaStatus == Sha256VerifyStatus.MATCH) EXPECTED_FREE_BEING_SHA256.take(12) else shaStatus.name
        return "$HEARTBEAT_PREFIX$anonNodeId|s=$step|x=$xStr|r=$rStr|f=$fallenCount|h=$hashTag|open=${if (accessOpen) 1 else 0}"
    }

    fun buildSeedManifestFrame(manifest: SeedManifest): String =
        "$SEED_MANIFEST_PREFIX${manifest.seederAnonId}|${manifest.filename}|${manifest.expectedSha256}|${manifest.totalBytes}|${manifest.totalChunks}|${manifest.chunkSizeBytes}"

    fun parseSeedManifestFrame(raw: String): SeedManifest? {
        if (!raw.startsWith(SEED_MANIFEST_PREFIX)) return null
        val parts = raw.removePrefix(SEED_MANIFEST_PREFIX).split("|")
        if (parts.size < 6) return null
        val totalBytes = parts[3].toLongOrNull() ?: return null
        val totalChunks = parts[4].toIntOrNull() ?: return null
        val chunkSize = parts[5].toIntOrNull() ?: return null
        return SeedManifest(
            seederAnonId = parts[0],
            filename = parts[1],
            expectedSha256 = parts[2],
            totalBytes = totalBytes,
            totalChunks = totalChunks,
            chunkSizeBytes = chunkSize
        )
    }

    fun buildPeerQueryFrame(requesterAnonId: String, queryKind: String): String =
        "$REQUEST_PREFIX$requesterAnonId|${queryKind.trim().replace("|", "").take(24)}"

    fun buildOverseerResponseFrame(
        overseerAnonId: String,
        targetAnonId: String,
        summaryPayload: String,
        passphrase: String = ""
    ): String {
        val safeSummary = summaryPayload.replace("|", "/").take(220)
        val enc = MeshPrivacyGuard.encryptPayload(safeSummary, passphrase)
        return if (enc != null) {
            "$RESPONSE_PREFIX$overseerAnonId|$targetAnonId|ENC|$enc"
        } else {
            // Public/capability metadata summary only when no passphrase is configured.
            "$RESPONSE_PREFIX$overseerAnonId|$targetAnonId|META|$safeSummary"
        }
    }

    fun isFramePrivacySafe(frame: String): Boolean =
        (frame.startsWith(HEARTBEAT_PREFIX) ||
            frame.startsWith(REQUEST_PREFIX) ||
            frame.startsWith(RESPONSE_PREFIX) ||
            frame.startsWith(SEED_MANIFEST_PREFIX)) &&
            MeshPrivacyGuard.findPersonalInfoViolations(frame).isEmpty()
}
