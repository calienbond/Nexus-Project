package com.example.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Sync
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.engine.MeshPeer
import com.example.engine.OfflineMeshState
import com.example.engine.PeerRingComputeEngine
import com.example.engine.PeerRingState
import com.example.engine.RamTelemetry
import com.example.engine.RingMirrorSnapshot
import com.example.engine.RingTaskKind
import com.example.engine.RingTaskStatus
import com.example.engine.ThermalThrottleProfile
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalRoleAccents
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Zero-cloud, zero-Firebase, source-anchored Peer Ring Mesh & Cooperative Compute Share pane.
 * Every device joins as a consenting equal over local Wi-Fi/Hotspot UDP, Acoustic BFSK, or
 * offline file relays, with your phone anchored as Source.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PeerRingMeshPane(
    ringState: PeerRingState,
    meshState: OfflineMeshState,
    localDisplayName: String,
    localCoarseGeohash: String,
    postureLabel: String,
    swarmOrderR: Float,
    ramTelemetry: RamTelemetry,
    thermalProfile: ThermalThrottleProfile,
    onToggleLanMesh: () -> Unit,
    onToggleShareCompute: (Boolean) -> Unit,
    onToggleShareMirror: (Boolean) -> Unit,
    onBroadcastMirrorPulse: () -> Unit,
    onDispatchTask: (RingTaskKind, String) -> Unit,
    onClearTasks: () -> Unit,
    onSaveVideoRoomUrl: (String) -> Unit,
    onOpenVideoUrl: (String) -> Unit,
    onAddMirrorAsFriend: (RingMirrorSnapshot) -> Unit,
    onOpenCommsTab: () -> Unit,
    neighborWifiState: com.example.engine.NeighborWifiState = com.example.engine.NeighborWifiState(),
    onToggleHotspot: () -> Unit = {},
    onToggleUdp47801: () -> Unit = {},
    onBroadcast47801: () -> Unit = {},
    onOpenTetheringSettings: () -> Unit = {},
    onToggleGuestIsolation: (Boolean) -> Unit = {},
    onQueueStoreForward: (String) -> Unit = {},
    onFlushStoreForward: () -> Unit = {},
    onClearStoreForward: () -> Unit = {},
    onExportWireGuard: () -> Unit = {},
    onExportYggdrasil: () -> Unit = {},
    freeWifiAutoHone: com.example.engine.FreeWifiAutoHoneState = com.example.engine.FreeWifiAutoHoneState(),
    onToggleAutoHone: (Boolean) -> Unit = {},
    onToggleAutoConnect: (Boolean) -> Unit = {},
    onHoneNow: () -> Unit = {},
    onAutoSetupFreeWifi: () -> Unit = {},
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
    onNotify: (String) -> Unit = {}
) {
    val accents = LocalRoleAccents.current
    var taskKind by remember { mutableStateOf(RingTaskKind.MATH_EVAL) }
    var exprDraft by remember { mutableStateOf("lorentz 0.866") }
    var videoDraft by remember(ringState.localVideoRoomUrl) { mutableStateOf(ringState.localVideoRoomUrl) }

    val sourceNode = remember(
        meshState.localPeerId,
        localDisplayName,
        localCoarseGeohash,
        postureLabel,
        swarmOrderR,
        ramTelemetry.availableMb,
        thermalProfile.level.label,
        ringState.shareComputeEnabled
    ) {
        RingMirrorSnapshot(
            peerId = meshState.localPeerId.ifBlank { "source_local" },
            displayName = localDisplayName.ifBlank { "You (Source)" },
            coarseGeohash = localCoarseGeohash,
            postureLabel = postureLabel,
            swarmOrderR = swarmOrderR,
            freeRamMb = ramTelemetry.availableMb.toInt(),
            thermalLabel = thermalProfile.level.label,
            shareCompute = ringState.shareComputeEnabled,
            isSource = true
        )
    }

    val ringLinks = remember(sourceNode, ringState.mirrors, meshState.peers) {
        PeerRingComputeEngine.buildRingTopology(sourceNode, ringState.mirrors, meshState.peers)
    }

    val infinite = rememberInfiniteTransition(label = "ring_mesh_anim")
    val phase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            tween((3200f * thermalProfile.animDurationScale).toInt().coerceIn(2000, 7000), easing = LinearEasing),
            RepeatMode.Restart
        ),
        label = "ring_phase"
    )

    LazyColumn(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Live Source-Anchored Ring Canvas
        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, accents.custom.copy(alpha = 0.50f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Filled.Hub, contentDescription = null, tint = accents.custom, modifier = Modifier.size(18.dp))
                            Text("SOURCE-ANCHORED RING MESH", style = MaterialTheme.typography.labelMedium, color = accents.custom)
                        }
                        MetricPill(
                            text = "${ringLinks.size} equal node(s)",
                            accent = accents.coder
                        )
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(216.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        val bg = MaterialTheme.colorScheme.surfaceContainerLowest
                        val ringCol = accents.coder
                        val sourceCol = accents.custom
                        val peerCol = accents.reasoning
                        val linkCol = accents.main

                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val c = Offset(size.width / 2f, size.height / 2f)
                            val radius = size.minDimension * 0.36f
                            drawCircle(
                                brush = Brush.radialGradient(
                                    colors = listOf(Color(0xFF0E2634), bg),
                                    center = c,
                                    radius = radius * 1.45f
                                ),
                                radius = radius * 1.28f,
                                center = c
                            )
                            // Outer subtle mirror orbit
                            drawCircle(
                                color = ringCol.copy(alpha = 0.25f),
                                radius = radius,
                                center = c,
                                style = Stroke(width = 2.4f)
                            )
                            // Traveling harmonic phase dot around the ring
                            val pulseAngle = (-90f + phase * 360f) * (PI / 180.0)
                            val pulsePt = Offset(
                                c.x + (cos(pulseAngle) * radius).toFloat(),
                                c.y + (sin(pulseAngle) * radius).toFloat()
                            )
                            drawCircle(
                                color = sourceCol.copy(alpha = 0.85f),
                                radius = 5.5f,
                                center = pulsePt
                            )

                            val n = ringLinks.size
                            val points = ringLinks.mapIndexed { idx, _ ->
                                val a = (-90.0 + (360.0 * idx / n.coerceAtLeast(1))) * (PI / 180.0)
                                Offset(
                                    c.x + (cos(a) * radius).toFloat(),
                                    c.y + (sin(a) * radius).toFloat()
                                )
                            }

                            // Hop-by-hop ring edges connecting equals
                            if (points.size >= 2) {
                                points.forEachIndexed { idx, pt ->
                                    val nextPt = points[(idx + 1) % points.size]
                                    drawLine(
                                        color = linkCol.copy(alpha = 0.65f),
                                        start = pt,
                                        end = nextPt,
                                        strokeWidth = 2.2f
                                    )
                                }
                            } else {
                                // Single-node mirror echo halo
                                drawCircle(
                                    color = sourceCol.copy(alpha = (1f - phase).coerceIn(0.08f, 0.50f)),
                                    radius = 18f + phase * radius * 0.72f,
                                    center = c,
                                    style = Stroke(width = 1.8f)
                                )
                            }

                            // Draw nodes (Index 0 is Source anchor at north)
                            points.forEachIndexed { idx, pt ->
                                val node = ringLinks[idx].node
                                if (node.isSource) {
                                    val halo = 12f + phase * 18f
                                    drawCircle(
                                        color = sourceCol.copy(alpha = (1f - phase).coerceIn(0.08f, 0.65f)),
                                        radius = halo,
                                        center = pt,
                                        style = Stroke(width = 2.2f)
                                    )
                                    drawCircle(color = sourceCol, radius = 11f, center = pt)
                                    drawCircle(color = Color.White, radius = 4f, center = pt)
                                } else {
                                    val fill = if (node.shareCompute) peerCol else ringCol
                                    drawCircle(color = fill, radius = 8.5f, center = pt)
                                    drawCircle(color = Color.White, radius = 2.6f, center = pt)
                                }
                            }
                        }

                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = "SOURCE",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                fontWeight = FontWeight.Bold,
                                color = accents.custom
                            )
                            Text(
                                text = localDisplayName.take(14),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "0 Cloud · Local Only",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Text(
                        text = ringState.lastRingNote,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "Free, zero-cloud, zero-contract local mesh. Runs real deterministic phone-to-phone workloads (math, phase checks, SHA-256) with explicit consent — never fake remote peers or simulated quantum hardware.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = onToggleLanMesh,
                            modifier = Modifier.weight(1f).testTag("ring_toggle_lan_button")
                        ) {
                            Text(if (meshState.isLanMeshRunning) "LAN Ring ON" else "Start LAN Ring", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = onBroadcastMirrorPulse,
                            modifier = Modifier.weight(1f).testTag("ring_mirror_pulse_button")
                        ) {
                            Icon(Icons.Filled.Sync, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Mirror Pulse", maxLines = 1)
                        }
                    }
                }
            }
        }

        // 1b. Free Neighbor Wi-Fi Broadcast (LocalOnlyHotspot + UDP :47801 + WireGuard/Yggdrasil)
        item {
            NeighborWifiCard(
                wifiState = neighborWifiState,
                swarmOrderR = swarmOrderR,
                onToggleHotspot = onToggleHotspot,
                onToggleUdp47801 = onToggleUdp47801,
                onBroadcast47801 = onBroadcast47801,
                onOpenTetheringSettings = onOpenTetheringSettings,
                onToggleGuestIsolation = onToggleGuestIsolation,
                onQueueStoreForward = onQueueStoreForward,
                onFlushStoreForward = onFlushStoreForward,
                onClearStoreForward = onClearStoreForward,
                onExportWireGuard = onExportWireGuard,
                onExportYggdrasil = onExportYggdrasil,
                onNotify = onNotify,
                freeWifiAutoHone = freeWifiAutoHone,
                onToggleAutoHone = onToggleAutoHone,
                onToggleAutoConnect = onToggleAutoConnect,
                onHoneNow = onHoneNow,
                onAutoSetupFreeWifi = onAutoSetupFreeWifi
            )
        }

        // 1c. P2P WebRTC Video/Audio/DataChannel + Quantum Transport Layer
        item {
            P2pVideoCallCard(
                rtcState = rtcState,
                localVideoTrack = localVideoTrack,
                remoteVideoTrack = remoteVideoTrack,
                eglBaseContextProvider = eglBaseContextProvider,
                meshPeers = meshState.peers,
                neighborPeers = neighborWifiState.peers,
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

        // 2. Equals & Source Consent Charter
        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, accents.main.copy(alpha = 0.42f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("CONSENT & MIRROR CHARTER", style = MaterialTheme.typography.labelMedium, color = accents.main)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Share My Phone's Compute", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                            Text(
                                "Opt-in to help peers run bounded math, hash & phase checks. Auto-pauses if thermal is Critical or RAM < 256 MB.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Switch(
                            checked = ringState.shareComputeEnabled,
                            onCheckedChange = onToggleShareCompute,
                            modifier = Modifier.testTag("ring_share_compute_switch")
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Share Mirror Snapshot", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                            Text(
                                "Shares display name, coarse cell, free RAM & posture — never exact GPS, contacts, or cloud IDs.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Switch(
                            checked = ringState.shareMirrorPulse,
                            onCheckedChange = onToggleShareMirror,
                            modifier = Modifier.testTag("ring_share_mirror_switch")
                        )
                    }
                    Text(
                        text = "Helped peers verify ${ringState.tasksExecutedForPeers} task(s) · Thermal: ${thermalProfile.level.label} · Free RAM: ${ramTelemetry.availableMb} MB",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = accents.coder
                    )
                }
            }
        }

        // 3. Cooperative Compute Dispatcher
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
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Filled.Bolt, contentDescription = null, tint = accents.coder, modifier = Modifier.size(18.dp))
                            Text("SHARE COMPUTE TASK", style = MaterialTheme.typography.labelMedium, color = accents.coder)
                        }
                        if (ringState.tasks.isNotEmpty()) {
                            IconButton(onClick = onClearTasks) {
                                Icon(Icons.Filled.Delete, contentDescription = "Clear ring tasks")
                            }
                        }
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        RingTaskKind.entries.forEach { k ->
                            FilterChip(
                                selected = taskKind == k,
                                onClick = {
                                    taskKind = k
                                    exprDraft = when (k) {
                                        RingTaskKind.MATH_EVAL -> "lorentz 0.866"
                                        RingTaskKind.PHASE_SYNC -> "1.2"
                                        RingTaskKind.SHA256_CHECK -> "nexus-equal-ring"
                                    }
                                },
                                label = { Text(k.label, style = MaterialTheme.typography.labelSmall) },
                                modifier = Modifier.testTag("ring_kind_${k.code.lowercase()}")
                            )
                        }
                    }
                    OutlinedTextField(
                        value = exprDraft,
                        onValueChange = { exprDraft = it },
                        label = { Text("Expression / Coupling K / Text") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("ring_task_input")
                    )
                    Button(
                        onClick = {
                            if (exprDraft.isNotBlank()) {
                                onDispatchTask(taskKind, exprDraft.trim())
                            }
                        },
                        modifier = Modifier.fillMaxWidth().testTag("ring_dispatch_task_button")
                    ) {
                        Text("Run Locally & Broadcast to Ring")
                    }
                }
            }
        }

        // 4. Task History
        if (ringState.tasks.isNotEmpty()) {
            items(ringState.tasks.take(8), key = { it.id }) { t ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "${t.kind.label} · ${t.originLabel}",
                                style = MaterialTheme.typography.labelSmall,
                                color = accents.coder
                            )
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                if (t.status == RingTaskStatus.VERIFIED) {
                                    Icon(Icons.Filled.CheckCircle, contentDescription = "Verified", tint = accents.custom, modifier = Modifier.size(14.dp))
                                }
                                Text(
                                    t.status.label,
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                    color = if (t.status == RingTaskStatus.VERIFIED) accents.custom else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Text(t.expression, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (t.localOutput.isNotBlank()) {
                            Text(
                                "= ${t.localOutput}  #${t.digest8}",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        if (t.contributorPeerIds.isNotEmpty()) {
                            Text(
                                "Verified by peers: ${t.contributorPeerIds.joinToString(", ")}",
                                style = MaterialTheme.typography.labelSmall,
                                color = accents.custom
                            )
                        }
                    }
                }
            }
        }

        // 5. Optional Zero-Firebase Video Call Room Link
        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, accents.reasoning.copy(alpha = 0.42f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Filled.VideoCall, contentDescription = null, tint = accents.reasoning, modifier = Modifier.size(18.dp))
                        Text("VIDEO CALL ROOM LINK (ZERO SERVER)", style = MaterialTheme.typography.labelMedium, color = accents.reasoning)
                    }
                    Text(
                        "Save any HTTPS video room link (e.g. meet.jit.si/your-room) to launch directly in your browser or share inside Friends & Comms.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = videoDraft,
                        onValueChange = { videoDraft = it },
                        label = { Text("https://meet.jit.si/nexus-circle") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("ring_video_url_input")
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = { onSaveVideoRoomUrl(videoDraft.trim()) },
                            modifier = Modifier.weight(1f).testTag("ring_video_save_button")
                        ) { Text("Save Link", maxLines = 1) }
                        Button(
                            onClick = {
                                val target = videoDraft.trim().ifBlank { ringState.localVideoRoomUrl }
                                onOpenVideoUrl(target)
                            },
                            modifier = Modifier.weight(1f).testTag("ring_video_open_button")
                        ) { Text("Open Call", maxLines = 1) }
                    }
                }
            }
        }

        // 6. Connected Equal Peers on the Ring
        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("RING NODES (${ringLinks.size})", style = MaterialTheme.typography.labelMedium)
                        OutlinedButton(onClick = onOpenCommsTab) {
                            Text("Friends & Comms", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    ringLinks.forEach { link ->
                        val n = link.node
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${if (n.isSource) "★ " else ""}${n.displayName}${if (n.isSource) " (Source)" else ""}",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "ring#${link.ringIndex} · ${n.freeRamMb}MB · ${n.thermalLabel} · ${if (n.shareCompute) "compute ON" else "mirror only"}${if (n.coarseGeohash.isNotBlank()) " · cell#${n.coarseGeohash}" else ""}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (!n.isSource) {
                                IconButton(onClick = { onAddMirrorAsFriend(n) }) {
                                    Icon(Icons.Filled.PersonAdd, contentDescription = "Add ring node as friend")
                                }
                            }
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }
}
