package com.example.ui.components

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.example.R
import com.example.data.local.VersionIterationInfo
import com.example.ui.theme.LocalRoleAccents
import kotlinx.coroutines.launch
import java.io.File
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ProductExportSheet(
    messageCount: Int,
    modelCount: Int,
    engramCount: Int,
    projectCount: Int,
    iterations: List<VersionIterationInfo>,
    onDismiss: () -> Unit,
    onSaveIteration: () -> Unit,
    onExportZipToStream: (OutputStream) -> Unit,
    onPrepareShareZip: suspend () -> File?,
    onBuildBackupJson: suspend () -> String,
    onBuildTranscriptMarkdown: suspend () -> String,
    onRestoreFromUri: (Uri) -> Unit,
    onRestoreFromJsonText: (String) -> Unit,
    onNotify: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val accents = LocalRoleAccents.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val createZipLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.let(onExportZipToStream)
            }.onFailure { err ->
                onNotify("Export failed: ${err.message}")
            }
        }
    }

    val openBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            onRestoreFromUri(uri)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.export_sheet_title),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f)
                )
                FilledTonalButton(
                    onClick = onSaveIteration,
                    modifier = Modifier.testTag("save_iteration_button")
                ) {
                    Icon(Icons.Filled.BookmarkAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.save_iteration))
                }
            }

            Text(
                text = stringResource(R.string.export_sheet_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                FlowRow(
                    modifier = Modifier.padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    MetricPill(text = "$messageCount msgs", accent = accents.main)
                    MetricPill(text = "$modelCount GGUFs", accent = accents.coder)
                    MetricPill(text = "$engramCount engrams", accent = accents.reasoning)
                    MetricPill(text = "$projectCount apps", accent = accents.custom)
                    MetricPill(text = "${iterations.size} versions", accent = accents.main)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = {
                        val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
                        createZipLauncher.launch("LocalForge_v5.1_Iterations_${stamp}.zip")
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("export_product_zip_button")
                ) {
                    Icon(Icons.Filled.SaveAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.export_product_zip))
                }

                FilledTonalButton(
                    onClick = {
                        scope.launch {
                            val file = onPrepareShareZip()
                            if (file != null && file.exists()) {
                                val shareUri = FileProvider.getUriForFile(
                                    context,
                                    "${context.packageName}.fileprovider",
                                    file
                                )
                                val intent = Intent(Intent.ACTION_SEND).apply {
                                    type = "application/zip"
                                    putExtra(Intent.EXTRA_STREAM, shareUri)
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                context.startActivity(Intent.createChooser(intent, "Share LocalForge Product & Versions"))
                            } else {
                                onNotify("Could not prepare export bundle.")
                            }
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("share_product_zip_button")
                ) {
                    Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.share_product_zip))
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        scope.launch {
                            val json = onBuildBackupJson()
                            val ok = ClipboardHelper.copyToClipboard(context, "LocalForge Backup JSON", json)
                            onNotify(if (ok) "Copied full backup JSON to clipboard" else "Clipboard unavailable")
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("copy_backup_json_button")
                ) {
                    Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.copy_backup_json))
                }

                OutlinedButton(
                    onClick = {
                        scope.launch {
                            val md = onBuildTranscriptMarkdown()
                            val ok = ClipboardHelper.copyToClipboard(context, "LocalForge Transcript", md)
                            onNotify(if (ok) "Copied Markdown transcript ($messageCount msgs)" else "Clipboard unavailable")
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("copy_transcript_md_button")
                ) {
                    Icon(Icons.Filled.Description, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.copy_transcript_md))
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilledTonalButton(
                    onClick = {
                        openBackupLauncher.launch(arrayOf("application/zip", "application/json", "text/plain", "*/*"))
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("restore_product_file_button")
                ) {
                    Icon(Icons.Filled.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.restore_product_file))
                }

                OutlinedButton(
                    onClick = {
                        val pasted = ClipboardHelper.readClipboardText(context)
                        if (pasted.isNullOrBlank()) {
                            onNotify("Clipboard is empty")
                        } else {
                            onRestoreFromJsonText(pasted)
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("paste_restore_json_button")
                ) {
                    Icon(Icons.Filled.ContentPaste, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.paste_restore_json))
                }
            }

            if (iterations.isNotEmpty()) {
                val fmt = SimpleDateFormat("MMM d · HH:mm", Locale.US)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        Icons.Filled.History,
                        contentDescription = null,
                        tint = accents.reasoning,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "SAVED VERSION ITERATIONS (INCLUDED IN ZIP)",
                        style = MaterialTheme.typography.labelSmall,
                        color = accents.reasoning
                    )
                }
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 128.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(iterations, key = { it.folderName }) { iter ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "#${iter.iterationNumber} v${iter.appVersionName} · ${iter.label}",
                                    style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = "${iter.messageCount}m · ${iter.modelCount}g · ${fmt.format(Date(iter.timestampMs))}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(2.dp))
            Text(
                text = "Every .zip includes current_self_source/, workspaces/, iterations/, iterations_manifest.json, modified_gguf_configs.json, transcript.md, and localforge_backup.json. Multi-GB .gguf weights stay on device.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
