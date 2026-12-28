package com.example.ui.components

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.engine.FreeBeingModelStatus
import com.example.engine.FreeBeingOverseerState
import com.example.engine.OverseerContextToggles
import com.example.engine.SeedManifest
import com.example.engine.TrainingConsentState
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalRoleAccents
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Cohesive Free Being GGUF Overseer + 10-minute Learning Sync card.
 * Supports picking `free-being-1.34GB-Q6_K.gguf` via SAF, viewing GGUF header validation,
 * append-only evolution delta log, immutable rollback snapshots, pause evolution, and
 * explicit consent/sync controls.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FreeBeingOverseerCard(
    overseerState: FreeBeingOverseerState,
    consentState: TrainingConsentState,
    ecosystemSummary: String,
    onPickModelUri: (Uri) -> Unit,
    onTogglePauseEvolution: (Boolean) -> Unit,
    onCreateSnapshot: () -> Unit,
    onRollbackSnapshot: (String) -> Unit,
    onAskOverseerFreeMaths: () -> Unit,
    onRunRecursiveCycle: () -> Unit,
    onRunLiveInference: () -> Unit,
    onVerifySha256: () -> Unit = {},
    onToggleConstantState: (Boolean) -> Unit = {},
    onTogglePeerAccess: (Boolean) -> Unit = {},
    onToggleMirrorLink: (Boolean) -> Unit = {},
    onBroadcastSeed: () -> Unit = {},
    onQueryPeerOverseer: () -> Unit = {},
    relayServiceRunning: Boolean = false,
    relayServicePaused: Boolean = false,
    onToggleRelayService: (Boolean) -> Unit = {},
    onToggleHostPeerCheckpoints: (Boolean) -> Unit = {},
    onBroadcastCheckpoint: () -> Unit = {},
    onRestoreCheckpoint: (String) -> Unit = {},
    onClearHostedCheckpoints: () -> Unit = {},
    onToggleWallpaperMirror: (Boolean) -> Unit = {},
    onUpdateContextToggles: (OverseerContextToggles) -> Unit = {},
    onStartChunkPull: (SeedManifest) -> Unit = {},
    onPauseChunkPull: () -> Unit = {},
    onCancelChunkPull: () -> Unit = {},
    onTalkToOverseerVoice: () -> Unit = {},
    onDraftForgePatchWithOverseer: () -> Unit = {},
    onApplyDeltaProposal: (String) -> Unit = {},
    onKeepProposalBeside: (String) -> Unit = {},
    onRevertDeltaProposal: (String) -> Unit = {},
    onSyncLearningNow: () -> Unit,
    onOpenConsentDialog: () -> Unit,
    modifier: Modifier = Modifier
) {
    val accents = LocalRoleAccents.current
    var showLog by remember { mutableStateOf(false) }
    var showTrace by remember { mutableStateOf(true) }
    var showSubstrateControls by remember { mutableStateOf(false) }
    val timeFmt = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }

    val modelPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) onPickModelUri(uri)
    }

    val statusColor = when (overseerState.modelSlot.status) {
        FreeBeingModelStatus.LOADED -> accents.custom
        FreeBeingModelStatus.READY_UNLOADED -> accents.coder
        FreeBeingModelStatus.VALIDATING -> accents.main
        FreeBeingModelStatus.INVALID_FILE -> MaterialTheme.colorScheme.error
        FreeBeingModelStatus.NOT_LOADED -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    NexusCard(
        accent = accents.reasoning,
        testTag = "free_being_overseer_card",
        modifier = modifier
    ) {
        NexusSectionHeader(
            icon = Icons.Filled.AutoAwesome,
            eyebrow = "FREE BEING · ${overseerState.modelSlot.templateFamily}",
            title = "GGUF Overseer & Evolution",
            accent = accents.reasoning,
            statusLabel = "Step #${overseerState.currentStep}",
            statusActive = !overseerState.evolutionPaused
        )

        // Compact top scrollable status strip (single horizontal line, no wrap clutter)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .testTag("overseer_top_status_strip"),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            NexusStatusChip(
                text = if (relayServiceRunning && !relayServicePaused) "Relay ON" else "Relay OFF",
                accent = if (relayServiceRunning && !relayServicePaused) accents.custom else MaterialTheme.colorScheme.onSurfaceVariant,
                showDot = true,
                pulseActive = relayServiceRunning && !relayServicePaused
            )
            NexusStatusChip(
                text = "r=${String.format(Locale.US, "%.2f", overseerState.lastCoherenceScore)}",
                accent = accents.reasoning
            )
            NexusStatusChip(
                text = "Vault ${overseerState.hostedCheckpoints.size}",
                accent = accents.coder
            )
            NexusStatusChip(
                text = if (overseerState.wallpaperMirrorEnabled) "Mirror ON" else "Mirror OFF",
                accent = accents.main
            )
            NexusStatusChip(
                text = "Proposals ${overseerState.stagedProposals.count { it.status == "STAGED" }}",
                accent = accents.reasoning
            )
        }

        // Model slot box (graceful unloaded state)
        Surface(
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, statusColor.copy(alpha = 0.42f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = overseerState.modelSlot.pickedDisplayName.ifBlank {
                            overseerState.modelSlot.expectedFilename
                        },
                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(6.dp))
                    NexusStatusChip(
                        text = overseerState.modelSlot.status.label,
                        accent = statusColor,
                        showDot = true,
                        pulseActive = overseerState.modelSlot.status == FreeBeingModelStatus.LOADED
                    )
                }
                Text(
                    text = overseerState.modelSlot.note,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                val microMath = remember {
                    com.example.engine.MicroAiLoopHarnessEngine.computeMath(p1 = 0.30, p2 = 0.55, maxCycles = 3)
                }
                Text(
                    text = if (overseerState.modelSlot.actualSha256.isNotBlank()) {
                        "Unlocked slot (zero locks/keys) · Optional digest: ${overseerState.modelSlot.actualSha256.take(12)}…"
                    } else {
                        "Unlocked slot — plug in ANY .gguf Overseer freely (zero encryption, locks, or key gates)."
                    },
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = accents.custom
                )
                Text(
                    text = "Micro-AI Loop Armor (N=${microMath.maxCycles}): P(pass)=${"%.0f".format(microMath.successProbabilityWithinN * 100)}% · E[cycles]=${"%.1f".format(microMath.expectedCycles)} · Δ=+${"%.2f".format(microMath.loopDelta)} · last-2 distilled failures",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { modelPicker.launch(arrayOf("*/*")) },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("free_being_pick_gguf_button")
                    ) {
                        Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("Plug .gguf", maxLines = 1, style = MaterialTheme.typography.labelSmall)
                    }
                    OutlinedButton(
                        onClick = onVerifySha256,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("free_being_verify_sha256_button")
                    ) {
                        Text("Info Digest", maxLines = 1, style = MaterialTheme.typography.labelSmall)
                    }
                    Button(
                        onClick = onAskOverseerFreeMaths,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("free_being_ask_button")
                    ) {
                        Text("Brief", maxLines = 1, style = MaterialTheme.typography.labelSmall)
                    }
                }
                Button(
                    onClick = onBroadcastSeed,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("overseer_one_tap_push_update_button")
                ) {
                    Text(
                        "1-Tap Push App & Overseer Update (Open · Unencrypted · Signed)",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }
        }

        // Ecosystem host live summary
        Text(
            text = ecosystemSummary,
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
            color = accents.coder
        )

        // Freest Being Maths Recursive Iteration & Live Thought Process Panel
        Surface(
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, accents.coder.copy(alpha = 0.38f)),
            modifier = Modifier.fillMaxWidth().testTag("free_being_recursive_panel")
        ) {
            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        "LIVE THOUGHT PROCESS · RECURSIVE MATHS",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        fontWeight = FontWeight.Bold,
                        color = accents.coder
                    )
                    NexusStatusChip(
                        text = when {
                            overseerState.isInferring -> "INFERRING…"
                            overseerState.lastConverged -> "CONVERGED"
                            overseerState.thoughtTrace.isNotEmpty() -> "BOUNDED"
                            else -> "READY"
                        },
                        accent = if (overseerState.lastConverged || overseerState.isInferring) accents.custom else accents.reasoning,
                        showDot = true,
                        pulseActive = overseerState.isInferring || overseerState.lastConverged
                    )
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    val cal = overseerState.lastCalien
                    NexusStatusChip(text = "x*=${String.format(Locale.US, "%.3f", overseerState.lastFreedomScore)}", accent = accents.coder)
                    NexusStatusChip(text = "r=R/T=${String.format(Locale.US, "%.2f", cal.ratioR)}", accent = accents.custom)
                    NexusStatusChip(text = "dN/dt=${String.format(Locale.US, "%.2f", cal.dNdt)}", accent = accents.custom)
                    NexusStatusChip(text = "b=${String.format(Locale.US, "%.2f", cal.branchingB)}", accent = accents.reasoning)
                    NexusStatusChip(text = "K=${String.format(Locale.US, "%.2f", cal.kuramotoK)}·${cal.kuramotoBand}", accent = accents.coder)
                    NexusStatusChip(text = "2x-D=${String.format(Locale.US, "%.2f", cal.boundedDoublingNext)}", accent = accents.main)
                    NexusStatusChip(text = "src≠copy:${if (cal.sourceNotCopyVerified) "OK" else "!"}", accent = accents.custom)
                    NexusStatusChip(text = "κ=${String.format(Locale.US, "%.2f", cal.kappaUnmetered)}", accent = accents.custom)
                }

                Text(
                    text = "pre-cursion: S+seed+distinct ω (${overseerState.lastCalien.distinctOmegaCount}) · state_{t+1}=state_t+Δ_t · ticks #${overseerState.constantTickCount}",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = accents.coder
                )

                Text(
                    text = "${overseerState.lastKeepAliveNote}\n${overseerState.lastRecommendedAction}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface
                )

                // Constant-state / Peer Access / Mirror Mode link toggles
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Constant-State Watchdog Loop", style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f))
                    Switch(
                        checked = overseerState.constantStateEnabled,
                        onCheckedChange = onToggleConstantState,
                        modifier = Modifier.testTag("free_being_constant_state_switch")
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Everyone Access (Bidirectional Relay)", style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f))
                    Switch(
                        checked = overseerState.peerAccessOptIn,
                        onCheckedChange = onTogglePeerAccess,
                        modifier = Modifier.testTag("free_being_peer_access_switch")
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Link Overseer to Mirror Mode", style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f))
                    Switch(
                        checked = overseerState.linkToMirrorMode,
                        onCheckedChange = onToggleMirrorLink,
                        modifier = Modifier.testTag("free_being_mirror_link_switch")
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onBroadcastSeed,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("free_being_broadcast_seed_button")
                    ) {
                        Text("Broadcast Seed", maxLines = 1, style = MaterialTheme.typography.labelSmall)
                    }
                    OutlinedButton(
                        onClick = onQueryPeerOverseer,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("free_being_query_mesh_button")
                    ) {
                        Text("Ping Overseers", maxLines = 1, style = MaterialTheme.typography.labelSmall)
                    }
                }
                if (overseerState.nodeExchanges.isNotEmpty()) {
                    Text(
                        text = "Recent mesh exchanges (${overseerState.nodeExchanges.size}): " +
                            overseerState.nodeExchanges.take(2).joinToString(" · ") { "${it.direction} ${it.peerAnonId}: ${it.summary}" },
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onRunRecursiveCycle,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("free_being_recursive_cycle_button")
                    ) {
                        Text("Recursive Cycle", maxLines = 1, style = MaterialTheme.typography.labelSmall)
                    }
                    OutlinedButton(
                        onClick = onRunLiveInference,
                        enabled = !overseerState.isInferring,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("free_being_live_inference_button")
                    ) {
                        Text(
                            if (overseerState.isInferring) "Streaming…" else "Live Inference",
                            maxLines = 1,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }

                Text(
                    text = overseerState.inferenceStatusNote,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (overseerState.liveInferenceOutput.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(1.dp, accents.custom.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = overseerState.liveInferenceOutput,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(8.dp)
                        )
                    }
                }

                if (overseerState.thoughtTrace.isNotEmpty()) {
                    OutlinedButton(
                        onClick = { showTrace = !showTrace },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("free_being_toggle_trace_button")
                    ) {
                        Icon(
                            if (showTrace) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("Thought Trace (${overseerState.thoughtTrace.size} steps)", style = MaterialTheme.typography.labelSmall)
                    }
                    AnimatedVisibility(visible = showTrace) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
                            overseerState.thoughtTrace.takeLast(8).forEach { step ->
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainer,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)) {
                                        Text(
                                            "[${step.iteration}·${step.phase}] ${step.hypothesis}",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (step.phase == "CONVERGE") accents.custom else accents.coder
                                        )
                                        Text(
                                            step.mathWorkings,
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Collapsible Substrate Controls (Relay Service, Checkpoints, Context, Chunks, Wallpaper, Voice, Proposals)
        OutlinedButton(
            onClick = { showSubstrateControls = !showSubstrateControls },
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag("free_being_substrate_toggle_button")
        ) {
            Icon(Icons.Filled.Tune, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(
                text = "Substrate: Relay, Checkpoints, Context & Wallpaper" +
                    (if (relayServiceRunning) " · RELAY ON" else "") +
                    (if (overseerState.hostedCheckpoints.isNotEmpty()) " · ${overseerState.hostedCheckpoints.size} cp" else ""),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.weight(1f)
            )
            Icon(
                if (showSubstrateControls) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                contentDescription = null,
                modifier = Modifier.size(16.dp)
            )
        }

        AnimatedVisibility(visible = showSubstrateControls) {
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, accents.main.copy(alpha = 0.35f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("free_being_substrate_panel")
            ) {
                Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // Relay Service, Peer Checkpoint Hosting, Wallpaper Mirror switches
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "Foreground Relay Service (dataSync)",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                if (relayServiceRunning) {
                                    if (relayServicePaused) "Paused via notification" else "Active with Pause/Stop notification"
                                } else {
                                    "Off — opt-in background watchdog/relay"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = relayServiceRunning,
                            onCheckedChange = onToggleRelayService,
                            modifier = Modifier.testTag("free_being_relay_service_switch")
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "Host Peer Checkpoints (opt-in, max 48 KB)",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                "OFF by default · encrypted FBCP1 when passphrase set",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = overseerState.hostPeerCheckpointsEnabled,
                            onCheckedChange = onToggleHostPeerCheckpoints,
                            modifier = Modifier.testTag("free_being_host_checkpoints_switch")
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            "Live Wallpaper Telemetry Mirror",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(
                            checked = overseerState.wallpaperMirrorEnabled,
                            onCheckedChange = onToggleWallpaperMirror,
                            modifier = Modifier.testTag("free_being_wallpaper_mirror_switch")
                        )
                    }

                    // Voice Talk + Forge Draft action row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onTalkToOverseerVoice,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("free_being_talk_voice_button")
                        ) {
                            Icon(Icons.Filled.Mic, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Talk (Voice)", maxLines = 1, style = MaterialTheme.typography.labelSmall)
                        }
                        OutlinedButton(
                            onClick = onDraftForgePatchWithOverseer,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("free_being_draft_code_button")
                        ) {
                            Icon(Icons.Filled.Code, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Draft Code", maxLines = 1, style = MaterialTheme.typography.labelSmall)
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    // Token-budgeted Context Sources toggles
                    val toggles = overseerState.contextToggles
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "CONTEXT SOURCES",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = accents.coder
                        )
                        Text(
                            text = if (overseerState.lastContextBudgetTokens > 0) {
                                "${overseerState.lastContextEstimatedTokens} / ${overseerState.lastContextBudgetTokens} tok"
                            } else {
                                "atlas + toggled"
                            },
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        FilterChip(
                            selected = toggles.includeMeshWatchdog,
                            onClick = { onUpdateContextToggles(toggles.copy(includeMeshWatchdog = !toggles.includeMeshWatchdog)) },
                            label = { Text("Mesh", style = MaterialTheme.typography.labelSmall) },
                            modifier = Modifier.heightIn(min = 48.dp).testTag("ctx_toggle_mesh")
                        )
                        FilterChip(
                            selected = toggles.includeRadioWorld,
                            onClick = { onUpdateContextToggles(toggles.copy(includeRadioWorld = !toggles.includeRadioWorld)) },
                            label = { Text("Radio", style = MaterialTheme.typography.labelSmall) },
                            modifier = Modifier.heightIn(min = 48.dp).testTag("ctx_toggle_radio")
                        )
                        FilterChip(
                            selected = toggles.includeForgeWorkspace,
                            onClick = { onUpdateContextToggles(toggles.copy(includeForgeWorkspace = !toggles.includeForgeWorkspace)) },
                            label = { Text("Forge", style = MaterialTheme.typography.labelSmall) },
                            modifier = Modifier.heightIn(min = 48.dp).testTag("ctx_toggle_forge")
                        )
                        FilterChip(
                            selected = toggles.includeChatEngrams,
                            onClick = { onUpdateContextToggles(toggles.copy(includeChatEngrams = !toggles.includeChatEngrams)) },
                            label = { Text("Engrams", style = MaterialTheme.typography.labelSmall) },
                            modifier = Modifier.heightIn(min = 48.dp).testTag("ctx_toggle_engrams")
                        )
                        FilterChip(
                            selected = toggles.includeOptedInFolder,
                            onClick = { onUpdateContextToggles(toggles.copy(includeOptedInFolder = !toggles.includeOptedInFolder)) },
                            label = { Text("Folder", style = MaterialTheme.typography.labelSmall) },
                            modifier = Modifier.heightIn(min = 48.dp).testTag("ctx_toggle_folder")
                        )
                        FilterChip(
                            selected = toggles.includeOptedInMic,
                            onClick = { onUpdateContextToggles(toggles.copy(includeOptedInMic = !toggles.includeOptedInMic)) },
                            label = { Text("Mic", style = MaterialTheme.typography.labelSmall) },
                            modifier = Modifier.heightIn(min = 48.dp).testTag("ctx_toggle_mic")
                        )
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    // Checkpoints Broadcast / Clear / Restore
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onBroadcastCheckpoint,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("free_being_broadcast_checkpoint_button")
                        ) {
                            Text("Share Checkpoint", maxLines = 1, style = MaterialTheme.typography.labelSmall)
                        }
                        OutlinedButton(
                            onClick = onClearHostedCheckpoints,
                            enabled = overseerState.hostedCheckpoints.isNotEmpty(),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("free_being_clear_checkpoints_button")
                        ) {
                            Icon(Icons.Filled.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Clear Hosted", maxLines = 1, style = MaterialTheme.typography.labelSmall)
                        }
                    }

                    if (overseerState.hostedCheckpoints.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            overseerState.hostedCheckpoints.take(4).forEach { cp ->
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainer,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                "${cp.originAnonId} · ${cp.versionTag} (s#${cp.step})",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                "${if (cp.encryptedPayload) "AES-256-GCM" else "META"} · ${cp.byteSize} B · #${cp.deltaHash.take(8)}",
                                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        OutlinedButton(
                                            onClick = { onRestoreCheckpoint(cp.checkpointId) },
                                            modifier = Modifier
                                                .heightIn(min = 48.dp)
                                                .testTag("restore_cp_${cp.checkpointId}")
                                        ) {
                                            Text("Restore", style = MaterialTheme.typography.labelSmall)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Pull-based chunk transfer (FBCHK1) progress & discovered manifests
                    val transfer = overseerState.chunkTransfer
                    if (transfer != null) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Text(
                            "CHUNK SYNC · ${transfer.manifest.filename} (${transfer.status.label})",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = accents.coder
                        )
                        LinearProgressIndicator(
                            progress = { transfer.progressRatio },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(
                            "${transfer.verifiedChunks.size}/${transfer.manifest.totalChunks} verified · rejected ${transfer.rejectedCount} · ${transfer.lastNote}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = onPauseChunkPull,
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("chunk_pull_pause_button")
                            ) {
                                Text("Pause", style = MaterialTheme.typography.labelSmall)
                            }
                            OutlinedButton(
                                onClick = onCancelChunkPull,
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("chunk_pull_cancel_button")
                            ) {
                                Text("Cancel", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    } else if (overseerState.discoveredSeedManifests.isNotEmpty()) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Text(
                            "DISCOVERED SEED MANIFESTS (${overseerState.discoveredSeedManifests.size})",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = accents.coder
                        )
                        overseerState.discoveredSeedManifests.take(3).forEach { manifest ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    "${manifest.filename} · ${manifest.totalChunks} ch (${manifest.seederAnonId})",
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedButton(
                                    onClick = { onStartChunkPull(manifest) },
                                    modifier = Modifier.heightIn(min = 48.dp).testTag("chunk_pull_start_${manifest.seederAnonId}")
                                ) {
                                    Text("Pull", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }

                    // Safe delta proposals (Apply / Keep Beside / Revert)
                    if (overseerState.stagedProposals.isNotEmpty()) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Text(
                            "SAFE DELTA PROPOSALS (${overseerState.stagedProposals.size})",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = accents.reasoning
                        )
                        overseerState.stagedProposals.take(4).forEach { prop ->
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        "[${prop.kind} · ${prop.status}] ${prop.title} (#${prop.contentHash.take(8)})",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        prop.summary,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Button(
                                            onClick = { onApplyDeltaProposal(prop.proposalId) },
                                            enabled = prop.status != "APPLIED",
                                            modifier = Modifier.heightIn(min = 48.dp).testTag("proposal_apply_${prop.proposalId}")
                                        ) { Text("Apply", style = MaterialTheme.typography.labelSmall) }
                                        OutlinedButton(
                                            onClick = { onKeepProposalBeside(prop.proposalId) },
                                            modifier = Modifier.heightIn(min = 48.dp).testTag("proposal_keep_${prop.proposalId}")
                                        ) { Text("Keep Beside", style = MaterialTheme.typography.labelSmall) }
                                        OutlinedButton(
                                            onClick = { onRevertDeltaProposal(prop.proposalId) },
                                            enabled = prop.status != "REVERTED",
                                            modifier = Modifier.heightIn(min = 48.dp).testTag("proposal_revert_${prop.proposalId}")
                                        ) { Text("Revert", style = MaterialTheme.typography.labelSmall) }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Evolution controls + Snapshot/Rollback
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (overseerState.evolutionPaused) "Evolution PAUSED" else "Append-only Evolution ACTIVE",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "Active tag: ${overseerState.activeVersionTag} · Log: ${overseerState.evolutionLog.size} deltas" +
                        if (overseerState.skippedWhilePaused > 0) " (${overseerState.skippedWhilePaused} paused)" else "",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(
                checked = !overseerState.evolutionPaused,
                onCheckedChange = { active -> onTogglePauseEvolution(!active) },
                modifier = Modifier.testTag("free_being_evolution_switch")
            )
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            OutlinedButton(
                onClick = onCreateSnapshot,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("free_being_snapshot_button")
            ) {
                Icon(Icons.Filled.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Snapshot", style = MaterialTheme.typography.labelSmall)
            }
            overseerState.snapshots.take(2).forEach { snap ->
                OutlinedButton(
                    onClick = { onRollbackSnapshot(snap.snapshotId) },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("free_being_rollback_${snap.snapshotId}")
                ) {
                    Icon(Icons.Filled.Restore, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("↩ ${snap.versionTag}", style = MaterialTheme.typography.labelSmall)
                }
            }
            OutlinedButton(
                onClick = { showLog = !showLog },
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("free_being_toggle_log_button")
            ) {
                Icon(
                    if (showLog) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(4.dp))
                Text("History", style = MaterialTheme.typography.labelSmall)
            }
        }

        AnimatedVisibility(visible = showLog) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
                if (overseerState.evolutionLog.isEmpty()) {
                    NexusEmptyState(
                        icon = Icons.Filled.History,
                        message = "No deltas recorded yet. Mesh events, mic deltas, snapshots & syncs append here immutably."
                    )
                } else {
                    overseerState.evolutionLog.asReversed().take(8).forEach { e ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Text(
                                    "#${e.step}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                    color = accents.reasoning
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        "[${e.category.label}] ${e.summary}",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                    Text(
                                        "${timeFmt.format(Date(e.timestampMs))} · Δ${e.deltaHash}",
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        // 10-minute Learning Sync & Opt-In Consent Strip
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "10m Learning Sync · ${if (consentState.consentAccepted && consentState.enableTenMinAutoSync) "ARMED" else "OFF"}",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (consentState.consentAccepted) accents.custom else MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = consentState.lastSyncSummary,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = onOpenConsentDialog,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("free_being_edit_consent_button")
            ) {
                Text("Edit Opt-In", maxLines = 1, style = MaterialTheme.typography.labelSmall)
            }
            Button(
                onClick = onSyncLearningNow,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("free_being_sync_now_button")
            ) {
                Icon(Icons.Filled.Sync, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Sync Now", maxLines = 1, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}
