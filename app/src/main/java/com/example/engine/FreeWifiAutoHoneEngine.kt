package com.example.engine

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.util.Locale

data class FreeWifiCandidate(
    val peerId: String,
    val label: String,
    val endpoint: String,
    val transport: String,
    val hasGatewayUplink: Boolean,
    val swarmOrderR: Float,
    val packetsAccepted: Int,
    val lastSeenMs: Long,
    val score: Float
)

data class FreeWifiAutoHoneState(
    val autoHoneEnabled: Boolean = true,
    val autoConnectEnabled: Boolean = true,
    val honeIntervalSec: Int = 15,
    val honeTickCount: Int = 0,
    val lastHoneMs: Long = 0L,
    val targetSsid: String = NexusNeighborWifiEngine.DEFAULT_HOTSPOT_SSID,
    val targetPassphrase: String = NexusNeighborWifiEngine.DEFAULT_HOTSPOT_PASSPHRASE,
    val bestCandidate: FreeWifiCandidate? = null,
    val lastSetupNote: String = "Ready — auto-hone tracks real Freewifi / LAN (:47470 + :47801) beacons and auto-starts local relay when Air-Gap is OFF."
)

/**
 * Pure-Kotlin Auto-Hone, Auto-Connect & Setup engine for the Freewifi broadcast.
 * - Ranks ONLY real discovered LAN (:47470) and Neighbor Wi-Fi (:47801) peer nodes.
 * - Never invents fake peers or fabricated RSSI values.
 * - Strictly yields to Air-Gap Sanctuary (zero auto-broadcast / zero auto-connect while Air-Gapped).
 * - Honestly documents Android OS restriction: non-system apps cannot silently override global
 *   OS hotspot SSID/key or join arbitrary Wi-Fi networks without user consent; Auto-Setup prepares
 *   the "Freewifi" / "Freewifi" credentials, launches LocalOnlyHotspot + :47470/:47801/:47880, and
 *   guides one-tap System Hotspot configuration when exact custom SSID is desired.
 */
object FreeWifiAutoHoneEngine {

    private const val STORE_FILE = "freewifi_autohone_v1.json"

    fun load(context: Context): FreeWifiAutoHoneState = runCatching {
        val f = File(context.filesDir, STORE_FILE)
        if (!f.exists()) return FreeWifiAutoHoneState()
        parseJson(f.readText(Charsets.UTF_8))
    }.getOrDefault(FreeWifiAutoHoneState())

    fun save(context: Context, state: FreeWifiAutoHoneState): Boolean = runCatching {
        AtomicFileStore.writeTextAtomic(
            File(context.filesDir, STORE_FILE),
            toJson(state),
            Charsets.UTF_8
        )
        true
    }.getOrDefault(false)

    fun rankBestCandidate(
        neighborPeers: List<NeighborPeerNode>,
        lanPeers: List<MeshPeer>,
        nowMs: Long = System.currentTimeMillis()
    ): List<FreeWifiCandidate> {
        val candidates = mutableListOf<FreeWifiCandidate>()
        neighborPeers.forEach { p ->
            val ageSec = ((nowMs - p.lastSeenMs).coerceAtLeast(0L)) / 1000.0f
            val freshness = (1.0f / (1.0f + ageSec / 60.0f)).coerceIn(0f, 1f)
            val gwBonus = if (p.hasGatewayUplink) 0.35f else 0.0f
            val relBonus = (p.packetsAccepted.coerceAtMost(20) / 20.0f) * 0.25f
            val rBonus = p.swarmOrderR.coerceIn(0f, 1f) * 0.15f
            val score = (freshness * 0.45f) + gwBonus + relBonus + rBonus
            candidates += FreeWifiCandidate(
                peerId = p.peerId,
                label = p.label,
                endpoint = p.ipAddress,
                transport = "UDP :47801",
                hasGatewayUplink = p.hasGatewayUplink,
                swarmOrderR = p.swarmOrderR,
                packetsAccepted = p.packetsAccepted,
                lastSeenMs = p.lastSeenMs,
                score = score
            )
        }
        lanPeers.forEach { p ->
            if (candidates.any { it.peerId == p.peerId }) return@forEach
            val ageSec = ((nowMs - p.lastSeenMs).coerceAtLeast(0L)) / 1000.0f
            val freshness = (1.0f / (1.0f + ageSec / 60.0f)).coerceIn(0f, 1f)
            val score = (freshness * 0.45f) + 0.10f
            candidates += FreeWifiCandidate(
                peerId = p.peerId,
                label = p.label,
                endpoint = p.endpoint,
                transport = p.transport,
                hasGatewayUplink = false,
                swarmOrderR = 0.5f,
                packetsAccepted = 1,
                lastSeenMs = p.lastSeenMs,
                score = score
            )
        }
        return candidates.sortedByDescending { it.score }
    }

    fun evaluateHoneTick(
        current: FreeWifiAutoHoneState,
        neighborPeers: List<NeighborPeerNode>,
        lanPeers: List<MeshPeer>,
        airGapped: Boolean,
        nowMs: Long = System.currentTimeMillis()
    ): FreeWifiAutoHoneState {
        if (airGapped) {
            return current.copy(
                lastHoneMs = nowMs,
                lastSetupNote = "Air-Gap ON — Freewifi auto-hone & auto-connect paused."
            )
        }
        val ranked = rankBestCandidate(neighborPeers, lanPeers, nowMs)
        val best = ranked.firstOrNull()
        val note = if (best != null) {
            "Honed #${current.honeTickCount + 1}: best=${best.label} (${best.endpoint}, ${best.transport}, score=${String.format(Locale.US, "%.2f", best.score)}${if (best.hasGatewayUplink) ", 4G GW" else ""})"
        } else {
            "Honed #${current.honeTickCount + 1}: listening on :47470 & :47801 — waiting for nearby Freewifi peers."
        }
        return current.copy(
            honeTickCount = current.honeTickCount + 1,
            lastHoneMs = nowMs,
            bestCandidate = best,
            lastSetupNote = note
        )
    }

    fun buildSetupChecklist(
        autoHone: FreeWifiAutoHoneState,
        wifiState: NeighborWifiState,
        lanRunning: Boolean,
        portalRunning: Boolean,
        airGapped: Boolean
    ): String = buildString {
        appendLine("FREEWIFI AUTO-SETUP CHECKLIST")
        appendLine("  Air-Gap:     ${if (airGapped) "BLOCKED (turn off Air-Gap to broadcast)" else "OPEN (ready)"}")
        appendLine("  Target SSID: ${autoHone.targetSsid} / Key: ${autoHone.targetPassphrase}")
        appendLine("  LAN :47470:  ${if (lanRunning) "ON" else "OFF"}")
        appendLine("  UDP :47801:  ${if (wifiState.udp47801Running) "ON" else "OFF"}")
        appendLine("  Portal:47880:${if (portalRunning) " ON" else " OFF"}")
        appendLine("  Hotspot:     ${if (wifiState.hotspotActive) "LIVE (${wifiState.hotspotSsid})" else "STANDBY"}")
        appendLine("  Auto-Hone:   ${if (autoHone.autoHoneEnabled) "ON (${autoHone.honeIntervalSec}s)" else "OFF"} · ticks=${autoHone.honeTickCount}")
        appendLine("  Auto-Connect:${if (autoHone.autoConnectEnabled) " ON" else " OFF"}")
        val best = autoHone.bestCandidate
        if (best != null) {
            appendLine("  Best Peer:   ${best.label} @ ${best.endpoint} (${best.transport}, score=${String.format(Locale.US, "%.2f", best.score)})")
        } else {
            appendLine("  Best Peer:   (none heard yet — keep phones on same Wi-Fi/hotspot)")
        }
        append("  OS Note:     Non-system Android apps cannot silently set custom global hotspot SSID; copy '${autoHone.targetSsid}' into System Hotspot for exact SSID broadcast.")
    }

    fun toJson(s: FreeWifiAutoHoneState): String = JSONObject().apply {
        put("autoHoneEnabled", s.autoHoneEnabled)
        put("autoConnectEnabled", s.autoConnectEnabled)
        put("honeIntervalSec", s.honeIntervalSec)
        put("honeTickCount", s.honeTickCount)
        put("lastHoneMs", s.lastHoneMs)
        put("targetSsid", s.targetSsid)
        put("targetPassphrase", s.targetPassphrase)
        put("lastSetupNote", s.lastSetupNote)
    }.toString(2)

    fun parseJson(raw: String): FreeWifiAutoHoneState = runCatching {
        val o = JSONObject(raw)
        FreeWifiAutoHoneState(
            autoHoneEnabled = o.optBoolean("autoHoneEnabled", true),
            autoConnectEnabled = o.optBoolean("autoConnectEnabled", true),
            honeIntervalSec = o.optInt("honeIntervalSec", 15).coerceIn(5, 120),
            honeTickCount = o.optInt("honeTickCount", 0).coerceAtLeast(0),
            lastHoneMs = o.optLong("lastHoneMs", 0L),
            targetSsid = o.optString("targetSsid", NexusNeighborWifiEngine.DEFAULT_HOTSPOT_SSID),
            targetPassphrase = o.optString("targetPassphrase", NexusNeighborWifiEngine.DEFAULT_HOTSPOT_PASSPHRASE),
            lastSetupNote = o.optString("lastSetupNote", FreeWifiAutoHoneState().lastSetupNote)
        )
    }.getOrDefault(FreeWifiAutoHoneState())
}
