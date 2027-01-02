package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalRoleAccents

/**
 * Keyboard-safe app-wide Command Terminal accessible from any tab via the TopAppBar `>_` button
 * or `[NEXUS_NAVIGATE: terminal]`. Runs real app-scoped file, app, Horizon, network, and live
 * `ui_manifest.json` commands (zero arbitrary OS shell / zero DCL).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NexusCommandTerminalSheet(
    history: List<String>,
    onRunCommand: (String) -> Unit,
    onDismiss: () -> Unit,
    onNotify: (String) -> Unit = {}
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val accents = LocalRoleAccents.current
    val context = LocalContext.current
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    var draft by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    LaunchedEffect(history.size) {
        if (history.isNotEmpty()) {
            listState.animateScrollToItem(history.size - 1)
        }
    }

    fun submitCommand(cmd: String = draft) {
        val clean = cmd.trim()
        if (clean.isEmpty()) return
        onRunCommand(clean)
        draft = ""
    }

    ModalBottomSheet(
        onDismissRequest = {
            keyboard?.hide()
            onDismiss()
        },
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.82f)
                .imePadding()
                .navigationBarsPadding()
                .padding(horizontal = 14.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Terminal,
                        contentDescription = null,
                        tint = accents.custom,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "Nexus Command Terminal",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = {
                            val ok = ClipboardHelper.copyToClipboard(
                                context,
                                "Nexus Terminal Log",
                                history.joinToString("\n")
                            )
                            onNotify(if (ok) "Copied terminal output." else "Clipboard unavailable.")
                        },
                        modifier = Modifier.testTag("terminal_copy_log_button")
                    ) {
                        Icon(Icons.Filled.ContentCopy, contentDescription = "Copy terminal output")
                    }
                    IconButton(
                        onClick = {
                            keyboard?.hide()
                            focusManager.clearFocus()
                            onDismiss()
                        },
                        modifier = Modifier.testTag("terminal_close_button")
                    ) {
                        Icon(Icons.Filled.Close, contentDescription = "Close terminal")
                    }
                }
            }

            // Quick commands row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf("help", "status", "phone ls", "gguf list", "overseer status", "wifi hone", "wifi setup", "autotune show", "meshfiles list", "meshfiles shards", "share status", "gene list", "paid-audit", "ls", "ui show", "ui json", "mesh", "calien", "fork-compare", "clear").forEach { quick ->
                    FilterChip(
                        selected = false,
                        onClick = { submitCommand(quick) },
                        label = {
                            Text(
                                text = quick,
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                maxLines = 1
                            )
                        },
                        modifier = Modifier.testTag("terminal_quick_${quick.replace(' ', '_')}")
                    )
                }
            }

            // High-contrast monospace scrollback log
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = accents.codeBackground,
                border = BorderStroke(1.dp, accents.codeBorder),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    items(history) { entry ->
                        Text(
                            text = entry,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = if (entry.startsWith("> ")) accents.custom else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            // Keyboard-safe command input row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    placeholder = {
                        Text(
                            "ls, cat ui_manifest.json, ui set accent emerald…",
                            style = MaterialTheme.typography.labelSmall
                        )
                    },
                    textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = {
                        submitCommand()
                        keyboard?.hide()
                        focusManager.clearFocus()
                    }),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = MaterialTheme.colorScheme.onSurface,
                        unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                        cursorColor = accents.custom,
                        focusedBorderColor = accents.custom,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 52.dp)
                        .testTag("terminal_command_input")
                )
                FilledTonalButton(
                    onClick = {
                        submitCommand()
                        keyboard?.hide()
                        focusManager.clearFocus()
                    },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("terminal_run_button")
                ) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = "Run command", modifier = Modifier.size(18.dp))
                    Text("Run", style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}
