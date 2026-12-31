package com.example.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.example.engine.HardwareMeshSnapshot
import com.example.engine.MeshSecurityAndGeo
import com.example.engine.OfflineMeshState
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalRoleAccents
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.math.PI
import kotlin.math.asinh
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sinh
import kotlin.math.tan

private object SlippyTileCache {
    private const val TILE_USER_AGENT = "NexusProject/7.0 (Android local-mesh terrain view)"
    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .build()
    }

    suspend fun fetchTile(
        cacheDir: File,
        z: Int,
        x: Int,
        y: Int,
        allowRemote: Boolean
    ): Bitmap? = withContext(Dispatchers.IO) {
        val dir = File(cacheDir, "map_tiles").apply { mkdirs() }
        val file = File(dir, "topo_${z}_${x}_${y}.png")
        if (file.exists() && file.length() > 200L) {
            return@withContext runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()
        }
        if (!allowRemote) return@withContext null
        val url = "https://tile.opentopomap.org/$z/$x/$y.png"
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", TILE_USER_AGENT)
            .build()
        runCatching {
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val bytes = resp.body?.bytes() ?: return@use null
                if (bytes.size < 200) return@use null
                file.writeBytes(bytes)
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            }
        }.getOrNull()
    }
}

private fun lonToTileXDouble(lon: Double, z: Int): Double = ((lon + 180.0) / 360.0) * (1 shl z)
private fun latToTileYDouble(lat: Double, z: Int): Double {
    val safeLat = lat.coerceIn(-85.0, 85.0)
    val rad = safeLat * PI / 180.0
    return (1.0 - asinh(tan(rad)) / PI) / 2.0 * (1 shl z)
}
private fun tileXToLon(x: Double, z: Int): Double = x / (1 shl z) * 360.0 - 180.0
private fun tileYToLat(y: Double, z: Int): Double {
    val n = PI - 2.0 * PI * y / (1 shl z)
    return 180.0 / PI * atan(sinh(n))
}

/**
 * Giant reactive live-terrain map overlay with zero API keys, zero Firebase, local tile caching,
 * saved GPS breadcrumb trail, and delicate translucent wire-mesh pathway lighting that highlights
 * real TX/RX data pulses without obscuring Earth terrain.
 */
@Composable
fun LiveTerrainMapCanvas(
    hardwareTelemetry: HardwareMeshSnapshot,
    meshState: OfflineMeshState,
    pulsePhase: Float,
    modifier: Modifier = Modifier,
    airGapped: Boolean = false
) {
    val context = LocalContext.current
    val accents = LocalRoleAccents.current

    var zoom by remember { mutableIntStateOf(if (hardwareTelemetry.hasGpsFix) 11 else 3) }
    var showTerrain by remember { mutableStateOf(true) }
    // Offline-first: never hit external map tile servers unless the user explicitly opts in AND Air-Gap is OFF.
    var allowRemoteTiles by remember { mutableStateOf(false) }
    val remoteFetchActive = allowRemoteTiles && !airGapped
    var centerLat by remember {
        mutableDoubleStateOf(if (hardwareTelemetry.hasGpsFix) hardwareTelemetry.latitude else 24.0)
    }
    var centerLon by remember {
        mutableDoubleStateOf(if (hardwareTelemetry.hasGpsFix) hardwareTelemetry.longitude else -40.0)
    }
    var hasAutoCentered by remember { mutableStateOf(hardwareTelemetry.hasGpsFix) }
    LaunchedEffect(hardwareTelemetry.hasGpsFix, hardwareTelemetry.latitude, hardwareTelemetry.longitude) {
        if (hardwareTelemetry.hasGpsFix && !hasAutoCentered) {
            centerLat = hardwareTelemetry.latitude
            centerLon = hardwareTelemetry.longitude
            if (zoom < 10) zoom = 11
            hasAutoCentered = true
        }
    }

    val tileBitmaps = remember { mutableStateMapOf<String, Bitmap>() }
    val centerTX = lonToTileXDouble(centerLon, zoom)
    val centerTY = latToTileYDouble(centerLat, zoom)
    val maxTile = (1 shl zoom)
    val baseTX = floor(centerTX).toInt()
    val baseTY = floor(centerTY).toInt()

    // Offline-first tile window: reads local cache immediately; fetches remotely only when explicitly opted in.
    LaunchedEffect(showTerrain, remoteFetchActive, zoom, baseTX, baseTY) {
        if (!showTerrain) return@LaunchedEffect
        for (dy in -1..1) {
            for (dx in -2..2) {
                val ty = baseTY + dy
                if (ty < 0 || ty >= maxTile) continue
                val tx = ((baseTX + dx) % maxTile + maxTile) % maxTile
                val key = "${zoom}_${tx}_${ty}"
                if (!tileBitmaps.containsKey(key) || remoteFetchActive) {
                    val bmp = SlippyTileCache.fetchTile(
                        cacheDir = context.cacheDir,
                        z = zoom,
                        x = tx,
                        y = ty,
                        allowRemote = remoteFetchActive
                    )
                    if (bmp != null) {
                        tileBitmaps[key] = bmp
                    }
                }
            }
        }
    }

    val nowMs = System.currentTimeMillis()
    val freshPulses = remember(meshState.recentPulses, pulsePhase) {
        meshState.recentPulses.filter { (nowMs - it.timestampMs) < 7_000L }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(320.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xFF0A1924))
            .pointerInput(zoom) {
                detectDragGestures { change, dragAmount ->
                    change.consume()
                    val tilePx = 256.0
                    val nextTX = lonToTileXDouble(centerLon, zoom) - dragAmount.x / tilePx
                    val nextTY = (latToTileYDouble(centerLat, zoom) - dragAmount.y / tilePx)
                        .coerceIn(0.5, maxTile - 0.5)
                    centerLon = ((tileXToLon(nextTX, zoom) + 540.0) % 360.0) - 180.0
                    centerLat = tileYToLat(nextTY, zoom).coerceIn(-82.0, 82.0)
                }
            }
    ) {
        val localCol = accents.custom
        val trailCol = Color(0xFF4CF0B8)
        val meshCol = accents.coder
        val pulseCol = accents.main
        val peerCol = accents.reasoning

        Canvas(modifier = Modifier.fillMaxSize()) {
            val tileSizePx = 256f
            val cx = size.width / 2f
            val cy = size.height / 2f

            fun latLonToScreen(lat: Double, lon: Double): Offset {
                val tx = lonToTileXDouble(lon, zoom)
                var dx = tx - centerTX
                if (dx > maxTile / 2.0) dx -= maxTile
                if (dx < -maxTile / 2.0) dx += maxTile
                val dy = latToTileYDouble(lat, zoom) - centerTY
                return Offset(cx + (dx * tileSizePx).toFloat(), cy + (dy * tileSizePx).toFloat())
            }

            // 1. Live OpenTopoMap terrain layer (kept crisp, never obscured!)
            if (showTerrain) {
                for (dy in -2..2) {
                    for (dx in -3..3) {
                        val ty = baseTY + dy
                        if (ty < 0 || ty >= maxTile) continue
                        val tx = ((baseTX + dx) % maxTile + maxTile) % maxTile
                        val bmp = tileBitmaps["${zoom}_${tx}_${ty}"] ?: continue
                        val left = cx + ((baseTX + dx) - centerTX).toFloat() * tileSizePx
                        val top = cy + (ty - centerTY).toFloat() * tileSizePx
                        drawImage(
                            image = bmp.asImageBitmap(),
                            dstOffset = IntOffset(left.toInt(), top.toInt()),
                            dstSize = IntSize(tileSizePx.toInt() + 1, tileSizePx.toInt() + 1),
                            alpha = 0.88f
                        )
                    }
                }
            }

            // 2. Delicate subtle wireframe graticule so mesh geometry reads clearly over Earth
            val gridAlpha = if (showTerrain && tileBitmaps.isNotEmpty()) 0.14f else 0.22f
            val gridStep = 128f
            var gx = (cx % gridStep)
            while (gx < size.width) {
                drawLine(meshCol.copy(alpha = gridAlpha), Offset(gx, 0f), Offset(gx, size.height), strokeWidth = 1f)
                gx += gridStep
            }
            var gy = (cy % gridStep)
            while (gy < size.height) {
                drawLine(meshCol.copy(alpha = gridAlpha), Offset(0f, gy), Offset(size.width, gy), strokeWidth = 1f)
                gy += gridStep
            }

            // 3. Saved GPS breadcrumb trail (real device waypoints only)
            val trail = hardwareTelemetry.savedTrail
            if (trail.size >= 2) {
                val path = Path()
                trail.forEachIndexed { idx, pt ->
                    val sp = latLonToScreen(pt.latitude, pt.longitude)
                    if (idx == 0) path.moveTo(sp.x, sp.y) else path.lineTo(sp.x, sp.y)
                }
                drawPath(path, color = trailCol.copy(alpha = 0.80f), style = Stroke(width = 3.2f))
                trail.forEach { pt ->
                    val sp = latLonToScreen(pt.latitude, pt.longitude)
                    if (pt.label.isNotBlank()) {
                        drawCircle(color = trailCol, radius = 5.5f, center = sp)
                        drawCircle(color = Color.White, radius = 2f, center = sp)
                    } else {
                        drawCircle(color = trailCol.copy(alpha = 0.65f), radius = 3f, center = sp)
                    }
                }
            }

            // 4. Local device anchor node (real GPS fix if available)
            val localAnchor = if (hardwareTelemetry.hasGpsFix) {
                latLonToScreen(hardwareTelemetry.latitude, hardwareTelemetry.longitude)
            } else Offset(cx, cy)

            val hasActiveTx = freshPulses.any { it.direction == "TX" }
            val hasActiveRx = freshPulses.any { it.direction == "RX" }

            // 5. Real wire-mesh peer nodes & translucent pathway arcs
            val peerScreenPts = mutableMapOf<String, Offset>()
            meshState.peers.forEachIndexed { idx, peer ->
                val decoded = MeshSecurityAndGeo.decodeGeohashCenter(peer.geohash)
                val pt = if (decoded != null) {
                    latLonToScreen(decoded.first, decoded.second)
                } else {
                    val ang = (idx * 1.3 + 0.5)
                    Offset(localAnchor.x + (cos(ang) * 76.0).toFloat(), localAnchor.y + (sin(ang) * 62.0).toFloat())
                }
                peerScreenPts[peer.peerId] = pt

                val peerHot = freshPulses.any { it.fromPeerId == peer.peerId || it.toPeerId == peer.peerId }
                val edgeAlpha = if (peerHot) 0.88f else 0.42f
                val edgeCol = if (peerHot) pulseCol else meshCol
                drawLine(
                    color = edgeCol.copy(alpha = edgeAlpha),
                    start = localAnchor,
                    end = pt,
                    strokeWidth = if (peerHot) 2.8f else 1.5f
                )

                // Traveling luminous data dot ONLY when real packet traffic occurred recently
                if (peerHot || hasActiveTx) {
                    val txOut = hasActiveTx && !peerHot
                    val t = if (txOut) pulsePhase else (1f - pulsePhase)
                    val dot = Offset(
                        localAnchor.x + (pt.x - localAnchor.x) * t,
                        localAnchor.y + (pt.y - localAnchor.y) * t
                    )
                    drawCircle(color = pulseCol.copy(alpha = 0.92f), radius = 4.6f, center = dot)
                    drawCircle(color = Color.White, radius = 2f, center = dot)
                }

                // Peer node dot with subtle luminous halo
                drawCircle(
                    color = peerCol.copy(alpha = if (peerHot) 0.55f else 0.25f),
                    radius = if (peerHot) 12f + pulsePhase * 8f else 9f,
                    center = pt,
                    style = Stroke(width = 1.6f)
                )
                drawCircle(color = peerCol, radius = 5.5f, center = pt)
                drawCircle(color = Color.White, radius = 1.8f, center = pt)
            }

            // Local node beacon lights up brighter on live TX/RX
            val ringRadius = (if (hasActiveTx || hasActiveRx) 14f else 9f) + pulsePhase * (if (hasActiveTx || hasActiveRx) 26f else 18f)
            drawCircle(
                color = (if (hasActiveTx) pulseCol else localCol).copy(alpha = (1f - pulsePhase).coerceIn(0.08f, 0.72f)),
                radius = ringRadius,
                center = localAnchor,
                style = Stroke(width = if (hasActiveTx || hasActiveRx) 2.8f else 1.8f)
            )
            drawCircle(color = localCol, radius = 7f, center = localAnchor)
            drawCircle(color = Color.White, radius = 2.4f, center = localAnchor)
        }

        // Top-left live status badge
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.78f),
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(8.dp)
        ) {
            Text(
                text = buildString {
                    append(if (freshPulses.isNotEmpty()) "LIVE · ${freshPulses.size} pulse" else "MESH · ${1 + meshState.peers.size} node")
                    append(" · ${hardwareTelemetry.savedTrail.size} GPS pts")
                },
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        // Right-side map controls (48.dp touch targets!)
        Column(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(4.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surface.copy(alpha = 0.78f)) {
                IconButton(onClick = { zoom = (zoom + 1).coerceAtMost(16) }, modifier = Modifier.testTag("terrain_zoom_in")) {
                    Icon(Icons.Filled.Add, contentDescription = "Zoom in", modifier = Modifier.size(20.dp))
                }
            }
            Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surface.copy(alpha = 0.78f)) {
                IconButton(onClick = { zoom = (zoom - 1).coerceAtLeast(2) }, modifier = Modifier.testTag("terrain_zoom_out")) {
                    Icon(Icons.Filled.Remove, contentDescription = "Zoom out", modifier = Modifier.size(20.dp))
                }
            }
            Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surface.copy(alpha = 0.78f)) {
                IconButton(
                    onClick = { showTerrain = !showTerrain },
                    modifier = Modifier.testTag("terrain_toggle_layer")
                ) {
                    Icon(
                        Icons.Filled.Layers,
                        contentDescription = "Toggle terrain tiles",
                        tint = if (showTerrain) accents.custom else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            if (hardwareTelemetry.hasGpsFix) {
                Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surface.copy(alpha = 0.78f)) {
                    IconButton(
                        onClick = {
                            centerLat = hardwareTelemetry.latitude
                            centerLon = hardwareTelemetry.longitude
                            if (zoom < 12) zoom = 13
                        },
                        modifier = Modifier.testTag("terrain_recenter")
                    ) {
                        Icon(Icons.Filled.MyLocation, contentDescription = "Recenter on GPS", tint = accents.coder, modifier = Modifier.size(20.dp))
                    }
                }
            }
        }

        // Bottom attribution pill (honest OpenTopoMap / OSM credit)
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.70f),
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(6.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Icon(Icons.Filled.Place, contentDescription = null, modifier = Modifier.size(12.dp), tint = accents.custom)
                Text(
                    text = when {
                        !showTerrain -> "Wireframe offline mode"
                        airGapped -> "Air-Gap · cached local tiles only"
                        remoteFetchActive -> "© OpenTopoMap / OSM · caching locally"
                        else -> "Offline-first · cached tiles only"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
        }

        // Bottom-right explicit opt-in toggle for remote terrain tile caching (48.dp touch target)
        Surface(
            onClick = { if (!airGapped) allowRemoteTiles = !allowRemoteTiles },
            enabled = !airGapped,
            shape = RoundedCornerShape(10.dp),
            color = if (remoteFetchActive) accents.custom.copy(alpha = 0.22f) else MaterialTheme.colorScheme.surface.copy(alpha = 0.78f),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(6.dp)
                .heightIn(min = 48.dp)
                .testTag("terrain_remote_tiles_toggle")
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(
                    text = when {
                        airGapped -> "Air-Gap"
                        remoteFetchActive -> "Tiles: Net+Cache"
                        else -> "Tiles: Offline"
                    },
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = if (remoteFetchActive) accents.custom else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    maxLines = 1
                )
            }
        }
    }
}
