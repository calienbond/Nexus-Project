package com.example.ui.components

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Podcasts
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.engine.DjSlotMode
import com.example.engine.PirateRadioEngine
import com.example.engine.PirateRadioState
import com.example.engine.WorldFileKind
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalRoleAccents

/**
 * Pirate Radio / Mesh Music Station & World Files shared library card.
 * OFF by default, zero autoplay, separate Listen and Broadcast opt-ins,
 * On-Air indicator + Hard Stop, Overseer/Human DJ handoff, copyright-respecting contributions.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PirateRadioCard(
    state: PirateRadioState,
    anonNodeId: String,
    isMicMuted: Boolean,
    onToggleListen: (Boolean) -> Unit,
    onToggleBroadcast: (Boolean) -> Unit,
    onHardStop: () -> Unit,
    onSetDjMode: (DjSlotMode) -> Unit,
    onSetStationDisplayName: (String) -> Unit,
    onAddTrack: (title: String, artist: String, uriString: String, licensed: Boolean) -> Unit,
    onRemoveTrack: (String) -> Unit,
    onAddWorldFile: (WorldFileKind, title: String, note: String, uriString: String, confirmed: Boolean) -> Unit,
    onRemoveWorldFile: (String) -> Unit,
    onAnnounceStation: () -> Unit,
    modifier: Modifier = Modifier
) {
    val accents = LocalRoleAccents.current
    var nameDraft by remember(state.stationDisplayName) { mutableStateOf(state.stationDisplayName) }
    var wfTitle by remember { mutableStateOf("") }
    var wfNote by remember { mutableStateOf("") }
    var wfKind by remember { mutableStateOf(WorldFileKind.TRACK) }
    var rightsConfirmed by remember { mutableStateOf(true) }
    var pickedAudioUri by remember { mutableStateOf("") }
    var pickedAudioLabel by remember { mutableStateOf("") }

    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            pickedAudioUri = uri.toString()
            pickedAudioLabel = uri.lastPathSegment?.substringAfterLast('/')?.take(42) ?: "audio-track"
            if (wfTitle.isBlank()) wfTitle = pickedAudioLabel
        }
    }

    val activeWorldFiles = remember(state.worldFiles) { PirateRadioEngine.activeWorldFiles(state) }
    val hostIdentity = remember(state.stationDisplayName, anonNodeId) {
        PirateRadioEngine.activeHostIdentity(state, anonNodeId)
    }

    NexusCard(
        accent = if (state.isOnAir) accents.main else accents.coder,
        testTag = "pirate_radio_card",
        modifier = modifier
    ) {
        NexusSectionHeader(
            icon = Icons.Filled.Radio,
            eyebrow = "${state.stationId} · ${if (state.djMode == DjSlotMode.OVERSEER_AUTO) "AI HOST" else "HUMAN DJ"}",
            title = "Pirate Radio & World Files",
            accent = if (state.isOnAir) accents.main else accents.coder,
            statusLabel = when {
                state.isOnAir -> "ON AIR"
                state.broadcastEnabled -> "ARMED"
                state.listenEnabled -> "LISTENING"
                else -> "OFF"
            },
            statusActive = state.isOnAir
        )

        Text(
            text = state.lastAnnouncement,
            style = MaterialTheme.typography.bodySmall,
            color = if (state.isOnAir) accents.main else MaterialTheme.colorScheme.onSurfaceVariant
        )

        // Separate explicit opt-ins for Listen and Broadcast (OFF by default, no autoplay)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.weight(1f)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Listen", style = MaterialTheme.typography.labelLarge)
                    Switch(
                        checked = state.listenEnabled,
                        onCheckedChange = onToggleListen,
                        modifier = Modifier.testTag("radio_listen_switch")
                    )
                }
            }
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.weight(1f)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Broadcast", style = MaterialTheme.typography.labelLarge)
                    Switch(
                        checked = state.broadcastEnabled,
                        onCheckedChange = onToggleBroadcast,
                        enabled = !isMicMuted,
                        modifier = Modifier.testTag("radio_broadcast_switch")
                    )
                }
            }
        }

        // Hard Stop + Announce + DJ slot toggle
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = onHardStop,
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("radio_hard_stop_button")
            ) {
                Icon(Icons.Filled.Stop, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Hard Stop", maxLines = 1, style = MaterialTheme.typography.labelSmall)
            }
            OutlinedButton(
                onClick = onAnnounceStation,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("radio_announce_button")
            ) {
                Icon(Icons.Filled.Podcasts, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Mesh Ping", maxLines = 1, style = MaterialTheme.typography.labelSmall)
            }
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            DjSlotMode.entries.forEach { mode ->
                FilterChip(
                    selected = state.djMode == mode,
                    onClick = { onSetDjMode(mode) },
                    label = { Text(mode.label, style = MaterialTheme.typography.labelSmall) },
                    modifier = Modifier.testTag("radio_dj_${mode.name.lowercase()}")
                )
            }
        }

        // Optional display name (defaults to rotating anon nodeId)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = nameDraft,
                onValueChange = { nameDraft = it },
                label = { Text("Station display name (blank = $anonNodeId)") },
                singleLine = true,
                modifier = Modifier.weight(1f).testTag("radio_display_name_input")
            )
            OutlinedButton(
                onClick = { onSetStationDisplayName(nameDraft) },
                modifier = Modifier.heightIn(min = 48.dp).testTag("radio_save_name_button")
            ) {
                Text("Save", style = MaterialTheme.typography.labelSmall)
            }
        }
        Text(
            text = "Broadcasting identity: $hostIdentity · ${state.copyrightPolicyNote}",
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        // Add track or World File contribution
        Text("WORLD FILES & DECK (${activeWorldFiles.size} shared · ${state.queue.size} queued)", style = MaterialTheme.typography.labelMedium, color = accents.custom)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            WorldFileKind.entries.forEach { k ->
                FilterChip(
                    selected = wfKind == k,
                    onClick = { wfKind = k },
                    label = { Text(k.label, style = MaterialTheme.typography.labelSmall) }
                )
            }
        }
        OutlinedTextField(
            value = wfTitle,
            onValueChange = { wfTitle = it },
            label = { Text("Title (track, note, station ID, or playlist)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("world_file_title_input")
        )
        OutlinedTextField(
            value = wfNote,
            onValueChange = { wfNote = it },
            label = { Text("Notes / open license tag (optional)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Checkbox(
                checked = rightsConfirmed,
                onCheckedChange = { rightsConfirmed = it },
                modifier = Modifier.testTag("radio_rights_checkbox")
            )
            Text(
                "Own or licensed/open-source content only",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = { audioPicker.launch(arrayOf("audio/*", "*/*")) },
                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("radio_pick_audio_button")
            ) {
                Icon(Icons.Filled.AudioFile, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(if (pickedAudioLabel.isNotBlank()) "Audio Set" else "Pick Audio", maxLines = 1, style = MaterialTheme.typography.labelSmall)
            }
            Button(
                onClick = {
                    val cleanTitle = wfTitle.trim()
                    if (cleanTitle.isNotEmpty() && rightsConfirmed) {
                        if (wfKind == WorldFileKind.TRACK) {
                            onAddTrack(cleanTitle, hostIdentity, pickedAudioUri, true)
                        }
                        onAddWorldFile(wfKind, cleanTitle, wfNote.trim(), pickedAudioUri, true)
                        wfTitle = ""
                        wfNote = ""
                        pickedAudioUri = ""
                        pickedAudioLabel = ""
                    }
                },
                enabled = wfTitle.isNotBlank() && rightsConfirmed,
                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("world_file_add_button")
            ) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Add to World", maxLines = 1, style = MaterialTheme.typography.labelSmall)
            }
        }

        if (state.queue.isNotEmpty()) {
            state.queue.take(6).forEach { track ->
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(track.title, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("Deck · ${track.artistOrAuthor}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        IconButton(onClick = { onRemoveTrack(track.id) }) {
                            Icon(Icons.Filled.Delete, contentDescription = "Remove track from deck")
                        }
                    }
                }
            }
        }

        if (activeWorldFiles.isEmpty()) {
            NexusEmptyState(
                icon = Icons.Filled.LibraryMusic,
                message = "World Files empty. Add your own tracks, station notes, IDs, or playlists to share via store-forward delta sync."
            )
        } else {
            activeWorldFiles.take(10).forEach { item ->
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "${item.kind.label}: ${item.title}",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                "by ${item.authorAnonId}${if (item.contentNote.isNotBlank()) " · ${item.contentNote}" else ""}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(
                            onClick = { onRemoveWorldFile(item.id) },
                            modifier = Modifier.testTag("world_file_remove_${item.id}")
                        ) {
                            Icon(Icons.Filled.Delete, contentDescription = "Remove world file")
                        }
                    }
                }
            }
        }
    }
}
