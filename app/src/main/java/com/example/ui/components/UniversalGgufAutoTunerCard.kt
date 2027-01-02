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
import androidx.compose.material.icons.automirrored.filled.MergeType
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.engine.GgufFitVerdict
import com.example.engine.MeshFileKind
import com.example.engine.ShardSetStatus
import com.example.engine.StagedMeshFile
import com.example.engine.UniversalAutoTunePlan
import com.example.engine.UniversalFileMeshEngine
import com.example.engine.UniversalFileMeshState
import com.example.ui.VaultBenchmarkState
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalRoleAccents
import java.util.Locale

/**
 * Always-expanded Universal GGUF Auto-Tuner, 7s File Mesh Sync, Split-Shard Stream Merger,
 * Live Tok/s Benchmark History & Wi-Fi APK Share card for GGUF Vault.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun UniversalGgufAutoTunerCard(
    plan: UniversalAutoTunePlan?,
    lastLoadedRung: String?,
    modelCount: Int,
    fileMeshState: UniversalFileMeshState,
    benchmarkState: VaultBenchmarkState = VaultBenchmarkState(),
    shardSets: List<ShardSetStatus> = emptyList(),
    wifiApkUrl: String? = null,
    portalRunning: Boolean = false,
    onPickAnyFiles: () -> Unit,
    onAutoTuneAllModels: () -> Unit,
    onRunBenchmark: () -> Unit = {},
    onToggleAutoSync7s: (Boolean) -> Unit = {},
    onSyncFileMeshNow: () -> Unit = {},
    onPullRemoteMeshFile: (StagedMeshFile) -> Unit = {},
    onMergeShardSet: (ShardSetStatus) -> Unit = {},
    onTogglePortal47880: () -> Unit = {},
    onCopyWifiUrl: (String) -> Unit = {},
    onFeedMeshFileToChat: (StagedMeshFile) -> Unit,
    onRemoveMeshFile: (StagedMeshFile) -> Unit,
    modifier: Modifier = Modifier
) {
    val accents = LocalRoleAccents.current
    val context = LocalContext.current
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
                    Icon(Icons.Filled.Tune, contentDescription = null, tint = verdictColor, modifier = Modifier.size(20.dp))
                    Column {
                        Text(
                            text = "UNIVERSAL GGUF AUTO-TUNER",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = verdictColor
                        )
                        Text(
                            text = "Any LLM · 7s file mesh · Wi-Fi APK share",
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
                        if (!lastLoadedRung.isNullOrBlank()) AutoTunePill("Loaded: $lastLoadedRung")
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
                    text = "Pick any .gguf LLM (Llama, Qwen, Gemma, Mistral, Phi, DeepSeek, SmolLM2, or custom) to auto-detect template, KV-cache RAM, optimal ctx/batch/threads, and fallback ladder.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Primary actions: Multi-file loader + Auto-Tune All + Live Bench
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Button(
                    onClick = onPickAnyFiles,
                    modifier = Modifier.testTag("autotuner_load_any_button")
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
                OutlinedButton(
                    onClick = onRunBenchmark,
                    enabled = modelCount > 0 && !benchmarkState.isBenchmarking,
                    modifier = Modifier.testTag("autotuner_bench_button")
                ) {
                    Icon(Icons.Filled.Speed, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(if (benchmarkState.isBenchmarking) "Benching…" else "Bench", maxLines = 1)
                }
            }

            // Live benchmark history strip
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        text = benchmarkState.lastSummary,
                        fontFamily = JetBrainsMonoFontFamily,
                        style = MaterialTheme.typography.labelSmall,
                        color = accents.coder,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (benchmarkState.entries.size > 1) {
                        val peak = benchmarkState.entries.maxOfOrNull { it.tokensPerSec }?.coerceAtLeast(0.1f) ?: 1f
                        benchmarkState.entries.take(3).forEach { e ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "${e.modelName.take(18)} · ${String.format(Locale.US, "%.1f", e.tokensPerSec)} t/s",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                LinearProgressIndicator(
                                    progress = { (e.tokensPerSec / peak).coerceIn(0f, 1f) },
                                    color = accents.custom,
                                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                    modifier = Modifier.width(64.dp)
                                )
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // Wi-Fi APK Self-Share Portal (:47880/download/nexus.apk)
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                border = BorderStroke(1.dp, (if (portalRunning) accents.custom else MaterialTheme.colorScheme.outlineVariant).copy(alpha = 0.6f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("wifi_apk_share_strip")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        Icons.Filled.Wifi,
                        contentDescription = "Wi-Fi APK share",
                        tint = if (portalRunning) accents.custom else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (portalRunning) "Wi-Fi App Share LIVE (:47880)" else "Share Nexus APK on Wi-Fi",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = wifiApkUrl ?: "Connect to Wi-Fi or turn on hotspot to generate download URL",
                            fontFamily = JetBrainsMonoFontFamily,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (!wifiApkUrl.isNullOrBlank()) {
                        IconButton(
                            onClick = {
                                ClipboardHelper.copyToClipboard(context, "Nexus APK URL", wifiApkUrl)
                                onCopyWifiUrl(wifiApkUrl)
                            },
                            modifier = Modifier.testTag("wifi_apk_copy_button")
                        ) {
                            Icon(Icons.Filled.ContentCopy, contentDescription = "Copy Wi-Fi APK link", modifier = Modifier.size(18.dp))
                        }
                    }
                    Switch(
                        checked = portalRunning,
                        onCheckedChange = { onTogglePortal47880() },
                        modifier = Modifier.testTag("wifi_apk_portal_switch")
                    )
                }
            }

            // Split GGUF Shard Verification & Stream Merge
            if (shardSets.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "SPLIT GGUF SHARDS (${shardSets.size})",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = accents.main
                    )
                    shardSets.forEach { set ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            border = BorderStroke(1.dp, if (set.isComplete) accents.custom.copy(alpha = 0.5f) else MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        text = set.summary,
                                        style = MaterialTheme.typography.labelSmall,
                                        modifier = Modifier.weight(1f)
                                    )
                                    FilledTonalButton(
                                        onClick = { onMergeShardSet(set) },
                                        enabled = set.isComplete && !benchmarkState.isMergingShard,
                                        modifier = Modifier.testTag("shard_merge_${set.baseName}")
                                    ) {
                                        Icon(Icons.AutoMirrored.Filled.MergeType, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text(if (benchmarkState.isMergingShard) "Merging…" else "Merge", maxLines = 1)
                                    }
                                }
                                if (benchmarkState.isMergingShard) {
                                    LinearProgressIndicator(
                                        progress = { benchmarkState.shardMergeProgress },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // Universal File Mesh Queue + 7-Second Auto-Sync Controls
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "STAGED FILE MESH (${fileMeshState.files.size})",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = accents.reasoning
                    )
                    Text(
                        text = if (fileMeshState.autoSync7sEnabled) "7s auto-sync ON · tick #${fileMeshState.syncTickCount}" else "7s auto-sync paused",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    IconButton(
                        onClick = onSyncFileMeshNow,
                        modifier = Modifier.testTag("mesh_files_sync_now_button")
                    ) {
                        Icon(Icons.Filled.Sync, contentDescription = "Sync file mesh now", modifier = Modifier.size(18.dp))
                    }
                    Switch(
                        checked = fileMeshState.autoSync7sEnabled,
                        onCheckedChange = onToggleAutoSync7s,
                        modifier = Modifier.testTag("mesh_files_autosync_switch")
                    )
                }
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
                            border = BorderStroke(1.dp, if (entry.isRemoteManifestOnly) accents.coder.copy(alpha = 0.5f) else MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("mesh_file_row_${entry.sha256Short}")
                        ) {
                            Row(
                                modifier = Modifier.padding(start = 10.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(icon, contentDescription = entry.kind.label, tint = accents.reasoning, modifier = Modifier.size(18.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = entry.fileName,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val origin = if (entry.isRemoteManifestOnly) "peer:${entry.sourcePeerId}" else "local"
                                    Text(
                                        text = "${entry.kind.label} · ${UniversalFileMeshEngine.formatMeshSize(entry.sizeBytes)} · $origin",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (entry.isRemoteManifestOnly && !entry.remoteDownloadUrl.isNullOrBlank()) {
                                    TextButton(
                                        onClick = { onPullRemoteMeshFile(entry) },
                                        modifier = Modifier.testTag("mesh_file_pull_${entry.sha256Short}")
                                    ) {
                                        Icon(Icons.Filled.CloudDownload, contentDescription = null, modifier = Modifier.size(14.dp))
                                        Text(" Pull", style = MaterialTheme.typography.labelSmall)
                                    }
                                } else if (entry.kind == MeshFileKind.KNOWLEDGE_DOC || entry.kind == MeshFileKind.NEXUS_GENE) {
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
                                    Icon(Icons.Filled.DeleteOutline, contentDescription = "Remove ${entry.fileName}", modifier = Modifier.size(18.dp))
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
