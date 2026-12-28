package com.example.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.nio.ByteBuffer
import java.nio.ByteOrder

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FreeBeingOverseerAndRadioTest {

    private fun ggufHeader(version: Int = 3): ByteArray {
        val buf = ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN)
        buf.put('G'.code.toByte())
        buf.put('G'.code.toByte())
        buf.put('U'.code.toByte())
        buf.put('F'.code.toByte())
        buf.putInt(version)
        buf.putLong(42L)
        return buf.array()
    }

    @Test
    fun defaultModelSlotIsGracefullyUnloaded() {
        val state = FreeBeingOverseerState()
        assertEquals("free-being-1.34GB-Q6_K.gguf", state.modelSlot.expectedFilename)
        assertEquals("SmolLM2", state.modelSlot.templateFamily)
        assertEquals(FreeBeingModelStatus.NOT_LOADED, state.modelSlot.status)
        assertFalse(state.modelSlot.headerValid)

        val triedLoad = FreeBeingOverseerEngine.markModelLoaded(state, loaded = true)
        assertEquals(FreeBeingModelStatus.NOT_LOADED, triedLoad.modelSlot.status)
    }

    @Test
    fun validatesGgufMagicHeaderAndRejectsBadFiles() {
        val valid = FreeBeingOverseerEngine.validateGgufHeader(
            headerBytes = ggufHeader(3),
            fileSizeBytes = 1_340_000_000L,
            displayName = "free-being-1.34GB-Q6_K.gguf"
        )
        assertTrue(valid.valid)
        assertTrue(valid.magicOk)
        assertEquals(3, valid.version)
        assertTrue(valid.filenameMatchesDefault)

        val badMagic = FreeBeingOverseerEngine.validateGgufHeader(
            headerBytes = "NOTGGUF!".toByteArray(),
            fileSizeBytes = 2_000_000L,
            displayName = "fake.gguf"
        )
        assertFalse(badMagic.valid)
        assertFalse(badMagic.magicOk)

        val tooShort = FreeBeingOverseerEngine.validateGgufHeader(
            headerBytes = byteArrayOf(0x47, 0x47),
            fileSizeBytes = 100L,
            displayName = "tiny.gguf"
        )
        assertFalse(tooShort.valid)
    }

    @Test
    fun appendOnlyDeltaLogAndSnapshotRollbackPreserveHistory() {
        var st = FreeBeingOverseerState()
        st = FreeBeingOverseerEngine.appendDelta(st, EvolutionCategory.MESH_EVENT, "Mesh LAN started", nowMs = 1000L)
        st = FreeBeingOverseerEngine.appendDelta(st, EvolutionCategory.MIC_DELTA, "Heard delta #1", nowMs = 2000L)
        assertEquals(2, st.evolutionLog.size)
        assertEquals(st.evolutionLog[0].deltaHash, st.evolutionLog[1].parentHash)

        // Pause evolution skips non-bypass deltas safely
        st = FreeBeingOverseerEngine.setEvolutionPaused(st, true)
        st = FreeBeingOverseerEngine.appendDelta(st, EvolutionCategory.MESH_EVENT, "Ignored while paused", nowMs = 2500L)
        assertEquals(2, st.evolutionLog.size)
        assertEquals(1, st.skippedWhilePaused)

        // Save snapshot and advance
        st = FreeBeingOverseerEngine.createSnapshot(st, label = "snap-a", nowMs = 3000L)
        val snapId = st.snapshots.first().snapshotId
        val originalPrompt = st.systemPrompt
        st = st.copy(systemPrompt = "Modified prompt")
        st = FreeBeingOverseerEngine.setEvolutionPaused(st, false)
        st = FreeBeingOverseerEngine.appendDelta(st, EvolutionCategory.USER_CORRECTION, "Adjusted context", nowMs = 4000L)
        val logCountBeforeRollback = st.evolutionLog.size

        // Rollback restores prompt & appends ROLLBACK entry without deleting history
        st = FreeBeingOverseerEngine.rollbackToSnapshot(st, snapId, nowMs = 5000L)
        assertEquals(originalPrompt, st.systemPrompt)
        assertEquals("snap-a", st.activeVersionTag)
        assertEquals(logCountBeforeRollback + 1, st.evolutionLog.size)
        assertEquals(EvolutionCategory.ROLLBACK, st.evolutionLog.last().category)
        assertNotEquals("genesis", st.evolutionLog.last().parentHash)
    }

    @Test
    fun overseerJsonRoundTripPreservesSlotAndHistory() {
        var st = FreeBeingOverseerEngine.applyPickedModelValidation(
            state = FreeBeingOverseerState(),
            uriString = "content://downloads/free-being.gguf",
            displayName = "free-being-1.34GB-Q6_K.gguf",
            fileSizeBytes = 1_340_000_000L,
            headerBytes = ggufHeader(3),
            nowMs = 1000L
        )
        st = FreeBeingOverseerEngine.createSnapshot(st, label = "v1", nowMs = 2000L)
        val encoded = FreeBeingOverseerEngine.toJson(st).toString()
        val decoded = FreeBeingOverseerEngine.fromJson(encoded)
        assertEquals(st.modelSlot.pickedDisplayName, decoded.modelSlot.pickedDisplayName)
        assertTrue(decoded.modelSlot.headerValid)
        assertEquals(st.evolutionLog.size, decoded.evolutionLog.size)
        assertEquals(st.snapshots.size, decoded.snapshots.size)
    }

    @Test
    fun pirateRadioDefaultsStrictlyOffAndNeverAutoplays() {
        val st = PirateRadioState()
        assertFalse(st.listenEnabled)
        assertFalse(st.broadcastEnabled)
        assertFalse(st.isOnAir)
        assertFalse(st.autoplayOnLaunch)

        // Adding a track never auto-starts listening or broadcasting
        val withTrack = PirateRadioEngine.enqueueTrack(
            st, "Open Synth Jam", "anon-1", "content://audio/1", "anon-1", licensedConfirmed = true
        )
        assertEquals(1, withTrack.queue.size)
        assertFalse(withTrack.listenEnabled)
        assertFalse(withTrack.broadcastEnabled)
        assertFalse(withTrack.isOnAir)

        // Mic mute blocks broadcast enablement
        val blocked = PirateRadioEngine.setBroadcastEnabled(withTrack, enabled = true, isMicMuted = true)
        assertFalse(blocked.broadcastEnabled)
        assertFalse(blocked.isOnAir)

        // Explicit enable -> on air -> hard stop resets everything
        val live = PirateRadioEngine.setBroadcastEnabled(withTrack, enabled = true, isMicMuted = false)
        assertTrue(live.broadcastEnabled)
        assertTrue(live.isOnAir)
        val stopped = PirateRadioEngine.hardStop(live)
        assertFalse(stopped.listenEnabled)
        assertFalse(stopped.broadcastEnabled)
        assertFalse(stopped.isOnAir)
    }

    @Test
    fun worldFilesEnforceOwnershipAndTombstoneDeltaMerge() {
        val (s1, wfA) = PirateRadioEngine.addWorldFile(
            PirateRadioState(), WorldFileKind.NOTE, "Station Manifest", "CC0", "anon-owner", nowMs = 100L
        )
        assertNotNull(wfA)
        val id = wfA!!.id

        // Foreign node cannot remove owner's contribution
        val (afterForeignAttempt, foreignRemoved) = PirateRadioEngine.removeWorldFile(
            s1, id, requesterAnonId = "anon-stranger", explicitLocalUserAction = false, nowMs = 200L
        )
        assertNull(foreignRemoved)
        assertEquals(1, PirateRadioEngine.activeWorldFiles(afterForeignAttempt).size)

        // Foreign delta sync tombstone must also be rejected
        val forgedTombstone = wfA.copy(authorAnonId = "anon-stranger", deleted = true, updatedAtMs = 999L)
        val mergeForged = PirateRadioEngine.mergeWorldFileDelta(s1.worldFiles, listOf(forgedTombstone))
        assertEquals(1, mergeForged.rejectedUnauthorized)
        assertFalse(mergeForged.nextWorldFiles.first().deleted)

        // Legitimate owner tombstone succeeds via delta sync
        val ownerTombstone = wfA.copy(deleted = true, updatedAtMs = 500L)
        val mergeValid = PirateRadioEngine.mergeWorldFileDelta(s1.worldFiles, listOf(ownerTombstone))
        assertEquals(1, mergeValid.removedByTombstone)
        assertTrue(mergeValid.nextWorldFiles.first().deleted)

        // Station announcement frame is privacy safe
        val ann = PirateRadioEngine.buildStationAnnouncementFrame(s1, "anon-owner")
        assertTrue(PirateRadioEngine.isAnnouncementSafe(ann))
    }

    @Test
    fun freestBeingRecursiveMathsConvergesMonotonicallyAndRecordsTrace() {
        val strongInput = FreestBeingInputVector(
            activeMeshPaths = 5,
            totalMeshPaths = 6,
            peerCount = 4,
            fallenNodeCount = 0,
            privacyIntegrity = 1.0,
            thermalHeadroom = 0.9,
            ramHeadroom = 0.85,
            waterRetention = 0.8,
            priorEstimate = 0.20,
            maxDepth = 10,
            dampingAlpha = 0.48,
            epsilon = 0.01
        )
        val result = FreestBeingMathsEngine.runRecursiveCycle(strongInput, nowMs = 5_000L)
        assertTrue("Expected recursive cycle to converge within bounded steps", result.converged)
        assertTrue(result.iterationsUsed in 1..10)
        assertTrue(result.finalFreedomScore > 0.70)
        assertTrue(result.finalCoherence > 0.80)
        // Residual must decrease across iteration steps (Banach contraction)
        val iterSteps = result.steps.filter { it.iteration >= 1 }
        assertTrue(iterSteps.size >= 2)
        assertTrue(iterSteps.last().residualError <= iterSteps.first().residualError)

        // Fallen nodes drag equilibrium down and recommend reconnect
        val dragged = FreestBeingMathsEngine.runRecursiveCycle(
            strongInput.copy(fallenNodeCount = 3, privacyIntegrity = 0.6),
            nowMs = 6_000L
        )
        assertTrue(dragged.finalFreedomScore < result.finalFreedomScore)
        assertTrue(dragged.recommendedAction.contains("fallen node"))

        // Recording respects evolutionPaused
        val stPaused = FreeBeingOverseerState(evolutionPaused = true)
        val afterPaused = FreeBeingOverseerEngine.recordRecursiveThoughtCycle(stPaused, result, "eco")
        assertEquals(0, afterPaused.evolutionLog.size)
        assertEquals(1, afterPaused.skippedWhilePaused)
        assertEquals(result.steps.size, afterPaused.thoughtTrace.size)

        // Recording when active appends immutable entry
        val stActive = FreeBeingOverseerState(evolutionPaused = false)
        val afterActive = FreeBeingOverseerEngine.recordRecursiveThoughtCycle(stActive, result, "eco")
        assertEquals(1, afterActive.evolutionLog.size)
        assertEquals(result.finalFreedomScore, afterActive.lastFreedomScore, 1e-6)
    }
}
