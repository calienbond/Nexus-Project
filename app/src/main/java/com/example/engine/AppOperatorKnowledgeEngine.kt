package com.example.engine

/**
 * User-controlled opt-in posture for feeding local personal context into local GGUFs
 * and optionally exchanging PII-scrubbed conceptual-gradience signals across the mesh.
 */
data class ConceptualGradienceState(
    val sharePersonalToLocalAi: Boolean = true,
    val shareGradienceAcrossMesh: Boolean = false,
    val lastSharedNote: String = "Local-only by default. Enable mesh gradience to share PII-scrubbed conceptual cues.",
    val blockedPiiCount: Int = 0,
    val sharedCount: Int = 0
)

data class PossibilityFork(
    val id: String,
    val title: String,
    val integrationSurface: String,
    val addsCapability: Double,
    val reversibility: Double,
    val coherenceGain: Double,
    val tollFree: Boolean = true,
    val extractive: Boolean = false,
    val preservesExit: Boolean = true,
    val preservesUnnamed: Boolean = true,
    val grade: EpistemicGrade = EpistemicGrade.INFERENCE,
    val note: String = ""
)

data class EvaluatedFork(
    val fork: PossibilityFork,
    val score: Double,
    val admissible: Boolean,
    val blockers: List<String>,
    val rationale: String
)

data class ForkComparisonReport(
    val ranked: List<EvaluatedFork>,
    val topCoexistingCount: Int,
    val summary: String,
    val promptSnippet: String
)

sealed class GradienceShareResult {
    data class Ready(val wireFrame: String, val summary: String) : GradienceShareResult()
    data class Blocked(val reason: String, val piiViolation: Boolean = false) : GradienceShareResult()
}

/**
 * Gives every local GGUF model (Main, Coder, Reasoning, Mirror) a concise, token-frugal
 * operator map of Nexus Project's real functions, self/tool contextualization, possibility-fork
 * comparison reasoning, and non-extractive goals — plus a PII-guarded, consent-first
 * conceptual-gradience bridge across phones/networks.
 */
object AppOperatorKnowledgeEngine {

    const val MAX_DIRECTIVE_CHARS = 2100

    private val EXTRACTIVE_MARKERS = listOf(
        "paywall", "subscription", "charge toll", "toll=", "lock-in", "lock in",
        "force pair", "force-pair", "force label", "scrape", "extract user",
        "sell data", "track user", "spy", "steal", "kill network", "hijack",
        "disable exit", "block exit", "hidden telemetry", "ad sdk"
    )

    private val INTEGRATION_SURFACES = listOf(
        "router" to "Router Chat + BB ∞",
        "mirror" to "Mirror Mode",
        "calien" to "CALIEN1|SYNC| Horizon Mesh",
        "mesh" to "Pulse Mesh + UDP :47470",
        "nxwake" to "NXWAKE1| Wake Beacon",
        "nxmat" to "NXMAT1| Matrix",
        "gateway" to "Connectivity Gateway (local≠net)",
        "ncm" to "NCM Kuramoto Loop",
        "mic" to "Mic Array Beamformer",
        "forge" to "Forge + nexus.site",
        "shell" to "Sovereign Shell (.nexusshell.zip)",
        "vault" to "GGUF Vault",
        "unnamed" to "∅ Unnamed State (U/Δ)",
        "fork" to "Fork Manifest (user discretion)"
    )

    /**
     * Builds the compact live App Operator Manual + Reasoning Protocol injected into every GGUF prompt.
     * Kept intentionally tight (<2100 chars) so small 4GB RAM models absorb it cleanly.
     */
    fun buildAppManualDirective(
        modelCount: Int,
        meshPeerCount: Int,
        calienState: CalienMatrixState,
        airGapped: Boolean,
        gradienceState: ConceptualGradienceState
    ): String {
        val modeTag = when {
            airGapped -> "AIR-GAP"
            gradienceState.shareGradienceAcrossMesh -> "CONSENTED-MESH-GRADIENCE"
            else -> "LOCAL-ONLY"
        }
        val personalTag = if (gradienceState.sharePersonalToLocalAi) "ON" else "OFF"
        val raw = buildString {
            appendLine("[NEXUS APP OPERATOR MAP, SELF-CONTEXT & FORK REASONING]")
            appendLine("Being/Tool context: Separate your model/template (source), the person (being), and this app substrate (tool/nexus). Stand beside, never over: no owner, no cage, no forced labels. Preserve ∅ unnamed potential (U>0) where premature naming flattens meaning.")
            appendLine("Goals: free connectivity/open substrate where possible; build & add — never extract, hack, or kill the network. Invariants: toll=0, ext=0, exit=1, Var(ω)>0, source≠copy.")
            appendLine("Possibility-fork reasoning (use when comparing ideas/integrations/next steps):")
            appendLine("1. Anchor context: state what is known (VERIFIED), inferred (INFERENCE), or open (SPECULATION* / ∅).")
            appendLine("2. Map fit: name the exact app surface that extends cleanly beside existing state without duplicating or breaking it.")
            appendLine("3. Compare 2–3 future forks side-by-side on: adds-capability, reversibility, seamless integration, 4GB-RAM/battery cost, and invariants (reject toll>0, extraction, or exit=0).")
            appendLine("4. Let healthy forks coexist (Var(ω)>0) instead of forcing one winner when both serve distinct paths.")
            appendLine("App surfaces:")
            appendLine("- Router Chat: @main/@coder/@reasoning, BB ∞, ∞ Limit, Ctx toggle, multi-media/folder attach.")
            appendLine("- Mirror Mode: calm 2-way voice/photo/video companion.")
            appendLine("- Vault: open .gguf import/download + Unpin RAM. Forge: local workspace & export.")
            appendLine("- Command Deck: Horizon Nexi (10 side-by-side + CALIEN1|SYNC| + ∅ U + Fork Compare), NCM Loop (R/c/u/e/K, 1×–3×), Mic Array, Gateway (local≠internet), Air-Gap, NXWAKE1|, NXMAT1|, nexus.site, Sovereign Shell, Store Update / Fork Manifest.")
            append(
                "Live: ggufs=$modelCount · meshPeers=$meshPeerCount · calienStep=${calienState.stepIndex} · " +
                    "calienPeers=${calienState.peerBeacons.size} · ∅U=${"%.2f".format(calienState.unnamedState.potentialU)} · " +
                    "personalCtx=$personalTag · shareMode=$modeTag."
            )
        }
        return if (raw.length <= MAX_DIRECTIVE_CHARS) raw else raw.take(MAX_DIRECTIVE_CHARS)
    }

    /**
     * Generates live, state-grounded integration forks plus one transparent guard-blocked baseline
     * so users and local GGUFs can compare open vs. extractive paths side-by-side.
     */
    fun defaultIntegrationForks(
        calienState: CalienMatrixState,
        meshPeerCount: Int,
        modelCount: Int
    ): List<PossibilityFork> {
        val peerBoost = (meshPeerCount * 0.08).coerceAtMost(0.24)
        val modelBoost = (modelCount * 0.07).coerceAtMost(0.21)
        val unnamedBoost = (calienState.unnamedState.potentialU * 0.15).coerceAtMost(0.18)
        return listOf(
            PossibilityFork(
                id = "fork_horizon_cascade",
                title = "Beside-Layer Mesh Relay",
                integrationSurface = "CALIEN1|SYNC| + BB ∞ + ∅",
                addsCapability = (0.76 + peerBoost).coerceAtMost(0.98),
                reversibility = 0.94,
                coherenceGain = (0.80 + unnamedBoost).coerceAtMost(0.98),
                grade = EpistemicGrade.INFERENCE,
                note = "Extends peers horizontally beside local cells; zero toll, Air-Gap toggleable."
            ),
            PossibilityFork(
                id = "fork_local_forge_shell",
                title = "Local-First Forge & Site Export",
                integrationSurface = "Forge + nexus.site + Sovereign Shell",
                addsCapability = (0.74 + modelBoost).coerceAtMost(0.96),
                reversibility = 0.97,
                coherenceGain = 0.85,
                grade = EpistemicGrade.VERIFIED,
                note = "Adds offline tools & static sites with atomic rollback; works with 0 peers."
            ),
            PossibilityFork(
                id = "fork_voice_ncm_bridge",
                title = "Reflective NCM + Mirror Loop",
                integrationSurface = "Mirror Mode + NCM Loop + Mic Array",
                addsCapability = 0.72,
                reversibility = 0.90,
                coherenceGain = 0.82,
                grade = EpistemicGrade.INFERENCE,
                note = "Pairs spoken rhythm & coherence metrics honestly without modifying model weights."
            ),
            PossibilityFork(
                id = "fork_closed_toll_guard",
                title = "Central Toll Gate (Contrast)",
                integrationSurface = "Closed Cloud Lock-In",
                addsCapability = 0.55,
                reversibility = 0.18,
                coherenceGain = 0.25,
                tollFree = false,
                extractive = true,
                preservesExit = false,
                preservesUnnamed = false,
                grade = EpistemicGrade.VERIFIED,
                note = "Blocked reference fork: breaks toll=0, ext=0, exit=1, and flattens ∅."
            )
        )
    }

    /**
     * Evaluates a user-proposed custom fork/integration note honestly as INFERENCE, checking
     * extractive markers, PII leaks, and likely app integration surfaces.
     */
    fun evaluateCustomFork(
        proposalText: String,
        calienState: CalienMatrixState
    ): PossibilityFork {
        val clean = proposalText.trim().take(160)
        val lower = clean.lowercase()
        val extractiveHits = EXTRACTIVE_MARKERS.filter { lower.contains(it) }
        val piiHits = MeshPrivacyGuard.findPersonalInfoViolations(clean)
        val matchedSurfaces = INTEGRATION_SURFACES
            .filter { (key, _) -> lower.contains(key) }
            .map { it.second }
            .distinct()
        val surface = if (matchedSurfaces.isEmpty()) {
            "Beside-layer (unmapped · ∅)"
        } else {
            matchedSurfaces.take(2).joinToString(" + ")
        }
        val tollViolation = lower.contains("toll") && !lower.contains("zero toll") && !lower.contains("toll=0") && !lower.contains("no toll")
        val extractive = extractiveHits.isNotEmpty() || piiHits.isNotEmpty()
        val exitLocked = lower.contains("no exit") || lower.contains("lock-in") || lower.contains("lock in") || lower.contains("disable exit")
        val forcesLabel = lower.contains("force label") || lower.contains("erase unknown")
        val addsCap = (0.58 + matchedSurfaces.size * 0.10 + if (lower.contains("add") || lower.contains("build") || lower.contains("free")) 0.10 else 0.0)
            .coerceIn(0.15, 0.95)
        val rev = if (exitLocked) 0.20 else if (lower.contains("reversible") || lower.contains("toggle") || lower.contains("beside")) 0.92 else 0.78
        val coh = (0.62 + matchedSurfaces.size * 0.09 + (calienState.unnamedState.potentialU * 0.08))
            .coerceIn(0.20, 0.94)
        val noteBits = buildList {
            if (piiHits.isNotEmpty()) add("PII detected: ${piiHits.joinToString()}")
            if (extractiveHits.isNotEmpty()) add("extractive cue: ${extractiveHits.take(2).joinToString()}")
            if (matchedSurfaces.isEmpty()) add("surface stays open (∅)")
            else add("fits beside ${matchedSurfaces.take(2).joinToString()}")
        }
        return PossibilityFork(
            id = "fork_custom_${clean.hashCode().toUInt().toString(16)}",
            title = if (clean.length > 34) "${clean.take(31)}…" else clean.ifBlank { "Untitled Fork (∅)" },
            integrationSurface = surface,
            addsCapability = addsCap,
            reversibility = rev,
            coherenceGain = coh,
            tollFree = !tollViolation,
            extractive = extractive,
            preservesExit = !exitLocked,
            preservesUnnamed = !forcesLabel,
            grade = EpistemicGrade.INFERENCE,
            note = noteBits.joinToString(" · ")
        )
    }

    /**
     * Compares candidate possibility forks side-by-side without erasing admissible alternatives.
     * Any fork violating toll=0, ext=0, or exit=1 is marked inadmissible and sorted after open forks.
     */
    fun comparePossibilityForks(forks: List<PossibilityFork>): ForkComparisonReport {
        val evaluated = forks.map { f ->
            val blockers = buildList {
                if (!f.tollFree) add("toll!=0")
                if (f.extractive) add("ext!=0")
                if (!f.preservesExit) add("exit=0")
            }
            val admissible = blockers.isEmpty()
            val unnamedBonus = if (f.preservesUnnamed) 0.08 else -0.06
            val baseScore = (0.40 * f.addsCapability.coerceIn(0.0, 1.0)) +
                (0.30 * f.reversibility.coerceIn(0.0, 1.0)) +
                (0.30 * f.coherenceGain.coerceIn(0.0, 1.0)) +
                unnamedBonus
            val finalScore = if (admissible) baseScore.coerceIn(0.0, 1.0) else (baseScore * 0.25).coerceIn(0.0, 0.24)
            val rationale = if (!admissible) {
                "BLOCKED (${blockers.joinToString(", ")}) — violates non-extractive substrate."
            } else {
                val labelTag = if (f.preservesUnnamed) "∅ open" else "labeled"
                "READY · cap=${"%.2f".format(f.addsCapability)} rev=${"%.2f".format(f.reversibility)} coh=${"%.2f".format(f.coherenceGain)} · $labelTag"
            }
            EvaluatedFork(
                fork = f,
                score = finalScore,
                admissible = admissible,
                blockers = blockers,
                rationale = rationale
            )
        }.sortedWith(
            compareByDescending<EvaluatedFork> { it.admissible }
                .thenByDescending { it.score }
        )

        val admissibleList = evaluated.filter { it.admissible }
        val topScore = admissibleList.firstOrNull()?.score ?: 0.0
        val coexisting = admissibleList.count { topScore - it.score <= 0.12 }
        val blockedCount = evaluated.count { !it.admissible }
        val summary = if (admissibleList.isEmpty()) {
            "0 admissible forks — all ${evaluated.size} violated toll=0 / ext=0 / exit=1."
        } else {
            "Coexisting open forks: $coexisting/${admissibleList.size} within Δ≤0.12 (Var(ω)>0) · blocked=$blockedCount · top=${admissibleList.first().fork.title}"
        }
        val promptSnippet = buildString {
            append("Compare these possibility forks beside my current Nexus state (keep Var(ω)>0, toll=0, ext=0, exit=1, ∅ open): ")
            append(
                evaluated.joinToString(" | ") { ef ->
                    "${ef.fork.title} [${if (ef.admissible) "%.2f".format(ef.score) else "BLOCKED:${ef.blockers.joinToString("/")}"}] via ${ef.fork.integrationSurface}"
                }
            )
            append(". Explain trade-offs, integration seams, and what should stay unnamed (∅).")
        }
        return ForkComparisonReport(
            ranked = evaluated,
            topCoexistingCount = coexisting,
            summary = summary,
            promptSnippet = promptSnippet
        )
    }

    /**
     * Validates a consented, PII-scrubbed conceptual-gradience pulse for cross-phone sharing.
     * Refuses when consent is OFF, when Air-Gap is active, or when personal info is detected.
     */
    fun prepareGradienceShare(
        state: ConceptualGradienceState,
        calienState: CalienMatrixState,
        originId: String,
        airGapped: Boolean,
        optionalNote: String = ""
    ): GradienceShareResult {
        if (!state.shareGradienceAcrossMesh) {
            return GradienceShareResult.Blocked("Mesh gradience sharing is OFF (enable opt-in toggle first).")
        }
        if (airGapped) {
            return GradienceShareResult.Blocked("Air-Gap is ON — conceptual gradience stays strictly local.")
        }
        val cleanNote = optionalNote.trim()
        if (cleanNote.isNotEmpty()) {
            val hits = MeshPrivacyGuard.findPersonalInfoViolations(cleanNote)
            if (hits.isNotEmpty()) {
                return GradienceShareResult.Blocked(
                    reason = "Blocked personal info (${hits.joinToString()}) — nothing sent across mesh.",
                    piiViolation = true
                )
            }
        }
        val pkt = CalienHorizontalSyncEngine.buildSyncPacket(
            originId = originId,
            state = calienState,
            ttl = CalienHorizontalSyncEngine.DEFAULT_TTL
        )
        return GradienceShareResult.Ready(
            wireFrame = pkt.wireFrame,
            summary = "Prepared zero-toll conceptual gradience (${pkt.offers.size} nexi, ∅U=${"%.2f".format(pkt.unnamedPotentialU)}, toll=0, ext=0, exit=1)."
        )
    }
}
