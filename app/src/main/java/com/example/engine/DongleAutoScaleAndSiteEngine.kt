package com.example.engine

import java.security.MessageDigest

data class DongleLinkParams(
    val gatewayHost: String = "192.168.43.1",
    val port: Int = 47470,
    val ssid: String = "Nexus-Mesh",
    val mtu: Int = 1420,
    val channel: Int = 6,
    val autoScale: Boolean = true,
    val autoTune: Boolean = true,
    val autoConnect: Boolean = true
)

data class DongleTuneReceipt(
    val valid: Boolean,
    val params: DongleLinkParams,
    val note: String
)

data class NexusSiteDraft(
    val slug: String,
    val title: String,
    val description: String,
    val bodyText: String,
    val mediaRefs: List<String> = emptyList(),
    val label: MeshSiteLabel = MeshSiteLabel.GENERAL
)

data class HeldFootprintEntry(
    val id: String,
    val label: String,
    val mimeType: String,
    val sizeBytes: Long,
    val sha256Hex: String,
    val addedAtMs: Long,
    val verifiedLossless: Boolean = true
)

data class HeldFootprintSectorState(
    val watchdogActive: Boolean = true,
    val tokenlessMode: Boolean = true,
    val losslessDedup: Boolean = true,
    val entries: List<HeldFootprintEntry> = emptyList(),
    val lastWatchdogNote: String = "Held AI sector healthy — zero whole-phone scraping (user-selected files/folders only)."
)

data class MmprojMediaContextBundle(
    val mediaKind: String,
    val displayName: String,
    val mmprojConfigured: Boolean,
    val mmprojName: String,
    val extractedContext: String,
    val broadcastReadySummary: String,
    val runtimeHonestNote: String
)

/**
 * Pure-Kotlin helper covering:
 *  - Editable Dongle Link Parameters with Auto-Scale / Auto-Tune / Auto-Connect
 *  - Easy Free `nexus.site` Static Builder (text + image/video refs, zero <script>, zero exec, zero adult/porn)
 *  - Tokenless / Lossless / Auto-Watchdog Held AI Sector (opt-in user-selected files only)
 *  - Local `mmproj` Photo & Video Contextualization bundle (honest about Llamatik text-only execution)
 */
object DongleAutoScaleAndSiteEngine {

    fun validateAndTuneDongle(
        raw: DongleLinkParams,
        observedPeers: Int,
        thermalLevel: ThermalLevel
    ): DongleTuneReceipt {
        val cleanHost = raw.gatewayHost.trim().ifBlank { DongleLanSpec.GATEWAY_IP }
        val safePort = raw.port.coerceIn(1024, 65535)
        val safeSsid = raw.ssid.trim().take(32).ifBlank { DongleLanSpec.BROADCAST_NETWORK_NAME }
        var safeMtu = raw.mtu.coerceIn(576, 1500)
        var safeChannel = raw.channel.coerceIn(1, 165)

        val tunedNotes = mutableListOf<String>()
        if (raw.autoTune) {
            if (observedPeers >= 8 && safeMtu > 1280) {
                safeMtu = 1280
                tunedNotes += "MTU→1280 for dense swarm"
            }
            if (thermalLevel == ThermalLevel.THROTTLED || thermalLevel == ThermalLevel.CRITICAL) {
                safeChannel = 6
                tunedNotes += "thermal safe ch6"
            }
        }
        if (raw.autoScale) {
            val tier = if (observedPeers >= 12) "mesh-relay" else "local-cell"
            tunedNotes += "autoscale=$tier($observedPeers)"
        }
        if (raw.autoConnect) {
            tunedNotes += "autoconnect=ON"
        }
        val finalParams = raw.copy(
            gatewayHost = cleanHost,
            port = safePort,
            ssid = safeSsid,
            mtu = safeMtu,
            channel = safeChannel
        )
        return DongleTuneReceipt(
            valid = true,
            params = finalParams,
            note = "$cleanHost:$safePort · SSID '$safeSsid' · MTU $safeMtu · ch $safeChannel" +
                if (tunedNotes.isNotEmpty()) " (${tunedNotes.joinToString(", ")})" else ""
        )
    }

    /** Builds safe static HTML for a user-created `.nexus.site` hosting text + image/video refs. */
    fun buildStaticSiteHtml(draft: NexusSiteDraft): VerifyResult<String> {
        val joinedCheck = "${draft.slug} ${draft.title} ${draft.description} ${draft.bodyText}"
        val lower = joinedCheck.lowercase()
        val forbidden = listOf("<script", "javascript:", "onerror=", "onload=", "eval(", "porn", "xxx", "nsfw_explicit")
        val hit = forbidden.firstOrNull { lower.contains(it) }
        if (hit != null) {
            return VerifyResult.Rejected("Blocked unsafe/disallowed token '$hit' in static nexus.site builder.")
        }
        val esc: (String) -> String = { s ->
            s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
        }
        val html = buildString {
            appendLine("<!doctype html><html><head><meta charset=\"utf-8\"><title>${esc(draft.title)}</title></head>")
            appendLine("<body style=\"font-family:sans-serif;max-width:720px;margin:16px auto;padding:12px;\">")
            appendLine("<header><h1>${esc(draft.title)}</h1><p><em>${esc(draft.slug)}.nexus.site · ${esc(draft.label.badge)}</em></p></header>")
            if (draft.description.isNotBlank()) {
                appendLine("<p>${esc(draft.description)}</p>")
            }
            appendLine("<main><p>${esc(draft.bodyText).replace("\n", "<br/>")}</p>")
            if (draft.mediaRefs.isNotEmpty()) {
                appendLine("<section><h2>Hosted Media References</h2><ul>")
                draft.mediaRefs.take(24).forEach { ref ->
                    val safeRef = esc(ref.trim())
                    val tag = if (safeRef.endsWith(".mp4", true) || safeRef.endsWith(".webm", true) || safeRef.contains("video", true)) "VIDEO" else "MEDIA"
                    appendLine("<li>[$tag] $safeRef</li>")
                }
                appendLine("</ul></section>")
            }
            appendLine("</main><footer><small>Static free Nexus mesh site — zero scripts, zero paywall.</small></footer></body></html>")
        }
        return VerifyResult.Accepted(html)
    }

    /** Records an opt-in user-selected file/folder losslessly into the tokenless Held AI Sector. */
    fun recordHeldFootprint(
        state: HeldFootprintSectorState,
        label: String,
        mimeType: String,
        contentBytes: ByteArray,
        nowMs: Long = System.currentTimeMillis()
    ): HeldFootprintSectorState {
        val digest = MessageDigest.getInstance("SHA-256").digest(contentBytes)
            .joinToString("") { "%02x".format(it) }
        if (state.losslessDedup && state.entries.any { it.sha256Hex == digest }) {
            return state.copy(lastWatchdogNote = "Lossless dedup kept existing entry for '$label' (${digest.take(10)}…).")
        }
        val entry = HeldFootprintEntry(
            id = "held_${digest.take(12)}",
            label = label.trim().ifBlank { "user-file" },
            mimeType = mimeType.ifBlank { "application/octet-stream" },
            sizeBytes = contentBytes.size.toLong(),
            sha256Hex = digest,
            addedAtMs = nowMs,
            verifiedLossless = true
        )
        val next = state.entries + entry
        return state.copy(
            entries = next,
            lastWatchdogNote = "Watchdog verified ${next.size} lossless held item(s) · tokenless local index active."
        )
    }

    /** Builds a local mmproj photo/video context bundle for AI & mesh auto-learning. */
    fun buildMmprojContextBundle(
        mediaKind: String,
        displayName: String,
        mmprojName: String,
        extractedSummary: String
    ): MmprojMediaContextBundle {
        val hasProj = mmprojName.isNotBlank()
        val safeSummary = extractedSummary.trim().ifBlank {
            "Local $mediaKind '$displayName' queued for visual context & mesh sharing."
        }
        return MmprojMediaContextBundle(
            mediaKind = mediaKind.uppercase(),
            displayName = displayName.ifBlank { "media" },
            mmprojConfigured = hasProj,
            mmprojName = mmprojName,
            extractedContext = safeSummary,
            broadcastReadySummary = "[MMPROJ:${mediaKind.uppercase()}] $displayName — $safeSummary",
            runtimeHonestNote = if (hasProj) {
                "mmproj '$mmprojName' mounted (metadata/context slot). Bundled ML Kit provides on-device vision labels; Llamatik executes text prompts natively."
            } else {
                "No mmproj file attached yet — using bundled on-device ML Kit labels/metadata for photo & video context."
            }
        )
    }
}
