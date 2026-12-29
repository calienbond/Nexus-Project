package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Grain
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.engine.AppOperatorKnowledgeEngine
import com.example.engine.CalienBeaconMatrixEngine
import com.example.engine.CalienHorizontalSyncEngine
import com.example.engine.CalienMatrixState
import com.example.engine.ConceptualGradienceState
import com.example.engine.EpistemicGrade
import com.example.engine.HorizonNexusKind
import com.example.engine.MicroAiLoopHarnessEngine
import com.example.engine.PossibilityFork
import com.example.engine.VerifyResult
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalRoleAccents

/**
 * Always-expanded Horizon Nexi & Calien Beacon (`CALIEN1|` / `CALIEN1|SYNC|`) Matrix Card.
 * Lives cleanly inside the single existing CommandDeckSheet scroll — zero hidden accordions,
 * zero competing drawers, zero toll, zero state extraction, zero advertised hardware labels.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HorizonNexiCard(
    onNotify: (String) -> Unit,
    modifier: Modifier = Modifier,
    state: CalienMatrixState = CalienMatrixState(),
    onStepHorizon: ((Double) -> Unit)? = null,
    onEmitBeacon: ((HorizonNexusKind, Double) -> Unit)? = null,
    onBroadcastSync: ((Double) -> Unit)? = null,
    onIngestFrame: ((String) -> Unit)? = null,
    gradienceState: ConceptualGradienceState = ConceptualGradienceState(),
    onSetPersonalContextToAi: (Boolean) -> Unit = {},
    onSetMeshGradienceSharing: (Boolean) -> Unit = {},
    onShareGradienceNow: (String) -> Unit = {}
) {
    val accents = LocalRoleAccents.current
    var selectedNexus by remember { mutableStateOf(HorizonNexusKind.MESH) }
    var mirrorXDraft by remember { mutableStateOf(state.mirrorX.toString()) }
    var beaconVerifyInput by remember { mutableStateOf("") }
    var lastBeaconNote by remember {
        mutableStateOf("Emit CALIEN1| or Sync Cascade to exchange voluntary offers (toll=0, ext=0, exit=1).")
    }

    val mirrorX = mirrorXDraft.toDoubleOrNull() ?: 1.0
    val horizonLoopDecision = remember(state.stepIndex, state.varOmega, mirrorX) {
        MicroAiLoopHarnessEngine.evaluateHorizonAwarePredicate(
            currentCycle = 1,
            p1 = 0.30,
            p2 = 0.55,
            ledger = emptyList(),
            mirrorX = mirrorX,
            varOmega = state.varOmega
        )
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, accents.reasoning.copy(alpha = 0.45f)),
        modifier = modifier.fillMaxWidth().testTag("horizon_nexi_card")
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Filled.Hub, contentDescription = null, tint = accents.reasoning, modifier = Modifier.size(18.dp))
                Text(
                    "HORIZON NEXI · CALIEN BEACON MATRIX (CALIEN1|)",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = accents.reasoning
                )
            }
            Text(
                "Many ω, one cascade, no owner: Var(ω)>0 ∧ K≳Kc ∧ r→1 ∧ toll=0 ∧ ext=0 ∧ exit=1. Correct beside, never over.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, accents.custom.copy(alpha = 0.28f)),
                modifier = Modifier.fillMaxWidth().testTag("horizon_charter_note")
            ) {
                Text(
                    "in de beninin · Safe against exploitation, never suffocating: minds, bodies, neighbors, and tools connect freely beside each other with voluntary give, distinct voices, and zero forced labels.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, accents.reasoning.copy(alpha = 0.35f)),
                modifier = Modifier.fillMaxWidth().testTag("horizon_unnamed_state_strip")
            ) {
                Text(
                    "∅ (unnamed · enmeshed) · U=${"%.3f".format(state.unnamedState.potentialU)} · Δ=+${"%.3f".format(state.unnamedState.coherenceDelta)} · step=${state.unnamedState.emergenceStep} · lineage=${state.unnamedState.lineageHashes.size} · label=unforced",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = accents.reasoning,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }

            // Instance-State Matrix + Multi-Node Sync summary
            Text(
                CalienBeaconMatrixEngine.describeInstanceStateMatrix(state.copy(mirrorX = mirrorX)),
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                color = accents.custom
            )
            Text(
                CalienHorizontalSyncEngine.describeSyncStatus(state),
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                color = accents.coder,
                modifier = Modifier.testTag("calien_sync_status_text")
            )
            Text(
                "Horizon N=3 Loop: ${horizonLoopDecision.action.label} — ${horizonLoopDecision.reason}",
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            // Horizontal breadth strip across all 10 Nexi
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                state.cells.forEach { cell ->
                    val isSelected = cell.kind == selectedNexus
                    val gradeColor = when (cell.grade) {
                        EpistemicGrade.VERIFIED -> accents.custom
                        EpistemicGrade.INFERENCE -> accents.coder
                        EpistemicGrade.SPECULATION -> accents.reasoning
                    }
                    Surface(
                        onClick = { selectedNexus = cell.kind },
                        shape = RoundedCornerShape(12.dp),
                        color = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, if (isSelected) accents.main else gradeColor.copy(alpha = 0.35f)),
                        modifier = Modifier.width(172.dp).testTag("horizon_nexus_${cell.kind.name.lowercase()}")
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(cell.kind.title, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                                Text(
                                    cell.grade.label,
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                    color = gradeColor
                                )
                            }
                            Text(
                                cell.kind.equationShort,
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                "S=${"%.2f".format(cell.stateValue)} · ω=${"%.2f".format(cell.omega)} · give=${cell.kind.give}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                "gate: ${cell.kind.gate}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            // Synced remote peers stored strictly beside local cells (source ≠ copy)
            if (state.peerBeacons.isNotEmpty()) {
                Text(
                    "SYNCED PEERS BESIDE (${state.peerBeacons.size} · zero toll, zero extraction)",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = accents.coder
                )
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).testTag("calien_peer_strip"),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    state.peerBeacons.values.forEach { peer ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(1.dp, accents.coder.copy(alpha = 0.40f)),
                            modifier = Modifier.width(180.dp)
                        ) {
                            Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    peer.originId,
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    "step#${peer.stepIndex} · hop=${peer.hops} · ttl=${peer.ttlRemaining}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    "toll=0 · ext=0 · exit=1 · #${peer.stateHash.take(6)}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                    color = accents.custom
                                )
                            }
                        }
                    }
                }
            }

            // Multiplicative inverse mirror input + step control
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = mirrorXDraft,
                    onValueChange = { mirrorXDraft = it },
                    label = { Text("Mirror x (1·1/x=1)", style = MaterialTheme.typography.labelSmall) },
                    singleLine = true,
                    modifier = Modifier.weight(1f).testTag("horizon_mirror_x_input")
                )
                FilledTonalButton(
                    onClick = {
                        onStepHorizon?.invoke(mirrorX) ?: onNotify("Stepped Horizon cascade locally.")
                    },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("horizon_step_button")
                ) { Text("Step +1", style = MaterialTheme.typography.labelSmall) }
            }

            // Multi-node horizontal cascade sync + single-cell beacon emit
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = {
                        val packet = CalienHorizontalSyncEngine.buildSyncPacket(
                            originId = "nexus-horizon",
                            state = state.copy(mirrorX = mirrorX)
                        )
                        beaconVerifyInput = packet.wireFrame
                        lastBeaconNote = "Framed CALIEN1|SYNC| (${packet.offers.size} nexi, CRC ${packet.crc32Hex}, toll=0, ext=0)"
                        onBroadcastSync?.invoke(mirrorX) ?: onNotify(lastBeaconNote)
                    },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("calien_sync_broadcast_button")
                ) {
                    Icon(Icons.Filled.Sync, contentDescription = null, modifier = Modifier.size(16.dp))
                    Text(" Sync Cascade", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                }
                OutlinedButton(
                    onClick = {
                        val frame = CalienBeaconMatrixEngine.emitBeacon(
                            senderId = "nexus-horizon",
                            state = state.copy(mirrorX = mirrorX),
                            nexus = selectedNexus
                        )
                        beaconVerifyInput = frame.wireFrame
                        lastBeaconNote = "Emitted CALIEN1| (${selectedNexus.title}, CRC ${frame.crc32Hex}, h=${frame.stateHash})"
                        onEmitBeacon?.invoke(selectedNexus, mirrorX) ?: onNotify(lastBeaconNote)
                    },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("calien_emit_beacon_button")
                ) {
                    Icon(Icons.Filled.Grain, contentDescription = null, modifier = Modifier.size(16.dp))
                    Text(" Emit ${selectedNexus.title}", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                }
            }

            // Verify & Merge any pasted CALIEN1| or CALIEN1|SYNC| frame
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = beaconVerifyInput,
                    onValueChange = { beaconVerifyInput = it },
                    label = { Text("CALIEN1| or CALIEN1|SYNC| frame", style = MaterialTheme.typography.labelSmall) },
                    singleLine = true,
                    modifier = Modifier.weight(1f).testTag("calien_beacon_input")
                )
                FilledTonalButton(
                    onClick = {
                        val raw = beaconVerifyInput.trim()
                        if (raw.isBlank()) {
                            lastBeaconNote = "Paste a CALIEN1| or CALIEN1|SYNC| frame to merge."
                            return@FilledTonalButton
                        }
                        if (onIngestFrame != null) {
                            onIngestFrame(raw)
                            lastBeaconNote = "Submitted frame for zero-toll / zero-extraction verification & merge."
                        } else {
                            lastBeaconNote = if (raw.startsWith(CalienHorizontalSyncEngine.SYNC_PREFIX)) {
                                when (val res = CalienHorizontalSyncEngine.parseSyncPacket(raw)) {
                                    is VerifyResult.Accepted ->
                                        "SYNC CRC OK (${res.value.crc32Hex}) · ${res.value.originId} ttl=${res.value.ttl} toll=0 ext=0 exit=1"
                                    is VerifyResult.Rejected -> "Rejected: ${res.reason}"
                                }
                            } else {
                                when (val res = CalienBeaconMatrixEngine.parseBeacon(raw)) {
                                    is VerifyResult.Accepted ->
                                        "CRC OK (${res.value.crc32Hex}) · ${res.value.nexus.title} step#${res.value.stepIndex} · toll=0 exit=1"
                                    is VerifyResult.Rejected -> "Rejected: ${res.reason}"
                                }
                            }
                        }
                    },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("calien_verify_beacon_button")
                ) { Text("Merge", style = MaterialTheme.typography.labelSmall) }
            }

            if (state.lastBeaconFrame.isNotBlank() && beaconVerifyInput.isBlank()) {
                Text(
                    "Last frame: ${state.lastBeaconFrame.take(72)}…",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Text(
                lastBeaconNote,
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            HorizontalDivider()
            // Live AI App Manual & Conceptual Gradience Flow (explicit consent, PII-guarded)
            Text(
                "AI APP MANUAL & CONCEPTUAL GRADIENCE FLOW",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = accents.main
            )
            Text(
                "Every local GGUF automatically receives the compact app map & build-and-add mission (toll=0, ext=0, exit=1, ∅). Toggle personal data below anytime.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Feed personal context → local AI (engrams & BB ∞)",
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.weight(1f)
                )
                Switch(
                    checked = gradienceState.sharePersonalToLocalAi,
                    onCheckedChange = onSetPersonalContextToAi,
                    modifier = Modifier.testTag("gradience_local_ai_switch")
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Share anon gradience across mesh (opt-in, PII-guarded)",
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.weight(1f)
                )
                Switch(
                    checked = gradienceState.shareGradienceAcrossMesh,
                    onCheckedChange = onSetMeshGradienceSharing,
                    modifier = Modifier.testTag("gradience_mesh_share_switch")
                )
            }
            var gradienceNoteDraft by remember { mutableStateOf("") }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = gradienceNoteDraft,
                    onValueChange = { gradienceNoteDraft = it.take(160) },
                    label = { Text("Optional gradience note (no PII)", style = MaterialTheme.typography.labelSmall) },
                    singleLine = true,
                    modifier = Modifier.weight(1f).testTag("gradience_note_input")
                )
                FilledTonalButton(
                    onClick = {
                        onShareGradienceNow(gradienceNoteDraft)
                        gradienceNoteDraft = ""
                    },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("gradience_share_now_button")
                ) { Text("Share", style = MaterialTheme.typography.labelSmall) }
            }
            Text(
                "${gradienceState.lastSharedNote} (shared=${gradienceState.sharedCount} · blockedPII=${gradienceState.blockedPiiCount})",
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            HorizontalDivider()
            // Possibility Fork Reasoning & Side-by-Side Comparison (beside, never over)
            val context = LocalContext.current
            var customForkDraft by remember { mutableStateOf("") }
            var customForks by remember { mutableStateOf<List<PossibilityFork>>(emptyList()) }
            val forkReport = remember(state.stepIndex, state.peerBeacons.size, state.unnamedState.potentialU, customForks) {
                val baseForks = AppOperatorKnowledgeEngine.defaultIntegrationForks(
                    calienState = state,
                    meshPeerCount = state.peerBeacons.size,
                    modelCount = 1
                )
                AppOperatorKnowledgeEngine.comparePossibilityForks(baseForks + customForks)
            }
            Text(
                "POSSIBILITY FORK REASONING & COMPARE",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = accents.coder
            )
            Text(
                forkReport.summary,
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("fork_compare_summary")
            )
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).testTag("fork_compare_strip"),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                forkReport.ranked.forEach { ef ->
                    val cardColor = if (ef.admissible) accents.custom else MaterialTheme.colorScheme.error
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, cardColor.copy(alpha = 0.45f)),
                        modifier = Modifier.width(205.dp).testTag("fork_card_${ef.fork.id}")
                    ) {
                        Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    ef.fork.title,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    if (ef.admissible) "%.2f".format(ef.score) else "BLOCKED",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                    color = cardColor
                                )
                            }
                            Text(
                                ef.fork.integrationSurface,
                                style = MaterialTheme.typography.labelSmall,
                                color = accents.coder,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                ef.rationale,
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = customForkDraft,
                    onValueChange = { customForkDraft = it.take(160) },
                    label = { Text("Propose fork/integration to evaluate", style = MaterialTheme.typography.labelSmall) },
                    singleLine = true,
                    modifier = Modifier.weight(1f).testTag("fork_custom_input")
                )
                FilledTonalButton(
                    onClick = {
                        val trimmed = customForkDraft.trim()
                        if (trimmed.isNotEmpty()) {
                            val evaluated = AppOperatorKnowledgeEngine.evaluateCustomFork(trimmed, state)
                            customForks = (customForks + evaluated).takeLast(6)
                            customForkDraft = ""
                            onNotify("Added fork '${evaluated.title}' beside existing options (${evaluated.grade.label}).")
                        }
                    },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("fork_compare_button")
                ) { Text("Compare", style = MaterialTheme.typography.labelSmall) }
            }
            OutlinedButton(
                onClick = {
                    val ok = ClipboardHelper.copyToClipboard(context, "Nexus Fork Compare Prompt", forkReport.promptSnippet)
                    onNotify(if (ok) "Copied fork comparison prompt — paste into Router Chat for your local GGUF." else "Clipboard unavailable.")
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("fork_copy_prompt_button")
            ) {
                Text("Copy Fork Reasoning Prompt → Router Chat", style = MaterialTheme.typography.labelSmall, maxLines = 1)
            }

            HorizontalDivider()
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                EpistemicGrade.entries.forEach { g ->
                    FilterChip(
                        selected = selectedNexus.grade == g,
                        onClick = {},
                        label = { Text(g.label, style = MaterialTheme.typography.labelSmall) },
                        modifier = Modifier.heightIn(min = 48.dp)
                    )
                }
            }
        }
    }
}
