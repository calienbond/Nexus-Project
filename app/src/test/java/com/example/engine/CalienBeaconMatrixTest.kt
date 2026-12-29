package com.example.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CalienBeaconMatrixTest {

    @Test
    fun multiplicativeInverseResidualHoldsAndGuardsZero() {
        val phiResidual = CalienBeaconMatrixEngine.multiplicativeInverseResidual(1.618)
        val sevenResidual = CalienBeaconMatrixEngine.multiplicativeInverseResidual(7.0)
        assertTrue("Expected phi residual < 1e-12, got $phiResidual", phiResidual < 1e-12)
        assertTrue("Expected 7.0 residual < 1e-12, got $sevenResidual", sevenResidual < 1e-12)

        assertEquals(1.0, CalienBeaconMatrixEngine.multiplicativeInverseResidual(0.0), 0.0)
        assertEquals(1.0, CalienBeaconMatrixEngine.multiplicativeInverseResidual(Double.NaN), 0.0)
        assertEquals(1.0, CalienBeaconMatrixEngine.multiplicativeInverseResidual(Double.POSITIVE_INFINITY), 0.0)

        assertNull(CalienBeaconMatrixEngine.mirrorInverse(0.0))
        val inv = CalienBeaconMatrixEngine.mirrorInverse(4.0)
        assertNotNull(inv)
        assertEquals(0.25, inv!!, 1e-12)
    }

    @Test
    fun shareFlowScalesAndClampsCleanly() {
        val scaled = CalienBeaconMatrixEngine.shareFlow(
            upstreamFlow = 100.0,
            limitRatio = 0.5,
            bandwidthFactor = 0.8,
            capRemainingRatio = 1.0,
            thermalFactor = 0.5
        )
        assertEquals(20.0, scaled, 1e-9)

        val clamped = CalienBeaconMatrixEngine.shareFlow(
            upstreamFlow = 100.0,
            limitRatio = 2.0,
            bandwidthFactor = 1.5,
            capRemainingRatio = -0.3,
            thermalFactor = 1.0
        )
        assertEquals(0.0, clamped, 1e-9)

        val negativeUp = CalienBeaconMatrixEngine.shareFlow(
            upstreamFlow = -50.0,
            limitRatio = 1.0,
            bandwidthFactor = 1.0,
            capRemainingRatio = 1.0,
            thermalFactor = 1.0
        )
        assertEquals(0.0, negativeUp, 1e-9)
    }

    @Test
    fun stepHorizonAdvancesAllTenNexiAndAppendsSnapshotWithHash() {
        val initial = CalienMatrixState()
        assertEquals(10, initial.cells.size)
        assertEquals(0, initial.history.size)

        val next = CalienBeaconMatrixEngine.stepHorizon(initial, epsilonShock = 0.02, nowMs = 123456L)
        assertEquals(1, next.stepIndex)
        assertEquals(10, next.cells.size)
        assertEquals(1, next.history.size)
        assertTrue("Expected Var(ω) > 0, got ${next.varOmega}", next.varOmega > 0.0)

        val snap = next.history.single()
        assertEquals(1, snap.stepIndex)
        assertEquals(123456L, snap.timestampMs)
        assertEquals(64, snap.stateHash.length)
        assertTrue(snap.stateHash.all { it in '0'..'9' || it in 'a'..'f' })
        assertTrue(next.cells.zip(initial.cells).all { (a, b) -> a.stateValue > b.stateValue })
    }

    @Test
    fun stepHorizonReseedsOmegaDiversityWhenCollapsed() {
        val flatCells = HorizonNexusKind.entries.map { HorizonCell(kind = it, omega = 0.5) }
        val collapsed = CalienMatrixState(cells = flatCells)
        assertEquals(0.0, collapsed.varOmega, 1e-12)

        val recovered = CalienBeaconMatrixEngine.stepHorizon(collapsed)
        assertTrue("Expected re-seeded Var(ω) > 0, got ${recovered.varOmega}", recovered.varOmega > 0.0)
    }

    @Test
    fun beaconRoundTripPreservesFieldsAndRejectsTamperedCrc() {
        val stepped = CalienBeaconMatrixEngine.stepHorizon(CalienMatrixState())
        val emitted = CalienBeaconMatrixEngine.emitBeacon("node-alpha", stepped, HorizonNexusKind.COSMOS)

        assertTrue(emitted.wireFrame.startsWith(CalienBeaconMatrixEngine.BEACON_PREFIX))
        assertTrue(emitted.tollZero)
        assertTrue(emitted.exitAllowed)

        val parsed = CalienBeaconMatrixEngine.parseBeacon(emitted.wireFrame)
        assertTrue(parsed is VerifyResult.Accepted)
        val frame = (parsed as VerifyResult.Accepted).value
        assertEquals("node-alpha", frame.senderId)
        assertEquals(HorizonNexusKind.COSMOS, frame.nexus)
        assertEquals(stepped.stepIndex, frame.stepIndex)
        assertTrue(frame.tollZero)
        assertTrue(frame.exitAllowed)
        assertTrue(frame.consent)
        assertEquals(emitted.stateHash, frame.stateHash)

        val tampered = emitted.wireFrame.replace("toll=0", "toll=1")
        val rejected = CalienBeaconMatrixEngine.parseBeacon(tampered)
        assertTrue(rejected is VerifyResult.Rejected)
    }

    @Test
    fun horizonAwarePredicateEscalatesOnMirrorInstabilityAndAnnotatesHealthyRun() {
        val unstable = MicroAiLoopHarnessEngine.evaluateHorizonAwarePredicate(
            currentCycle = 1,
            p1 = 0.35,
            p2 = 0.55,
            ledger = emptyList(),
            mirrorX = 0.0,
            varOmega = 0.12
        )
        assertEquals(LoopAction.ESCALATE_TO_HUMAN, unstable.action)
        assertTrue(unstable.reason.contains("Mirror inverse instability"))

        val healthy = MicroAiLoopHarnessEngine.evaluateHorizonAwarePredicate(
            currentCycle = 1,
            p1 = 0.35,
            p2 = 0.55,
            ledger = emptyList(),
            mirrorX = 1.618,
            varOmega = 0.12
        )
        assertEquals(LoopAction.REDRAFT, healthy.action)
        assertTrue(healthy.reason.contains("Ex(P)→next seed"))
        assertTrue(healthy.reason.contains("distinct"))
    }

    @Test
    fun sharedBlackboardAutoPullStatsTracksPulledAndTotalActive() {
        val entries = listOf(
            BlackboardEntry(source = "mesh", quantTag = "Q4", summary = "Calien beacon horizon relay active"),
            BlackboardEntry(source = "math", quantTag = "Q4", summary = "Multiplicative inverse mirror stable"),
            BlackboardEntry(source = "archive", quantTag = "ARCH", summary = "Old tombstoned marker", tombstoned = true)
        )
        val stats = SharedBlackboard.autoPullStats(entries, query = "calien horizon")
        assertEquals(2, stats.totalActiveCount)
        assertEquals(2, stats.pulledCount)
        assertTrue(stats.contextBlock.contains("Calien beacon"))

        val empty = SharedBlackboard.autoPullStats(emptyList(), query = "anything")
        assertEquals(0, empty.totalActiveCount)
        assertEquals(0, empty.pulledCount)
        assertEquals("", empty.contextBlock)
    }
}
