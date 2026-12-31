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
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.engine.GgufFitVerdict
import com.example.engine.MeshFileKind
import com.example.engine.StagedMeshFile
import com.example.engine.UniversalAutoTunePlan
import com.example.engine.UniversalFileMeshEngine
import com.example.engine.UniversalFileMeshState
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalRoleAccents

/**
 * Always-expanded Universal GGUF Auto-Tuner & File Mesh loader card for GGUF Vault.
 * Reads real GGUF header math (weights + FP16 KV cache/1K vs live free RAM), shows the
 * automatic progressive fallback ladder, and accepts any LLM or mesh file via zero-permission SAF.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun UniversalGgufAutoTunerCard(
    plan: UniversalAutoTunePlan?,
    lastLoadedRung: String?,
    modelCount: Int,
    fileMeshState: UniversalFileMeshState,
    onPickAnyFiles: () -> Unit,
    onAutoTuneAllModels: () -> Unit,
    onFeedMeshFileToChat: (StagedMeshFile) -> Unit,
    onRemoveMeshFile: (StagedMeshFile) -> Unit,
    modifier: Modifier = Modifier
) {
    val accents = LocalRoleAccents.current
    val verdictColor = when (plan?.verdict) {
        GgufFitVerdict.COMFORTABLE -> accents.custom
        GgufFitVerdict.BALANCED -> accents.coder
        GgufFitVerdict.TIGHT -> accents.main
        GgufFitVerdict.THRASH_RISK -> MaterialTheme.colorScheme.error
        null -> accents.coder
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, verdictColor.copy(alpha = 0.45f)),
        tonalElevation = 2.dp,
        modifier = modifier
            .fillMaxWidth()
            .testTag("autotuner_card")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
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
                    Icon(
                        imageVector = Icons.Filled.Tune,
                        contentDescription = null,
                        tint = verdictColor,
                        modifier = Modifier.size(20.dp)
                    )
                    Column {
                        Text(
                            text = "UNIVERSAL GGUF AUTO-TUNER",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = verdictColor
                        )
                        Text(
                            text = "Load any LLM GGUF or file mesh · zero-permission SAF",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                if (plan != null) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = verdictColor.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, verdictColor.copy(alpha = 0.45f))
                    ) {
                        Text(
                            text = plan.verdict.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = verdictColor,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            // Live RAM / KV-cache / Fallback Ladder plan summary
            if (plan != null) {
                val ramRatio = if (plan.freeRamMb > 0L) {
                    (plan.estimatedPeakRamMb.toFloat() / plan.freeRamMb.toFloat()).coerceIn(0f, 1f)
                } else 0f

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    LinearProgressIndicator(
                        progress = { ramRatio },
                        color = verdictColor,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        text = plan.rationale,
                        fontFamily = JetBrainsMonoFontFamily,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        AutoTunePill("Template: ${plan.promptTemplate.label}")
                        AutoTunePill("Weights: ${plan.weightsRamMb} MB")
                        AutoTunePill("KV: ${plan.kvCacheMbAtCtx} MB")
                        AutoTunePill("Ladder: ${plan.fallbackLadder.size} rungs")
                        if (!lastLoadedRung.isNullOrBlank()) {
                            AutoTunePill("Loaded: $lastLoadedRung")
                        }
                    }
                    if (!plan.warning.isNullOrBlank()) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = plan.warning,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            } else {
                Text(
                    text = "Pick any .gguf LLM (Llama, Qwen, Gemma, Mistral, Phi, DeepSeek, SmolLM2, or custom) to auto-detect its chat template, KV-cache RAM cost, optimal ctx/batch/threads, and a safe fallback ladder.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Primary actions: Multi-file Universal Loader + One-tap Auto-Tune All
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onPickAnyFiles,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("autotuner_load_any_button")
                ) {
                    Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Load Any LLM / Mesh", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                FilledTonalButton(
                    onClick = onAutoTuneAllModels,
                    enabled = modelCount > 0,
                    modifier = Modifier.testTag("autotuner_tune_all_button")
                ) {
                    Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Tune All", maxLines = 1)
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // Universal File Mesh Queue (non-GGUF weights, split shards, genes, docs, archives, binaries)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "STAGED FILE MESH (${fileMeshState.files.size})",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = accents.reasoning
                )
                Text(
                    text = "beside, never over",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Text(
                text = fileMeshState.lastAction,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            if (fileMeshState.files.isEmpty()) {
                Text(
                    text = "No extra mesh files staged yet. Drop .gguf shards, .safetensors, .onnx, .pte, .nxgene, JSON, MD, TXT, CSV, PDF, or ZIP files anytime.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    fileMeshState.files.take(6).forEach { entry ->
                        val icon = when (entry.kind) {
                            MeshFileKind.GGUF_LLM, MeshFileKind.GGUF_SHARD, MeshFileKind.WEIGHT_CONTAINER -> Icons.Filled.Memory
                            MeshFileKind.GGUF_MMPROJ -> Icons.Filled.Visibility
                            else -> Icons.Filled.Description
                        }
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("mesh_file_row_${entry.sha256Short}")
                        ) {
                            Row(
                                modifier = Modifier.padding(start = 10.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = icon,
                                    contentDescription = entry.kind.label,
                                    tint = accents.reasoning,
                                    modifier = Modifier.size(18.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = entry.fileName,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${entry.kind.label} · ${UniversalFileMeshEngine.formatMeshSize(entry.sizeBytes)} · sha:${entry.sha256Short}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (entry.kind == MeshFileKind.KNOWLEDGE_DOC || entry.kind == MeshFileKind.NEXUS_GENE) {
                                    TextButton(
                                        onClick = { onFeedMeshFileToChat(entry) },
                                        modifier = Modifier.testTag("mesh_file_feed_${entry.sha256Short}")
                                    ) {
                                        Text("Feed", style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                                IconButton(
                                    onClick = { onRemoveMeshFile(entry) },
                                    modifier = Modifier.testTag("mesh_file_remove_${entry.sha256Short}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.DeleteOutline,
                                        contentDescription = "Remove ${entry.fileName}",
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                    if (fileMeshState.files.size > 6) {
                        Text(
                            text = "+${fileMeshState.files.size - 6} more staged in filesDir/universal_file_mesh/",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AutoTunePill(text: String) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest
    ) {
        Text(
            text = text,
            fontFamily = JetBrainsMonoFontFamily,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
        )
    }
}
