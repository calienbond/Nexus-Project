package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.EngramDomain
import com.example.data.model.EngramEntity
import com.example.data.model.ModelRole
import com.example.engine.HarmonyPreset
import com.example.engine.HarmonySynthState
import com.example.engine.NcmState
import com.example.ui.components.HarmonySynthCard
import com.example.ui.components.MetricPill
import com.example.ui.components.NcmManifoldCard
import com.example.ui.components.RoleBadge
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalRoleAccents
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EngramsScreen(
    engrams: List<EngramEntity>,
    ncmState: NcmState,
    harmonySynth: HarmonySynthState,
    autoContextEnabled: Boolean,
    isConsolidating: Boolean,
    hasAnyModel: Boolean,
    onToggleAutoContext: (Boolean) -> Unit,
    onToggleNcmAdaptive: (Boolean) -> Unit,
    onSetNcmGain: (Float) -> Unit,
    onSetNcmDepth: (Int) -> Unit,
    onHarmonizeNcm: () -> Unit,
    onToggleHarmonyPlay: () -> Unit,
    onSelectHarmonyPreset: (HarmonyPreset) -> Unit,
    onSetHarmonyVelocityC: (Float) -> Unit,
    onSetHarmonyVolume: (Float) -> Unit,
    onSetHarmonyCoupleNcm: (Boolean) -> Unit,
    onConsolidateWithGguf: () -> Unit,
    onCreateEngram: (title: String, summary: String, domain: EngramDomain, pinned: Boolean) -> Unit,
    onEvolveEngramManually: (engram: EngramEntity, newSummary: String) -> Unit,
    onTogglePin: (EngramEntity) -> Unit,
    onDeleteEngram: (EngramEntity) -> Unit,
    onClearUnpinned: () -> Unit,
    modifier: Modifier = Modifier
) {
    val accents = LocalRoleAccents.current
    var showCreateDialog by remember { mutableStateOf(false) }
    var evolvingTarget by remember { mutableStateOf<EngramEntity?>(null) }
    var selectedDomainFilter by rememberSaveable { mutableStateOf<String?>(null) }

    val filteredEngrams = remember(engrams, selectedDomainFilter) {
        if (selectedDomainFilter == null) engrams
        else engrams.filter { it.domain == selectedDomainFilter }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("engrams_lazy_list"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Live Neural Coupling Manifold (NCM) phase-space visualizer & controls
        item {
            NcmManifoldCard(
                ncmState = ncmState,
                onToggleAdaptive = onToggleNcmAdaptive,
                onSetGain = onSetNcmGain,
                onSetDepth = onSetNcmDepth,
                onHarmonize = onHarmonizeNcm
            )
        }

        // Offline Harmony State Frequency & Relativistic Time-Warp Synth
        item {
            HarmonySynthCard(
                synthState = harmonySynth,
                onTogglePlay = onToggleHarmonyPlay,
                onSelectPreset = onSelectHarmonyPreset,
                onSetVelocityC = onSetHarmonyVelocityC,
                onSetVolume = onSetHarmonyVolume,
                onSetCoupleNcm = onSetHarmonyCoupleNcm
            )
        }

        // Cortex Status & Auto-Awareness Header Card
        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, accents.reasoning.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Timeline,
                                contentDescription = null,
                                tint = accents.reasoning,
                                modifier = Modifier.size(24.dp)
                            )
                            Column {
                                Text("Evolving Engram Cortex", style = MaterialTheme.typography.titleMedium)
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.WifiOff,
                                        contentDescription = null,
                                        tint = accents.custom,
                                        modifier = Modifier.size(12.dp)
                                    )
                                    Text(
                                        text = "${engrams.size} living state${if (engrams.size == 1) "" else "s"} · 100% local",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = accents.custom
                                    )
                                }
                            }
                        }
                        Switch(
                            checked = autoContextEnabled,
                            onCheckedChange = onToggleAutoContext,
                            modifier = Modifier.testTag("engrams_auto_context_switch")
                        )
                    }

                    Text(
                        text = if (autoContextEnabled) {
                            "Contextual awareness ACTIVE: relevant engrams automatically recall, strengthen, and inject into Main, Coder, and Reasoning GGUFs—then evolve after each turn."
                        } else {
                            "Auto-recall paused. Engrams stay saved offline until you re-enable contextual injection."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    if (isConsolidating) {
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth(),
                            color = accents.reasoning
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { showCreateDialog = true },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("engrams_create_button"),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = accents.reasoning,
                                contentColor = Color(0xFF140829)
                            )
                        ) {
                            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Seed Engram")
                        }

                        FilledTonalButton(
                            onClick = onConsolidateWithGguf,
                            enabled = hasAnyModel && !isConsolidating,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("engrams_consolidate_button")
                        ) {
                            Icon(Icons.Filled.AutoFixHigh, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (isConsolidating) "Distilling…" else "GGUF Distill")
                        }
                    }
                }
            }
        }

        // Domain filters
        item {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FilterChip(
                    selected = selectedDomainFilter == null,
                    onClick = { selectedDomainFilter = null },
                    label = { Text("All (${engrams.size})", style = MaterialTheme.typography.labelSmall) }
                )
                EngramDomain.entries.forEach { domain ->
                    val count = engrams.count { it.domain == domain.key }
                    if (count > 0) {
                        FilterChip(
                            selected = selectedDomainFilter == domain.key,
                            onClick = {
                                selectedDomainFilter = if (selectedDomainFilter == domain.key) null else domain.key
                            },
                            label = { Text("${domain.label} ($count)", style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }
            }
        }

        if (filteredEngrams.isEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Hub,
                            contentDescription = null,
                            tint = accents.reasoning,
                            modifier = Modifier.size(34.dp)
                        )
                        Spacer(Modifier.height(10.dp))
                        Text("No Engrams Yet", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "Seed a preference or architecture engram, or chat & forge apps — LocalForge automatically forms and evolves contextual memory states offline.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            items(filteredEngrams, key = { it.id }) { engram ->
                EngramCard(
                    engram = engram,
                    onTogglePin = { onTogglePin(engram) },
                    onEvolve = { evolvingTarget = engram },
                    onDelete = { onDeleteEngram(engram) }
                )
            }

            if (engrams.any { !it.isPinned }) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        OutlinedButton(
                            onClick = onClearUnpinned,
                            modifier = Modifier.testTag("engrams_prune_button")
                        ) {
                            Icon(Icons.Filled.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Prune Unpinned Engrams")
                        }
                    }
                }
            }
        }
    }

    if (showCreateDialog) {
        SeedEngramDialog(
            onDismiss = { showCreateDialog = false },
            onConfirm = { title, summary, domain, pinned ->
                onCreateEngram(title, summary, domain, pinned)
                showCreateDialog = false
            }
        )
    }

    evolvingTarget?.let { target ->
        EvolveEngramDialog(
            engram = target,
            onDismiss = { evolvingTarget = null },
            onConfirm = { newSummary ->
                onEvolveEngramManually(target, newSummary)
                evolvingTarget = null
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EngramCard(
    engram: EngramEntity,
    onTogglePin: () -> Unit,
    onEvolve: () -> Unit,
    onDelete: () -> Unit
) {
    val accents = LocalRoleAccents.current
    val domain = EngramDomain.fromKey(engram.domain)
    val sourceRole = ModelRole.fromKey(engram.sourceRole)
    val accent = when (domain) {
        EngramDomain.USER_PREF -> accents.main
        EngramDomain.PROJECT_STATE, EngramDomain.CODE_PATTERN -> accents.coder
        EngramDomain.ARCHITECTURE, EngramDomain.REASONING_INSIGHT -> accents.reasoning
        EngramDomain.EVOLVING_GOAL -> accents.custom
    }
    var showHistory by rememberSaveable(engram.id) { mutableStateOf(false) }
    val historyLines = remember(engram.stateHistory) {
        engram.stateHistory.lines().filter { it.isNotBlank() }
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(
            1.dp,
            if (engram.isPinned) accent else accent.copy(alpha = 0.28f)
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .weight(1f)
                        .horizontalScroll(rememberScrollState())
                ) {
                    MetricPill(text = domain.label.uppercase(), accent = accent)
                    MetricPill(text = "v${engram.evolutionCount}", accent = accents.custom)
                    RoleBadge(role = sourceRole)
                }
                Row {
                    IconButton(onClick = onTogglePin) {
                        Icon(
                            imageVector = if (engram.isPinned) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                            contentDescription = "Pin engram",
                            tint = if (engram.isPinned) accent else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = onEvolve) {
                        Icon(
                            imageVector = Icons.Filled.Edit,
                            contentDescription = "Evolve engram",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = onDelete) {
                        Icon(
                            imageVector = Icons.Filled.DeleteOutline,
                            contentDescription = stringResource(R.string.cd_delete),
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }

            Text(
                text = engram.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            Text(
                text = engram.summary,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            // Synaptic Strength Bar
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "SYNAPTIC SALIENCE",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "${(engram.salience * 100).roundToInt()}%",
                        style = MaterialTheme.typography.labelSmall,
                        color = accent
                    )
                }
                LinearProgressIndicator(
                    progress = { engram.salience.coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp),
                    color = accent,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHigh
                )
            }

            if (engram.keywords.isNotBlank()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    engram.keywords.split(',').map { it.trim() }.filter { it.isNotBlank() }.take(6).forEach { kw ->
                        MetricPill(text = "#$kw")
                    }
                }
            }

            if (historyLines.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showHistory = !showHistory }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Evolution trace (${historyLines.size} prior state${if (historyLines.size == 1) "" else "s"})",
                        style = MaterialTheme.typography.labelSmall,
                        color = accent
                    )
                    Icon(
                        imageVector = if (showHistory) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(16.dp)
                    )
                }
                AnimatedVisibility(visible = showHistory) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = accents.codeBackground,
                        border = BorderStroke(1.dp, accents.codeBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            historyLines.forEach { snapshot ->
                                Text(
                                    text = snapshot,
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                    color = Color(0xFF94A3B8)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SeedEngramDialog(
    onDismiss: () -> Unit,
    onConfirm: (title: String, summary: String, domain: EngramDomain, pinned: Boolean) -> Unit
) {
    var title by remember { mutableStateOf("") }
    var summary by remember { mutableStateOf("") }
    var domain by remember { mutableStateOf(EngramDomain.USER_PREF) }
    var pinned by remember { mutableStateOf(true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Seed Evolving Engram") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Engram Title") },
                    placeholder = { Text("Offline Coding Style") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = summary,
                    onValueChange = { summary = it },
                    label = { Text("Contextual State") },
                    placeholder = { Text("Always prefer zero-dependency offline Kotlin Compose or vanilla HTML/JS with dark neon themes.") },
                    minLines = 3,
                    maxLines = 5,
                    modifier = Modifier.fillMaxWidth()
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    EngramDomain.entries.forEach { d ->
                        FilterChip(
                            selected = domain == d,
                            onClick = { domain = d },
                            label = { Text(d.label, style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Pin to always inject", style = MaterialTheme.typography.bodySmall)
                    Switch(checked = pinned, onCheckedChange = { pinned = it })
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(title.ifBlank { domain.label }, summary, domain, pinned) },
                enabled = summary.isNotBlank()
            ) {
                Text("Seed")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun EvolveEngramDialog(
    engram: EngramEntity,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var updatedSummary by remember(engram.id) { mutableStateOf(engram.summary) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Evolve '${engram.title}' → v${engram.evolutionCount + 1}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Previous state (v${engram.evolutionCount}) will be preserved in this engram's evolution trace.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = updatedSummary,
                    onValueChange = { updatedSummary = it },
                    label = { Text("Evolved State") },
                    minLines = 3,
                    maxLines = 6,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(updatedSummary) },
                enabled = updatedSummary.isNotBlank()
            ) {
                Text("Evolve")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
