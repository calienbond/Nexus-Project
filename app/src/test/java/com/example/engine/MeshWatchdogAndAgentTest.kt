package com.example.engine

import com.example.data.model.EngramEntity
import com.example.data.model.ModelRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MeshWatchdogAndAgentTest {

    @Test
    fun watchdogRestartsDroppedPortsAndFlushesQueue() {
        val state = MeshWatchdogState(enabled = true, autoApplyApprovedConfigUpdates = true)
        val decision = MeshWatchdogEngine.evaluate(
            state = state,
            input = WatchdogCheckInput(
                lan47470Running = false,
                udp47801Running = false,
                cellularGatewayActive = true,
                storeForwardQueued = 2,
                thermalLevel = ThermalLevel.NORMAL,
                availableRamMb = 1800L,
                hasStagedApprovedUpgrade = true,
                peerLastSeenMs = listOf(1_000L, 190_000L),
                nowMs = 200_000L
            )
        )
        assertTrue(decision.restartLan47470)
        assertTrue(decision.restartUdp47801)
        assertTrue(decision.flushStoreForward)
        assertTrue(decision.autoApplyStagedUpgrade)
        assertEquals(WatchdogHealth.RECOVERING, decision.health)
        assertEquals(1, decision.stalePeerCount)
    }

    @Test
    fun watchdogPausesHeavyAiAndUpdatesOnCriticalThermalOrLowRam() {
        val state = MeshWatchdogState(enabled = true, autoApplyApprovedConfigUpdates = true)
        val decision = MeshWatchdogEngine.evaluate(
            state = state,
            input = WatchdogCheckInput(
                lan47470Running = true,
                udp47801Running = true,
                cellularGatewayActive = false,
                storeForwardQueued = 1,
                thermalLevel = ThermalLevel.CRITICAL,
                availableRamMb = 220L,
                hasStagedApprovedUpgrade = true,
                peerLastSeenMs = emptyList(),
                nowMs = 50_000L
            )
        )
        assertFalse(decision.sendKeepAliveBeacon)
        assertFalse(decision.flushStoreForward)
        assertFalse(decision.autoApplyStagedUpgrade)
        assertTrue(decision.shouldPauseHeavyAi)
        assertEquals(WatchdogHealth.THROTTLED, decision.health)
    }

    @Test
    fun watchdogBackoffScalesWithHealthAndRecoveries() {
        val nominal = MeshWatchdogEngine.nextDelayMs(MeshWatchdogState(health = WatchdogHealth.HEALTHY), 20)
        val recovering = MeshWatchdogEngine.nextDelayMs(MeshWatchdogState(consecutiveRecoveries = 4), 20)
        val throttled = MeshWatchdogEngine.nextDelayMs(MeshWatchdogState(health = WatchdogHealth.THROTTLED), 20)
        assertEquals(20_000L, nominal)
        assertEquals(40_000L, recovering)
        assertEquals(60_000L, throttled)
    }

    @Test
    fun agentActionBridgeParsesAndPermissionGatesAllTags() {
        val reply = """
            Checking memory now.
            [NEXUS_PIN: Baseline Note]
            [NEXUS_UNPIN: Old Draft]
            [NEXUS_PRUNE: Stale Scratch]
            [NEXUS_EDIT_ENGRAM: Mesh Plan | Use UDP 47801 + WireGuard]
            [NEXUS_ADD_ENGRAM: Neighbor Rule | Keep guest isolation enabled | NETWORK]
            [NEXUS_UPDATE_EQUATION: temp=0.62 | maxTokens=640 | repeat=1.12]
            [NEXUS_STAGE_NOTE: Ready for overseer review]
        """.trimIndent()

        val parsed = AgentActionBridge.parseActions(reply)
        assertEquals(7, parsed.size)

        val fullProfile = RolePermissionProfile(roleKey = ModelRole.CODER.key)
        assertTrue(parsed.all { AgentActionBridge.isPermitted(it, fullProfile) })

        val readOnly = RolePermissionProfile(
            roleKey = ModelRole.MAIN.key,
            granted = setOf(AgentCapability.READ_FULL_CONTEXT)
        )
        assertTrue(parsed.none { AgentActionBridge.isPermitted(it, readOnly) })

        val directive = AgentActionBridge.buildCapabilityDirective(ModelRole.CODER, fullProfile)
        assertTrue(directive.contains("NEXUS_PIN"))
        assertTrue(directive.contains("NEXUS_PRUNE"))
        assertTrue(directive.contains("NEXUS_EDIT_ENGRAM"))
    }

    @Test
    fun agentActionBridgeParsesCodeNavUrlPersistAndRejectsUnsafeTargets() {
        val reply = """
            [NEXUS_WRITE_CODE: web/app.html | <h1>Hello Nexus</h1>]
            [NEXUS_WRITE_CODE: ../evil.dex | nope]
            [NEXUS_NAVIGATE: horizon]
            [NEXUS_OPEN_URL: https://example.org/docs | Open spec]
            [NEXUS_OPEN_URL: javascript:alert(1) | bad]
            [NEXUS_PERSIST: Horizon Note | Keep Var(omega)>0 and ∅ open]
        """.trimIndent()

        val parsed = AgentActionBridge.parseActions(reply)
        assertEquals(4, parsed.size)
        assertTrue(parsed[0] is ParsedAgentAction.WriteCodeFile)
        assertTrue(parsed[1] is ParsedAgentAction.NavigateApp)
        assertTrue(parsed[2] is ParsedAgentAction.OpenInternetUrl)
        assertTrue(parsed[3] is ParsedAgentAction.PersistState)

        // Path & URL guards
        assertEquals(null, AgentActionBridge.sanitizeWorkspacePath("/etc/passwd"))
        assertEquals(null, AgentActionBridge.sanitizeWorkspacePath("lib/evil.so"))
        assertEquals(null, AgentActionBridge.validateInternetUrl("file:///data/local/tmp"))
        assertEquals("http://127.0.0.1:8080/health", AgentActionBridge.validateInternetUrl("http://127.0.0.1:8080/health"))

        val airGapDirective = AgentActionBridge.buildCapabilityDirective(
            role = ModelRole.REASONING,
            profile = RolePermissionProfile(ModelRole.REASONING.key),
            airGapped = true
        )
        assertTrue(airGapDirective.contains("AIR-GAP ON"))
        assertTrue(airGapDirective.contains("NEXUS_WRITE_CODE"))
        assertTrue(airGapDirective.contains("NEXUS_NAVIGATE"))
        assertTrue(airGapDirective.contains("NEXUS_OPEN_URL"))
        assertTrue(airGapDirective.contains("NEXUS_PERSIST"))

        val brief = UpgradeOverseerEngine.buildOverseerPostureBrief(
            airGapped = false,
            grantedCapabilities = AgentCapability.entries.size,
            totalCapabilities = AgentCapability.entries.size
        )
        assertTrue(brief.contains("OFFLINE-FIRST"))
        assertTrue(brief.contains("Forge code"))
    }

    @Test
    fun agentActionBridgeMatchesEngramsCaseInsensitive() {
        val list = listOf(
            EngramEntity(
                id = "1",
                title = "WireGuard Mesh Config",
                summary = "Self-hosted overlay",
                domain = "NETWORK",
                keywords = "wg",
                salience = 0.8f,
                evolutionCount = 1,
                sourceRole = ModelRole.CODER.key,
                stateHistory = "",
                isPinned = false,
                createdAt = 1L,
                lastActivatedAt = 1L,
                updatedAt = 1L
            )
        )
        assertNotNull(AgentActionBridge.findMatchingEngram("wireguard", list))
        assertNotNull(AgentActionBridge.findMatchingEngram("WireGuard Mesh Config", list))
    }

    @Test
    fun ecosystemContextPackagerHonorsNetworkPermissionFlag() {
        val briefFull = EcosystemContextPackager.buildContextBrief(
            meshState = OfflineMeshState(isLanMeshRunning = true),
            neighborWifiState = NeighborWifiState(udp47801Running = true),
            watchdogState = MeshWatchdogState(enabled = true, health = WatchdogHealth.HEALTHY),
            overseerState = UpgradeOverseerState(),
            rtcState = MeshRtcCallState(),
            models = emptyList(),
            engrams = emptyList(),
            customEquations = CustomTuningEquations(),
            ramTelemetry = RamTelemetry(totalMb = 8000, availableMb = 2400),
            thermalProfile = ThermalThrottleProfile(),
            selfSourcePaths = listOf("app/src/main/java/com/example/engine/MeshWatchdogEngine.kt"),
            includeNetworkState = true
        )
        assertTrue(briefFull.contains("NETWORK:"))
        assertTrue(briefFull.contains("WATCHDOG:"))
        assertTrue(briefFull.contains("CODING & SELF-UPDATE PATHWAYS:"))
        assertTrue(briefFull.contains("MeshWatchdogEngine.kt"))

        val briefNoNet = EcosystemContextPackager.buildContextBrief(
            meshState = OfflineMeshState(isLanMeshRunning = true),
            neighborWifiState = NeighborWifiState(udp47801Running = true),
            watchdogState = MeshWatchdogState(),
            overseerState = UpgradeOverseerState(),
            rtcState = MeshRtcCallState(),
            models = emptyList(),
            engrams = emptyList(),
            customEquations = CustomTuningEquations(),
            ramTelemetry = RamTelemetry(totalMb = 8000, availableMb = 2400),
            thermalProfile = ThermalThrottleProfile(),
            includeNetworkState = false
        )
        assertFalse(briefNoNet.contains("NETWORK:"))
        assertFalse(briefNoNet.contains("WATCHDOG:"))
    }

    @Test
    fun stationaryAiNodeRegistryAutoClassifiesBigServersAndMergesFriends() {
        assertTrue(AiStationaryNodeRegistry.looksLikeAiServer("Home GPU-Node vLLM", "LAN UDP", "192.168.1.50"))
        assertFalse(AiStationaryNodeRegistry.looksLikeAiServer("Alice Pixel 8", "LAN UDP", "192.168.1.22"))

        val realOnly = AiStationaryNodeRegistry.mergeGlobeNodes(
            localLat = 37.7,
            localLon = -122.4,
            meshPeers = listOf(
                MeshPeer(
                    peerId = "ai_1",
                    label = "Lab Llama.cpp AI-Server",
                    transport = "WireGuard",
                    endpoint = "10.99.0.10",
                    nexusHash = "h",
                    swarmOrderR = 0.8f,
                    lastSeenMs = 1L,
                    geohash = "c20fb"
                )
            ),
            neighborPeers = emptyList(),
            friends = listOf(
                FriendContact(id = "f1", displayName = "Sam", peerId = "sam_p", coarseGeohash = "9q8yy")
            ),
            stationaryAiNodes = listOf(
                StationaryAiNode(id = "pin_1", label = "Pinned Compute Box", endpoint = "10.99.0.99", isConnected = false, coarseGeohash = "dr5ru")
            ),
            hotPeerIds = setOf("ai_1"),
            includeSimulatedPreview = false
        )
        assertEquals(3, realOnly.size)
        assertTrue(realOnly.none { it.isSimulated })
        val aiPeer = realOnly.first { it.id == "ai_1" }
        assertEquals(GlobeNodeKind.AI_SERVER, aiPeer.kind)
        assertTrue(aiPeer.isConnected)
        assertTrue(aiPeer.isHot)

        val friend = realOnly.first { it.id == "f1" }
        assertEquals(GlobeNodeKind.FRIEND, friend.kind)
        assertTrue(friend.isExactAnchor)

        val withDemo = AiStationaryNodeRegistry.mergeGlobeNodes(
            localLat = 37.7,
            localLon = -122.4,
            meshPeers = emptyList(),
            neighborPeers = emptyList(),
            friends = emptyList(),
            stationaryAiNodes = emptyList(),
            hotPeerIds = emptySet(),
            includeSimulatedPreview = true
        )
        assertTrue(withDemo.all { it.isSimulated })
        assertTrue(withDemo.any { it.kind == GlobeNodeKind.AI_SERVER })
    }

    @Test
    fun meshBranchRouterPrefersGatewayAndSanitizesDigits() {
        val now = 100_000L
        val ranked = MeshBranchRouter.rankBranches(
            meshState = OfflineMeshState(
                peers = listOf(
                    MeshPeer(
                        peerId = "lan_1",
                        label = "LAN Peer",
                        transport = "LAN UDP",
                        endpoint = "192.168.1.10",
                        nexusHash = "h",
                        swarmOrderR = 0.7f,
                        lastSeenMs = now - 5_000L
                    )
                )
            ),
            neighborPeers = listOf(
                NeighborPeerNode(
                    peerId = "gw_1",
                    label = "Neighbor 4G Node",
                    ipAddress = "192.168.49.2",
                    hasGatewayUplink = true,
                    lastSeenMs = now - 2_000L
                )
            ),
            udp47801Running = true,
            hasLocalCellularGateway = false,
            nowMs = now
        )
        assertEquals("gw_1", ranked.first().id.removePrefix("nw_"))
        assertTrue(ranked.first().supportsInternetUplink)
        assertTrue(ranked.first().supportsFreeVoice)
        assertEquals("+15551234*#", MeshBranchRouter.sanitizeDialDigits("+1 (555) 123-4*# abc"))
    }

    @Test
    fun callCaptionRelayEncodesDecodesAndFormatsTranscript() {
        val wire = CallCaptionRelay.encode("Alex|Lab", "Testing live\ncaptions")
        assertTrue(CallCaptionRelay.isCaptionFrame(wire))
        val msg = RtcDataMessage(id = "c1", fromLocal = false, senderLabel = "Peer", body = wire, timestampMs = 100L)
        val decoded = CallCaptionRelay.decode(msg)
        assertNotNull(decoded)
        assertEquals("Alex/Lab", decoded!!.speaker)
        assertEquals("Testing live captions", decoded.text)

        val plain = RtcDataMessage(id = "p1", fromLocal = true, senderLabel = "Me", body = "Ordinary chat", timestampMs = 101L)
        val list = CallCaptionRelay.extractCaptions(listOf(msg, plain))
        assertEquals(1, list.size)
        val summary = CallCaptionRelay.formatTranscriptForAi(list)
        assertTrue(summary.contains("Alex/Lab: Testing live captions"))
    }

    @Test
    fun quickReplyTemplatesAddRemoveAndFallbackToDefaults() {
        val initial = emptyMap<String, List<String>>()
        assertTrue(QuickReplyTemplates.repliesFor(initial, "f1").contains("Copy that"))
        val added = QuickReplyTemplates.addReply(initial, "f1", "At the park")
        assertTrue(QuickReplyTemplates.repliesFor(added, "f1").contains("At the park"))
        val removed = QuickReplyTemplates.removeReply(added, "f1", "At the park")
        assertFalse(QuickReplyTemplates.repliesFor(removed, "f1").contains("At the park"))
    }

    @Test
    fun powerPrivacyModeAdjustsWatchdogCadenceAndFlags() {
        val base = MeshWatchdogState()
        val eco = MeshWatchdogEngine.applyPowerPrivacyMode(base, PowerPrivacyMode.BATTERY_PRIVACY)
        assertEquals(PowerPrivacyMode.BATTERY_PRIVACY, eco.powerPrivacyMode)
        assertEquals(90, eco.intervalSeconds)
        assertFalse(eco.autoKeepAliveBeacon)
        assertFalse(eco.autoApplyApprovedConfigUpdates)

        val perf = MeshWatchdogEngine.applyPowerPrivacyMode(eco, PowerPrivacyMode.PERFORMANCE)
        assertEquals(12, perf.intervalSeconds)
        assertTrue(perf.autoKeepAliveBeacon)
        assertTrue(perf.autoApplyApprovedConfigUpdates)
    }
}
