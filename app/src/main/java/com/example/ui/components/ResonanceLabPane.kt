package com.example.ui.components

import android.Manifest
import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.Wallpaper
import androidx.compose.material.icons.filled.Waves
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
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
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.engine.AcousticBand
import com.example.engine.AcousticModemState
import com.example.engine.BlackboardEntry
import com.example.engine.DistanceLabState
import com.example.engine.EmergentSpeakConfig
import com.example.engine.FieldSensorSnapshot
import com.example.engine.LocalForgeNotificationHelper
import com.example.engine.NexusState
import com.example.engine.OfflineMeshEngine
import com.example.engine.OfflineMeshState
import com.example.engine.RelayDistancePreset
import com.example.engine.ThermalThrottleProfile
import com.example.forge.GrantedFolderState
import com.example.forge.IosCompanionExporter
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalRoleAccents
import com.example.wallpaper.LocalForgeWallpaperService
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ResonanceLabPane(
    distanceLab: DistanceLabState,
    sensors: FieldSensorSnapshot,
    thermalProfile: ThermalThrottleProfile,
    blackboard: List<BlackboardEntry>,
    emergentSpeak: EmergentSpeakConfig,
    grantedFolder: GrantedFolderState,
    liveActivityLog: List<String>,
    onStepSwarm: () -> Unit,
    onDivergeSwarm: () -> Unit,
    onSetSwarmK: (Float) -> Unit,
    onPerturbPair: (pairId: String, curiosityDelta: Float, gammaDelta: Float, newSeed: String?) -> Unit,
    onSelectRelayPreset: (RelayDistancePreset) -> Unit,
    onSendRelay: (from: String, to: String, payload: String) -> Unit,
    onToggleCymatics: (Boolean) -> Unit,
    onToggleSensors: (Boolean) -> Unit,
    onToggleEmergentSpeak: (Boolean) -> Unit,
    onTogglePushAlerts: (Boolean) -> Unit,
    onTestNotification: () -> Unit,
    onGrantFolder: (Uri) -> Unit,
    onClearBlackboard: () -> Unit,
    acousticModem: AcousticModemState = AcousticModemState(),
    onSelectAcousticBand: (AcousticBand) -> Unit = {},
    onTransmitAcoustic: (String) -> Unit = {},
    onToggleAcousticListen: () -> Unit = {},
    nexusState: NexusState = NexusState(),
    onToggleNexusAuto: (Boolean) -> Unit = {},
    onRunNexusPulse: () -> Unit = {},
    onImportFootprintUri: (Uri) -> Unit = {},
    meshState: OfflineMeshState = OfflineMeshState(),
    onToggleLanMesh: () -> Unit = {},
    onBroadcastMeshPulse: (String) -> Unit = {},
    onImportMeshRelayUri: (Uri) -> Unit = {},
    hardwareTelemetry: com.example.engine.HardwareMeshSnapshot = com.example.engine.HardwareMeshSnapshot(),
    contextSpine: com.example.engine.PersistentContextSpine = com.example.engine.PersistentContextSpine(),
    onToggleGps: () -> Unit = {},
    onRefreshBluetooth: () -> Unit = {},
    onNotify: (String) -> Unit
) {
    val context = LocalContext.current
    val accents = LocalRoleAccents.current
    var relayDraft by remember { mutableStateOf("Align context weights across nodes") }
    var airLinkDraft by remember { mutableStateOf("PING A16 SYNC") }
    var seedDraft by remember { mutableStateOf("") }

    val micPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) onToggleAcousticListen() else onNotify("Microphone permission needed for acoustic RX")
    }

    val folderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) onGrantFolder(uri)
    }

    val footprintImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) onImportFootprintUri(uri)
    }

    val relayImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) onImportMeshRelayUri(uri)
    }

    val locationPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val ok = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (ok) onToggleGps() else onNotify("Location permission needed for real GPS telemetry")
    }

    val btPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) onRefreshBluetooth() else onNotify("Bluetooth permission needed for paired count")
    }

    val notifPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            onTogglePushAlerts(true)
            onTestNotification()
        } else {
            onNotify("Notification permission denied")
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // -1.5. Persistent Context Spine (Pre / During / Post Recursive) + Real GPS / BT / Depth-LiDAR Probe
        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, accents.reasoning.copy(alpha = 0.55f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("PERSISTENT SPINE & TELEMETRY", style = MaterialTheme.typography.labelMedium, color = accents.reasoning)
                        MetricPill(
                            text = "Q=${(contextSpine.averageQualityScore * 100).toInt()}% · ${contextSpine.evaluatedTurns}t",
                            accent = accents.reasoning
                        )
                    }
                    Text(
                        text = contextSpine.nextTurnForecast,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (contextSpine.rejectedEmptyTurns > 0) {
                        Text(
                            text = "Empty-reply guard blocked ${contextSpine.rejectedEmptyTurns} bad turn(s) from polluting Engrams.",
                            style = MaterialTheme.typography.labelSmall,
                            color = accents.custom
                        )
                    }
                    if (contextSpine.lastEquations.isNotEmpty()) {
                        Text(
                            text = "Math chain: ${contextSpine.lastEquations.takeLast(2).joinToString(" | ")}",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = accents.main,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = "${hardwareTelemetry.depthSensorLabel}\n${hardwareTelemetry.gpsNote} · ${hardwareTelemetry.btNote}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = {
                                val hasLoc = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                                    ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
                                if (hasLoc || hardwareTelemetry.gpsActive) onToggleGps()
                                else locationPermLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                            },
                            modifier = Modifier.weight(1f).testTag("telemetry_gps_button")
                        ) {
                            Text(if (hardwareTelemetry.gpsActive) "Stop GPS" else "Link GPS", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = {
                                val needBt = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                                    ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
                                if (needBt) btPermLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
                                else onRefreshBluetooth()
                            },
                            modifier = Modifier.weight(1f).testTag("telemetry_bt_button")
                        ) {
                            Text("Probe BT", maxLines = 1)
                        }
                    }
                }
            }
        }

        // -1. Nexus Real-Time Self-Updating Footprint (strictly user-authorized on-device sources)
        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, accents.main.copy(alpha = 0.55f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Filled.Sync, contentDescription = null, tint = accents.main, modifier = Modifier.size(18.dp))
                            Text("NEXUS REAL-TIME FOOTPRINT", style = MaterialTheme.typography.labelMedium, color = accents.main)
                        }
                        MetricPill(text = "#${nexusState.fingerprintHash}", accent = accents.main)
                    }
                    Text(
                        text = nexusState.authorizedSourcesLabel(),
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = accents.coder
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Auto-Update (${if (nexusState.autoUpdateEnabled) "live" else "paused"} · pulse #${nexusState.pulseCount})",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Switch(
                            checked = nexusState.autoUpdateEnabled,
                            onCheckedChange = onToggleNexusAuto,
                            modifier = Modifier.testTag("nexus_auto_update_switch")
                        )
                    }
                    LinearProgressIndicator(
                        progress = { nexusState.noveltyScore.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        text = nexusState.lastDeltaSummary,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = onRunNexusPulse,
                            modifier = Modifier.weight(1f).testTag("nexus_pulse_button")
                        ) {
                            Icon(Icons.Filled.Sync, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Pulse Now", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = {
                                footprintImportLauncher.launch(arrayOf("*/*"))
                            },
                            modifier = Modifier.weight(1f).testTag("nexus_import_button")
                        ) {
                            Icon(Icons.Filled.UploadFile, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Import Export", maxLines = 1)
                        }
                    }
                    if (nexusState.timeline.isNotEmpty()) {
                        nexusState.timeline.take(3).forEach { line ->
                            Text(
                                text = line,
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        // -0.5. Unified Offline Multi-Transport Mesh (LAN/Hotspot UDP + Acoustic BFSK + File Relay)
        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, accents.custom.copy(alpha = 0.50f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Filled.Sync, contentDescription = null, tint = accents.custom, modifier = Modifier.size(18.dp))
                            Text("UNIFIED OFFLINE MESH", style = MaterialTheme.typography.labelMedium, color = accents.custom)
                        }
                        MetricPill(
                            text = "${meshState.peers.size} peer(s)",
                            accent = accents.custom
                        )
                    }
                    Text(
                        text = "Transports: ${meshState.activeTransportsSummary(acousticModem.isListening)}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = accents.main
                    )
                    Text(
                        text = meshState.lastPacketNote,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = onToggleLanMesh,
                            modifier = Modifier.weight(1f).testTag("mesh_lan_toggle_button")
                        ) {
                            Text(if (meshState.isLanMeshRunning) "Stop LAN" else "LAN Mesh", maxLines = 1)
                        }
                        FilledTonalButton(
                            onClick = { onBroadcastMeshPulse(airLinkDraft) },
                            modifier = Modifier.weight(1f).testTag("mesh_broadcast_button")
                        ) {
                            Text("Pulse Mesh", maxLines = 1)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = {
                                OfflineMeshEngine.shareRelayBundle(
                                    context = context,
                                    meshState = meshState,
                                    nexusState = nexusState,
                                    swarmOrderR = distanceLab.swarm.orderR,
                                    blackboard = blackboard
                                ).onSuccess { onNotify("Ready to relay ${it.name} offline") }
                                    .onFailure { onNotify("Relay export failed: ${it.message}") }
                            },
                            modifier = Modifier.weight(1f).testTag("mesh_export_relay_button")
                        ) {
                            Text("Share Relay", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = { relayImportLauncher.launch(arrayOf("*/*")) },
                            modifier = Modifier.weight(1f).testTag("mesh_import_relay_button")
                        ) {
                            Text("Import Relay", maxLines = 1)
                        }
                    }
                    if (meshState.peers.isNotEmpty()) {
                        meshState.peers.take(3).forEach { peer ->
                            Text(
                                text = "• ${peer.label} [${peer.transport}] #${peer.nexusHash} · R=${String.format(Locale.US, "%.2f", peer.swarmOrderR)}",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        // 0. Cross-Device Acoustic Air-Link (BFSK speaker TX / Goertzel mic RX for A16 <-> A16)
        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, accents.coder.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Filled.GraphicEq, contentDescription = null, tint = accents.coder, modifier = Modifier.size(18.dp))
                            Text("CROSS-DEVICE ACOUSTIC AIR-LINK", style = MaterialTheme.typography.labelMedium, color = accents.coder)
                        }
                        if (acousticModem.isListening || acousticModem.isTransmitting) {
                            MetricPill(
                                text = if (acousticModem.isTransmitting) "TX" else "RX LIVE",
                                accent = if (acousticModem.isTransmitting) accents.main else accents.custom
                            )
                        }
                    }
                    Text(
                        text = acousticModem.statusNote,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        AcousticBand.entries.forEach { band ->
                            FilterChip(
                                selected = acousticModem.band == band,
                                onClick = { onSelectAcousticBand(band) },
                                label = { Text(band.label, style = MaterialTheme.typography.labelSmall) },
                                modifier = Modifier.testTag("airlink_band_${band.key}")
                            )
                        }
                    }
                    if (acousticModem.isListening) {
                        LinearProgressIndicator(
                            progress = { acousticModem.lastSignalRatio },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    OutlinedTextField(
                        value = airLinkDraft,
                        onValueChange = { airLinkDraft = it.take(48) },
                        label = { Text("Message to other phone (max 48 chars)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("airlink_input")
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = { onTransmitAcoustic(airLinkDraft) },
                            enabled = airLinkDraft.isNotBlank() && !acousticModem.isTransmitting,
                            modifier = Modifier.weight(1f).testTag("airlink_tx_button")
                        ) {
                            Icon(Icons.Filled.GraphicEq, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Transmit")
                        }
                        FilledTonalButton(
                            onClick = {
                                if (acousticModem.isListening) {
                                    onToggleAcousticListen()
                                } else {
                                    val granted = ContextCompat.checkSelfPermission(
                                        context,
                                        Manifest.permission.RECORD_AUDIO
                                    ) == PackageManager.PERMISSION_GRANTED
                                    if (granted) onToggleAcousticListen() else micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                }
                            },
                            modifier = Modifier.weight(1f).testTag("airlink_rx_button")
                        ) {
                            Icon(Icons.Filled.Mic, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (acousticModem.isListening) "Stop RX" else "Listen RX")
                        }
                    }
                    if (acousticModem.lastReceivedText.isNotBlank()) {
                        Text(
                            text = "Last RX: ${acousticModem.lastReceivedText}",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = accents.custom
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = {
                                IosCompanionExporter.shareWebApp(context)
                                    .onSuccess { onNotify("Ready to share ${it.name} to iPhone Safari") }
                                    .onFailure { onNotify("Export failed: ${it.message ?: "unknown"}") }
                            },
                            modifier = Modifier.weight(1f).testTag("export_ios_web_button")
                        ) {
                            Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("iOS Web App", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = {
                                IosCompanionExporter.shareSwiftUiKit(context)
                                    .onSuccess { onNotify("Ready to share ${it.name} (Xcode SwiftUI)") }
                                    .onFailure { onNotify("Export failed: ${it.message ?: "unknown"}") }
                            },
                            modifier = Modifier.weight(1f).testTag("export_ios_swift_button")
                        ) {
                            Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("iOS SwiftUI", maxLines = 1)
                        }
                    }
                }
            }
        }

        // 1. Live Wallpaper, Folder Access, Emergent Speak & Notifications
        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, accents.custom.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Filled.Wallpaper, contentDescription = null, tint = accents.custom, modifier = Modifier.size(18.dp))
                            Text("LIVE VESSEL SHELL & ALERTS", style = MaterialTheme.typography.labelMedium, color = accents.custom)
                        }
                        MetricPill(text = thermalProfile.hudLabel(), accent = accents.main)
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = {
                                val intent = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).apply {
                                    putExtra(
                                        WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
                                        ComponentName(context, LocalForgeWallpaperService::class.java)
                                    )
                                }
                                runCatching { context.startActivity(intent) }
                                    .onFailure {
                                        runCatching { context.startActivity(Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER)) }
                                            .onFailure { onNotify("Live wallpaper picker unavailable on this device") }
                                    }
                            },
                            modifier = Modifier.weight(1f).testTag("vessel_set_wallpaper_button")
                        ) {
                            Icon(Icons.Filled.Wallpaper, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Live Wallpaper", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = { folderLauncher.launch(null) },
                            modifier = Modifier.weight(1f).testTag("vessel_grant_folder_button")
                        ) {
                            Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Grant Folder", maxLines = 1)
                        }
                    }

                    if (grantedFolder.treeUri.isNotBlank()) {
                        Text(
                            text = "Indexed folder: ${grantedFolder.folderLabel} (${grantedFolder.files.size} files)",
                            style = MaterialTheme.typography.labelSmall,
                            color = accents.coder
                        )
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Filled.RecordVoiceOver, contentDescription = null, tint = accents.reasoning, modifier = Modifier.size(16.dp))
                            Text("Emergent Speak (Real Events)", style = MaterialTheme.typography.bodySmall)
                        }
                        Switch(
                            checked = emergentSpeak.enabled,
                            onCheckedChange = onToggleEmergentSpeak,
                            modifier = Modifier.testTag("vessel_emergent_speak_switch")
                        )
                    }
                    Text(
                        text = emergentSpeak.lastSpokenLine,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Filled.NotificationsActive, contentDescription = null, tint = accents.main, modifier = Modifier.size(16.dp))
                            Text("Local Push Notifications", style = MaterialTheme.typography.bodySmall)
                        }
                        Switch(
                            checked = emergentSpeak.pushNotificationsEnabled,
                            onCheckedChange = { want ->
                                if (want && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !LocalForgeNotificationHelper.hasPermission(context)) {
                                    notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                } else {
                                    onTogglePushAlerts(want)
                                }
                            },
                            modifier = Modifier.testTag("vessel_push_alerts_switch")
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        FilledTonalButton(
                            onClick = {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !LocalForgeNotificationHelper.hasPermission(context)) {
                                    notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                } else {
                                    onTestNotification()
                                }
                            },
                            modifier = Modifier.weight(1f).testTag("vessel_test_notif_button")
                        ) {
                            Text("Send Live Pulse", maxLines = 1)
                        }
                        FilterChip(
                            selected = distanceLab.cymaticsEnabled,
                            onClick = { onToggleCymatics(!distanceLab.cymaticsEnabled) },
                            leadingIcon = { Icon(Icons.Filled.Waves, contentDescription = null, modifier = Modifier.size(16.dp)) },
                            label = { Text("Cymatics", style = MaterialTheme.typography.labelSmall) },
                            modifier = Modifier.testTag("resonance_cymatics_chip")
                        )
                    }
                }
            }
        }

        // 2. Coupled Phase Swarm (Harmonious Multilarity -> writes live into NCM!)
        item {
            val swarm = distanceLab.swarm
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, accents.reasoning.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("COUPLED PHASE SWARM", style = MaterialTheme.typography.labelMedium, color = accents.reasoning)
                        MetricPill(
                            text = String.format(Locale.US, "R=%.2f · %s", swarm.orderR, swarm.regime),
                            accent = accents.reasoning
                        )
                    }

                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Canvas(modifier = Modifier.size(72.dp)) {
                            val r = size.minDimension * 0.42f
                            val c = Offset(size.width / 2f, size.height / 2f)
                            drawCircle(color = accents.reasoning.copy(alpha = 0.28f), radius = r, center = c, style = Stroke(2f))
                            val pts = listOf(
                                swarm.phaseMain to accents.main,
                                swarm.phaseCoder to accents.coder,
                                swarm.phaseReasoning to accents.reasoning,
                                swarm.phaseMirror to accents.custom
                            )
                            pts.forEach { (theta, col) ->
                                val px = c.x + cos(theta) * r
                                val py = c.y + sin(theta) * r
                                drawLine(color = col.copy(alpha = 0.55f), start = c, end = Offset(px, py), strokeWidth = 2f)
                                drawCircle(color = col, radius = 6f, center = Offset(px, py))
                            }
                        }
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = String.format(Locale.US, "Coupling K = %.2f · Step #%d", swarm.couplingK, swarm.stepCount),
                                style = MaterialTheme.typography.labelSmall
                            )
                            Slider(
                                value = swarm.couplingK,
                                onValueChange = onSetSwarmK,
                                valueRange = 0.1f..2.0f,
                                modifier = Modifier.testTag("swarm_coupling_slider")
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(onClick = onStepSwarm, modifier = Modifier.weight(1f).testTag("swarm_step_button")) {
                            Icon(Icons.Filled.Sync, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Step Swarm")
                        }
                        OutlinedButton(onClick = onDivergeSwarm, modifier = Modifier.weight(1f).testTag("swarm_diverge_button")) {
                            Text("Creative Offset")
                        }
                    }
                }
            }
        }

        // 3. Real Hardware Sensors (Mag / Baro / Light / Accel / Gyro / Prox)
        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, accents.main.copy(alpha = 0.4f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Filled.Sensors, contentDescription = null, tint = accents.main, modifier = Modifier.size(18.dp))
                            Text("PHONE HARDWARE SENSORS", style = MaterialTheme.typography.labelMedium, color = accents.main)
                        }
                        Switch(
                            checked = distanceLab.sensorSweepEnabled,
                            onCheckedChange = onToggleSensors,
                            modifier = Modifier.testTag("resonance_sensor_switch")
                        )
                    }
                    Text(
                        text = sensors.availableSensorsLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (sensors.isActive && sensors.hasRealSample) {
                        Text(
                            text = String.format(
                                Locale.US,
                                "Mag %.1f µT · Light %.0f lx · Baro %.1f hPa\nAccel %.2f m/s² · Gyro %.2f rad/s · Energy %d%%",
                                sensors.magneticMicroTesla,
                                sensors.lightLux,
                                sensors.pressureHpa,
                                sensors.accelMagnitude,
                                sensors.gyroMagnitude,
                                (sensors.normalizedEnergy * 100).toInt()
                            ),
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = accents.main
                        )
                    }
                }
            }
        }

        // 4. Paired Node State-Sync (coupled live to NCM, Harmony PCM, Room Engram, Blackboard)
        items(distanceLab.pairs, key = { it.id }) { pair ->
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, accents.coder.copy(alpha = 0.4f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "PAIRED SYNC: ${pair.labelA} ⇄ ${pair.labelB}",
                        style = MaterialTheme.typography.labelMedium,
                        color = accents.coder
                    )
                    Text(
                        text = String.format(
                            Locale.US,
                            "Curiosity %.2f · Lorentz γ = %.2fx · Sync #%d\nSeed: %s",
                            pair.curiosity,
                            pair.lorentzGamma,
                            pair.perturbationCount,
                            pair.seedNote
                        ),
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedTextField(
                        value = seedDraft,
                        onValueChange = { seedDraft = it },
                        label = { Text("Update Paired Seed Note") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        FilledTonalButton(onClick = { onPerturbPair(pair.id, 0.10f, 0f, seedDraft.ifBlank { null }) }) {
                            Text("Curiosity +0.1")
                        }
                        FilledTonalButton(onClick = { onPerturbPair(pair.id, 0f, 0.25f, seedDraft.ifBlank { null }) }) {
                            Text("γ +0.25x")
                        }
                        OutlinedButton(onClick = { onPerturbPair(pair.id, -0.10f, -0.25f, seedDraft.ifBlank { null }) }) {
                            Text("Dampen")
                        }
                    }
                }
            }
        }

        // 5. Relativistic Light-Speed Delay Relay
        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Filled.Bolt, contentDescription = null, tint = accents.main, modifier = Modifier.size(18.dp))
                        Text("RELATIVISTIC RELAY QUEUE", style = MaterialTheme.typography.labelMedium, color = accents.main)
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        RelayDistancePreset.entries.forEach { preset ->
                            FilterChip(
                                selected = distanceLab.relayPreset == preset,
                                onClick = { onSelectRelayPreset(preset) },
                                label = { Text(preset.label, style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }
                    Text(
                        text = distanceLab.relayPreset.physicalDelayLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = relayDraft,
                        onValueChange = { relayDraft = it },
                        label = { Text("Delayed signal payload") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("relay_payload_input")
                    )
                    Button(
                        onClick = {
                            if (relayDraft.isNotBlank()) {
                                onSendRelay("Reasoning", "Coder", relayDraft)
                            }
                        },
                        enabled = relayDraft.isNotBlank(),
                        modifier = Modifier.fillMaxWidth().testTag("relay_send_button")
                    ) {
                        Text("Transmit via ${distanceLab.relayPreset.label}")
                    }
                    if (distanceLab.relayQueue.isNotEmpty()) {
                        val now = System.currentTimeMillis()
                        distanceLab.relayQueue.takeLast(3).reversed().forEach { msg ->
                            val status = if (msg.isDelivered(now)) "DELIVERED" else "IN FLIGHT (${String.format(Locale.US, "%.1fs", msg.remainingSec(now))})"
                            Text(
                                text = "• [$status] ${msg.fromAgent}→${msg.toAgent}: ${msg.payload}",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (msg.isDelivered(now)) accents.custom else accents.main
                            )
                        }
                    }
                }
            }
        }

        // 6. Shared Blackboard Ring Buffer
        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("SHARED BLACKBOARD (${blackboard.size}/16)", style = MaterialTheme.typography.labelMedium)
                        IconButton(onClick = onClearBlackboard) {
                            Icon(Icons.Filled.DeleteOutline, contentDescription = "Clear blackboard")
                        }
                    }
                    if (blackboard.isEmpty()) {
                        Text(
                            "Empty — Ingest, Photo Lab, Math, Swarm, and GGUF turns auto-sync here.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        blackboard.takeLast(6).reversed().forEach { e ->
                            Text(
                                text = "[${e.source.uppercase()}/${e.quantTag}] ${e.summary}",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        // 7. Live In-App Vessel Activity Console (compliant live view)
        if (liveActivityLog.isNotEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "LIVE VESSEL ACTIVITY STREAM",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = accents.coder
                        )
                        liveActivityLog.take(8).forEach { line ->
                            Text(
                                text = line,
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }
}
