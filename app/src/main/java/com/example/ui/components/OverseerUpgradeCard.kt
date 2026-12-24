package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.SystemUpdateAlt
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.engine.LocalUpdateRecord
import com.example.engine.OverseerVerdict
import com.example.engine.UpgradeOverseerState
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalRoleAccents

/**
 * Easy Upgrades + Local Overseer card ("correct beside, never over").
 * Stages any `.nexus-update.json` upgrade alongside the pinned stable baseline,
 * computes a transparent stability score & diff, and gives 1-tap Apply / Discard / Rollback.
 */
@Composable
fun OverseerUpgradeCard(
    lastUpdateNote: String,
    updateHistory: List<LocalUpdateRecord>,
    overseerState: UpgradeOverseerState,
    onRunSelfCheck: () -> Unit,
    onImportUpgrade: () -> Unit,
    onExportBundle: () -> Unit,
    onApplyStagedUpgrade: () -> Unit,
    onDiscardStagedUpgrade: () -> Unit,
    onAskLocalGgufOverseer: () -> Unit,
    onPinBaseline: () -> Unit,
    onRollbackBaseline: () -> Unit
) {
    val accents = LocalRoleAccents.current
    val staged = overseerState.stagedCandidate

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, accents.custom.copy(alpha = 0.48f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Filled.Shield, contentDescription = null, tint = accents.custom, modifier = Modifier.size(18.dp))
                    Text("OVERSEER & EASY UPGRADES", style = MaterialTheme.typography.labelMedium, color = accents.custom)
                }
                MetricPill(text = overseerState.baseline.versionLabel, accent = accents.coder)
            }

            Text(
                text = overseerState.lastVerdictNote,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = lastUpdateNote,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            // Baseline controls (always maintain a safe rollback anchor)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = onPinBaseline,
                    modifier = Modifier.weight(1f).testTag("overseer_pin_baseline_button")
                ) {
                    Icon(Icons.Filled.CheckCircle, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Pin Baseline", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                }
                OutlinedButton(
                    onClick = onRollbackBaseline,
                    modifier = Modifier.weight(1f).testTag("overseer_rollback_button")
                ) {
                    Icon(Icons.Filled.History, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Rollback", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                }
            }

            // Staged Upgrade Review ("beside, never over")
            if (staged != null) {
                val verdictAccent = when (staged.verdict) {
                    OverseerVerdict.APPROVE -> accents.custom
                    OverseerVerdict.REVIEW -> accents.coder
                    OverseerVerdict.HOLD -> accents.reasoning
                }
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = verdictAccent.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, verdictAccent.copy(alpha = 0.55f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Icon(
                                    if (staged.verdict == OverseerVerdict.APPROVE) Icons.Filled.CheckCircle else Icons.Filled.Warning,
                                    contentDescription = null,
                                    tint = verdictAccent,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    "STAGED: ${staged.bundle.versionLabel} · ${staged.verdict.label}",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = verdictAccent
                                )
                            }
                            Text(
                                "${staged.score}/100",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                color = verdictAccent
                            )
                        }

                        // Side-by-side "beside, never over" diff
                        staged.diffs.filter { it.changed }.forEach { d ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    d.field,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.width(92.dp),
                                    maxLines = 1
                                )
                                Text(
                                    "${d.baselineValue}  →  ${d.candidateValue}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }

                        staged.reasons.take(4).forEach { r ->
                            Text("• $r", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                            Button(
                                onClick = onApplyStagedUpgrade,
                                modifier = Modifier.weight(1f).testTag("overseer_apply_staged_button")
                            ) {
                                Text(if (staged.verdict == OverseerVerdict.HOLD) "Force Apply" else "Apply Upgrade", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = onDiscardStagedUpgrade,
                                modifier = Modifier.weight(1f).testTag("overseer_discard_staged_button")
                            ) {
                                Text("Keep Baseline", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                            }
                        }
                        OutlinedButton(
                            onClick = onAskLocalGgufOverseer,
                            modifier = Modifier.fillMaxWidth().testTag("overseer_ask_gguf_button")
                        ) {
                            Text("Ask Local GGUF Overseer to Judge", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                        }
                    }
                }
            }

            Button(
                onClick = onRunSelfCheck,
                modifier = Modifier.fillMaxWidth().testTag("self_update_refresh_button")
            ) {
                Icon(Icons.Filled.SystemUpdateAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Run Local Self-Check & Snapshot")
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = onImportUpgrade,
                    modifier = Modifier.weight(1f).testTag("self_update_import_button")
                ) {
                    Text("Stage Upgrade", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                }
                OutlinedButton(
                    onClick = onExportBundle,
                    modifier = Modifier.weight(1f).testTag("self_update_export_button")
                ) {
                    Text("Export Bundle", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                }
            }
            Text(
                text = "Upgrades cover tuning equations, presets, goals & snapshots with SHA-256 checks (never binary .dex/.so/.apk downloads).",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            updateHistory.take(4).forEach { rec ->
                Text(
                    text = "${rec.versionLabel} · ${rec.summary} (${rec.sha256.take(8)})",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
