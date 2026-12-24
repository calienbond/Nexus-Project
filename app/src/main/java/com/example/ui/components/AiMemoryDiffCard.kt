package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Difference
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.engine.AgentActionBridge
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalRoleAccents

/**
 * Shared AI Memory Search & Side-by-Side Diff screen so humans and GGUF partners
 * can search engrams, inspect BEFORE vs AFTER snapshots of agent edits, pin/unpin,
 * approve, or revert changes with 1 tap.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AiMemoryDiffCard(
    bundle: EcosystemUiBundle,
    modifier: Modifier = Modifier
) {
    val accents = LocalRoleAccents.current
    var query by remember { mutableStateOf("") }
    var filterIdx by remember { mutableIntStateOf(0) } // 0 = All, 1 = Pinned, 2 = Diffs / Edits

    val filteredEngrams = remember(bundle.engrams, query, filterIdx) {
        val q = query.trim().lowercase()
        bundle.engrams
            .filter { e ->
                (filterIdx != 1 || e.isPinned) &&
                    (q.isBlank() || e.title.lowercase().contains(q) ||
                        e.summary.lowercase().contains(q) ||
                        e.domain.lowercase().contains(q) ||
                        e.sourceRole.lowercase().contains(q))
            }
            .sortedWith(compareByDescending<com.example.data.model.EngramEntity> { it.isPinned }.thenByDescending { it.updatedAt })
    }

    val diffRecords = remember(bundle.agentEcosystem.actionLog, query) {
        val q = query.trim().lowercase()
        bundle.agentEcosystem.actionLog.filter { rec ->
            rec.undoKind.isNotBlank() &&
                (q.isBlank() || rec.detail.lowercase().contains(q) ||
                    rec.actionLabel.lowercase().contains(q) ||
                    rec.roleKey.lowercase().contains(q))
        }
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, accents.coder.copy(alpha = 0.48f)),
        modifier = modifier.fillMaxWidth().testTag("ai_memory_diff_card")
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
                        Icons.Filled.Difference,
                        contentDescription = "Shared AI memory and diff",
                        tint = accents.coder,
                        modifier = Modifier.size(20.dp)
                    )
                    Column {
                        Text(
                            "Shared AI Memory & Diff",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            "Browse, search, approve or revert side-by-side",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                MetricPill(text = "${bundle.engrams.size} mem", accent = accents.coder)
            }

            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                label = { Text("Search memory, role, or diff…") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("memory_diff_search_input")
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                FilterChip(
                    selected = filterIdx == 0,
                    onClick = { filterIdx = 0 },
                    label = { Text("All (${bundle.engrams.size})", style = MaterialTheme.typography.labelSmall) },
                    modifier = Modifier.testTag("memory_filter_all")
                )
                FilterChip(
                    selected = filterIdx == 1,
                    onClick = { filterIdx = 1 },
                    label = { Text("Pinned (${bundle.engrams.count { it.isPinned }})", style = MaterialTheme.typography.labelSmall) },
                    modifier = Modifier.testTag("memory_filter_pinned")
                )
                FilterChip(
                    selected = filterIdx == 2,
                    onClick = { filterIdx = 2 },
                    label = { Text("Pending Diffs (${diffRecords.size})", style = MaterialTheme.typography.labelSmall) },
                    modifier = Modifier.testTag("memory_filter_diffs")
                )
            }

            // Side-by-side BEFORE vs AFTER Diff View for agent edits
            if (filterIdx == 2 || diffRecords.isNotEmpty()) {
                if (diffRecords.isEmpty() && filterIdx == 2) {
                    Text(
                        "No pending agent edit diffs. When a GGUF partner edits, pins, prunes, or updates equations, its BEFORE vs AFTER snapshot appears here for approval or revert.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else if (diffRecords.isNotEmpty()) {
                    Text(
                        "SIDE-BY-SIDE AGENT DIFFS (${diffRecords.size})",
                        style = MaterialTheme.typography.labelSmall,
                        color = accents.reasoning,
                        fontWeight = FontWeight.SemiBold
                    )
                    diffRecords.take(6).forEach { rec ->
                        val beforeEngram = remember(rec.undoSnapshotJson) {
                            if (rec.undoKind.startsWith("ENGRAM")) AgentActionBridge.decodeEngramSnapshot(rec.undoSnapshotJson)
                            else null
                        }
                        val beforeEq = remember(rec.undoSnapshotJson) {
                            if (rec.undoKind == "EQUATION_RESTORE") AgentActionBridge.decodeEquationSnapshot(rec.undoSnapshotJson)
                            else null
                        }
                        val liveMatch = remember(beforeEngram, bundle.engrams) {
                            beforeEngram?.let { b -> bundle.engrams.firstOrNull { it.id == b.id } }
                        }

                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            border = BorderStroke(1.dp, accents.reasoning.copy(alpha = 0.42f)),
                            modifier = Modifier.fillMaxWidth().testTag("memory_diff_item_${rec.id}")
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = "${rec.roleKey} (${rec.modelName}) · ${rec.actionLabel}",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = accents.reasoning
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    // BEFORE column
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Column(modifier = Modifier.padding(8.dp)) {
                                            Text("BEFORE", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                                            val beforeText = when {
                                                beforeEngram != null -> "${beforeEngram.title} (pin=${beforeEngram.isPinned})\n${beforeEngram.summary}"
                                                beforeEq != null -> "temp=${beforeEq.temperatureExpr}\nmax=${beforeEq.maxTokensExpr}\nrep=${beforeEq.repeatPenaltyExpr}"
                                                else -> rec.undoSnapshotJson.take(120)
                                            }
                                            Text(
                                                beforeText,
                                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                                maxLines = 4,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                    // AFTER column
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Column(modifier = Modifier.padding(8.dp)) {
                                            Text("AFTER", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                                            val afterText = when {
                                                liveMatch != null -> "${liveMatch.title} (pin=${liveMatch.isPinned})\n${liveMatch.summary}"
                                                else -> rec.detail
                                            }
                                            Text(
                                                afterText,
                                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                                maxLines = 4,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(
                                        onClick = { bundle.onApproveAgentAction(rec.id) },
                                        modifier = Modifier.weight(1f).testTag("approve_diff_${rec.id}")
                                    ) {
                                        Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Approve", style = MaterialTheme.typography.labelSmall)
                                    }
                                    OutlinedButton(
                                        onClick = { bundle.onRevertAgentAction(rec.id) },
                                        modifier = Modifier.weight(1f).testTag("revert_diff_${rec.id}")
                                    ) {
                                        Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Revert", style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Live Searchable Memory List
            if (filterIdx != 2) {
                if (filteredEngrams.isEmpty()) {
                    Text(
                        "No matching memories yet.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        filteredEngrams.take(10).forEach { e ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "${if (e.isPinned) "PIN · " else ""}${e.title}",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (e.isPinned) accents.custom else MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${e.domain} · ${e.sourceRole} — ${e.summary}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    IconButton(onClick = { bundle.onToggleEngramPin(e) }) {
                                        Icon(
                                            Icons.Filled.PushPin,
                                            contentDescription = if (e.isPinned) "Unpin memory" else "Pin memory",
                                            tint = if (e.isPinned) accents.custom else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    IconButton(onClick = { bundle.onDeleteEngram(e) }) {
                                        Icon(Icons.Filled.Delete, contentDescription = "Delete memory")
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
