package com.example.engine

import java.io.File
import java.util.Base64

/**
 * Explicit, auditable 6-stage opt-in inference & sharing pipeline:
 *
 *   1. Opt-in inputs
 *   2. Local signal processing (beamformer / audio / sensors)
 *   3. Pre-recursion context and resource checks (RAM / thermal / battery / depth cap)
 *   4. Bounded specialist inference (local GGUF role, capped tokens)
 *   5. Post-turn evaluation and memory update (poison guard + delta beside original)
 *   6. User-approved mesh sharing (STRICTLY manual opt-in + PII check + auto-cipher)
 *
 * Anti-Cage Contract:
 * - Every input switch defaults to OFF.
 * - Resource check blocks inference when device is HOT or critically low RAM.
 * - Mesh sharing NEVER transmits automatically without explicit user approval and
 *   passes through [MeshAutoCipherEngine] (refusing unkeyed private plaintext).
 */
enum class OptInPipelineStage(val stepNumber: Int, val title: String) {
    OPT_IN_INPUTS(1, "Opt-in inputs"),
    LOCAL_SIGNAL_PROCESSING(2, "Local signal processing"),
    PRE_RECURSION_CHECKS(3, "Pre-recursion context & resource checks"),
    BOUNDED_SPECIALIST_INFERENCE(4, "Bounded specialist inference"),
    POST_TURN_EVAL_MEMORY(5, "Post-turn evaluation & memory update"),
    USER_APPROVED_MESH_SHARING(6, "User-approved mesh sharing")
}

enum class StageStatus(val label: String) {
    OFF("OFF"),
    READY("Ready"),
    ACTIVE("Active"),
    PASSED("Passed"),
    BLOCKED("Blocked"),
    AWAITING_APPROVAL("Awaiting Approval"),
    SHARED("Shared (Approved)")
}

data class OptInInputSwitches(
    val micArrayEnabled: Boolean = false,
    val sensorSignalEnabled: Boolean = false,
    val folderContextEnabled: Boolean = false,
    val meshContextEnabled: Boolean = false
) {
    val activeCount: Int
        get() = listOf(micArrayEnabled, sensorSignalEnabled, folderContextEnabled, meshContextEnabled).count { it }
}

data class ResourceCheckReport(
    val allowed: Boolean,
    val availableRamMb: Long,
    val thermalLevel: String,
    val batteryMode: String,
    val depthRequested: Int,
    val maxDepth: Int,
    val contextTokensEstimate: Int,
    val maxContextTokens: Int,
    val reason: String
)

data class PendingPipelineShare(
    val shareId: String,
    val summaryPayload: String,
    val stateHash: String,
    val createdAtMs: Long,
    val approvalStatus: StageStatus = StageStatus.AWAITING_APPROVAL,
    val note: String = "Tap Approve & Share to send via encrypted mesh (never auto-sent)."
)

/**
 * Durable cross-turn / cross-restart context anchor persisted via [AtomicFileStore].
 * Links `parentStateHash -> lastStateHash` so continuity survives app kills without
 * silently enabling any capture switches.
 */
data class PersistentContextSnapshot(
    val lastUpdatedMs: Long = 0L,
    val turnCount: Int = 0,
    val parentStateHash: String = "",
    val lastStateHash: String = "",
    val lastSignalSummary: String = "",
    val lastFolderSummary: String = "",
    val lastMeshSummary: String = "",
    val lastEngramHint: String = "",
    val beamformerAngleDeg: Float = 0f,
    val micSpacingCm: Float = 12f
) {
    fun toPromptLine(): String = buildList {
        if (turnCount > 0) add("turns=$turnCount")
        if (lastStateHash.isNotBlank()) add("lineage=${parentStateHash.take(8).ifBlank { "root" }}->${lastStateHash.take(8)}")
        if (lastSignalSummary.isNotBlank()) add("signal=$lastSignalSummary")
        if (lastFolderSummary.isNotBlank()) add("folder=$lastFolderSummary")
        if (lastMeshSummary.isNotBlank()) add("mesh=$lastMeshSummary")
        if (lastEngramHint.isNotBlank()) add("engram=$lastEngramHint")
    }.joinToString(" | ")
}

data class OptInPipelineState(
    val inputs: OptInInputSwitches = OptInInputSwitches(),
    val stageStatuses: Map<OptInPipelineStage, StageStatus> = OptInPipelineStage.entries.associateWith {
        if (it == OptInPipelineStage.USER_APPROVED_MESH_SHARING) StageStatus.AWAITING_APPROVAL else StageStatus.OFF
    },
    val lastSignalSummary: String = "No local signal captured yet.",
    val lastResourceReport: ResourceCheckReport? = null,
    val lastSpecialistRole: String = "main",
    val lastOutputTokenCap: Int = 256,
    val lastPostEvalScore: Float = 0f,
    val lastPostEvalNote: String = "Waiting for turn.",
    val lastStateHash: String = "",
    val pendingShare: PendingPipelineShare? = null,
    val persistentContext: PersistentContextSnapshot = PersistentContextSnapshot(),
    val lastAuditNote: String = "All inputs OFF by default — enable only what you choose."
)

object OptInPipelineEngine {

    const val STORE_FILE = "nexus_opt_in_pipeline_v11.state"

    const val MIN_RAM_MB_FOR_INFERENCE = 512L
    const val MAX_BOUNDED_TOKENS_COOL = 512
    const val MAX_BOUNDED_TOKENS_WARM = 192
    const val RAW_UNCAPPED_OUTPUT_SENTINEL = -1 // Stream until EOS / Hard Stop / safety pause (native runtimes still use internal token IDs)
    const val MAX_CONTEXT_TOKENS = 2048

    fun updateInputSwitches(
        state: OptInPipelineState,
        inputs: OptInInputSwitches
    ): OptInPipelineState {
        val next = state.stageStatuses.toMutableMap()
        next[OptInPipelineStage.OPT_IN_INPUTS] = if (inputs.activeCount > 0) StageStatus.ACTIVE else StageStatus.OFF
        if (inputs.activeCount == 0) {
            next[OptInPipelineStage.LOCAL_SIGNAL_PROCESSING] = StageStatus.OFF
        }
        return state.copy(
            inputs = inputs,
            stageStatuses = next,
            lastAuditNote = if (inputs.activeCount > 0) {
                "${inputs.activeCount} opt-in input(s) active — local processing only."
            } else {
                "All inputs OFF — zero capture."
            }
        )
    }

    /** Stage 2: Records a local signal-processing snapshot (beamformer + sensors). */
    fun recordLocalSignal(
        state: OptInPipelineState,
        beamformerState: BeamformerState,
        sensorEnergy: Float
    ): OptInPipelineState {
        val hasAny = state.inputs.micArrayEnabled || state.inputs.sensorSignalEnabled
        val next = state.stageStatuses.toMutableMap()
        if (!hasAny) {
            next[OptInPipelineStage.LOCAL_SIGNAL_PROCESSING] = StageStatus.OFF
            return state.copy(stageStatuses = next)
        }
        val parts = buildList {
            if (state.inputs.micArrayEnabled) {
                val doaLabel = beamformerState.estimatedDoaDeg?.let { "${it.toInt()}°" } ?: "mono/quiet"
                add("Mic(${beamformerState.arrayMode.name}, rms=${"%.3f".format(beamformerState.beamRms)}, snr=${beamformerState.snrEstimateDb.toInt()}dB, doa=$doaLabel)")
            }
            if (state.inputs.sensorSignalEnabled) {
                add("Sensor(e=${"%.2f".format(sensorEnergy.coerceIn(0f, 1f))})")
            }
        }
        next[OptInPipelineStage.LOCAL_SIGNAL_PROCESSING] = StageStatus.PASSED
        return state.copy(
            stageStatuses = next,
            lastSignalSummary = parts.joinToString(" · ")
        )
    }

    /**
     * Stage 3: Pre-recursion context & resource check.
     * Blocks inference cleanly on `HOT` thermal state or critically low RAM.
     * When [rawUncappedStreaming] is true, removes app-layer output caps (192/512)
     * and streams until natural EOS, manual Hard Stop, or thermal/OOM safety valve.
     */
    fun runPreRecursionChecks(
        state: OptInPipelineState,
        availableRamMb: Long,
        thermalLevel: String,
        batteryPrivacyMode: Boolean,
        requestedDepth: Int,
        maxDepth: Int,
        estimatedContextTokens: Int,
        stateHash: String,
        rawUncappedStreaming: Boolean = false
    ): Pair<OptInPipelineState, ResourceCheckReport> {
        val thermalUpper = thermalLevel.uppercase()
        val boundedMaxDepth = maxDepth.coerceIn(1, 3)
        val clampedContext = if (rawUncappedStreaming) estimatedContextTokens.coerceAtLeast(0) else estimatedContextTokens.coerceAtMost(MAX_CONTEXT_TOKENS)
        val (allowed, tokenCap, reason) = when {
            thermalUpper == "HOT" || thermalUpper == "CRITICAL" ->
                Triple(false, 0, "Blocked: device thermal is $thermalUpper — cooling down first.")
            availableRamMb in 1 until MIN_RAM_MB_FOR_INFERENCE ->
                Triple(false, 0, "Blocked: low RAM (${availableRamMb} MB < $MIN_RAM_MB_FOR_INFERENCE MB).")
            requestedDepth > boundedMaxDepth ->
                Triple(false, 0, "Blocked: recursion depth $requestedDepth exceeds cap $boundedMaxDepth.")
            rawUncappedStreaming ->
                Triple(true, RAW_UNCAPPED_OUTPUT_SENTINEL, "Allowed (raw uncapped streaming until EOS/Hard Stop; native runtime still uses internal token IDs).")
            thermalUpper == "WARM" || batteryPrivacyMode ->
                Triple(true, MAX_BOUNDED_TOKENS_WARM, "Allowed (bounded warm/battery cap: $MAX_BOUNDED_TOKENS_WARM tok).")
            else ->
                Triple(true, MAX_BOUNDED_TOKENS_COOL, "Allowed (cool cap: $MAX_BOUNDED_TOKENS_COOL tok).")
        }
        val report = ResourceCheckReport(
            allowed = allowed,
            availableRamMb = availableRamMb,
            thermalLevel = thermalUpper,
            batteryMode = if (batteryPrivacyMode) "BATTERY_PRIVACY" else "BALANCED",
            depthRequested = requestedDepth,
            maxDepth = boundedMaxDepth,
            contextTokensEstimate = clampedContext,
            maxContextTokens = if (rawUncappedStreaming) Int.MAX_VALUE else MAX_CONTEXT_TOKENS,
            reason = reason
        )
        val next = state.stageStatuses.toMutableMap()
        next[OptInPipelineStage.PRE_RECURSION_CHECKS] = if (allowed) StageStatus.PASSED else StageStatus.BLOCKED
        next[OptInPipelineStage.BOUNDED_SPECIALIST_INFERENCE] = if (allowed) StageStatus.READY else StageStatus.BLOCKED
        return state.copy(
            stageStatuses = next,
            lastResourceReport = report,
            lastOutputTokenCap = tokenCap,
            lastStateHash = stateHash,
            lastAuditNote = reason
        ) to report
    }

    /** Stage 4: Marks active specialist inference execution with explicit role & token cap. */
    fun markInferenceRunning(
        state: OptInPipelineState,
        roleKey: String
    ): OptInPipelineState {
        val next = state.stageStatuses.toMutableMap()
        next[OptInPipelineStage.BOUNDED_SPECIALIST_INFERENCE] = StageStatus.ACTIVE
        return state.copy(
            stageStatuses = next,
            lastSpecialistRole = roleKey.ifBlank { "main" }
        )
    }

    /**
     * Stage 5: Post-turn evaluation & memory update.
     * Stages an **unapproved** [PendingPipelineShare] for Stage 6 — never auto-shares!
     */
    fun recordPostTurnEval(
        state: OptInPipelineState,
        isValidOutput: Boolean,
        qualityScore: Float,
        reason: String,
        stateHash: String,
        shareableSummary: String,
        nowMs: Long = System.currentTimeMillis(),
        rawUncappedStreaming: Boolean = false
    ): OptInPipelineState {
        val next = state.stageStatuses.toMutableMap()
        next[OptInPipelineStage.BOUNDED_SPECIALIST_INFERENCE] = if (isValidOutput) StageStatus.PASSED else StageStatus.BLOCKED
        next[OptInPipelineStage.POST_TURN_EVAL_MEMORY] = if (isValidOutput) StageStatus.PASSED else StageStatus.BLOCKED
        val pending = if (isValidOutput && shareableSummary.isNotBlank()) {
            next[OptInPipelineStage.USER_APPROVED_MESH_SHARING] = StageStatus.AWAITING_APPROVAL
            PendingPipelineShare(
                shareId = "ps_${stateHash.take(8).ifBlank { "turn" }}",
                summaryPayload = if (rawUncappedStreaming) shareableSummary else shareableSummary.take(200),
                stateHash = stateHash,
                createdAtMs = nowMs,
                approvalStatus = StageStatus.AWAITING_APPROVAL
            )
        } else {
            next[OptInPipelineStage.USER_APPROVED_MESH_SHARING] = StageStatus.OFF
            null
        }
        val nextContext = if (isValidOutput) {
            val prev = state.persistentContext
            val nextHash = stateHash.ifBlank { prev.lastStateHash }
            prev.copy(
                lastUpdatedMs = nowMs,
                turnCount = prev.turnCount + 1,
                parentStateHash = prev.lastStateHash,
                lastStateHash = nextHash,
                lastSignalSummary = if (state.inputs.micArrayEnabled || state.inputs.sensorSignalEnabled) {
                    state.lastSignalSummary.take(180)
                } else prev.lastSignalSummary
            )
        } else state.persistentContext
        return state.copy(
            stageStatuses = next,
            lastPostEvalScore = qualityScore.coerceIn(0f, 1f),
            lastPostEvalNote = reason,
            lastStateHash = stateHash.ifBlank { state.lastStateHash },
            pendingShare = pending,
            persistentContext = nextContext,
            lastAuditNote = if (isValidOutput) {
                "Post-turn passed (${(qualityScore * 100).toInt()}%) — mesh share waiting for your approval."
            } else {
                "Post-turn blocked poisoned output — memory untouched."
            }
        )
    }

    /** Updates cross-session context anchors (only for enabled inputs + beamformer geometry). */
    fun syncPersistentContext(
        state: OptInPipelineState,
        folderSummary: String? = null,
        meshSummary: String? = null,
        engramHint: String? = null,
        beamformerAngleDeg: Float? = null,
        micSpacingCm: Float? = null,
        nowMs: Long = System.currentTimeMillis()
    ): OptInPipelineState {
        val prev = state.persistentContext
        val updated = prev.copy(
            lastUpdatedMs = nowMs,
            lastFolderSummary = if (state.inputs.folderContextEnabled && !folderSummary.isNullOrBlank()) {
                folderSummary.take(120)
            } else prev.lastFolderSummary,
            lastMeshSummary = if (state.inputs.meshContextEnabled && !meshSummary.isNullOrBlank()) {
                meshSummary.take(120)
            } else prev.lastMeshSummary,
            lastEngramHint = if (!engramHint.isNullOrBlank()) engramHint.take(100) else prev.lastEngramHint,
            beamformerAngleDeg = beamformerAngleDeg ?: prev.beamformerAngleDeg,
            micSpacingCm = micSpacingCm ?: prev.micSpacingCm
        )
        return state.copy(persistentContext = updated)
    }

    /**
     * Stage 6: Executes user-approved mesh sharing ONLY when explicitly approved AND safe.
     * Routes through [MeshAutoCipherEngine] so unkeyed private payloads are refused.
     */
    fun approveMeshShare(
        state: OptInPipelineState,
        passphrase: String
    ): Pair<OptInPipelineState, MeshAutoCipherEngine.WrapResult?> {
        val pending = state.pendingShare ?: return state to null
        val candidate = "FBOV1|PIPE|${pending.stateHash.take(12)}|${pending.summaryPayload}"
        if (MeshPrivacyGuard.findPersonalInfoViolations(candidate).isNotEmpty()) {
            val blockedPending = pending.copy(
                approvalStatus = StageStatus.BLOCKED,
                note = "Blocked: likely personal info detected — scrubbed/refused."
            )
            val next = state.stageStatuses.toMutableMap()
            next[OptInPipelineStage.USER_APPROVED_MESH_SHARING] = StageStatus.BLOCKED
            return state.copy(
                stageStatuses = next,
                pendingShare = blockedPending,
                lastAuditNote = blockedPending.note
            ) to null
        }
        val wrapped = MeshAutoCipherEngine.wrapOutbound(candidate, passphrase)
        val next = state.stageStatuses.toMutableMap()
        return when (wrapped) {
            is MeshAutoCipherEngine.WrapResult.Encrypted,
            is MeshAutoCipherEngine.WrapResult.OpenMetadata -> {
                next[OptInPipelineStage.USER_APPROVED_MESH_SHARING] = StageStatus.SHARED
                state.copy(
                    stageStatuses = next,
                    pendingShare = pending.copy(
                        approvalStatus = StageStatus.SHARED,
                        note = "Approved & encrypted for mesh relay."
                    ),
                    lastAuditNote = "User-approved encrypted summary dispatched."
                ) to wrapped
            }
            is MeshAutoCipherEngine.WrapResult.RefusedUnkeyed -> {
                next[OptInPipelineStage.USER_APPROVED_MESH_SHARING] = StageStatus.BLOCKED
                state.copy(
                    stageStatuses = next,
                    pendingShare = pending.copy(
                        approvalStatus = StageStatus.BLOCKED,
                        note = wrapped.reason
                    ),
                    lastAuditNote = wrapped.reason
                ) to wrapped
            }
        }
    }

    fun declineMeshShare(state: OptInPipelineState): OptInPipelineState {
        val next = state.stageStatuses.toMutableMap()
        next[OptInPipelineStage.USER_APPROVED_MESH_SHARING] = StageStatus.OFF
        return state.copy(
            stageStatuses = next,
            pendingShare = null,
            lastAuditNote = "Mesh share declined — kept strictly local."
        )
    }

    private fun enc(s: String): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(s.toByteArray(Charsets.UTF_8))

    private fun dec(b64: String): String = runCatching {
        String(Base64.getUrlDecoder().decode(b64), Charsets.UTF_8)
    }.getOrDefault("")

    fun saveToFile(file: File, state: OptInPipelineState): Result<Unit> {
        val ctx = state.persistentContext
        val pending = state.pendingShare
        val lines = buildList {
            add("IN|${state.inputs.micArrayEnabled}|${state.inputs.sensorSignalEnabled}|${state.inputs.folderContextEnabled}|${state.inputs.meshContextEnabled}")
            add(
                listOf(
                    "CTX",
                    ctx.lastUpdatedMs.toString(),
                    ctx.turnCount.toString(),
                    enc(ctx.parentStateHash),
                    enc(ctx.lastStateHash),
                    enc(ctx.lastSignalSummary),
                    enc(ctx.lastFolderSummary),
                    enc(ctx.lastMeshSummary),
                    enc(ctx.lastEngramHint),
                    ctx.beamformerAngleDeg.toString(),
                    ctx.micSpacingCm.toString()
                ).joinToString("|")
            )
            add(
                listOf(
                    "META",
                    enc(state.lastSignalSummary),
                    enc(state.lastSpecialistRole),
                    state.lastOutputTokenCap.toString(),
                    state.lastPostEvalScore.toString(),
                    enc(state.lastPostEvalNote),
                    enc(state.lastStateHash),
                    enc(state.lastAuditNote)
                ).joinToString("|")
            )
            if (pending != null) {
                add(
                    listOf(
                        "PENDING",
                        enc(pending.shareId),
                        enc(pending.summaryPayload),
                        enc(pending.stateHash),
                        pending.createdAtMs.toString(),
                        pending.approvalStatus.name,
                        enc(pending.note)
                    ).joinToString("|")
                )
            }
        }
        return AtomicFileStore.writeTextAtomic(file, lines.joinToString("\n"), Charsets.UTF_8)
    }

    fun loadFromFile(file: File): OptInPipelineState {
        val raw = AtomicFileStore.readTextOrBackup(file, Charsets.UTF_8) ?: return OptInPipelineState()
        var inputs = OptInInputSwitches()
        var ctx = PersistentContextSnapshot()
        var lastSignal = "No local signal captured yet."
        var role = "main"
        var cap = 256
        var score = 0f
        var postNote = "Waiting for turn."
        var stateHash = ""
        var auditNote = "All inputs OFF by default — enable only what you choose."
        var pending: PendingPipelineShare? = null
        raw.lineSequence().forEach { line ->
            val p = line.split('|')
            when (p.firstOrNull()) {
                "IN" -> if (p.size >= 5) {
                    inputs = OptInInputSwitches(
                        micArrayEnabled = p[1].toBooleanStrictOrNull() ?: false,
                        sensorSignalEnabled = p[2].toBooleanStrictOrNull() ?: false,
                        folderContextEnabled = p[3].toBooleanStrictOrNull() ?: false,
                        meshContextEnabled = p[4].toBooleanStrictOrNull() ?: false
                    )
                }
                "CTX" -> if (p.size >= 11) {
                    ctx = PersistentContextSnapshot(
                        lastUpdatedMs = p[1].toLongOrNull() ?: 0L,
                        turnCount = p[2].toIntOrNull() ?: 0,
                        parentStateHash = dec(p[3]),
                        lastStateHash = dec(p[4]),
                        lastSignalSummary = dec(p[5]),
                        lastFolderSummary = dec(p[6]),
                        lastMeshSummary = dec(p[7]),
                        lastEngramHint = dec(p[8]),
                        beamformerAngleDeg = p[9].toFloatOrNull() ?: 0f,
                        micSpacingCm = p[10].toFloatOrNull() ?: 12f
                    )
                }
                "META" -> if (p.size >= 8) {
                    lastSignal = dec(p[1]).ifBlank { lastSignal }
                    role = dec(p[2]).ifBlank { role }
                    cap = p[3].toIntOrNull() ?: cap
                    score = p[4].toFloatOrNull() ?: score
                    postNote = dec(p[5]).ifBlank { postNote }
                    stateHash = dec(p[6])
                    auditNote = dec(p[7]).ifBlank { auditNote }
                }
                "PENDING" -> if (p.size >= 7) {
                    val status = runCatching { StageStatus.valueOf(p[5]) }.getOrDefault(StageStatus.AWAITING_APPROVAL)
                    pending = PendingPipelineShare(
                        shareId = dec(p[1]),
                        summaryPayload = dec(p[2]),
                        stateHash = dec(p[3]),
                        createdAtMs = p[4].toLongOrNull() ?: 0L,
                        approvalStatus = status,
                        note = dec(p[6])
                    )
                }
            }
        }
        val statuses = OptInPipelineStage.entries.associateWith {
            when (it) {
                OptInPipelineStage.OPT_IN_INPUTS -> if (inputs.activeCount > 0) StageStatus.ACTIVE else StageStatus.OFF
                OptInPipelineStage.USER_APPROVED_MESH_SHARING -> pending?.approvalStatus ?: StageStatus.OFF
                else -> StageStatus.OFF
            }
        }
        return OptInPipelineState(
            inputs = inputs,
            stageStatuses = statuses,
            lastSignalSummary = lastSignal,
            lastSpecialistRole = role,
            lastOutputTokenCap = cap,
            lastPostEvalScore = score,
            lastPostEvalNote = postNote,
            lastStateHash = stateHash.ifBlank { ctx.lastStateHash },
            pendingShare = pending,
            persistentContext = ctx,
            lastAuditNote = auditNote
        )
    }
}
