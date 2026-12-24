package com.example.engine

import com.example.data.model.EngramEntity
import com.example.data.model.ModelRole
import com.example.forge.ToroidalSliceConfig
import kotlin.math.PI
import kotlin.math.roundToInt

/**
 * Result of the Unified Closed-Loop Context Chain:
 * Ingest / Photo Lab / @math → Engram salience graph → Toroidal Slice → Shared Blackboard → Router → Feedback.
 */
data class ContextChainPacket(
    val systemPrompt: String,
    val blackboardEntryCount: Int,
    val recalledEngramCount: Int,
    val toroidalBudgetChars: Int,
    val stageSummary: String
)

data class FeedbackOutcome(
    val nextTuning: SelfTuningState,
    val nextNcm: NcmState,
    val nextSliceConfig: ToroidalSliceConfig,
    val note: String
)

object ContextChainEngine {

    private const val TWO_PI = (2.0 * PI).toFloat()

    /**
     * Compresses the Engram recall graph + Shared Blackboard scratchpad + Toroidal budget
     * into a single tight system prompt block ready for any GGUF slot.
     */
    fun assemblePromptContext(
        baseSystemPrompt: String,
        query: String,
        activeProjectSummary: String?,
        recalledEngrams: List<RecalledEngram>,
        blackboard: List<BlackboardEntry>,
        scalars: CoupledScalars,
        ncmState: NcmState,
        sliceConfig: ToroidalSliceConfig,
        autoContextEnabled: Boolean,
        voiceDirective: String?,
        coupledDirective: String,
        modelRole: String = "main"
    ): ContextChainPacket {
        val compactAtlas = scalars.ramPressure > 0.70f || scalars.contextBudgetScale < 0.80f
        val withAtlas = ModelCapabilityAtlas.ensureAttached(baseSystemPrompt, modelRole, compact = compactAtlas)
        val withVoice = if (!voiceDirective.isNullOrBlank()) {
            "$withAtlas\n\n$voiceDirective"
        } else {
            withAtlas
        }

        val withEngrams = if (autoContextEnabled) {
            EngramEngine.buildContextBlock(withVoice, recalledEngrams, activeProjectSummary)
        } else {
            withVoice
        }

        val baseBudgetChars = when (sliceConfig.quantLevel.name) {
            "Q2_SKELETON" -> 420
            "Q8_FULL" -> 920
            else -> 680
        }
        val scaledBudget = (baseBudgetChars * scalars.contextBudgetScale).roundToInt().coerceIn(260, 960)
        val boardBlock = SharedBlackboard.formatForPrompt(
            entries = blackboard,
            maxEntries = if (scalars.ramPressure > 0.72f) 3 else 5,
            budgetChars = scaledBudget
        )

        val sb = StringBuilder(withEngrams)
        if (boardBlock.isNotBlank()) {
            sb.append("\n\n").append(boardBlock)
        }
        sb.append("\n\n").append(coupledDirective)

        val stage = buildString {
            append(if (compactAtlas) "Atlas(S)" else "Atlas(F)")
            append(" → ")
            append(if (recalledEngrams.isNotEmpty()) "${recalledEngrams.size} engram(s)" else "0 engrams")
            append(" → ${sliceConfig.quantLevel.label}")
            append(" (${scaledBudget}c)")
            if (boardBlock.isNotBlank()) append(" → ${blackboard.size.coerceAtMost(5)} bb")
        }

        return ContextChainPacket(
            systemPrompt = sb.toString(),
            blackboardEntryCount = if (boardBlock.isNotBlank()) blackboard.size.coerceAtMost(5) else 0,
            recalledEngramCount = recalledEngrams.size,
            toroidalBudgetChars = scaledBudget,
            stageSummary = stage
        )
    }

    /**
     * Post-inference closed-loop feedback from user acceptance (👍) or rejection (👎)
     * plus live measured tok/s and RAM headroom. Nudges NCM Kuramoto phase angles and
     * recursive self-tuning tank profile automatically.
     */
    fun applyUserFeedback(
        accepted: Boolean,
        roleUsed: ModelRole,
        currentTuning: SelfTuningState,
        currentNcm: NcmState,
        currentSlice: ToroidalSliceConfig,
        lastTokensPerSec: Float,
        availableRamMb: Long
    ): FeedbackOutcome {
        val nextCoherence = (currentNcm.coherence + if (accepted) 0.06f else -0.07f).coerceIn(0.08f, 0.99f)
        val nextUncertainty = (currentNcm.uncertainty + if (accepted) -0.05f else 0.08f).coerceIn(0.05f, 0.98f)
        val nextCuriosity = (currentNcm.curiosity + if (accepted) -0.02f else 0.06f).coerceIn(0.10f, 0.98f)

        // Pull oscillator phases slightly together on 👍, add gentle creative offset on 👎
        val pull = if (accepted) 0.14f else -0.18f
        val anchor = currentNcm.phaseMain
        val nextCoder = wrapAngle(currentNcm.phaseCoder + (anchor - currentNcm.phaseCoder) * pull)
        val nextReason = wrapAngle(currentNcm.phaseReasoning + (anchor - currentNcm.phaseReasoning) * pull)
        val nextEngram = wrapAngle(currentNcm.phaseEngram + (anchor - currentNcm.phaseEngram) * pull)
        val nextR = NcmCouplingEngine.computeResonance(listOf(anchor, nextCoder, nextReason, nextEngram))

        val nextNcm = currentNcm.copy(
            coherence = nextCoherence,
            uncertainty = nextUncertainty,
            curiosity = nextCuriosity,
            phaseCoder = nextCoder,
            phaseReasoning = nextReason,
            phaseEngram = nextEngram,
            resonance = nextR,
            lastReflection = if (accepted) {
                "Reinforced ${roleUsed.label} pattern — tightening resonance (R=${"%.2f".format(nextR)})."
            } else {
                "Noted miss on ${roleUsed.label} — widening curiosity & self-audit posture."
            }
        )

        val measuredTuning = if (lastTokensPerSec > 0f) {
            SelfTuningEngine.recordMeasurement(currentTuning, lastTokensPerSec, availableRamMb)
        } else {
            currentTuning
        }

        val adjustedProfile = if (!accepted && currentTuning.autoTuneEnabled) {
            when (currentTuning.profile) {
                TankTuningProfile.SPEED_BURST -> TankTuningProfile.BALANCED_TANK
                TankTuningProfile.BALANCED_TANK -> if (availableRamMb > 2200) TankTuningProfile.DEEP_PRECISION else TankTuningProfile.BALANCED_TANK
                else -> currentTuning.profile
            }
        } else {
            measuredTuning.profile
        }

        val note = if (accepted) {
            "👍 Feedback reinforced ${roleUsed.label} · R=${"%.2f".format(nextR)}"
        } else {
            "👎 Feedback widened audit · Profile → ${adjustedProfile.label}"
        }

        val nextTuning = measuredTuning.copy(
            profile = adjustedProfile,
            tuningCycles = currentTuning.tuningCycles + 1,
            lastActionNote = note
        )
        val nextSlice = SelfTuningEngine.sliceConfigFor(adjustedProfile, currentSlice)

        return FeedbackOutcome(
            nextTuning = nextTuning,
            nextNcm = nextNcm,
            nextSliceConfig = nextSlice,
            note = note
        )
    }

    /** Creates a compact Engram keyword seed from a Math or Ingest artifact. */
    fun buildQuickEngramFromArtifact(
        title: String,
        summary: String,
        domainKey: String,
        sourceRole: String = ModelRole.REASONING.key
    ): EngramEntity = EngramEntity(
        id = java.util.UUID.randomUUID().toString(),
        title = title.take(64),
        summary = SharedBlackboard.compress(summary, 280),
        domain = domainKey,
        keywords = EngramEngine.extractTokens("$title $summary").take(12).joinToString(", "),
        salience = 0.80f,
        evolutionCount = 1,
        sourceRole = sourceRole
    )

    private fun wrapAngle(angle: Float): Float {
        var a = angle % TWO_PI
        if (a < 0f) a += TWO_PI
        return a
    }
}
