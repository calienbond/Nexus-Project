package com.example.ui.screens

import android.annotation.SuppressLint
import android.content.Intent
import android.webkit.ConsoleMessage
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.net.Uri
import android.webkit.WebView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Web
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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import com.example.R
import com.example.data.model.ForgeProjectEntity
import com.example.data.model.GgufModelEntity
import com.example.data.model.ModelRole
import com.example.data.model.ProjectTarget
import com.example.engine.GgufTaskRouter
import com.example.forge.PatchRollbackSnapshot
import com.example.forge.RepoQuantLevel
import com.example.forge.ToroidalRingState
import com.example.forge.ToroidalSliceConfig
import com.example.forge.WorkspaceFileNode
import com.example.ui.ForgeAiSessionState
import com.example.ui.components.ClipboardHelper
import com.example.ui.components.MetricPill
import com.example.ui.components.formatBytes
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalRoleAccents
import kotlinx.coroutines.launch
import java.io.File
import java.io.OutputStream
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppForgeScreen(
    projects: List<ForgeProjectEntity>,
    selectedProjectId: String?,
    files: List<WorkspaceFileNode>,
    selectedFilePath: String?,
    editorContent: String,
    editorDirty: Boolean,
    previewHtml: String,
    forgeAi: ForgeAiSessionState,
    toroidalConfig: ToroidalSliceConfig,
    toroidalRing: ToroidalRingState,
    models: List<GgufModelEntity>,
    onSelectProject: (String) -> Unit,
    onCreateProject: (name: String, pkg: String, target: ProjectTarget, desc: String) -> Unit,
    onForkSelfApp: () -> Unit,
    onDeleteProject: (ForgeProjectEntity) -> Unit,
    onOpenFile: (String) -> Unit,
    onUpdateEditor: (String) -> Unit,
    onSaveFile: () -> Unit,
    onCreateFile: (String) -> Unit,
    onImportImageAsset: (Uri) -> Unit,
    onDeleteFile: (String) -> Unit,
    onSetRepoQuantLevel: (RepoQuantLevel) -> Unit,
    onSetChopAppleTops: (Boolean) -> Unit,
    onSetToroidRepost: (Boolean) -> Unit,
    onResetToroidRing: () -> Unit,
    onRunForgeAi: (prompt: String, useReasoningPipeline: Boolean) -> Unit,
    onStopAi: () -> Unit,
    onApplyGeneratedFiles: () -> Unit,
    latestRollback: PatchRollbackSnapshot? = null,
    onRollbackLastPatch: () -> Unit = {},
    onRefreshPreview: () -> Unit,
    onExportZipToStream: (OutputStream) -> Unit,
    onPrepareShareZip: suspend () -> File?,
    onNotify: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val accents = LocalRoleAccents.current
    val activeProject = projects.firstOrNull { it.id == selectedProjectId }
    val target = ProjectTarget.fromKey(activeProject?.targetType ?: ProjectTarget.WEB_APP.key)

    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var showNewProjectDialog by remember { mutableStateOf(false) }
    var showNewFileDialog by remember { mutableStateOf(false) }

    val zipExportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (uri != null) {
            context.contentResolver.openOutputStream(uri)?.let { stream ->
                onExportZipToStream(stream)
            }
        }
    }

    val imageImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) onImportImageAsset(uri)
    }

    Column(modifier = modifier.fillMaxSize()) {
        // Project switcher strip + New App + Export ZIP + Share ZIP
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                projects.forEach { proj ->
                    val isSelected = proj.id == selectedProjectId
                    val isAndroid = proj.targetType == ProjectTarget.ANDROID_COMPOSE.key
                    FilterChip(
                        selected = isSelected,
                        onClick = { onSelectProject(proj.id) },
                        label = {
                            Text(
                                text = proj.name,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelMedium
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = if (isAndroid) Icons.Filled.Android else Icons.Filled.Web,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    )
                }
            }

            IconButton(
                onClick = { showNewProjectDialog = true },
                modifier = Modifier.testTag("forge_new_project_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.Add,
                    contentDescription = stringResource(R.string.forge_new_project),
                    tint = accents.coder
                )
            }

            IconButton(
                onClick = {
                    val safeName = (activeProject?.name ?: "LocalForgeApp")
                        .replace(Regex("[^a-zA-Z0-9_-]"), "_")
                    zipExportLauncher.launch("${safeName}.zip")
                },
                enabled = activeProject != null,
                modifier = Modifier.testTag("forge_export_zip_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.Archive,
                    contentDescription = stringResource(R.string.forge_export_zip),
                    tint = accents.main
                )
            }

            IconButton(
                onClick = {
                    scope.launch {
                        val zipFile = onPrepareShareZip() ?: return@launch
                        val uri = FileProvider.getUriForFile(
                            context,
                            "${context.packageName}.fileprovider",
                            zipFile
                        )
                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "application/zip"
                            putExtra(Intent.EXTRA_STREAM, uri)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        context.startActivity(Intent.createChooser(shareIntent, "Share Forged App ZIP"))
                    }
                },
                enabled = activeProject != null,
                modifier = Modifier.testTag("forge_share_zip_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.Share,
                    contentDescription = stringResource(R.string.forge_share_zip),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Workspace sub-tabs: Files | Editor | AI Coder | Preview
        val tabs = listOf(
            stringResource(R.string.forge_files_tab),
            stringResource(R.string.forge_editor_tab),
            stringResource(R.string.forge_ai_tab),
            if (target == ProjectTarget.WEB_APP) stringResource(R.string.forge_run_preview) else "APK Export"
        )

        SecondaryTabRow(
            selectedTabIndex = selectedTab,
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            tabs.forEachIndexed { index, title ->
                Tab(
                    selected = selectedTab == index,
                    onClick = {
                        selectedTab = index
                        if (index == 3 && target == ProjectTarget.WEB_APP) {
                            if (editorDirty) onSaveFile()
                            onRefreshPreview()
                        }
                    },
                    modifier = Modifier.testTag("forge_tab_$index"),
                    text = {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                )
            }
        }

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when (selectedTab) {
                0 -> ForgeFilesPane(
                    project = activeProject,
                    files = files,
                    selectedFilePath = selectedFilePath,
                    onOpenFile = { path ->
                        onOpenFile(path)
                        selectedTab = 1
                    },
                    onAddFile = { showNewFileDialog = true },
                    onAddImage = {
                        imageImportLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    onDeleteFile = onDeleteFile,
                    onDeleteProject = { activeProject?.let(onDeleteProject) }
                )

                1 -> ForgeCodeEditorPane(
                    selectedFilePath = selectedFilePath,
                    content = editorContent,
                    isDirty = editorDirty,
                    onChange = onUpdateEditor,
                    onSave = onSaveFile,
                    onNotify = onNotify
                )

                2 -> ForgeAiCoderPane(
                    project = activeProject,
                    models = models,
                    forgeAi = forgeAi,
                    toroidalConfig = toroidalConfig,
                    toroidalRing = toroidalRing,
                    hasArchitectureMap = files.any { it.relativePath == "ARCHITECTURE_MAP.md" },
                    onSetRepoQuantLevel = onSetRepoQuantLevel,
                    onSetChopAppleTops = onSetChopAppleTops,
                    onSetToroidRepost = onSetToroidRepost,
                    onResetToroidRing = onResetToroidRing,
                    onRunForgeAi = onRunForgeAi,
                    onStopAi = onStopAi,
                    onApplyPatches = {
                        onApplyGeneratedFiles()
                        selectedTab = if (target == ProjectTarget.WEB_APP) 3 else 1
                    },
                    latestRollback = latestRollback,
                    onRollbackLastPatch = onRollbackLastPatch,
                    onNotify = onNotify
                )

                3 -> {
                    if (target == ProjectTarget.WEB_APP) {
                        WebAppLivePreviewPane(
                            htmlContent = previewHtml,
                            onReload = onRefreshPreview
                        )
                    } else {
                        AndroidApkExportPane(
                            project = activeProject,
                            fileCount = files.size,
                            onExportZip = {
                                val safeName = (activeProject?.name ?: "AndroidApp")
                                    .replace(Regex("[^a-zA-Z0-9_-]"), "_")
                                zipExportLauncher.launch("${safeName}.zip")
                            }
                        )
                    }
                }
            }
        }
    }

    if (showNewProjectDialog) {
        NewForgeProjectDialog(
            onDismiss = { showNewProjectDialog = false },
            onForkSelf = {
                onForkSelfApp()
                showNewProjectDialog = false
                selectedTab = 0
            },
            onCreate = { name, pkg, projTarget, desc ->
                onCreateProject(name, pkg, projTarget, desc)
                showNewProjectDialog = false
                selectedTab = 0
            }
        )
    }

    if (showNewFileDialog) {
        NewWorkspaceFileDialog(
            onDismiss = { showNewFileDialog = false },
            onCreate = { path ->
                onCreateFile(path)
                showNewFileDialog = false
                selectedTab = 1
            }
        )
    }
}

@Composable
private fun ForgeFilesPane(
    project: ForgeProjectEntity?,
    files: List<WorkspaceFileNode>,
    selectedFilePath: String?,
    onOpenFile: (String) -> Unit,
    onAddFile: () -> Unit,
    onAddImage: () -> Unit,
    onDeleteFile: (String) -> Unit,
    onDeleteProject: () -> Unit
) {
    val accents = LocalRoleAccents.current
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (project != null) {
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(project.name, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    text = project.packageName,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = accents.coder
                                )
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(
                                    onClick = onAddImage,
                                    modifier = Modifier.testTag("forge_add_image_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.AddPhotoAlternate,
                                        contentDescription = "Add image asset to workspace",
                                        tint = accents.coder
                                    )
                                }
                                FilledTonalButton(
                                    onClick = onAddFile,
                                    modifier = Modifier.testTag("forge_new_file_button")
                                ) {
                                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(stringResource(R.string.forge_new_file))
                                }
                                IconButton(onClick = onDeleteProject) {
                                    Icon(
                                        imageVector = Icons.Filled.DeleteOutline,
                                        contentDescription = stringResource(R.string.cd_delete),
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = project.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (files.any { it.relativePath == "ARCHITECTURE_MAP.md" }) {
                            Spacer(Modifier.height(10.dp))
                            OutlinedButton(
                                onClick = { onOpenFile("ARCHITECTURE_MAP.md") },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("forge_open_arch_map_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.AutoAwesome,
                                    contentDescription = null,
                                    tint = accents.reasoning,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("Open ARCHITECTURE_MAP.md (Codebase Map)")
                            }
                        }
                    }
                }
            }
        }

        items(files, key = { it.relativePath }) { node ->
            val isOpen = node.relativePath == selectedFilePath
            Surface(
                onClick = { onOpenFile(node.relativePath) },
                shape = RoundedCornerShape(12.dp),
                color = if (isOpen) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(
                    1.dp,
                    if (isOpen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = if (node.relativePath.contains('/')) Icons.Filled.Folder else Icons.Filled.Description,
                        contentDescription = null,
                        tint = if (isOpen) MaterialTheme.colorScheme.primary else accents.coder,
                        modifier = Modifier.size(20.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = node.name,
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${node.relativePath} · ${formatBytes(node.sizeBytes)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(onClick = { onDeleteFile(node.relativePath) }) {
                        Icon(
                            imageVector = Icons.Filled.DeleteOutline,
                            contentDescription = stringResource(R.string.cd_delete),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ForgeCodeEditorPane(
    selectedFilePath: String?,
    content: String,
    isDirty: Boolean,
    onChange: (String) -> Unit,
    onSave: () -> Unit,
    onNotify: (String) -> Unit
) {
    val context = LocalContext.current
    val accents = LocalRoleAccents.current

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = (selectedFilePath ?: "No file selected") + if (isDirty) " •" else "",
                style = MaterialTheme.typography.labelMedium,
                color = accents.coder,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(start = 4.dp)
            )
            IconButton(
                onClick = {
                    val ok = ClipboardHelper.copyToClipboard(context, selectedFilePath ?: "Forge File", content)
                    onNotify(if (ok) "Copied file contents" else "Clipboard unavailable")
                },
                enabled = content.isNotEmpty(),
                modifier = Modifier.testTag("forge_copy_file_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.ContentCopy,
                    contentDescription = stringResource(R.string.action_copy),
                    modifier = Modifier.size(18.dp)
                )
            }
            IconButton(
                onClick = {
                    val clip = ClipboardHelper.readClipboardText(context)
                    if (!clip.isNullOrBlank()) {
                        onChange(clip)
                        onNotify("Pasted clipboard into editor")
                    } else {
                        onNotify("Clipboard is empty")
                    }
                },
                enabled = selectedFilePath != null,
                modifier = Modifier.testTag("forge_paste_file_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.ContentPaste,
                    contentDescription = stringResource(R.string.action_paste),
                    modifier = Modifier.size(18.dp)
                )
            }
            Button(
                onClick = onSave,
                enabled = selectedFilePath != null && isDirty,
                modifier = Modifier.testTag("forge_save_file_button"),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
            ) {
                Icon(Icons.Filled.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.forge_save_file))
            }
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(accents.codeBackground)
                .verticalScroll(rememberScrollState())
                .padding(14.dp)
        ) {
            BasicTextField(
                value = content,
                onValueChange = onChange,
                textStyle = TextStyle(
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = 13.sp,
                    lineHeight = 20.sp,
                    color = Color(0xFFE6EDF7)
                ),
                cursorBrush = SolidColor(accents.coder),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("forge_code_editor")
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ForgeAiCoderPane(
    project: ForgeProjectEntity?,
    models: List<GgufModelEntity>,
    forgeAi: ForgeAiSessionState,
    toroidalConfig: ToroidalSliceConfig,
    toroidalRing: ToroidalRingState,
    hasArchitectureMap: Boolean,
    onSetRepoQuantLevel: (RepoQuantLevel) -> Unit,
    onSetChopAppleTops: (Boolean) -> Unit,
    onSetToroidRepost: (Boolean) -> Unit,
    onResetToroidRing: () -> Unit,
    onRunForgeAi: (prompt: String, useReasoningPipeline: Boolean) -> Unit,
    onStopAi: () -> Unit,
    onApplyPatches: () -> Unit,
    latestRollback: PatchRollbackSnapshot? = null,
    onRollbackLastPatch: () -> Unit = {},
    onNotify: (String) -> Unit
) {
    val context = LocalContext.current
    val accents = LocalRoleAccents.current
    var promptText by rememberSaveable { mutableStateOf("") }
    val coderModel = GgufTaskRouter.findModelForRole(ModelRole.CODER, models)
        ?: GgufTaskRouter.findModelForRole(ModelRole.MAIN, models)
        ?: models.firstOrNull()
    val reasonModel = GgufTaskRouter.findModelForRole(ModelRole.REASONING, models)
        ?: coderModel

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        MetricPill(
                            text = "CODER: ${coderModel?.displayName?.take(16) ?: "None"}",
                            accent = accents.coder
                        )
                        MetricPill(
                            text = "REASON: ${reasonModel?.displayName?.take(16) ?: "None"}",
                            accent = accents.reasoning
                        )
                        if (hasArchitectureMap) {
                            MetricPill(
                                text = "SELF-MAP FED",
                                accent = accents.custom
                            )
                        }
                    }

                    // Toroidal Context Ring, Repo Quantization & Apple-Top Chopper controls
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(1.dp, accents.reasoning.copy(alpha = 0.25f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "TOROIDAL REPO SLICER · LAP ${toroidalRing.lapCount} (${toroidalRing.entries.size}/${toroidalConfig.maxRingSlots})",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = accents.reasoning
                                )
                                if (toroidalRing.savingsPercent > 0) {
                                    MetricPill(
                                        text = "-${toroidalRing.savingsPercent}% ctx",
                                        accent = accents.custom
                                    )
                                }
                            }
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                RepoQuantLevel.entries.forEach { level ->
                                    FilterChip(
                                        selected = toroidalConfig.quantLevel == level,
                                        onClick = { onSetRepoQuantLevel(level) },
                                        label = { Text(level.label, style = MaterialTheme.typography.labelSmall) },
                                        modifier = Modifier.testTag("forge_quant_${level.name.lowercase()}")
                                    )
                                }
                                FilterChip(
                                    selected = toroidalConfig.chopAppleTops,
                                    onClick = { onSetChopAppleTops(!toroidalConfig.chopAppleTops) },
                                    label = { Text("Chop Tops", style = MaterialTheme.typography.labelSmall) },
                                    modifier = Modifier.testTag("forge_chop_tops_chip")
                                )
                                FilterChip(
                                    selected = toroidalConfig.toroidRepostEnabled,
                                    onClick = { onSetToroidRepost(!toroidalConfig.toroidRepostEnabled) },
                                    label = { Text("Toroid Repost", style = MaterialTheme.typography.labelSmall) },
                                    modifier = Modifier.testTag("forge_toroid_repost_chip")
                                )
                                if (toroidalRing.entries.isNotEmpty() || toroidalRing.repostAnchor.isNotBlank()) {
                                    FilterChip(
                                        selected = false,
                                        onClick = onResetToroidRing,
                                        label = { Text("Reset Ring", style = MaterialTheme.typography.labelSmall) }
                                    )
                                }
                            }
                        }
                    }

                    OutlinedTextField(
                        value = promptText,
                        onValueChange = { promptText = it },
                        placeholder = { Text(stringResource(R.string.forge_ai_prompt_hint)) },
                        minLines = 3,
                        maxLines = 5,
                        trailingIcon = {
                            IconButton(
                                onClick = {
                                    val clip = ClipboardHelper.readClipboardText(context)
                                    if (!clip.isNullOrBlank()) {
                                        promptText = if (promptText.isBlank()) clip else "$promptText\n$clip"
                                        onNotify("Pasted prompt from clipboard")
                                    } else {
                                        onNotify("Clipboard is empty")
                                    }
                                },
                                modifier = Modifier.testTag("forge_paste_prompt_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.ContentPaste,
                                    contentDescription = stringResource(R.string.action_paste_prompt),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("forge_ai_prompt_input")
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (forgeAi.isRunning) {
                            Button(
                                onClick = onStopAi,
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Filled.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Stop Generation")
                            }
                        } else {
                            Button(
                                onClick = { onRunForgeAi(promptText, false) },
                                enabled = promptText.isNotBlank() && project != null,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("forge_run_coder_button")
                            ) {
                                Icon(Icons.Filled.Code, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Code Only")
                            }
                            FilledTonalButton(
                                onClick = { onRunForgeAi(promptText, true) },
                                enabled = promptText.isNotBlank() && project != null,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("forge_run_pipeline_button"),
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = accents.reasoning.copy(alpha = 0.2f),
                                    contentColor = accents.reasoning
                                )
                            ) {
                                Icon(Icons.Filled.Psychology, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Reason → Code")
                            }
                        }
                    }
                }
            }
        }

        if (forgeAi.isRunning || forgeAi.phaseLabel.isNotBlank()) {
            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, accents.coder.copy(alpha = 0.4f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = forgeAi.phaseLabel,
                                style = MaterialTheme.typography.titleSmall,
                                color = accents.coder,
                                modifier = Modifier.weight(1f)
                            )
                            if (forgeAi.tokensPerSec > 0f) {
                                MetricPill(
                                    text = String.format(Locale.US, "%.1f t/s", forgeAi.tokensPerSec),
                                    accent = accents.main
                                )
                            }
                        }
                        if (forgeAi.isRunning) {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                        if (forgeAi.extractedPatches.isNotEmpty() && !forgeAi.isRunning) {
                            Button(
                                onClick = onApplyPatches,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("forge_apply_patches_button"),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = accents.custom,
                                    contentColor = Color(0xFF041A12)
                                )
                            ) {
                                Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    "${stringResource(R.string.forge_apply_files)} (${forgeAi.extractedPatches.size} files)"
                                )
                            }
                        }
                    }
                }
            }
        }

        if (latestRollback != null) {
            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "LAST PATCH DIFF (${latestRollback.label})",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.error
                        )
                        Text(
                            text = latestRollback.diffSummary,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedButton(
                            onClick = onRollbackLastPatch,
                            modifier = Modifier.fillMaxWidth().testTag("forge_rollback_patch_button")
                        ) {
                            Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Undo Last Patch (Restore Snapshot)")
                        }
                    }
                }
            }
        }

        if (forgeAi.reasoningPlan.isNotBlank()) {
            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = accents.reasoning.copy(alpha = 0.1f),
                    border = BorderStroke(1.dp, accents.reasoning.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text(
                            text = "REASONING MODEL ARCHITECTURAL PLAN",
                            style = MaterialTheme.typography.labelMedium,
                            color = accents.reasoning
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = forgeAi.reasoningPlan,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
        }

        if (forgeAi.coderOutput.isNotBlank()) {
            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = accents.codeBackground,
                    border = BorderStroke(1.dp, accents.codeBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "CODER GGUF STREAM",
                                style = MaterialTheme.typography.labelMedium,
                                color = accents.coder
                            )
                            IconButton(
                                onClick = {
                                    val ok = ClipboardHelper.copyToClipboard(context, "Forge Coder Output", forgeAi.coderOutput)
                                    onNotify(if (ok) "Copied coder output" else "Clipboard unavailable")
                                },
                                modifier = Modifier.testTag("forge_copy_coder_output_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.ContentCopy,
                                    contentDescription = stringResource(R.string.action_copy_output),
                                    tint = accents.coder,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = forgeAi.coderOutput,
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 12.sp,
                                lineHeight = 18.sp
                            ),
                            color = Color(0xFFE2E8F0)
                        )
                    }
                }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun WebAppLivePreviewPane(
    htmlContent: String,
    onReload: () -> Unit
) {
    val accents = LocalRoleAccents.current
    val consoleLogs = remember { mutableStateListOf<String>() }
    var reloadNonce by remember { mutableIntStateOf(0) }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .padding(horizontal = 14.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = accents.custom, modifier = Modifier.size(16.dp))
                Text("Offline Live WebView Sandbox", style = MaterialTheme.typography.labelMedium, color = accents.custom)
            }
            IconButton(
                onClick = {
                    consoleLogs.clear()
                    reloadNonce++
                    onReload()
                },
                modifier = Modifier.testTag("forge_reload_preview_button")
            ) {
                Icon(Icons.Filled.Refresh, contentDescription = "Reload live preview")
            }
        }

        AndroidView(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            factory = { ctx ->
                WebView(ctx).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    settings.cacheMode = WebSettings.LOAD_NO_CACHE
                    webChromeClient = object : WebChromeClient() {
                        override fun onConsoleMessage(msg: ConsoleMessage): Boolean {
                            consoleLogs.add("[${msg.messageLevel().name}] ${msg.message()}")
                            if (consoleLogs.size > 40) consoleLogs.removeAt(0)
                            return true
                        }
                    }
                    loadDataWithBaseURL("https://localforge.offline/", htmlContent, "text/html", "UTF-8", null)
                }
            },
            update = { webView ->
                // Trigger re-render when htmlContent or reloadNonce updates
                val tagKey = "$reloadNonce:${htmlContent.hashCode()}"
                if (webView.tag != tagKey) {
                    webView.tag = tagKey
                    webView.loadDataWithBaseURL("https://localforge.offline/", htmlContent, "text/html", "UTF-8", null)
                }
            }
        )

        if (consoleLogs.isNotEmpty()) {
            Surface(
                color = accents.codeBackground,
                border = BorderStroke(1.dp, accents.codeBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(92.dp)
            ) {
                Column(modifier = Modifier.padding(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Filled.Terminal, contentDescription = null, tint = accents.main, modifier = Modifier.size(14.dp))
                        Text("CONSOLE", style = MaterialTheme.typography.labelSmall, color = accents.main)
                    }
                    Spacer(Modifier.height(4.dp))
                    LazyColumn {
                        items(consoleLogs) { line ->
                            Text(
                                text = line,
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                color = Color(0xFFCBD5E1)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AndroidApkExportPane(
    project: ForgeProjectEntity?,
    fileCount: Int,
    onExportZip: () -> Unit
) {
    val accents = LocalRoleAccents.current
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, accents.custom.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(Icons.Filled.Android, contentDescription = null, tint = accents.custom, modifier = Modifier.size(28.dp))
                        Column {
                            Text(project?.name ?: "Android Compose App", style = MaterialTheme.typography.titleLarge)
                            Text(
                                text = "${project?.packageName ?: ""} · $fileCount source files",
                                style = MaterialTheme.typography.labelSmall,
                                color = accents.coder
                            )
                        }
                    }
                    Text(
                        text = stringResource(R.string.forge_apk_note),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(
                        onClick = onExportZip,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("forge_export_apk_project_button")
                    ) {
                        Icon(Icons.Filled.Archive, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Export APK-Ready Android Project (.zip)")
                    }
                }
            }
        }
        item {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("HOW TO BUILD YOUR EXPORTED APK", style = MaterialTheme.typography.labelMedium, color = accents.main)
                    Text(
                        text = "1. Code your Jetpack Compose screens offline using your Coder & Reasoning GGUFs.\n" +
                            "2. Tap Export ZIP above to save the complete Gradle project to your phone.\n" +
                            "3. Open the ZIP in Android Studio (`./gradlew assembleDebug`) OR push it to GitHub — the included `.github/workflows/build-apk.yml` automatically compiles a downloadable `.apk` artifact!",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun NewForgeProjectDialog(
    onDismiss: () -> Unit,
    onForkSelf: () -> Unit,
    onCreate: (name: String, pkg: String, target: ProjectTarget, desc: String) -> Unit
) {
    val accents = LocalRoleAccents.current
    var name by remember { mutableStateOf("") }
    var pkg by remember { mutableStateOf("com.forged.myapp") }
    var target by remember { mutableStateOf(ProjectTarget.ANDROID_COMPOSE) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Forge New App") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    onClick = onForkSelf,
                    shape = RoundedCornerShape(14.dp),
                    color = accents.reasoning.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, accents.reasoning.copy(alpha = 0.5f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("forge_fork_self_button")
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.AutoAwesome,
                            contentDescription = null,
                            tint = accents.reasoning
                        )
                        Column {
                            Text(
                                text = stringResource(R.string.forge_fork_self),
                                style = MaterialTheme.typography.titleSmall,
                                color = accents.reasoning
                            )
                            Text(
                                text = stringResource(R.string.forge_fork_self_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = name,
                    onValueChange = {
                        name = it
                        val slug = it.lowercase().replace(Regex("[^a-z0-9]"), "").ifBlank { "myapp" }
                        pkg = "com.forged.$slug"
                    },
                    label = { Text("App Name") },
                    placeholder = { Text("Task Forge") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = pkg,
                    onValueChange = { pkg = it },
                    label = { Text("Application ID / Package") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ProjectTarget.entries.forEach { t ->
                        Surface(
                            onClick = { target = t },
                            shape = RoundedCornerShape(12.dp),
                            color = if (target == t) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                            border = BorderStroke(
                                1.dp,
                                if (target == t) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = if (t == ProjectTarget.ANDROID_COMPOSE) Icons.Filled.Android else Icons.Filled.Web,
                                    contentDescription = null
                                )
                                Column {
                                    Text(t.label, style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        t.subtitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onCreate(name.ifBlank { "Forged App" }, pkg, target, target.subtitle) }
            ) {
                Text("Create")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun NewWorkspaceFileDialog(
    onDismiss: () -> Unit,
    onCreate: (String) -> Unit
) {
    var path by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Create Workspace File") },
        text = {
            OutlinedTextField(
                value = path,
                onValueChange = { path = it },
                label = { Text("Relative File Path") },
                placeholder = { Text("app/src/main/java/com/forged/Ui.kt") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            Button(
                onClick = { onCreate(path) },
                enabled = path.isNotBlank()
            ) {
                Text("Create")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
