package com.example.ui.components

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.VideoCall
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.engine.MeshPeer
import com.example.engine.MeshRtcCallState
import com.example.engine.NeighborPeerNode
import com.example.engine.QuantumTransportMode
import com.example.engine.RtcCallPhase
import com.example.engine.SpeculationGrade
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalRoleAccents
import org.webrtc.EglBase
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoTrack

private data class CallableMeshPeer(
    val peerId: String,
    val label: String,
    val ipAddress: String,
    val sourceBadge: String
)

/**
 * Zero-cloud P2P WebRTC Video/Audio/DataChannel card riding over UDP :47801 +
 * self-hosted WireGuard/Yggdrasil, with an honest Quantum Internet transport
 * abstraction layer (graded speculation stubs + guaranteed classical fallback).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun P2pVideoCallCard(
    rtcState: MeshRtcCallState,
    localVideoTrack: VideoTrack?,
    remoteVideoTrack: VideoTrack?,
    eglBaseContextProvider: () -> EglBase.Context?,
    meshPeers: List<MeshPeer>,
    neighborPeers: List<NeighborPeerNode>,
    onStartCall: (peerId: String, label: String, ipHint: String, isVideo: Boolean) -> Unit,
    onAcceptCall: () -> Unit,
    onRejectCall: () -> Unit,
    onHangUp: () -> Unit,
    onResetToIdle: () -> Unit,
    onToggleMic: () -> Unit,
    onToggleVideo: () -> Unit,
    onFlipCamera: () -> Unit,
    onToggleSpeaker: () -> Unit,
    onSendDataMessage: (String) -> Unit,
    onSelectTransportMode: (QuantumTransportMode) -> Unit,
    onSetSelfHostedStun: (String) -> Unit,
    onImportManualSdp: (String) -> Unit,
    onRefreshOverlays: () -> Unit,
    onNotify: (String) -> Unit
) {
    val accents = LocalRoleAccents.current
    val context = LocalContext.current
    var dialIpDraft by remember { mutableStateOf("") }
    var stunDraft by remember(rtcState.selfHostedStunUri) { mutableStateOf(rtcState.selfHostedStunUri) }
    var dataDraft by remember { mutableStateOf("") }
    var manualSdpDraft by remember { mutableStateOf("") }
    var showAdvanced by remember { mutableStateOf(false) }
    var showQuantumStubDetails by remember { mutableStateOf(false) }
    var pendingCallAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    val mediaPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val camOk = grants[Manifest.permission.CAMERA] == true
        val micOk = grants[Manifest.permission.RECORD_AUDIO] == true
        if (!camOk && !micOk) {
            onNotify("Camera/mic denied — starting in P2P DataChannel-only mode.")
        } else if (!camOk) {
            onNotify("Camera denied — continuing with audio + DataChannel.")
        }
        pendingCallAction?.invoke()
        pendingCallAction = null
    }

    fun launchWithPermissions(isVideo: Boolean, action: () -> Unit) {
        pendingCallAction = action
        val perms = if (isVideo) {
            arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
        } else {
            arrayOf(Manifest.permission.RECORD_AUDIO)
        }
        mediaPermissionLauncher.launch(perms)
    }

    val callablePeers = remember(meshPeers, neighborPeers) {
        val map = LinkedHashMap<String, CallableMeshPeer>()
        neighborPeers.forEach { n ->
            map[n.peerId] = CallableMeshPeer(
                peerId = n.peerId,
                label = n.label,
                ipAddress = n.ipAddress,
                sourceBadge = if (n.hasGatewayUplink) ":47801 GW" else ":47801"
            )
        }
        meshPeers.forEach { m ->
            if (!map.containsKey(m.peerId)) {
                map[m.peerId] = CallableMeshPeer(
                    peerId = m.peerId,
                    label = m.label,
                    ipAddress = m.endpoint.substringBefore(':'),
                    sourceBadge = ":47470"
                )
            }
        }
        map.values.toList()
    }

    val isCallActive = rtcState.phase == RtcCallPhase.OUTGOING_RINGING ||
        rtcState.phase == RtcCallPhase.NEGOTIATING ||
        rtcState.phase == RtcCallPhase.CONNECTED

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, accents.main.copy(alpha = 0.55f)),
        modifier = Modifier.fillMaxWidth().testTag("p2p_video_call_card")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Filled.VideoCall, contentDescription = null, tint = accents.main)
                    Column {
                        Text(
                            "P2P WEBRTC VIDEO & QUANTUM LAYER",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = accents.main
                        )
                        Text(
                            "UDP :47801 + Self-Hosted WireGuard/Yggdrasil · Zero paid relays",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                IconButton(
                    onClick = onRefreshOverlays,
                    modifier = Modifier.testTag("rtc_refresh_overlays_button")
                ) {
                    Icon(Icons.Filled.Refresh, contentDescription = "Refresh local mesh overlays")
                }
            }

            // Quantum Transport Abstraction Selector + Speculation Grade Badge
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                QuantumTransportMode.entries.forEach { mode ->
                    FilterChip(
                        selected = rtcState.transportMode == mode,
                        onClick = { onSelectTransportMode(mode) },
                        label = { Text(mode.label, style = MaterialTheme.typography.labelSmall, maxLines = 1) },
                        modifier = Modifier.testTag("rtc_mode_${mode.name.lowercase()}")
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Filled.Shield, contentDescription = null, modifier = Modifier.size(16.dp), tint = accents.reasoning)
                            Text(
                                rtcState.negotiation.speculationGrade.badge,
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                fontWeight = FontWeight.Bold,
                                color = accents.main
                            )
                        }
                        if (rtcState.negotiation.didFallbackToClassical) {
                            Text(
                                "FALLBACK → CLASSICAL",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                color = accents.reasoning
                            )
                        }
                    }
                    Text(
                        rtcState.negotiation.effectiveTransport,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        rtcState.lastStatusNote,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "Stub grade: ${rtcState.negotiation.stubGradeInspected.badge}",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        IconButton(
                            onClick = { showQuantumStubDetails = !showQuantumStubDetails },
                            modifier = Modifier.testTag("rtc_toggle_qstub_details")
                        ) {
                            Icon(
                                if (showQuantumStubDetails) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                contentDescription = "Toggle quantum interface details"
                            )
                        }
                    }
                    AnimatedVisibility(visible = showQuantumStubDetails) {
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(
                                "Interface: QkdKeyProvider (${rtcState.negotiation.qkdProtocol.label})",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily)
                            )
                            Text(
                                "Hardware QKD/Entanglement Slot: ${rtcState.negotiation.activeSlot?.slotId ?: "NONE — NullHardwareQkdProvider"}",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                SpeculationGrade.GRADE_C_QUANTUM_SPECULATIVE.explanation,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // Detected local overlays
            if (rtcState.localOverlays.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    rtcState.localOverlays.take(4).forEach { ov ->
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer
                        ) {
                            Text(
                                "${ov.kind.label}: ${ov.address}",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            // Incoming call prompt
            if (rtcState.phase == RtcCallPhase.INCOMING_RINGING) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.fillMaxWidth().testTag("rtc_incoming_banner")
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "Incoming ${if (rtcState.isVideoCall) "Video" else "Audio"} Call",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            "${rtcState.remoteLabel} (${rtcState.remoteIpHint.ifBlank { "mesh peer" }})",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { launchWithPermissions(rtcState.isVideoCall, onAcceptCall) },
                                modifier = Modifier.weight(1f).testTag("rtc_accept_button")
                            ) {
                                Icon(Icons.Filled.Call, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Answer", maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = onRejectCall,
                                modifier = Modifier.weight(1f).testTag("rtc_reject_button")
                            ) {
                                Icon(Icons.Filled.CallEnd, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Decline", maxLines = 1)
                            }
                        }
                    }
                }
            }

            // Active WebRTC Call Stage
            if (isCallActive) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(220.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                    ) {
                        val eglCtx = remember { eglBaseContextProvider() }
                        if (remoteVideoTrack != null && eglCtx != null) {
                            WebRtcVideoRenderer(
                                track = remoteVideoTrack,
                                eglContext = eglCtx,
                                mirror = false,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Column(
                                modifier = Modifier.align(Alignment.Center).padding(16.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Icon(Icons.Filled.Videocam, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(
                                    "${rtcState.phase.name} · ICE: ${rtcState.iceConnectionState}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    "Waiting for remote video stream from ${rtcState.remoteLabel}…",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        // Picture-in-picture local camera preview
                        if (localVideoTrack != null && eglCtx != null && rtcState.localVideoEnabled) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(8.dp)
                                    .size(width = 84.dp, height = 112.dp)
                                    .clip(RoundedCornerShape(10.dp))
                            ) {
                                WebRtcVideoRenderer(
                                    track = localVideoTrack,
                                    eglContext = eglCtx,
                                    mirror = rtcState.useFrontCamera,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }

                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.78f),
                            modifier = Modifier.align(Alignment.TopStart).padding(8.dp)
                        ) {
                            Text(
                                "ICE ${rtcState.iceConnectionState} · DC ${rtcState.dataChannelState}",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }

                    // Call Controls (>= 48.dp touch targets)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = onToggleMic, modifier = Modifier.testTag("rtc_mic_toggle")) {
                            Icon(
                                if (rtcState.localMicEnabled) Icons.Filled.Mic else Icons.Filled.MicOff,
                                contentDescription = if (rtcState.localMicEnabled) "Mute microphone" else "Unmute microphone"
                            )
                        }
                        IconButton(onClick = onToggleVideo, modifier = Modifier.testTag("rtc_video_toggle")) {
                            Icon(
                                if (rtcState.localVideoEnabled) Icons.Filled.Videocam else Icons.Filled.VideocamOff,
                                contentDescription = if (rtcState.localVideoEnabled) "Turn camera off" else "Turn camera on"
                            )
                        }
                        IconButton(onClick = onFlipCamera, modifier = Modifier.testTag("rtc_flip_camera")) {
                            Icon(Icons.Filled.Cameraswitch, contentDescription = "Switch camera")
                        }
                        IconButton(onClick = onToggleSpeaker, modifier = Modifier.testTag("rtc_speaker_toggle")) {
                            Icon(
                                Icons.AutoMirrored.Filled.VolumeUp,
                                contentDescription = "Toggle speakerphone",
                                tint = if (rtcState.speakerphoneEnabled) accents.main else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Button(
                            onClick = onHangUp,
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                            modifier = Modifier.testTag("rtc_hangup_button")
                        ) {
                            Icon(Icons.Filled.CallEnd, contentDescription = "Hang up", modifier = Modifier.size(18.dp))
                        }
                    }

                    // In-call P2P WebRTC DataChannel chat
                    if (rtcState.dataMessages.isNotEmpty()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 120.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                .padding(8.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            rtcState.dataMessages.takeLast(5).forEach { msg ->
                                Text(
                                    "${msg.senderLabel}: ${msg.body}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (msg.fromLocal) accents.main else MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        OutlinedTextField(
                            value = dataDraft,
                            onValueChange = { dataDraft = it },
                            placeholder = { Text("Send over WebRTC DataChannel…", maxLines = 1) },
                            singleLine = true,
                            modifier = Modifier.weight(1f).testTag("rtc_data_input")
                        )
                        IconButton(
                            onClick = {
                                if (dataDraft.isNotBlank()) {
                                    onSendDataMessage(dataDraft.trim())
                                    dataDraft = ""
                                }
                            },
                            modifier = Modifier.testTag("rtc_data_send_button")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send DataChannel message")
                        }
                    }
                }
            } else {
                // Ended / Fallback banner reset button
                if (rtcState.phase == RtcCallPhase.ENDED || rtcState.phase == RtcCallPhase.FAILED_FALLBACK) {
                    OutlinedButton(
                        onClick = onResetToIdle,
                        modifier = Modifier.fillMaxWidth().testTag("rtc_reset_button")
                    ) { Text("Clear Call Status", maxLines = 1) }
                }

                // Direct WireGuard / Yggdrasil / LAN IP Dialer
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedTextField(
                        value = dialIpDraft,
                        onValueChange = { dialIpDraft = it },
                        label = { Text("Direct LAN / WireGuard / Yggdrasil IP", maxLines = 1) },
                        placeholder = { Text("10.77.0.3 or fd77::2", maxLines = 1) },
                        singleLine = true,
                        modifier = Modifier.weight(1f).testTag("rtc_direct_ip_input")
                    )
                    Button(
                        onClick = {
                            val target = dialIpDraft.trim()
                            launchWithPermissions(true) {
                                onStartCall(
                                    target.ifBlank { "lan_broadcast" },
                                    target.ifBlank { "LAN Broadcast Peer" },
                                    target,
                                    true
                                )
                            }
                        },
                        modifier = Modifier.testTag("rtc_direct_call_button")
                    ) {
                        Icon(Icons.Filled.VideoCall, contentDescription = "Start P2P video call", modifier = Modifier.size(18.dp))
                    }
                }

                // Discovered real peers (merged :47801 + :47470)
                if (callablePeers.isEmpty()) {
                    Text(
                        "No live mesh peers discovered yet. Start UDP :47801 on both devices over Wi-Fi/Hotspot, or dial a self-hosted WireGuard/Yggdrasil IP directly.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Text(
                        "DISCOVERED MESH PEERS (${callablePeers.size})",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    callablePeers.take(6).forEach { peer ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(peer.label, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        "${peer.ipAddress} · ${peer.sourceBadge}",
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1
                                    )
                                }
                                Row {
                                    IconButton(
                                        onClick = {
                                            launchWithPermissions(false) {
                                                onStartCall(peer.peerId, peer.label, peer.ipAddress, false)
                                            }
                                        },
                                        modifier = Modifier.testTag("rtc_audio_peer_${peer.peerId}")
                                    ) {
                                        Icon(Icons.Filled.Call, contentDescription = "Audio call ${peer.label}")
                                    }
                                    IconButton(
                                        onClick = {
                                            launchWithPermissions(true) {
                                                onStartCall(peer.peerId, peer.label, peer.ipAddress, true)
                                            }
                                        },
                                        modifier = Modifier.testTag("rtc_video_peer_${peer.peerId}")
                                    ) {
                                        Icon(Icons.Filled.VideoCall, contentDescription = "Video call ${peer.label}", tint = accents.main)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Metrics footer
            Text(
                "Sig TX ${rtcState.signalsSent} / RX ${rtcState.signalsReceived} · DC TX ${rtcState.dataPacketsSent} / RX ${rtcState.dataPacketsReceived}",
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            // Expandable Manual SDP & Self-Hosted STUN fallback
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Manual SDP / Self-Hosted ICE Fallback",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                IconButton(
                    onClick = { showAdvanced = !showAdvanced },
                    modifier = Modifier.testTag("rtc_toggle_advanced")
                ) {
                    Icon(
                        if (showAdvanced) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                        contentDescription = "Toggle manual SDP and ICE settings"
                    )
                }
            }
            AnimatedVisibility(visible = showAdvanced) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = stunDraft,
                            onValueChange = { stunDraft = it },
                            label = { Text("Optional self-hosted STUN/TURN") },
                            placeholder = { Text("blank = host/overlay ICE only") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedButton(onClick = { onSetSelfHostedStun(stunDraft) }) {
                            Text("Set", maxLines = 1)
                        }
                    }
                    if (rtcState.localSdpExport.isNotBlank()) {
                        OutlinedButton(
                            onClick = {
                                ClipboardHelper.copyToClipboard(context, "Nexus WebRTC SDP", rtcState.localSdpExport)
                                onNotify("Copied local SDP for offline/WireGuard paste exchange.")
                            },
                            modifier = Modifier.fillMaxWidth().testTag("rtc_copy_sdp_button")
                        ) {
                            Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Copy Local SDP (${rtcState.localSdpExport.length} chars)", maxLines = 1)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = manualSdpDraft,
                            onValueChange = { manualSdpDraft = it },
                            label = { Text("Paste remote OFFER|… or ANSWER|…") },
                            singleLine = true,
                            modifier = Modifier.weight(1f).testTag("rtc_paste_sdp_input")
                        )
                        Button(
                            onClick = {
                                if (manualSdpDraft.isNotBlank()) {
                                    onImportManualSdp(manualSdpDraft)
                                    manualSdpDraft = ""
                                }
                            },
                            modifier = Modifier.testTag("rtc_apply_sdp_button")
                        ) { Text("Apply", maxLines = 1) }
                    }
                }
            }
        }
    }
}

@Composable
private fun WebRtcVideoRenderer(
    track: VideoTrack,
    eglContext: EglBase.Context,
    mirror: Boolean,
    modifier: Modifier = Modifier
) {
    var rendererRef by remember { mutableStateOf<SurfaceViewRenderer?>(null) }
    AndroidView(
        factory = { ctx ->
            SurfaceViewRenderer(ctx).apply {
                init(eglContext, null)
                setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FILL)
                setEnableHardwareScaler(true)
                setMirror(mirror)
                rendererRef = this
            }
        },
        update = { view ->
            view.setMirror(mirror)
        },
        modifier = modifier
    )
    DisposableEffect(track, rendererRef) {
        val view = rendererRef
        if (view != null) {
            runCatching { track.addSink(view) }
        }
        onDispose {
            if (view != null) {
                runCatching { track.removeSink(view) }
            }
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            runCatching { rendererRef?.release() }
        }
    }
}
