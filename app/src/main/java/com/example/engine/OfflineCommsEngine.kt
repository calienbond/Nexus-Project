package com.example.engine

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

enum class CommMessageKind(val code: String, val label: String) {
    TEXT("TXT", "Text"),
    VOICE_NOTE("VOX", "Voice"),
    PHOTO_CARD("IMG", "Photo"),
    TALK_RING("RNG", "Talk Ping"),
    INVITE("INV", "Invite"),
    FRIEND_ACCEPT("ACC", "Accepted"),
    VIDEO_LINK("VID", "Video Call");

    companion object {
        fun fromCode(code: String): CommMessageKind =
            entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: TEXT
    }
}

data class FriendContact(
    val id: String,
    val displayName: String,
    val peerId: String,
    val coarseGeohash: String = "",
    val transportLabel: String = "Offline Mesh",
    val note: String = "",
    val avatarPath: String? = null,
    val addedAtMs: Long = System.currentTimeMillis(),
    val lastSeenMs: Long = 0L,
    val isVerified: Boolean = false
)

data class CommMessage(
    val id: String,
    val friendId: String, // "broadcast" for nearby room, or FriendContact.id
    val fromLabel: String,
    val isOutgoing: Boolean,
    val kind: CommMessageKind,
    val body: String,
    val localMediaPath: String? = null,
    val transport: String = MeshTransport.LAN_UDP.label,
    val timestampMs: Long = System.currentTimeMillis()
)

enum class PlanGoalStatus(val label: String) {
    PLANNED("Planned"),
    ACTIVE("Active"),
    DONE("Done");

    fun next(): PlanGoalStatus = when (this) {
        PLANNED -> ACTIVE
        ACTIVE -> DONE
        DONE -> PLANNED
    }
}

data class PlannerItem(
    val id: String,
    val title: String,
    val detail: String = "",
    val status: PlanGoalStatus = PlanGoalStatus.PLANNED,
    val priority: Int = 2, // 1 = High, 2 = Normal, 3 = Later
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis()
)

data class LocalUpdateRecord(
    val versionLabel: String,
    val appliedAtMs: Long,
    val summary: String,
    val sha256: String
)

data class ParsedCommPayload(
    val kind: CommMessageKind,
    val targetPeerId: String,
    val body: String
)

data class ParsedConfigUpdateBundle(
    val versionLabel: String,
    val summary: String,
    val sha256: String,
    val customEquations: CustomTuningEquations?,
    val plannerTitles: List<String>
)

data class PendingFriendRequest(
    val id: String,
    val peerId: String,
    val displayName: String,
    val coarseGeohash: String = "",
    val transportLabel: String = MeshTransport.LAN_UDP.label,
    val note: String = "",
    val timestampMs: Long = System.currentTimeMillis()
)

data class OfflineCommsState(
    val localDisplayName: String = "Nexus Node",
    val localAvatarPath: String? = null,
    val localBannerPath: String? = null,
    val localBannerMessage: String = "",
    val localBannerEmoji: String = "",
    val localBio: String = "",
    val localPronouns: String = "",
    val localLocationLabel: String = "",
    val localInterests: String = "",
    val localLinks: String = "",
    val localThemeHue: Int = 0,
    val selectedFriendId: String = BROADCAST_ROOM_ID,
    val sameAreaOnly: Boolean = false,
    val friends: List<FriendContact> = emptyList(),
    val pendingRequests: List<PendingFriendRequest> = emptyList(),
    val declinedPeerIds: Set<String> = emptySet(),
    val messages: List<CommMessage> = emptyList(),
    val plannerItems: List<PlannerItem> = emptyList(),
    val updateHistory: List<LocalUpdateRecord> = emptyList(),
    val lastUpdateCheckMs: Long = 0L,
    val lastUpdateNote: String = "Ready for local self-check & .nexus-update.json config bundles."
) {
    companion object {
        const val BROADCAST_ROOM_ID = "nearby_broadcast"
    }
}

/**
 * 100% offline-first Friends, Talk/Text/Photo Comms, Local Area Peer Filter,
 * Local Task Planner, and Play-policy-compliant Config Self-Updater.
 *
 * Strictly zero fabricated users, zero dynamic code loading (.dex/.so/.jar),
 * and zero invasive permissions (delegates media/camera/dialer to Android Intents).
 */
object OfflineCommsEngine {
    const val WIRE_PREFIX = "NEXUS_COMM|"
    private const val STORE_FILE = "offline_comms_state.json"
    private const val MAX_MESSAGES = 160
    private const val MAX_HISTORY = 24
    private const val UPDATE_MAGIC = "NEXUS_UPDATE_1"

    fun encodeWirePayload(
        kind: CommMessageKind,
        targetPeerId: String,
        body: String
    ): String {
        val safeTarget = targetPeerId.replace("|", "_").take(24).ifBlank { "*" }
        val safeBody = body.replace("\n", " ").replace("|", "/").take(180)
        return "$WIRE_PREFIX${kind.code}|$safeTarget|$safeBody"
    }

    fun decodeWirePayload(raw: String): ParsedCommPayload? {
        if (!raw.startsWith(WIRE_PREFIX)) return null
        val rest = raw.removePrefix(WIRE_PREFIX)
        val firstBar = rest.indexOf('|')
        if (firstBar <= 0) return null
        val secondBar = rest.indexOf('|', firstBar + 1)
        if (secondBar <= firstBar) return null
        val kindCode = rest.substring(0, firstBar)
        val target = rest.substring(firstBar + 1, secondBar)
        val body = rest.substring(secondBar + 1)
        return ParsedCommPayload(
            kind = CommMessageKind.fromCode(kindCode),
            targetPeerId = target,
            body = body
        )
    }

    /**
     * Filters discovered real mesh peers by coarse base32 geohash cell (precision 3 or 4).
     * Never exposes exact coordinates; when local geohash is unavailable, returns all real peers.
     */
    fun filterNearbyPeers(
        peers: List<MeshPeer>,
        localCoarseGeohash: String,
        sameAreaOnly: Boolean
    ): List<MeshPeer> {
        if (!sameAreaOnly || localCoarseGeohash.length < 3) return peers
        val cellPrefix = localCoarseGeohash.take(3).lowercase()
        return peers.filter { peer ->
            peer.geohash.isNotBlank() && peer.geohash.lowercase().startsWith(cellPrefix)
        }
    }

    fun sameAreaMatch(localGeohash: String, peerGeohash: String): Boolean {
        if (localGeohash.length < 3 || peerGeohash.length < 3) return false
        return peerGeohash.lowercase().startsWith(localGeohash.take(3).lowercase())
    }

    fun upsertFriend(
        current: List<FriendContact>,
        candidate: FriendContact
    ): List<FriendContact> {
        val byPeer = current.indexOfFirst {
            it.peerId.equals(candidate.peerId, ignoreCase = true) && candidate.peerId.isNotBlank()
        }
        return if (byPeer >= 0) {
            val prev = current[byPeer]
            val merged = prev.copy(
                displayName = candidate.displayName.ifBlank { prev.displayName },
                coarseGeohash = candidate.coarseGeohash.ifBlank { prev.coarseGeohash },
                transportLabel = candidate.transportLabel.ifBlank { prev.transportLabel },
                note = candidate.note.ifBlank { prev.note },
                avatarPath = candidate.avatarPath ?: prev.avatarPath,
                lastSeenMs = maxOf(prev.lastSeenMs, candidate.lastSeenMs),
                isVerified = prev.isVerified || candidate.isVerified
            )
            current.toMutableList().also { it[byPeer] = merged }
        } else {
            listOf(candidate) + current
        }
    }

    fun appendMessage(
        current: List<CommMessage>,
        msg: CommMessage
    ): List<CommMessage> {
        if (current.any { it.id == msg.id }) return current
        return (current + msg).takeLast(MAX_MESSAGES)
    }

    fun enqueuePendingRequest(
        state: OfflineCommsState,
        req: PendingFriendRequest
    ): OfflineCommsState {
        if (req.peerId in state.declinedPeerIds) return state
        if (state.friends.any { it.peerId.equals(req.peerId, ignoreCase = true) }) return state
        if (state.pendingRequests.any { it.peerId.equals(req.peerId, ignoreCase = true) }) return state
        return state.copy(pendingRequests = listOf(req) + state.pendingRequests)
    }

    fun acceptPendingRequest(
        state: OfflineCommsState,
        requestId: String
    ): Pair<OfflineCommsState, FriendContact?> {
        val req = state.pendingRequests.firstOrNull { it.id == requestId } ?: return state to null
        val friend = FriendContact(
            id = "fr_${req.peerId.take(8)}",
            displayName = req.displayName.ifBlank { "Friend" },
            peerId = req.peerId,
            coarseGeohash = req.coarseGeohash,
            transportLabel = req.transportLabel,
            note = req.note,
            lastSeenMs = req.timestampMs,
            isVerified = true
        )
        val next = state.copy(
            friends = upsertFriend(state.friends, friend),
            pendingRequests = state.pendingRequests.filterNot { it.id == requestId },
            declinedPeerIds = state.declinedPeerIds - req.peerId,
            selectedFriendId = friend.id
        )
        return next to friend
    }

    fun declinePendingRequest(
        state: OfflineCommsState,
        requestId: String
    ): OfflineCommsState {
        val req = state.pendingRequests.firstOrNull { it.id == requestId } ?: return state
        return state.copy(
            pendingRequests = state.pendingRequests.filterNot { it.id == requestId },
            declinedPeerIds = state.declinedPeerIds + req.peerId
        )
    }

    fun buildInviteJson(
        localDisplayName: String,
        localPeerId: String,
        coarseGeohash: String,
        nexusHash: String
    ): String {
        return JSONObject().apply {
            put("magic", "LF_NEXUS_1")
            put("id", "inv_${UUID.randomUUID().toString().take(8)}")
            put("from", localPeerId)
            put("label", localDisplayName.ifBlank { "Nexus Node" })
            put("transport", MeshTransport.FILE_RELAY.label)
            put("hash", nexusHash)
            put("swarmR", 0.5)
            put("geo", coarseGeohash.take(4))
            put("payload", encodeWirePayload(CommMessageKind.INVITE, "*", "Add me on Nexus offline comms"))
            put("ts", System.currentTimeMillis())
        }.toString(2)
    }

    fun exportInviteFile(
        context: Context,
        localDisplayName: String,
        localPeerId: String,
        coarseGeohash: String,
        nexusHash: String
    ): Result<File> = runCatching {
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        val file = File(dir, "nexus_friend_${localPeerId.take(8)}.nexus.json")
        AtomicFileStore.writeTextAtomic(
            file,
            buildInviteJson(localDisplayName, localPeerId, coarseGeohash, nexusHash),
            Charsets.UTF_8
        ).getOrThrow()
        file
    }

    fun shareFileViaSheet(context: Context, file: File, mimeType: String, title: String): Result<Unit> = runCatching {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, file.name)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(send, title).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        })
    }

    fun buildConfigUpdateBundleJson(
        versionLabel: String,
        summary: String,
        customEquations: CustomTuningEquations,
        plannerItems: List<PlannerItem>
    ): String {
        val payloadObj = JSONObject().apply {
            put("version", versionLabel)
            put("summary", summary)
            put("equations", JSONObject().apply {
                put("enabled", customEquations.enabled)
                put("temperatureExpr", customEquations.temperatureExpr)
                put("repeatPenaltyExpr", customEquations.repeatPenaltyExpr)
                put("maxTokensExpr", customEquations.maxTokensExpr)
            })
            val titles = JSONArray()
            plannerItems.take(12).forEach { titles.put(it.title) }
            put("plannerTitles", titles)
        }
        val bodyStr = payloadObj.toString()
        val digest = MeshSecurityAndGeo.sha256Hex(bodyStr, 64)
        return JSONObject().apply {
            put("magic", UPDATE_MAGIC)
            put("sha256", digest)
            put("body", bodyStr)
        }.toString(2)
    }

    fun parseConfigUpdateBundle(raw: String): Result<ParsedConfigUpdateBundle> = runCatching {
        val root = JSONObject(raw)
        require(root.optString("magic") == UPDATE_MAGIC) { "Not a valid .nexus-update.json bundle" }
        val declaredSha = root.optString("sha256")
        val bodyStr = root.optString("body")
        require(bodyStr.isNotBlank()) { "Empty config update payload" }
        val actualSha = MeshSecurityAndGeo.sha256Hex(bodyStr, 64)
        require(declaredSha.isNotBlank() && declaredSha.equals(actualSha, ignoreCase = true)) {
            "SHA-256 verification failed — bundle may be corrupted or modified"
        }
        val body = JSONObject(bodyStr)
        val eqObj = body.optJSONObject("equations")
        val equations = eqObj?.let {
            CustomTuningEquations(
                enabled = it.optBoolean("enabled", false),
                temperatureExpr = it.optString("temperatureExpr", CustomTuningEquations().temperatureExpr),
                repeatPenaltyExpr = it.optString("repeatPenaltyExpr", CustomTuningEquations().repeatPenaltyExpr),
                maxTokensExpr = it.optString("maxTokensExpr", CustomTuningEquations().maxTokensExpr)
            )
        }
        val titles = mutableListOf<String>()
        val arr = body.optJSONArray("plannerTitles")
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val t = arr.optString(i).trim()
                if (t.isNotBlank()) titles += t
            }
        }
        ParsedConfigUpdateBundle(
            versionLabel = body.optString("version", "bundle").take(32),
            summary = body.optString("summary", "Imported verified config bundle").take(160),
            sha256 = actualSha.take(16),
            customEquations = equations,
            plannerTitles = titles
        )
    }

    fun save(context: Context, state: OfflineCommsState) {
        runCatching {
            val root = JSONObject().apply {
                put("localDisplayName", state.localDisplayName)
                if (!state.localAvatarPath.isNullOrBlank()) put("localAvatarPath", state.localAvatarPath)
                if (!state.localBannerPath.isNullOrBlank()) put("localBannerPath", state.localBannerPath)
                put("localBannerMessage", state.localBannerMessage)
                put("localBannerEmoji", state.localBannerEmoji)
                put("localBio", state.localBio)
                put("localPronouns", state.localPronouns)
                put("localLocationLabel", state.localLocationLabel)
                put("localInterests", state.localInterests)
                put("localLinks", state.localLinks)
                put("localThemeHue", state.localThemeHue)
                put("selectedFriendId", state.selectedFriendId)
                put("sameAreaOnly", state.sameAreaOnly)
                put("lastUpdateCheckMs", state.lastUpdateCheckMs)
                put("lastUpdateNote", state.lastUpdateNote)
                put("friends", JSONArray().apply {
                    state.friends.forEach { f ->
                        put(JSONObject().apply {
                            put("id", f.id)
                            put("displayName", f.displayName)
                            put("peerId", f.peerId)
                            put("coarseGeohash", f.coarseGeohash)
                            put("transportLabel", f.transportLabel)
                            put("note", f.note)
                            if (!f.avatarPath.isNullOrBlank()) put("avatarPath", f.avatarPath)
                            put("addedAtMs", f.addedAtMs)
                            put("lastSeenMs", f.lastSeenMs)
                            put("isVerified", f.isVerified)
                        })
                    }
                })
                put("pendingRequests", JSONArray().apply {
                    state.pendingRequests.forEach { r ->
                        put(JSONObject().apply {
                            put("id", r.id)
                            put("peerId", r.peerId)
                            put("displayName", r.displayName)
                            put("coarseGeohash", r.coarseGeohash)
                            put("transportLabel", r.transportLabel)
                            put("note", r.note)
                            put("timestampMs", r.timestampMs)
                        })
                    }
                })
                put("declinedPeerIds", JSONArray().apply {
                    state.declinedPeerIds.forEach { put(it) }
                })
                put("messages", JSONArray().apply {
                    state.messages.takeLast(MAX_MESSAGES).forEach { m ->
                        put(JSONObject().apply {
                            put("id", m.id)
                            put("friendId", m.friendId)
                            put("fromLabel", m.fromLabel)
                            put("isOutgoing", m.isOutgoing)
                            put("kind", m.kind.code)
                            put("body", m.body)
                            if (!m.localMediaPath.isNullOrBlank()) put("localMediaPath", m.localMediaPath)
                            put("transport", m.transport)
                            put("timestampMs", m.timestampMs)
                        })
                    }
                })
                put("plannerItems", JSONArray().apply {
                    state.plannerItems.forEach { p ->
                        put(JSONObject().apply {
                            put("id", p.id)
                            put("title", p.title)
                            put("detail", p.detail)
                            put("status", p.status.name)
                            put("priority", p.priority)
                            put("createdAtMs", p.createdAtMs)
                            put("updatedAtMs", p.updatedAtMs)
                        })
                    }
                })
                put("updateHistory", JSONArray().apply {
                    state.updateHistory.take(MAX_HISTORY).forEach { u ->
                        put(JSONObject().apply {
                            put("versionLabel", u.versionLabel)
                            put("appliedAtMs", u.appliedAtMs)
                            put("summary", u.summary)
                            put("sha256", u.sha256)
                        })
                    }
                })
            }
            AtomicFileStore.writeTextAtomic(File(context.filesDir, STORE_FILE), root.toString(), Charsets.UTF_8)
        }
    }

    fun load(context: Context): OfflineCommsState = runCatching {
        val f = File(context.filesDir, STORE_FILE)
        val raw = AtomicFileStore.readTextValidated(f, Charsets.UTF_8) {
            AtomicFileStore.looksLikeCompleteJson(it)
        }.content ?: return OfflineCommsState()
        val root = JSONObject(raw)
        val friends = mutableListOf<FriendContact>()
        root.optJSONArray("friends")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                friends += FriendContact(
                    id = o.optString("id", UUID.randomUUID().toString().take(8)),
                    displayName = o.optString("displayName", "Friend"),
                    peerId = o.optString("peerId", ""),
                    coarseGeohash = o.optString("coarseGeohash", ""),
                    transportLabel = o.optString("transportLabel", "Offline Mesh"),
                    note = o.optString("note", ""),
                    avatarPath = o.optString("avatarPath").takeIf { it.isNotBlank() },
                    addedAtMs = o.optLong("addedAtMs", 0L),
                    lastSeenMs = o.optLong("lastSeenMs", 0L),
                    isVerified = o.optBoolean("isVerified", false)
                )
            }
        }
        val messages = mutableListOf<CommMessage>()
        root.optJSONArray("messages")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                messages += CommMessage(
                    id = o.optString("id", UUID.randomUUID().toString().take(10)),
                    friendId = o.optString("friendId", OfflineCommsState.BROADCAST_ROOM_ID),
                    fromLabel = o.optString("fromLabel", "Peer"),
                    isOutgoing = o.optBoolean("isOutgoing", false),
                    kind = CommMessageKind.fromCode(o.optString("kind", "TXT")),
                    body = o.optString("body", ""),
                    localMediaPath = o.optString("localMediaPath").takeIf { it.isNotBlank() },
                    transport = o.optString("transport", MeshTransport.LAN_UDP.label),
                    timestampMs = o.optLong("timestampMs", 0L)
                )
            }
        }
        val planner = mutableListOf<PlannerItem>()
        root.optJSONArray("plannerItems")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val status = runCatching { PlanGoalStatus.valueOf(o.optString("status", "PLANNED")) }
                    .getOrDefault(PlanGoalStatus.PLANNED)
                planner += PlannerItem(
                    id = o.optString("id", UUID.randomUUID().toString().take(8)),
                    title = o.optString("title", "Task"),
                    detail = o.optString("detail", ""),
                    status = status,
                    priority = o.optInt("priority", 2).coerceIn(1, 3),
                    createdAtMs = o.optLong("createdAtMs", 0L),
                    updatedAtMs = o.optLong("updatedAtMs", 0L)
                )
            }
        }
        val history = mutableListOf<LocalUpdateRecord>()
        root.optJSONArray("updateHistory")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                history += LocalUpdateRecord(
                    versionLabel = o.optString("versionLabel", "v7.0"),
                    appliedAtMs = o.optLong("appliedAtMs", 0L),
                    summary = o.optString("summary", ""),
                    sha256 = o.optString("sha256", "")
                )
            }
        }
        val pending = mutableListOf<PendingFriendRequest>()
        root.optJSONArray("pendingRequests")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                pending += PendingFriendRequest(
                    id = o.optString("id", UUID.randomUUID().toString().take(8)),
                    peerId = o.optString("peerId", ""),
                    displayName = o.optString("displayName", "Peer"),
                    coarseGeohash = o.optString("coarseGeohash", ""),
                    transportLabel = o.optString("transportLabel", MeshTransport.LAN_UDP.label),
                    note = o.optString("note", ""),
                    timestampMs = o.optLong("timestampMs", 0L)
                )
            }
        }
        val declined = mutableSetOf<String>()
        root.optJSONArray("declinedPeerIds")?.let { arr ->
            for (i in 0 until arr.length()) {
                val id = arr.optString(i)
                if (id.isNotBlank()) declined += id
            }
        }
        OfflineCommsState(
            localDisplayName = root.optString("localDisplayName", "Nexus Node"),
            localAvatarPath = root.optString("localAvatarPath").takeIf { it.isNotBlank() },
            localBannerPath = root.optString("localBannerPath").takeIf { it.isNotBlank() },
            localBannerMessage = root.optString("localBannerMessage", ""),
            localBannerEmoji = root.optString("localBannerEmoji", ""),
            localBio = root.optString("localBio", ""),
            localPronouns = root.optString("localPronouns", ""),
            localLocationLabel = root.optString("localLocationLabel", ""),
            localInterests = root.optString("localInterests", ""),
            localLinks = root.optString("localLinks", ""),
            localThemeHue = root.optInt("localThemeHue", 0).coerceIn(0, 5),
            selectedFriendId = root.optString("selectedFriendId", OfflineCommsState.BROADCAST_ROOM_ID),
            sameAreaOnly = root.optBoolean("sameAreaOnly", false),
            friends = friends,
            pendingRequests = pending,
            declinedPeerIds = declined,
            messages = messages,
            plannerItems = planner,
            updateHistory = history,
            lastUpdateCheckMs = root.optLong("lastUpdateCheckMs", 0L),
            lastUpdateNote = root.optString("lastUpdateNote", OfflineCommsState().lastUpdateNote)
        )
    }.getOrDefault(OfflineCommsState())
}
