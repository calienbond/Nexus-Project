package com.example.ui.components

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.engine.MicListenerStatus
import com.example.engine.NexusMicListenerState
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalRoleAccents
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Compact, always-accessible continuous mic listener panel inside Comms:
 * - Runtime RECORD_AUDIO permission request with clear denied-state message.
 * - Toggle Listen / Pause (offline-preferred SpeechRecognizer + Vosk/whisper.cpp fallback note).
 * - Hard Stop / Mute button immediately cancels recognition, loop & retries and blocks broadcasts/context updates.
 * - Latest heard text + expandable append-only local listen log.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NexusMicListenerCard(
    micState: NexusMicListenerState,
    onEnable: () -> Unit,
    onPause: () -> Unit,
    onHardStopMute: () -> Unit,
    onPermissionDenied: () -> Unit,
    onToggleShareOverMesh: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val accents = LocalRoleAccents.current
    val ctx = LocalContext.current
    var showLog by remember { mutableStateOf(false) }
    val timeFmt = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }

    val permLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) onEnable() else onPermissionDenied()
    }

    val statusAccent = when (micState.status) {
        MicListenerStatus.LISTENING -> accents.custom
        MicListenerStatus.MUTED -> MaterialTheme.colorScheme.error
        MicListenerStatus.PERMISSION_NEEDED -> accents.reasoning
        MicListenerStatus.ERROR -> accents.reasoning
        MicListenerStatus.PAUSED -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, statusAccent.copy(alpha = 0.52f)),
        modifier = modifier.fillMaxWidth().testTag("mic_listener_card")
    ) {
        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
                        imageVector = when (micState.status) {
                            MicListenerStatus.LISTENING -> Icons.Filled.GraphicEq
                            MicListenerStatus.MUTED -> Icons.Filled.MicOff
                            else -> Icons.Filled.Mic
                        },
                        contentDescription = "Mic listener status",
                        tint = statusAccent,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "MIC LISTENER (:47470)",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = statusAccent
                    )
                }
                MetricPill(text = micState.status.label, accent = statusAccent)
            }

            if (micState.partialText.isNotBlank()) {
                Text(
                    text = "Hearing: ${micState.partialText}",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = accents.custom,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            } else if (micState.latestHeardText.isNotBlank()) {
                Text(
                    text = "Latest: \"${micState.latestHeardText}\"",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (!micState.lastError.isNullOrBlank()) {
                Text(
                    text = micState.lastError,
                    style = MaterialTheme.typography.labelSmall,
                    color = accents.reasoning,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                if (micState.status == MicListenerStatus.LISTENING) {
                    OutlinedButton(
                        onClick = onPause,
                        modifier = Modifier.heightIn(min = 48.dp).testTag("mic_listener_pause_button")
                    ) {
                        Icon(Icons.Filled.Pause, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Pause", style = MaterialTheme.typography.labelSmall)
                    }
                } else {
                    Button(
                        onClick = {
                            val granted = ContextCompat.checkSelfPermission(
                                ctx,
                                Manifest.permission.RECORD_AUDIO
                            ) == PackageManager.PERMISSION_GRANTED
                            if (granted) onEnable() else permLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("mic_listener_listen_button")
                    ) {
                        Icon(Icons.Filled.Mic, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(
                            if (micState.isMuted) "Unmute & Listen" else "Start Listening",
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }

                // Hard stop / mute button — cancels recognition loop & retries immediately
                OutlinedButton(
                    onClick = onHardStopMute,
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = if (micState.isMuted) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                    ),
                    border = BorderStroke(
                        1.dp,
                        if (micState.isMuted) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outline
                    ),
                    modifier = Modifier.heightIn(min = 48.dp).testTag("mic_listener_hard_mute_button")
                ) {
                    Icon(Icons.Filled.MicOff, contentDescription = "Hard stop and mute mic", modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(if (micState.isMuted) "Muted (Hard Stop)" else "Stop / Mute", style = MaterialTheme.typography.labelSmall)
                }

                OutlinedButton(
                    onClick = { showLog = !showLog },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("mic_listener_log_toggle")
                ) {
                    Icon(
                        if (showLog) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                        contentDescription = "Toggle listen log",
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(2.dp))
                    Text("Log (${micState.logEntryCount})", style = MaterialTheme.typography.labelSmall)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = when {
                            !micState.shareTranscriptsOverMesh -> "Transcripts: Private (on-device only)"
                            micState.isEncryptedBroadcastReady -> "Broadcast opt-in: AES-256-GCM encrypted"
                            else -> "Broadcast opt-in: Plaintext (set passphrase!)"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = when {
                            !micState.shareTranscriptsOverMesh -> accents.custom
                            micState.isEncryptedBroadcastReady -> accents.coder
                            else -> accents.reasoning
                        }
                    )
                    Text(
                        text = "Default OFF — broadcasts stay anonymous capability metadata only.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = micState.shareTranscriptsOverMesh,
                    onCheckedChange = onToggleShareOverMesh,
                    modifier = Modifier.testTag("mic_listener_share_opt_in_switch")
                )
            }

            AnimatedVisibility(visible = showLog) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        "Append-only log · offline SpeechRecognizer preferred (Vosk/whisper.cpp fallback ready) · broadcasts NEXUS_HEARD only when opted in or AES-256-GCM keyed; always feeds local GGUF delta spine.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (micState.recentEntries.isEmpty()) {
                        Text(
                            "No heard entries yet.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        micState.recentEntries.take(8).forEach { entry ->
                            Text(
                                text = "${timeFmt.format(Date(entry.timestampMs))} [${entry.source}|${entry.nodeId.take(6)}]${if (entry.deltaHash.isNotBlank()) " Δ#${entry.deltaHash.take(6)}" else ""}: ${entry.text}",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                color = if (entry.source == "LOCAL") MaterialTheme.colorScheme.onSurface else accents.coder,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}
