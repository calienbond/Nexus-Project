package com.example.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FallenNodeWatchdogTest {

    @Test
    fun computeBackoffMs_exponentialAndCapped() {
        assertEquals(15_000L, MeshWatchdogEngine.computeBackoffMs(0))
        assertEquals(30_000L, MeshWatchdogEngine.computeBackoffMs(1))
        assertEquals(60_000L, MeshWatchdogEngine.computeBackoffMs(2))
        assertEquals(120_000L, MeshWatchdogEngine.computeBackoffMs(3))
        assertEquals(240_000L, MeshWatchdogEngine.computeBackoffMs(4))
        assertEquals(300_000L, MeshWatchdogEngine.computeBackoffMs(5))
        assertEquals(300_000L, MeshWatchdogEngine.computeBackoffMs(20))
    }

    @Test
    fun reconcileFallenNodes_probesBackoffsRecoversAndRespectsPrivacyCap() {
        val fallenObs = listOf(
            ObservedNodeHealth(
                key = "mesh_anon-11",
                label = "Node 11",
                kind = FallenNodeKind.MESH_PEER,
                endpoint = "192.168.1.201",
                isHealthy = false,
                lastSeenMs = 1_000L,
                reason = "No beacon past 3m"
            )
        )

        // 1. First failure triggers immediate reconnect attempt #1 (15s backoff)
        val r1 = MeshWatchdogEngine.reconcileFallenNodes(
            existing = emptyList(),
            observed = fallenObs,
            autoReconnectEnabled = true,
            powerMode = PowerPrivacyMode.BALANCED,
            nowMs = 10_000L
        )
        assertEquals(1, r1.dueForReconnect.size)
        assertEquals(NodeLinkStatus.RECONNECTING, r1.entries.first().status)
        assertEquals(1, r1.entries.first().attempts)
        assertEquals(25_000L, r1.entries.first().nextRetryMs)

        // 2. Before backoff expires -> stays FALLEN, no duplicate probe
        val r2 = MeshWatchdogEngine.reconcileFallenNodes(
            existing = r1.entries,
            observed = fallenObs,
            autoReconnectEnabled = true,
            powerMode = PowerPrivacyMode.BALANCED,
            nowMs = 15_000L
        )
        assertTrue(r2.dueForReconnect.isEmpty())
        assertEquals(NodeLinkStatus.FALLEN, r2.entries.first().status)
        assertEquals(1, r2.entries.first().attempts)

        // 3. BATTERY_PRIVACY mode suppresses automatic probe even past backoff
        val rQuiet = MeshWatchdogEngine.reconcileFallenNodes(
            existing = r2.entries,
            observed = fallenObs,
            autoReconnectEnabled = true,
            powerMode = PowerPrivacyMode.BATTERY_PRIVACY,
            nowMs = 60_000L
        )
        assertTrue(rQuiet.dueForReconnect.isEmpty())

        // 4. Manual override probes even in BATTERY_PRIVACY mode
        val rManual = MeshWatchdogEngine.reconcileFallenNodes(
            existing = rQuiet.entries,
            observed = fallenObs,
            autoReconnectEnabled = true,
            powerMode = PowerPrivacyMode.BATTERY_PRIVACY,
            nowMs = 60_000L,
            forceManual = true
        )
        assertEquals(1, rManual.dueForReconnect.size)
        assertEquals(2, rManual.entries.first().attempts)

        // 5. Max attempts cap stops further automatic probing
        val maxedEntry = rManual.entries.first().copy(attempts = MeshWatchdogEngine.MAX_AUTO_RECONNECT_ATTEMPTS, nextRetryMs = 0L)
        val rCapped = MeshWatchdogEngine.reconcileFallenNodes(
            existing = listOf(maxedEntry),
            observed = fallenObs,
            autoReconnectEnabled = true,
            powerMode = PowerPrivacyMode.PERFORMANCE,
            nowMs = 999_000L
        )
        assertTrue(rCapped.dueForReconnect.isEmpty())
        assertEquals(NodeLinkStatus.FALLEN, rCapped.entries.first().status)

        // 6. Node returns healthy -> RECOVERED and attempts reset to 0
        val healedObs = listOf(fallenObs.first().copy(isHealthy = true, lastSeenMs = 1_000_000L))
        val rHealed = MeshWatchdogEngine.reconcileFallenNodes(
            existing = rCapped.entries,
            observed = healedObs,
            autoReconnectEnabled = true,
            powerMode = PowerPrivacyMode.BALANCED,
            nowMs = 1_000_000L
        )
        assertEquals(1, rHealed.newlyRecovered.size)
        assertEquals(0, rHealed.fallenCount)
        assertEquals(NodeLinkStatus.RECOVERED, rHealed.entries.first().status)
        assertEquals(0, rHealed.entries.first().attempts)
    }

    @Test
    fun evaluate_marksRecoveringWhenReconnectingFallenNodes() {
        val decision = MeshWatchdogEngine.evaluate(
            state = MeshWatchdogState(enabled = true),
            input = WatchdogCheckInput(
                lan47470Running = true,
                udp47801Running = true,
                cellularGatewayActive = false,
                storeForwardQueued = 0,
                thermalLevel = ThermalLevel.NORMAL,
                availableRamMb = 1200L,
                hasStagedApprovedUpgrade = false,
                peerLastSeenMs = emptyList(),
                fallenNodeCount = 2,
                reconnectingNodeCount = 1
            )
        )
        assertEquals(WatchdogHealth.RECOVERING, decision.health)
        assertTrue(decision.summary.contains("Probing 1 fallen node"))
    }
}
