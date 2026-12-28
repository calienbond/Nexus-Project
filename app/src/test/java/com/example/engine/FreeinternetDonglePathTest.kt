package com.example.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class FreeinternetDonglePathTest {

    @Test
    fun detectionHelper_matchesSsidAndFallsBackToGatewayOrDhcpPool() {
        assertTrue(DongleDetectionHelper.isSsidMatch("\"Freeinternet\""))
        assertTrue(DongleDetectionHelper.isSsidMatch("freeinternet"))
        assertFalse(DongleDetectionHelper.isSsidMatch("<unknown ssid>"))
        assertFalse(DongleDetectionHelper.isSsidMatch("HomeWifi"))

        assertTrue(DongleDetectionHelper.isGatewayMatch("192.168.1.100"))
        assertFalse(DongleDetectionHelper.isGatewayMatch("192.168.1.1"))

        assertTrue(DongleDetectionHelper.isIpv4InDongleSubnet("192.168.1.100"))
        assertTrue(DongleDetectionHelper.isIpv4InDongleDhcpPool("192.168.1.200"))
        assertTrue(DongleDetectionHelper.isIpv4InDongleDhcpPool("192.168.1.254"))
        assertFalse(DongleDetectionHelper.isIpv4InDongleDhcpPool("192.168.1.100"))
        assertFalse(DongleDetectionHelper.isIpv4InDongleDhcpPool("10.0.0.5"))

        // SSID withheld by Android permission rules -> gateway + subnet fallback joins cleanly
        val fallback = DongleDetectionHelper.evaluateDetection(
            rawSsid = "<unknown ssid>",
            gatewayIp = "192.168.1.100",
            localIpv4s = listOf("192.168.1.214"),
            wifiValidatedInternet = false,
            hasSeparateRealUplink = false
        )
        assertTrue(fallback.isJoined)
        assertFalse(fallback.detectedBySsid)
        assertTrue(fallback.detectedByGatewayOrSubnet)
        assertEquals("192.168.1.214", fallback.matchedLocalIp)
        assertEquals(DongleUplinkClassification.LIMITED_NO_SIM, fallback.uplinkClassification)

        // Separate cellular/other real uplink is distinguished from Limited Service dongle LAN
        val withSeparateUplink = DongleDetectionHelper.evaluateDetection(
            rawSsid = "Freeinternet",
            gatewayIp = "192.168.1.100",
            localIpv4s = listOf("192.168.1.201"),
            wifiValidatedInternet = false,
            hasSeparateRealUplink = true
        )
        assertTrue(withSeparateUplink.isJoined)
        assertEquals(DongleUplinkClassification.REAL_UPLINK, withSeparateUplink.uplinkClassification)

        // Absent dongle -> dormant without error
        val absent = DongleDetectionHelper.evaluateDetection(
            rawSsid = "CoffeeShop",
            gatewayIp = "10.0.0.1",
            localIpv4s = listOf("10.0.0.42"),
            wifiValidatedInternet = true,
            hasSeparateRealUplink = true
        )
        assertFalse(absent.isJoined)
    }

    @Test
    fun buildProbeTargets_prioritizesGatewayAndKnownPeersAndExcludesSelf() {
        val targets = DongleDetectionHelper.buildProbeTargets(
            localIp = "192.168.1.205",
            knownPeerIps = listOf("192.168.1.222", "10.0.0.9", "192.168.1.205")
        )
        assertEquals("192.168.1.100", targets.first())
        assertEquals("192.168.1.222", targets[1])
        assertFalse(targets.contains("192.168.1.205"))
        assertFalse(targets.contains("10.0.0.9"))
        assertTrue(targets.contains("192.168.1.200"))
        assertTrue(targets.contains("192.168.1.254"))
        assertEquals(55, targets.size) // .100 + 54 DHCP leases (200..254 minus .205)
    }

    @Test
    fun computeScanBackoff_respectsBatteryPrivacyMode() {
        val perf = DongleDetectionHelper.computeScanBackoffMs(0, 0, PowerPrivacyMode.PERFORMANCE)
        val bal = DongleDetectionHelper.computeScanBackoffMs(0, 2, PowerPrivacyMode.BALANCED)
        val bat = DongleDetectionHelper.computeScanBackoffMs(0, 0, PowerPrivacyMode.BATTERY_PRIVACY)
        assertEquals(15_000L, perf)
        assertEquals(80_000L, bal)
        assertEquals(90_000L, bat)
        assertEquals(20_000L, DongleDetectionHelper.computeScanBackoffMs(2, 5, PowerPrivacyMode.BALANCED))
    }

    @Test
    fun handshakeProtocol_roundTripsAndRejectsGarbage() {
        val hello = DongleHandshakeProtocol.formatHello("node-a", "Freewifi|1")
        assertTrue(hello.startsWith("NEXUS_HELLO|node-a|Freewifi_1|v1;"))
        val parsedHello = DongleHandshakeProtocol.parseHandshake(hello)
        assertNotNull(parsedHello)
        assertFalse(parsedHello!!.isAck)
        assertEquals("node-a", parsedHello.nodeId)
        assertEquals("Freewifi_1", parsedHello.label)
        assertTrue(parsedHello.capabilityTag.contains("PAGER>1G>2G>3G>4G>5G>WIFI_MESH"))

        val defaultLabel = DongleHandshakeProtocol.formatHello("node-c", "   ")
        assertTrue(defaultLabel.startsWith("NEXUS_HELLO|node-c|Freewifi|v1;"))
        assertEquals("Freewifi", DongleLanSpec.BROADCAST_NETWORK_NAME)
        assertTrue(DongleLanSpec.LINK_CHAIN_LABEL.contains("PAGER") && DongleLanSpec.LINK_CHAIN_LABEL.contains("1G") && DongleLanSpec.LINK_CHAIN_LABEL.contains("5G"))

        val ack = DongleHandshakeProtocol.formatAck("node-b", "Peer-B")
        val parsedAck = DongleHandshakeProtocol.parseHandshake(ack)
        assertNotNull(parsedAck)
        assertTrue(parsedAck!!.isAck)
        assertEquals("node-b", parsedAck.nodeId)

        // Legacy 3-part frames stay backwards-compatible
        val legacy = DongleHandshakeProtocol.parseHandshake("NEXUS_HELLO|old-node|Freewifi")
        assertNotNull(legacy)
        assertEquals("old-node", legacy!!.nodeId)
        assertEquals("", legacy.capabilityTag)

        assertNull(DongleHandshakeProtocol.parseHandshake("NEXUS_HEARD|node-a|hello"))
        assertTrue(DongleHandshakeProtocol.isLegacyHeardFrame("NEXUS_HEARD|node-a|hello"))
        assertNull(DongleHandshakeProtocol.parseHandshake("{\"magic\":\"LF_NEXUS_1\"}"))
    }

    @Test
    fun storeForwardQueue_dedupesExpiresAndPersists() {
        val now = 10_000L
        val m1 = DongleQueuedMessage("id1", "HEARD", "hello mesh", "n1", now, now + 60_000L)
        val dupId = DongleQueuedMessage("id1", "HEARD", "different", "n1", now, now + 60_000L)
        val dupBody = DongleQueuedMessage("id2", "HEARD", "hello mesh", "n1", now, now + 60_000L)
        val expired = DongleQueuedMessage("id3", "MESH", "old frame", "n1", 0L, now - 1L)
        val m2 = DongleQueuedMessage("id4", "MESH", "a|b\\c\nd", "n2", now, now + 60_000L)

        var q = emptyList<DongleQueuedMessage>()
        val r1 = MeshStoreForwardQueue.enqueue(q, m1, now)
        assertTrue(r1.second); q = r1.first
        assertFalse(MeshStoreForwardQueue.enqueue(q, dupId, now).second)
        assertFalse(MeshStoreForwardQueue.enqueue(q, dupBody, now).second)
        assertFalse(MeshStoreForwardQueue.enqueue(q, expired, now).second)
        val r2 = MeshStoreForwardQueue.enqueue(q, m2, now)
        assertTrue(r2.second); q = r2.first

        val tmp = File.createTempFile("dongle_sfw_test", ".txt")
        try {
            MeshStoreForwardQueue.saveToFile(tmp, q + expired)
            val (loaded, pruned) = MeshStoreForwardQueue.loadFromFile(tmp, now)
            assertEquals(1, pruned)
            assertEquals(2, loaded.size)
            assertEquals("a|b\\c\nd", loaded[1].payload)
        } finally {
            tmp.delete()
        }
    }

    @Test
    fun pathRoleLabel_neverMislabelsLimitedServiceAsOnlineInternet() {
        val localOnly = FreeinternetDongleState(
            presence = DonglePresenceState.JOINED_LOCAL_ONLY,
            isJoined = true,
            hasValidatedInternetOnWifi = false,
            uplinkClassification = DongleUplinkClassification.LIMITED_NO_SIM
        )
        assertEquals("Dongle LAN (local only, optional)", localOnly.pathRoleLabel)
        assertTrue(localOnly.uplinkClassification.label.contains("Limited Service"))
    }
}
