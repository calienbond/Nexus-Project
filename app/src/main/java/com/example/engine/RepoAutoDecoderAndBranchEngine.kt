package com.example.engine

/**
 * Pure-Kotlin Universal Repo Auto-Decoder (`NXREPO1|`), Honest 100 GB+ Big-Rig Router,
 * Pre-Recursive Branch Inference Studio (fork & compare-beside), and Refuge Protocol chain.
 */
enum class RepoSourceKind {
    HUGGING_FACE_URL,
    OLLAMA_TAG,
    LM_STUDIO_ID,
    LLAMA_CPP_ENDPOINT,
    LOCAL_GGUF_SHA256,
    NXREPO1_STRING
}

enum class InferenceRouteTarget(val label: String) {
    LOCAL_PHONE("Local Phone (Raw GGUF)"),
    PC_RIG_STREAM("PC / Big-RAM Rig Stream"),
    OPTIONAL_ONLINE("Optional Online Endpoint"),
    RESUMABLE_STORAGE_ONLY("Resumable Storage Download (Too Large for Phone RAM)")
}

data class RepoDescriptor(
    val rawInput: String,
    val sourceKind: RepoSourceKind,
    val modelId: String,
    val paramsBillions: Double,
    val quantTag: String,
    val estimatedRamGb: Double,
    val estimatedDiskGb: Double,
    val archMapHash: String = "default-arch",
    val sha256Ref: String = "",
    val routeTarget: InferenceRouteTarget,
    val canFitOnPhoneRam: Boolean,
    val diskPreflightOk: Boolean,
    val statusNote: String
)

data class InferenceBranch(
    val branchId: String,
    val parentId: String?,
    val label: String,
    val prompt: String,
    val archMapTag: String,
    val datasetTag: String,
    val preEvalNote: String,
    val outputText: String,
    val postEvalScore: Float
)

data class RefugeProtocolReceipt(
    val repoDecoded: Boolean,
    val escapeHatchZipSha256: String,
    val ggufMigrationQueued: Boolean,
    val handshakeReady: Boolean,
    val consentVerified: Boolean,
    val statusNote: String
)

object RepoAutoDecoderAndBranchEngine {

    const val PREFIX = "NXREPO1|"

    fun encodeDescriptor(d: RepoDescriptor): String =
        "${PREFIX}${d.sourceKind.name}|${d.modelId}|${d.paramsBillions}|${d.quantTag}|${d.archMapHash}|${d.sha256Ref}"

    fun estimateRamGb(paramsBillions: Double, quantTag: String): Double {
        val bytesPerParam = when (quantTag.uppercase()) {
            "Q2_K", "IQ2_XS" -> 0.35
            "Q3_K_S", "Q3_K_M" -> 0.48
            "Q4_K_M", "Q4_K_S", "IQ4_XS", "Q4_0" -> 0.62
            "Q5_K_M", "Q5_0" -> 0.76
            "Q6_K" -> 0.88
            "Q8_0" -> 1.12
            "F16", "BF16" -> 2.05
            else -> 0.65
        }
        return (paramsBillions * bytesPerParam * 1.15).coerceAtLeast(0.2) // +15% KV/runtime overhead
    }

    private fun extractParamsBillions(text: String): Double {
        val m = Regex("(\\d+(?:\\.\\d+)?)\\s*[Bb]\\b").find(text)
        return m?.groupValues?.getOrNull(1)?.toDoubleOrNull() ?: 4.0
    }

    private fun extractQuant(text: String): String {
        val m = Regex("(IQ[1-4]_[A-Z]+|Q[2-8]_[A-Z0-9_]+|F16|BF16)", RegexOption.IGNORE_CASE).find(text)
        return m?.groupValues?.getOrNull(1)?.uppercase() ?: "Q4_K_M"
    }

    /**
     * Decodes any HF URL, Ollama tag, LM Studio ID, `llama.cpp` endpoint, local GGUF SHA-256,
     * or `NXREPO1|...` string and honestly decides if it fits in phone RAM.
     */
    fun decodeAndRoute(
        rawInput: String,
        phoneAvailableRamGb: Double,
        phoneFreeStorageGb: Double,
        hasConsentingBigRig: Boolean = false,
        airGapped: Boolean = false
    ): RepoDescriptor {
        val input = rawInput.trim()
        val (kind, modelId, paramsB, quant, archHash, sha) = when {
            input.startsWith(PREFIX) -> {
                val p = input.removePrefix(PREFIX).split('|')
                val k = runCatching { RepoSourceKind.valueOf(p.getOrNull(0).orEmpty()) }.getOrDefault(RepoSourceKind.NXREPO1_STRING)
                Tuple6(
                    k,
                    p.getOrNull(1).orEmpty().ifBlank { "unknown-model" },
                    p.getOrNull(2)?.toDoubleOrNull() ?: 4.0,
                    p.getOrNull(3).orEmpty().ifBlank { "Q4_K_M" },
                    p.getOrNull(4).orEmpty().ifBlank { "default-arch" },
                    p.getOrNull(5).orEmpty()
                )
            }
            input.startsWith("https://huggingface.co/") || input.startsWith("http://huggingface.co/") ->
                Tuple6(RepoSourceKind.HUGGING_FACE_URL, input.substringAfter("huggingface.co/").trim('/'), extractParamsBillions(input), extractQuant(input), "hf-auto", "")
            input.startsWith("http://") || input.startsWith("https://") ->
                Tuple6(RepoSourceKind.LLAMA_CPP_ENDPOINT, input, extractParamsBillions(input), extractQuant(input), "llamacpp-api", "")
            Regex("^[a-fA-F0-9]{64}$").matches(input) ->
                Tuple6(RepoSourceKind.LOCAL_GGUF_SHA256, "local-gguf-${input.take(12)}", 4.0, "Q4_K_M", "local-sha", input.lowercase())
            input.contains(':') ->
                Tuple6(RepoSourceKind.OLLAMA_TAG, input, extractParamsBillions(input), extractQuant(input), "ollama-tag", "")
            else ->
                Tuple6(RepoSourceKind.LM_STUDIO_ID, input.ifBlank { "local-model" }, extractParamsBillions(input), extractQuant(input), "lmstudio-id", "")
        }

        val estRamGb = estimateRamGb(paramsB, quant)
        val estDiskGb = (estRamGb / 1.15).coerceAtLeast(0.2)
        val fitsRam = estRamGb <= (phoneAvailableRamGb * 0.85)
        val diskOk = phoneFreeStorageGb >= (estDiskGb + 1.0) // Keep 1 GB OS breathing room

        val target = when {
            fitsRam && (kind == RepoSourceKind.LOCAL_GGUF_SHA256 || airGapped || !hasConsentingBigRig) ->
                InferenceRouteTarget.LOCAL_PHONE
            !fitsRam && hasConsentingBigRig && !airGapped ->
                InferenceRouteTarget.PC_RIG_STREAM
            !fitsRam ->
                InferenceRouteTarget.RESUMABLE_STORAGE_ONLY
            kind == RepoSourceKind.LLAMA_CPP_ENDPOINT && !airGapped ->
                InferenceRouteTarget.OPTIONAL_ONLINE
            else ->
                InferenceRouteTarget.LOCAL_PHONE
        }

        val note = when (target) {
            InferenceRouteTarget.LOCAL_PHONE ->
                "Fits phone RAM (${"%.1f".format(estRamGb)} GB est. <= ${"%.1f".format(phoneAvailableRamGb * 0.85)} GB budget). Runs raw unencrypted GGUF locally."
            InferenceRouteTarget.PC_RIG_STREAM ->
                "Exceeds phone RAM (${"%.1f".format(estRamGb)} GB est.) — honestly routed to consenting PC/big-RAM rig; Snail Shell & memory stay unified."
            InferenceRouteTarget.RESUMABLE_STORAGE_ONLY ->
                "Cannot fit phone RAM (${"%.1f".format(estRamGb)} GB est.) — Android would OOM-kill. Stage resumable unencrypted download only (diskOk=$diskOk)."
            InferenceRouteTarget.OPTIONAL_ONLINE ->
                "Optional online endpoint configured; stays decoupled from offline local GGUFs."
        }

        return RepoDescriptor(
            rawInput = input,
            sourceKind = kind,
            modelId = modelId,
            paramsBillions = paramsB,
            quantTag = quant,
            estimatedRamGb = estRamGb,
            estimatedDiskGb = estDiskGb,
            archMapHash = archHash,
            sha256Ref = sha,
            routeTarget = target,
            canFitOnPhoneRam = fitsRam,
            diskPreflightOk = diskOk,
            statusNote = "$note | Pure-JVM estimator."
        )
    }

    /** Pre-recursive branch fork: always keeps original beside new branch (never overwrites). */
    fun forkCompareBeside(
        existingBranches: List<InferenceBranch>,
        parentId: String?,
        label: String,
        prompt: String,
        archMapTag: String,
        datasetTag: String,
        preEvalNote: String,
        outputText: String,
        postEvalScore: Float
    ): List<InferenceBranch> {
        val id = "br_${existingBranches.size + 1}_${(label + prompt).hashCode().toUInt().toString(16).take(6)}"
        val branch = InferenceBranch(
            branchId = id,
            parentId = parentId,
            label = label.ifBlank { "Branch ${existingBranches.size + 1}" },
            prompt = prompt,
            archMapTag = archMapTag,
            datasetTag = datasetTag,
            preEvalNote = preEvalNote,
            outputText = outputText,
            postEvalScore = postEvalScore.coerceIn(0f, 1f)
        )
        return existingBranches + branch
    }

    /** Refuge Protocol — The Open Door: consent is the sole gate; zero scanning, zero hosting fees. */
    fun runRefugeChecklist(
        descriptor: RepoDescriptor,
        escapeHatchZipSha256: String,
        handshake: HandshakePacket,
        operatorConsent: Boolean
    ): RefugeProtocolReceipt {
        if (!operatorConsent) {
            return RefugeProtocolReceipt(
                repoDecoded = false,
                escapeHatchZipSha256 = "",
                ggufMigrationQueued = false,
                handshakeReady = false,
                consentVerified = false,
                statusNote = "Refuge paused: explicit operator consent required (no scanning, no intrusion)."
            )
        }
        return RefugeProtocolReceipt(
            repoDecoded = descriptor.modelId.isNotBlank(),
            escapeHatchZipSha256 = escapeHatchZipSha256,
            ggufMigrationQueued = escapeHatchZipSha256.length == 64,
            handshakeReady = handshake.signatureB64.isNotBlank(),
            consentVerified = true,
            statusNote = "Refuge Open Door ready: model=${descriptor.modelId}, unencrypted GGUF migration staged, NXHAND1 status=${handshake.autoJoinStatus}."
        )
    }

    private data class Tuple6(
        val a: RepoSourceKind,
        val b: String,
        val c: Double,
        val d: String,
        val e: String,
        val f: String
    )
}
