package com.example.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SystemUpdateAlt
import androidx.compose.material.icons.filled.VideoCall
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.engine.CommMessageKind
import com.example.engine.FriendContact
import com.example.engine.MeshPeer
import com.example.engine.OfflineCommsEngine
import com.example.engine.OfflineCommsState
import com.example.engine.OfflineMeshState
import com.example.engine.PlanGoalStatus
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalRoleAccents
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class CommsSubTab(val label: String) {
    NEARBY("Nearby & Friends"),
    CHAT("Talk / Photo / Text"),
    P2P_VIDEO("P2P Video"),
    AI_PARTNERS("AI Partners"),
    PLAN("Plan & Updates")
}

/**
 * Unified 100% offline comms, local-area peer discovery, profile avatars,
 * Talk/Camera/Photo/Text threads, local planner, and Play-policy-compliant config self-updater.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OfflineCommsPane(
    commsState: OfflineCommsState,
    meshState: OfflineMeshState,
    localCoarseGeohash: String,
    isListeningVoice: Boolean,
    onUpdateLocalName: (String) -> Unit,
    onSaveOptionalProfile: (OptionalProfileUpdate) -> Unit = {},
    onPickLocalAvatarUri: (Uri) -> Unit,
    onPickLocalAvatarCamera: (Bitmap) -> Unit,
    onPickLocalBannerUri: (Uri) -> Unit = {},
    onPickLocalBannerCamera: (Bitmap) -> Unit = {},
    onClearLocalBanner: () -> Unit = {},
    onToggleSameAreaOnly: (Boolean) -> Unit,
    onToggleLanMesh: () -> Unit,
    onPingNearby: () -> Unit = {},
    onAcceptFriendRequest: (String) -> Unit = {},
    onDeclineFriendRequest: (String) -> Unit = {},
    onShareInvite: () -> Unit,
    onImportRelayUri: (Uri) -> Unit,
    onAddFriendManual: (name: String, peerId: String, note: String) -> Unit,
    onAddFriendFromPeer: (MeshPeer) -> Unit,
    onPickFriendAvatarUri: (friendId: String, uri: Uri) -> Unit,
    onRemoveFriend: (String) -> Unit,
    onSelectFriend: (String) -> Unit,
    onSendText: (String) -> Unit,
    onSendTalkRing: () -> Unit,
    onSendVideoLink: () -> Unit = {},
    onOpenVideoLink: (String) -> Unit = {},
    onToggleVoiceInput: () -> Unit,
    onSendPhotoUri: (Uri, String) -> Unit,
    onSendCameraBitmap: (Bitmap, String) -> Unit,
    onShareMediaFile: (String) -> Unit,
    onAddPlannerItem: (title: String, detail: String, priority: Int) -> Unit,
    onCyclePlannerStatus: (String) -> Unit,
    onDeletePlannerItem: (String) -> Unit,
    onAskLocalModelToPlan: (String) -> Unit,
    onRunLocalSelfCheck: () -> Unit,
    onImportUpdateBundleUri: (Uri) -> Unit,
    onExportUpdateBundle: () -> Unit,
    overseerState: com.example.engine.UpgradeOverseerState = com.example.engine.UpgradeOverseerState(),
    onApplyStagedUpgrade: () -> Unit = {},
    onDiscardStagedUpgrade: () -> Unit = {},
    onAskLocalGgufOverseer: () -> Unit = {},
    onPinStableBaseline: () -> Unit = {},
    onRollbackBaseline: () -> Unit = {},
    neighborPeers: List<com.example.engine.NeighborPeerNode> = emptyList(),
    rtcState: com.example.engine.MeshRtcCallState = com.example.engine.MeshRtcCallState(),
    localVideoTrack: org.webrtc.VideoTrack? = null,
    remoteVideoTrack: org.webrtc.VideoTrack? = null,
    eglBaseContextProvider: () -> org.webrtc.EglBase.Context? = { null },
    onStartRtcCall: (String, String, String, Boolean) -> Unit = { _, _, _, _ -> },
    onAcceptRtcCall: () -> Unit = {},
    onRejectRtcCall: () -> Unit = {},
    onHangUpRtcCall: () -> Unit = {},
    onResetRtcCall: () -> Unit = {},
    onToggleRtcMic: () -> Unit = {},
    onToggleRtcVideo: () -> Unit = {},
    onFlipRtcCamera: () -> Unit = {},
    onToggleRtcSpeaker: () -> Unit = {},
    onSendRtcDataMessage: (String) -> Unit = {},
    onSelectRtcTransportMode: (com.example.engine.QuantumTransportMode) -> Unit = {},
    onSetRtcSelfHostedStun: (String) -> Unit = {},
    onImportRtcManualSdp: (String) -> Unit = {},
    onRefreshRtcOverlays: () -> Unit = {},
    ecosystemBundle: EcosystemUiBundle = EcosystemUiBundle(),
    onNotify: (String) -> Unit
) {
    val accents = LocalRoleAccents.current
    var subTabIdx by remember { mutableIntStateOf(0) }
    var nameDraft by remember(commsState.localDisplayName) { mutableStateOf(commsState.localDisplayName) }
    var friendName by remember { mutableStateOf("") }
    var friendPeerId by remember { mutableStateOf("") }
    var friendNote by remember { mutableStateOf("") }
    var messageDraft by remember { mutableStateOf("") }
    var planTitle by remember { mutableStateOf("") }
    var planDetail by remember { mutableStateOf("") }
    var planPriority by remember { mutableIntStateOf(2) }
    var avatarTargetFriendId by remember { mutableStateOf<String?>(null) }

    val localAvatarPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) onPickLocalAvatarUri(uri)
    }
    val localAvatarCamera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicturePreview()) { bmp ->
        if (bmp != null) onPickLocalAvatarCamera(bmp)
    }
    val friendAvatarPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val fid = avatarTargetFriendId
        if (uri != null && fid != null) onPickFriendAvatarUri(fid, uri)
        avatarTargetFriendId = null
    }
    val msgPhotoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            onSendPhotoUri(uri, messageDraft.trim())
            messageDraft = ""
        }
    }
    val msgCameraPicker = rememberLauncherForActivityResult(ActivityResultContracts.TakePicturePreview()) { bmp ->
        if (bmp != null) {
            onSendCameraBitmap(bmp, messageDraft.trim())
            messageDraft = ""
        }
    }
    val relayImporter = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) onImportRelayUri(uri)
    }
    val updateBundleImporter = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) onImportUpdateBundleUri(uri)
    }

    val filteredPeers = remember(meshState.peers, localCoarseGeohash, commsState.sameAreaOnly) {
        OfflineCommsEngine.filterNearbyPeers(meshState.peers, localCoarseGeohash, commsState.sameAreaOnly)
    }
    val activeFriend = remember(commsState.friends, commsState.selectedFriendId) {
        commsState.friends.firstOrNull { it.id == commsState.selectedFriendId }
    }
    val threadMessages = remember(commsState.messages, commsState.selectedFriendId) {
        commsState.messages.filter { it.friendId == commsState.selectedFriendId }
    }
    val timeFmt = remember { SimpleDateFormat("HH:mm", Locale.US) }

    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
        // Clean Comms Sector Live Status Header
        val totalLivePeers = remember(meshState.peers, neighborPeers) {
            (meshState.peers.map { it.peerId } + neighborPeers.map { it.peerId }).toSet().size
        }
        val watchdogHealth = ecosystemBundle.watchdogState.health
        val wdAccent = when (watchdogHealth) {
            com.example.engine.WatchdogHealth.HEALTHY -> accents.custom
            com.example.engine.WatchdogHealth.RECOVERING -> accents.coder
            com.example.engine.WatchdogHealth.THROTTLED -> accents.reasoning
            com.example.engine.WatchdogHealth.STANDBY -> MaterialTheme.colorScheme.onSurfaceVariant
        }
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            border = BorderStroke(1.dp, accents.coder.copy(alpha = 0.42f)),
            modifier = Modifier.fillMaxWidth().testTag("comms_sector_status_header")
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "NEXUS COMMS SECTOR",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = accents.coder
                    )
                    val rtcLabel = when (rtcState.phase) {
                        com.example.engine.RtcCallPhase.IDLE -> "RTC ready"
                        com.example.engine.RtcCallPhase.OUTGOING_RINGING -> "Calling…"
                        com.example.engine.RtcCallPhase.INCOMING_RINGING -> "Incoming call"
                        com.example.engine.RtcCallPhase.NEGOTIATING -> "Negotiating"
                        com.example.engine.RtcCallPhase.CONNECTED -> "In call"
                        com.example.engine.RtcCallPhase.FAILED_FALLBACK -> "Fallback"
                        com.example.engine.RtcCallPhase.ENDED -> "Call ended"
                    }
                    Text(
                        "$totalLivePeers live peer(s) · ${commsState.friends.size} friend(s) · $rtcLabel",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                MetricPill(text = watchdogHealth.label, accent = wdAccent)
            }
        }
        Spacer(Modifier.height(8.dp))

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            CommsSubTab.entries.forEachIndexed { idx, tab ->
                FilterChip(
                    selected = subTabIdx == idx,
                    onClick = { subTabIdx = idx },
                    label = { Text(tab.label, maxLines = 1, softWrap = false, style = MaterialTheme.typography.labelSmall) },
                    modifier = Modifier.testTag("comms_subtab_${tab.name.lowercase()}")
                )
            }
        }
        Spacer(Modifier.height(8.dp))

        when (CommsSubTab.entries[subTabIdx]) {
            CommsSubTab.NEARBY -> LazyColumn(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Customizable Banner + Avatar Profile Card (all fields optional)
                item {
                    BannerProfileCard(
                        commsState = commsState,
                        localPeerId = meshState.localPeerId,
                        localCoarseGeohash = localCoarseGeohash,
                        isLanMeshRunning = meshState.isLanMeshRunning,
                        onSaveProfile = { upd ->
                            onSaveOptionalProfile(upd)
                            if (upd.displayName.isNotBlank()) onUpdateLocalName(upd.displayName)
                        },
                        onPickAvatarUri = onPickLocalAvatarUri,
                        onPickAvatarCamera = onPickLocalAvatarCamera,
                        onPickBannerUri = onPickLocalBannerUri,
                        onPickBannerCamera = onPickLocalBannerCamera,
                        onClearBanner = onClearLocalBanner,
                        onToggleLanMesh = onToggleLanMesh,
                        onShareInvite = onShareInvite,
                        onImportInvite = { relayImporter.launch(arrayOf("application/json", "*/*")) },
                        onPingNearby = onPingNearby,
                        onNotify = onNotify
                    )
                }

                // Pending Friend Requests (Yes / No)
                if (commsState.pendingRequests.isNotEmpty()) {
                    item {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = accents.main.copy(alpha = 0.14f),
                            border = BorderStroke(1.dp, accents.main.copy(alpha = 0.65f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    "FRIEND REQUESTS (${commsState.pendingRequests.size})",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = accents.main
                                )
                                commsState.pendingRequests.forEach { req ->
                                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text(
                                            text = "Add ${req.displayName}?",
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = req.note.ifBlank { "${req.transportLabel}${if (req.coarseGeohash.isNotBlank()) " · cell#${req.coarseGeohash}" else ""}" },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                            Button(
                                                onClick = {
                                                    onAcceptFriendRequest(req.id)
                                                    subTabIdx = 1
                                                },
                                                modifier = Modifier.weight(1f).testTag("friend_req_yes_${req.id}")
                                            ) { Text("Yes — Message") }
                                            OutlinedButton(
                                                onClick = { onDeclineFriendRequest(req.id) },
                                                modifier = Modifier.weight(1f).testTag("friend_req_no_${req.id}")
                                            ) { Text("No") }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Nearby Local Area Peers
                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(1.dp, accents.coder.copy(alpha = 0.45f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("IN YOUR LOCAL AREA (${filteredPeers.size})", style = MaterialTheme.typography.labelMedium, color = accents.coder)
                                    Text(
                                        "Real offline LAN / Acoustic / Relay peers only. Privacy-quantized coarse cell.",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text("Same cell", style = MaterialTheme.typography.labelSmall)
                                    Switch(checked = commsState.sameAreaOnly, onCheckedChange = onToggleSameAreaOnly)
                                }
                            }
                            if (filteredPeers.isEmpty()) {
                                Text(
                                    "No peers found yet. Connect phones to the same Wi-Fi or Hotspot and tap Start LAN Mesh, or import a friend's .nexus.json invite.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else {
                                filteredPeers.forEach { peer ->
                                    val sameArea = OfflineCommsEngine.sameAreaMatch(localCoarseGeohash, peer.geohash)
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(peer.label, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                                            Text(
                                                "${peer.transport} · ${if (peer.geohash.isNotBlank()) "cell#${peer.geohash}" else "local"}${if (sameArea) " · same area" else ""}",
                                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        Button(
                                            onClick = { onAddFriendFromPeer(peer) },
                                            modifier = Modifier.testTag("add_peer_${peer.peerId}")
                                        ) {
                                            Icon(Icons.Filled.PersonAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Add", style = MaterialTheme.typography.labelSmall)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Manual Add Friend
                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("ADD FRIEND", style = MaterialTheme.typography.labelMedium, color = accents.main)
                            OutlinedTextField(
                                value = friendName,
                                onValueChange = { friendName = it },
                                label = { Text("Friend Name") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth().testTag("comms_friend_name_input")
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = friendPeerId,
                                    onValueChange = { friendPeerId = it },
                                    label = { Text("Node ID (optional)") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = friendNote,
                                    onValueChange = { friendNote = it },
                                    label = { Text("Note") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            Button(
                                onClick = {
                                    if (friendName.isNotBlank()) {
                                        onAddFriendManual(friendName.trim(), friendPeerId.trim(), friendNote.trim())
                                        friendName = ""
                                        friendPeerId = ""
                                        friendNote = ""
                                    }
                                },
                                modifier = Modifier.fillMaxWidth().testTag("comms_add_friend_button")
                            ) {
                                Icon(Icons.Filled.PersonAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Save Friend")
                            }
                        }
                    }
                }

                // Saved Friends List
                items(commsState.friends, key = { it.id }) { friend ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth().clickable {
                            onSelectFriend(friend.id)
                            subTabIdx = 1
                        }
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            LocalAvatarCircle(
                                imagePath = friend.avatarPath,
                                fallbackInitial = friend.displayName.take(1).uppercase(),
                                size = 48.dp,
                                onClick = {
                                    avatarTargetFriendId = friend.id
                                    friendAvatarPicker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                }
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(friend.displayName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                                Text(
                                    "${friend.peerId.ifBlank { "manual" }}${if (friend.coarseGeohash.isNotBlank()) " · cell#${friend.coarseGeohash}" else ""}${if (friend.note.isNotBlank()) " · ${friend.note}" else ""}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(onClick = { onRemoveFriend(friend.id) }) {
                                Icon(Icons.Filled.Delete, contentDescription = "Remove friend")
                            }
                        }
                    }
                }
                item { Spacer(Modifier.height(16.dp)) }
            }

            CommsSubTab.CHAT -> Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    FilterChip(
                        selected = commsState.selectedFriendId == OfflineCommsState.BROADCAST_ROOM_ID,
                        onClick = { onSelectFriend(OfflineCommsState.BROADCAST_ROOM_ID) },
                        label = { Text("Nearby Room", maxLines = 1, style = MaterialTheme.typography.labelSmall) }
                    )
                    commsState.friends.forEach { f ->
                        FilterChip(
                            selected = commsState.selectedFriendId == f.id,
                            onClick = { onSelectFriend(f.id) },
                            label = { Text(f.displayName, maxLines = 1, style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = activeFriend?.let { "Direct offline thread · ${it.displayName}" }
                            ?: "Nearby LAN / Hotspot broadcast room",
                        style = MaterialTheme.typography.labelSmall,
                        color = accents.coder
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton(
                            onClick = onSendVideoLink,
                            modifier = Modifier.testTag("comms_video_link_button")
                        ) {
                            Icon(Icons.Filled.VideoCall, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Video", style = MaterialTheme.typography.labelSmall)
                        }
                        OutlinedButton(
                            onClick = onSendTalkRing,
                            modifier = Modifier.testTag("comms_talk_ring_button")
                        ) {
                            Icon(Icons.Filled.NotificationsActive, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Ping", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }

                LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f, fill = false).height(260.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (threadMessages.isEmpty()) {
                        item {
                            Text(
                                "No messages yet. Send text, snap a camera photo, pick an image, use voice dictation, or send a Talk Ping across your local Wi-Fi/Hotspot.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 16.dp)
                            )
                        }
                    }
                    items(threadMessages, key = { it.id }) { msg ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (msg.isOutgoing) accents.main.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        "${msg.fromLabel} · ${msg.kind.label}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (msg.isOutgoing) accents.main else accents.coder
                                    )
                                    Text(
                                        timeFmt.format(Date(msg.timestampMs)),
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (msg.kind == CommMessageKind.PHOTO_CARD && !msg.localMediaPath.isNullOrBlank()) {
                                    val bmp = remember(msg.localMediaPath) {
                                        runCatching {
                                            val f = File(msg.localMediaPath)
                                            if (f.exists()) BitmapFactory.decodeFile(f.absolutePath) else null
                                        }.getOrNull()
                                    }
                                    if (bmp != null) {
                                        Image(
                                            bitmap = bmp.asImageBitmap(),
                                            contentDescription = "Shared photo",
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(140.dp)
                                                .clip(RoundedCornerShape(10.dp))
                                                .clickable { onShareMediaFile(msg.localMediaPath) }
                                        )
                                        Text(
                                            "Tap photo to share full file over Nearby Share / Bluetooth / AirDrop",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                if (msg.kind == CommMessageKind.VIDEO_LINK && msg.body.isNotBlank()) {
                                    OutlinedButton(
                                        onClick = { onOpenVideoLink(msg.body) },
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Icon(Icons.Filled.VideoCall, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Join Video Call", maxLines = 1)
                                    }
                                    Text(
                                        msg.body,
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                } else if (msg.body.isNotBlank()) {
                                    Text(msg.body, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                }

                // Walkie-Talkie PTT + Per-Friend Quick-Reply Chips
                WalkieTalkiePttCard(
                    isListeningVoice = isListeningVoice,
                    targetLabel = activeFriend?.displayName ?: "Nearby Mesh",
                    onToggleVoiceInput = onToggleVoiceInput,
                    onSendTalkRing = onSendTalkRing
                )
                Spacer(Modifier.height(6.dp))
                QuickReplyChipsBar(
                    friendId = commsState.selectedFriendId,
                    onSendQuickReply = onSendText
                )
                Spacer(Modifier.height(4.dp))

                // Composer with Mic, Photo Picker, Camera, and Send
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    IconButton(onClick = onToggleVoiceInput, modifier = Modifier.testTag("comms_mic_button")) {
                        Icon(
                            Icons.Filled.Mic,
                            contentDescription = "Voice dictation",
                            tint = if (isListeningVoice) accents.reasoning else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = {
                            msgPhotoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        },
                        modifier = Modifier.testTag("comms_photo_button")
                    ) {
                        Icon(Icons.Filled.Image, contentDescription = "Pick photo")
                    }
                    IconButton(
                        onClick = {
                            runCatching { msgCameraPicker.launch(null) }
                                .onFailure { onNotify("No camera app available — use Photo Picker") }
                        },
                        modifier = Modifier.testTag("comms_camera_button")
                    ) {
                        Icon(Icons.Filled.CameraAlt, contentDescription = "Snap camera photo")
                    }
                    OutlinedTextField(
                        value = messageDraft,
                        onValueChange = { messageDraft = it },
                        placeholder = { Text("Message…") },
                        singleLine = true,
                        modifier = Modifier.weight(1f).testTag("comms_message_input")
                    )
                    IconButton(
                        onClick = {
                            if (messageDraft.isNotBlank()) {
                                onSendText(messageDraft.trim())
                                messageDraft = ""
                            }
                        },
                        modifier = Modifier.testTag("comms_send_button")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send", tint = accents.main)
                    }
                }
            }

            CommsSubTab.P2P_VIDEO -> LazyColumn(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item {
                    val primaryPeer = neighborPeers.firstOrNull()
                    val fallbackMeshPeer = meshState.peers.firstOrNull()
                    val targetPeerId = primaryPeer?.peerId ?: fallbackMeshPeer?.peerId ?: "manual_peer"
                    val targetLabel = primaryPeer?.label ?: fallbackMeshPeer?.label ?: activeFriend?.displayName ?: "Nexus Peer"
                    val targetIp = primaryPeer?.ipAddress ?: fallbackMeshPeer?.endpoint ?: ""
                    val ctx = androidx.compose.ui.platform.LocalContext.current
                    val notifGranted = remember { com.example.engine.LocalForgeNotificationHelper.hasPermission(ctx) }

                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(1.dp, accents.main.copy(alpha = 0.45f)),
                        modifier = Modifier.fillMaxWidth().testTag("quick_call_hub_card")
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "VOICE, VIDEO & AI CO-CALLS",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = accents.main
                                )
                                MetricPill(
                                    text = if (notifGranted) "Alerts ON" else "Alerts OFF",
                                    accent = if (notifGranted) accents.custom else accents.reasoning
                                )
                            }
                            Text(
                                "Launch a P2P audio or video call, or open an AI Collaborative Call where your local GGUF partner joins with live voice, full context, and mesh-ready summaries.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                OutlinedButton(
                                    onClick = { onStartRtcCall(targetPeerId, targetLabel, targetIp, false) },
                                    modifier = Modifier.testTag("quick_voice_call_button")
                                ) {
                                    Icon(Icons.Filled.Mic, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Voice Call", style = MaterialTheme.typography.labelSmall)
                                }
                                OutlinedButton(
                                    onClick = { onStartRtcCall(targetPeerId, targetLabel, targetIp, true) },
                                    modifier = Modifier.testTag("quick_video_call_button")
                                ) {
                                    Icon(Icons.Filled.VideoCall, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Video Call", style = MaterialTheme.typography.labelSmall)
                                }
                                Button(
                                    onClick = { ecosystemBundle.onFeedFullContextToChat("@main") },
                                    modifier = Modifier.testTag("quick_ai_cocall_button")
                                ) {
                                    Text("AI Co-Call", style = MaterialTheme.typography.labelSmall)
                                }
                                OutlinedButton(
                                    onClick = {
                                        val posted = com.example.engine.LocalForgeNotificationHelper.postIncomingCall(
                                            context = ctx,
                                            remoteLabel = targetLabel,
                                            isVideo = true,
                                            isAiCollaborative = true
                                        )
                                        onNotify(
                                            if (posted) "Test call notification sent!"
                                            else "Notifications blocked — allow Notifications in Android App Settings."
                                        )
                                    },
                                    modifier = Modifier.testTag("test_call_notification_button")
                                ) {
                                    Icon(Icons.Filled.NotificationsActive, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Test Alert", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                }
                item {
                    MeshDialPadCard(
                        meshState = meshState,
                        neighborPeers = neighborPeers,
                        friends = commsState.friends,
                        onStartMeshVoiceCall = { peerId, label, ipHint ->
                            onStartRtcCall(peerId, label, ipHint, false)
                        },
                        onNotify = onNotify
                    )
                }
                item {
                    P2pVideoCallCard(
                        rtcState = rtcState,
                        localVideoTrack = localVideoTrack,
                        remoteVideoTrack = remoteVideoTrack,
                        eglBaseContextProvider = eglBaseContextProvider,
                        meshPeers = meshState.peers,
                        neighborPeers = neighborPeers,
                        onStartCall = onStartRtcCall,
                        onAcceptCall = onAcceptRtcCall,
                        onRejectCall = onRejectRtcCall,
                        onHangUp = onHangUpRtcCall,
                        onResetToIdle = onResetRtcCall,
                        onToggleMic = onToggleRtcMic,
                        onToggleVideo = onToggleRtcVideo,
                        onFlipCamera = onFlipRtcCamera,
                        onToggleSpeaker = onToggleRtcSpeaker,
                        onSendDataMessage = onSendRtcDataMessage,
                        onSelectTransportMode = onSelectRtcTransportMode,
                        onSetSelfHostedStun = onSetRtcSelfHostedStun,
                        onImportManualSdp = onImportRtcManualSdp,
                        onRefreshOverlays = onRefreshRtcOverlays,
                        onNotify = onNotify
                    )
                }
                item {
                    LiveCallCaptionsCard(
                        localSpeaker = commsState.localDisplayName.ifBlank { "Node" },
                        dataMessages = rtcState.dataMessages,
                        isListeningVoice = isListeningVoice,
                        onToggleVoiceInput = onToggleVoiceInput,
                        onSendDataMessage = onSendRtcDataMessage,
                        onShareTranscriptToAi = ecosystemBundle.onSendTextToAiChat
                    )
                }
                item {
                    WalkieTalkiePttCard(
                        isListeningVoice = isListeningVoice,
                        targetLabel = rtcState.remoteLabel.ifBlank { activeFriend?.displayName ?: "Mesh Peer" },
                        onToggleVoiceInput = onToggleVoiceInput,
                        onSendTalkRing = onSendTalkRing
                    )
                }
            }

            CommsSubTab.AI_PARTNERS -> LazyColumn(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item {
                    AiPartnersAndWatchdogCard(bundle = ecosystemBundle)
                }
                item {
                    AiMemoryDiffCard(bundle = ecosystemBundle)
                }
                item { Spacer(Modifier.height(16.dp)) }
            }

            CommsSubTab.PLAN -> LazyColumn(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Compact Watchdog Strip inside Plan & Updates
                item {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(1.dp, accents.custom.copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "Watchdog: ${ecosystemBundle.watchdogState.health.label}",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = accents.custom
                                )
                                Text(
                                    ecosystemBundle.watchdogState.lastActionNote,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            OutlinedButton(onClick = { subTabIdx = CommsSubTab.AI_PARTNERS.ordinal }) {
                                Text("Manage", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
                // Local Planner
                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(1.dp, accents.main.copy(alpha = 0.42f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("LOCAL PLANNER & GOALS", style = MaterialTheme.typography.labelMedium, color = accents.main)
                            OutlinedTextField(
                                value = planTitle,
                                onValueChange = { planTitle = it },
                                label = { Text("Goal or task") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth().testTag("planner_title_input")
                            )
                            OutlinedTextField(
                                value = planDetail,
                                onValueChange = { planDetail = it },
                                label = { Text("Details (optional)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf(1 to "High", 2 to "Normal", 3 to "Later").forEach { (prio, lbl) ->
                                    FilterChip(
                                        selected = planPriority == prio,
                                        onClick = { planPriority = prio },
                                        label = { Text(lbl, style = MaterialTheme.typography.labelSmall) }
                                    )
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                Button(
                                    onClick = {
                                        if (planTitle.isNotBlank()) {
                                            onAddPlannerItem(planTitle.trim(), planDetail.trim(), planPriority)
                                            planTitle = ""
                                            planDetail = ""
                                        }
                                    },
                                    modifier = Modifier.weight(1f).testTag("planner_add_button")
                                ) {
                                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Add Goal", maxLines = 1)
                                }
                                OutlinedButton(
                                    onClick = {
                                        onAskLocalModelToPlan(
                                            planTitle.trim().ifBlank { "Organize my next steps inside Nexus Project" }
                                        )
                                    },
                                    modifier = Modifier.weight(1f).testTag("planner_ask_model_button")
                                ) {
                                    Text("Draft with GGUF", maxLines = 1, style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                }

                items(commsState.plannerItems, key = { it.id }) { item ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            IconButton(onClick = { onCyclePlannerStatus(item.id) }) {
                                Icon(
                                    Icons.Filled.CheckCircle,
                                    contentDescription = "Cycle status",
                                    tint = when (item.status) {
                                        PlanGoalStatus.DONE -> accents.custom
                                        PlanGoalStatus.ACTIVE -> accents.coder
                                        PlanGoalStatus.PLANNED -> MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(item.title, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                                Text(
                                    "${item.status.label} · P${item.priority}${if (item.detail.isNotBlank()) " · ${item.detail}" else ""}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(onClick = { onDeletePlannerItem(item.id) }) {
                                Icon(Icons.Filled.Delete, contentDescription = "Delete goal")
                            }
                        }
                    }
                }

                // Overseer & Easy Local Upgrades Card
                item {
                    OverseerUpgradeCard(
                        lastUpdateNote = commsState.lastUpdateNote,
                        updateHistory = commsState.updateHistory,
                        overseerState = overseerState,
                        onRunSelfCheck = onRunLocalSelfCheck,
                        onImportUpgrade = { updateBundleImporter.launch(arrayOf("application/json", "*/*")) },
                        onExportBundle = onExportUpdateBundle,
                        onApplyStagedUpgrade = onApplyStagedUpgrade,
                        onDiscardStagedUpgrade = onDiscardStagedUpgrade,
                        onAskLocalGgufOverseer = onAskLocalGgufOverseer,
                        onPinBaseline = onPinStableBaseline,
                        onRollbackBaseline = onRollbackBaseline
                    )
                }
                item { Spacer(Modifier.height(16.dp)) }
            }
        }
    }
}

@Composable
private fun LocalAvatarCircle(
    imagePath: String?,
    fallbackInitial: String,
    size: Dp,
    onClick: () -> Unit
) {
    val bmp = remember(imagePath) {
        imagePath?.let { path ->
            runCatching {
                val f = File(path)
                if (f.exists()) BitmapFactory.decodeFile(f.absolutePath) else null
            }.getOrNull()
        }
    }
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.primaryContainer)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        if (bmp != null) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = "Profile avatar",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else if (fallbackInitial.isNotBlank()) {
            Text(
                text = fallbackInitial,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimaryContainer
            )
        } else {
            Icon(Icons.Filled.Person, contentDescription = "Profile avatar", tint = MaterialTheme.colorScheme.onPrimaryContainer)
        }
    }
}
