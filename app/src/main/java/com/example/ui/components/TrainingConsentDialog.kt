package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.example.engine.TrainingConsentAndSyncEngine
import com.example.engine.TrainingConsentState
import com.example.ui.theme.LocalRoleAccents

/**
 * First-launch & editable explicit opt-in consent dialog for AI training, Free Being expansion,
 * and 10-minute encrypted learning sync. Every category defaults OFF until explicitly toggled.
 * Strictly Google Play Creator Program compliant (no SMS, call logs, notification listener,
 * or MANAGE_EXTERNAL_STORAGE access).
 */
@Composable
fun TrainingConsentDialog(
    currentState: TrainingConsentState,
    onAcceptSelection: (TrainingConsentState) -> Unit,
    onDeclineKeepPrivate: () -> Unit
) {
    val accents = LocalRoleAccents.current
    var draft by remember(currentState) { mutableStateOf(currentState) }

    Dialog(onDismissRequest = onDeclineKeepPrivate) {
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainer,
            border = BorderStroke(1.dp, accents.coder.copy(alpha = 0.45f)),
            tonalElevation = 8.dp,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("training_consent_dialog")
        ) {
            Column(
                modifier = Modifier
                    .padding(18.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        Icons.Filled.Security,
                        contentDescription = null,
                        tint = accents.coder,
                        modifier = Modifier.size(22.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "OPT-IN PRIVACY & TRAINING",
                            style = MaterialTheme.typography.labelSmall,
                            color = accents.coder
                        )
                        Text(
                            text = TrainingConsentAndSyncEngine.DISCLOSURE_TITLE,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                Text(
                    text = TrainingConsentAndSyncEngine.DISCLOSURE_BODY,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                ConsentToggleRow(
                    title = "In-app messages & history",
                    subtitle = "Nexus chat, Comms threads, mic log & blackboard (NOT system SMS or call logs)",
                    checked = draft.shareInAppMessagesHistory,
                    testTag = "consent_toggle_messages",
                    onCheckedChange = { draft = draft.copy(shareInAppMessagesHistory = it) }
                )
                ConsentToggleRow(
                    title = "Anonymous network & mesh telemetry",
                    subtitle = "Link chain, peer counts, gateway LAN & Open AI node status",
                    checked = draft.shareNetworkTelemetry,
                    testTag = "consent_toggle_network",
                    onCheckedChange = { draft = draft.copy(shareNetworkTelemetry = it) }
                )
                ConsentToggleRow(
                    title = "Selected files (SAF picker)",
                    subtitle = "Only files/folders you explicitly pick — no broad storage permission",
                    checked = draft.shareSelectedFiles,
                    testTag = "consent_toggle_files",
                    onCheckedChange = { draft = draft.copy(shareSelectedFiles = it) }
                )
                ConsentToggleRow(
                    title = "Live camera / shared photos",
                    subtitle = "Only media captured or chosen via Camera / Photo Picker",
                    checked = draft.shareLiveCamera,
                    testTag = "consent_toggle_camera",
                    onCheckedChange = { draft = draft.copy(shareLiveCamera = it) }
                )
                ConsentToggleRow(
                    title = "10-minute auto-sync & update",
                    subtitle = "Syncs encrypted learning deltas every 10m; paused in Battery & Privacy mode",
                    checked = draft.enableTenMinAutoSync,
                    testTag = "consent_toggle_sync",
                    onCheckedChange = { draft = draft.copy(enableTenMinAutoSync = it) }
                )

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = accents.main.copy(alpha = 0.10f),
                    border = BorderStroke(1.dp, accents.main.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = draft.acknowledgeTrainingAndExpansion,
                            onCheckedChange = {
                                draft = draft.copy(acknowledgeTrainingAndExpansion = it)
                            },
                            modifier = Modifier.testTag("consent_ack_checkbox")
                        )
                        Text(
                            text = "I understand my selected opt-in data is used for local training & Free Being expansion (encrypted AES-256-GCM before network share).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onDeclineKeepPrivate,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("consent_decline_button")
                    ) {
                        Text("Keep Private", maxLines = 1)
                    }
                    Button(
                        onClick = {
                            onAcceptSelection(
                                draft.copy(
                                    hasSeenFirstLaunchPrompt = true,
                                    consentAccepted = draft.acknowledgeTrainingAndExpansion && draft.hasAnyDataCategoryOptIn
                                )
                            )
                        },
                        enabled = draft.acknowledgeTrainingAndExpansion && draft.hasAnyDataCategoryOptIn,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("consent_accept_button")
                    ) {
                        Text("Save Opt-In", maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun ConsentToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
            Text(
                subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.width(4.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag)
        )
    }
}
