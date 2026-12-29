package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.HealthAndSafety
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.ModelRole
import com.example.engine.AgentCapability
import com.example.engine.WatchdogHealth
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalRoleAccents
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Clean, professional panel for:
 * 1) Persistent Auto-Connect & Mesh Watchdog (thermal/RAM-aware, optional auto-apply Overseer config updates).
 * 2) AI & Human Cultivation Partners — per-role (Main, Coder, Reasoning, Custom/Thinker) full context
 *    feeding, granular toggleable/revocable permissions (all ON by default), and 1-tap revert audit log.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AiPartnersAndWatchdogCard(
    bundle: EcosystemUiBundle,
    modifier: Modifier = Modifier
) {
    val accents = LocalRoleAccents.current
    val watchdog = bundle.watchdogState
    val eco = bundle.agentEcosystem
    val timeFmt = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }
    val expandedRoles = remember { mutableStateMapOf<String, Boolean>(ModelRole.CODER.key to true) }

    val healthAccent = when (watchdog.health) {
        WatchdogHealth.HEALTHY -> accents.custom
        WatchdogHealth.RECOVERING -> accents.coder
        WatchdogHealth.THROTTLED -> accents.reasoning
        WatchdogHealth.STANDBY -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // ── 1. Auto-Connect & Mesh Watchdog ──────────────────────────────────
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            border = BorderStroke(1.dp, healthAccent.copy(alpha = 0.48f)),
            modifier = Modifier.fillMaxWidth().testTag("watchdog_card")
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            Icons.Filled.HealthAndSafety,
                            contentDescription = "Mesh watchdog",
                            tint = healthAccent,
                            modifier = Modifier.size(20.dp)
                        )
                        Column {
                            Text(
                                "Auto-Connect & Watchdog",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                "Keeps :47470, :47801 & queue alive",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    MetricPill(text = watchdog.health.label, accent = healthAccent)
                }

                Text(
                    text = watchdog.lastActionNote,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface
                )

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    val fallenCount = watchdog.fallenNodes.count {
                        it.status == com.example.engine.NodeLinkStatus.FALLEN ||
                            it.status == com.example.engine.NodeLinkStatus.RECONNECTING
                    }
                    MetricPill(text = "Checks: ${watchdog.totalChecks}", accent = accents.coder)
                    MetricPill(text = "Recoveries: ${watchdog.totalRecoveries}", accent = accents.main)
                    MetricPill(
                        text = if (fallenCount > 0) "Fallen: $fallenCount" else "All Nodes Up",
                        accent = if (fallenCount > 0) accents.reasoning else accents.custom
                    )
                    MetricPill(text = "${watchdog.intervalSeconds}s cadence", accent = accents.custom)
                }

                // One-Tap Battery & Privacy Mode Switch
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        "BATTERY & PRIVACY MODE",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        com.example.engine.PowerPrivacyMode.entries.forEach { mode ->
                            FilterChip(
                                selected = watchdog.powerPrivacyMode == mode,
                                onClick = { bundle.onSelectPowerPrivacyMode(mode) },
                                label = { Text(mode.label, style = MaterialTheme.typography.labelSmall, maxLines = 1) },
                                modifier = Modifier.testTag("power_privacy_mode_${mode.name.lowercase()}")
                            )
                        }
                    }
                    Text(
                        text = watchdog.powerPrivacyMode.summary,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Watchdog Active", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                        Text(
                            "Thermal/RAM aware · respects Android Doze caps",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = watchdog.enabled,
                        onCheckedChange = bundle.onToggleWatchdogEnabled,
                        modifier = Modifier.testTag("watchdog_enabled_switch")
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Auto-Apply Approved Updates", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                        Text(
                            "Applies only Overseer-approved config/equation bundles (no raw DEX/APK)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = watchdog.autoApplyApprovedConfigUpdates,
                        onCheckedChange = bundle.onToggleWatchdogAutoApply,
                        modifier = Modifier.testTag("watchdog_auto_apply_switch")
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Auto-Reconnect Fallen Nodes", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                        Text(
                            "Backoff probes (15s–5m) for stale mesh, gateway, GibberLink & Open AI nodes",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = watchdog.autoReconnectFallenNodes,
                        onCheckedChange = bundle.onToggleWatchdogAutoReconnectFallen,
                        modifier = Modifier.testTag("watchdog_auto_fallen_switch")
                    )
                }

                if (watchdog.fallenNodes.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            "FALLEN & RECOVERING NODES (${watchdog.fallenNodes.size})",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        watchdog.fallenNodes.take(6).forEach { node ->
                            val nodeAccent = when (node.status) {
                                com.example.engine.NodeLinkStatus.RECOVERED -> accents.custom
                                com.example.engine.NodeLinkStatus.RECONNECTING -> accents.coder
                                com.example.engine.NodeLinkStatus.FALLEN -> accents.reasoning
                                com.example.engine.NodeLinkStatus.ONLINE -> accents.custom
                            }
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier.fillMaxWidth().testTag("fallen_node_${node.key}")
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            "${node.label} · ${node.status.label}",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = nodeAccent,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            "${node.kind.label} · tries ${node.attempts}/${node.maxAutoAttempts} · ${node.note}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    if (node.status != com.example.engine.NodeLinkStatus.RECOVERED) {
                                        OutlinedButton(
                                            onClick = { bundle.onReconnectFallenNodeNow(node.key) },
                                            modifier = Modifier.testTag("reconnect_node_${node.key}")
                                        ) {
                                            Text("Reconnect", style = MaterialTheme.typography.labelSmall)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                Button(
                    onClick = bundle.onRunWatchdogNow,
                    modifier = Modifier.fillMaxWidth().testTag("watchdog_check_now_button")
                ) {
                    Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Run Watchdog Check Now")
                }

                if (watchdog.recentEvents.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            "RECENT WATCHDOG LOG",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        watchdog.recentEvents.take(4).forEach { ev ->
                            Text(
                                text = "${timeFmt.format(Date(ev.timestampMs))} [${ev.category}] ${ev.message}",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        // ── 2. AI & Human Cultivation Partners ───────────────────────────────
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            border = BorderStroke(1.dp, accents.main.copy(alpha = 0.45f)),
            modifier = Modifier.fillMaxWidth().testTag("ai_partners_card")
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            Icons.Filled.AutoAwesome,
                            contentDescription = "AI partners",
                            tint = accents.main,
                            modifier = Modifier.size(20.dp)
                        )
                        Column {
                            Text(
                                "AI & Human Cultivation Partners",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                "Full context, code pathways & reversible permissions",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                Text(
                    text = eco.lastActionNote,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                // Friendly 1-tap cultivation quick prompts for humans & AI partners
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    FilterChip(
                        selected = false,
                        onClick = { bundle.onFeedFullContextToChat("@coder") },
                        label = { Text("Audit App & Mesh", style = MaterialTheme.typography.labelSmall) },
                        modifier = Modifier.testTag("quick_prompt_audit_mesh")
                    )
                    FilterChip(
                        selected = false,
                        onClick = { bundle.onFeedFullContextToChat("@reason") },
                        label = { Text("Prune & Pin Memory", style = MaterialTheme.typography.labelSmall) },
                        modifier = Modifier.testTag("quick_prompt_prune_pin")
                    )
                    FilterChip(
                        selected = false,
                        onClick = { bundle.onFeedFullContextToChat("@custom") },
                        label = { Text("Thinker Check-In", style = MaterialTheme.typography.labelSmall) },
                        modifier = Modifier.testTag("quick_prompt_thinker")
                    )
                }

                ModelRole.entries.forEach { role ->
                    val roleAccent = when (role) {
                        ModelRole.MAIN -> accents.main
                        ModelRole.CODER -> accents.coder
                        ModelRole.REASONING -> accents.reasoning
                        ModelRole.CUSTOM -> accents.custom
                    }
                    val profile = eco.profileFor(role.key)
                    val slotModel = bundle.models.firstOrNull { it.role.equals(role.key, ignoreCase = true) }
                    val isExpanded = expandedRoles[role.key] == true
                    val rolePrefix = when (role) {
                        ModelRole.CODER -> "@coder"
                        ModelRole.REASONING -> "@reason"
                        ModelRole.CUSTOM -> "@custom"
                        ModelRole.MAIN -> ""
                    }

                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(1.dp, roleAccent.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth().testTag("partner_slot_${role.key.lowercase()}")
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "${role.label} Slot",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = roleAccent
                                    )
                                    Text(
                                        text = slotModel?.displayName ?: "No GGUF assigned yet (add in Vault)",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                MetricPill(
                                    text = "${profile.granted.size}/${AgentCapability.entries.size} perms",
                                    accent = roleAccent
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = { bundle.onFeedFullContextToChat(rolePrefix) },
                                    modifier = Modifier.weight(1f).testTag("feed_context_${role.key.lowercase()}")
                                ) {
                                    Text(
                                        "Feed Full Context",
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1
                                    )
                                }
                                OutlinedButton(
                                    onClick = { expandedRoles[role.key] = !isExpanded },
                                    modifier = Modifier.testTag("toggle_perms_${role.key.lowercase()}")
                                ) {
                                    Icon(
                                        if (isExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                        contentDescription = "Toggle permissions",
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text("Perms", style = MaterialTheme.typography.labelSmall)
                                }
                            }

                            AnimatedVisibility(visible = isExpanded) {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        AgentCapability.entries.forEach { cap ->
                                            val granted = profile.has(cap)
                                            FilterChip(
                                                selected = granted,
                                                onClick = { bundle.onToggleAgentCapability(role.key, cap) },
                                                label = {
                                                    Text(
                                                        cap.label,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        maxLines = 1
                                                    )
                                                },
                                                modifier = Modifier.testTag("perm_${role.key.lowercase()}_${cap.name.lowercase()}")
                                            )
                                        }
                                    }
                                    if (profile.granted.size < AgentCapability.entries.size) {
                                        TextButton(
                                            onClick = { bundle.onGrantAllAgentCapabilities(role.key) },
                                            modifier = Modifier.testTag("grant_all_${role.key.lowercase()}")
                                        ) {
                                            Icon(Icons.Filled.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Grant All Reversible Permissions")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Reversible Action Audit Log
                Spacer(Modifier.height(2.dp))
                Text(
                    "REVERSIBLE AGENT ACTION LOG (${eco.actionLog.size})",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (eco.actionLog.isEmpty()) {
                    Text(
                        "No partner edits yet. Feed Full Context to any GGUF slot and it can pin, edit, add, prune unpinned memory, tune equations, or stage update notes.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        eco.actionLog.take(8).forEach { rec ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "${rec.roleKey} · ${rec.actionLabel}",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (rec.applied) accents.custom else accents.reasoning
                                        )
                                        Text(
                                            text = rec.detail,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    if (rec.undoKind.isNotBlank()) {
                                        OutlinedButton(
                                            onClick = { bundle.onRevertAgentAction(rec.id) },
                                            modifier = Modifier.testTag("revert_action_${rec.id}")
                                        ) {
                                            Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = "Revert", modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Revert", style = MaterialTheme.typography.labelSmall)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
