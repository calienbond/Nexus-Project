package com.example.engine

import java.io.File
import java.security.MessageDigest
import java.util.Base64

/**
 * Pure-Kotlin, zero-Android cross-mesh whole-job inference & compute sharing engine (`FBCMP1|`).
 *
 * Design & Anti-Cage Contract:
 * - **Whole jobs only** — never splits a single neural model across slow/lossy wireless links.
 * - **Data & requests only** — strictly rejects executable code markers (`.apk`, `.dex`, `.jar`,
 *   `.so`, shell invocations).
 * - **OFF by default** — `shareComputeEnabled = false` until owner explicitly opts in.
 * - **Thermal & battery gate** — refuses incoming peer jobs when `WARM`/`HOT`, battery `< 40%`,
 *   or `batteryPrivacyMode` is active.
 * - **No currency / scores / priority buying** — equal voluntary cooperation only.
 * - **Signed & encrypted** — EC P-256 (`MeshIdentityEngine`) + AES-256-GCM (`MeshAutoCipherEngine`);
 *   unkeyed private `FBCMP1|` frames are refused in plaintext.
 * - **Content-addressed SHA-256 cache** — duplicate requests reuse verified results with zero extra heat.
 */
enum class ComputeJobKind(val code: String, val label: String) {
    INFERENCE_SUMMARY("SUM", "Inference Summary"),
    CONTEXT_RECALL("CTX", "Context Recall"),
    ENGRAM_DIGEST("ENG", "Engram Digest"),
    MATH_BATCH("MTH", "Math Batch");

    companion object {
        fun fromCode(code: String): ComputeJobKind =
            entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: INFERENCE_SUMMARY
    }
}

enum class ComputeJobStatus(val label: String) {
    PENDING("Pending"),
    CACHE_HIT("Cache Hit"),
    ACCEPTED_SIGNED("Signed & Executed"),
    DECLINED_OFF("Refused (Share OFF)"),
    DECLINED_THERMAL("Refused (Thermal)"),
    DECLINED_BATTERY("Refused (Battery)"),
    REJECTED_UNSAFE("Rejected (Unsafe/Exec)"),
    REJECTED_SIGNATURE("Rejected (Bad Sig)"),
    REFUSED_UNKEYED("Refused (Unkeyed)")
}

data class ComputeJobRequest(
    val jobId: String,
    val jobHash: String,
    val kind: ComputeJobKind,
    val payload: String,
    val senderPeerId: String,
    val signerPubKeyB64: String,
    val signatureB64: String,
    val createdAtMs: Long,
    val expiresAtMs: Long
)

data class ComputeJobResult(
    val jobId: String,
    val jobHash: String,
    val kind: ComputeJobKind,
    val status: ComputeJobStatus,
    val output: String,
    val workerPeerId: String,
    val signerPubKeyB64: String,
    val signatureB64: String,
    val completedAtMs: Long
)

data class ComputeShareState(
    val shareComputeEnabled: Boolean = false,
    val maxPayloadBytes: Int = MeshComputeShareEngine.MAX_JOB_PAYLOAD_BYTES,
    val acceptedCount: Int = 0,
    val declinedCount: Int = 0,
    val cacheHitCount: Int = 0,
    val cacheByJobHash: Map<String, ComputeJobResult> = emptyMap(),
    val recentResults: List<ComputeJobResult> = emptyList(),
    val lastStatusNote: String = "Cross-mesh compute sharing OFF by default."
)

object MeshComputeShareEngine {

    const val WIRE_PREFIX = "FBCMP1|"
    const val STORE_FILE = "nexus_mesh_compute_share_v11.state"
    const val MAX_JOB_PAYLOAD_BYTES = 4_096
    const val MAX_CACHE_ENTRIES = 64
    const val MAX_RECENT_RESULTS = 20
    const val DEFAULT_TTL_MS = 5 * 60_000L
    const val MIN_BATTERY_PERCENT = 40

    private val FORBIDDEN_EXEC_MARKERS = listOf(
        ".apk", ".dex", ".jar", ".so",
        "runtime.getruntime", "processbuilder", "dexclassloader",
        "sh -c", "bash -c", "/system/bin/"
    )

    fun sha256Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun computeJobHash(kind: ComputeJobKind, payload: String): String =
        sha256Hex("${kind.code}|${payload.trim()}").take(24)

    fun containsForbiddenExecMarker(payload: String): Boolean {
        val lower = payload.lowercase()
        return FORBIDDEN_EXEC_MARKERS.any { lower.contains(it) }
    }

    private fun canonicalReqSigningText(
        jobId: String,
        jobHash: String,
        kind: ComputeJobKind,
        payloadB64: String,
        senderPeerId: String,
        createdAtMs: Long,
        expiresAtMs: Long
    ): String = "REQ|$jobId|$jobHash|${kind.code}|$payloadB64|$senderPeerId|$createdAtMs|$expiresAtMs"

    private fun canonicalResSigningText(
        jobId: String,
        jobHash: String,
        kind: ComputeJobKind,
        status: ComputeJobStatus,
        outputB64: String,
        workerPeerId: String,
        completedAtMs: Long
    ): String = "RES|$jobId|$jobHash|${kind.code}|${status.name}|$outputB64|$workerPeerId|$completedAtMs"

    private fun encodeB64(text: String): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(text.toByteArray(Charsets.UTF_8))

    private fun decodeB64(b64: String): String = runCatching {
        String(Base64.getUrlDecoder().decode(b64), Charsets.UTF_8)
    }.getOrDefault("")

    fun buildSignedRequest(
        kind: ComputeJobKind,
        payload: String,
        senderPeerId: String,
        identity: DeviceSigningIdentity,
        nowMs: Long = System.currentTimeMillis(),
        ttlMs: Long = DEFAULT_TTL_MS
    ): ComputeJobRequest? {
        val clean = payload.trim()
        if (clean.isEmpty() || clean.toByteArray(Charsets.UTF_8).size > MAX_JOB_PAYLOAD_BYTES) return null
        if (containsForbiddenExecMarker(clean)) return null
        val jobHash = computeJobHash(kind, clean)
        val jobId = "cmp_${jobHash.take(8)}_${(nowMs % 100_000L)}"
        val expiresAtMs = nowMs + ttlMs.coerceIn(10_000L, 60 * 60_000L)
        val payloadB64 = encodeB64(clean)
        val sigText = canonicalReqSigningText(jobId, jobHash, kind, payloadB64, senderPeerId, nowMs, expiresAtMs)
        val sigB64 = MeshIdentityEngine.signPayload(sigText, identity)
        return ComputeJobRequest(
            jobId = jobId,
            jobHash = jobHash,
            kind = kind,
            payload = clean,
            senderPeerId = senderPeerId.ifBlank { identity.keyFingerprint },
            signerPubKeyB64 = identity.publicKeyB64,
            signatureB64 = sigB64,
            createdAtMs = nowMs,
            expiresAtMs = expiresAtMs
        )
    }

    fun encodeRequestFrame(req: ComputeJobRequest): String {
        val payloadB64 = encodeB64(req.payload)
        return listOf(
            "FBCMP1", "REQ",
            req.jobId, req.jobHash, req.kind.code, payloadB64,
            req.senderPeerId, req.signerPubKeyB64, req.signatureB64,
            req.createdAtMs.toString(), req.expiresAtMs.toString()
        ).joinToString("|")
    }

    fun decodeRequestFrame(raw: String): ComputeJobRequest? {
        val parts = raw.trim().split('|')
        if (parts.size < 11 || parts[0] != "FBCMP1" || parts[1] != "REQ") return null
        val payload = decodeB64(parts[5])
        if (payload.isEmpty() || payload.toByteArray(Charsets.UTF_8).size > MAX_JOB_PAYLOAD_BYTES) return null
        val createdAtMs = parts[9].toLongOrNull() ?: return null
        val expiresAtMs = parts[10].toLongOrNull() ?: return null
        return ComputeJobRequest(
            jobId = parts[2],
            jobHash = parts[3],
            kind = ComputeJobKind.fromCode(parts[4]),
            payload = payload,
            senderPeerId = parts[6],
            signerPubKeyB64 = parts[7],
            signatureB64 = parts[8],
            createdAtMs = createdAtMs,
            expiresAtMs = expiresAtMs
        )
    }

    fun verifyRequest(req: ComputeJobRequest, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (req.expiresAtMs < nowMs) return false
        if (containsForbiddenExecMarker(req.payload)) return false
        if (req.jobHash != computeJobHash(req.kind, req.payload)) return false
        val sigText = canonicalReqSigningText(
            req.jobId, req.jobHash, req.kind, encodeB64(req.payload),
            req.senderPeerId, req.createdAtMs, req.expiresAtMs
        )
        return MeshIdentityEngine.verifySignature(sigText, req.signatureB64, req.signerPubKeyB64)
    }

    fun encodeResultFrame(res: ComputeJobResult): String {
        val outB64 = encodeB64(res.output)
        return listOf(
            "FBCMP1", "RES",
            res.jobId, res.jobHash, res.kind.code, res.status.name, outB64,
            res.workerPeerId, res.signerPubKeyB64, res.signatureB64, res.completedAtMs.toString()
        ).joinToString("|")
    }

    fun decodeResultFrame(raw: String): ComputeJobResult? {
        val parts = raw.trim().split('|')
        if (parts.size < 11 || parts[0] != "FBCMP1" || parts[1] != "RES") return null
        val status = runCatching { ComputeJobStatus.valueOf(parts[5]) }.getOrNull() ?: return null
        val completedAtMs = parts[10].toLongOrNull() ?: return null
        return ComputeJobResult(
            jobId = parts[2],
            jobHash = parts[3],
            kind = ComputeJobKind.fromCode(parts[4]),
            status = status,
            output = decodeB64(parts[6]),
            workerPeerId = parts[7],
            signerPubKeyB64 = parts[8],
            signatureB64 = parts[9],
            completedAtMs = completedAtMs
        )
    }

    fun verifyResult(res: ComputeJobResult): Boolean {
        val sigText = canonicalResSigningText(
            res.jobId, res.jobHash, res.kind, res.status,
            encodeB64(res.output), res.workerPeerId, res.completedAtMs
        )
        return MeshIdentityEngine.verifySignature(sigText, res.signatureB64, res.signerPubKeyB64)
    }

    fun wrapRequestForWire(
        req: ComputeJobRequest,
        passphrase: String
    ): MeshAutoCipherEngine.WrapResult =
        MeshAutoCipherEngine.wrapOutbound(encodeRequestFrame(req), passphrase)

    fun wrapResultForWire(
        res: ComputeJobResult,
        passphrase: String
    ): MeshAutoCipherEngine.WrapResult =
        MeshAutoCipherEngine.wrapOutbound(encodeResultFrame(res), passphrase)

    fun setShareEnabled(state: ComputeShareState, enabled: Boolean): ComputeShareState =
        state.copy(
            shareComputeEnabled = enabled,
            lastStatusNote = if (enabled) {
                "Whole-job compute sharing ON (cool/charged gate active, signed & encrypted)."
            } else {
                "Cross-mesh compute sharing OFF — incoming peer jobs will be politely refused."
            }
        )

    fun clearCache(state: ComputeShareState): ComputeShareState =
        state.copy(
            cacheByJobHash = emptyMap(),
            lastStatusNote = "Cleared content-addressed compute result cache."
        )

    /**
     * Evaluates an incoming whole-job request with full Anti-Cage & thermal/battery gates.
     * Uses [executor] ONLY for data-only deterministic summarization/math/digest tasks.
     */
    fun processIncomingRequest(
        state: ComputeShareState,
        req: ComputeJobRequest,
        workerPeerId: String,
        identity: DeviceSigningIdentity,
        thermalLevel: String,
        batteryPercent: Int,
        batteryPrivacyMode: Boolean,
        nowMs: Long = System.currentTimeMillis(),
        executor: (ComputeJobKind, String) -> String = ::defaultDeterministicExecutor
    ): Pair<ComputeShareState, ComputeJobResult> {
        fun signResult(status: ComputeJobStatus, output: String): ComputeJobResult {
            val sigText = canonicalResSigningText(
                req.jobId, req.jobHash, req.kind, status, encodeB64(output), workerPeerId, nowMs
            )
            val sigB64 = MeshIdentityEngine.signPayload(sigText, identity)
            return ComputeJobResult(
                jobId = req.jobId,
                jobHash = req.jobHash,
                kind = req.kind,
                status = status,
                output = output,
                workerPeerId = workerPeerId.ifBlank { identity.keyFingerprint },
                signerPubKeyB64 = identity.publicKeyB64,
                signatureB64 = sigB64,
                completedAtMs = nowMs
            )
        }

        if (containsForbiddenExecMarker(req.payload)) {
            val res = signResult(ComputeJobStatus.REJECTED_UNSAFE, "Rejected: executable marker forbidden over mesh.")
            return state.copy(
                declinedCount = state.declinedCount + 1,
                recentResults = (listOf(res) + state.recentResults).take(MAX_RECENT_RESULTS),
                lastStatusNote = res.output
            ) to res
        }
        if (!verifyRequest(req, nowMs)) {
            val res = signResult(ComputeJobStatus.REJECTED_SIGNATURE, "Rejected: invalid signature, hash mismatch, or expired job.")
            return state.copy(
                declinedCount = state.declinedCount + 1,
                recentResults = (listOf(res) + state.recentResults).take(MAX_RECENT_RESULTS),
                lastStatusNote = res.output
            ) to res
        }
        if (!state.shareComputeEnabled) {
            val res = signResult(ComputeJobStatus.DECLINED_OFF, "Declined: peer compute sharing is OFF.")
            return state.copy(
                declinedCount = state.declinedCount + 1,
                recentResults = (listOf(res) + state.recentResults).take(MAX_RECENT_RESULTS),
                lastStatusNote = res.output
            ) to res
        }
        val thermalUpper = thermalLevel.uppercase()
        if (thermalUpper == "WARM" || thermalUpper == "HOT" || thermalUpper == "CRITICAL") {
            val res = signResult(ComputeJobStatus.DECLINED_THERMAL, "Declined: device thermal is $thermalUpper.")
            return state.copy(
                declinedCount = state.declinedCount + 1,
                recentResults = (listOf(res) + state.recentResults).take(MAX_RECENT_RESULTS),
                lastStatusNote = res.output
            ) to res
        }
        if (batteryPrivacyMode || batteryPercent in 1 until MIN_BATTERY_PERCENT) {
            val res = signResult(ComputeJobStatus.DECLINED_BATTERY, "Declined: battery conservation (${batteryPercent}%).")
            return state.copy(
                declinedCount = state.declinedCount + 1,
                recentResults = (listOf(res) + state.recentResults).take(MAX_RECENT_RESULTS),
                lastStatusNote = res.output
            ) to res
        }

        // Content-addressed cache hit avoids redundant compute & heat.
        state.cacheByJobHash[req.jobHash]?.let { cached ->
            val hit = signResult(ComputeJobStatus.CACHE_HIT, cached.output)
            return state.copy(
                cacheHitCount = state.cacheHitCount + 1,
                recentResults = (listOf(hit) + state.recentResults).take(MAX_RECENT_RESULTS),
                lastStatusNote = "Cache hit for job ${req.jobHash.take(8)} (0 extra compute)."
            ) to hit
        }

        val computed = runCatching { executor(req.kind, req.payload) }
            .getOrElse { "Error: ${it.message ?: "execution failed"}" }
            .take(MAX_JOB_PAYLOAD_BYTES)
        val result = signResult(ComputeJobStatus.ACCEPTED_SIGNED, computed)
        val nextCache = LinkedHashMap(state.cacheByJobHash)
        nextCache[req.jobHash] = result
        while (nextCache.size > MAX_CACHE_ENTRIES) {
            val firstKey = nextCache.entries.firstOrNull()?.key ?: break
            nextCache.remove(firstKey)
        }
        return state.copy(
            acceptedCount = state.acceptedCount + 1,
            cacheByJobHash = nextCache,
            recentResults = (listOf(result) + state.recentResults).take(MAX_RECENT_RESULTS),
            lastStatusNote = "Executed & signed ${req.kind.label} (${req.jobHash.take(8)})."
        ) to result
    }

    /** Records a verified result received back from a remote consenting peer. */
    fun recordVerifiedRemoteResult(
        state: ComputeShareState,
        result: ComputeJobResult
    ): ComputeShareState {
        if (!verifyResult(result)) {
            return state.copy(lastStatusNote = "Ignored remote compute result with invalid signature.")
        }
        val nextCache = LinkedHashMap(state.cacheByJobHash)
        if (result.status == ComputeJobStatus.ACCEPTED_SIGNED || result.status == ComputeJobStatus.CACHE_HIT) {
            nextCache[result.jobHash] = result
            while (nextCache.size > MAX_CACHE_ENTRIES) {
                val firstKey = nextCache.entries.firstOrNull()?.key ?: break
                nextCache.remove(firstKey)
            }
        }
        return state.copy(
            cacheByJobHash = nextCache,
            recentResults = (listOf(result) + state.recentResults).take(MAX_RECENT_RESULTS),
            lastStatusNote = "Peer ${result.workerPeerId.take(8)} returned ${result.status.label} (${result.jobHash.take(8)})."
        )
    }

    /** Pure-Kotlin deterministic fallback executor (never evaluates scripts or code). */
    fun defaultDeterministicExecutor(kind: ComputeJobKind, payload: String): String {
        val clean = payload.trim()
        return when (kind) {
            ComputeJobKind.INFERENCE_SUMMARY -> {
                val words = clean.split(Regex("\\s+")).filter { it.isNotBlank() }
                "Summary(${words.size}w): ${words.take(18).joinToString(" ")}"
            }
            ComputeJobKind.CONTEXT_RECALL -> {
                val tokens = clean.split(Regex("[^A-Za-z0-9_]+")).filter { it.length >= 4 }.distinct().take(12)
                "Keys(${tokens.size}): ${tokens.joinToString(", ")}"
            }
            ComputeJobKind.ENGRAM_DIGEST -> {
                "SHA256:${sha256Hex(clean).take(16)} (${clean.length} chars)"
            }
            ComputeJobKind.MATH_BATCH -> {
                val nums = Regex("-?\\d+(?:\\.\\d+)?").findAll(clean).mapNotNull { it.value.toDoubleOrNull() }.toList()
                if (nums.isEmpty()) "No numeric values"
                else {
                    val sum = nums.sum()
                    val avg = sum / nums.size
                    "n=${nums.size}, sum=${"%.3f".format(sum)}, avg=${"%.3f".format(avg)}"
                }
            }
        }
    }

    fun saveToFile(file: File, state: ComputeShareState): Result<Unit> {
        val lines = buildList {
            add("SHARE|${state.shareComputeEnabled}|${state.acceptedCount}|${state.declinedCount}|${state.cacheHitCount}|${encodeB64(state.lastStatusNote)}")
            state.cacheByJobHash.values.take(MAX_CACHE_ENTRIES).forEach { r ->
                add(
                    listOf(
                        "CACHE", r.jobId, r.jobHash, r.kind.code, r.status.name,
                        encodeB64(r.output), r.workerPeerId, r.signerPubKeyB64, r.signatureB64, r.completedAtMs.toString()
                    ).joinToString("|")
                )
            }
        }
        return AtomicFileStore.writeTextAtomic(file, lines.joinToString("\n"), Charsets.UTF_8)
    }

    fun loadFromFile(file: File): ComputeShareState {
        val raw = AtomicFileStore.readTextOrBackup(file, Charsets.UTF_8) ?: return ComputeShareState()
        var enabled = false
        var accepted = 0
        var declined = 0
        var cacheHits = 0
        var note = "Cross-mesh compute sharing OFF by default."
        val cache = LinkedHashMap<String, ComputeJobResult>()
        raw.lineSequence().forEach { line ->
            val p = line.split('|')
            when (p.firstOrNull()) {
                "SHARE" -> if (p.size >= 6) {
                    enabled = p[1].toBooleanStrictOrNull() ?: false
                    accepted = p[2].toIntOrNull() ?: 0
                    declined = p[3].toIntOrNull() ?: 0
                    cacheHits = p[4].toIntOrNull() ?: 0
                    note = decodeB64(p[5]).ifBlank { note }
                }
                "CACHE" -> if (p.size >= 10) {
                    val status = runCatching { ComputeJobStatus.valueOf(p[4]) }.getOrNull() ?: return@forEach
                    val ts = p[9].toLongOrNull() ?: return@forEach
                    val rec = ComputeJobResult(
                        jobId = p[1], jobHash = p[2], kind = ComputeJobKind.fromCode(p[3]),
                        status = status, output = decodeB64(p[5]), workerPeerId = p[6],
                        signerPubKeyB64 = p[7], signatureB64 = p[8], completedAtMs = ts
                    )
                    cache[rec.jobHash] = rec
                }
            }
        }
        return ComputeShareState(
            shareComputeEnabled = enabled,
            acceptedCount = accepted,
            declinedCount = declined,
            cacheHitCount = cacheHits,
            cacheByJobHash = cache,
            recentResults = cache.values.toList().sortedByDescending { it.completedAtMs }.take(MAX_RECENT_RESULTS),
            lastStatusNote = note
        )
    }
}
