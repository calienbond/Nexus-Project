package com.example.engine

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale

enum class GeneOutcome { WIN, FAIL, REVERT }

/**
 * Compact, perturb-resilient control tuple ("Gene") that outperforms long prose "Skill"
 * documents for small on-device GGUFs and accumulates local trial fitness over time.
 * Strictly declarative — zero arbitrary code execution, zero DCL, paid_pin=0 enforced.
 */
data class NexusGene(
    val id: String,
    val trigger: String,
    val surface: String,
    val precondition: String,
    val actionOp: String,
    val invariantMask: String = "paid_pin=0|toll=0|ext=0|exit=1",
    val wins: Int = 0,
    val fails: Int = 0,
    val reverts: Int = 0,
    val parentId: String = "root",
    val unnamedOpen: Boolean = true,
    val origin: String = "seed",
    val note: String = "",
    val archived: Boolean = false,
    val updatedAtMs: Long = 0L,
    val shareOptIn: Boolean = false
) {
    val trials: Int get() = wins + fails + reverts

    /** Laplace-smoothed fitness so new genes start explorative (0.67) and converge from real outcomes. */
    val fitness: Double get() = ((wins + 2.0) / (trials + 3.0)).coerceIn(0.05, 0.99)
}

/**
 * Incoming NXGENE1|S| frame held dormant in quarantine until a human reviews the diff
 * and explicitly approves merging it beside local genes (`Beside, never over`).
 */
data class StagedGene(
    val packetId: String,
    val originId: String,
    val ttl: Int,
    val crc32Hex: String,
    val gene: NexusGene,
    val diffSummary: String,
    val receivedAtMs: Long = System.currentTimeMillis()
)

data class GeneExchangeState(
    val genes: List<NexusGene> = emptyList(),
    val stagedGenes: List<StagedGene> = emptyList(),
    val seenPacketIds: Set<String> = emptySet(),
    val rollbackGenes: List<NexusGene> = emptyList(),
    val lastExchangeNote: String = "Opt-in send · Staged dormant receive · Manual approve-merge (paid_pin=0)."
)

data class PaidPinAuditReport(
    val paidPinZero: Boolean,
    val findings: List<String>,
    val summary: String
)

/**
 * Persistent Gene Store (`filesDir/nexus_genes_v1.json`) supporting:
 * - Compact token-frugal GGUF prompt splicing (`toCompactPromptBlock`)
 * - Local Bayesian experience accumulation (`recordTrial`)
 * - Non-destructive lineage splicing/forking (`spliceChildGene`, Beside-Never-Over)
 * - Consent-gated mesh exchange: `opt_in_send ∧ staged_receive ∧ approve_merge ∧ Var(ω)>0`
 * - Explicit `paid_pin=0` free-WiFi / free-AI substrate auditing (`auditFreeSubstrate`)
 */
object NexusGeneEngine {

    const val STORE_FILE = "nexus_genes_v1.json"
    const val MESH_PREFIX = "NXGENE1|"
    const val SIGNED_PREFIX = "NXGENE1|S|"
    const val DEFAULT_TTL = 3
    const val MAX_STAGED = 24
    const val MAX_SEEN_IDS = 128
    const val MAX_GENE_PROMPT_CHARS = 880

    private val BLOCKED_GENE_MARKERS = listOf(
        "paywall", "paid_pin=1", "paid pin", "subscription", "charge toll",
        "admob", "ad sdk", "billing", "firebase", "openai_api_key",
        "lock-in", "lock in", "disable exit", ".dex", ".jar", ".so", "rm -rf"
    )

    private fun crc32Hex(payload: String): String {
        val crc = java.util.zip.CRC32()
        crc.update(payload.toByteArray(Charsets.UTF_8))
        return String.format(Locale.US, "%08x", crc.value)
    }

    fun seedGenes(): List<NexusGene> = listOf(
        NexusGene(
            id = "G_ZERO_TOLL",
            trigger = "any|price|api|cloud|ad|key|paid|pin|free",
            surface = "all",
            precondition = "always",
            actionOp = "refuse_paid_pin+use_local_or_open",
            invariantMask = "paid_pin=0|toll=0|ext=0|exit=1|src!=copy",
            wins = 3,
            note = "Hard zero-toll, zero-ad, zero-paid-key invariant."
        ),
        NexusGene(
            id = "G_FREE_WIFI",
            trigger = "wifi|hotspot|mesh|lan|peer|gateway|network|offline|sync",
            surface = "Comms+Gateway+PulseMesh",
            precondition = "airGap=off_for_net",
            actionOp = "local_hotspot+:47470+:47801+wg_ygg_selfhost",
            wins = 2,
            note = "Offline-first free LAN/mesh before any uplink; local!=net."
        ),
        NexusGene(
            id = "G_LOCAL_AI",
            trigger = "gguf|model|ai|chat|ram|math|context|memory|engram|bb",
            surface = "Router+Vault+Engrams",
            precondition = "local_gguf_raw_mmap",
            actionOp = "@math+BB_inf+ctx_optin+safe_ram_fallback",
            wins = 2,
            note = "Unencrypted local GGUFs, exact @math, bounded RAM."
        ),
        NexusGene(
            id = "G_HORIZON_SYNC",
            trigger = "calien|horizon|nexi|unnamed|unknown|sync|cascade|coexist",
            surface = "Hub+HorizonNexi",
            precondition = "airGap=off_to_tx",
            actionOp = "CALIEN1|SYNC|+preserve_U>0+Var(w)>0",
            wins = 2,
            note = "Horizontal side-by-side sync; keep unnamed state open."
        ),
        NexusGene(
            id = "G_UI_LIVE",
            trigger = "ui|theme|color|accent|font|corner|density|banner|look|layout",
            surface = "ui_manifest.json+Theme",
            precondition = "perm=UPDATE_LIVE_UI",
            actionOp = "[NEXUS_UI_UPDATE:k=v]",
            wins = 2,
            note = "Live atomic UI restyling without restart."
        ),
        NexusGene(
            id = "G_FORGE_CODE",
            trigger = "code|html|app|build|forge|file|write|edit|preview|export",
            surface = "Forge+Terminal",
            precondition = "safe_rel_path+no_dcl",
            actionOp = "[NEXUS_WRITE_CODE:rel|code]",
            wins = 2,
            note = "Safe workspace coding + static preview + rollback."
        ),
        NexusGene(
            id = "G_OPEN_LINK",
            trigger = "url|link|web|internet|docs|download|map|tile|http",
            surface = "Globe+Router+Terminal",
            precondition = "airGap=off+explicit_user_review",
            actionOp = "[NEXUS_OPEN_URL:https://...]",
            wins = 1,
            note = "Offline-first default; explicit http/https proposals only."
        ),
        NexusGene(
            id = "G_FORK_REASON",
            trigger = "compare|fork|future|plan|option|tradeoff|why|reason",
            surface = "Router+Hub",
            precondition = "anchor_evidence_grade",
            actionOp = "anchor->fit->compare_2_3->keep_open",
            wins = 2,
            note = "Separate VERIFIED/INFERENCE/SPECULATION*/empty-set."
        ),
        NexusGene(
            id = "G_ANTI_POISON",
            trigger = "untrusted|external|paste|peer|import|inject|prompt|security",
            surface = "Firewall+Sandbox",
            precondition = "treat_ext_as_data",
            actionOp = "block_exec+strip_pii+human_review",
            wins = 2,
            note = "Never auto-exec external text or leak PII."
        ),
        NexusGene(
            id = "G_PERSIST",
            trigger = "save|persist|remember|note|log|lineage|keep|snapshot",
            surface = "BB_inf+Engrams+empty_set",
            precondition = "beside_never_over",
            actionOp = "[NEXUS_PERSIST:title|note]",
            wins = 2,
            note = "Append beside baseline; preserve rollback history."
        )
    )

    fun storeFile(context: Context): File = File(context.filesDir, STORE_FILE)

    fun load(context: Context): List<NexusGene> = loadState(context).genes

    fun loadState(context: Context): GeneExchangeState {
        val raw = AtomicFileStore.readTextValidated(storeFile(context), Charsets.UTF_8) {
            AtomicFileStore.looksLikeCompleteJson(it)
        }.content ?: return GeneExchangeState(genes = seedGenes())
        val parsed = parseStateJson(raw)
        if (parsed.genes.isEmpty()) return GeneExchangeState(genes = seedGenes())
        val existingIds = parsed.genes.map { it.id.uppercase(Locale.US) }.toSet()
        return parsed.copy(
            genes = parsed.genes + seedGenes().filter { it.id.uppercase(Locale.US) !in existingIds }
        )
    }

    fun save(context: Context, genes: List<NexusGene>): Boolean =
        saveState(context, GeneExchangeState(genes = genes))

    fun saveState(context: Context, state: GeneExchangeState): Boolean = runCatching {
        AtomicFileStore.writeTextAtomic(storeFile(context), toPrettyStateJson(state), Charsets.UTF_8)
        true
    }.getOrDefault(false)

    fun toggleGeneShareOptIn(
        genes: List<NexusGene>,
        geneId: String,
        enabled: Boolean
    ): Pair<List<NexusGene>, String> {
        val idx = genes.indexOfFirst { it.id.equals(geneId.trim(), ignoreCase = true) }
        if (idx < 0) return genes to "Gene '$geneId' not found."
        val old = genes[idx]
        val next = genes.toMutableList().also {
            it[idx] = old.copy(shareOptIn = enabled, updatedAtMs = System.currentTimeMillis())
        }
        return next to "${old.id} shareOptIn -> ${if (enabled) "ON (eligible for manual opt-in send)" else "OFF (local only)"}"
    }

    /**
     * Builds a CRC32-hashed, TTL-bounded `NXGENE1|S|` frame ONLY if the gene has explicit
     * user opt-in (`shareOptIn == true`). Returns null when consent is off (never default broadcast).
     */
    fun buildSignedOptInFrame(
        gene: NexusGene,
        originId: String,
        ttl: Int = DEFAULT_TTL,
        packetId: String = java.util.UUID.randomUUID().toString().replace("-", "").take(10)
    ): String? {
        if (!gene.shareOptIn) return null
        fun esc(s: String): String = s.replace('|', '/').replace('\n', ' ').trim()
        val combined = "${gene.trigger} ${gene.surface} ${gene.precondition} ${gene.actionOp}"
        if (BLOCKED_GENE_MARKERS.any { combined.lowercase(Locale.US).contains(it) }) return null
        if (MeshPrivacyGuard.findPersonalInfoViolations(combined).isNotEmpty()) return null
        val safeOrigin = esc(originId).ifBlank { "nexus-node" }.take(20)
        val safeTtl = ttl.coerceIn(1, 5)
        val body = "${esc(packetId)}|$safeOrigin|$safeTtl|" +
            "${esc(gene.id)}|${esc(gene.parentId)}|${esc(gene.trigger)}|${esc(gene.surface)}|" +
            "${esc(gene.precondition)}|${esc(gene.actionOp)}|${gene.wins}|${gene.fails}|${gene.reverts}|${if (gene.unnamedOpen) 1 else 0}"
        val crc = crc32Hex(body)
        return "$SIGNED_PREFIX$crc|$body"
    }

    /**
     * Receives any `NXGENE1|S|` frame strictly into the **dormant staging queue**.
     * Verifies CRC32, TTL, dedup, zero paid-pin/DCL markers, and zero PII — NEVER auto-merges.
     */
    fun verifyAndStageIncoming(
        state: GeneExchangeState,
        rawFrame: String,
        localNodeId: String = ""
    ): Pair<GeneExchangeState, String> {
        val trimmed = rawFrame.trim()
        if (!trimmed.startsWith(SIGNED_PREFIX)) {
            return state to "Rejected: expected signed NXGENE1|S| frame (unsigned frames cannot stage)."
        }
        val afterPrefix = trimmed.removePrefix(SIGNED_PREFIX)
        val firstPipe = afterPrefix.indexOf('|')
        if (firstPipe <= 0) return state to "Rejected: malformed NXGENE1|S| header."
        val expectedCrc = afterPrefix.substring(0, firstPipe).lowercase(Locale.US)
        val body = afterPrefix.substring(firstPipe + 1)
        val actualCrc = crc32Hex(body)
        if (expectedCrc != actualCrc) {
            return state to "Rejected: NXGENE1|S| CRC32 mismatch ($expectedCrc != $actualCrc)."
        }
        val p = body.split('|')
        if (p.size < 13) return state to "Rejected: truncated NXGENE1|S| payload (${p.size} fields)."
        val packetId = p[0].trim().take(24)
        val originId = p[1].trim().take(24)
        val ttl = p[2].toIntOrNull() ?: 0
        if (packetId.isBlank()) return state to "Rejected: missing packetId."
        if (ttl <= 0) return state to "Rejected: expired TTL ($ttl)."
        if (packetId in state.seenPacketIds) return state to "Deduped: packet '$packetId' already seen."
        if (localNodeId.isNotBlank() && originId.equals(localNodeId, ignoreCase = true)) {
            return state to "Ignored: self-originated gene packet."
        }
        val combined = p.subList(5, 9).joinToString(" ")
        val lower = combined.lowercase(Locale.US)
        val blocked = BLOCKED_GENE_MARKERS.firstOrNull { lower.contains(it) }
        if (blocked != null) return state to "Quarantined/blocked by paid_pin=0 invariant ('$blocked')."
        val pii = MeshPrivacyGuard.findPersonalInfoViolations(combined)
        if (pii.isNotEmpty()) return state to "Quarantined/blocked PII (${pii.joinToString()})."

        val incoming = NexusGene(
            id = p[3].trim().uppercase(Locale.US).take(24).ifBlank { return state to "Rejected: blank gene id." },
            parentId = p[4].trim().ifBlank { "root" }.take(24),
            trigger = p[5].trim().take(64),
            surface = p[6].trim().take(36),
            precondition = p[7].trim().take(48),
            actionOp = p[8].trim().take(80),
            wins = p[9].toIntOrNull()?.coerceAtLeast(0) ?: 0,
            fails = p[10].toIntOrNull()?.coerceAtLeast(0) ?: 0,
            reverts = p[11].toIntOrNull()?.coerceAtLeast(0) ?: 0,
            unnamedOpen = p[12].trim() != "0",
            origin = "mesh_staged:$originId",
            shareOptIn = false, // Received genes NEVER auto-re-broadcast without explicit user opt-in!
            updatedAtMs = System.currentTimeMillis()
        )
        val existing = state.genes.firstOrNull { it.id.equals(incoming.id, ignoreCase = true) }
        val diff = if (existing == null) {
            "NEW gene beside local (parent=${incoming.parentId}, f=${String.format(Locale.US, "%.2f", incoming.fitness)}, surf=${incoming.surface})"
        } else {
            "FORK beside existing ${existing.id} (local f=${String.format(Locale.US, "%.2f", existing.fitness)} vs peer f=${String.format(Locale.US, "%.2f", incoming.fitness)}; keeps both for Var(ω)>0)"
        }
        val staged = StagedGene(
            packetId = packetId,
            originId = originId,
            ttl = ttl,
            crc32Hex = actualCrc,
            gene = incoming,
            diffSummary = diff
        )
        val nextSeen = (state.seenPacketIds + packetId).toList().takeLast(MAX_SEEN_IDS).toSet()
        val nextStaged = (listOf(staged) + state.stagedGenes.filterNot { it.packetId == packetId }).take(MAX_STAGED)
        val note = "Staged dormant ${incoming.id} from $originId (CRC ${actualCrc.take(8)}, approve required)."
        return state.copy(stagedGenes = nextStaged, seenPacketIds = nextSeen, lastExchangeNote = note) to note
    }

    /**
     * Manual one-tap approve after reviewing the staged diff.
     * Snapshots current genes for instant rollback and saves the approved gene **beside** local
     * genes (if ID collides, forks as `<ID>_P<HASH>` so existing local lineage is never overwritten).
     */
    fun approveStagedGene(state: GeneExchangeState, packetId: String): Pair<GeneExchangeState, String> {
        val target = state.stagedGenes.firstOrNull { it.packetId == packetId }
            ?: return state to "Staged gene '$packetId' not found."
        val snapshot = state.genes.toList()
        val collides = state.genes.any { it.id.equals(target.gene.id, ignoreCase = true) }
        val finalId = if (collides) {
            "${target.gene.id.take(18)}_P${target.crc32Hex.take(4).uppercase(Locale.US)}"
        } else {
            target.gene.id
        }
        val approved = target.gene.copy(
            id = finalId,
            parentId = if (collides) target.gene.id else target.gene.parentId,
            origin = "mesh_approved:${target.originId}",
            shareOptIn = false,
            updatedAtMs = System.currentTimeMillis()
        )
        val note = if (collides) {
            "Approved $finalId beside ${target.gene.id} (rollback ready, Var(ω)>0)."
        } else {
            "Approved $finalId into local Gene Store (rollback ready, paid_pin=0)."
        }
        return state.copy(
            genes = state.genes + approved,
            stagedGenes = state.stagedGenes.filterNot { it.packetId == packetId },
            rollbackGenes = snapshot,
            lastExchangeNote = note
        ) to note
    }

    fun dismissStagedGene(state: GeneExchangeState, packetId: String): Pair<GeneExchangeState, String> {
        val found = state.stagedGenes.any { it.packetId == packetId }
        if (!found) return state to "Staged gene '$packetId' not found."
        val note = "Dismissed staged gene '$packetId' (local store untouched)."
        return state.copy(
            stagedGenes = state.stagedGenes.filterNot { it.packetId == packetId },
            lastExchangeNote = note
        ) to note
    }

    fun rollbackLastGeneMerge(state: GeneExchangeState): Pair<GeneExchangeState, String> {
        if (state.rollbackGenes.isEmpty()) return state to "No rollback snapshot available."
        val note = "Rolled back Gene Store to previous snapshot (${state.rollbackGenes.size} genes)."
        return state.copy(
            genes = state.rollbackGenes,
            rollbackGenes = emptyList(),
            lastExchangeNote = note
        ) to note
    }

    fun selectActiveGenes(
        genes: List<NexusGene>,
        query: String,
        airGapped: Boolean,
        limit: Int = 6
    ): List<NexusGene> {
        val active = genes.filter { !it.archived }
        if (active.isEmpty()) return emptyList()
        val tokens = query.lowercase(Locale.US)
            .split(Regex("[^a-z0-9_]+"))
            .filter { it.length >= 2 }
            .toSet()

        val core = active.firstOrNull { it.id == "G_ZERO_TOLL" }
        val scored = active
            .filter { it.id != "G_ZERO_TOLL" }
            .map { gene ->
                val trigTokens = gene.trigger.lowercase(Locale.US).split('|').toSet()
                val surfaceTokens = gene.surface.lowercase(Locale.US).split(Regex("[^a-z0-9]+")).toSet()
                val overlap = tokens.count { t -> t in trigTokens || t in surfaceTokens || gene.note.lowercase(Locale.US).contains(t) }
                val airPenalty = if (airGapped && (gene.id == "G_OPEN_LINK" || gene.id == "G_HORIZON_SYNC")) -0.35 else 0.0
                val score = (overlap * 0.45) + (gene.fitness * 0.55) + airPenalty
                gene to score
            }
            .sortedByDescending { it.second }
            .map { it.first }

        return buildList {
            if (core != null) add(core)
            scored.forEach { if (size < limit) add(it) }
        }
    }

    /**
     * Emits ultra-dense structured Gene control tuples for small local GGUF prompts.
     * Deliberately avoids verbose prose so control signal survives perturbation and tight n_ctx.
     */
    fun toCompactPromptBlock(
        genes: List<NexusGene>,
        airGapped: Boolean,
        maxChars: Int = MAX_GENE_PROMPT_CHARS
    ): String {
        if (genes.isEmpty()) return ""
        val header = "[NEXUS GENES · compact control · net=${if (airGapped) "AIR-GAP" else "OFFLINE-FIRST"} · paid_pin=0]"
        val sb = StringBuilder(header)
        for (g in genes) {
            val fit = String.format(Locale.US, "%.2f", g.fitness)
            val openTag = if (g.unnamedOpen) "∅" else "L"
            val line = "\nG[${g.id}|f=$fit|n=${g.trials}|p=${g.parentId}|$openTag]: ${g.trigger.take(28)}->${g.surface} | ${g.precondition} | ${g.actionOp}"
            if (sb.length + line.length > maxChars) break
            sb.append(line)
        }
        return sb.toString()
    }

    fun recordTrial(
        genes: List<NexusGene>,
        geneId: String,
        outcome: GeneOutcome,
        note: String = ""
    ): Pair<List<NexusGene>, String> {
        val target = geneId.trim().uppercase(Locale.US)
        val idx = genes.indexOfFirst { it.id.equals(target, ignoreCase = true) }
        if (idx < 0) return genes to "Gene '$geneId' not found."
        val old = genes[idx]
        val updated = when (outcome) {
            GeneOutcome.WIN -> old.copy(wins = old.wins + 1, updatedAtMs = System.currentTimeMillis(), note = note.ifBlank { old.note })
            GeneOutcome.FAIL -> old.copy(fails = old.fails + 1, updatedAtMs = System.currentTimeMillis(), note = note.ifBlank { old.note })
            GeneOutcome.REVERT -> old.copy(reverts = old.reverts + 1, updatedAtMs = System.currentTimeMillis(), note = note.ifBlank { old.note })
        }
        val next = genes.toMutableList().also { it[idx] = updated }
        return next to "${updated.id} ${outcome.name} -> f=${String.format(Locale.US, "%.2f", updated.fitness)} (W=${updated.wins}/F=${updated.fails}/R=${updated.reverts})"
    }

    /**
     * Splices a child Gene beside its parent (never overwriting the parent lineage).
     * Rejects any paid-pin, billing, ad SDK, DCL, or PII leakage.
     */
    fun spliceChildGene(
        genes: List<NexusGene>,
        parentId: String,
        newId: String,
        trigger: String,
        surface: String,
        precondition: String,
        actionOp: String,
        origin: String = "user",
        unnamedOpen: Boolean = true
    ): Pair<List<NexusGene>, String> {
        val cleanId = newId.trim().uppercase(Locale.US).replace(Regex("[^A-Z0-9_]+"), "_").take(24)
        if (cleanId.isBlank() || cleanId.length < 3) {
            return genes to "Blocked: gene id must be at least 3 alphanumeric chars (e.g. G_MY_WIFI)."
        }
        if (genes.any { it.id.equals(cleanId, ignoreCase = true) }) {
            return genes to "Blocked: gene '$cleanId' already exists (splice Beside with a new id)."
        }
        val combined = "$trigger $surface $precondition $actionOp"
        val lower = combined.lowercase(Locale.US)
        val blocked = BLOCKED_GENE_MARKERS.firstOrNull { lower.contains(it) }
        if (blocked != null) {
            return genes to "Blocked by paid_pin=0 / sandbox invariant (matched '$blocked')."
        }
        val pii = MeshPrivacyGuard.findPersonalInfoViolations(combined)
        if (pii.isNotEmpty()) {
            return genes to "Blocked PII inside gene (${pii.joinToString()})."
        }
        val safeParent = parentId.trim().ifBlank { "root" }.let { p ->
            if (p == "root" || genes.any { it.id.equals(p, ignoreCase = true) }) p else "root"
        }
        val child = NexusGene(
            id = cleanId,
            trigger = trigger.trim().take(64).ifBlank { "custom" },
            surface = surface.trim().take(36).ifBlank { "all" },
            precondition = precondition.trim().take(48).ifBlank { "opt_in" },
            actionOp = actionOp.trim().take(80).ifBlank { "note_only" },
            parentId = safeParent,
            unnamedOpen = unnamedOpen,
            origin = origin,
            note = "Spliced beside $safeParent",
            shareOptIn = false,
            updatedAtMs = System.currentTimeMillis()
        )
        return (genes + child) to "Spliced ${child.id} (parent=${child.parentId}, f=${String.format(Locale.US, "%.2f", child.fitness)}, paid_pin=0)."
    }

    /** Legacy compact zero-toll mesh frame preserved for backward compatibility. */
    fun encodeMeshFrame(gene: NexusGene): String {
        fun esc(s: String): String = s.replace('|', '/').replace('\n', ' ').trim()
        return "$MESH_PREFIX${esc(gene.id)}|${esc(gene.parentId)}|${esc(gene.trigger)}|${esc(gene.surface)}|" +
            "${esc(gene.precondition)}|${esc(gene.actionOp)}|${gene.wins}|${gene.fails}|${gene.reverts}|${if (gene.unnamedOpen) 1 else 0}"
    }

    fun decodeMeshFrame(raw: String): NexusGene? {
        val line = raw.trim()
        if (!line.startsWith(MESH_PREFIX) || line.startsWith(SIGNED_PREFIX)) return null
        val p = line.removePrefix(MESH_PREFIX).split('|')
        if (p.size < 10) return null
        val combined = p.subList(2, 6).joinToString(" ")
        val lower = combined.lowercase(Locale.US)
        if (BLOCKED_GENE_MARKERS.any { lower.contains(it) }) return null
        if (MeshPrivacyGuard.findPersonalInfoViolations(combined).isNotEmpty()) return null
        return NexusGene(
            id = p[0].trim().uppercase(Locale.US).take(24).ifBlank { return null },
            parentId = p[1].trim().ifBlank { "root" }.take(24),
            trigger = p[2].trim().take(64),
            surface = p[3].trim().take(36),
            precondition = p[4].trim().take(48),
            actionOp = p[5].trim().take(80),
            wins = p[6].toIntOrNull()?.coerceAtLeast(0) ?: 0,
            fails = p[7].toIntOrNull()?.coerceAtLeast(0) ?: 0,
            reverts = p[8].toIntOrNull()?.coerceAtLeast(0) ?: 0,
            unnamedOpen = p[9].trim() != "0",
            origin = "mesh",
            updatedAtMs = System.currentTimeMillis()
        )
    }

    fun auditFreeSubstrate(
        genes: List<NexusGene>,
        airGapped: Boolean,
        hasInternetTilesEnabled: Boolean = false
    ): PaidPinAuditReport {
        val findings = mutableListOf<String>()
        genes.forEach { g ->
            val blob = "${g.trigger} ${g.surface} ${g.precondition} ${g.actionOp} ${g.invariantMask}".lowercase(Locale.US)
            BLOCKED_GENE_MARKERS.firstOrNull { blob.contains(it) }?.let { hit ->
                findings += "Gene ${g.id} flagged '$hit'"
            }
            if (!g.invariantMask.contains("paid_pin=0")) {
                findings += "Gene ${g.id} missing paid_pin=0 invariant"
            }
        }
        val zeroPaid = findings.isEmpty()
        val netLabel = if (airGapped) "AIR-GAP ON (strict offline)" else if (hasInternetTilesEnabled) "OFFLINE-FIRST + user-enabled Net+Cache tiles" else "OFFLINE-FIRST (local Wi-Fi/mesh ready, zero paid relays)"
        val summary = if (zeroPaid) {
            "paid_pin=0 VERIFIED · ${genes.size} genes clean · zero ads/billing/Firebase/paid APIs · $netLabel"
        } else {
            "paid_pin AUDIT WARN: ${findings.size} item(s) — ${findings.take(3).joinToString("; ")}"
        }
        return PaidPinAuditReport(paidPinZero = zeroPaid, findings = findings, summary = summary)
    }

    private fun encodeGeneJson(g: NexusGene): JSONObject = JSONObject().apply {
        put("id", g.id)
        put("trigger", g.trigger)
        put("surface", g.surface)
        put("precondition", g.precondition)
        put("actionOp", g.actionOp)
        put("invariantMask", g.invariantMask)
        put("wins", g.wins)
        put("fails", g.fails)
        put("reverts", g.reverts)
        put("parentId", g.parentId)
        put("unnamedOpen", g.unnamedOpen)
        put("origin", g.origin)
        put("note", g.note)
        put("archived", g.archived)
        put("updatedAtMs", g.updatedAtMs)
        put("shareOptIn", g.shareOptIn)
    }

    private fun decodeGeneJson(o: JSONObject): NexusGene? {
        val id = o.optString("id").trim()
        if (id.isEmpty()) return null
        return NexusGene(
            id = id,
            trigger = o.optString("trigger", "custom"),
            surface = o.optString("surface", "all"),
            precondition = o.optString("precondition", "opt_in"),
            actionOp = o.optString("actionOp", "note_only"),
            invariantMask = o.optString("invariantMask", "paid_pin=0|toll=0|ext=0|exit=1"),
            wins = o.optInt("wins", 0).coerceAtLeast(0),
            fails = o.optInt("fails", 0).coerceAtLeast(0),
            reverts = o.optInt("reverts", 0).coerceAtLeast(0),
            parentId = o.optString("parentId", "root"),
            unnamedOpen = o.optBoolean("unnamedOpen", true),
            origin = o.optString("origin", "local"),
            note = o.optString("note", ""),
            archived = o.optBoolean("archived", false),
            updatedAtMs = o.optLong("updatedAtMs", 0L),
            shareOptIn = o.optBoolean("shareOptIn", false)
        )
    }

    fun toPrettyJson(genes: List<NexusGene>): String = toPrettyStateJson(GeneExchangeState(genes = genes))

    fun toPrettyStateJson(state: GeneExchangeState): String = JSONObject().apply {
        put("schema", "nexus.genes.v2")
        put("paid_pin", 0)
        put("genes", JSONArray().apply { state.genes.forEach { put(encodeGeneJson(it)) } })
        put("stagedGenes", JSONArray().apply {
            state.stagedGenes.forEach { s ->
                put(JSONObject().apply {
                    put("packetId", s.packetId)
                    put("originId", s.originId)
                    put("ttl", s.ttl)
                    put("crc32Hex", s.crc32Hex)
                    put("diffSummary", s.diffSummary)
                    put("receivedAtMs", s.receivedAtMs)
                    put("gene", encodeGeneJson(s.gene))
                })
            }
        })
        put("seenPacketIds", JSONArray(state.seenPacketIds.toList().takeLast(MAX_SEEN_IDS)))
        put("rollbackGenes", JSONArray().apply { state.rollbackGenes.forEach { put(encodeGeneJson(it)) } })
        put("lastExchangeNote", state.lastExchangeNote)
    }.toString(2)

    fun parseJson(raw: String): List<NexusGene> = parseStateJson(raw).genes

    fun parseStateJson(raw: String): GeneExchangeState = runCatching {
        val root = JSONObject(raw)
        val genes = root.optJSONArray("genes")?.let { arr ->
            buildList { for (i in 0 until arr.length()) arr.optJSONObject(i)?.let(::decodeGeneJson)?.let(::add) }
        }.orEmpty()
        val staged = root.optJSONArray("stagedGenes")?.let { arr ->
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val g = o.optJSONObject("gene")?.let(::decodeGeneJson) ?: continue
                    add(
                        StagedGene(
                            packetId = o.optString("packetId"),
                            originId = o.optString("originId"),
                            ttl = o.optInt("ttl", 1),
                            crc32Hex = o.optString("crc32Hex"),
                            gene = g,
                            diffSummary = o.optString("diffSummary"),
                            receivedAtMs = o.optLong("receivedAtMs", 0L)
                        )
                    )
                }
            }
        }.orEmpty()
        val seen = root.optJSONArray("seenPacketIds")?.let { arr ->
            buildSet { for (i in 0 until arr.length()) arr.optString(i).takeIf { it.isNotBlank() }?.let(::add) }
        }.orEmpty()
        val rollback = root.optJSONArray("rollbackGenes")?.let { arr ->
            buildList { for (i in 0 until arr.length()) arr.optJSONObject(i)?.let(::decodeGeneJson)?.let(::add) }
        }.orEmpty()
        GeneExchangeState(
            genes = genes,
            stagedGenes = staged,
            seenPacketIds = seen,
            rollbackGenes = rollback,
            lastExchangeNote = root.optString("lastExchangeNote", "Opt-in send · Staged dormant receive · Manual approve-merge (paid_pin=0).")
        )
    }.getOrDefault(GeneExchangeState())
}
