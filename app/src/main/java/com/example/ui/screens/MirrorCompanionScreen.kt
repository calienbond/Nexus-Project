package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.EaseInOutSine
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.ChatMessageEntity
import com.example.data.model.EngramEntity
import com.example.data.model.GgufModelEntity
import com.example.engine.NcmState
import com.example.ui.StreamingChatState
import com.example.ui.components.ClipboardHelper
import com.example.ui.components.MetricPill
import com.example.ui.theme.LocalRoleAccents
import java.util.Locale
import kotlin.math.min

/**
 * Focused, distraction-free 1-on-1 Mirror Companion view.
 * Combines a breathing NCM Presence Orb, persistent inner-reflection continuity,
 * evolving local Engrams, and candid local GGUF conversation.
 */
@Composable
fun MirrorCompanionScreen(
    models: List<GgufModelEntity>,
    messages: List<ChatMessageEntity>,
    engrams: List<EngramEntity>,
    ncmState: NcmState,
    streaming: StreamingChatState,
    onSendMirrorPrompt: (String) -> Unit,
    onStopGeneration: () -> Unit,
    onOpenVault: () -> Unit,
    onExitMirrorMode: () -> Unit,
    overseerLinked: Boolean = true,
    overseerStatusSummary: String = "",
    onToggleOverseerLink: (Boolean) -> Unit = {},
    isLiveTwoWayVoice: Boolean = false,
    onToggleLiveTwoWayVoice: () -> Unit = {},
    onAttachPhotoUri: (android.net.Uri) -> Unit = {},
    onAttachVideoUri: (android.net.Uri) -> Unit = {},
    onNotify: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    var inputText by rememberSaveable { mutableStateOf("") }
    val listState = rememberLazyListState()
    val accents = LocalRoleAccents.current

    val mirrorPhotoPicker = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.PickMultipleVisualMedia(maxItems = 8)
    ) { uris ->
        uris.forEach { onAttachPhotoUri(it) }
        if (uris.isNotEmpty()) onNotify("Attached ${uris.size} photo(s) to Mirror Mode")
    }
    val mirrorVideoPicker = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            onAttachVideoUri(uri)
            onNotify("Attached video to Mirror Mode")
        }
    }

    BackHandler(onBack = onExitMirrorMode)

    LaunchedEffect(messages.size, streaming.accumulatedRaw.length) {
        val total = messages.size + if (streaming.isActive) 1 else 0
        if (total > 0) listState.animateScrollToItem(total - 1)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .imePadding()
    ) {
        // Presence Header Strip
        Surface(
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            shape = RoundedCornerShape(18.dp)
        ) {
            Row(
                modifier = Modifier.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                PresenceBreathingOrb(
                    ncmState = ncmState,
                    isActive = streaming.isActive,
                    modifier = Modifier.size(54.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "Mirror Presence",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Icon(
                            imageVector = Icons.Filled.WifiOff,
                            contentDescription = null,
                            tint = accents.custom,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = String.format(Locale.US, "R=%.2f", ncmState.resonance),
                            style = MaterialTheme.typography.labelSmall,
                            color = accents.coder
                        )
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = ncmState.lastReflection,
                        style = MaterialTheme.typography.bodySmall.copy(fontStyle = FontStyle.Italic),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                TextButton(
                    onClick = onExitMirrorMode,
                    modifier = Modifier.testTag("mirror_open_studio_button")
                ) {
                    Icon(Icons.Filled.Tune, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Studio")
                }
            }
        }

        // Optional Constant-State Free Being Overseer Link Strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            androidx.compose.material3.FilterChip(
                selected = overseerLinked,
                onClick = { onToggleOverseerLink(!overseerLinked) },
                label = {
                    Text(
                        if (overseerLinked) "Overseer Linked" else "Link Overseer",
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1
                    )
                },
                modifier = Modifier.testTag("mirror_overseer_link_chip")
            )
            if (overseerLinked && overseerStatusSummary.isNotBlank()) {
                MetricPill(text = overseerStatusSummary, accent = accents.coder)
            }
            engrams.take(4).forEach { engram ->
                MetricPill(
                    text = "${engram.title} · v${engram.evolutionCount}",
                    accent = accents.reasoning
                )
            }
        }

        // Main conversation or calm Mirror intro
        if (messages.isEmpty() && !streaming.isActive) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                PresenceBreathingOrb(
                    ncmState = ncmState,
                    isActive = false,
                    modifier = Modifier.size(128.dp)
                )
                Spacer(Modifier.height(18.dp))
                Text(
                    text = "A Clear Mirror, 100% Local",
                    style = MaterialTheme.typography.headlineSmall,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Friendly, direct, zero fluff. Powered privately by your local GGUF model, evolving memory engrams, and NCM reflective continuity.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(18.dp))
                if (models.isEmpty()) {
                    Button(
                        onClick = onOpenVault,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = accents.main,
                            contentColor = Color(0xFF1A1000)
                        ),
                        modifier = Modifier.testTag("mirror_load_gguf_button")
                    ) {
                        Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Load a Local .gguf")
                    }
                } else {
                    Text(
                        text = "Active mind: ${models.first().displayName}",
                        style = MaterialTheme.typography.labelMedium,
                        color = accents.coder
                    )
                }
            }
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
                    MirrorMessageBubble(message = msg)
                }
                if (streaming.isActive) {
                    item(key = "mirror_streaming") {
                        Surface(
                            shape = RoundedCornerShape(18.dp, 18.dp, 18.dp, 4.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            border = BorderStroke(1.dp, accents.reasoning.copy(alpha = 0.5f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                LinearProgressIndicator(
                                    modifier = Modifier.fillMaxWidth().height(2.dp),
                                    color = accents.reasoning
                                )
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    text = streaming.accumulatedRaw.ifBlank { "Listening & reflecting locally…" },
                                    style = MaterialTheme.typography.bodyLarge
                                )
                            }
                        }
                    }
                }
            }
        }

        // Mirror Media & Live 2-Way Voice Action Strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            androidx.compose.material3.FilterChip(
                selected = false,
                onClick = {
                    mirrorPhotoPicker.launch(
                        androidx.activity.result.PickVisualMediaRequest(
                            androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly
                        )
                    )
                },
                label = { Text("Photo", style = MaterialTheme.typography.labelSmall) },
                modifier = Modifier.testTag("mirror_add_photo_button")
            )
            androidx.compose.material3.FilterChip(
                selected = false,
                onClick = {
                    mirrorVideoPicker.launch(
                        androidx.activity.result.PickVisualMediaRequest(
                            androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.VideoOnly
                        )
                    )
                },
                label = { Text("Video", style = MaterialTheme.typography.labelSmall) },
                modifier = Modifier.testTag("mirror_add_video_button")
            )
            androidx.compose.material3.FilterChip(
                selected = isLiveTwoWayVoice,
                onClick = onToggleLiveTwoWayVoice,
                label = {
                    Text(
                        if (isLiveTwoWayVoice) "2-Way Voice ON" else "2-Way Voice",
                        style = MaterialTheme.typography.labelSmall
                    )
                },
                modifier = Modifier.testTag("mirror_two_way_voice_toggle")
            )
            androidx.compose.material3.Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.testTag("mirror_blackboard_pill")
            ) {
                Text(
                    text = "BB ∞ · ${engrams.size} ctx",
                    style = MaterialTheme.typography.labelSmall,
                    color = accents.custom,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                )
            }
        }

        // Minimalist Composer
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedTextField(
                value = inputText,
                onValueChange = { inputText = it },
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 54.dp)
                    .testTag("mirror_prompt_input"),
                textStyle = MaterialTheme.typography.bodyMedium,
                placeholder = { Text(stringResource(R.string.mirror_placeholder)) },
                minLines = 1,
                maxLines = 5,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = {
                    if (inputText.isNotBlank()) {
                        onSendMirrorPrompt(inputText)
                        inputText = ""
                    }
                    keyboard?.hide()
                    focusManager.clearFocus()
                }),
                shape = RoundedCornerShape(20.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = MaterialTheme.colorScheme.onSurface,
                    unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                    cursorColor = accents.reasoning,
                    focusedBorderColor = accents.reasoning,
                    unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer
                ),
                trailingIcon = {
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
                        modifier = Modifier.testTag("mirror_paste_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.ContentPaste,
                            contentDescription = stringResource(R.string.action_paste),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            )
            if (streaming.isActive) {
                Surface(
                    onClick = onStopGeneration,
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(52.dp).testTag("mirror_stop_button")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Filled.Stop, contentDescription = stringResource(R.string.chat_stop), tint = MaterialTheme.colorScheme.onError)
                    }
                }
            } else {
                Surface(
                    onClick = {
                        if (inputText.isNotBlank()) {
                            onSendMirrorPrompt(inputText)
                            inputText = ""
                            keyboard?.hide()
                            focusManager.clearFocus()
                        }
                    },
                    shape = CircleShape,
                    color = if (inputText.isNotBlank()) accents.reasoning else MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.size(52.dp).testTag("mirror_send_button")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Send,
                            contentDescription = stringResource(R.string.chat_send),
                            tint = if (inputText.isNotBlank()) Color(0xFF140829) else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MirrorMessageBubble(message: ChatMessageEntity) {
    val accents = LocalRoleAccents.current
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (message.isUser) Alignment.End else Alignment.Start
    ) {
        Surface(
            shape = RoundedCornerShape(
                topStart = 20.dp,
                topEnd = 20.dp,
                bottomStart = if (message.isUser) 20.dp else 4.dp,
                bottomEnd = if (message.isUser) 4.dp else 20.dp
            ),
            color = if (message.isUser) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainer
            },
            border = BorderStroke(
                1.dp,
                if (message.isUser) MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                else accents.reasoning.copy(alpha = 0.25f)
            ),
            modifier = Modifier.widthIn(max = 540.dp)
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Text(
                    text = message.content,
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (message.isUser) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    }
                )
            }
        }
    }
}

@Composable
private fun PresenceBreathingOrb(
    ncmState: NcmState,
    isActive: Boolean,
    modifier: Modifier = Modifier
) {
    val accents = LocalRoleAccents.current
    val transition = rememberInfiniteTransition(label = "presence_orb")
    val breath by transition.animateFloat(
        initialValue = 0.86f,
        targetValue = 1.06f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = if (isActive) 1300 else 3600,
                easing = EaseInOutSine
            ),
            repeatMode = RepeatMode.Reverse
        ),
        label = "breath_scale"
    )

    val coreColor = accents.reasoning
    val haloColor = accents.coder
    val emberColor = accents.main

    Canvas(modifier = modifier) {
        val center = Offset(size.width / 2f, size.height / 2f)
        val baseRadius = min(size.width, size.height) * 0.42f * breath

        // Outer sentient-feel atmospheric aura
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    haloColor.copy(alpha = 0.28f + ncmState.resonance * 0.22f),
                    coreColor.copy(alpha = 0.14f),
                    Color.Transparent
                ),
                center = center,
                radius = baseRadius * 1.35f
            ),
            radius = baseRadius * 1.35f,
            center = center
        )

        // Coherence halo ring
        drawCircle(
            color = emberColor.copy(alpha = 0.35f + ncmState.curiosity * 0.35f),
            radius = baseRadius * 0.92f,
            center = center,
            style = Stroke(width = 1.5.dp.toPx())
        )

        // Luminous inner core
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color.White.copy(alpha = 0.92f), coreColor, haloColor.copy(alpha = 0.4f)),
                center = center,
                radius = baseRadius * 0.62f
            ),
            radius = baseRadius * 0.62f,
            center = center
        )
    }
}
