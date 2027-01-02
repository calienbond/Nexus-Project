package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.rememberCoroutineScope
import com.example.R
import com.example.data.model.CatalogGgufModel
import com.example.data.model.CuratedGgufCatalog
import com.example.data.model.GgufModelEntity
import com.example.data.model.ModelRole
import com.example.engine.EngineStatus
import com.example.engine.GgufInspectionResult
import com.example.engine.GgufTaskRouter
import com.example.engine.MmprojVisionSlot
import com.example.engine.RamTelemetry
import com.example.engine.TransferProgress
import com.example.ui.components.ClipboardHelper
import com.example.ui.components.MetricPill
import com.example.ui.components.RoleBadge
import com.example.ui.components.formatBytes
import com.example.ui.theme.LocalRoleAccents
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun GgufVaultScreen(
    models: List<GgufModelEntity>,
    engineStatus: EngineStatus,
    ramTelemetry: RamTelemetry,
    transfers: Map<String, TransferProgress>,
    onImportLocalUri: (android.net.Uri, ModelRole?) -> Unit,
    onDownloadCatalog: (CatalogGgufModel) -> Unit,
    onDownloadCustomUrl: (url: String, name: String, role: ModelRole) -> Unit,
    onCancelTransfer: (String) -> Unit,
    onAssignRole: (GgufModelEntity, ModelRole, String) -> Unit,
    onUpdateModelConfig: (GgufModelEntity) -> Unit,
    onPreloadModel: (GgufModelEntity) -> Unit,
    onUnloadEngine: () -> Unit,
    onDeleteModel: (GgufModelEntity) -> Unit,
    onInspectModel: suspend (GgufModelEntity) -> GgufInspectionResult,
    mmprojSlot: MmprojVisionSlot? = null,
    onImportMmprojUri: (android.net.Uri) -> Unit = {},
    onClearMmproj: () -> Unit = {},
    onOpenProductExport: () -> Unit = {},
    onApplyOptimizationProfile: (com.example.engine.CompanionOptimizationProfile) -> Unit = {},
    discoveredSeedManifests: List<com.example.engine.SeedManifest> = emptyList(),
    chunkTransfer: com.example.engine.ChunkTransferSession? = null,
    onPauseChunkPull: () -> Unit = {},
    onCancelChunkPull: () -> Unit = {},
    onQueryNetworkSeeds: () -> Unit = {},
    universalAutoTunePlan: com.example.engine.UniversalAutoTunePlan? = null,
    lastLoadedRungLabel: String? = null,
    fileMeshState: com.example.engine.UniversalFileMeshState = com.example.engine.UniversalFileMeshState(),
    benchmarkState: com.example.ui.VaultBenchmarkState = com.example.ui.VaultBenchmarkState(),
    shardSets: List<com.example.engine.ShardSetStatus> = emptyList(),
    wifiApkUrl: String? = null,
    portalRunning: Boolean = false,
    onImportAnyMeshUris: (List<android.net.Uri>) -> Unit = {},
    onAutoTuneAllModels: () -> Unit = {},
    onRunBenchmark: () -> Unit = {},
    onToggleAutoSync7s: (Boolean) -> Unit = {},
    onSyncFileMeshNow: () -> Unit = {},
    onPullRemoteMeshFile: (com.example.engine.StagedMeshFile) -> Unit = {},
    onMergeShardSet: (com.example.engine.ShardSetStatus) -> Unit = {},
    onTogglePortal47880: () -> Unit = {},
    onCopyWifiUrl: (String) -> Unit = {},
    onFeedMeshFileToChat: (com.example.engine.StagedMeshFile) -> Unit = {},
    onRemoveMeshFile: (com.example.engine.StagedMeshFile) -> Unit = {},
    onNotify: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val accents = LocalRoleAccents.current
    val scope = rememberCoroutineScope()
    var pendingImportRole by remember { mutableStateOf<ModelRole?>(null) }
    var showCatalogSheet by remember { mutableStateOf(false) }
    var showCustomUrlDialog by remember { mutableStateOf(false) }
    var editingModel by remember { mutableStateOf<GgufModelEntity?>(null) }
    var inspectedPair by remember { mutableStateOf<Pair<GgufModelEntity, GgufInspectionResult>?>(null) }

    val safPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            onImportLocalUri(uri, pendingImportRole)
        }
        pendingImportRole = null
    }

    val mmprojPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            onImportMmprojUri(uri)
        }
    }

    val anyFileMeshPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            onImportAnyMeshUris(uris)
        }
    }

    val loadedModelId = when (engineStatus) {
        is EngineStatus.Ready -> engineStatus.modelId
        is EngineStatus.Generating -> engineStatus.modelId
        else -> null
    }

    val vaultCtx = LocalContext.current

    fun LazyListScope.addVaultControlPane() {
        // RAM + Offline engine telemetry card
        item {
            EngineRamTelemetryCard(
                engineStatus = engineStatus,
                ramTelemetry = ramTelemetry,
                onUnloadEngine = onUnloadEngine
            )
        }

        // Action row: Import local .gguf (offline SAF) + Download Catalog + Direct URL
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = {
                        pendingImportRole = null
                        safPicker.launch(arrayOf("*/*"))
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("vault_import_button")
                ) {
                    Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.vault_import_gguf), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }

                FilledTonalButton(
                    onClick = { showCatalogSheet = true },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("vault_catalog_button")
                ) {
                    Icon(Icons.Filled.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.vault_download_catalog), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }

                OutlinedButton(
                    onClick = { showCustomUrlDialog = true },
                    modifier = Modifier.testTag("vault_custom_url_button"),
                    contentPadding = PaddingValues(horizontal = 12.dp)
                ) {
                    Icon(Icons.Filled.Link, contentDescription = stringResource(R.string.vault_custom_url), modifier = Modifier.size(18.dp))
                }
            }
        }

        // Always-expanded Universal GGUF Auto-Tuner & File Mesh loader
        item {
            com.example.ui.components.UniversalGgufAutoTunerCard(
                plan = universalAutoTunePlan,
                lastLoadedRung = lastLoadedRungLabel,
                modelCount = models.size,
                fileMeshState = fileMeshState,
                benchmarkState = benchmarkState,
                shardSets = shardSets,
                wifiApkUrl = wifiApkUrl,
                portalRunning = portalRunning,
                onPickAnyFiles = { anyFileMeshPicker.launch(arrayOf("*/*")) },
                onAutoTuneAllModels = onAutoTuneAllModels,
                onRunBenchmark = onRunBenchmark,
                onToggleAutoSync7s = onToggleAutoSync7s,
                onSyncFileMeshNow = onSyncFileMeshNow,
                onPullRemoteMeshFile = onPullRemoteMeshFile,
                onMergeShardSet = onMergeShardSet,
                onTogglePortal47880 = onTogglePortal47880,
                onCopyWifiUrl = onCopyWifiUrl,
                onFeedMeshFileToChat = onFeedMeshFileToChat,
                onRemoveMeshFile = onRemoveMeshFile
            )
        }

        // Export / Restore full product + modified GGUF configs + version iterations
        item {
            OutlinedButton(
                onClick = onOpenProductExport,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("vault_export_product_button")
            ) {
                Icon(Icons.Filled.SaveAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.vault_export_product))
            }
        }

        // Custom GGUF Optimization Profiles Drawer + Live Phone AI GGUF Feed Stream
        item {
            val ctx = vaultCtx
            var profilesExpanded by remember { mutableStateOf(false) }
            var feedExpanded by remember { mutableStateOf(false) }
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, accents.coder.copy(alpha = 0.40f)),
                modifier = Modifier.fillMaxWidth().testTag("vault_profiles_feed_card")
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "AUTO-TUNE PROFILES & GGUF STREAM",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = accents.coder
                            )
                            Text(
                                "Any imported GGUF auto-tunes to this phone & gets the freer companion prompt.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { profilesExpanded = !profilesExpanded },
                            modifier = Modifier.weight(1f).testTag("vault_toggle_profiles_drawer")
                        ) {
                            Text(if (profilesExpanded) "Hide Profiles" else "Profile Drawer", maxLines = 1, style = MaterialTheme.typography.labelSmall)
                        }
                        FilledTonalButton(
                            onClick = { feedExpanded = !feedExpanded },
                            modifier = Modifier.weight(1f).testTag("vault_toggle_gguf_feed")
                        ) {
                            Text(if (feedExpanded) "Hide Stream" else "GGUF Feed", maxLines = 1, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    if (profilesExpanded) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            com.example.engine.DeviceAutoTuner.OPTIMIZATION_PROFILES.forEach { profile ->
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                "${profile.label} · ${profile.badge}",
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            Text(
                                                profile.summary,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        Button(
                                            onClick = { onApplyOptimizationProfile(profile) },
                                            modifier = Modifier.testTag("vault_apply_profile_${profile.id}")
                                        ) {
                                            Text("Apply", style = MaterialTheme.typography.labelSmall)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (feedExpanded) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                "Online Phone AI GGUF Stream (free open weights)",
                                style = MaterialTheme.typography.labelSmall,
                                color = accents.custom
                            )
                            com.example.engine.DeviceAutoTuner.PHONE_GGUF_FEED_LINKS.forEach { link ->
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(link.title, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                                            Text(link.subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                        OutlinedButton(
                                            onClick = {
                                                runCatching {
                                                    val intent = android.content.Intent(
                                                        android.content.Intent.ACTION_VIEW,
                                                        android.net.Uri.parse(link.url)
                                                    )
                                                    ctx.startActivity(intent)
                                                }.onFailure {
                                                    onNotify("Could not open browser for ${link.title}")
                                                }
                                            },
                                            modifier = Modifier.testTag("vault_feed_open_${link.id}")
                                        ) {
                                            Text("Open", style = MaterialTheme.typography.labelSmall)
                                        }
                                    }
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "Mesh GGUF Seed Feed (${discoveredSeedManifests.size})",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = accents.reasoning
                                )
                                TextButton(onClick = onQueryNetworkSeeds) {
                                    Text("Scan Mesh", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                            if (discoveredSeedManifests.isEmpty()) {
                                Text(
                                    "No peer FBSEED1 manifests heard yet — tap Scan Mesh while LAN mesh is running.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else {
                                discoveredSeedManifests.forEach { m ->
                                    Text(
                                        "• ${m.filename} (${m.totalChunks} chunks, ${m.expectedSha256.take(10)}…) from ${m.seederAnonId}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                            if (chunkTransfer != null && chunkTransfer.status != com.example.engine.ChunkTransferSession.TransferStatus.IDLE) {
                                Text(
                                    "Chunk pull: ${chunkTransfer.manifest.filename.ifBlank { "seed" }} · ${chunkTransfer.status.label} · ${chunkTransfer.verifiedChunks.size}/${chunkTransfer.manifest.totalChunks}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = accents.coder
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    TextButton(onClick = onPauseChunkPull) { Text("Pause", style = MaterialTheme.typography.labelSmall) }
                                    TextButton(onClick = onCancelChunkPull) { Text("Cancel", style = MaterialTheme.typography.labelSmall) }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Active transfers (downloads or SAF imports)
        if (transfers.isNotEmpty()) {
            items(transfers.values.toList(), key = { it.id }) { progress ->
                TransferProgressCard(
                    progress = progress,
                    onCancel = { onCancelTransfer(progress.id) }
                )
            }
        }
    }

    fun LazyListScope.addVaultLibraryPane() {
        // 3 Primary Specialist Slots: MAIN, CODER, REASONING
        item {
            Text(
                text = stringResource(R.string.vault_active_slots).uppercase(),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                listOf(ModelRole.MAIN, ModelRole.CODER, ModelRole.REASONING).forEach { slotRole ->
                    val assigned = GgufTaskRouter.findModelForRole(slotRole, models)
                    SpecialistSlotCard(
                        role = slotRole,
                        assignedModel = assigned,
                        isLoadedInRam = assigned != null && assigned.id == loadedModelId,
                        onImportForSlot = {
                            pendingImportRole = slotRole
                            safPicker.launch(arrayOf("*/*"))
                        },
                        onLoadNow = { assigned?.let(onPreloadModel) }
                    )
                }
            }
        }

        // mmproj Vision Projector Slot (catalog & binary header inspect for multimodal GGUFs)
        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, accents.custom.copy(alpha = 0.35f)),
                modifier = Modifier.fillMaxWidth().testTag("mmproj_slot_card")
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Filled.Visibility, contentDescription = null, tint = accents.custom, modifier = Modifier.size(18.dp))
                            Text("MMPROJ VISION SLOT", style = MaterialTheme.typography.labelMedium, color = accents.custom)
                        }
                        if (mmprojSlot != null) {
                            TextButton(onClick = onClearMmproj) { Text("Clear") }
                        }
                    }
                    if (mmprojSlot != null) {
                        Text(mmprojSlot.fileName, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            "${formatBytes(mmprojSlot.sizeBytes)} · ${mmprojSlot.architecture} · ${mmprojSlot.quantization} · ${mmprojSlot.tensorCount} tensors",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Text(
                            "No mmproj projector loaded yet. Import an mmproj-*.gguf file to inspect and stage vision weights alongside your model.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        "On-device Llamatik 1.10.1 executes text-only inference; active chat images/PDFs/videos use local decoders + Visual Photo Lab telemetry. Imported mmproj files are validated and staged for multimodal builds/export.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(
                        onClick = { mmprojPicker.launch(arrayOf("*/*")) },
                        modifier = Modifier.fillMaxWidth().testTag("vault_import_mmproj_button")
                    ) {
                        Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (mmprojSlot == null) "Import mmproj .gguf" else "Replace mmproj .gguf")
                    }
                }
            }
        }

        // Full Local GGUF Library
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "${stringResource(R.string.vault_installed_models).uppercase()} (${models.size})",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Icon(Icons.Filled.WifiOff, contentDescription = null, tint = accents.custom, modifier = Modifier.size(14.dp))
                    Text("Offline ready", style = MaterialTheme.typography.labelSmall, color = accents.custom)
                }
            }
        }

        if (models.isEmpty()) {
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
                            imageVector = Icons.Filled.Memory,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(34.dp)
                        )
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = stringResource(R.string.vault_empty_library),
                            style = MaterialTheme.typography.titleMedium
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = stringResource(R.string.vault_empty_library_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            items(models, key = { it.id }) { model ->
                GgufLibraryCard(
                    model = model,
                    isLoadedInRam = model.id == loadedModelId,
                    onAssignRole = { role -> onAssignRole(model, role, model.customRoleTag) },
                    onPreload = { onPreloadModel(model) },
                    onInspect = {
                        scope.launch {
                            val result = onInspectModel(model)
                            inspectedPair = model to result
                        }
                    },
                    onConfigure = { editingModel = model },
                    onDelete = { onDeleteModel(model) }
                )
            }
        }
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        if (maxWidth >= 720.dp) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("vault_adaptive_split_layout")
            ) {
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    contentPadding = PaddingValues(start = 16.dp, top = 16.dp, bottom = 16.dp, end = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    addVaultControlPane()
                }
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    contentPadding = PaddingValues(start = 8.dp, top = 16.dp, bottom = 16.dp, end = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    addVaultLibraryPane()
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                addVaultControlPane()
                addVaultLibraryPane()
            }
        }
    }

    if (showCatalogSheet) {
        ModalBottomSheet(
            onDismissRequest = { showCatalogSheet = false },
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Open-Weight GGUF Catalog",
                    style = MaterialTheme.typography.titleLarge
                )
                Text(
                    text = "Download quantized GGUFs directly from Hugging Face into local storage. Once saved, they run 100% offline.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 24.dp),
                    modifier = Modifier.height(420.dp)
                ) {
                    items(CuratedGgufCatalog.models, key = { it.id }) { item ->
                        val isDownloading = transfers.containsKey(item.id)
                        val alreadyInstalled = models.any { it.fileName.equals(item.fileName, ignoreCase = true) }
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    RoleBadge(role = item.recommendedRole)
                                    Text(
                                        text = item.name,
                                        style = MaterialTheme.typography.titleMedium,
                                        modifier = Modifier.weight(1f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    MetricPill(text = item.sizeLabel)
                                }
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = item.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(Modifier.height(10.dp))
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        MetricPill(text = item.quantization)
                                        MetricPill(text = item.parameterCount)
                                    }
                                    Button(
                                        onClick = {
                                            onDownloadCatalog(item)
                                            showCatalogSheet = false
                                        },
                                        enabled = !isDownloading && !alreadyInstalled,
                                        modifier = Modifier.testTag("download_catalog_${item.id}")
                                    ) {
                                        Text(
                                            when {
                                                alreadyInstalled -> "Installed"
                                                isDownloading -> "Downloading…"
                                                else -> "Download"
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCustomUrlDialog) {
        CustomGgufUrlDialog(
            onDismiss = { showCustomUrlDialog = false },
            onConfirm = { url, name, role ->
                onDownloadCustomUrl(url, name, role)
                showCustomUrlDialog = false
            },
            onNotify = onNotify
        )
    }

    editingModel?.let { target ->
        ModelConfigDialog(
            model = target,
            onDismiss = { editingModel = null },
            onSave = { updated ->
                onUpdateModelConfig(updated)
                editingModel = null
            },
            onNotify = onNotify
        )
    }

    inspectedPair?.let { (model, inspection) ->
        GgufDeepInspectDialog(
            model = model,
            inspection = inspection,
            onDismiss = { inspectedPair = null }
        )
    }
}

@Composable
private fun EngineRamTelemetryCard(
    engineStatus: EngineStatus,
    ramTelemetry: RamTelemetry,
    onUnloadEngine: () -> Unit
) {
    val accents = LocalRoleAccents.current
    val usedFraction = if (ramTelemetry.totalMb > 0L) {
        ((ramTelemetry.totalMb - ramTelemetry.availableMb).toFloat() / ramTelemetry.totalMb.toFloat()).coerceIn(0f, 1f)
    } else 0f

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(
                        imageVector = Icons.Filled.Speed,
                        contentDescription = null,
                        tint = accents.coder,
                        modifier = Modifier.size(20.dp)
                    )
                    Column {
                        Text("Native llama.cpp Engine", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = when (engineStatus) {
                                is EngineStatus.Idle -> "Standby · Zero native RAM allocated"
                                is EngineStatus.Loading -> "Loading ${engineStatus.modelName}…"
                                is EngineStatus.Ready -> "Hot: ${engineStatus.modelName}"
                                is EngineStatus.Generating -> String.format(
                                    Locale.US,
                                    "Generating · %s (%.1f t/s)",
                                    engineStatus.modelName,
                                    engineStatus.tokensPerSec
                                )
                                is EngineStatus.Error -> "Error: ${engineStatus.message}"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (engineStatus is EngineStatus.Error) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                FilledTonalButton(
                    onClick = onUnloadEngine,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("vault_unload_button")
                ) {
                    Icon(Icons.Filled.PowerSettingsNew, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = if (engineStatus is EngineStatus.Idle) "Clear RAM" else stringResource(R.string.vault_unload_engine),
                        maxLines = 1,
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Free Device RAM: ${ramTelemetry.availableMb} MB",
                    style = MaterialTheme.typography.labelMedium,
                    color = accents.custom
                )
                Text(
                    text = "Total: ${ramTelemetry.totalMb} MB",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(6.dp))
            LinearProgressIndicator(
                progress = { usedFraction },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp),
                color = if (ramTelemetry.availableMb < 900L) MaterialTheme.colorScheme.error else accents.coder,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHigh
            )
        }
    }
}

@Composable
private fun SpecialistSlotCard(
    role: ModelRole,
    assignedModel: GgufModelEntity?,
    isLoadedInRam: Boolean,
    onImportForSlot: () -> Unit,
    onLoadNow: () -> Unit
) {
    val accent = LocalRoleAccents.current.forRole(role)
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(
            1.dp,
            if (isLoadedInRam) accent else accent.copy(alpha = 0.30f)
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    RoleBadge(role = role)
                    Text(
                        text = role.commandPrefix,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (isLoadedInRam) {
                        MetricPill(text = stringResource(R.string.vault_loaded_badge), accent = accent)
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = assignedModel?.displayName ?: "Unassigned slot",
                    style = MaterialTheme.typography.titleMedium,
                    color = if (assignedModel != null) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = assignedModel?.let {
                        "${it.quantization} · ${it.architecture} · ${formatBytes(it.fileSizeBytes)} · ctx ${it.contextLength}"
                    } ?: role.shortDescription,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (assignedModel != null) {
                FilledTonalButton(
                    onClick = onLoadNow,
                    enabled = !isLoadedInRam,
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = accent.copy(alpha = 0.16f),
                        contentColor = accent
                    )
                ) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(if (isLoadedInRam) "Hot" else stringResource(R.string.vault_load_now))
                }
            } else {
                OutlinedButton(onClick = onImportForSlot) {
                    Text("Pick .gguf")
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GgufLibraryCard(
    model: GgufModelEntity,
    isLoadedInRam: Boolean,
    onAssignRole: (ModelRole) -> Unit,
    onPreload: () -> Unit,
    onInspect: () -> Unit,
    onConfigure: () -> Unit,
    onDelete: () -> Unit
) {
    val role = ModelRole.fromKey(model.role)
    val accent = LocalRoleAccents.current.forRole(role)

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, if (isLoadedInRam) accent else MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = model.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = model.fileName,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row {
                    IconButton(
                        onClick = onInspect,
                        modifier = Modifier.testTag("vault_inspect_gguf_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Analytics,
                            contentDescription = "Inspect GGUF tensors and KV profile",
                            tint = accent
                        )
                    }
                    IconButton(onClick = onConfigure) {
                        Icon(
                            imageVector = Icons.Filled.Settings,
                            contentDescription = stringResource(R.string.cd_settings),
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

            Spacer(Modifier.height(8.dp))

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                MetricPill(text = formatBytes(model.fileSizeBytes))
                MetricPill(text = model.quantization, accent = accent)
                MetricPill(text = "GGUF v${model.ggufVersion}")
                MetricPill(text = model.architecture)
                if (model.tensorCount > 0) MetricPill(text = "${model.tensorCount} tensors")
                MetricPill(text = "ctx ${model.contextLength}")
            }

            Spacer(Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(ModelRole.MAIN, ModelRole.CODER, ModelRole.REASONING, ModelRole.CUSTOM).forEach { r ->
                        FilterChip(
                            selected = role == r,
                            onClick = { onAssignRole(r) },
                            label = { Text(r.label, style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }
            }

            Spacer(Modifier.height(6.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                FilledTonalButton(
                    onClick = onPreload,
                    enabled = !isLoadedInRam
                ) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(if (isLoadedInRam) "Loaded in RAM" else "Preload into RAM")
                }
            }
        }
    }
}

@Composable
private fun TransferProgressCard(
    progress: TransferProgress,
    onCancel: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (progress.isImport) "Importing ${progress.label}" else "Downloading ${progress.label}",
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = buildString {
                            append(formatBytes(progress.bytesTransferred))
                            if (progress.totalBytes > 0) {
                                append(" / ")
                                append(formatBytes(progress.totalBytes))
                            }
                            if (progress.speedMbPerSec > 0.05f) {
                                append(String.format(Locale.US, " · %.1f MB/s", progress.speedMbPerSec))
                            }
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onCancel) {
                    Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.cd_close))
                }
            }
            Spacer(Modifier.height(8.dp))
            if (progress.totalBytes > 0) {
                LinearProgressIndicator(
                    progress = { progress.fraction },
                    modifier = Modifier.fillMaxWidth()
                )
            } else {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun CustomGgufUrlDialog(
    onDismiss: () -> Unit,
    onConfirm: (url: String, name: String, role: ModelRole) -> Unit,
    onNotify: (String) -> Unit
) {
    val context = LocalContext.current
    var url by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var role by remember { mutableStateOf(ModelRole.CODER) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Download Direct .gguf URL") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("Direct HTTPS .gguf URL") },
                    placeholder = { Text("https://huggingface.co/.../model.gguf") },
                    singleLine = true,
                    trailingIcon = {
                        IconButton(
                            onClick = {
                                val clip = ClipboardHelper.readClipboardText(context)?.trim()
                                if (!clip.isNullOrBlank()) {
                                    url = clip
                                    onNotify("Pasted URL")
                                } else {
                                    onNotify("Clipboard is empty")
                                }
                            },
                            modifier = Modifier.testTag("vault_paste_url_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.ContentPaste,
                                contentDescription = stringResource(R.string.action_paste_url)
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Display Name (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(ModelRole.MAIN, ModelRole.CODER, ModelRole.REASONING).forEach { r ->
                        FilterChip(
                            selected = role == r,
                            onClick = { role = r },
                            label = { Text(r.label) }
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(url, name, role) },
                enabled = url.startsWith("http")
            ) {
                Text("Download")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun ModelConfigDialog(
    model: GgufModelEntity,
    onDismiss: () -> Unit,
    onSave: (GgufModelEntity) -> Unit,
    onNotify: (String) -> Unit
) {
    val context = LocalContext.current
    var displayName by remember { mutableStateOf(model.displayName) }
    var customTag by remember { mutableStateOf(model.customRoleTag) }
    var contextLen by remember { mutableIntStateOf(model.contextLength) }
    var maxTokens by remember { mutableIntStateOf(model.maxTokens) }
    var threads by remember { mutableIntStateOf(model.threads) }
    var temperature by remember { mutableFloatStateOf(model.temperature) }
    var systemPrompt by remember { mutableStateOf(model.systemPrompt) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Configure ${model.displayName}") },
        text = {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.height(380.dp)
            ) {
                item {
                    OutlinedTextField(
                        value = displayName,
                        onValueChange = { displayName = it },
                        label = { Text("Model Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (model.role == ModelRole.CUSTOM.key) {
                    item {
                        OutlinedTextField(
                            value = customTag,
                            onValueChange = { customTag = it.lowercase().replace(Regex("[^a-z0-9_]"), "") },
                            label = { Text("Custom @command tag") },
                            prefix = { Text("@") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
                item {
                    Text("Context Length: $contextLen tokens", style = MaterialTheme.typography.labelMedium)
                    Slider(
                        value = contextLen.toFloat(),
                        onValueChange = { contextLen = (it / 256f).roundToInt() * 256 },
                        valueRange = 512f..8192f
                    )
                }
                item {
                    Text("Max Output Tokens: $maxTokens", style = MaterialTheme.typography.labelMedium)
                    Slider(
                        value = maxTokens.toFloat(),
                        onValueChange = { maxTokens = (it / 64f).roundToInt() * 64 },
                        valueRange = 128f..2048f
                    )
                }
                item {
                    Text("CPU Threads: $threads", style = MaterialTheme.typography.labelMedium)
                    Slider(
                        value = threads.toFloat(),
                        onValueChange = { threads = it.roundToInt() },
                        valueRange = 1f..8f,
                        steps = 6
                    )
                }
                item {
                    Text(
                        text = String.format(Locale.US, "Temperature: %.2f", temperature),
                        style = MaterialTheme.typography.labelMedium
                    )
                    Slider(
                        value = temperature,
                        onValueChange = { temperature = it },
                        valueRange = 0f..1.4f
                    )
                }
                item {
                    OutlinedTextField(
                        value = systemPrompt,
                        onValueChange = { systemPrompt = it },
                        label = { Text("System Prompt") },
                        minLines = 3,
                        maxLines = 5,
                        trailingIcon = {
                            IconButton(
                                onClick = {
                                    val clip = ClipboardHelper.readClipboardText(context)
                                    if (!clip.isNullOrBlank()) {
                                        systemPrompt = clip
                                        onNotify("Pasted system prompt")
                                    } else {
                                        onNotify("Clipboard is empty")
                                    }
                                },
                                modifier = Modifier.testTag("vault_paste_system_prompt_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.ContentPaste,
                                    contentDescription = stringResource(R.string.action_paste)
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        model.copy(
                            displayName = displayName.ifBlank { model.displayName },
                            customRoleTag = customTag,
                            contextLength = contextLen,
                            maxTokens = maxTokens,
                            threads = threads,
                            temperature = temperature,
                            systemPrompt = systemPrompt
                        )
                    )
                }
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GgufDeepInspectDialog(
    model: GgufModelEntity,
    inspection: GgufInspectionResult,
    onDismiss: () -> Unit
) {
    val accents = LocalRoleAccents.current
    val gqaRatio = if (inspection.headCount != null && inspection.headCountKv != null && inspection.headCountKv > 0) {
        "${inspection.headCount}Q / ${inspection.headCountKv}KV (${inspection.headCount / inspection.headCountKv}:1 GQA)"
    } else null

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text("Binary GGUF Inspector", style = MaterialTheme.typography.titleLarge)
                Text(
                    text = model.displayName,
                    style = MaterialTheme.typography.labelMedium,
                    color = accents.coder,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        text = {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.height(340.dp)
            ) {
                item {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        MetricPill(text = "GGUF v${inspection.version}", accent = accents.coder)
                        MetricPill(text = inspection.architecture)
                        MetricPill(text = inspection.quantization, accent = accents.main)
                        MetricPill(text = "${inspection.tensorCount} tensors")
                        if (inspection.hasChatTemplate) {
                            MetricPill(text = "Chat Template ✓", accent = accents.custom)
                        }
                    }
                }
                item {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text("ARCHITECTURE & KV TELEMETRY", style = MaterialTheme.typography.labelSmall, color = accents.coder)
                            Text("Blocks (Layers): ${inspection.blockCount ?: "—"} · Dim: ${inspection.embeddingLength ?: "—"}", style = MaterialTheme.typography.bodySmall)
                            Text("Native Context: ${inspection.nativeContextLength ?: "—"} · Vocab: ${inspection.vocabSize ?: "—"}", style = MaterialTheme.typography.bodySmall)
                            if (gqaRatio != null) {
                                Text("Attention: $gqaRatio", style = MaterialTheme.typography.bodySmall)
                            }
                            inspection.estimatedKvCacheMbPer1k?.let { mb ->
                                Text(
                                    text = String.format(Locale.US, "FP16 KV-Cache Cost: ~%.1f MB per 1K tokens", mb),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = accents.custom
                                )
                            }
                            inspection.ropeFreqBase?.let { rope ->
                                Text(
                                    text = String.format(Locale.US, "RoPE Freq Base: %.0f", rope),
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                    }
                }
                inspection.topCapPrecisionNote?.let { capNote ->
                    item {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = accents.reasoning.copy(alpha = 0.12f),
                            border = BorderStroke(1.dp, accents.reasoning.copy(alpha = 0.35f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text("MIXED-QUANT TOP-CAP PROFILE", style = MaterialTheme.typography.labelSmall, color = accents.reasoning)
                                Spacer(Modifier.height(2.dp))
                                Text(capNote, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
                if (inspection.tensorTypeHistogram.isNotEmpty()) {
                    item {
                        Text("TENSOR QUANTIZATION BREAKDOWN", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(6.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            inspection.tensorTypeHistogram.entries
                                .sortedByDescending { it.value }
                                .forEach { (type, count) ->
                                    MetricPill(text = "$type × $count", accent = accents.main)
                                }
                        }
                    }
                }
                inspection.errorMessage?.let { err ->
                    item {
                        Text(err, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) { Text("Close") }
        }
    )
}

