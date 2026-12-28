package com.example.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConnectivityFabricTest {

    @Test
    fun evaluate_scoresDormantVsMaximizedAndPicksBestRoute() {
        val dormant = ConnectivityFabricEngine.evaluate(
            ConnectivityFabricInput(watchdogEnabled = false)
        )
        assertEquals(0, dormant.resilienceScore)
        assertEquals(0, dormant.activePathCount)
        assertEquals(13, dormant.totalPathCount)
        assertEquals("Store-Forward Queue", dormant.bestRouteLabel)

        val partial = ConnectivityFabricEngine.evaluate(
            ConnectivityFabricInput(
                lan47470Running = true,
                lanPeerCount = 2,
                dongleJoined = false,
                watchdogEnabled = true
            )
        )
        assertEquals(26, partial.resilienceScore)
        assertEquals("LAN UDP (:47470)", partial.bestRouteLabel)
        assertEquals(FabricPathStatus.DORMANT, partial.paths.first { it.id == "dongle_lan" }.status)

        val full = ConnectivityFabricEngine.evaluate(
            ConnectivityFabricInput(
                lan47470Running = true,
                lanPeerCount = 1,
                udp47801Running = true,
                neighborPeerCount = 1,
                dongleJoined = true,
                dongleHasRealUplink = false,
                donglePeerCount = 1,
                acousticListening = true,
                gibberPhase = GibberLinkSessionPhase.GIBBERLINK_MODE,
                federationNodeCount = 1,
                federationReachableCount = 1,
                watchdogEnabled = true,
                portal47880Running = true,
                daughterTunnelLinked = true,
                shellSyncReady = true,
                homePowerHostActive = true,
                computeShareEnabled = true,
                inferenceCacheEntries = 3,
                pirateRadioActive = true
            )
        )
        assertEquals(100, full.resilienceScore)
        assertEquals(13, full.totalPathCount)
        assertEquals("Daughter PC Tunnel", full.bestRouteLabel)
        assertEquals(FabricPathStatus.LOCAL_ONLY, full.paths.first { it.id == "dongle_lan" }.status)
    }

    @Test
    fun buildMaximizePlan_respectsMicMuteAndBatteryPrivacyMode() {
        val quietPlan = ConnectivityFabricEngine.buildMaximizePlan(
            ConnectivityFabricInput(
                lan47470Running = false,
                udp47801Running = false,
                dongleJoined = true,
                micMuted = true,
                powerMode = PowerPrivacyMode.BATTERY_PRIVACY,
                dongleQueuedCount = 2,
                federationNodeCount = 1
            )
        )
        assertTrue(quietPlan.startLan47470)
        assertTrue(quietPlan.startUdp47801)
        assertTrue(quietPlan.scanDongleIfJoined)
        assertFalse(quietPlan.enableGibberLinkAudio)
        assertTrue(quietPlan.flushQueues)
        assertTrue(quietPlan.pingAllOpenAiNodes)
    }

    @Test
    fun expandedPhrasebook_coversTwentyPhrasesAcrossAllTwelveLanguages() {
        assertEquals(20, UniversalTranslatorEngine.OFFLINE_PHRASE_COUNT)
        val all = UniversalTranslatorEngine.translateToAllLanguages("battery low")
        assertEquals(12, all.size)
        assertEquals("Batería baja", all[SupportedLanguage.ES])
        assertEquals("Batterie faible", all[SupportedLanguage.FR])
        assertEquals("Betri iko chini", all[SupportedLanguage.SW])
        assertTrue(UniversalTranslatorEngine.translateToAllLanguages("unlisted phrase").isEmpty())

        val doc = UniversalTranslatorEngine.translateOffline("doctor", SupportedLanguage.EN, SupportedLanguage.JA, "seed")
        assertTrue(doc.matchedOffline)
        assertFalse(doc.offlineUnavailable)
        assertEquals("医者が必要です", doc.translatedText)
    }
}
