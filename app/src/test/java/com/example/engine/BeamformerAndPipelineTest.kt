package com.example.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class BeamformerAndPipelineTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    // --- BeamformerDsp tests ---

    @Test
    fun delaySamples_symmetricSignAndZeroBroadside() {
        val d0 = BeamformerDsp.computeDelaySamples(0f, 0.12, 16_000)
        val dPos = BeamformerDsp.computeDelaySamples(45f, 0.12, 16_000)
        val dNeg = BeamformerDsp.computeDelaySamples(-45f, 0.12, 16_000)
        assertEquals(0.0, d0, 1e-6)
        assertTrue(dPos > 0.0)
        assertEquals(-dPos, dNeg, 1e-6)
    }

    @Test
    fun delayAndSumStereo_coherentBroadsideStrongerThanOutOfPhase() {
        val n = 512
        val sampleRate = 16_000
        val left = ShortArray(n) { i -> (sin(2.0 * PI * 1000.0 * i / sampleRate) * 16_000).toInt().toShort() }
        val rightSame = left.copyOf()
        val rightOpposite = ShortArray(n) { i -> (-left[i]).toShort() }

        val broadsideFrame = BeamformerDsp.delayAndSumStereo(left, rightSame, steeringAngleDeg = 0f, sampleRateHz = sampleRate)
        val cancelledFrame = BeamformerDsp.delayAndSumStereo(left, rightOpposite, steeringAngleDeg = 0f, sampleRateHz = sampleRate)

        assertTrue(broadsideFrame.isStereo)
        assertTrue("Broadside coherent signal should beat opposite-phase signal", broadsideFrame.beamRms > cancelledFrame.beamRms * 5f)
        assertTrue(broadsideFrame.spatialGainDb > 0f)
    }

    @Test
    fun estimateDoaCrossCorr_recoversPlantedPositiveLag() {
        val sampleRate = 16_000
        val spacingM = 0.12
        val plantedLag = 4
        val n = 512
        // Band-limited synthetic signal (sum of harmonics so correlation peak is sharp)
        val base = ShortArray(n + 20) { i ->
            val t = i.toDouble() / sampleRate
            val v = sin(2.0 * PI * 600.0 * t) + 0.7 * sin(2.0 * PI * 1300.0 * t) + 0.5 * sin(2.0 * PI * 2100.0 * t)
            (v * 6_000).toInt().toShort()
        }
        val left = ShortArray(n) { i -> base[i + 10] }
        val right = ShortArray(n) { i -> base[i + 10 + plantedLag] }

        val doa = BeamformerDsp.estimateDoaCrossCorr(left, right, micSpacingMeters = spacingM, sampleRateHz = sampleRate)
        assertNotNull(doa)
        val expectedSin = (plantedLag.toDouble() / ((spacingM / BeamformerDsp.SPEED_OF_SOUND_M_S) * sampleRate)).coerceIn(-1.0, 1.0)
        val expectedDeg = (kotlin.math.asin(expectedSin) * 180.0 / PI).toFloat()
        assertTrue("Expected DOA near $expectedDeg°, got $doa°", abs(doa!! - expectedDeg) <= 12f)
    }

    @Test
    fun monoFallback_isHonestNoFakeDoaOrSpatialGain() {
        val mono = ShortArray(256) { i -> (sin(2.0 * PI * 440.0 * i / 16_000) * 10_000).toInt().toShort() }
        val frame = BeamformerDsp.processMonoFallback(mono)
        assertFalse(frame.isStereo)
        assertNull(frame.estimatedDoaDeg)
        assertEquals(0f, frame.spatialGainDb, 1e-6f)
        assertTrue(frame.beamRms > 0f)
    }

    // --- OptInPipelineEngine & PersistentContextSnapshot tests ---

    @Test
    fun optInPipeline_defaultsAllOff() {
        val st = OptInPipelineState()
        assertEquals(0, st.inputs.activeCount)
        assertFalse(st.inputs.micArrayEnabled)
        assertFalse(st.inputs.sensorSignalEnabled)
        assertFalse(st.inputs.folderContextEnabled)
        assertFalse(st.inputs.meshContextEnabled)
        assertEquals(StageStatus.OFF, st.stageStatuses[OptInPipelineStage.OPT_IN_INPUTS])
    }

    @Test
    fun optInPipeline_resourceGateBlocksHotLowRamAndOverDepth() {
        val base = OptInPipelineState()
        val (hotState, hotReport) = OptInPipelineEngine.runPreRecursionChecks(
            base, availableRamMb = 2048, thermalLevel = "HOT", batteryPrivacyMode = false,
            requestedDepth = 1, maxDepth = 2, estimatedContextTokens = 256, stateHash = "h1"
        )
        assertFalse(hotReport.allowed)
        assertEquals(StageStatus.BLOCKED, hotState.stageStatuses[OptInPipelineStage.PRE_RECURSION_CHECKS])
        assertEquals(StageStatus.BLOCKED, hotState.stageStatuses[OptInPipelineStage.BOUNDED_SPECIALIST_INFERENCE])

        val (_, ramReport) = OptInPipelineEngine.runPreRecursionChecks(
            base, availableRamMb = 256, thermalLevel = "COOL", batteryPrivacyMode = false,
            requestedDepth = 1, maxDepth = 2, estimatedContextTokens = 256, stateHash = "h2"
        )
        assertFalse(ramReport.allowed)

        val (_, depthReport) = OptInPipelineEngine.runPreRecursionChecks(
            base, availableRamMb = 2048, thermalLevel = "COOL", batteryPrivacyMode = false,
            requestedDepth = 3, maxDepth = 2, estimatedContextTokens = 256, stateHash = "h3"
        )
        assertFalse(depthReport.allowed)

        val (warmState, warmReport) = OptInPipelineEngine.runPreRecursionChecks(
            base, availableRamMb = 2048, thermalLevel = "WARM", batteryPrivacyMode = false,
            requestedDepth = 1, maxDepth = 2, estimatedContextTokens = 256, stateHash = "h4"
        )
        assertTrue(warmReport.allowed)
        assertEquals(OptInPipelineEngine.MAX_BOUNDED_TOKENS_WARM, warmState.lastOutputTokenCap)
    }

    @Test
    fun optInPipeline_poisonedOutputBlocksMemoryAndClearsShare() {
        val poisoned = OptInPipelineEngine.recordPostTurnEval(
            state = OptInPipelineState(),
            isValidOutput = false,
            qualityScore = 0.1f,
            reason = "Degenerate loop",
            stateHash = "bad1",
            shareableSummary = "should never stage"
        )
        assertEquals(StageStatus.BLOCKED, poisoned.stageStatuses[OptInPipelineStage.POST_TURN_EVAL_MEMORY])
        assertNull(poisoned.pendingShare)
        assertEquals(0, poisoned.persistentContext.turnCount)
    }

    @Test
    fun optInPipeline_manualShareEncryptsWhenKeyedAndRefusesUnkeyedOrPii() {
        val staged = OptInPipelineEngine.recordPostTurnEval(
            state = OptInPipelineState(),
            isValidOutput = true,
            qualityScore = 0.88f,
            reason = "Clean",
            stateHash = "abc123456789",
            shareableSummary = "Local summary ready for mesh peer"
        )
        assertNotNull(staged.pendingShare)

        val (refusedState, refusedWrap) = OptInPipelineEngine.approveMeshShare(staged, passphrase = "")
        assertTrue(refusedWrap is MeshAutoCipherEngine.WrapResult.RefusedUnkeyed)
        assertEquals(StageStatus.BLOCKED, refusedState.stageStatuses[OptInPipelineStage.USER_APPROVED_MESH_SHARING])

        val (okState, okWrap) = OptInPipelineEngine.approveMeshShare(staged, passphrase = "strong-nexus-test-key")
        assertTrue(okWrap is MeshAutoCipherEngine.WrapResult.Encrypted)
        assertEquals(StageStatus.SHARED, okState.stageStatuses[OptInPipelineStage.USER_APPROVED_MESH_SHARING])

        val piiStaged = OptInPipelineEngine.recordPostTurnEval(
            state = OptInPipelineState(),
            isValidOutput = true,
            qualityScore = 0.9f,
            reason = "Clean",
            stateHash = "pii123456",
            shareableSummary = "Contact me at test@example.com for details"
        )
        val (piiBlocked, piiWrap) = OptInPipelineEngine.approveMeshShare(piiStaged, passphrase = "strong-nexus-test-key")
        assertNull(piiWrap)
        assertEquals(StageStatus.BLOCKED, piiBlocked.stageStatuses[OptInPipelineStage.USER_APPROVED_MESH_SHARING])
    }

    @Test
    fun optInPipeline_persistsContextLineageAtomically() {
        val storeFile = tempFolder.newFile("pipeline.state")
        var state = OptInPipelineEngine.updateInputSwitches(
            OptInPipelineState(),
            OptInInputSwitches(micArrayEnabled = true, folderContextEnabled = true)
        )
        state = OptInPipelineEngine.syncPersistentContext(
            state,
            folderSummary = "Notes (12 files)",
            engramHint = "Kuramoto Resonance",
            beamformerAngleDeg = 22.5f,
            micSpacingCm = 14.0f
        )
        state = OptInPipelineEngine.recordPostTurnEval(
            state, isValidOutput = true, qualityScore = 0.9f, reason = "ok",
            stateHash = "hash_one", shareableSummary = "turn 1 ok"
        )
        state = OptInPipelineEngine.recordPostTurnEval(
            state, isValidOutput = true, qualityScore = 0.92f, reason = "ok",
            stateHash = "hash_two", shareableSummary = "turn 2 ok"
        )
        assertTrue(OptInPipelineEngine.saveToFile(storeFile, state).isSuccess)

        val reloaded = OptInPipelineEngine.loadFromFile(storeFile)
        assertTrue(reloaded.inputs.micArrayEnabled)
        assertTrue(reloaded.inputs.folderContextEnabled)
        assertFalse(reloaded.inputs.meshContextEnabled)
        assertEquals(2, reloaded.persistentContext.turnCount)
        assertEquals("hash_one", reloaded.persistentContext.parentStateHash)
        assertEquals("hash_two", reloaded.persistentContext.lastStateHash)
        assertEquals("Notes (12 files)", reloaded.persistentContext.lastFolderSummary)
        assertEquals("Kuramoto Resonance", reloaded.persistentContext.lastEngramHint)
        assertEquals(22.5f, reloaded.persistentContext.beamformerAngleDeg, 0.01f)
        assertEquals(14.0f, reloaded.persistentContext.micSpacingCm, 0.01f)
        assertNotNull(reloaded.pendingShare)
    }

    // --- MeshComputeShareEngine tests ---

    @Test
    fun computeShare_defaultsOffAndEnforcesThermalBatteryGates() {
        val requesterId = MeshIdentityEngine.generateIdentity(nowMs = 1_000L)
        val workerId = MeshIdentityEngine.generateIdentity(nowMs = 2_000L)
        val req = MeshComputeShareEngine.buildSignedRequest(
            kind = ComputeJobKind.MATH_BATCH,
            payload = "10 20 30",
            senderPeerId = "peer_a",
            identity = requesterId,
            nowMs = 10_000L
        )
        assertNotNull(req)

        val offState = ComputeShareState()
        assertFalse(offState.shareComputeEnabled)
        val (_, offRes) = MeshComputeShareEngine.processIncomingRequest(
            offState, req!!, "worker_b", workerId,
            thermalLevel = "COOL", batteryPercent = 85, batteryPrivacyMode = false, nowMs = 11_000L
        )
        assertEquals(ComputeJobStatus.DECLINED_OFF, offRes.status)

        val onState = MeshComputeShareEngine.setShareEnabled(offState, true)
        val (_, warmRes) = MeshComputeShareEngine.processIncomingRequest(
            onState, req, "worker_b", workerId,
            thermalLevel = "WARM", batteryPercent = 85, batteryPrivacyMode = false, nowMs = 11_000L
        )
        assertEquals(ComputeJobStatus.DECLINED_THERMAL, warmRes.status)

        val (_, battRes) = MeshComputeShareEngine.processIncomingRequest(
            onState, req, "worker_b", workerId,
            thermalLevel = "COOL", batteryPercent = 25, batteryPrivacyMode = false, nowMs = 11_000L
        )
        assertEquals(ComputeJobStatus.DECLINED_BATTERY, battRes.status)
    }

    @Test
    fun computeShare_executesSignsCachesAndPersists() {
        val requesterId = MeshIdentityEngine.generateIdentity(nowMs = 1_000L)
        val workerId = MeshIdentityEngine.generateIdentity(nowMs = 2_000L)
        val req = MeshComputeShareEngine.buildSignedRequest(
            kind = ComputeJobKind.MATH_BATCH,
            payload = "10 20 30",
            senderPeerId = "peer_a",
            identity = requesterId,
            nowMs = 10_000L
        )!!

        val enabled = MeshComputeShareEngine.setShareEnabled(ComputeShareState(), true)
        val (afterFirst, firstRes) = MeshComputeShareEngine.processIncomingRequest(
            enabled, req, "worker_b", workerId,
            thermalLevel = "COOL", batteryPercent = 90, batteryPrivacyMode = false, nowMs = 12_000L
        )
        assertEquals(ComputeJobStatus.ACCEPTED_SIGNED, firstRes.status)
        assertTrue(firstRes.output.contains("sum=60.000"))
        assertTrue(MeshComputeShareEngine.verifyResult(firstRes))
        assertEquals(1, afterFirst.acceptedCount)

        val (afterSecond, secondRes) = MeshComputeShareEngine.processIncomingRequest(
            afterFirst, req, "worker_b", workerId,
            thermalLevel = "COOL", batteryPercent = 90, batteryPrivacyMode = false, nowMs = 13_000L
        )
        assertEquals(ComputeJobStatus.CACHE_HIT, secondRes.status)
        assertEquals(1, afterSecond.cacheHitCount)

        val store = tempFolder.newFile("compute.state")
        assertTrue(MeshComputeShareEngine.saveToFile(store, afterSecond).isSuccess)
        val reloaded = MeshComputeShareEngine.loadFromFile(store)
        assertTrue(reloaded.shareComputeEnabled)
        assertEquals(1, reloaded.acceptedCount)
        assertEquals(1, reloaded.cacheHitCount)
        assertEquals(1, reloaded.cacheByJobHash.size)
    }

    @Test
    fun computeShare_rejectsExecMarkersAndUnkeyedPlaintext() {
        val id = MeshIdentityEngine.generateIdentity(nowMs = 5_000L)
        assertNull(
            MeshComputeShareEngine.buildSignedRequest(
                kind = ComputeJobKind.INFERENCE_SUMMARY,
                payload = "install payload.apk via Runtime.getRuntime().exec",
                senderPeerId = "peer_x",
                identity = id
            )
        )

        val safeReq = MeshComputeShareEngine.buildSignedRequest(
            kind = ComputeJobKind.ENGRAM_DIGEST,
            payload = "Kuramoto phase coherence note",
            senderPeerId = "peer_x",
            identity = id
        )!!
        val unkeyed = MeshComputeShareEngine.wrapRequestForWire(safeReq, passphrase = "")
        assertTrue(unkeyed is MeshAutoCipherEngine.WrapResult.RefusedUnkeyed)

        val keyed = MeshComputeShareEngine.wrapRequestForWire(safeReq, passphrase = "mesh-compute-test-key")
        assertTrue(keyed is MeshAutoCipherEngine.WrapResult.Encrypted)
    }
}
