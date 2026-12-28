package com.example.engine

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

enum class GlobeNodeKind(val label: String) {
    LOCAL("You"),
    PEER("Peer"),
    FRIEND("Friend"),
    AI_SERVER("AI Server")
}

/**
 * Represents a stationary AI / compute server connected over local mesh or
 * self-hosted WireGuard/Yggdrasil overlay. Locations are ALWAYS coarse
 * approximate coordinates (from geohash or user-specified region cell).
 */
data class StationaryAiNode(
    val id: String = UUID.randomUUID().toString().take(8),
    val label: String,
    val endpoint: String = "",
    val modelTag: String = "GGUF / LLM Compute",
    val coarseGeohash: String = "",
    val approxLat: Double? = null,
    val approxLon: Double? = null,
    val isConnected: Boolean = false,
    val lastSeenMs: Long = 0L,
    val isSimulated: Boolean = false
)

/** Unified projection item rendered on the 3D Globe. */
data class GlobePlottedNode(
    val id: String,
    val label: String,
    val subLabel: String,
    val kind: GlobeNodeKind,
    val lat: Double,
    val lon: Double,
    val coarseGeohash: String,
    val isHot: Boolean = false,
    val isConnected: Boolean = true,
    val isSimulated: Boolean = false,
    val isExactAnchor: Boolean = false
)

/**
 * Pure-Kotlin helper & lightweight local persistence for stationary AI compute
 * nodes and unified globe node merging. Zero fabricated "live" servers: real
 * AI server nodes light up only when an advertised AI/compute peer connects or
 * the user explicitly registers a stationary endpoint.
 */
object AiStationaryNodeRegistry {
    private const val STORE_FILE = "stationary_ai_nodes.json"
    private val aiServerKeywords = listOf(
        "ai-server", "ai_server", "ai server", "aisrv",
        "vllm", "ollama", "llama.cpp", "llamacpp",
        "gguf-host", "gguf-server", "gpu-node", "gpu_node",
        "cluster", "compute-hub", "compute_hub", "inference",
        "[ai]", "stationary-ai"
    )

    fun looksLikeAiServer(label: String, transport: String = "", endpoint: String = ""): Boolean {
        val hay = "$label $transport $endpoint".lowercase()
        return aiServerKeywords.any { hay.contains(it) }
    }

    /**
     * Merges real mesh peers (:47470), neighbor Wi-Fi peers (:47801), friends
     * with coarse geohash, and registered stationary AI nodes into a deduplicated
     * list ready for 3D orthographic projection.
     */
    fun mergeGlobeNodes(
        localLat: Double,
        localLon: Double,
        meshPeers: List<MeshPeer>,
        neighborPeers: List<NeighborPeerNode>,
        friends: List<FriendContact>,
        stationaryAiNodes: List<StationaryAiNode>,
        hotPeerIds: Set<String>,
        includeSimulatedPreview: Boolean = false
    ): List<GlobePlottedNode> {
        val out = LinkedHashMap<String, GlobePlottedNode>()

        fun fallbackCoords(seedKey: String, latSpread: Double, lonSpread: Double): Pair<Double, Double> {
            val h = seedKey.hashCode()
            val ang = ((h and 0x7FFF) % 360) * (Math.PI / 180.0)
            val lat = (localLat + kotlin.math.sin(ang) * latSpread).coerceIn(-75.0, 75.0)
            val lon = (localLon + kotlin.math.cos(ang) * lonSpread).coerceIn(-178.0, 178.0)
            return lat to lon
        }

        // 1. Registered stationary AI compute nodes (light up when connected or matched to a live peer)
        val livePeerIds = meshPeers.map { it.peerId }.toSet() + neighborPeers.map { it.peerId }.toSet()
        val liveEndpoints = (meshPeers.map { it.endpoint } + neighborPeers.map { it.ipAddress })
            .filter { it.isNotBlank() }
            .toSet()

        stationaryAiNodes.forEach { ai ->
            val decoded = MeshSecurityAndGeo.decodeGeohashCenter(ai.coarseGeohash)
            val (lat, lon, exactAnchor) = when {
                ai.approxLat != null && ai.approxLon != null -> Triple(ai.approxLat, ai.approxLon, true)
                decoded != null -> Triple(decoded.first, decoded.second, true)
                else -> {
                    val fb = fallbackCoords("ai_${ai.id}_${ai.label}", 22.0, 34.0)
                    Triple(fb.first, fb.second, false)
                }
            }
            val matchedLive = ai.isConnected ||
                ai.id in livePeerIds ||
                (ai.endpoint.isNotBlank() && liveEndpoints.any { ai.endpoint.contains(it) || it.contains(ai.endpoint) })
            out["ai_${ai.id}"] = GlobePlottedNode(
                id = ai.id,
                label = ai.label,
                subLabel = if (matchedLive) "${ai.modelTag} · Connected" else "${ai.modelTag} · Standby",
                kind = GlobeNodeKind.AI_SERVER,
                lat = lat,
                lon = lon,
                coarseGeohash = ai.coarseGeohash,
                isHot = matchedLive || ai.id in hotPeerIds,
                isConnected = matchedLive,
                isSimulated = ai.isSimulated,
                isExactAnchor = exactAnchor
            )
        }

        // 2. Real LAN UDP :47470 peers (auto-classified as AI_SERVER if advertised as one)
        meshPeers.forEach { peer ->
            val decoded = MeshSecurityAndGeo.decodeGeohashCenter(peer.geohash)
            val (lat, lon) = if (decoded != null) decoded.first to decoded.second
            else fallbackCoords(peer.peerId, 14.0, 19.0)
            val isAi = looksLikeAiServer(peer.label, peer.transport, peer.endpoint)
            val key = if (isAi) "ai_peer_${peer.peerId}" else "peer_${peer.peerId}"
            out[key] = GlobePlottedNode(
                id = peer.peerId,
                label = peer.label,
                subLabel = if (isAi) "Stationary AI · :47470" else ":47470 · ${peer.transport}",
                kind = if (isAi) GlobeNodeKind.AI_SERVER else GlobeNodeKind.PEER,
                lat = lat,
                lon = lon,
                coarseGeohash = peer.geohash,
                isHot = peer.peerId in hotPeerIds,
                isConnected = true,
                isSimulated = false,
                isExactAnchor = decoded != null
            )
        }

        // 3. Real Neighbor Wi-Fi :47801 peers
        neighborPeers.forEach { peer ->
            if (out.containsKey("peer_${peer.peerId}") || out.containsKey("ai_peer_${peer.peerId}")) return@forEach
            val decoded = MeshSecurityAndGeo.decodeGeohashCenter(peer.coarseGeohash)
            val (lat, lon) = if (decoded != null) decoded.first to decoded.second
            else fallbackCoords(peer.peerId, 11.0, 15.0)
            val isAi = looksLikeAiServer(peer.label, "", peer.ipAddress)
            val key = if (isAi) "ai_peer_${peer.peerId}" else "peer_${peer.peerId}"
            out[key] = GlobePlottedNode(
                id = peer.peerId,
                label = peer.label,
                subLabel = if (isAi) "Stationary AI · :47801" else ":47801 · ${peer.ipAddress}",
                kind = if (isAi) GlobeNodeKind.AI_SERVER else GlobeNodeKind.PEER,
                lat = lat,
                lon = lon,
                coarseGeohash = peer.coarseGeohash,
                isHot = peer.peerId in hotPeerIds,
                isConnected = true,
                isSimulated = false,
                isExactAnchor = decoded != null
            )
        }

        // 4. Saved friends with a shared coarse geohash (approximate privacy cell only)
        friends.forEach { friend ->
            if (out.containsKey("peer_${friend.peerId}") || out.containsKey("ai_peer_${friend.peerId}")) return@forEach
            val decoded = MeshSecurityAndGeo.decodeGeohashCenter(friend.coarseGeohash) ?: return@forEach
            out["friend_${friend.id}"] = GlobePlottedNode(
                id = friend.id,
                label = friend.displayName,
                subLabel = "Friend · ~${friend.coarseGeohash.take(5)}",
                kind = GlobeNodeKind.FRIEND,
                lat = decoded.first,
                lon = decoded.second,
                coarseGeohash = friend.coarseGeohash,
                isHot = friend.peerId in hotPeerIds,
                isConnected = friend.lastSeenMs > 0L,
                isSimulated = false,
                isExactAnchor = true
            )
        }

        // 5. Explicit default-OFF simulated preview (clearly labeled SIMULATED, never silent)
        if (includeSimulatedPreview) {
            val previewNodes = listOf(
                GlobePlottedNode(
                    id = "sim_peer_1",
                    label = "Neighbor Node A (SIM)",
                    subLabel = "Simulated local peer",
                    kind = GlobeNodeKind.PEER,
                    lat = (localLat + 9.0).coerceIn(-70.0, 70.0),
                    lon = (localLon + 16.0).coerceIn(-175.0, 175.0),
                    coarseGeohash = "sim1",
                    isHot = true,
                    isSimulated = true
                ),
                GlobePlottedNode(
                    id = "sim_peer_2",
                    label = "Friend Cell B (SIM)",
                    subLabel = "Simulated approx. friend",
                    kind = GlobeNodeKind.FRIEND,
                    lat = (localLat - 12.0).coerceIn(-70.0, 70.0),
                    lon = (localLon - 22.0).coerceIn(-175.0, 175.0),
                    coarseGeohash = "sim2",
                    isHot = false,
                    isSimulated = true
                ),
                GlobePlottedNode(
                    id = "sim_ai_west",
                    label = "AI Hub · Oregon (SIM)",
                    subLabel = "Simulated stationary compute",
                    kind = GlobeNodeKind.AI_SERVER,
                    lat = 45.5,
                    lon = -122.6,
                    coarseGeohash = "c20fb",
                    isHot = true,
                    isConnected = true,
                    isSimulated = true,
                    isExactAnchor = true
                ),
                GlobePlottedNode(
                    id = "sim_ai_eu",
                    label = "AI Hub · Frankfurt (SIM)",
                    subLabel = "Simulated stationary compute",
                    kind = GlobeNodeKind.AI_SERVER,
                    lat = 50.1,
                    lon = 8.7,
                    coarseGeohash = "u0yjj",
                    isHot = true,
                    isConnected = true,
                    isSimulated = true,
                    isExactAnchor = true
                )
            )
            previewNodes.forEach { n -> out[n.id] = n }
        }

        return out.values.toList()
    }

    fun save(context: Context, nodes: List<StationaryAiNode>) {
        runCatching {
            val arr = JSONArray()
            nodes.filterNot { it.isSimulated }.forEach { n ->
                arr.put(JSONObject().apply {
                    put("id", n.id)
                    put("label", n.label)
                    put("endpoint", n.endpoint)
                    put("modelTag", n.modelTag)
                    put("geohash", n.coarseGeohash)
                    n.approxLat?.let { put("lat", it) }
                    n.approxLon?.let { put("lon", it) }
                    put("connected", n.isConnected)
                    put("lastSeenMs", n.lastSeenMs)
                })
            }
            AtomicFileStore.writeTextAtomic(File(context.filesDir, STORE_FILE), arr.toString(), Charsets.UTF_8)
        }
    }

    fun load(context: Context): List<StationaryAiNode> = runCatching {
        val f = File(context.filesDir, STORE_FILE)
        val raw = AtomicFileStore.readTextValidated(f, Charsets.UTF_8) {
            AtomicFileStore.looksLikeCompleteJson(it)
        }.content ?: return emptyList()
        val arr = JSONArray(raw)
        buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                add(
                    StationaryAiNode(
                        id = o.optString("id", UUID.randomUUID().toString().take(8)),
                        label = o.optString("label", "AI Server"),
                        endpoint = o.optString("endpoint", ""),
                        modelTag = o.optString("modelTag", "GGUF / LLM Compute"),
                        coarseGeohash = o.optString("geohash", ""),
                        approxLat = if (o.has("lat")) o.optDouble("lat") else null,
                        approxLon = if (o.has("lon")) o.optDouble("lon") else null,
                        isConnected = o.optBoolean("connected", false),
                        lastSeenMs = o.optLong("lastSeenMs", 0L),
                        isSimulated = false
                    )
                )
            }
        }
    }.getOrDefault(emptyList())
}
