package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Biotech
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Terminal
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.engine.GeneExchangeState
import com.example.engine.GeneOutcome
import com.example.engine.OverseerTuneProfile
import com.example.engine.OverseerTuneProposal
import com.example.engine.UiManifest
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalRoleAccents
import java.util.Locale

/**
 * Always-expanded compact Gene Exchange card inside Command Deck Hub.
 * Enforces: `opt_in_send ∧ staged_receive ∧ approve_merge ∧ Var(ω)>0`.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GeneExchangeCard(
    state: GeneExchangeState,
    isAirGapped: Boolean,
    onToggleShareOptIn: (String, Boolean) -> Unit,
    onSendOptInGene: (String) -> Unit,
    onStageFrame: (String) -> Unit,
    onApproveStaged: (String) -> Unit,
    onDismissStaged: (String) -> Unit,
    onRollbackMerge: () -> Unit,
    onRecordTrial: (String, GeneOutcome) -> Unit,
    modifier: Modifier = Modifier
) {
    val accents = LocalRoleAccents.current
    var pasteDraft by remember { mutableStateOf("") }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        border = BorderStroke(1.dp, accents.custom.copy(alpha = 0.45f)),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(Icons.Filled.Biotech, contentDescription = null, tint = accents.custom, modifier = Modifier.size(18.dp))
                    Text(
                        text = "GENES · OPT-IN EXCHANGE",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold
                    )
                }
                Text(
                    text = "${state.genes.size} active · paid_pin=0",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = MaterialTheme.colorScheme.primary
                )
            }

            Text(
                text = "opt_in_send ∧ staged_receive ∧ approve_merge ∧ Var(ω)>0",
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = state.lastExchangeNote,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            // Dormant staged incoming genes requiring manual diff review + 1-tap approve
            if (state.stagedGenes.isNotEmpty()) {
                HorizontalDivider()
                Text(
                    text = "DORMANT STAGED QUEUE (${state.stagedGenes.size}) — REVIEW TO MERGE BESIDE",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.tertiary
                )
                state.stagedGenes.take(5).forEach { staged ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "${staged.gene.id} from ${staged.originId} · CRC ${staged.crc32Hex.take(8)} · TTL ${staged.ttl}",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(text = staged.diffSummary, style = MaterialTheme.typography.bodySmall)
                            Text(
                                text = "op: ${staged.gene.actionOp}",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = { onApproveStaged(staged.packetId) },
                                    modifier = Modifier.testTag("gene_approve_${staged.packetId}")
                                ) {
                                    Text("Approve Beside", maxLines = 1)
                                }
                                OutlinedButton(
                                    onClick = { onDismissStaged(staged.packetId) },
                                    modifier = Modifier.testTag("gene_dismiss_${staged.packetId}")
                                ) {
                                    Text("Dismiss", maxLines = 1)
                                }
                            }
                        }
                    }
                }
            }

            // Manual paste/stage input for offline QR/clipboard/chat exchange
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = pasteDraft,
                    onValueChange = { pasteDraft = it },
                    label = { Text("Stage NXGENE1|S| frame", style = MaterialTheme.typography.labelSmall) },
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("gene_paste_input")
                )
                FilledTonalButton(
                    onClick = {
                        if (pasteDraft.isNotBlank()) {
                            onStageFrame(pasteDraft.trim())
                            pasteDraft = ""
                        }
                    },
                    modifier = Modifier.testTag("gene_stage_button")
                ) {
                    Text("Stage", maxLines = 1)
                }
            }

            if (state.rollbackGenes.isNotEmpty()) {
                OutlinedButton(
                    onClick = onRollbackMerge,
                    modifier = Modifier.testTag("gene_rollback_button")
                ) {
                    Text("Rollback Last Merge (${state.rollbackGenes.size} genes)", maxLines = 1)
                }
            }

            HorizontalDivider()

            // Active compact Genes list with per-gene Opt-In Send toggle & local trial feedback
            state.genes.take(8).forEach { g ->
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.7f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${g.id} · f=${String.format(Locale.US, "%.2f", g.fitness)} · W${g.wins}/F${g.fails}/R${g.reverts}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${g.surface} · ${g.actionOp}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Switch(
                                checked = g.shareOptIn,
                                onCheckedChange = { onToggleShareOptIn(g.id, it) },
                                modifier = Modifier.testTag("gene_optin_${g.id}")
                            )
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedButton(
                                onClick = { onRecordTrial(g.id, GeneOutcome.WIN) },
                                modifier = Modifier.testTag("gene_win_${g.id}")
                            ) { Text("+W", maxLines = 1) }
                            OutlinedButton(
                                onClick = { onRecordTrial(g.id, GeneOutcome.FAIL) },
                                modifier = Modifier.testTag("gene_fail_${g.id}")
                            ) { Text("-F", maxLines = 1) }
                            FilledTonalButton(
                                onClick = { onSendOptInGene(g.id) },
                                enabled = g.shareOptIn && !isAirGapped,
                                modifier = Modifier.testTag("gene_send_${g.id}")
                            ) {
                                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(14.dp))
                                Text(if (isAirGapped) " Air-Gap" else if (g.shareOptIn) " Send" else " Opt-In Off", maxLines = 1)
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Compact live UI tuner modifying `filesDir/ui_manifest.json` instantaneously with zero restart
 * plus a one-tap launcher directly into the app-wide Command Terminal.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LiveUiTunerCard(
    manifest: UiManifest,
    onUpdateUi: (String, String) -> Unit,
    onResetUi: () -> Unit,
    onOpenTerminal: () -> Unit,
    modifier: Modifier = Modifier
) {
    val accents = LocalRoleAccents.current
    var bannerDraft by remember(manifest.statusBanner) { mutableStateOf(manifest.statusBanner) }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Filled.Palette, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                    Text("LIVE UI TUNER", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                }
                FilledTonalButton(
                    onClick = onOpenTerminal,
                    modifier = Modifier.testTag("tuner_open_terminal_button")
                ) {
                    Icon(Icons.Filled.Terminal, contentDescription = null, modifier = Modifier.size(16.dp))
                    Text(" Terminal", maxLines = 1)
                }
            }

            Text(
                text = "ui_manifest.json · ${manifest.themeMode} · ${manifest.accentPreset} · ${manifest.cornerRadiusDp}dp · ${String.format(Locale.US, "%.2f", manifest.fontScale)}x · ${manifest.densityMode}",
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                color = accents.custom
            )

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                UiManifest.VALID_THEMES.forEach { t ->
                    FilterChip(
                        selected = manifest.themeMode == t,
                        onClick = { onUpdateUi("theme", t) },
                        label = { Text(t.replaceFirstChar { it.uppercase() }, maxLines = 1) },
                        modifier = Modifier.testTag("ui_theme_$t")
                    )
                }
                OutlinedButton(
                    onClick = onResetUi,
                    modifier = Modifier.testTag("ui_reset_button")
                ) { Text("Reset", maxLines = 1) }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                UiManifest.VALID_ACCENTS.forEach { a ->
                    FilterChip(
                        selected = manifest.accentPreset == a,
                        onClick = { onUpdateUi("accent", a) },
                        label = { Text(a, maxLines = 1) },
                        modifier = Modifier.testTag("ui_accent_$a")
                    )
                }
            }

            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(8, 14, 20, 28).forEach { r ->
                    FilterChip(
                        selected = manifest.cornerRadiusDp == r,
                        onClick = { onUpdateUi("corners", r.toString()) },
                        label = { Text("${r}dp", maxLines = 1) },
                        modifier = Modifier.testTag("ui_corner_$r")
                    )
                }
                listOf("0.90", "1.00", "1.10", "1.20").forEach { s ->
                    FilterChip(
                        selected = String.format(Locale.US, "%.2f", manifest.fontScale) == s,
                        onClick = { onUpdateUi("fontScale", s) },
                        label = { Text("${s}x", maxLines = 1) },
                        modifier = Modifier.testTag("ui_scale_$s")
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                UiManifest.VALID_DENSITIES.forEach { d ->
                    FilterChip(
                        selected = manifest.densityMode == d,
                        onClick = { onUpdateUi("density", d) },
                        label = { Text(d, maxLines = 1) },
                        modifier = Modifier.testTag("ui_density_$d")
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = bannerDraft,
                    onValueChange = { bannerDraft = it },
                    label = { Text("Live status banner", style = MaterialTheme.typography.labelSmall) },
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("ui_banner_input")
                )
                FilledTonalButton(
                    onClick = { onUpdateUi("banner", bannerDraft.ifBlank { "clear" }) },
                    modifier = Modifier.testTag("ui_banner_apply_button")
                ) { Text("Set", maxLines = 1) }
            }
        }
    }
}

/**
 * Learning Device Auto-Tune Overseer Assistant card — grows locally from real device telemetry
 * and Gene outcomes with explicit 1-tap Apply & Revert.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OverseerAutoTuneCard(
    profile: OverseerTuneProfile,
    proposal: OverseerTuneProposal?,
    onObserveNow: () -> Unit,
    onApplyTune: () -> Unit,
    onRevertTune: () -> Unit,
    onToggleAutoSample: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val accents = LocalRoleAccents.current
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f)),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Filled.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(18.dp))
                    Text("OVERSEER AUTO-TUNE", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                }
                Text(
                    text = "samples=${profile.sampleCount}",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = accents.custom
                )
            }

            Text(
                text = "Active: ${profile.profileName} · maxTok=${profile.targetMaxTokens} · tempΔ=${String.format(Locale.US, "%+.2f", profile.targetTempDelta)} · avgRAM=${profile.avgObservedRamMb}MB",
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily)
            )
            Text(
                text = profile.lastLearnedNote,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Auto-sample telemetry (${profile.autoSampleIntervalSec}s)",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Updates proposal locally — never silently applies",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = profile.autoSampleEnabled,
                    onCheckedChange = onToggleAutoSample,
                    modifier = Modifier.testTag("overseer_auto_sample_switch")
                )
            }

            proposal?.let { p ->
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.8f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Suggested: ${p.recommendedName} (maxTok=${p.targetMaxTokens}, ${p.densityMode}, ${p.meshModeHint})",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(text = p.rationale, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }

            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onObserveNow,
                    modifier = Modifier.testTag("overseer_sample_button")
                ) { Text("Observe Device", maxLines = 1) }
                if (proposal?.differsFromCurrent == true) {
                    Button(
                        onClick = onApplyTune,
                        modifier = Modifier.testTag("overseer_apply_button")
                    ) { Text("Apply Tune", maxLines = 1) }
                }
                if (profile.rollbackProfile != null) {
                    OutlinedButton(
                        onClick = onRevertTune,
                        modifier = Modifier.testTag("overseer_revert_button")
                    ) { Text("Revert", maxLines = 1) }
                }
            }
        }
    }
}
