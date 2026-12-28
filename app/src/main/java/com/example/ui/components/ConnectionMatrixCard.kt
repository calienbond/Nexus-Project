package com.example.ui.components

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Podcasts
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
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
import com.example.engine.ConnectivityFabricSnapshot
import com.example.engine.FabricPathStatus
import com.example.engine.PowerPrivacyMode
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalRoleAccents

/**
 * Unified Multi-Path Resilience Dashboard & One-Tap "Maximize Connections" controller.
 * Displays strictly honest real-time status across all 13 independent Nexus fabrics without faking
 * servers, internet uplinks, or paid cloud links.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ConnectionMatrixCard(
    snapshot: ConnectivityFabricSnapshot,
    powerMode: PowerPrivacyMode,
    onMaximizeConnections: () -> Unit,
    onPulseAllPaths: () -> Unit,
    onSelectPowerMode: (PowerPrivacyMode) -> Unit,
    modifier: Modifier = Modifier
) {
    val accents = LocalRoleAccents.current
    val scoreColor = when {
        snapshot.resilienceScore >= 80 -> accents.custom
        snapshot.resilienceScore >= 50 -> accents.coder
        else -> accents.reasoning
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, scoreColor.copy(alpha = 0.5f)),
        modifier = modifier.fillMaxWidth().testTag("connection_matrix_card")
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Filled.Hub, contentDescription = null, tint = scoreColor, modifier = Modifier.size(20.dp))
                    Column {
                        Text(
                            "MULTI-PATH FABRIC · ${snapshot.activePathCount}/${snapshot.totalPathCount} UP",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = scoreColor
                        )
                        Text(
                            "Best route: ${snapshot.bestRouteLabel} · Queue: ${snapshot.totalQueuedRelays}",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                MetricPill(text = "${snapshot.resilienceScore}%", accent = scoreColor)
            }

            LinearProgressIndicator(
                progress = { (snapshot.resilienceScore / 100f).coerceIn(0f, 1f) },
                color = scoreColor,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                modifier = Modifier.fillMaxWidth()
            )

            Text(
                snapshot.note,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Text(
                "Chain: ${snapshot.linkChainLabel}",
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                color = accents.main,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            // 6 live path status tiles (2 equal-width columns per row)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                snapshot.paths.chunked(2).forEach { pair ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        pair.forEach { path ->
                            val pathAccent = when (path.status) {
                                FabricPathStatus.ACTIVE -> accents.custom
                                FabricPathStatus.LOCAL_ONLY -> accents.coder
                                FabricPathStatus.STANDBY -> MaterialTheme.colorScheme.onSurfaceVariant
                                FabricPathStatus.DORMANT -> MaterialTheme.colorScheme.outline
                                FabricPathStatus.MUTED -> accents.reasoning
                            }
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                border = BorderStroke(1.dp, pathAccent.copy(alpha = 0.35f)),
                                modifier = Modifier.weight(1f)
                            ) {
                                Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        path.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        "${path.status.label} · ${path.detail}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = pathAccent,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }

            // One-tap Maximize & Multi-Path Capability Pulse
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onMaximizeConnections,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("maximize_connections_button")
                ) {
                    Icon(Icons.Filled.Bolt, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Maximize All", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                }
                OutlinedButton(
                    onClick = onPulseAllPaths,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("pulse_all_paths_button")
                ) {
                    Icon(Icons.Filled.Podcasts, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Pulse Freewifi", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                }
            }

            // Quick cadence switch (Turbo 12s / Balanced 20s / Quiet 90s)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                PowerPrivacyMode.entries.forEach { mode ->
                    FilterChip(
                        selected = powerMode == mode,
                        onClick = { onSelectPowerMode(mode) },
                        label = {
                            Text(
                                "${mode.label} (${mode.intervalSec}s)",
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1
                            )
                        },
                        modifier = Modifier.testTag("fabric_mode_${mode.name.lowercase()}")
                    )
                }
            }
        }
    }
}
