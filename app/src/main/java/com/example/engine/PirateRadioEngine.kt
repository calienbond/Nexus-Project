package com.example.engine

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

enum class DjSlotMode(val label: String) {
    OVERSEER_AUTO("Free Being Overseer DJ"),
    HUMAN_TAKEOVER("Human DJ Takeover")
}

enum class WorldFileKind(val label: String) {
    TRACK("Track / Audio"),
    NOTE("Station Note"),
    STATION_ID("Station ID"),
    PLAYLIST("Playlist")
}

data class RadioTrackEntry(
    val id: String = "trk_${UUID.randomUUID().toString().take(8)}",
    val title: String,
    val artistOrAuthor: String = "Local Node",
    val uriString: String = "",
    val addedByAnonId: String = "",
    val addedAtMs: Long = System.currentTimeMillis(),
    val licensedConfirmed: Boolean = true
)

data class WorldFileContribution(
    val id: String = "wf_${UUID.randomUUID().toString().take(8)}",
    val kind: WorldFileKind,
    val title: String,
    val contentNote: String = "",
    val authorAnonId: String,
    val uriString: String = "",
    val updatedAtMs: Long = System.currentTimeMillis(),
    val deleted: Boolean = false,
    val copyrightConfirmed: Boolean = true
)

data class PirateRadioState(
    val listenEnabled: Boolean = false,
    val broadcastEnabled: Boolean = false,
    val isOnAir: Boolean = false,
    val autoplayOnLaunch: Boolean = false,
    val stationId: String = "NEXUS-FREE-01",
    val stationDisplayName: String = "",
    val djMode: DjSlotMode = DjSlotMode.OVERSEER_AUTO,
    val activeTrackId: String? = null,
    val queue: List<RadioTrackEntry> = emptyList(),
    val worldFiles: List<WorldFileContribution> = emptyList(),
    val lastAnnouncement: String = "Station off — explicit opt-in required to listen or broadcast. No autoplay.",
    val copyrightPolicyNote: String = "Own, open-licensed, or permitted content only. No built-in copyrighted catalog."
)

data class WorldFileMergeResult(
    val nextWorldFiles: List<WorldFileContribution>,
    val added: Int,
    val updated: Int,
    val removedByTombstone: Int,
    val rejectedUnauthorized: Int
)

/**
 * Pure-Kotlin Pirate Radio / Mesh Music Station & World Files library engine.
 *
 * Strict invariants:
 *  - OFF by default: `listenEnabled = false`, `broadcastEnabled = false`, `isOnAir = false`,
 *    `autoplayOnLaunch = false`. Zero popups on app entry.
 *  - Separate explicit opt-ins for listening and broadcasting.
 *  - No built-in pirated music catalog; contributors confirm rights/ownership.
 *  - World Files removal allowed only for the entry's own `authorAnonId` or explicit local user action.
 *  - Privacy: broadcasts expose anonymous rotating nodeId unless user explicitly picks a station display name.
 */
object PirateRadioEngine {
    const val PACKET_PREFIX = "RAD1|"
    private const val STORE_FILE = "pirate_radio_state.json"

    fun activeHostIdentity(state: PirateRadioState, rotatingAnonNodeId: String): String =
        state.stationDisplayName.trim().ifBlank { rotatingAnonNodeId.ifBlank { "anon-local" } }

    fun setListenEnabled(state: PirateRadioState, enabled: Boolean): PirateRadioState =
        state.copy(
            listenEnabled = enabled,
            lastAnnouncement = if (enabled) "Listening enabled (manual play only — zero autoplay)."
            else "Listening stopped."
        )

    fun setBroadcastEnabled(
        state: PirateRadioState,
        enabled: Boolean,
        isMicMuted: Boolean = false
    ): PirateRadioState {
        if (enabled && isMicMuted) {
            return state.copy(
                broadcastEnabled = false,
                isOnAir = false,
                lastAnnouncement = "Mic/audio hard-muted — unmute before going on air."
            )
        }
        val onAir = enabled && (state.activeTrackId != null || state.queue.isNotEmpty() || state.djMode == DjSlotMode.HUMAN_TAKEOVER)
        return state.copy(
            broadcastEnabled = enabled,
            isOnAir = onAir,
            lastAnnouncement = if (enabled) {
                if (onAir) "ON AIR — station ${state.stationId} broadcasting via mesh."
                else "Broadcast armed — add a licensed track or take over DJ slot to transmit."
            } else {
                "Broadcast OFF."
            }
        )
    }

    fun hardStop(state: PirateRadioState): PirateRadioState =
        state.copy(
            listenEnabled = false,
            broadcastEnabled = false,
            isOnAir = false,
            activeTrackId = null,
            lastAnnouncement = "HARD STOP — Pirate Radio silenced and off-air."
        )

    fun setDjMode(state: PirateRadioState, mode: DjSlotMode): PirateRadioState =
        state.copy(
            djMode = mode,
            lastAnnouncement = when (mode) {
                DjSlotMode.OVERSEER_AUTO -> "Free Being Overseer resumed DJ host slot."
                DjSlotMode.HUMAN_TAKEOVER -> "Human DJ took over the station deck."
            }
        )

    fun setStationDisplayName(state: PirateRadioState, displayName: String): PirateRadioState =
        state.copy(stationDisplayName = displayName.trim().take(32))

    fun enqueueTrack(
        state: PirateRadioState,
        title: String,
        artistOrAuthor: String,
        uriString: String,
        authorAnonId: String,
        licensedConfirmed: Boolean
    ): PirateRadioState {
        val cleanTitle = title.trim().take(64)
        if (cleanTitle.isEmpty() || !licensedConfirmed) return state
        val entry = RadioTrackEntry(
            title = cleanTitle,
            artistOrAuthor = artistOrAuthor.trim().ifBlank { "Local Node" }.take(40),
            uriString = uriString.trim(),
            addedByAnonId = authorAnonId,
            licensedConfirmed = true
        )
        val nextQueue = state.queue + entry
        return state.copy(
            queue = nextQueue,
            // Never auto-start listening/broadcasting when adding a track.
            lastAnnouncement = "Queued '${entry.title}' (${nextQueue.size} track(s) in deck)."
        )
    }

    fun removeTrack(state: PirateRadioState, trackId: String): PirateRadioState {
        val nextQueue = state.queue.filterNot { it.id == trackId }
        val nextActive = if (state.activeTrackId == trackId) null else state.activeTrackId
        return state.copy(
            queue = nextQueue,
            activeTrackId = nextActive,
            isOnAir = state.broadcastEnabled && nextActive != null
        )
    }

    fun addWorldFile(
        state: PirateRadioState,
        kind: WorldFileKind,
        title: String,
        contentNote: String,
        authorAnonId: String,
        uriString: String = "",
        copyrightConfirmed: Boolean = true,
        nowMs: Long = System.currentTimeMillis()
    ): Pair<PirateRadioState, WorldFileContribution?> {
        val cleanTitle = title.trim().take(64)
        if (cleanTitle.isEmpty() || !copyrightConfirmed) return state to null
        val item = WorldFileContribution(
            kind = kind,
            title = cleanTitle,
            contentNote = contentNote.trim().take(200),
            authorAnonId = authorAnonId.ifBlank { "anon-local" },
            uriString = uriString.trim(),
            updatedAtMs = nowMs,
            deleted = false,
            copyrightConfirmed = true
        )
        return state.copy(
            worldFiles = (listOf(item) + state.worldFiles).take(200),
            lastAnnouncement = "Added World File '${item.title}' (${kind.label})."
        ) to item
    }

    /**
     * Marks a World File deleted (tombstone) ONLY if the requester owns it OR explicit local user
     * action is true. Returns `(updatedState, tombstoneOrNull)`.
     */
    fun removeWorldFile(
        state: PirateRadioState,
        worldFileId: String,
        requesterAnonId: String,
        explicitLocalUserAction: Boolean,
        nowMs: Long = System.currentTimeMillis()
    ): Pair<PirateRadioState, WorldFileContribution?> {
        val target = state.worldFiles.firstOrNull { it.id == worldFileId && !it.deleted } ?: return state to null
        if (!explicitLocalUserAction && target.authorAnonId != requesterAnonId) {
            return state.copy(
                lastAnnouncement = "Blocked removal of '${target.title}' — owned by another node."
            ) to null
        }
        val tombstone = target.copy(deleted = true, updatedAtMs = nowMs)
        val next = state.worldFiles.map { if (it.id == worldFileId) tombstone else it }
        return state.copy(
            worldFiles = next,
            lastAnnouncement = "Removed World File '${target.title}' (tombstone queued for delta sync)."
        ) to tombstone
    }

    /**
     * Deterministic delta merge for store-forward World File sync.
     * Enforces author ownership on incoming tombstones/updates so a foreign node cannot
     * delete or overwrite another node's contribution.
     */
    fun mergeWorldFileDelta(
        existing: List<WorldFileContribution>,
        incoming: List<WorldFileContribution>
    ): WorldFileMergeResult {
        val byId = existing.associateBy { it.id }.toMutableMap()
        var added = 0
        var updated = 0
        var removed = 0
        var rejected = 0

        incoming.forEach { delta ->
            if (!delta.copyrightConfirmed && !delta.deleted) {
                rejected++
                return@forEach
            }
            val current = byId[delta.id]
            if (current == null) {
                byId[delta.id] = delta
                if (delta.deleted) removed++ else added++
            } else {
                // Only the original contributor may mutate or tombstone their own record via delta sync.
                if (current.authorAnonId != delta.authorAnonId) {
                    rejected++
                    return@forEach
                }
                if (delta.updatedAtMs > current.updatedAtMs) {
                    byId[delta.id] = delta
                    if (delta.deleted && !current.deleted) removed++ else updated++
                }
            }
        }

        val sorted = byId.values.sortedByDescending { it.updatedAtMs }.take(200)
        return WorldFileMergeResult(
            nextWorldFiles = sorted,
            added = added,
            updated = updated,
            removedByTombstone = removed,
            rejectedUnauthorized = rejected
        )
    }

    fun activeWorldFiles(state: PirateRadioState): List<WorldFileContribution> =
        state.worldFiles.filterNot { it.deleted }

    /** Builds a privacy-safe station capability announcement frame for UDP/dongle/store-forward. */
    fun buildStationAnnouncementFrame(state: PirateRadioState, rotatingAnonNodeId: String): String {
        val host = activeHostIdentity(state, rotatingAnonNodeId).replace("|", "")
        val dj = if (state.djMode == DjSlotMode.OVERSEER_AUTO) "AI" else "HUMAN"
        val wfCount = activeWorldFiles(state).size
        val onAir = if (state.isOnAir) 1 else 0
        return "${PACKET_PREFIX}${state.stationId}|$host|$dj|$wfCount|$onAir"
    }

    fun isAnnouncementSafe(frame: String): Boolean =
        frame.startsWith(PACKET_PREFIX) && MeshPrivacyGuard.findPersonalInfoViolations(frame).isEmpty()

    fun toJson(state: PirateRadioState): JSONObject = JSONObject().apply {
        // Persist station settings & library, NEVER persist autoplay/broadcast ON across restarts.
        put("stationId", state.stationId)
        put("stationDisplayName", state.stationDisplayName)
        put("djMode", state.djMode.name)
        put("queue", JSONArray().apply {
            state.queue.forEach { t ->
                put(JSONObject().apply {
                    put("id", t.id)
                    put("title", t.title)
                    put("artistOrAuthor", t.artistOrAuthor)
                    put("uriString", t.uriString)
                    put("addedByAnonId", t.addedByAnonId)
                    put("addedAtMs", t.addedAtMs)
                    put("licensedConfirmed", t.licensedConfirmed)
                })
            }
        })
        put("worldFiles", JSONArray().apply {
            state.worldFiles.forEach { w ->
                put(JSONObject().apply {
                    put("id", w.id)
                    put("kind", w.kind.name)
                    put("title", w.title)
                    put("contentNote", w.contentNote)
                    put("authorAnonId", w.authorAnonId)
                    put("uriString", w.uriString)
                    put("updatedAtMs", w.updatedAtMs)
                    put("deleted", w.deleted)
                    put("copyrightConfirmed", w.copyrightConfirmed)
                })
            }
        })
    }

    fun fromJson(raw: String): PirateRadioState = runCatching {
        val o = JSONObject(raw)
        val qArr = o.optJSONArray("queue")
        val queue = buildList {
            if (qArr != null) {
                for (i in 0 until qArr.length()) {
                    val t = qArr.optJSONObject(i) ?: continue
                    add(
                        RadioTrackEntry(
                            id = t.optString("id", "trk_$i"),
                            title = t.optString("title", "Untitled"),
                            artistOrAuthor = t.optString("artistOrAuthor", "Local Node"),
                            uriString = t.optString("uriString", ""),
                            addedByAnonId = t.optString("addedByAnonId", ""),
                            addedAtMs = t.optLong("addedAtMs", 0L),
                            licensedConfirmed = t.optBoolean("licensedConfirmed", true)
                        )
                    )
                }
            }
        }
        val wfArr = o.optJSONArray("worldFiles")
        val worldFiles = buildList {
            if (wfArr != null) {
                for (i in 0 until wfArr.length()) {
                    val w = wfArr.optJSONObject(i) ?: continue
                    add(
                        WorldFileContribution(
                            id = w.optString("id", "wf_$i"),
                            kind = runCatching { WorldFileKind.valueOf(w.optString("kind")) }
                                .getOrDefault(WorldFileKind.NOTE),
                            title = w.optString("title", "Contribution"),
                            contentNote = w.optString("contentNote", ""),
                            authorAnonId = w.optString("authorAnonId", "anon-local"),
                            uriString = w.optString("uriString", ""),
                            updatedAtMs = w.optLong("updatedAtMs", 0L),
                            deleted = w.optBoolean("deleted", false),
                            copyrightConfirmed = w.optBoolean("copyrightConfirmed", true)
                        )
                    )
                }
            }
        }
        PirateRadioState(
            listenEnabled = false,
            broadcastEnabled = false,
            isOnAir = false,
            autoplayOnLaunch = false,
            stationId = o.optString("stationId", "NEXUS-FREE-01"),
            stationDisplayName = o.optString("stationDisplayName", ""),
            djMode = runCatching { DjSlotMode.valueOf(o.optString("djMode")) }
                .getOrDefault(DjSlotMode.OVERSEER_AUTO),
            queue = queue,
            worldFiles = worldFiles
        )
    }.getOrDefault(PirateRadioState())

    fun save(context: Context, state: PirateRadioState) {
        runCatching { AtomicFileStore.writeTextAtomic(File(context.filesDir, STORE_FILE), toJson(state).toString(), Charsets.UTF_8) }
    }

    fun load(context: Context): PirateRadioState = runCatching {
        val f = File(context.filesDir, STORE_FILE)
        val raw = AtomicFileStore.readTextValidated(f, Charsets.UTF_8) {
            AtomicFileStore.looksLikeCompleteJson(it)
        }.content ?: return PirateRadioState()
        fromJson(raw)
    }.getOrDefault(PirateRadioState())
}
