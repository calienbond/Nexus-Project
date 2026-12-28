package com.example.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NeighborWifiAndOverseerTest {

    @Test
    fun beacon47801RoundTripPreservesFields() {
        val raw = NexusNeighborWifiEngine.encodeBeaconJson(
            peerId = "node_abc",
            label = "Neighbor One",
            coarseGeohash = "9q8y",
            hasGatewayUplink = true,
            guestIsolated = true,
            swarmOrderR = 0.88f,
            kind = "SFW",
            msgId = "m123",
            body = "hello offline mesh",
            ttl = 3
        )
        val parsed = NexusNeighborWifiEngine.decodeBeaconJson(raw)
        assertNotNull(parsed)
        assertEquals("SFW", parsed!!.kind)
        assertEquals("node_abc", parsed.fromPeerId)
        assertEquals("", parsed.coarseGeohash)
        assertTrue(parsed.hasGatewayUplink)
        assertTrue(parsed.guestIsolated)
        assertEquals("hello offline mesh", parsed.body)
        assertEquals(3, parsed.ttl)
        assertEquals("Freewifi", parsed.ssid)
    }

    @Test
    fun defaultHotspotProfileIsAlwaysBroadcastFreewifi() {
        val state = NeighborWifiState()
        assertEquals("Freewifi", NexusNeighborWifiEngine.DEFAULT_HOTSPOT_SSID)
        assertEquals("Freewifi", NexusNeighborWifiEngine.DEFAULT_HOTSPOT_PASSPHRASE)
        assertEquals("Freewifi", state.configuredSsid)
        assertEquals("Freewifi", state.configuredPassphrase)
        assertTrue(state.alwaysBroadcastHotspot)
    }

    @Test
    fun clientRateLimiterBlocksBurstAndRefillsAfterWindow() {
        val limiter = ClientRateLimiter(capacity = 3, windowMs = 10_000L)
        assertTrue(limiter.check("10.0.0.5|p1", 1_000L).allowed)
        assertTrue(limiter.check("10.0.0.5|p1", 1_000L).allowed)
        assertTrue(limiter.check("10.0.0.5|p1", 1_000L).allowed)
        assertFalse(limiter.check("10.0.0.5|p1", 1_000L).allowed)
        // Separate guest client is isolated with its own bucket
        assertTrue(limiter.check("10.0.0.6|p2", 1_000L).allowed)
        // Refills after full window
        assertTrue(limiter.check("10.0.0.5|p1", 12_000L).allowed)
    }

    @Test
    fun flowMetricsComputeHonestlyWithoutFakeValues() {
        val dNdt = NexusNeighborWifiEngine.computeNodeDeltaPerMin(
            listOf(0L to 1, 30_000L to 3)
        )
        assertEquals(4.0f, dNdt, 0.05f)
        val state = NeighborWifiState(takeCount = 4, giveCount = 3, storeForwardedCount = 3)
        assertEquals(1.5f, state.balanceRatioB, 0.01f)
    }

    @Test
    fun selfHostedOverlayConfigsContainNoPaidVendors() {
        val wg = NexusNeighborWifiEngine.buildSelfHostedWireGuardConfig("Home", "n1")
        val ygg = NexusNeighborWifiEngine.buildSelfHostedYggdrasilConfig("Home", "n1")
        assertTrue(wg.contains("[Interface]") && wg.contains("YOUR_HOST_OR_LAN_IP"))
        assertTrue(ygg.contains("MulticastInterfaces") && ygg.contains("47801"))
        assertFalse(wg.contains("tailscale", true) || wg.contains("nordvpn", true) || wg.contains("firebase", true))
        assertFalse(ygg.contains("tailscale", true) || ygg.contains("firebase", true))
    }

    @Test
    fun overseerApprovesSafeBundleAndHoldsExtremeOrBrokenBundle() {
        val baseline = StableBaselineSnapshot(
            versionLabel = "v8.0-baseline",
            equations = CustomTuningEquations(enabled = true)
        )
        val safeBundle = ParsedConfigUpdateBundle(
            versionLabel = "v8.1",
            summary = "Gentle tuning tweak",
            sha256 = "abcdef1234567890",
            customEquations = CustomTuningEquations(
                enabled = true,
                temperatureExpr = "0.7 - 0.1*ram",
                repeatPenaltyExpr = "1.1",
                maxTokensExpr = "512"
            ),
            plannerTitles = listOf("Link two phones on :47801")
        )
        val approveEval = UpgradeOverseerEngine.evaluateCandidate(safeBundle, baseline)
        assertEquals(OverseerVerdict.APPROVE, approveEval.verdict)
        assertTrue(approveEval.score >= 80)

        val badBundle = ParsedConfigUpdateBundle(
            versionLabel = "v9.9-bad",
            summary = "Broken runaway config",
            sha256 = "12",
            customEquations = CustomTuningEquations(
                enabled = true,
                temperatureExpr = "9.5",
                repeatPenaltyExpr = "bad(((",
                maxTokensExpr = "99999"
            ),
            plannerTitles = emptyList()
        )
        val holdEval = UpgradeOverseerEngine.evaluateCandidate(badBundle, baseline, ThermalLevel.CRITICAL, 200)
        assertEquals(OverseerVerdict.HOLD, holdEval.verdict)
        assertTrue(holdEval.score < 55)
    }
}
