package com.example.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM tests for Nexus v11.2.4 upgrades:
 *  - Stasis-Wake Watchdog (`NXWAKE1|`) honoring Air-Gap & exponential backoff
 *  - Matrix Language Translator (`NXMAT1|`) lossless CRC32 codec & tamper rejection
 *  - Autonomous self-reflecting Micro-AI loop (auto-start/stop, hard N=3, last-2 failures)
 *  - Safe Nexus Sovereign Shell commands
 *  - Editable Gateway ParticipantTrustTier transitions
 */
class NexusV1124UnifiedTest {

    @Test
    fun stasisWake_formatsParsesRespectsAirGapAndRecovers() {
        val frame = StasisWakeAndMatrixEngine.formatWakeBeacon("local-a", "peer-b", 12345L)
        val parsed = StasisWakeAndMatrixEngine.parseWakeBeacon(frame)
        assertNotNull(parsed)
        assertEquals("local-a", parsed?.get("s"))
        assertEquals("peer-b", parsed?.get("t"))

        val nodes = listOf(MonitoredAiNode("peer-b", "AI Hub", "192.168.1.201:8080"))
        val (muted, mutedReceipts) = StasisWakeAndMatrixEngine.sweepDormantNodes("local-a", nodes, airGapped = true, nowMs = 1000L)
        assertEquals(WakeNodeStatus.AIRGAP_MUTED, muted.first().status)
        assertFalse(mutedReceipts.first().sent)

        val (swept, sentReceipts) = StasisWakeAndMatrixEngine.sweepDormantNodes("local-a", nodes, airGapped = false, nowMs = 2000L)
        assertTrue(sentReceipts.first().sent)
        assertEquals(WakeNodeStatus.RECOVERING, swept.first().status)
        assertEquals(30_000L, swept.first().backoffMs)

        val awake = StasisWakeAndMatrixEngine.markNodeAwake(swept, "peer-b", nowMs = 3000L)
        assertEquals(WakeNodeStatus.AWAKE, awake.first().status)
        assertEquals(0, awake.first().consecutiveMisses)
    }

    @Test
    fun matrixTranslator_roundTripsLosslesslyAndRejectsTampering() {
        val original = "Hello multi-being Nexus mesh! state_{t+1} = state_t + delta"
        val encoded = StasisWakeAndMatrixEngine.encodeMatrixFrame(original, sourceLang = "en", targetLang = "all", intentTag = "SYNC")
        assertTrue(encoded.wireFrame.startsWith(StasisWakeAndMatrixEngine.MATRIX_PREFIX))
        assertTrue(encoded.semanticTokens.contains("nexus"))

        val decoded = StasisWakeAndMatrixEngine.decodeMatrixFrame(encoded.wireFrame)
        assertTrue(decoded is VerifyResult.Accepted)
        assertEquals(original, (decoded as VerifyResult.Accepted).value.payloadText)
        assertEquals(encoded.crc32Hex, decoded.value.crc32Hex)

        // Tamper with checksum -> strictly rejected
        val tampered = encoded.wireFrame.dropLast(1) + if (encoded.wireFrame.last() == '0') '1' else '0'
        val bad = StasisWakeAndMatrixEngine.decodeMatrixFrame(tampered)
        assertTrue(bad is VerifyResult.Rejected)
    }

    @Test
    fun autonomousLoop_autoStopsOnCleanPassAndHardCapN3() {
        var st = AutonomousLoopState(autoEnabled = true, running = true)
        st = StasisWakeAndMatrixEngine.stepAutonomousLoop(st, "Clean health check", hadError = false, nowMs = 100L)
        assertFalse(st.running)
        assertEquals(0, st.currentCycle)
        assertEquals(1, st.journal.size)

        st = st.copy(running = true)
        st = StasisWakeAndMatrixEngine.stepAutonomousLoop(st, "", hadError = true, errorText = "E1 at A.kt:1", lesson = "Fix A", nowMs = 200L)
        st = StasisWakeAndMatrixEngine.stepAutonomousLoop(st, "", hadError = true, errorText = "E2 at B.kt:2", lesson = "Fix B", nowMs = 300L)
        st = StasisWakeAndMatrixEngine.stepAutonomousLoop(st, "", hadError = true, errorText = "E3 at C.kt:3", lesson = "Fix C", nowMs = 400L)
        assertEquals(LoopAction.ESCALATE_TO_HUMAN, st.lastAction)
        assertFalse(st.running)
        assertEquals(2, st.failureLedger.size)
        assertEquals(2, st.failureLedger.first().cycle)
        assertEquals(3, st.failureLedger.last().cycle)
    }

    @Test
    fun sovereignShell_executesSafeCommandsAndBlocksWakeInAirGap() {
        val ctx = ShellCommandContext(
            gatewayState = NexusConnectivityGatewayState(),
            loopState = AutonomousLoopState(),
            monitoredNodes = listOf(MonitoredAiNode("n1", "Peer", "192.168.1.200:47470")),
            heldSector = HeldFootprintSectorState(),
            guidedSetup = GuidedSetupState(stepCommsLinked = true),
            airGapped = true,
            siteCount = 2,
            blackboardCount = 42
        )
        assertTrue(NexusShellEngine.execute("status", ctx).output.contains("Setup=1/3"))
        assertTrue(NexusShellEngine.execute("gateway", ctx).output.contains("AdminPublic=BLOCKED"))
        assertTrue(NexusShellEngine.execute("wake", ctx).output.contains("blocked"))
        assertTrue(NexusShellEngine.execute("translate ping", ctx).output.contains("NXMAT1"))
        assertTrue(NexusShellEngine.execute("loop", ctx).output.contains("Ledger=0/2"))
        assertFalse(NexusShellEngine.execute("not_a_cmd", ctx).ok)
    }

    @Test
    fun gatewayTrustTiers_editBetweenLocalMeshSharedNetAndRevoked() {
        var gw = NexusConnectivityGatewayState()
        gw = NexusConnectivityGatewayEngine.authorizeParticipant(gw, "p1", "Phone-X", "192.168.1.210")
        assertEquals(ParticipantTrustTier.INTERNET_SHARED, gw.participants.first().trustTier)

        gw = NexusConnectivityGatewayEngine.setParticipantTrustTier(gw, "p1", ParticipantTrustTier.LOCAL_MESH_ALLOWED)
        assertEquals(ParticipantTrustTier.LOCAL_MESH_ALLOWED, gw.participants.first().trustTier)
        assertTrue(gw.participants.first().authorized)
        assertFalse(gw.participants.first().revoked)

        gw = NexusConnectivityGatewayEngine.setParticipantTrustTier(gw, "p1", ParticipantTrustTier.REVOKED)
        assertEquals(ParticipantTrustTier.REVOKED, gw.participants.first().trustTier)
        assertFalse(gw.participants.first().authorized)
        assertTrue(gw.participants.first().revoked)
    }
}
