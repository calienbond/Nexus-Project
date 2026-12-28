package com.example.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM tests for the modular Nexus Connectivity Gateway & Freewifi Dongle profile.
 */
class NexusConnectivityGatewayTest {

    @Test
    fun localWifiWithoutValidatedInternet_neverMislabelsAsInternetUplink() {
        val localWifi = GatewayInterfaceStatus(
            adapterType = GatewayAdapterType.WIFI_AP,
            interfaceName = "wlan0",
            connected = true,
            hasValidatedInternet = false,
            estimatedDownMbps = 72.0,
            estimatedUpMbps = 36.0,
            qualityScore = 80
        )
        val decision = NexusConnectivityGatewayEngine.evaluateUpstreamDecision(
            iface = localWifi,
            airGapped = false,
            sharingEnabled = true
        )
        assertEquals(UpstreamDecisionLabel.LOCAL_MESH_ONLY, decision.decision)
        assertFalse(decision.allowInternetRedistribution)
        assertTrue(decision.allowLocalNexusMesh)
        assertTrue(decision.rationale.contains("≠ internet"))
    }

    @Test
    fun validatedUpstream_respectsExplicitSharingOptInAndAirGap() {
        val cellular = GatewayInterfaceStatus(
            adapterType = GatewayAdapterType.USB_CELLULAR_MODEM,
            interfaceName = "wwan0",
            connected = true,
            hasValidatedInternet = true,
            estimatedDownMbps = 45.0,
            estimatedUpMbps = 12.0,
            qualityScore = 88
        )
        val standby = NexusConnectivityGatewayEngine.evaluateUpstreamDecision(cellular, airGapped = false, sharingEnabled = false)
        assertEquals(UpstreamDecisionLabel.STANDBY, standby.decision)
        assertFalse(standby.allowInternetRedistribution)
        assertTrue(standby.allowLocalNexusMesh)

        val ready = NexusConnectivityGatewayEngine.evaluateUpstreamDecision(cellular, airGapped = false, sharingEnabled = true)
        assertEquals(UpstreamDecisionLabel.EGRESS_READY, ready.decision)
        assertTrue(ready.allowInternetRedistribution)
        assertTrue(ready.confidenceScore >= 85)

        val gapped = NexusConnectivityGatewayEngine.evaluateUpstreamDecision(cellular, airGapped = true, sharingEnabled = true)
        assertEquals(UpstreamDecisionLabel.AIRGAP_BLOCKED, gapped.decision)
        assertFalse(gapped.allowInternetRedistribution)
        assertFalse(gapped.allowLocalNexusMesh)
    }

    @Test
    fun securityPolicy_blocksPublicAdminAndPrivateDeviceAccessAlways() {
        val state = NexusConnectivityGatewayEngine.updateSecurityPolicy(
            NexusConnectivityGatewayState(),
            securityMode = GatewaySecurityMode.WPA3_SAE,
            clientIsolation = true,
            explicitSharingAuthorization = true
        )
        assertEquals(GatewaySecurityMode.WPA3_SAE, state.securityPolicy.securityMode)
        assertTrue(state.securityPolicy.clientIsolation)
        assertTrue(NexusConnectivityGatewayEngine.isAdminExposureBlocked(state.securityPolicy))
        assertTrue(NexusConnectivityGatewayEngine.isPrivateDeviceAccessBlocked(state.securityPolicy))
    }

    @Test
    fun participants_authorizeRevokeAndEnforceDataCap() {
        var st = NexusConnectivityGatewayState(
            sharingLimits = GatewaySharingLimits(sharingEnabled = true, maxParticipants = 2, dataCapMb = 1L)
        )
        st = NexusConnectivityGatewayEngine.authorizeParticipant(st, "n1", "Phone-A", "192.168.1.201")
        st = NexusConnectivityGatewayEngine.authorizeParticipant(st, "n2", "Pi-B", "192.168.1.202")
        st = NexusConnectivityGatewayEngine.authorizeParticipant(st, "n3", "Blocked-C", "192.168.1.203")
        assertEquals(2, st.authorizedParticipantCount)

        st = NexusConnectivityGatewayEngine.revokeParticipant(st, "n1")
        assertEquals(1, st.authorizedParticipantCount)
        assertTrue(st.participants.first { it.nodeId == "n1" }.revoked)

        // Crossing 1 MB data cap automatically turns sharing off
        st = NexusConnectivityGatewayEngine.recordTransferBytes(st, "n2", 2L * 1024L * 1024L)
        assertFalse(st.sharingLimits.sharingEnabled)
        assertEquals(2L * 1024L * 1024L, st.bytesTransferredTotal)
    }

    @Test
    fun freewifiDongleHardwareProfile_matchesExactRfDhcpAndBandSpec() {
        val profile = GatewayDongleHardwareProfile()
        assertEquals("Freewifi", profile.ssid)
        assertTrue(profile.ssidBroadcast)
        assertEquals(GatewaySecurityMode.WPA2_AES_PSK, profile.securityMode)
        assertEquals("2.4G", profile.band)
        assertEquals("802.11 b/g/n/ax", profile.networkMode)
        assertEquals("20MHz/40MHz", profile.channelBandwidth)
        assertEquals("UNITED STATES", profile.countryCode)
        assertEquals("Auto", profile.channel)
        assertEquals("192.168.1.100", profile.gatewayIp)
        assertEquals("255.255.255.0", profile.subnetMask)
        assertEquals("192.168.1.200", profile.dhcpPoolStart)
        assertEquals("192.168.1.254", profile.dhcpPoolEnd)
        assertEquals(65535, profile.dhcpLeaseHours)
        assertEquals(listOf(2, 4, 5, 7, 12, 13, 17, 25, 26, 66), profile.fddLteBands)
        assertEquals(listOf(2, 4, 5), profile.wcdmaBands)
        assertTrue(profile.portMappingRule.contains("47470"))
        assertTrue(profile.ipv4FilterRule.contains("192.168.1.100"))
    }

    @Test
    fun selectBestUpstream_prefersValidatedInternetOverUnvalidatedLocalWifi() {
        val local = GatewayInterfaceStatus(GatewayAdapterType.WIFI_AP, "wlan0", true, false, qualityScore = 95)
        val eth = GatewayInterfaceStatus(GatewayAdapterType.ETHERNET, "eth0", true, true, estimatedDownMbps = 100.0, qualityScore = 70)
        val (best, decision) = NexusConnectivityGatewayEngine.selectBestUpstream(
            listOf(local, eth),
            airGapped = false,
            sharingEnabled = true
        )
        assertEquals(GatewayAdapterType.ETHERNET, best?.adapterType)
        assertEquals(UpstreamDecisionLabel.EGRESS_READY, decision.decision)
    }
}
