package com.example.engine

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Crash-safe AtomicFileStore persistence for Nexus v11.2.4 state:
 *  - Connectivity Gateway policy, sharing limits, Freewifi profile, & participant trust tiers
 *  - Optional 3-Step Guided Setup progress
 *  - Autonomous Micro-AI Loop state & failure ledger
 *  - Lossless Held AI Sector index metadata
 *  - Stasis-Wake monitored AI/peer node list
 *
 * Strictly never persists plaintext Wi-Fi passphrases or secrets.
 */
object NexusPersistentStateStore {

    private const val FILE_GATEWAY = "nexus_gateway_state_v1.json"
    private const val FILE_SETUP = "nexus_guided_setup_v1.json"
    private const val FILE_LOOP = "nexus_autonomous_loop_v1.json"
    private const val FILE_NODES = "nexus_wake_nodes_v1.json"
    private const val FILE_CALIEN = "calien_beacon_matrix_v1.json"
    private const val FILE_GRADIENCE = "nexus_gradience_prefs_v1.json"

    fun saveGateway(context: Context, state: NexusConnectivityGatewayState) {
        runCatching {
            val json = JSONObject().apply {
                put("gatewayIdentity", state.gatewayIdentity)
                put("platform", state.platform.name)
                put("bytesTransferredTotal", state.bytesTransferredTotal)
                put("securityMode", state.securityPolicy.securityMode.name)
                put("clientIsolation", state.securityPolicy.clientIsolation)
                put("explicitAuth", state.securityPolicy.explicitSharingAuthorization)
                put("sharingEnabled", state.sharingLimits.sharingEnabled)
                put("maxParticipants", state.sharingLimits.maxParticipants)
                put("dataCapMb", state.sharingLimits.dataCapMb)
                put("ssid", state.dongleProfile.ssid)
                put("gatewayIp", state.dongleProfile.gatewayIp)
                put("subnetMask", state.dongleProfile.subnetMask)
                put("dhcpStart", state.dongleProfile.dhcpPoolStart)
                put("dhcpEnd", state.dongleProfile.dhcpPoolEnd)
                put("leaseHours", state.dongleProfile.dhcpLeaseHours)
                put("participants", JSONArray().apply {
                    state.participants.forEach { p ->
                        put(JSONObject().apply {
                            put("id", p.nodeId)
                            put("label", p.label)
                            put("ip", p.ipAddress)
                            put("bytes", p.bytesTransferred)
                            put("auth", p.authorized)
                            put("revoked", p.revoked)
                            put("tier", p.trustTier.name)
                            put("joined", p.joinedAtMs)
                        })
                    }
                })
            }
            AtomicFileStore.writeTextAtomic(File(context.filesDir, FILE_GATEWAY), json.toString(), Charsets.UTF_8)
        }
    }

    fun loadGateway(context: Context): NexusConnectivityGatewayState {
        return runCatching {
            val raw = AtomicFileStore.readTextOrBackup(File(context.filesDir, FILE_GATEWAY), Charsets.UTF_8)
                ?: return NexusConnectivityGatewayState()
            val o = JSONObject(raw)
            val platform = runCatching { GatewayNodePlatform.valueOf(o.optString("platform")) }
                .getOrDefault(GatewayNodePlatform.DEDICATED_ROUTER)
            val secMode = runCatching { GatewaySecurityMode.valueOf(o.optString("securityMode")) }
                .getOrDefault(GatewaySecurityMode.WPA2_AES_PSK)
            val parts = mutableListOf<GatewayParticipant>()
            val arr = o.optJSONArray("participants") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val p = arr.optJSONObject(i) ?: continue
                val tier = runCatching { ParticipantTrustTier.valueOf(p.optString("tier")) }
                    .getOrDefault(ParticipantTrustTier.PENDING_REVIEW)
                parts += GatewayParticipant(
                    nodeId = p.optString("id"),
                    label = p.optString("label", "Nexus Peer"),
                    ipAddress = p.optString("ip"),
                    bytesTransferred = p.optLong("bytes", 0L),
                    authorized = p.optBoolean("auth", false),
                    revoked = p.optBoolean("revoked", false),
                    trustTier = tier,
                    joinedAtMs = p.optLong("joined", 0L)
                )
            }
            NexusConnectivityGatewayState(
                gatewayIdentity = o.optString("gatewayIdentity", "Nexus-Gateway-Freewifi"),
                platform = platform,
                bytesTransferredTotal = o.optLong("bytesTransferredTotal", 0L),
                participants = parts,
                sharingLimits = GatewaySharingLimits(
                    sharingEnabled = o.optBoolean("sharingEnabled", false),
                    maxParticipants = o.optInt("maxParticipants", 32).coerceIn(1, 64),
                    dataCapMb = o.optLong("dataCapMb", 0L).coerceAtLeast(0L)
                ),
                securityPolicy = GatewaySecurityPolicy(
                    securityMode = secMode,
                    clientIsolation = o.optBoolean("clientIsolation", true),
                    explicitSharingAuthorization = o.optBoolean("explicitAuth", true),
                    exposeAdminPublicly = false,
                    allowPrivateDeviceAccess = false
                ),
                dongleProfile = GatewayDongleHardwareProfile(
                    ssid = o.optString("ssid", DongleLanSpec.BROADCAST_NETWORK_NAME),
                    securityMode = secMode,
                    gatewayIp = o.optString("gatewayIp", DongleLanSpec.GATEWAY_IP),
                    subnetMask = o.optString("subnetMask", DongleLanSpec.SUBNET_MASK),
                    dhcpPoolStart = o.optString("dhcpStart", "192.168.1.200"),
                    dhcpPoolEnd = o.optString("dhcpEnd", "192.168.1.254"),
                    dhcpLeaseHours = o.optInt("leaseHours", DongleLanSpec.DHCP_LEASE_HOURS)
                )
            )
        }.getOrDefault(NexusConnectivityGatewayState())
    }

    fun saveGuidedSetup(context: Context, state: GuidedSetupState) {
        runCatching {
            val o = JSONObject().apply {
                put("dismissed", state.dismissed)
                put("comms", state.stepCommsLinked)
                put("tune", state.stepAutoTuned)
                put("gguf", state.stepGgufChecked)
            }
            AtomicFileStore.writeTextAtomic(File(context.filesDir, FILE_SETUP), o.toString(), Charsets.UTF_8)
        }
    }

    fun loadGuidedSetup(context: Context): GuidedSetupState = runCatching {
        val raw = AtomicFileStore.readTextOrBackup(File(context.filesDir, FILE_SETUP), Charsets.UTF_8)
            ?: return GuidedSetupState()
        val o = JSONObject(raw)
        GuidedSetupState(
            dismissed = o.optBoolean("dismissed", false),
            stepCommsLinked = o.optBoolean("comms", false),
            stepAutoTuned = o.optBoolean("tune", false),
            stepGgufChecked = o.optBoolean("gguf", false)
        )
    }.getOrDefault(GuidedSetupState())

    fun saveWakeNodes(context: Context, nodes: List<MonitoredAiNode>) {
        runCatching {
            val arr = JSONArray().apply {
                nodes.forEach { n ->
                    put(JSONObject().apply {
                        put("id", n.nodeId)
                        put("label", n.label)
                        put("endpoint", n.endpoint)
                        put("kind", n.kind)
                        put("status", n.status.name)
                        put("lastPing", n.lastPingMs)
                        put("lastAck", n.lastAckMs)
                        put("backoff", n.backoffMs)
                        put("misses", n.consecutiveMisses)
                    })
                }
            }
            AtomicFileStore.writeTextAtomic(File(context.filesDir, FILE_NODES), arr.toString(), Charsets.UTF_8)
        }
    }

    fun loadWakeNodes(context: Context): List<MonitoredAiNode> = runCatching {
        val raw = AtomicFileStore.readTextOrBackup(File(context.filesDir, FILE_NODES), Charsets.UTF_8)
            ?: return emptyList()
        val arr = JSONArray(raw)
        buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val st = runCatching { WakeNodeStatus.valueOf(o.optString("status")) }
                    .getOrDefault(WakeNodeStatus.STASIS)
                add(
                    MonitoredAiNode(
                        nodeId = o.optString("id"),
                        label = o.optString("label", "AI Node"),
                        endpoint = o.optString("endpoint"),
                        kind = o.optString("kind", "AI_PEER"),
                        status = st,
                        lastPingMs = o.optLong("lastPing", 0L),
                        lastAckMs = o.optLong("lastAck", 0L),
                        backoffMs = o.optLong("backoff", 15_000L),
                        consecutiveMisses = o.optInt("misses", 0)
                    )
                )
            }
        }
    }.getOrDefault(emptyList())

    fun saveLoopState(context: Context, state: AutonomousLoopState) {
        runCatching {
            val o = JSONObject().apply {
                put("auto", state.autoEnabled)
                put("cycle", state.currentCycle)
                put("p1", state.p1Estimate)
                put("p2", state.p2Estimate)
                put("reason", state.lastPredicateReason)
            }
            AtomicFileStore.writeTextAtomic(File(context.filesDir, FILE_LOOP), o.toString(), Charsets.UTF_8)
        }
    }

    fun loadLoopState(context: Context): AutonomousLoopState = runCatching {
        val raw = AtomicFileStore.readTextOrBackup(File(context.filesDir, FILE_LOOP), Charsets.UTF_8)
            ?: return AutonomousLoopState()
        val o = JSONObject(raw)
        AutonomousLoopState(
            autoEnabled = o.optBoolean("auto", false),
            currentCycle = o.optInt("cycle", 0).coerceIn(0, MicroAiLoopHarnessEngine.HARD_MAX_CYCLES),
            p1Estimate = o.optDouble("p1", 0.30).coerceIn(0.0, 1.0),
            p2Estimate = o.optDouble("p2", 0.55).coerceIn(0.0, 1.0),
            lastPredicateReason = o.optString("reason", "Ready.")
        )
    }.getOrDefault(AutonomousLoopState())

    fun saveCalienMatrix(context: Context, state: CalienMatrixState) {
        runCatching {
            val o = JSONObject().apply {
                put("couplingK", state.couplingK)
                put("criticalKc", state.criticalKc)
                put("reachR", state.reachR)
                put("mirrorX", state.mirrorX)
                put("stepIndex", state.stepIndex)
                put("lastBeaconFrame", state.lastBeaconFrame)
                put("tx", state.syncPacketsEmitted)
                put("rx", state.syncPacketsMerged)
                put("relay", state.syncPacketsRelayed)
                put("rej", state.syncPacketsRejected)
                put("seen", JSONArray().apply { state.seenSyncIds.forEach { put(it) } })
                put("unnamed", JSONObject().apply {
                    put("u", state.unnamedState.potentialU)
                    put("ud", state.unnamedState.coherenceDelta)
                    put("us", state.unnamedState.emergenceStep)
                    put("uh", JSONArray().apply { state.unnamedState.lineageHashes.forEach { put(it) } })
                })
                put("cells", JSONArray().apply {
                    state.cells.forEach { c ->
                        put(JSONObject().apply {
                            put("kind", c.kind.name)
                            put("s", c.stateValue)
                            put("d", c.delta)
                            put("w", c.omega)
                            put("g", c.gainG)
                            put("give", c.give)
                            put("ext", 0.0)
                            put("eps", c.epsilon)
                            put("c", c.consent)
                        })
                    }
                })
                put("peers", JSONArray().apply {
                    state.peerBeacons.values.forEach { p ->
                        put(JSONObject().apply {
                            put("origin", p.originId)
                            put("st", p.stepIndex)
                            put("h", p.stateHash)
                            put("ttl", p.ttlRemaining)
                            put("hops", p.hops)
                            put("x", p.mirrorX)
                            put("res", p.mirrorResidual)
                            put("ts", p.lastSeenMs)
                            put("offers", JSONArray().apply {
                                p.offers.forEach { off ->
                                    put(JSONObject().apply {
                                        put("kind", off.kind.name)
                                        put("w", off.omega)
                                        put("d", off.delta)
                                        put("give", off.give)
                                        put("c", off.consent)
                                    })
                                }
                            })
                        })
                    }
                })
                put("history", JSONArray().apply {
                    state.history.takeLast(32).forEach { snap ->
                        put(JSONObject().apply {
                            put("st", snap.stepIndex)
                            put("h", snap.stateHash)
                            put("ts", snap.timestampMs)
                            put("vw", snap.varOmega)
                            put("a", snap.alphaismA)
                            put("mr", snap.mirrorResidual)
                            put("ex", snap.remainderExP)
                        })
                    }
                })
            }
            AtomicFileStore.writeTextAtomic(File(context.filesDir, FILE_CALIEN), o.toString(), Charsets.UTF_8)
        }
    }

    fun loadCalienMatrix(context: Context): CalienMatrixState = runCatching {
        val raw = AtomicFileStore.readTextOrBackup(File(context.filesDir, FILE_CALIEN), Charsets.UTF_8)
            ?: return CalienMatrixState()
        val o = JSONObject(raw)
        val cellMap = mutableMapOf<HorizonNexusKind, HorizonCell>()
        val cellsArr = o.optJSONArray("cells") ?: JSONArray()
        for (i in 0 until cellsArr.length()) {
            val c = cellsArr.optJSONObject(i) ?: continue
            val kind = runCatching { HorizonNexusKind.valueOf(c.optString("kind")) }.getOrNull() ?: continue
            cellMap[kind] = HorizonCell(
                kind = kind,
                stateValue = c.optDouble("s", 0.50).coerceIn(0.0, 10.0),
                delta = c.optDouble("d", 0.05),
                omega = c.optDouble("w", kind.defaultOmega),
                gainG = c.optDouble("g", 0.35),
                give = c.optDouble("give", 0.60).coerceAtLeast(0.0),
                extract = 0.0,
                epsilon = c.optDouble("eps", 0.0),
                consent = c.optBoolean("c", true),
                grade = kind.grade
            )
        }
        val cells = HorizonNexusKind.entries.map { cellMap[it] ?: HorizonCell(kind = it) }

        val peers = LinkedHashMap<String, PeerHorizonSyncRecord>()
        val peersArr = o.optJSONArray("peers") ?: JSONArray()
        for (i in 0 until peersArr.length()) {
            val p = peersArr.optJSONObject(i) ?: continue
            val origin = p.optString("origin").takeIf { it.isNotBlank() } ?: continue
            val offers = mutableListOf<PeerSyncCellOffer>()
            val offArr = p.optJSONArray("offers") ?: JSONArray()
            for (j in 0 until offArr.length()) {
                val oo = offArr.optJSONObject(j) ?: continue
                val kind = runCatching { HorizonNexusKind.valueOf(oo.optString("kind")) }.getOrNull() ?: continue
                offers += PeerSyncCellOffer(
                    kind = kind,
                    omega = oo.optDouble("w", kind.defaultOmega),
                    delta = oo.optDouble("d", 0.0),
                    give = oo.optDouble("give", 0.0).coerceAtLeast(0.0),
                    extract = 0.0,
                    consent = oo.optBoolean("c", true)
                )
            }
            peers[origin] = PeerHorizonSyncRecord(
                originId = origin,
                stepIndex = p.optInt("st", 0),
                stateHash = p.optString("h"),
                ttlRemaining = p.optInt("ttl", 1),
                hops = p.optInt("hops", 0),
                mirrorX = p.optDouble("x", 1.0),
                mirrorResidual = p.optDouble("res", 0.0),
                tollZero = true,
                zeroExtraction = true,
                exitAllowed = true,
                lastSeenMs = p.optLong("ts", 0L),
                offers = offers
            )
        }

        val seen = mutableSetOf<String>()
        val seenArr = o.optJSONArray("seen") ?: JSONArray()
        for (i in 0 until seenArr.length()) {
            val id = seenArr.optString(i)
            if (id.isNotBlank()) seen += id
        }

        val history = mutableListOf<HorizonSnapshot>()
        val histArr = o.optJSONArray("history") ?: JSONArray()
        for (i in 0 until histArr.length()) {
            val h = histArr.optJSONObject(i) ?: continue
            history += HorizonSnapshot(
                stepIndex = h.optInt("st", 0),
                stateHash = h.optString("h"),
                timestampMs = h.optLong("ts", 0L),
                varOmega = h.optDouble("vw", 0.0),
                alphaismA = h.optDouble("a", 0.0),
                mirrorResidual = h.optDouble("mr", 0.0),
                remainderExP = h.optDouble("ex", 1.0),
                cells = emptyList()
            )
        }

        val uObj = o.optJSONObject("unnamed")
        val unnamedHashes = mutableListOf<String>()
        val uhArr = uObj?.optJSONArray("uh") ?: JSONArray()
        for (i in 0 until uhArr.length()) {
            val h = uhArr.optString(i)
            if (h.isNotBlank()) unnamedHashes += h
        }
        val unnamed = UnnamedState(
            potentialU = (uObj?.optDouble("u", 1.0) ?: 1.0).coerceAtLeast(0.01),
            coherenceDelta = (uObj?.optDouble("ud", 0.0) ?: 0.0).coerceAtLeast(0.0),
            emergenceStep = (uObj?.optInt("us", 0) ?: 0).coerceAtLeast(0),
            lineageHashes = unnamedHashes,
            lockedLabel = false
        )

        CalienMatrixState(
            cells = cells,
            couplingK = o.optDouble("couplingK", 0.68),
            criticalKc = o.optDouble("criticalKc", 0.55),
            reachR = o.optDouble("reachR", 0.92),
            mirrorX = o.optDouble("mirrorX", 1.618),
            stepIndex = o.optInt("stepIndex", 0),
            history = history,
            lastBeaconFrame = o.optString("lastBeaconFrame"),
            peerBeacons = peers,
            seenSyncIds = seen,
            syncPacketsEmitted = o.optInt("tx", 0),
            syncPacketsMerged = o.optInt("rx", 0),
            syncPacketsRelayed = o.optInt("relay", 0),
            syncPacketsRejected = o.optInt("rej", 0),
            unnamedState = unnamed
        )
    }.getOrDefault(CalienMatrixState())

    fun saveGradiencePrefs(context: Context, state: ConceptualGradienceState) {
        runCatching {
            val o = JSONObject().apply {
                put("localAi", state.sharePersonalToLocalAi)
                put("meshShare", state.shareGradienceAcrossMesh)
                put("blocked", state.blockedPiiCount)
                put("shared", state.sharedCount)
            }
            AtomicFileStore.writeTextAtomic(File(context.filesDir, FILE_GRADIENCE), o.toString(), Charsets.UTF_8)
        }
    }

    fun loadGradiencePrefs(context: Context): ConceptualGradienceState = runCatching {
        val raw = AtomicFileStore.readTextOrBackup(File(context.filesDir, FILE_GRADIENCE), Charsets.UTF_8)
            ?: return ConceptualGradienceState()
        val o = JSONObject(raw)
        ConceptualGradienceState(
            sharePersonalToLocalAi = o.optBoolean("localAi", true),
            shareGradienceAcrossMesh = o.optBoolean("meshShare", false),
            blockedPiiCount = o.optInt("blocked", 0).coerceAtLeast(0),
            sharedCount = o.optInt("shared", 0).coerceAtLeast(0)
        )
    }.getOrDefault(ConceptualGradienceState())
}
