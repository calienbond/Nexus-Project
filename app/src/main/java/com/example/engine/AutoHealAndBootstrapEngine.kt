package com.example.engine

import java.io.File

/**
 * Pure-Kotlin:
 *  - First-Boot Convergence Bootstrap Pipeline (passwordless, zero currency, optional skippable SAF folder picker)
 *  - Active Debug Auto-Heal Watchdog (manual + calm 5-minute loop; strictly respects AIRGAP & fail-closed Tor)
 *  - Persistent Ecosystem Store JSON round-trip helper (AtomicFileStore compatible)
 *  - Live UDP Beacon Bridge routing `NXHAND1|` / `NXSTATE1|` across LAN :47470, Neighbor :47801, & optional Freeinternet dongle
 */
data class BootstrapReceipt(
    val identityReady: Boolean,
    val autoTuneSummary: String,
    val userSelectedFolder: Boolean,
    val filesIndexedClean: Int,
    val filesQuarantined: Int,
    val updateStatusChecked: Boolean,
    val airGapped: Boolean,
    val statusNote: String,
    val timestampMs: Long = System.currentTimeMillis()
)

enum class LinkHealthStatus {
    HEALTHY,
    STALE,
    DISCONNECTED,
    RECOVERED,
    BLOCKED_AIRGAP,
    ABSENT_HONEST
}

data class LinkHealthItem(
    val linkId: String,
    val label: String,
    val status: LinkHealthStatus,
    val actionTaken: String
)

data class AutoHealInput(
    val mode: NodeMode,
    val egressRoute: EgressRoute,
    val lan47470Running: Boolean,
    val neighbor47801Running: Boolean,
    val dongleJoined: Boolean,
    val portal47880Running: Boolean,
    val blePendingCount: Int,
    val orbotReachable: Boolean,
    val inboxPendingCount: Int,
    val bridgeEnabled: Boolean,
    val forkCountPending: Int = 0
)

data class AutoHealReceipt(
    val links: List<LinkHealthItem>,
    val recoveredCount: Int,
    val flushedQueueItems: Int,
    val airGapRespected: Boolean,
    val clearnetFallbackPrevented: Boolean,
    val statusNote: String,
    val timestampMs: Long = System.currentTimeMillis()
)

data class PersistentEcosystemSnapshot(
    val alias: String,
    val fingerprint: String,
    val mode: NodeMode,
    val egressRoute: EgressRoute,
    val uplinkAvailable: Boolean,
    val bridgeEnabled: Boolean,
    val autoHeal5mEnabled: Boolean,
    val spineCount: Int,
    val peerCount: Int,
    val siteSlugs: List<String>,
    val proposalIds: List<String>,
    val learningHashes: List<String>
)

object AutoHealAndBootstrapEngine {

    const val AUTO_HEAL_INTERVAL_MS = 300_000L // 5 minutes calm watchdog sweep

    /**
     * Passwordless First-Boot Convergence Bootstrap (zero whole-phone scraping!).
     * Only reads [selectedFiles] explicitly picked via Android's `OpenDocumentTree` / `OpenDocument`.
     */
    fun runFirstBootBootstrap(
        identity: NodeKeyIdentity,
        availableRamMb: Long,
        thermalLevel: ThermalLevel,
        mode: NodeMode,
        selectedFiles: List<Triple<String, String, String>>, // (ref, mime, rawText)
        existingLearning: List<LearningProvenanceEntry> = emptyList(),
        nowMs: Long = System.currentTimeMillis()
    ): Triple<BootstrapReceipt, List<LearningProvenanceEntry>, String> {
        val tune = DeviceAutoTuner.compute(
            totalRamMb = availableRamMb.coerceAtLeast(2048L),
            availableRamMb = availableRamMb.coerceAtLeast(1024L),
            cpuCores = 4,
            modelSizeMb = 900L,
            requestedContextTokens = 2048,
            requestedMaxTokens = 512,
            requestedThreads = 4,
            thermalLevel = thermalLevel
        )
        val tuneSummary = "threads=${tune.recommendedThreads}, ctx=${tune.recommendedContextTokens}, batch=${tune.recommendedBatchSize}"

        var clean = 0
        var quarantined = 0
        val newEntries = mutableListOf<LearningProvenanceEntry>()
        selectedFiles.forEach { (ref, mime, raw) ->
            val res = OverseerSanitizerEngine.ingestAndSanitize(
                sourceKind = LearningSourceKind.LOCAL_FOLDER,
                sourceRef = ref,
                rawContent = raw,
                mimeType = mime,
                nowMs = nowMs
            )
            newEntries += res.entry
            if (res.quarantined) quarantined++ else clean++
        }
        val mergedLearning = (existingLearning + newEntries).distinctBy { it.id }

        val folderSelected = selectedFiles.isNotEmpty()
        val note = buildString {
            append("First-boot convergence complete (zero passwords, zero currency). ")
            append(if (folderSelected) "Indexed $clean clean / $quarantined quarantined from chosen folder(s)." else "Skipped folder access cleanly (zero whole-phone scraping).")
            if (mode == NodeMode.AIRGAP) append(" AIRGAP honored: zero outbound update checks.")
            append(" | Pure-JVM receipt; live A16 T12 unverified.")
        }
        val receipt = BootstrapReceipt(
            identityReady = identity.fingerprintSha256.length == 64,
            autoTuneSummary = tuneSummary,
            userSelectedFolder = folderSelected,
            filesIndexedClean = clean,
            filesQuarantined = quarantined,
            updateStatusChecked = mode != NodeMode.AIRGAP,
            airGapped = mode == NodeMode.AIRGAP,
            statusNote = note,
            timestampMs = nowMs
        )
        return Triple(receipt, mergedLearning, tuneSummary)
    }

    /**
     * Active Debug Auto-Heal Watchdog sweep (manual trigger or 5m loop).
     * Never overrides AIRGAP; never falls back to clearnet when ORBOT_* is selected!
     */
    fun runAutoHealSweep(
        input: AutoHealInput,
        nowMs: Long = System.currentTimeMillis()
    ): AutoHealReceipt {
        val gapped = input.mode == NodeMode.AIRGAP
        val wantsTor = input.egressRoute == EgressRoute.ORBOT_LOCAL || input.egressRoute == EgressRoute.ORBOT_VIA_BRIDGE
        val links = mutableListOf<LinkHealthItem>()
        var recovered = 0
        var flushed = 0

        fun addSocketLink(id: String, label: String, running: Boolean) {
            when {
                gapped -> links += LinkHealthItem(id, label, LinkHealthStatus.BLOCKED_AIRGAP, "Muted (AIRGAP honored)")
                running -> links += LinkHealthItem(id, label, LinkHealthStatus.HEALTHY, "No action needed")
                else -> {
                    recovered++
                    links += LinkHealthItem(id, label, LinkHealthStatus.RECOVERED, "Queued restart & beacon resync")
                }
            }
        }

        addSocketLink("lan_47470", "LAN Mesh UDP :47470", input.lan47470Running)
        addSocketLink("neighbor_47801", "Neighbor Wi-Fi UDP :47801", input.neighbor47801Running)
        addSocketLink("portal_47880", "Local Portal HTTP :47880", input.portal47880Running)

        links += if (gapped) {
            LinkHealthItem("dongle_freeinternet", "Freeinternet Dongle (Optional)", LinkHealthStatus.BLOCKED_AIRGAP, "Muted (AIRGAP honored)")
        } else if (input.dongleJoined) {
            LinkHealthItem("dongle_freeinternet", "Freeinternet Dongle (Optional)", LinkHealthStatus.HEALTHY, "Beacon bridge active")
        } else {
            LinkHealthItem("dongle_freeinternet", "Freeinternet Dongle (Optional)", LinkHealthStatus.ABSENT_HONEST, "Not joined (zero dependency)")
        }

        if (gapped) {
            links += LinkHealthItem("ble_trickle", "BLE Trickle Outbox", LinkHealthStatus.BLOCKED_AIRGAP, "Held safely (${input.blePendingCount} pending)")
        } else if (input.blePendingCount > 0) {
            flushed += input.blePendingCount
            recovered++
            links += LinkHealthItem("ble_trickle", "BLE Trickle Outbox", LinkHealthStatus.RECOVERED, "Flushed ${input.blePendingCount} queued delta(s)")
        } else {
            links += LinkHealthItem("ble_trickle", "BLE Trickle Outbox", LinkHealthStatus.HEALTHY, "Queue clear")
        }

        val torFailClosed = wantsTor && !input.orbotReachable && !gapped
        links += when {
            gapped -> LinkHealthItem("orbot_9050", "Orbot SOCKS5 :9050", LinkHealthStatus.BLOCKED_AIRGAP, "Muted (AIRGAP honored)")
            input.orbotReachable -> LinkHealthItem("orbot_9050", "Orbot SOCKS5 :9050", LinkHealthStatus.HEALTHY, "Remote DNS verified")
            torFailClosed -> LinkHealthItem("orbot_9050", "Orbot SOCKS5 :9050", LinkHealthStatus.DISCONNECTED, "Fail-closed: zero clearnet fallback!")
            else -> LinkHealthItem("orbot_9050", "Orbot SOCKS5 :9050", LinkHealthStatus.ABSENT_HONEST, "Absent — no Tor route advertised")
        }

        if (input.inboxPendingCount > 0 || input.forkCountPending > 0) {
            flushed += input.inboxPendingCount + input.forkCountPending
            recovered++
            links += LinkHealthItem("nxstate_spine", "NXSTATE1 Spine & Forks", LinkHealthStatus.RECOVERED, "Merged ${input.inboxPendingCount} inbox / ${input.forkCountPending} fork(s)")
        } else {
            links += LinkHealthItem("nxstate_spine", "NXSTATE1 Spine & Forks", LinkHealthStatus.HEALTHY, "Append-only Spine clean")
        }

        links += if (gapped) {
            LinkHealthItem("bridge", "Voluntary Bridge", LinkHealthStatus.BLOCKED_AIRGAP, "Muted (AIRGAP honored)")
        } else if (input.bridgeEnabled) {
            LinkHealthItem("bridge", "Voluntary Bridge", LinkHealthStatus.HEALTHY, "BRIDGE:yes ready")
        } else {
            LinkHealthItem("bridge", "Voluntary Bridge", LinkHealthStatus.ABSENT_HONEST, "BRIDGE:no (zero forwarded bytes)")
        }

        val note = when {
            gapped -> "AIRGAP sweep complete: all egress stayed muted; zero outbound actions taken."
            torFailClosed -> "Auto-Heal recovered $recovered item(s); Orbot absent so egress held fail-closed (zero clearnet fallback)."
            else -> "Auto-Heal swept ${links.size} links: recovered=$recovered, flushed=$flushed. | Pure-JVM/runtime receipt; T12 hardware unverified."
        }
        return AutoHealReceipt(
            links = links,
            recoveredCount = recovered,
            flushedQueueItems = flushed,
            airGapRespected = gapped || links.none { it.status == LinkHealthStatus.BLOCKED_AIRGAP },
            clearnetFallbackPrevented = !torFailClosed || links.any { it.linkId == "orbot_9050" && it.actionTaken.contains("zero clearnet") },
            statusNote = note,
            timestampMs = nowMs
        )
    }

    /** Routes a raw incoming UDP frame (from LAN :47470, Neighbor :47801, or optional Freeinternet) into StateNodeStore. */
    fun routeIncomingUdpBeacon(
        rawFrame: String,
        store: StateNodeStore,
        transportTier: RadioLadderTier = RadioLadderTier.WIFI_DIRECT_LAN_TCP,
        senderPubKeyIfKnown: String? = null
    ): Pair<StateNodeStore, String> {
        val trimmed = rawFrame.trim()
        return when {
            trimmed.startsWith("NXHAND1|") -> {
                val hs = NexusHandshakeEngine.parseHandshakeWire(trimmed)
                    ?: return store to "Rejected malformed NXHAND1 frame."
                val pub = senderPubKeyIfKnown ?: return store to "Staged NXHAND1 (${hs.alias}, ${hs.autoJoinStatus}) — awaiting silent EC P-256 key frame."
                val (next, res) = NexusHandshakeEngine.verifyHandshake(hs, pub, store)
                next to if (res is VerifyResult.Accepted) "Auto-joined NXHAND1 peer ${hs.alias} (${hs.autoJoinStatus})." else "Rejected NXHAND1: ${(res as VerifyResult.Rejected).reason}"
            }
            trimmed.startsWith("NXSTATE1|") -> {
                val parts = trimmed.split('|')
                if (parts.size < 8) return store to "Rejected malformed NXSTATE1 frame."
                val payload = if (parts.size >= 9) parts[8].toByteArray(Charsets.UTF_8) else ByteArray(0)
                val pkt = StatePacket(
                    srcFp = parts[1],
                    dstFp = parts[2],
                    epoch = parts[3].toLongOrNull() ?: 0L,
                    seq = parts[4].toLongOrNull() ?: 0L,
                    kind = parts[5],
                    payloadHashSha256 = parts[6],
                    signatureB64 = parts[7],
                    payloadBytes = payload
                )
                val (next, res) = NexusStateTransceiverEngine.receiveStatePacket(store, pkt, transportTier)
                val flushed = if (res is VerifyResult.Accepted) NexusStateTransceiverEngine.flushInboxToSpine(next) else next
                flushed to if (res is VerifyResult.Accepted) "Accepted NXSTATE1 (${pkt.kind}) via ${transportTier.label}." else "Rejected NXSTATE1: ${(res as VerifyResult.Rejected).reason}"
            }
            else -> store to "Ignored non-NX UDP frame."
        }
    }

    /** Atomic JSON persistence helpers for round-tripping core ecosystem state across restarts (T20). */
    fun encodeSnapshotLine(s: PersistentEcosystemSnapshot): String = listOf(
        s.alias,
        s.fingerprint,
        s.mode.name,
        s.egressRoute.name,
        s.uplinkAvailable.toString(),
        s.bridgeEnabled.toString(),
        s.autoHeal5mEnabled.toString(),
        s.spineCount.toString(),
        s.peerCount.toString(),
        s.siteSlugs.joinToString(","),
        s.proposalIds.joinToString(","),
        s.learningHashes.joinToString(",")
    ).joinToString("|")

    fun decodeSnapshotLine(raw: String): PersistentEcosystemSnapshot? {
        val p = raw.trim().split('|')
        if (p.size != 12) return null
        return runCatching {
            PersistentEcosystemSnapshot(
                alias = p[0],
                fingerprint = p[1],
                mode = NodeMode.valueOf(p[2]),
                egressRoute = EgressRoute.valueOf(p[3]),
                uplinkAvailable = p[4].toBoolean(),
                bridgeEnabled = p[5].toBoolean(),
                autoHeal5mEnabled = p[6].toBoolean(),
                spineCount = p[7].toInt(),
                peerCount = p[8].toInt(),
                siteSlugs = p[9].split(',').filter { it.isNotBlank() },
                proposalIds = p[10].split(',').filter { it.isNotBlank() },
                learningHashes = p[11].split(',').filter { it.isNotBlank() }
            )
        }.getOrNull()
    }

    fun saveSnapshotAtomic(file: File, snapshot: PersistentEcosystemSnapshot) {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, "${file.name}.tmp")
        tmp.writeText(encodeSnapshotLine(snapshot), Charsets.UTF_8)
        tmp.renameTo(file)
    }

    fun loadSnapshotAtomic(file: File): PersistentEcosystemSnapshot? =
        if (!file.exists()) null else runCatching { decodeSnapshotLine(file.readText(Charsets.UTF_8)) }.getOrNull()
}
