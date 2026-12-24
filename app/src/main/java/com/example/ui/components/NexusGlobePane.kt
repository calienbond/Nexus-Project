package com.example.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.engine.AcousticModemState
import com.example.engine.FieldSensorSnapshot
import com.example.engine.FreedomMode
import com.example.engine.FreedomSubstrateState
import com.example.engine.HardwareMeshSnapshot
import com.example.engine.NexusState
import com.example.engine.OfflineMeshState
import com.example.engine.PersistentContextSpine
import com.example.engine.RamTelemetry
import com.example.engine.ThermalThrottleProfile
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalRoleAccents
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private data class ProjectedPoint(val x: Float, val y: Float, val z: Float)

/**
 * Interactive 100% offline Neighborly Globe Mesh Visualizer & Full Phone Telemetry Matrix.
 * Displays ONLY real, verified data: your actual device telemetry (GPS/BT/Depth/Sensors/RAM/Thermal),
 * your real Nexus fingerprint, and real discovered offline mesh peers (zero fabricated global users).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NexusGlobePane(
    ramTelemetry: RamTelemetry,
    thermalProfile: ThermalThrottleProfile,
    sensors: FieldSensorSnapshot,
    hardwareTelemetry: HardwareMeshSnapshot,
    meshState: OfflineMeshState,
    acousticModem: AcousticModemState,
    nexusState: NexusState,
    contextSpine: PersistentContextSpine,
    swarmOrderR: Float,
    freedomState: FreedomSubstrateState = FreedomSubstrateState(),
    onSelectFreedomMode: (FreedomMode) -> Unit = {},
    onToggleFreedomCoupling: (Boolean) -> Unit = {},
    onSetFreedomGain: (Float) -> Unit = {},
    onSetMaxDepth: (Int) -> Unit = {},
    onSetRelayPassphrase: (String) -> Unit = {},
    onToggleWaterMemory: (Boolean) -> Unit = {},
    onSetWaterTauSec: (Float) -> Unit = {},
    onEvictKvCache: () -> Unit = {},
    onApplyFreedomToModels: () -> Unit = {},
    onBroadcastNeighborlyPulse: (String) -> Unit,
    onOpenResonanceTab: () -> Unit,
    onOpenCommsTab: () -> Unit = {},
    onDropGpsPin: () -> Unit = {},
    onClearGpsTrail: () -> Unit = {},
    neighborWifiState: com.example.engine.NeighborWifiState = com.example.engine.NeighborWifiState(),
    friends: List<com.example.engine.FriendContact> = emptyList(),
    ecosystemBundle: EcosystemUiBundle = EcosystemUiBundle()
) {
    val accents = LocalRoleAccents.current
    var mapMode by remember { mutableStateOf(0) } // 0 = 3D Globe, 1 = Live Terrain, 2 = Area Radar
    var showDemoRadarNodes by remember { mutableStateOf(false) }
    var showPinAiForm by remember { mutableStateOf(false) }
    var aiLabelDraft by remember { mutableStateOf("") }
    var aiEndpointDraft by remember { mutableStateOf("") }
    var aiModelDraft by remember { mutableStateOf("") }
    var aiGeoDraft by remember { mutableStateOf("") }
    var yawDeg by remember(hardwareTelemetry.hasGpsFix, hardwareTelemetry.longitude) {
        mutableFloatStateOf(if (hardwareTelemetry.hasGpsFix) (-hardwareTelemetry.longitude).toFloat() else -95f)
    }
    var pitchDeg by remember(hardwareTelemetry.hasGpsFix, hardwareTelemetry.latitude) {
        mutableFloatStateOf(if (hardwareTelemetry.hasGpsFix) (hardwareTelemetry.latitude.coerceIn(-45.0, 45.0)).toFloat() else 28f)
    }

    val localLatAnchor = if (hardwareTelemetry.hasGpsFix) hardwareTelemetry.latitude else 20.0
    val localLonAnchor = if (hardwareTelemetry.hasGpsFix) hardwareTelemetry.longitude else -95.0
    val nowForHot = remember(meshState.recentPulses) { System.currentTimeMillis() }
    val hotPeerIds = remember(meshState.recentPulses) {
        meshState.recentPulses
            .filter { (nowForHot - it.timestampMs) < 9_000L }
            .flatMap { listOf(it.fromPeerId, it.toPeerId) }
            .toSet()
    }
    val plottedGlobeNodes = remember(
        localLatAnchor,
        localLonAnchor,
        meshState.peers,
        neighborWifiState.peers,
        friends,
        ecosystemBundle.stationaryAiNodes,
        hotPeerIds,
        showDemoRadarNodes
    ) {
        com.example.engine.AiStationaryNodeRegistry.mergeGlobeNodes(
            localLat = localLatAnchor,
            localLon = localLonAnchor,
            meshPeers = meshState.peers,
            neighborPeers = neighborWifiState.peers,
            friends = friends,
            stationaryAiNodes = ecosystemBundle.stationaryAiNodes,
            hotPeerIds = hotPeerIds,
            includeSimulatedPreview = showDemoRadarNodes
        )
    }
    val aiNodeCount = plottedGlobeNodes.count { it.kind == com.example.engine.GlobeNodeKind.AI_SERVER }

    val pulseDuration = (2400f * thermalProfile.animDurationScale).toInt().coerceIn(1800, 6000)
    val infinite = rememberInfiniteTransition(label = "globe_pulse")
    val pulsePhase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(pulseDuration, easing = LinearEasing), RepeatMode.Restart),
        label = "globe_ring"
    )
    val slowDrift by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(60_000, easing = LinearEasing), RepeatMode.Restart),
        label = "globe_drift"
    )

    LazyColumn(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Interactive 3D Orthographic Neighborly Mesh Globe
        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, accents.coder.copy(alpha = 0.50f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Filled.Public, contentDescription = null, tint = accents.coder, modifier = Modifier.size(18.dp))
                            Text(
                                when (mapMode) {
                                    1 -> "LIVE TERRAIN & WIRE MESH"
                                    2 -> "LIVE LOCAL AREA RADAR"
                                    else -> "NEXUS NEIGHBORLY GLOBE"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = accents.coder
                            )
                        }
                        MetricPill(
                            text = "${1 + plottedGlobeNodes.size} node(s)" + if (aiNodeCount > 0) " · $aiNodeCount AI" else "",
                            accent = accents.custom
                        )
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        FilterChip(
                            selected = mapMode == 0,
                            onClick = { mapMode = 0 },
                            label = { Text("3D Globe", style = MaterialTheme.typography.labelSmall) },
                            modifier = Modifier.testTag("map_mode_globe")
                        )
                        FilterChip(
                            selected = mapMode == 1,
                            onClick = { mapMode = 1 },
                            label = { Text("Terrain Map", style = MaterialTheme.typography.labelSmall) },
                            modifier = Modifier.testTag("map_mode_terrain")
                        )
                        FilterChip(
                            selected = mapMode == 2,
                            onClick = { mapMode = 2 },
                            label = { Text("Area Radar", style = MaterialTheme.typography.labelSmall) },
                            modifier = Modifier.testTag("map_mode_radar")
                        )
                        OutlinedButton(
                            onClick = onOpenCommsTab,
                            modifier = Modifier.testTag("map_open_comms_button")
                        ) {
                            Text("Comms", style = MaterialTheme.typography.labelSmall)
                        }
                    }

                    if (mapMode == 1) {
                        LiveTerrainMapCanvas(
                            hardwareTelemetry = hardwareTelemetry,
                            meshState = meshState,
                            pulsePhase = pulsePhase
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(
                                onClick = onDropGpsPin,
                                enabled = hardwareTelemetry.hasGpsFix,
                                modifier = Modifier.weight(1f).testTag("map_drop_gps_pin_button")
                            ) {
                                Text("Drop GPS Pin", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = onClearGpsTrail,
                                enabled = hardwareTelemetry.savedTrail.isNotEmpty(),
                                modifier = Modifier.weight(1f).testTag("map_clear_gps_trail_button")
                            ) {
                                Text("Clear Trail (${hardwareTelemetry.savedTrail.size})", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                            }
                        }
                    } else if (mapMode == 2) {
                        val radarBg = MaterialTheme.colorScheme.surfaceContainerLowest
                        val radarAccent = accents.coder
                        val localCol = accents.custom
                        val peerCol = accents.reasoning
                        val linkCol = accents.main
                        val localGeo = remember(hardwareTelemetry.hasGpsFix, hardwareTelemetry.latitude, hardwareTelemetry.longitude) {
                            hardwareTelemetry.coarseGeohash()
                        }
                        val realRadarPeers = remember(meshState.peers, neighborWifiState.peers) {
                            val combined = LinkedHashMap<String, Triple<String, String, Boolean>>() // id -> (label, geohash, isDemo)
                            meshState.peers.forEach { combined[it.peerId] = Triple(it.label, it.geohash, false) }
                            neighborWifiState.peers.forEach { combined[it.peerId] = Triple(it.label, it.coarseGeohash, false) }
                            combined.entries.map { (id, info) -> Triple(id, info.first, info.second to info.third) }
                        }
                        val radarNodes = remember(realRadarPeers, showDemoRadarNodes, localGeo) {
                            if (showDemoRadarNodes && realRadarPeers.size < 3) {
                                val needed = 3 - realRadarPeers.size
                                val demos = (1..needed).map { idx ->
                                    Triple("demo_sim_$idx", "Demo Node $idx (SIM)", localGeo to true)
                                }
                                realRadarPeers + demos
                            } else realRadarPeers
                        }
                        val sweepDeg = (pulsePhase * 360f) % 360f
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = if (showDemoRadarNodes) "SIMULATED 3-NODE PREVIEW (NOT REAL PEERS)" else "Real UDP :47470 + :47801 nodes",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (showDemoRadarNodes) accents.reasoning else MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontWeight = if (showDemoRadarNodes) FontWeight.Bold else FontWeight.Normal,
                                    modifier = Modifier.weight(1f)
                                )
                                FilterChip(
                                    selected = showDemoRadarNodes,
                                    onClick = { showDemoRadarNodes = !showDemoRadarNodes },
                                    label = { Text("Demo 3 Nodes", style = MaterialTheme.typography.labelSmall) },
                                    modifier = Modifier.testTag("radar_demo_3_nodes_chip")
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(236.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Canvas(modifier = Modifier.fillMaxSize()) {
                                    val r = size.minDimension * 0.44f
                                    val c = Offset(size.width / 2f, size.height / 2f)

                                    drawCircle(
                                        brush = Brush.radialGradient(
                                            colors = listOf(Color(0xFF0A2433), radarBg),
                                            center = c,
                                            radius = r * 1.1f
                                        ),
                                        radius = r * 1.04f,
                                        center = c
                                    )
                                    listOf(0.33f, 0.66f, 1.0f).forEach { frac ->
                                        drawCircle(
                                            color = radarAccent.copy(alpha = if (frac == 1.0f) 0.45f else 0.20f),
                                            radius = r * frac,
                                            center = c,
                                            style = Stroke(width = if (frac == 1.0f) 2f else 1.2f)
                                        )
                                    }
                                    drawLine(radarAccent.copy(alpha = 0.16f), Offset(c.x - r, c.y), Offset(c.x + r, c.y), strokeWidth = 1f)
                                    drawLine(radarAccent.copy(alpha = 0.16f), Offset(c.x, c.y - r), Offset(c.x, c.y + r), strokeWidth = 1f)
                                    drawArc(
                                        color = radarAccent.copy(alpha = 0.18f),
                                        startAngle = sweepDeg - 42f,
                                        sweepAngle = 42f,
                                        useCenter = true,
                                        topLeft = Offset(c.x - r, c.y - r),
                                        size = androidx.compose.ui.geometry.Size(r * 2f, r * 2f)
                                    )
                                    val sweepRad = sweepDeg * (PI / 180.0)
                                    drawLine(
                                        color = radarAccent.copy(alpha = 0.85f),
                                        start = c,
                                        end = Offset(c.x + (cos(sweepRad) * r).toFloat(), c.y + (sin(sweepRad) * r).toFloat()),
                                        strokeWidth = 2.4f
                                    )
                                    drawCircle(
                                        color = localCol.copy(alpha = (1f - pulsePhase).coerceIn(0.05f, 0.55f)),
                                        radius = 12f + pulsePhase * r * 0.45f,
                                        center = c,
                                        style = Stroke(width = 2f)
                                    )
                                    drawCircle(color = localCol, radius = 8f, center = c)

                                    radarNodes.forEachIndexed { idx, (id, _, geoAndDemo) ->
                                        val (geo, isDemo) = geoAndDemo
                                        val sameCell = localGeo.length >= 3 && geo.length >= 3 &&
                                            geo.lowercase().startsWith(localGeo.take(3).lowercase())
                                        val angleDeg = if (isDemo) {
                                            (idx * 120f) + 30f + (slowDrift * 0.15f)
                                        } else {
                                            val h = id.hashCode()
                                            ((h and 0x7FFF) % 360).toFloat() + (slowDrift * 0.08f * if (idx % 2 == 0) 1f else -1f)
                                        }
                                        val rad = angleDeg * (PI / 180.0)
                                        val distFrac = if (isDemo) 0.48f + (idx * 0.10f) else if (sameCell) {
                                            0.28f + ((idx % 3) * 0.10f)
                                        } else {
                                            0.58f + ((idx % 4) * 0.08f)
                                        }
                                        val pt = Offset(
                                            c.x + (cos(rad) * r * distFrac).toFloat(),
                                            c.y + (sin(rad) * r * distFrac).toFloat()
                                        )
                                        val nodeColor = if (isDemo) radarAccent else peerCol
                                        drawLine(
                                            color = (if (isDemo) radarAccent else linkCol).copy(alpha = 0.45f),
                                            start = c,
                                            end = pt,
                                            strokeWidth = 1.6f
                                        )
                                        drawCircle(
                                            color = nodeColor.copy(alpha = (1f - pulsePhase).coerceIn(0.1f, 0.55f)),
                                            radius = 8f + pulsePhase * 18f,
                                            center = pt,
                                            style = Stroke(width = if (isDemo) 1.2f else 1.6f)
                                        )
                                        drawCircle(color = nodeColor, radius = 6.5f, center = pt)
                                    }
                                }
                                Column(
                                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 4.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Text(
                                        text = when {
                                            showDemoRadarNodes -> "${realRadarPeers.size} real + ${radarNodes.size - realRadarPeers.size} SIM demo node(s) · turn Demo OFF for real only"
                                            realRadarPeers.isEmpty() -> "No real peers yet · tap Start Wi-Fi / Listen :47801 or Demo 3 Nodes"
                                            else -> "${realRadarPeers.size} real node(s) · r=${String.format(Locale.US, "%.2f", swarmOrderR)} · b=${String.format(Locale.US, "%.2f", neighborWifiState.balanceRatioB)}"
                                        },
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                        color = if (showDemoRadarNodes) accents.reasoning else MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    } else Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (showDemoRadarNodes) "SIMULATED PREVIEW (NOT REAL CONNECTIONS)"
                                else "Live peers, friends (~geohash) & AI servers",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (showDemoRadarNodes) accents.reasoning else MaterialTheme.colorScheme.onSurfaceVariant,
                                fontWeight = if (showDemoRadarNodes) FontWeight.Bold else FontWeight.Normal,
                                modifier = Modifier.weight(1f)
                            )
                            FilterChip(
                                selected = showDemoRadarNodes,
                                onClick = { showDemoRadarNodes = !showDemoRadarNodes },
                                label = { Text("Demo Nodes", style = MaterialTheme.typography.labelSmall) },
                                modifier = Modifier.testTag("globe_demo_nodes_chip")
                            )
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(308.dp)
                                .pointerInput(Unit) {
                                    detectDragGestures { change, dragAmount ->
                                        change.consume()
                                        yawDeg = (yawDeg + dragAmount.x * 0.45f) % 360f
                                        pitchDeg = (pitchDeg - dragAmount.y * 0.35f).coerceIn(-65f, 65f)
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            val oceanTop = MaterialTheme.colorScheme.surfaceContainerLowest
                            val oceanGlow = accents.coder
                            val lineCol = accents.main
                            val localNodeCol = accents.custom
                            val peerNodeCol = accents.reasoning
                            val friendNodeCol = Color(0xFF4CF0B8)
                            val aiServerCol = Color(0xFF66E3FF)
                            val labelPaint = remember {
                                android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                                    textSize = 23f
                                    typeface = android.graphics.Typeface.create(
                                        android.graphics.Typeface.MONOSPACE,
                                        android.graphics.Typeface.BOLD
                                    )
                                }
                            }

                            Canvas(modifier = Modifier.fillMaxSize()) {
                                val r = size.minDimension * 0.43f
                                val c = Offset(size.width / 2f, size.height / 2f)
                                val effectiveYaw = (yawDeg + slowDrift * 0.12f) * (PI / 180.0)
                                val effectivePitch = pitchDeg * (PI / 180.0)

                                fun project(latDeg: Double, lonDeg: Double, radiusScale: Float = 1f): ProjectedPoint {
                                    val lat = latDeg * PI / 180.0
                                    val lon = lonDeg * PI / 180.0 + effectiveYaw
                                    val x0 = cos(lat) * sin(lon)
                                    val y0 = sin(lat)
                                    val z0 = cos(lat) * cos(lon)
                                    val y1 = y0 * cos(effectivePitch) - z0 * sin(effectivePitch)
                                    val z1 = y0 * sin(effectivePitch) + z0 * cos(effectivePitch)
                                    return ProjectedPoint(
                                        x = c.x + (x0 * r * radiusScale).toFloat(),
                                        y = c.y - (y1 * r * radiusScale).toFloat(),
                                        z = z1.toFloat()
                                    )
                                }

                                // Atmosphere halo
                                drawCircle(
                                    brush = Brush.radialGradient(
                                        colors = listOf(oceanGlow.copy(alpha = 0.24f), Color.Transparent),
                                        center = c,
                                        radius = r * 1.25f
                                    ),
                                    radius = r * 1.25f,
                                    center = c
                                )

                                // Globe body
                                drawCircle(
                                    brush = Brush.radialGradient(
                                        colors = listOf(Color(0xFF0E2236), oceanTop),
                                        center = Offset(c.x - r * 0.25f, c.y - r * 0.25f),
                                        radius = r * 1.15f
                                    ),
                                    radius = r,
                                    center = c
                                )
                                drawCircle(
                                    color = oceanGlow.copy(alpha = 0.45f),
                                    radius = r,
                                    center = c,
                                    style = Stroke(width = 2f)
                                )

                                // Parallels
                                for (lat in -60..60 step 30) {
                                    val path = Path()
                                    var started = false
                                    for (lon in -180..180 step 10) {
                                        val p = project(lat.toDouble(), lon.toDouble())
                                        if (p.z >= 0f) {
                                            if (!started) {
                                                path.moveTo(p.x, p.y)
                                                started = true
                                            } else path.lineTo(p.x, p.y)
                                        } else started = false
                                    }
                                    drawPath(path, color = lineCol.copy(alpha = if (lat == 0) 0.28f else 0.14f), style = Stroke(width = 1.1f))
                                }

                                // Meridians
                                for (lon in -180 until 180 step 30) {
                                    val path = Path()
                                    var started = false
                                    for (lat in -85..85 step 8) {
                                        val p = project(lat.toDouble(), lon.toDouble())
                                        if (p.z >= 0f) {
                                            if (!started) {
                                                path.moveTo(p.x, p.y)
                                                started = true
                                            } else path.lineTo(p.x, p.y)
                                        } else started = false
                                    }
                                    drawPath(path, color = lineCol.copy(alpha = 0.14f), style = Stroke(width = 1.1f))
                                }

                                // Saved GPS trail breadcrumb overlay (real saved waypoints only)
                                if (hardwareTelemetry.savedTrail.size >= 2) {
                                    val trailPath = Path()
                                    var started = false
                                    hardwareTelemetry.savedTrail.forEach { wp ->
                                        val p = project(wp.latitude, wp.longitude, radiusScale = 1.005f)
                                        if (p.z >= 0f) {
                                            if (!started) {
                                                trailPath.moveTo(p.x, p.y)
                                                started = true
                                            } else trailPath.lineTo(p.x, p.y)
                                        } else started = false
                                    }
                                    drawPath(trailPath, color = friendNodeCol.copy(alpha = 0.85f), style = Stroke(width = 2.6f))
                                }

                                val nowMs = System.currentTimeMillis()
                                val hotPulses = meshState.recentPulses.filter { (nowMs - it.timestampMs) < 7_000L }

                                // Local Node
                                val lp = project(localLatAnchor, localLonAnchor)
                                if (lp.z >= -0.05f) {
                                    val hotLocal = hotPulses.isNotEmpty()
                                    val ringR = (if (hotLocal) 11f else 9f) + pulsePhase * (if (hotLocal) 34f else 24f)
                                    val ringAlpha = (1f - pulsePhase).coerceIn(0f, 1f) * (if (hotLocal) 0.85f else 0.62f)
                                    drawCircle(
                                        color = (if (hotLocal) lineCol else localNodeCol).copy(alpha = ringAlpha),
                                        radius = ringR,
                                        center = Offset(lp.x, lp.y),
                                        style = Stroke(width = if (hotLocal) 2.8f else 2.2f)
                                    )
                                    drawCircle(color = localNodeCol, radius = 7.5f, center = Offset(lp.x, lp.y))
                                    drawCircle(color = Color.White, radius = 2.6f, center = Offset(lp.x, lp.y))
                                    drawIntoCanvas { canvas ->
                                        labelPaint.color = localNodeCol.toArgb()
                                        canvas.nativeCanvas.drawText("YOU", lp.x + 11f, lp.y - 8f, labelPaint)
                                    }
                                }

                                // Plotted real peers, friends (~geohash), stationary AI servers, and optional SIM demo
                                plottedGlobeNodes.forEach { node ->
                                    val pp = project(node.lat, node.lon)
                                    if (pp.z < -0.05f) return@forEach

                                    val nodeCol = when (node.kind) {
                                        com.example.engine.GlobeNodeKind.AI_SERVER ->
                                            if (node.isConnected) aiServerCol else aiServerCol.copy(alpha = 0.50f)
                                        com.example.engine.GlobeNodeKind.FRIEND -> friendNodeCol
                                        com.example.engine.GlobeNodeKind.PEER -> peerNodeCol
                                        com.example.engine.GlobeNodeKind.LOCAL -> localNodeCol
                                    }

                                    // Connecting arc from local node
                                    val mid = project((localLatAnchor + node.lat) * 0.5, (localLonAnchor + node.lon) * 0.5, radiusScale = if (node.kind == com.example.engine.GlobeNodeKind.AI_SERVER) 1.22f else 1.13f)
                                    val arc = Path().apply {
                                        moveTo(lp.x, lp.y)
                                        quadraticTo(mid.x, mid.y, pp.x, pp.y)
                                    }
                                    val arcActive = node.isHot || (node.kind == com.example.engine.GlobeNodeKind.AI_SERVER && node.isConnected)
                                    drawPath(
                                        arc,
                                        color = nodeCol.copy(alpha = if (arcActive) 0.80f else 0.36f),
                                        style = Stroke(width = if (arcActive) 2.5f else 1.5f)
                                    )
                                    if (arcActive) {
                                        val u = if (node.kind == com.example.engine.GlobeNodeKind.AI_SERVER) pulsePhase else (1f - pulsePhase)
                                        val inv = 1f - u
                                        val bx = inv * inv * lp.x + 2f * inv * u * mid.x + u * u * pp.x
                                        val by = inv * inv * lp.y + 2f * inv * u * mid.y + u * u * pp.y
                                        drawCircle(color = nodeCol, radius = 4.5f, center = Offset(bx, by))
                                        drawCircle(color = Color.White, radius = 1.9f, center = Offset(bx, by))
                                    }

                                    // Pulsing light-up halo
                                    if (node.isConnected) {
                                        val haloR = (if (node.kind == com.example.engine.GlobeNodeKind.AI_SERVER) 13f else 9f) +
                                            pulsePhase * (if (node.kind == com.example.engine.GlobeNodeKind.AI_SERVER) 26f else 18f)
                                        drawCircle(
                                            color = nodeCol.copy(alpha = (1f - pulsePhase).coerceIn(0.08f, 0.72f)),
                                            radius = haloR,
                                            center = Offset(pp.x, pp.y),
                                            style = Stroke(width = if (node.kind == com.example.engine.GlobeNodeKind.AI_SERVER) 2.4f else 1.6f)
                                        )
                                    }

                                    if (node.kind == com.example.engine.GlobeNodeKind.AI_SERVER) {
                                        // Stationary AI Server: glowing diamond beacon + anchor crosshair
                                        val d = 9.5f
                                        val diamond = Path().apply {
                                            moveTo(pp.x, pp.y - d)
                                            lineTo(pp.x + d, pp.y)
                                            lineTo(pp.x, pp.y + d)
                                            lineTo(pp.x - d, pp.y)
                                            close()
                                        }
                                        drawPath(diamond, color = nodeCol)
                                        drawLine(nodeCol.copy(alpha = 0.7f), Offset(pp.x - 15f, pp.y), Offset(pp.x + 15f, pp.y), strokeWidth = 1.3f)
                                        drawLine(nodeCol.copy(alpha = 0.7f), Offset(pp.x, pp.y - 15f), Offset(pp.x, pp.y + 15f), strokeWidth = 1.3f)
                                        drawCircle(color = Color.White, radius = 2.8f, center = Offset(pp.x, pp.y))
                                    } else {
                                        drawCircle(color = nodeCol, radius = 6f, center = Offset(pp.x, pp.y))
                                        drawCircle(color = Color.White, radius = 2f, center = Offset(pp.x, pp.y))
                                    }

                                    drawIntoCanvas { canvas ->
                                        labelPaint.color = nodeCol.toArgb()
                                        val tag = node.label.take(16)
                                        canvas.nativeCanvas.drawText(tag, pp.x + 12f, pp.y + 6f, labelPaint)
                                    }
                                }
                            }
                        }

                        // Compact Legend
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            MetricPill(text = "You", accent = accents.custom)
                            MetricPill(text = "Peer", accent = accents.reasoning)
                            MetricPill(text = "Friend ~cell", accent = Color(0xFF4CF0B8))
                            MetricPill(text = "◆ AI Server", accent = Color(0xFF66E3FF))
                        }

                        // Approx. Friends, Peers & Stationary AI Servers list with 1-tap Rotate/Focus
                        if (plottedGlobeNodes.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                plottedGlobeNodes.take(6).forEach { node ->
                                    val accent = when (node.kind) {
                                        com.example.engine.GlobeNodeKind.AI_SERVER -> Color(0xFF66E3FF)
                                        com.example.engine.GlobeNodeKind.FRIEND -> Color(0xFF4CF0B8)
                                        else -> accents.reasoning
                                    }
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = "${if (node.kind == com.example.engine.GlobeNodeKind.AI_SERVER) "◆ " else ""}${node.label}",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = accent,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = node.subLabel,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            OutlinedButton(
                                                onClick = {
                                                    yawDeg = (-node.lon).toFloat()
                                                    pitchDeg = node.lat.coerceIn(-60.0, 60.0).toFloat()
                                                }
                                            ) {
                                                Text("Focus", style = MaterialTheme.typography.labelSmall)
                                            }
                                            if (node.kind == com.example.engine.GlobeNodeKind.AI_SERVER &&
                                                !node.isSimulated &&
                                                ecosystemBundle.stationaryAiNodes.any { it.id == node.id }
                                            ) {
                                                IconButton(onClick = { ecosystemBundle.onToggleStationaryAiConnected(node.id) }) {
                                                    Icon(
                                                        Icons.Filled.Sync,
                                                        contentDescription = "Toggle AI server connected",
                                                        tint = if (node.isConnected) accent else MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                                IconButton(onClick = { ecosystemBundle.onRemoveStationaryAiNode(node.id) }) {
                                                    Icon(Icons.Filled.Delete, contentDescription = "Remove AI server")
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // Optional Stationary AI Server Registration (lights up on connect!)
                        OutlinedButton(
                            onClick = { showPinAiForm = !showPinAiForm },
                            modifier = Modifier.fillMaxWidth().testTag("globe_pin_ai_server_toggle")
                        ) {
                            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (showPinAiForm) "Hide Stationary AI Server Form" else "Pin Stationary AI Server Node")
                        }
                        if (showPinAiForm) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        "Big AI/compute peers auto-light up on the Globe when discovered on :47470/:47801. You can also pin stationary self-hosted servers here.",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    OutlinedTextField(
                                        value = aiLabelDraft,
                                        onValueChange = { aiLabelDraft = it },
                                        label = { Text("Server label (e.g. Home GPU Box)") },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth().testTag("ai_server_label_input")
                                    )
                                    OutlinedTextField(
                                        value = aiEndpointDraft,
                                        onValueChange = { aiEndpointDraft = it },
                                        label = { Text("Host / WireGuard / Yggdrasil IP") },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        OutlinedTextField(
                                            value = aiModelDraft,
                                            onValueChange = { aiModelDraft = it },
                                            label = { Text("Model tag") },
                                            singleLine = true,
                                            modifier = Modifier.weight(1f)
                                        )
                                        OutlinedTextField(
                                            value = aiGeoDraft,
                                            onValueChange = { aiGeoDraft = it },
                                            label = { Text("Geohash (~cell)") },
                                            singleLine = true,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                    Button(
                                        onClick = {
                                            if (aiLabelDraft.isNotBlank()) {
                                                ecosystemBundle.onRegisterStationaryAiNode(
                                                    aiLabelDraft,
                                                    aiEndpointDraft,
                                                    aiModelDraft,
                                                    aiGeoDraft
                                                )
                                                aiLabelDraft = ""
                                                aiEndpointDraft = ""
                                                aiModelDraft = ""
                                                aiGeoDraft = ""
                                                showPinAiForm = false
                                            }
                                        },
                                        modifier = Modifier.fillMaxWidth().testTag("ai_server_save_button")
                                    ) {
                                        Text("Save Stationary AI Server")
                                    }
                                }
                            }
                        }
                    }

                    Text(
                        text = "100% offline, free & neighborly — shows approximate coarse geohash regions only (zero exact GPS leaks or fabricated live nodes). Drag to spin.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = { onBroadcastNeighborlyPulse("Neighborly Nexus pulse · open, local & free") },
                            modifier = Modifier.weight(1f).testTag("globe_neighborly_pulse_button")
                        ) {
                            Icon(Icons.Filled.Sync, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Neighborly Pulse", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = onOpenResonanceTab,
                            modifier = Modifier.weight(1f).testTag("globe_open_mesh_button")
                        ) {
                            Text("Link Peers", maxLines = 1)
                        }
                    }
                }
            }
        }

        // 1b. Freedom Substrate Math & Controls (with plain-English descriptors)
        item {
            var passphraseDraft by remember { mutableStateOf("") }
            Surface(
                shape = RoundedCornerShape(16.dp),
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
                        Text(
                            text = "FREEDOM SUBSTRATE MATH",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = accents.custom
                        )
                        MetricPill(
                            text = String.format(Locale.US, "F=%.2f · ψ=%.2f", freedomState.pillars.freedomIndex, freedomState.pillars.shapingPsi),
                            accent = accents.custom
                        )
                    }
                    Text(
                        text = "Geometric mean F=(A·C·N·H)^¼ links offline sovereignty (A), context alignment (C), neighbor mesh (N), and RAM/thermal headroom (H). If any pillar drops, F honestly drops too.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    TelemetryLine(
                        "Pillars",
                        String.format(
                            Locale.US,
                            "A=%.2f · C=%.2f · N=%.2f · H=%.2f · W=%.2f",
                            freedomState.pillars.autonomy,
                            freedomState.pillars.coherence,
                            freedomState.pillars.neighborlyResonance,
                            freedomState.pillars.headroom,
                            freedomState.pillars.waterRetention
                        )
                    )
                    TelemetryLine("Code Effect", freedomState.domains.codeSummary)
                    TelemetryLine("Build / Create", freedomState.domains.buildSummary)
                    TelemetryLine("Communicate", freedomState.domains.commSummary)

                    // Master coupling toggle
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Couple Math Everywhere", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Text(
                                "Lets F actively shape coding temp, build depth, voice speed, and mesh TTL/cadence.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Switch(
                            checked = freedomState.controls.couplingEnabled,
                            onCheckedChange = onToggleFreedomCoupling,
                            modifier = Modifier.testTag("freedom_coupling_switch")
                        )
                    }

                    // Posture mode chips
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Operating Posture", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            FreedomMode.entries.forEach { mode ->
                                FilterChip(
                                    selected = freedomState.controls.mode == mode,
                                    onClick = { onSelectFreedomMode(mode) },
                                    label = { Text(mode.label, maxLines = 1, softWrap = false) },
                                    modifier = Modifier.testTag("freedom_mode_${mode.name.lowercase()}")
                                )
                            }
                        }
                        Text(
                            text = freedomState.controls.mode.descriptor,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    // Coupling Gain slider
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Coupling Gain", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                            Text(
                                String.format(Locale.US, "%d%%", (freedomState.controls.couplingGain * 100).toInt()),
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily)
                            )
                        }
                        Text(
                            "Controls how strongly F bends defaults (0% = untouched manual settings, 100% = full live coupling).",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Slider(
                            value = freedomState.controls.couplingGain,
                            onValueChange = onSetFreedomGain,
                            valueRange = 0f..1f,
                            enabled = freedomState.controls.couplingEnabled,
                            modifier = Modifier.testTag("freedom_gain_slider")
                        )
                    }

                    // Water-memory exponential fading-memory kernel control
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Water-Memory Kernel (e^-Δt/τ)", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                                Text(
                                    String.format(
                                        Locale.US,
                                        "Mathematical wave-decay memory (τ=%.0fs, W=%.2f): smooths context continuity & ripple gain over time.",
                                        freedomState.controls.waterMemoryTauSec,
                                        freedomState.pillars.waterRetention
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Switch(
                                checked = freedomState.controls.waterMemoryEnabled,
                                onCheckedChange = onToggleWaterMemory,
                                modifier = Modifier.testTag("water_memory_switch")
                            )
                        }
                        Slider(
                            value = freedomState.controls.waterMemoryTauSec,
                            onValueChange = onSetWaterTauSec,
                            valueRange = 15f..300f,
                            enabled = freedomState.controls.waterMemoryEnabled,
                            modifier = Modifier.testTag("water_memory_tau_slider")
                        )
                    }

                    // Recursion Depth cap
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Max Recursion Depth", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                        Text(
                            "Hard ceiling on pre/post self-evaluation loops so responses never spin endlessly or overheat.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(1, 2, 3).forEach { depth ->
                                FilterChip(
                                    selected = freedomState.controls.maxRecursionDepth == depth,
                                    onClick = { onSetMaxDepth(depth) },
                                    label = { Text("Depth $depth", maxLines = 1, softWrap = false) },
                                    modifier = Modifier.testTag("freedom_depth_$depth")
                                )
                            }
                        }
                    }

                    // Optional HMAC-SHA256 Neighbor Relay Passphrase
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Neighbor Relay Key (Optional)", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                        Text(
                            "Leave blank for open neighbor relays, or enter a shared passphrase to HMAC-SHA256 sign and reject tampered frames.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedTextField(
                                value = passphraseDraft,
                                onValueChange = { passphraseDraft = it },
                                label = { Text("Shared key") },
                                singleLine = true,
                                visualTransformation = PasswordVisualTransformation(),
                                modifier = Modifier.weight(1f).testTag("mesh_passphrase_input")
                            )
                            OutlinedButton(
                                onClick = { onSetRelayPassphrase(passphraseDraft) },
                                modifier = Modifier.testTag("mesh_passphrase_apply_button")
                            ) {
                                Text(if (passphraseDraft.isBlank()) "Open" else "Sign", maxLines = 1)
                            }
                        }
                    }

                    // Action buttons: Apply F across models + Evict KV cache
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = onApplyFreedomToModels,
                            modifier = Modifier.weight(1f).testTag("freedom_apply_models_button")
                        ) {
                            Text("Apply to All", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = onEvictKvCache,
                            modifier = Modifier.weight(1f).testTag("harness_evict_kv_button")
                        ) {
                            Text("Free RAM / KV", maxLines = 1)
                        }
                    }
                    Text(
                        "\"Apply to All\" writes coupled temp/token limits to your local GGUFs & voice speed. \"Free RAM / KV\" unloads the active context to reclaim memory immediately.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // 2. Full Real Phone Telemetry Matrix
        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, accents.main.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "FULL PHONE TELEMETRY (LIVE REAL DATA)",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = accents.main
                    )
                    TelemetryLine("RAM", "${ramTelemetry.availableMb} / ${ramTelemetry.totalMb} MB free")
                    TelemetryLine("Thermal / Battery", "${thermalProfile.level.label} · ${thermalProfile.batteryPercent}%${if (thermalProfile.isCharging) " (charging)" else ""}")
                    TelemetryLine(
                        "GPS (Private)",
                        if (hardwareTelemetry.hasGpsFix) {
                            "Cell #${hardwareTelemetry.coarseGeohash()} (mesh-safe) · alt ${hardwareTelemetry.altitudeMeters.toInt()}m · ±${hardwareTelemetry.accuracyMeters.toInt()}m"
                        } else hardwareTelemetry.gpsNote
                    )
                    TelemetryLine("Bluetooth", hardwareTelemetry.btNote)
                    TelemetryLine("Depth / LiDAR", hardwareTelemetry.depthSensorLabel)
                    TelemetryLine(
                        "Sensors",
                        if (sensors.isActive && sensors.hasRealSample) {
                            String.format(Locale.US, "Mag %.1fµT · %.0flx · %.1fhPa · E=%d%%", sensors.magneticMicroTesla, sensors.lightLux, sensors.pressureHpa, (sensors.normalizedEnergy * 100).toInt())
                        } else sensors.availableSensorsLabel
                    )
                    TelemetryLine(
                        "Local Network",
                        if (meshState.localEndpoints.isEmpty()) "Offline (no LAN/Hotspot IPv4)" else meshState.localEndpoints.joinToString(", ")
                    )
                    TelemetryLine("Active Mesh", "${meshState.activeTransportsSummary(acousticModem.isListening)} · TX ${meshState.packetsSent} / RX ${meshState.packetsReceived}")
                    TelemetryLine(
                        "Envelope Guard",
                        "${if (meshState.signingEnabled) "HMAC-SHA256 ON" else "Open mode (unsigned)"} · drop(mac=${meshState.packetsDroppedIntegrity}, ttl=${meshState.packetsDroppedTtl})"
                    )
                    TelemetryLine(
                        "Harness / Spine",
                        "mmap · d${contextSpine.recursionDepth}/${contextSpine.maxDepth} · #${contextSpine.stateHash.take(8)} · Q=${(contextSpine.averageQualityScore * 100).toInt()}%"
                    )
                    TelemetryLine("Nexus / Swarm", "#${nexusState.fingerprintHash} · R=${String.format(Locale.US, "%.2f", swarmOrderR)}")
                }
            }
        }

        // 3. Verified Real Mesh Peers List
        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("VERIFIED MESH PEERS (${meshState.peers.size})", style = MaterialTheme.typography.labelMedium)
                    if (meshState.peers.isEmpty()) {
                        Text(
                            text = "No neighboring devices linked yet. Turn on LAN/Hotspot Mesh, Acoustic BFSK RX, or import a .nexus.json Relay file in Resonance Lab.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        meshState.peers.forEach { peer ->
                            val geoTag = if (peer.geohash.isNotBlank()) " · cell#${peer.geohash}" else ""
                            val macTag = if (peer.verifiedMac) " · MAC✓" else ""
                            Text(
                                text = "• ${peer.label} [${peer.transport}]$geoTag$macTag · #${peer.nexusHash} · R=${String.format(Locale.US, "%.2f", peer.swarmOrderR)}",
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

@Composable
private fun TelemetryLine(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(108.dp)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}
