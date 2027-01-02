package com.example.ui

import android.content.Context
import com.example.engine.DeviceOverseerAutoTuneEngine
import com.example.engine.GeneExchangeState
import com.example.engine.GeneOutcome
import com.example.engine.NexusCommandTerminalEngine
import com.example.engine.NexusGene
import com.example.engine.NexusGeneEngine
import com.example.engine.OverseerDeviceSample
import com.example.engine.OverseerTuneProfile
import com.example.engine.OverseerTuneProposal
import com.example.engine.TerminalHostBridge
import com.example.engine.UiManifest
import com.example.engine.UiSelfManifestEngine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Focused ViewModel delegate encapsulating:
 * - Live `ui_manifest.json` state and atomic persistence
 * - Compact `NexusGeneEngine` store, opt-in send, dormant staged receive, approve-merge & rollback
 * - Learning `DeviceOverseerAutoTuneEngine` telemetry assistant & rollback
 * - App-wide Command Terminal history and execution
 */
class TerminalAndUiDelegate {

    private val _uiManifest = MutableStateFlow(UiManifest())
    val uiManifest: StateFlow<UiManifest> = _uiManifest.asStateFlow()

    private val _geneExchange = MutableStateFlow(GeneExchangeState(genes = NexusGeneEngine.seedGenes()))
    val geneExchange: StateFlow<GeneExchangeState> = _geneExchange.asStateFlow()

    private val _genes = MutableStateFlow(_geneExchange.value.genes)
    val genes: StateFlow<List<NexusGene>> = _genes.asStateFlow()

    private val _overseerTune = MutableStateFlow(OverseerTuneProfile())
    val overseerTune: StateFlow<OverseerTuneProfile> = _overseerTune.asStateFlow()

    private val _terminalHistory = MutableStateFlow(
        listOf(
            "Nexus Command Terminal ready (app-scoped · offline-first · paid_pin=0 · zero OS shell).",
            "Type 'help' for files, genes, paid-audit, Horizon, network & live ui_manifest.json commands."
        )
    )
    val terminalHistory: StateFlow<List<String>> = _terminalHistory.asStateFlow()

    private fun commitGeneState(context: Context, next: GeneExchangeState) {
        _geneExchange.value = next
        _genes.value = next.genes
        NexusGeneEngine.saveState(context, next)
    }

    fun loadPersisted(context: Context): UiManifest {
        val loadedUi = UiSelfManifestEngine.load(context)
        _uiManifest.value = loadedUi
        if (!UiSelfManifestEngine.manifestFile(context).exists()) {
            UiSelfManifestEngine.save(context, loadedUi)
        }
        val loadedGeneState = NexusGeneEngine.loadState(context)
        _geneExchange.value = loadedGeneState
        _genes.value = loadedGeneState.genes
        if (!NexusGeneEngine.storeFile(context).exists()) {
            NexusGeneEngine.saveState(context, loadedGeneState)
        }
        val loadedTune = DeviceOverseerAutoTuneEngine.load(context)
        _overseerTune.value = loadedTune
        if (!DeviceOverseerAutoTuneEngine.storeFile(context).exists()) {
            DeviceOverseerAutoTuneEngine.save(context, loadedTune)
        }
        return loadedUi
    }

    fun syncThemeMode(context: Context, darkTheme: Boolean, actor: String = "toggle") {
        val next = _uiManifest.value.copy(
            themeMode = if (darkTheme) "dark" else "light",
            updatedAtMs = System.currentTimeMillis(),
            updatedBy = actor
        )
        _uiManifest.value = next
        UiSelfManifestEngine.save(context, next)
    }

    fun updateUi(context: Context, key: String, value: String, actor: String = "terminal"): Pair<UiManifest, String> {
        val (updated, note) = UiSelfManifestEngine.applyPatch(
            current = _uiManifest.value,
            rawKey = key,
            rawValue = value,
            actor = actor
        )
        _uiManifest.value = updated
        UiSelfManifestEngine.save(context, updated)
        return updated to note
    }

    fun applyUiPatchMap(
        context: Context,
        patches: Map<String, String>,
        actor: String = "agent"
    ): Pair<UiManifest, List<String>> {
        val (updated, notes) = UiSelfManifestEngine.applyPatchMap(
            current = _uiManifest.value,
            patches = patches,
            actor = actor
        )
        _uiManifest.value = updated
        UiSelfManifestEngine.save(context, updated)
        return updated to notes
    }

    fun resetUi(context: Context, actor: String = "terminal"): UiManifest {
        val fresh = UiManifest(updatedAtMs = System.currentTimeMillis(), updatedBy = actor)
        _uiManifest.value = fresh
        UiSelfManifestEngine.save(context, fresh)
        return fresh
    }

    fun recordGeneTrial(context: Context, geneId: String, outcome: GeneOutcome, note: String = ""): String {
        val cur = _geneExchange.value
        val (updatedGenes, msg) = NexusGeneEngine.recordTrial(cur.genes, geneId, outcome, note)
        if (updatedGenes !== cur.genes) {
            commitGeneState(context, cur.copy(genes = updatedGenes, lastExchangeNote = msg))
        }
        return msg
    }

    fun spliceGene(
        context: Context,
        parentId: String,
        newId: String,
        trigger: String,
        surface: String,
        precondition: String,
        actionOp: String,
        origin: String = "user"
    ): String {
        val cur = _geneExchange.value
        val (updatedGenes, msg) = NexusGeneEngine.spliceChildGene(
            genes = cur.genes,
            parentId = parentId,
            newId = newId,
            trigger = trigger,
            surface = surface,
            precondition = precondition,
            actionOp = actionOp,
            origin = origin
        )
        if (updatedGenes !== cur.genes && msg.startsWith("Spliced")) {
            commitGeneState(context, cur.copy(genes = updatedGenes, lastExchangeNote = msg))
        }
        return msg
    }

    fun toggleGeneShareOptIn(context: Context, geneId: String, enabled: Boolean): String {
        val cur = _geneExchange.value
        val (updatedGenes, msg) = NexusGeneEngine.toggleGeneShareOptIn(cur.genes, geneId, enabled)
        if (updatedGenes !== cur.genes) {
            commitGeneState(context, cur.copy(genes = updatedGenes, lastExchangeNote = msg))
        }
        return msg
    }

    fun stageIncomingGeneFrame(context: Context, rawFrame: String, localNodeId: String): String {
        val cur = _geneExchange.value
        val (next, msg) = NexusGeneEngine.verifyAndStageIncoming(cur, rawFrame, localNodeId)
        if (next !== cur) {
            commitGeneState(context, next)
        }
        return msg
    }

    fun approveStagedGene(context: Context, packetId: String): String {
        val cur = _geneExchange.value
        val (next, msg) = NexusGeneEngine.approveStagedGene(cur, packetId)
        if (next !== cur) {
            commitGeneState(context, next)
        }
        return msg
    }

    fun dismissStagedGene(context: Context, packetId: String): String {
        val cur = _geneExchange.value
        val (next, msg) = NexusGeneEngine.dismissStagedGene(cur, packetId)
        if (next !== cur) {
            commitGeneState(context, next)
        }
        return msg
    }

    fun rollbackLastGeneMerge(context: Context): String {
        val cur = _geneExchange.value
        val (next, msg) = NexusGeneEngine.rollbackLastGeneMerge(cur)
        if (next !== cur) {
            commitGeneState(context, next)
        }
        return msg
    }

    fun observeDeviceSample(context: Context, sample: OverseerDeviceSample): OverseerTuneProfile {
        val next = DeviceOverseerAutoTuneEngine.observe(_overseerTune.value, sample)
        _overseerTune.value = next
        DeviceOverseerAutoTuneEngine.save(context, next)
        return next
    }

    fun applyOverseerTune(context: Context, proposal: OverseerTuneProposal): Pair<OverseerTuneProfile, String> {
        val (next, msg) = DeviceOverseerAutoTuneEngine.applyProposal(_overseerTune.value, proposal)
        _overseerTune.value = next
        DeviceOverseerAutoTuneEngine.save(context, next)
        val (nextUi, _) = UiSelfManifestEngine.applyPatchMap(
            current = _uiManifest.value,
            patches = mapOf("density" to proposal.densityMode, "fontScale" to proposal.fontScale.toString()),
            actor = "overseer_autotune"
        )
        _uiManifest.value = nextUi
        UiSelfManifestEngine.save(context, nextUi)
        return next to msg
    }

    fun revertOverseerTune(context: Context): Pair<OverseerTuneProfile, String> {
        val (next, msg) = DeviceOverseerAutoTuneEngine.revertLastApply(_overseerTune.value)
        _overseerTune.value = next
        DeviceOverseerAutoTuneEngine.save(context, next)
        if (msg.startsWith("Reverted")) {
            val (nextUi, _) = UiSelfManifestEngine.applyPatchMap(
                current = _uiManifest.value,
                patches = mapOf("density" to next.densityMode, "fontScale" to next.fontScale.toString()),
                actor = "overseer_revert"
            )
            _uiManifest.value = nextUi
            UiSelfManifestEngine.save(context, nextUi)
        }
        return next to msg
    }

    fun setOverseerAutoSample(context: Context, enabled: Boolean): OverseerTuneProfile {
        val next = _overseerTune.value.copy(
            autoSampleEnabled = enabled,
            lastLearnedNote = if (enabled) {
                "Auto-sampling every ${_overseerTune.value.autoSampleIntervalSec}s (reversible proposals only)."
            } else {
                "Automatic periodic sampling paused."
            }
        )
        _overseerTune.value = next
        DeviceOverseerAutoTuneEngine.save(context, next)
        return next
    }

    fun setOverseerSampleInterval(context: Context, seconds: Int): OverseerTuneProfile {
        val clamped = seconds.coerceIn(10, 300)
        val next = _overseerTune.value.copy(
            autoSampleIntervalSec = clamped,
            lastLearnedNote = "Overseer auto-sample interval set to ${clamped}s."
        )
        _overseerTune.value = next
        DeviceOverseerAutoTuneEngine.save(context, next)
        return next
    }

    fun runCommand(rawLine: String, host: TerminalHostBridge) {
        val clean = rawLine.trim()
        if (clean.isEmpty()) return
        val out = NexusCommandTerminalEngine.execute(clean, host)
        _terminalHistory.value = if (out.clearHistory) {
            listOf(out.text)
        } else {
            (_terminalHistory.value + listOf("> $clean", out.text)).takeLast(120)
        }
    }
}
