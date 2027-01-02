package com.example.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class FreeWifiAutoHoneAndTerminalAccessTest {

    private fun fakeBridge(filesDir: File): TerminalHostBridge = object : TerminalHostBridge {
        var phoneNote = ""
        var loadedQuery = ""
        var unloaded = false
        var assignedRole = ""
        var sampled = false
        var applied = false
        var rolledBack = false
        var honed = false
        var autoHone = true
        var autoConnect = true
        var broadcast = false
        var setupRan = false

        override fun appFilesDir(): File = filesDir
        override fun activeForgeDir(): File? = null
        override fun grantedPhoneFolderSummary(): String = "Phone folder 'Docs' (2 files)"
        override fun statusSummary(): String = "OK"
        override fun modelsSummary(): String = "Qwen-1.5B [MAIN]"
        override fun engramsSummary(): String = "0 engrams"
        override fun blackboardSummary(): String = "empty"
        override fun meshSummary(): String = "mesh ON"
        override fun peersSummary(): String = "1 peer"
        override fun calienSummary(): String = "calien OK"
        override fun forkCompareSummary(): String = "fork OK"
        override fun triggerSync(): String = "synced"
        override fun isAirGapped(): Boolean = false
        override fun setAirGap(enabled: Boolean): String = "airgap=$enabled"
        override fun setPersonalContext(enabled: Boolean): String = "ctx=$enabled"
        override fun navigate(target: String): String = "nav=$target"
        override fun persistNote(title: String, note: String): String = "note=$title"
        override fun requestUrl(url: String): String = "url=$url"
        override fun currentUiManifest(): UiManifest = UiManifest()
        override fun updateUiManifest(key: String, value: String): String = "$key=$value"
        override fun resetUiManifest(): String = "reset"

        override fun phoneListSummary(query: String): String =
            if (query.isBlank()) "notes.txt, readme.md" else "match:$query"
        override fun phoneReadText(nameQuery: String): String = "body:$nameQuery"
        override fun phoneWriteText(fileName: String, content: String): String {
            phoneNote = "$fileName:$content"
            return "wrote:$fileName"
        }
        override fun triggerPhoneFolderPicker(): String = "picker-opened"

        override fun loadGgufByQuery(query: String): String {
            loadedQuery = query
            return "loading:$query"
        }
        override fun unloadGgufEngine(): String {
            unloaded = true
            return "unloaded"
        }
        override fun assignGgufRole(query: String, roleName: String): String {
            assignedRole = "$query->$roleName"
            return assignedRole
        }

        override fun overseerStatusSummary(): String = "overseer-unified-ok"
        override fun sampleOverseerNow(): String {
            sampled = true
            return "sampled"
        }
        override fun applyOverseerNow(): String {
            applied = true
            return "applied"
        }
        override fun rollbackOverseerNow(): String {
            rolledBack = true
            return "rolled-back"
        }

        override fun wifiAutoHoneStatus(): String = "checklist-ok"
        override fun runWifiAutoHoneNow(): String {
            honed = true
            return "honed-now"
        }
        override fun setWifiAutoHone(enabled: Boolean): String {
            autoHone = enabled
            return "autohone=$enabled"
        }
        override fun setWifiAutoConnect(enabled: Boolean): String {
            autoConnect = enabled
            return "autoconnect=$enabled"
        }
        override fun setWifiBroadcast(enabled: Boolean): String {
            broadcast = enabled
            return "broadcast=$enabled"
        }
        override fun setupFreeWifiNow(): String {
            setupRan = true
            return "setup-live"
        }
    }

    @Test
    fun rankBestCandidate_prefersFreshGatewayPeerOverStaleNonGateway() {
        val now = 1_000_000L
        val neighbors = listOf(
            NeighborPeerNode(
                peerId = "stale-no-gw",
                label = "OldNode",
                ipAddress = "192.168.43.10",
                hasGatewayUplink = false,
                swarmOrderR = 0.2f,
                packetsAccepted = 1,
                lastSeenMs = now - 300_000L
            ),
            NeighborPeerNode(
                peerId = "fresh-gw",
                label = "GatewayNode",
                ipAddress = "192.168.43.2",
                hasGatewayUplink = true,
                swarmOrderR = 0.9f,
                packetsAccepted = 15,
                lastSeenMs = now - 2_000L
            )
        )
        val lan = listOf(
            MeshPeer(
                peerId = "lan-only",
                label = "LanPeer",
                transport = "UDP :47470",
                endpoint = "192.168.43.5",
                nexusHash = "abc",
                swarmOrderR = 0.5f,
                lastSeenMs = now - 5_000L
            ),
            // Duplicate of neighbor peer should be deduplicated
            MeshPeer(
                peerId = "fresh-gw",
                label = "GatewayNodeDup",
                transport = "UDP :47470",
                endpoint = "192.168.43.2",
                nexusHash = "def",
                swarmOrderR = 0.9f,
                lastSeenMs = now - 1_000L
            )
        )

        val ranked = FreeWifiAutoHoneEngine.rankBestCandidate(neighbors, lan, nowMs = now)
        assertEquals(3, ranked.size)
        assertEquals("fresh-gw", ranked.first().peerId)
        assertTrue(ranked.first().hasGatewayUplink)
        assertTrue(ranked.first().score > ranked[1].score)
    }

    @Test
    fun evaluateHoneTick_yieldsWhenAirGappedAndIncrementsWhenOpen() {
        val now = 2_000_000L
        val base = FreeWifiAutoHoneState(honeTickCount = 2)
        val peer = NeighborPeerNode(
            peerId = "p1",
            label = "Alpha",
            ipAddress = "192.168.43.7",
            hasGatewayUplink = true,
            swarmOrderR = 0.8f,
            packetsAccepted = 10,
            lastSeenMs = now - 1_000L
        )

        val blocked = FreeWifiAutoHoneEngine.evaluateHoneTick(base, listOf(peer), emptyList(), airGapped = true, nowMs = now)
        assertEquals(2, blocked.honeTickCount)
        assertNull(blocked.bestCandidate)
        assertTrue(blocked.lastSetupNote.contains("Air-Gap ON"))

        val open = FreeWifiAutoHoneEngine.evaluateHoneTick(base, listOf(peer), emptyList(), airGapped = false, nowMs = now)
        assertEquals(3, open.honeTickCount)
        assertNotNull(open.bestCandidate)
        assertEquals("Alpha", open.bestCandidate?.label)
        assertTrue(open.lastSetupNote.contains("Honed #3"))
    }

    @Test
    fun jsonRoundtrip_andChecklistPreserveFields() {
        val original = FreeWifiAutoHoneState(
            autoHoneEnabled = false,
            autoConnectEnabled = true,
            honeIntervalSec = 30,
            honeTickCount = 7,
            lastHoneMs = 123456L,
            targetSsid = "Freewifi",
            targetPassphrase = "Freewifi",
            lastSetupNote = "saved note"
        )
        val parsed = FreeWifiAutoHoneEngine.parseJson(FreeWifiAutoHoneEngine.toJson(original))
        assertFalse(parsed.autoHoneEnabled)
        assertTrue(parsed.autoConnectEnabled)
        assertEquals(30, parsed.honeIntervalSec)
        assertEquals(7, parsed.honeTickCount)
        assertEquals("Freewifi", parsed.targetSsid)

        val checklist = FreeWifiAutoHoneEngine.buildSetupChecklist(
            autoHone = parsed.copy(autoHoneEnabled = true),
            wifiState = NeighborWifiState(udp47801Running = true, hotspotActive = false),
            lanRunning = true,
            portalRunning = true,
            airGapped = false
        )
        assertTrue(checklist.contains("FREEWIFI AUTO-SETUP CHECKLIST"))
        assertTrue(checklist.contains("LAN :47470:  ON"))
        assertTrue(checklist.contains("UDP :47801:  ON"))
        assertTrue(checklist.contains("Portal:47880: ON"))
    }

    @Test
    fun terminal_directAccessCommandsForPhoneGgufOverseerAndWifi() {
        val tmp = kotlin.io.path.createTempDirectory("nexus_term_test").toFile()
        try {
            val host = fakeBridge(tmp)

            // Phone SAF commands
            assertTrue(NexusCommandTerminalEngine.execute("phone ls", host).text.contains("notes.txt"))
            assertEquals("body:notes.txt", NexusCommandTerminalEngine.execute("phone cat notes.txt", host).text)
            assertEquals("wrote:log.txt", NexusCommandTerminalEngine.execute("phone write log.txt hello nexus", host).text)
            assertEquals("picker-opened", NexusCommandTerminalEngine.execute("phone pick", host).text)

            // GGUF lifecycle commands
            assertEquals("loading:qwen", NexusCommandTerminalEngine.execute("gguf load qwen", host).text)
            assertEquals("qwen->CODER", NexusCommandTerminalEngine.execute("gguf role qwen CODER", host).text)
            assertEquals("unloaded", NexusCommandTerminalEngine.execute("gguf unload", host).text)

            // Overseer direct commands + pass-through run
            assertEquals("overseer-unified-ok", NexusCommandTerminalEngine.execute("overseer status", host).text)
            assertEquals("sampled", NexusCommandTerminalEngine.execute("overseer sample", host).text)
            assertEquals("applied", NexusCommandTerminalEngine.execute("overseer apply", host).text)
            assertEquals("rolled-back", NexusCommandTerminalEngine.execute("overseer rollback", host).text)
            assertEquals("body:secret.txt", NexusCommandTerminalEngine.execute("overseer run phone cat secret.txt", host).text)

            // Freewifi Auto-Hone, Auto-Connect & Auto-Setup commands
            assertEquals("checklist-ok", NexusCommandTerminalEngine.execute("wifi status", host).text)
            assertEquals("honed-now", NexusCommandTerminalEngine.execute("wifi hone", host).text)
            assertEquals("autohone=false", NexusCommandTerminalEngine.execute("wifi autohone off", host).text)
            assertEquals("autoconnect=true", NexusCommandTerminalEngine.execute("wifi autoconnect on", host).text)
            assertEquals("broadcast=true", NexusCommandTerminalEngine.execute("wifi broadcast on", host).text)
            assertEquals("setup-live", NexusCommandTerminalEngine.execute("wifi setup", host).text)
        } finally {
            tmp.deleteRecursively()
        }
    }
}
