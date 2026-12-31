package com.example.ui.screens

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.content.ContextCompat
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.AutoMode
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Calculate
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.ThumbDown
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.filled.Waves
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.model.ChatMessageEntity
import com.example.data.model.GgufModelEntity
import com.example.data.model.ModelRole
import com.example.data.model.RoutingMode
import com.example.engine.GgufTaskRouter
import com.example.engine.VoiceChannelState
import com.example.engine.VoicePersonaChannel
import com.example.forge.AttachedDocumentSummary
import com.example.forge.AttachedImageSummary
import com.example.ui.StreamingChatState
import com.example.ui.components.ClipboardHelper
import com.example.ui.components.CommandDeckTab
import com.example.ui.components.MetricPill
import com.example.ui.components.RoleBadge
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalRoleAccents
import java.util.Locale

@Composable
fun RouterChatScreen(
    models: List<GgufModelEntity>,
    messages: List<ChatMessageEntity>,
    routingMode: RoutingMode,
    streaming: StreamingChatState,
    voiceState: VoiceChannelState,
    attachedImage: AttachedImageSummary?,
    attachedDocument: AttachedDocumentSummary? = null,
    onSelectRoutingMode: (RoutingMode) -> Unit,
    onSelectVoiceChannel: (VoicePersonaChannel) -> Unit,
    onToggleAutoSpeak: () -> Unit,
    onToggleAmbientHum: () -> Unit,
    onToggleVoiceListen: () -> Unit,
    onAttachImageUri: (Uri) -> Unit,
    onClearAttachedImage: () -> Unit,
    onAttachDocumentUri: (Uri) -> Unit = {},
    onClearAttachedDocument: () -> Unit = {},
    onOpenDeckTab: (CommandDeckTab) -> Unit = {},
    onOpenExportSheet: () -> Unit = {},
    onSendPrompt: (String) -> Unit,
    onStopGeneration: () -> Unit,
    onClearChat: () -> Unit,
    onOpenVault: () -> Unit,
    onSendCodeToForge: (language: String, code: String) -> Unit,
    onFeedbackMessage: (ChatMessageEntity, Boolean) -> Unit = { _, _ -> },
    allowExtendedResponses: Boolean = false,
    onToggleExtendedResponses: (Boolean) -> Unit = {},
    personalContextEnabled: Boolean = true,
    onTogglePersonalContext: (Boolean) -> Unit = {},
    onNotify: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    var inputText by rememberSaveable { mutableStateOf("") }
    val listState = rememberLazyListState()
    val accents = LocalRoleAccents.current

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 10)
    ) { uris ->
        uris.forEach { onAttachImageUri(it) }
        if (uris.size > 1) onNotify("Attached ${uris.size} photo(s)/video(s)")
    }
    val folderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri != null) {
            onAttachDocumentUri(treeUri)
            onNotify("Folder connected to chat context (user-selected SAF).")
        }
    }

    val docPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) onAttachDocumentUri(uri)
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) onToggleVoiceListen()
    }

    LaunchedEffect(messages.size, streaming.accumulatedRaw.length) {
        val total = messages.size + if (streaming.isActive) 1 else 0
        if (total > 0) {
            listState.animateScrollToItem(total - 1)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .imePadding()
    ) {
        // Active slot summary strip + clear session action
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = Icons.Filled.WifiOff,
                    contentDescription = null,
                    tint = accents.custom,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = if (models.isEmpty()) {
                        "OFFLINE · 0 GGUFs LOADED"
                    } else {
                        "100% OFFLINE · ${models.size} GGUF${if (models.size == 1) "" else "s"} READY"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (messages.isNotEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = {
                            val transcript = messages.joinToString("\n\n") { m ->
                                val who = if (m.isUser) "You" else m.modelName.ifBlank { m.roleUsed }
                                val think = if (m.thinkingContent.isNotBlank()) "[Thinking]\n${m.thinkingContent}\n\n" else ""
                                "$who:\n$think${m.content}"
                            }
                            val ok = ClipboardHelper.copyToClipboard(context, "LocalForge Transcript", transcript)
                            onNotify(if (ok) "Copied ${messages.size} messages to clipboard" else "Clipboard unavailable")
                        },
                        modifier = Modifier.testTag("chat_copy_transcript_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.ContentCopy,
                            contentDescription = stringResource(R.string.action_copy_transcript),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = onClearChat,
                        modifier = Modifier.testTag("chat_clear_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.DeleteSweep,
                            contentDescription = stringResource(R.string.chat_clear),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // Quick Deck Strip — surfaces 1-tap context controls & connected tools (Hub, Photo Lab, Math, Voice Tuner, Export)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            FilterChip(
                selected = personalContextEnabled,
                onClick = { onTogglePersonalContext(!personalContextEnabled) },
                label = {
                    Text(
                        text = if (personalContextEnabled) "Ctx ON" else "Ctx OFF",
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        softWrap = false
                    )
                },
                modifier = Modifier.testTag("chat_ai_context_toggle")
            )
            FilterChip(
                selected = allowExtendedResponses,
                onClick = { onToggleExtendedResponses(!allowExtendedResponses) },
                label = {
                    Text(
                        text = if (allowExtendedResponses) "∞ ON" else "∞ Limit",
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        softWrap = false
                    )
                },
                modifier = Modifier.testTag("chat_unlimited_toggle_chip")
            )
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.testTag("chat_blackboard_pill")
            ) {
                Text(
                    text = "BB ∞",
                    style = MaterialTheme.typography.labelSmall,
                    color = accents.custom,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                )
            }
            FilterChip(
                selected = false,
                onClick = { onOpenDeckTab(CommandDeckTab.HUB) },
                leadingIcon = { Icon(Icons.Filled.Dashboard, contentDescription = null, modifier = Modifier.size(16.dp)) },
                label = { Text("Hub & Tune", style = MaterialTheme.typography.labelSmall) },
                modifier = Modifier.testTag("chat_quick_hub_chip")
            )
            FilterChip(
                selected = false,
                onClick = { onOpenDeckTab(CommandDeckTab.GLOBE) },
                leadingIcon = { Icon(Icons.Filled.Waves, contentDescription = null, modifier = Modifier.size(16.dp)) },
                label = { Text("Globe", style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false) },
                modifier = Modifier.testTag("chat_quick_globe_chip")
            )
            FilterChip(
                selected = false,
                onClick = { onOpenDeckTab(CommandDeckTab.DISTANCE_LAB) },
                leadingIcon = { Icon(Icons.Filled.Waves, contentDescription = null, modifier = Modifier.size(16.dp)) },
                label = { Text("Resonance", style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false) },
                modifier = Modifier.testTag("chat_quick_resonance_chip")
            )
            FilterChip(
                selected = false,
                onClick = { onOpenDeckTab(CommandDeckTab.VISUAL_LAB) },
                leadingIcon = { Icon(Icons.Filled.CameraAlt, contentDescription = null, modifier = Modifier.size(16.dp)) },
                label = { Text("Photo Lab", style = MaterialTheme.typography.labelSmall) },
                modifier = Modifier.testTag("chat_quick_photo_lab_chip")
            )
            FilterChip(
                selected = false,
                onClick = { onOpenDeckTab(CommandDeckTab.MATH_LAB) },
                leadingIcon = { Icon(Icons.Filled.Calculate, contentDescription = null, modifier = Modifier.size(16.dp)) },
                label = { Text("Math", style = MaterialTheme.typography.labelSmall) },
                modifier = Modifier.testTag("chat_quick_math_chip")
            )
            FilterChip(
                selected = false,
                onClick = { onOpenDeckTab(CommandDeckTab.VOICE_TUNER) },
                leadingIcon = { Icon(Icons.Filled.GraphicEq, contentDescription = null, modifier = Modifier.size(16.dp)) },
                label = { Text("Voice Tune", style = MaterialTheme.typography.labelSmall) },
                modifier = Modifier.testTag("chat_quick_voice_chip")
            )
            FilterChip(
                selected = false,
                onClick = onOpenExportSheet,
                leadingIcon = { Icon(Icons.Filled.SaveAlt, contentDescription = null, modifier = Modifier.size(16.dp)) },
                label = { Text("Export ZIP", style = MaterialTheme.typography.labelSmall) },
                modifier = Modifier.testTag("chat_quick_export_chip")
            )
        }

        // Voice & Creative Soundscape Channel Strip (Standard Voice | Electricity 60Hz Creative Persona)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                VoicePersonaChannel.entries.forEach { ch ->
                    val selected = voiceState.channel == ch
                    val tint = if (ch == VoicePersonaChannel.ELECTRICITY) accents.main else accents.coder
                    FilterChip(
                        selected = selected,
                        onClick = { onSelectVoiceChannel(ch) },
                        modifier = Modifier.testTag("voice_channel_${ch.key}"),
                        leadingIcon = {
                            Icon(
                                imageVector = if (ch == VoicePersonaChannel.ELECTRICITY) Icons.Filled.Bolt else Icons.Filled.RecordVoiceOver,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        label = {
                            Text(
                                text = if (ch == VoicePersonaChannel.ELECTRICITY) "60Hz Voice" else "Standard",
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                softWrap = false
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = tint.copy(alpha = 0.18f),
                            selectedLabelColor = tint,
                            selectedLeadingIconColor = tint
                        )
                    )
                }
            }

            IconButton(
                onClick = onToggleAmbientHum,
                modifier = Modifier.testTag("chat_ambient_hum_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.GraphicEq,
                    contentDescription = "Toggle 60Hz ambient electrical hum synth",
                    tint = if (voiceState.ambientAudioOn) accents.main else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            IconButton(
                onClick = onToggleAutoSpeak,
                modifier = Modifier.testTag("chat_tts_toggle_button")
            ) {
                Icon(
                    imageVector = if (voiceState.autoSpeakReplies) Icons.AutoMirrored.Filled.VolumeUp else Icons.AutoMirrored.Filled.VolumeOff,
                    contentDescription = "Toggle spoken TTS replies",
                    tint = if (voiceState.autoSpeakReplies) accents.custom else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        if (voiceState.isListening || !voiceState.lastError.isNullOrBlank()) {
            Surface(
                color = if (voiceState.isListening) accents.main.copy(alpha = 0.14f) else MaterialTheme.colorScheme.errorContainer,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
            ) {
                Text(
                    text = if (voiceState.isListening) {
                        val live = voiceState.partialTranscript.ifBlank { "Speak now…" }
                        "Listening (${voiceState.channel.label}): $live"
                    } else {
                        voiceState.lastError.orEmpty()
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = if (voiceState.isListening) accents.main else MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                )
            }
        }

        // Message stream or welcome/empty state
        if (messages.isEmpty() && !streaming.isActive) {
            RouterEmptyState(
                models = models,
                onOpenVault = onOpenVault,
                onPickStarterPrompt = { starter ->
                    inputText = starter
                },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            )
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(messages, key = { it.id }) { msg ->
                    ChatBubbleCard(
                        message = msg,
                        onSendCodeToForge = onSendCodeToForge,
                        onFeedbackMessage = onFeedbackMessage,
                        onNotify = onNotify
                    )
                }
                if (streaming.isActive) {
                    item(key = "streaming_bubble") {
                        StreamingBubbleCard(streaming = streaming)
                    }
                }
            }
        }

        // Role / Pipeline routing chips
        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 2.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp, bottom = 10.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    RoutingMode.entries.forEach { mode ->
                        val selected = routingMode == mode
                        val chipAccent = when (mode) {
                            RoutingMode.AUTO -> MaterialTheme.colorScheme.primary
                            RoutingMode.NCM_LOOP -> accents.reasoning
                            RoutingMode.MAIN -> accents.main
                            RoutingMode.CODER -> accents.coder
                            RoutingMode.REASONING -> accents.reasoning
                            RoutingMode.PIPELINE -> accents.custom
                        }
                        val slotModelName = when (mode) {
                            RoutingMode.MAIN -> GgufTaskRouter.findModelForRole(ModelRole.MAIN, models)?.displayName
                            RoutingMode.CODER -> GgufTaskRouter.findModelForRole(ModelRole.CODER, models)?.displayName
                            RoutingMode.REASONING -> GgufTaskRouter.findModelForRole(ModelRole.REASONING, models)?.displayName
                            else -> null
                        }
                        FilterChip(
                            selected = selected,
                            onClick = { onSelectRoutingMode(mode) },
                            modifier = Modifier.testTag("route_chip_${mode.name.lowercase()}"),
                            label = {
                                Text(
                                    text = if (slotModelName != null) {
                                        "${mode.badge} · ${slotModelName.take(10)}"
                                    } else {
                                        mode.label
                                    },
                                    style = MaterialTheme.typography.labelMedium
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = when (mode) {
                                        RoutingMode.AUTO -> Icons.Filled.AutoAwesome
                                        RoutingMode.NCM_LOOP -> Icons.Filled.AutoMode
                                        RoutingMode.MAIN -> Icons.Filled.Hub
                                        RoutingMode.CODER -> Icons.Filled.Code
                                        RoutingMode.REASONING -> Icons.Filled.Psychology
                                        RoutingMode.PIPELINE -> Icons.Filled.Build
                                    },
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = chipAccent.copy(alpha = 0.18f),
                                selectedLabelColor = chipAccent,
                                selectedLeadingIconColor = chipAccent
                            ),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = selected,
                                borderColor = MaterialTheme.colorScheme.outlineVariant,
                                selectedBorderColor = chipAccent.copy(alpha = 0.55f)
                            )
                        )
                    }
                }

                Spacer(Modifier.height(8.dp))

                // Attached image preview strip (zero-permission Photo Picker)
                if (attachedImage != null) {
                    val previewBitmap = remember(attachedImage.localCachePath) {
                        runCatching { BitmapFactory.decodeFile(attachedImage.localCachePath)?.asImageBitmap() }.getOrNull()
                    }
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(1.dp, accents.coder.copy(alpha = 0.45f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            if (previewBitmap != null) {
                                Image(
                                    bitmap = previewBitmap,
                                    contentDescription = attachedImage.displayName,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = attachedImage.displayName,
                                    style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${attachedImage.widthPx}×${attachedImage.heightPx} (${attachedImage.orientationLabel}) · ${attachedImage.formatLabel} · ${attachedImage.dominantHex}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "Decoded (${attachedImage.decoderLabel}) · ${attachedImage.contrastLabel} contrast · text-only GGUF metadata mode",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = accents.coder,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(
                                onClick = onClearAttachedImage,
                                modifier = Modifier.testTag("chat_clear_image_button")
                            ) {
                                Icon(Icons.Filled.Close, contentDescription = "Remove attached image")
                            }
                        }
                    }
                }

                // Attached document / PDF / video preview strip (universal offline ingest)
                if (attachedDocument != null) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(1.dp, accents.main.copy(alpha = 0.45f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(Icons.Filled.AttachFile, contentDescription = null, tint = accents.main, modifier = Modifier.size(22.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${attachedDocument.kind.label}: ${attachedDocument.displayName}",
                                    style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = attachedDocument.headline,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = accents.main,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(
                                onClick = onClearAttachedDocument,
                                modifier = Modifier.testTag("chat_clear_doc_button")
                            ) {
                                Icon(Icons.Filled.Close, contentDescription = "Remove attached document")
                            }
                        }
                    }
                }

                // Spacious 2-row composer so prompt text never wraps into a tiny vertical column on Galaxy A16
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {

                    OutlinedTextField(
                        value = inputText,
                        onValueChange = { inputText = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 54.dp)
                            .testTag("chat_prompt_input"),
                        textStyle = MaterialTheme.typography.bodyMedium,
                        placeholder = {
                            Text(
                                text = stringResource(R.string.chat_placeholder),
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        minLines = 1,
                        maxLines = 6,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = {
                            if (inputText.isNotBlank() || attachedImage != null || attachedDocument != null) {
                                onSendPrompt(inputText)
                                inputText = ""
                            }
                            keyboard?.hide()
                            focusManager.clearFocus()
                        }),
                        shape = RoundedCornerShape(16.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = MaterialTheme.colorScheme.onSurface,
                            unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                            cursorColor = MaterialTheme.colorScheme.primary,
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer
                        )
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            IconButton(
                                onClick = {
                                    photoPickerLauncher.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                                    )
                                },
                                modifier = Modifier.testTag("chat_add_image_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.AddPhotoAlternate,
                                    contentDescription = "Add photos or videos from gallery",
                                    tint = if (attachedImage != null) accents.coder else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            IconButton(
                                onClick = {
                                    docPickerLauncher.launch(arrayOf("text/*", "application/pdf", "video/*", "application/json", "*/*"))
                                },
                                modifier = Modifier.testTag("chat_attach_doc_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.AttachFile,
                                    contentDescription = "Attach text, PDF, or video file",
                                    tint = if (attachedDocument != null) accents.main else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            IconButton(
                                onClick = { folderPickerLauncher.launch(null) },
                                modifier = Modifier.testTag("chat_attach_folder_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.FolderOpen,
                                    contentDescription = "Select folder for context",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            IconButton(
                                onClick = {
                                    val clip = ClipboardHelper.readClipboardText(context)
                                    if (!clip.isNullOrBlank()) {
                                        inputText = if (inputText.isBlank()) clip else "$inputText\n$clip"
                                        onNotify("Pasted from clipboard")
                                    } else {
                                        onNotify("Clipboard is empty")
                                    }
                                },
                                modifier = Modifier.testTag("chat_paste_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.ContentPaste,
                                    contentDescription = stringResource(R.string.action_paste),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            IconButton(
                                onClick = {
                                    val hasMic = ContextCompat.checkSelfPermission(
                                        context,
                                        Manifest.permission.RECORD_AUDIO
                                    ) == PackageManager.PERMISSION_GRANTED
                                    if (hasMic) {
                                        onToggleVoiceListen()
                                    } else {
                                        micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                    }
                                },
                                modifier = Modifier.testTag("chat_mic_button")
                            ) {
                                Icon(
                                    imageVector = if (voiceState.isListening) Icons.Filled.MicOff else Icons.Filled.Mic,
                                    contentDescription = if (voiceState.isListening) "Stop voice input" else "Speak to voice channel",
                                    tint = if (voiceState.isListening) MaterialTheme.colorScheme.error else accents.main
                                )
                            }
                        }

                        if (streaming.isActive) {
                            Surface(
                                onClick = onStopGeneration,
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("chat_stop_button")
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Filled.Stop,
                                        contentDescription = stringResource(R.string.chat_stop),
                                        tint = MaterialTheme.colorScheme.onError
                                    )
                                }
                            }
                        } else {
                            val canSend = inputText.isNotBlank() || attachedImage != null || attachedDocument != null
                            Surface(
                                onClick = {
                                    if (canSend) {
                                        onSendPrompt(inputText)
                                        inputText = ""
                                        keyboard?.hide()
                                        focusManager.clearFocus()
                                    }
                                },
                                shape = CircleShape,
                                color = if (canSend) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                },
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("chat_send_button")
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.Send,
                                        contentDescription = stringResource(R.string.chat_send),
                                        tint = if (canSend) {
                                            MaterialTheme.colorScheme.onPrimary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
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

@Composable
private fun RouterEmptyState(
    models: List<GgufModelEntity>,
    onOpenVault: () -> Unit,
    onPickStarterPrompt: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val accents = LocalRoleAccents.current
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(156.dp)
                    .clip(RoundedCornerShape(20.dp))
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_forge_banner_1797571654175),
                    contentDescription = stringResource(R.string.cd_forge_banner),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.horizontalGradient(
                                colors = listOf(
                                    Color(0xEE0B0E14),
                                    Color(0xB80B0E14),
                                    Color(0x220B0E14)
                                )
                            )
                        )
                        .padding(18.dp)
                ) {
                    Column(
                        verticalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxSize()
                    ) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = accents.coder.copy(alpha = 0.16f),
                            border = BorderStroke(1.dp, accents.coder.copy(alpha = 0.4f))
                        ) {
                            Text(
                                text = "ON-DEVICE MULTI-GGUF ORCHESTRATOR",
                                style = MaterialTheme.typography.labelSmall,
                                color = accents.coder,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                        Column {
                            Text(
                                text = stringResource(R.string.chat_empty_title),
                                style = MaterialTheme.typography.headlineSmall,
                                color = Color.White
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "Route @main, @coder, @reason, or chain Reason → Code 100% offline.",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFFD0D9E8)
                            )
                        }
                    }
                }
            }
        }

        if (models.isEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, accents.main.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(18.dp)) {
                        Text(
                            text = stringResource(R.string.chat_no_model_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = accents.main
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = stringResource(R.string.chat_no_model_body),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(14.dp))
                        Button(
                            onClick = onOpenVault,
                            modifier = Modifier.testTag("empty_open_vault_button"),
                            colors = ButtonDefaults.buttonColors(containerColor = accents.main, contentColor = Color(0xFF1A1000))
                        ) {
                            Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.chat_go_to_vault))
                        }
                    }
                }
            }
        }

        item {
            Text(
                text = "QUICK ROUTING COMMANDS",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        val starters = listOf(
            Triple(ModelRole.REASONING, "@ncm Reflect recursively on how coupled Kuramoto oscillators mirror memory coherence and curiosity", "NCM Recursive Loop ↻"),
            Triple(ModelRole.CODER, "@coder Build a dark-mode Pomodoro timer HTML/CSS/JS app with sound alert", "Code a runnable app"),
            Triple(ModelRole.REASONING, "@reason Compare recursion vs iteration for tree traversal with step-by-step memory tradeoffs", "Deep reasoning trace"),
            Triple(ModelRole.CUSTOM, "@pipeline Design and code a Kotlin Jetpack Compose expense tracker MainActivity", "Reason → Code chain")
        )

        items(starters) { (role, prompt, title) ->
            Surface(
                onClick = { onPickStarterPrompt(prompt) },
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    RoleBadge(
                        role = role,
                        customLabel = if (role == ModelRole.CUSTOM) "CHAIN" else null
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = prompt,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ChatBubbleCard(
    message: ChatMessageEntity,
    onSendCodeToForge: (language: String, code: String) -> Unit,
    onFeedbackMessage: (ChatMessageEntity, Boolean) -> Unit,
    onNotify: (String) -> Unit
) {
    val context = LocalContext.current
    val accents = LocalRoleAccents.current
    val role = ModelRole.fromKey(message.roleUsed)
    val accent = accents.forRole(role)
    var showThinking by rememberSaveable(message.id) { mutableStateOf(false) }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (message.isUser) Alignment.End else Alignment.Start
    ) {
        Surface(
            shape = RoundedCornerShape(
                topStart = 18.dp,
                topEnd = 18.dp,
                bottomStart = if (message.isUser) 18.dp else 4.dp,
                bottomEnd = if (message.isUser) 4.dp else 18.dp
            ),
            color = if (message.isUser) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainer
            },
            border = BorderStroke(
                1.dp,
                if (message.isUser) MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                else accent.copy(alpha = 0.28f)
            ),
            modifier = Modifier.widthIn(max = 560.dp)
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                if (!message.isUser) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        RoleBadge(role = role)
                        Text(
                            text = message.modelName.ifBlank { role.label },
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (message.tokensPerSec > 0f) {
                            MetricPill(
                                text = String.format(Locale.US, "%.1f t/s", message.tokensPerSec),
                                accent = accent
                            )
                        }
                    }
                    if (message.routeNote.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = message.routeNote,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (message.activeEngramTitles.isNotBlank()) {
                        val engramList = message.activeEngramTitles.split('|').filter { it.isNotBlank() }
                        if (engramList.isNotEmpty()) {
                            Spacer(Modifier.height(6.dp))
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                engramList.forEach { title ->
                                    MetricPill(
                                        text = "⚡ $title",
                                        accent = accents.reasoning
                                    )
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }

                if (message.thinkingContent.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = accents.reasoning.copy(alpha = 0.1f),
                        border = BorderStroke(1.dp, accents.reasoning.copy(alpha = 0.3f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp)
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { showThinking = !showThinking }
                                    .heightIn(min = 36.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = stringResource(R.string.chat_thinking_trace),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = accents.reasoning
                                )
                                Icon(
                                    imageVector = if (showThinking) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                    contentDescription = null,
                                    tint = accents.reasoning,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            AnimatedVisibility(visible = showThinking) {
                                Text(
                                    text = message.thinkingContent,
                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(top = 6.dp)
                                )
                            }
                        }
                    }
                }

                if (message.isUser) {
                    Text(
                        text = message.content.ifBlank { "(Empty prompt)" },
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                } else if (com.example.engine.RecursiveTurnPipeline.isPoisonedOutput(message.content)) {
                    Text(
                        text = "Model returned no tokens (blocked from memory). Try lowering context length in Hub & Tune or re-sending.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    MarkdownMessageContent(
                        text = message.content,
                        onSendCodeToForge = onSendCodeToForge
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    horizontalArrangement = Arrangement.End
                ) {
                    if (!message.isUser) {
                        IconButton(
                            onClick = { onFeedbackMessage(message, true) },
                            modifier = Modifier.testTag("chat_feedback_up_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.ThumbUp,
                                contentDescription = "Reinforce reply",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        IconButton(
                            onClick = { onFeedbackMessage(message, false) },
                            modifier = Modifier.testTag("chat_feedback_down_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.ThumbDown,
                                contentDescription = "Adjust tuning from reply",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                    IconButton(
                        onClick = {
                            val payload = if (message.thinkingContent.isNotBlank()) {
                                "${message.thinkingContent}\n\n${message.content}"
                            } else {
                                message.content
                            }
                            val ok = ClipboardHelper.copyToClipboard(context, "LocalForge Message", payload)
                            onNotify(if (ok) "Copied message" else "Clipboard unavailable")
                        },
                        modifier = Modifier.testTag("chat_copy_message_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.ContentCopy,
                            contentDescription = stringResource(R.string.action_copy),
                            tint = if (message.isUser) {
                                MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.72f)
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StreamingBubbleCard(streaming: StreamingChatState) {
    val accents = LocalRoleAccents.current
    val role = ModelRole.fromKey(streaming.roleKey)
    val accent = accents.forRole(role)
    val (thinking, answer) = remember(streaming.accumulatedRaw) {
        GgufTaskRouter.splitThinking(streaming.accumulatedRaw)
    }

    Surface(
        shape = RoundedCornerShape(18.dp, 18.dp, 18.dp, 4.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.55f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                RoleBadge(role = role)
                Text(
                    text = streaming.phaseLabel.ifBlank { streaming.modelName },
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (streaming.tokensPerSec > 0f) {
                    MetricPill(
                        text = String.format(Locale.US, "%.1f t/s", streaming.tokensPerSec),
                        accent = accent
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp),
                color = accent,
                trackColor = accent.copy(alpha = 0.16f)
            )
            Spacer(Modifier.height(8.dp))
            if (thinking.isNotBlank()) {
                Text(
                    text = "Thinking: ${thinking.takeLast(320)}",
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = accents.reasoning
                )
                Spacer(Modifier.height(6.dp))
            }
            Text(
                text = answer.ifBlank {
                    if (thinking.isNotBlank()) "Synthesizing final answer…" else "Loading GGUF context & streaming tokens…"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

private sealed interface MessageSegment {
    data class PlainText(val text: String) : MessageSegment
    data class CodeBlock(val language: String, val pathHint: String, val code: String) : MessageSegment
}

@Composable
private fun MarkdownMessageContent(
    text: String,
    onSendCodeToForge: (language: String, code: String) -> Unit
) {
    val context = LocalContext.current
    val accents = LocalRoleAccents.current
    val segments = remember(text) { parseMessageSegments(text) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        segments.forEach { seg ->
            when (seg) {
                is MessageSegment.PlainText -> {
                    if (seg.text.isNotBlank()) {
                        FormattedMarkdownParagraphs(
                            raw = seg.text,
                            codeTint = accents.coder
                        )
                    }
                }
                is MessageSegment.CodeBlock -> {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = accents.codeBackground,
                        border = BorderStroke(1.dp, accents.codeBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(Color(0xFF111827))
                                    .padding(horizontal = 10.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = seg.pathHint.ifBlank { seg.language.uppercase().ifBlank { "CODE" } },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = accents.coder,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    TextButton(
                                        onClick = {
                                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                            cm.setPrimaryClip(ClipData.newPlainText("LocalForge Code", seg.code))
                                        },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                                    ) {
                                        Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(14.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text(stringResource(R.string.chat_copy_code), style = MaterialTheme.typography.labelSmall)
                                    }
                                    TextButton(
                                        onClick = { onSendCodeToForge(seg.language, seg.code) },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                                    ) {
                                        Icon(Icons.Filled.Build, contentDescription = null, modifier = Modifier.size(14.dp), tint = accents.main)
                                        Spacer(Modifier.width(4.dp))
                                        Text(
                                            stringResource(R.string.chat_send_to_forge),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = accents.main
                                        )
                                    }
                                }
                            }
                            Text(
                                text = seg.code,
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontSize = 12.sp,
                                    lineHeight = 18.sp
                                ),
                                color = Color(0xFFE2E8F0),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState())
                                    .padding(12.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun parseMessageSegments(input: String): List<MessageSegment> {
    val regex = Regex("```([a-zA-Z0-9_+.-]*)(?::([^\\n`]+))?\\s*\\n([\\s\\S]*?)```")
    val out = mutableListOf<MessageSegment>()
    var cursor = 0
    for (m in regex.findAll(input)) {
        if (m.range.first > cursor) {
            out += MessageSegment.PlainText(input.substring(cursor, m.range.first).trim())
        }
        out += MessageSegment.CodeBlock(
            language = m.groupValues[1].trim(),
            pathHint = m.groupValues[2].trim(),
            code = m.groupValues[3].trimEnd()
        )
        cursor = m.range.last + 1
    }
    if (cursor < input.length) {
        out += MessageSegment.PlainText(input.substring(cursor).trim())
    }
    return out
}

@Composable
private fun FormattedMarkdownParagraphs(raw: String, codeTint: Color) {
    val lines = remember(raw) { raw.lines() }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        lines.forEach { rawLine ->
            val line = rawLine.trimEnd()
            if (line.isBlank()) {
                Spacer(Modifier.height(2.dp))
                return@forEach
            }
            when {
                line.startsWith("### ") -> Text(
                    text = formatInlineMarkdown(line.removePrefix("### "), codeTint),
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface
                )
                line.startsWith("## ") -> Text(
                    text = formatInlineMarkdown(line.removePrefix("## "), codeTint),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface
                )
                line.startsWith("* ") || line.startsWith("- ") -> Text(
                    text = formatInlineMarkdown("• ${line.substring(2)}", codeTint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                else -> Text(
                    text = formatInlineMarkdown(line, codeTint),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

private fun formatInlineMarkdown(line: String, codeTint: Color): androidx.compose.ui.text.AnnotatedString {
    return androidx.compose.ui.text.buildAnnotatedString {
        var i = 0
        while (i < line.length) {
            when {
                line.startsWith("**", i) -> {
                    val end = line.indexOf("**", i + 2)
                    if (end > i + 2) {
                        pushStyle(androidx.compose.ui.text.SpanStyle(fontWeight = androidx.compose.ui.text.font.FontWeight.Bold))
                        append(line.substring(i + 2, end))
                        pop()
                        i = end + 2
                    } else {
                        append("**")
                        i += 2
                    }
                }
                line[i] == '`' -> {
                    val end = line.indexOf('`', i + 1)
                    if (end > i + 1) {
                        pushStyle(
                            androidx.compose.ui.text.SpanStyle(
                                fontFamily = JetBrainsMonoFontFamily,
                                color = codeTint
                            )
                        )
                        append(line.substring(i + 1, end))
                        pop()
                        i = end + 1
                    } else {
                        append('`')
                        i += 1
                    }
                }
                else -> {
                    append(line[i])
                    i += 1
                }
            }
        }
    }
}
