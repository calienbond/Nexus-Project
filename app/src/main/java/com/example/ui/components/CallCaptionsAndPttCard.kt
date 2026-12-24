package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.engine.CallCaptionRelay
import com.example.engine.RtcDataMessage
import com.example.engine.WalkieTalkieChime
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalRoleAccents
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Live in-call captions & transcripts relayed over the existing WebRTC DataChannel
 * (`nexus-mesh-data`) using `[CAP]:speaker|text` frames.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LiveCallCaptionsCard(
    localSpeaker: String,
    dataMessages: List<RtcDataMessage>,
    isListeningVoice: Boolean,
    onToggleVoiceInput: () -> Unit,
    onSendDataMessage: (String) -> Unit,
    onShareTranscriptToAi: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val accents = LocalRoleAccents.current
    var captionDraft by remember { mutableStateOf("") }
    val timeFmt = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }
    val captions = remember(dataMessages) { CallCaptionRelay.extractCaptions(dataMessages, maxLines = 24) }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, accents.coder.copy(alpha = 0.45f)),
        modifier = modifier.fillMaxWidth().testTag("live_call_captions_card")
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        Icons.Filled.ClosedCaption,
                        contentDescription = "Live call captions",
                        tint = accents.coder,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        "LIVE CALL CAPTIONS & TRANSCRIPT",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = accents.coder
                    )
                }
                MetricPill(text = "${captions.size} lines", accent = accents.coder)
            }

            if (captions.isEmpty()) {
                Text(
                    "No caption lines yet. During a WebRTC call, send typed or dictated captions below to stream live subtitles over the encrypted DataChannel.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        captions.takeLast(6).forEach { cap ->
                            Text(
                                text = "${timeFmt.format(Date(cap.timestampMs))} [${if (cap.fromLocal) "You" else cap.speaker}] ${cap.text}",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                color = if (cap.fromLocal) accents.custom else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                IconButton(
                    onClick = onToggleVoiceInput,
                    modifier = Modifier.testTag("caption_mic_button")
                ) {
                    Icon(
                        Icons.Filled.Mic,
                        contentDescription = "Dictate caption",
                        tint = if (isListeningVoice) accents.reasoning else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                OutlinedTextField(
                    value = captionDraft,
                    onValueChange = { captionDraft = it },
                    placeholder = { Text("Relay live caption…") },
                    singleLine = true,
                    modifier = Modifier.weight(1f).testTag("caption_draft_input")
                )
                IconButton(
                    onClick = {
                        if (captionDraft.isNotBlank()) {
                            onSendDataMessage(CallCaptionRelay.encode(localSpeaker, captionDraft))
                            captionDraft = ""
                        }
                    },
                    modifier = Modifier.testTag("caption_send_button")
                ) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send caption", tint = accents.coder)
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        onSendDataMessage(CallCaptionRelay.encode(localSpeaker, "Audio check — reading you loud and clear."))
                    },
                    modifier = Modifier.testTag("caption_quick_check_button")
                ) {
                    Text("Send \"Audio Check\"", style = MaterialTheme.typography.labelSmall)
                }
                Button(
                    onClick = {
                        val transcript = CallCaptionRelay.formatTranscriptForAi(captions)
                        onShareTranscriptToAi(
                            "@main Please summarize and extract next actions from this P2P call transcript:\n\n$transcript"
                        )
                    },
                    enabled = captions.isNotEmpty(),
                    modifier = Modifier.testTag("caption_send_to_ai_button")
                ) {
                    Text("Summarize with AI", style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

/**
 * Optional Push-to-Talk (PTT) walkie-talkie control with acoustic chime feedback
 * (press chirp + release roger beep) and accessible Tap-Toggle fallback.
 */
@Composable
fun WalkieTalkiePttCard(
    isListeningVoice: Boolean,
    targetLabel: String,
    onToggleVoiceInput: () -> Unit,
    onSendTalkRing: () -> Unit,
    modifier: Modifier = Modifier
) {
    val accents = LocalRoleAccents.current
    var chimeEnabled by remember { mutableStateOf(true) }
    var isHoldingPtt by remember { mutableStateOf(false) }
    var lastPttNote by remember { mutableStateOf("Hold to talk (or tap for hands-free toggle).") }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, (if (isHoldingPtt || isListeningVoice) accents.reasoning else accents.main).copy(alpha = 0.50f)),
        modifier = modifier.fillMaxWidth().testTag("walkie_talkie_ptt_card")
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        if (isHoldingPtt || isListeningVoice) Icons.Filled.GraphicEq else Icons.Filled.RecordVoiceOver,
                        contentDescription = "Walkie talkie",
                        tint = if (isHoldingPtt || isListeningVoice) accents.reasoning else accents.main,
                        modifier = Modifier.size(18.dp)
                    )
                    Column {
                        Text(
                            "PUSH-TO-TALK WALKIE-TALKIE",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = accents.main
                        )
                        Text(
                            "Target: $targetLabel",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Chime", style = MaterialTheme.typography.labelSmall)
                    Spacer(Modifier.width(4.dp))
                    Switch(
                        checked = chimeEnabled,
                        onCheckedChange = { chimeEnabled = it },
                        modifier = Modifier.testTag("ptt_chime_switch")
                    )
                }
            }

            // Large tactile >= 64.dp Push-to-Talk surface supporting both Hold and Tap
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = if (isHoldingPtt || isListeningVoice) MaterialTheme.colorScheme.errorContainer
                else MaterialTheme.colorScheme.primaryContainer,
                border = BorderStroke(
                    1.5.dp,
                    if (isHoldingPtt || isListeningVoice) accents.reasoning else accents.main
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 64.dp)
                    .pointerInput(chimeEnabled, isListeningVoice) {
                        detectTapGestures(
                            onTap = {
                                if (!isListeningVoice) {
                                    WalkieTalkieChime.playKeyDownChime(chimeEnabled)
                                    onToggleVoiceInput()
                                    lastPttNote = "PTT live — tap again to end with roger beep."
                                } else {
                                    onToggleVoiceInput()
                                    WalkieTalkieChime.playRogerBeep(chimeEnabled)
                                    onSendTalkRing()
                                    lastPttNote = "Roger beep sent + talk ping to $targetLabel."
                                }
                            },
                            onPress = {
                                isHoldingPtt = true
                                WalkieTalkieChime.playKeyDownChime(chimeEnabled)
                                lastPttNote = "Transmitting PTT…"
                                val released = tryAwaitRelease()
                                isHoldingPtt = false
                                if (released) {
                                    WalkieTalkieChime.playRogerBeep(chimeEnabled)
                                    lastPttNote = "Over — roger chime played."
                                }
                            }
                        )
                    }
                    .testTag("walkie_talkie_ptt_button")
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Icon(
                        if (isHoldingPtt || isListeningVoice) Icons.Filled.GraphicEq else Icons.Filled.Mic,
                        contentDescription = "Push to talk",
                        tint = if (isHoldingPtt || isListeningVoice) MaterialTheme.colorScheme.onErrorContainer
                        else MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (isHoldingPtt || isListeningVoice) "TRANSMITTING — RELEASE / TAP OVER"
                        else "HOLD OR TAP TO TALK",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = if (isHoldingPtt || isListeningVoice) MaterialTheme.colorScheme.onErrorContainer
                        else MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }

            Text(
                text = lastPttNote,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/**
 * Customizable per-friend quick-reply chips bar persisted locally via QuickReplyTemplates.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun QuickReplyChipsBar(
    friendId: String,
    onSendQuickReply: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var mapState by remember { mutableStateOf(com.example.engine.QuickReplyTemplates.load(ctx)) }
    var showAdd by remember { mutableStateOf(false) }
    var draft by remember { mutableStateOf("") }
    val chips = remember(mapState, friendId) {
        com.example.engine.QuickReplyTemplates.repliesFor(mapState, friendId)
    }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            chips.forEach { reply ->
                Surface(
                    onClick = { onSendQuickReply(reply) },
                    shape = RoundedCornerShape(999.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.heightIn(min = 48.dp).testTag("quick_reply_chip_${reply.take(10).lowercase().replace(' ', '_')}")
                ) {
                    Row(
                        modifier = Modifier.padding(start = 10.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = reply,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            maxLines = 1
                        )
                    }
                }
            }
            OutlinedButton(
                onClick = { showAdd = !showAdd },
                modifier = Modifier.heightIn(min = 48.dp).testTag("quick_reply_edit_toggle")
            ) {
                Text(if (showAdd) "Done" else "+ Chip", style = MaterialTheme.typography.labelSmall)
            }
        }
        if (showAdd) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    label = { Text("Add quick reply for this friend") },
                    singleLine = true,
                    modifier = Modifier.weight(1f).testTag("quick_reply_input")
                )
                Button(
                    onClick = {
                        if (draft.isNotBlank()) {
                            val next = com.example.engine.QuickReplyTemplates.addReply(mapState, friendId, draft)
                            mapState = next
                            com.example.engine.QuickReplyTemplates.save(ctx, next)
                            draft = ""
                        }
                    },
                    modifier = Modifier.testTag("quick_reply_add_button")
                ) {
                    Text("Add", style = MaterialTheme.typography.labelSmall)
                }
            }
            if (chips.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    chips.forEach { reply ->
                        OutlinedButton(
                            onClick = {
                                val next = com.example.engine.QuickReplyTemplates.removeReply(mapState, friendId, reply)
                                mapState = next
                                com.example.engine.QuickReplyTemplates.save(ctx, next)
                            }
                        ) {
                            Text("Remove \"$reply\"", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
    }
}

