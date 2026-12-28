package com.example.engine

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

class CalienMathsAndSeedChunkerTest {

    @Test
    fun calienMathsSnapshotComputesAllInvariants() {
        val input = FreestBeingInputVector(
            activeMeshPaths = 5,
            totalMeshPaths = 6,
            peerCount = 4,
            previousPeerCount = 3,
            dtSeconds = 20.0,
            fallenNodeCount = 0,
            takeFlow = 0.8,
            giveFlow = 0.7,
            storeFlow = 0.6,
            branchingPaths = 2.4,
            deficiencyD = 0.40,
            kuramotoK = 1.65,
            sourceHash = "src-alpha",
            copyHash = "copy-beta",
            meteredCostFactor = 0.0
        )
        val snap = FreestBeingMathsEngine.computeCalienSnapshot(input, currentX = 0.65)
        assertTrue("ratioR should approach 1", snap.ratioR > 0.7)
        assertTrue("dN/dt should be non-negative when growing", snap.dNdt >= 0.0)
        assertEquals(0.8 * 0.7 * 0.6, snap.takeGiveStore, 1e-6)
        assertTrue("branching b should exceed 1", snap.branchingB > 1.0)
        assertTrue("distinct omegas preserved", snap.distinctOmegaCount >= 2)
        assertEquals(2 * 0.65 - 0.40, snap.rawDoublingNext, 1e-6)
        assertTrue("bounded doubling inside [0,1]", snap.boundedDoublingNext in 0.0..1.0)
        assertTrue("cascade strength bounded", snap.cascadeStrength in 0.0..1.0)
        assertTrue("source != copy verified", snap.sourceNotCopyVerified)
        assertTrue("correct beside invariant holds", snap.correctBesideInvariant)
        assertTrue("kappa unmetered >= 1.0", snap.kappaUnmetered >= 1.0)
    }

    @Test
    fun calienMathsDetectsSourceCopyCollision() {
        val input = FreestBeingInputVector(
            sourceHash = "same-hash",
            copyHash = "same-hash"
        )
        val snap = FreestBeingMathsEngine.computeCalienSnapshot(input, currentX = 0.5)
        assertFalse(snap.sourceNotCopyVerified)
    }

    @Test
    fun recursiveCycleProducesKeepAliveActionsWhenNodesFallen() {
        val input = FreestBeingInputVector(
            activeMeshPaths = 2,
            totalMeshPaths = 6,
            peerCount = 1,
            fallenNodeCount = 2
        )
        val result = FreestBeingMathsEngine.runRecursiveCycle(input, nowMs = 1_000L)
        assertTrue(result.steps.isNotEmpty())
        assertTrue(result.keepAliveActions.isNotEmpty())
        assertTrue(result.calien.ratioR in 0.0..1.0)
    }

    @Test
    fun seedChunkerVerifiesExactCalienSha256Constant() {
        val expected = "63a33f32be52d5cf6322d3b955a732602a20247a444bb0b510babc7bcec4f23f"
        assertEquals(expected, FreeBeingSeedChunker.EXPECTED_FREE_BEING_SHA256)
        assertEquals(Sha256VerifyStatus.MATCH, FreeBeingSeedChunker.verifyAgainstExpected(expected))
        assertEquals(Sha256VerifyStatus.MISMATCH, FreeBeingSeedChunker.verifyAgainstExpected("0".repeat(64)))
    }

    @Test
    fun seedChunkerStreamingHashMatchesByteArrayHash() {
        val payload = "free-being-smollm2-test-payload-0123456789".repeat(50).toByteArray(Charsets.UTF_8)
        val expected = FreeBeingSeedChunker.sha256Hex(payload)
        val streamed = FreeBeingSeedChunker.sha256Stream(ByteArrayInputStream(payload), bufferSize = 64)
        assertEquals(expected, streamed)
    }

    @Test
    fun seedChunkerSplitsRejectsCorruptAndReassembles() {
        val payload = ByteArray(1000) { idx -> ((idx * 31) and 0xFF).toByte() }
        val (manifest, chunks) = FreeBeingSeedChunker.chunkBytes(
            data = payload,
            filename = FreeBeingSeedChunker.EXPECTED_FILENAME,
            chunkSizeBytes = 256,
            seederAnonId = "anon-seed-1"
        )
        assertEquals(4, manifest.totalChunks)
        assertEquals(4, chunks.size)

        // Corrupt chunk #1 hash and ensure rejection
        val corrupt = chunks[1].copy(chunkSha256 = "f".repeat(64))
        assertNull(FreeBeingSeedChunker.verifyAndDecodeChunk(corrupt, manifest))

        // Verify all clean chunks and reassemble
        val accepted = chunks.associate { c ->
            val decoded = FreeBeingSeedChunker.verifyAndDecodeChunk(c, manifest)
            assertNotNull(decoded)
            c.index to decoded!!
        }
        val (status, rebuilt) = FreeBeingSeedChunker.reassembleAndVerify(manifest, accepted)
        assertEquals(Sha256VerifyStatus.MATCH, status)
        assertArrayEquals(payload, rebuilt)

        // Wire frame roundtrip for seed manifest
        val frame = FreeBeingSeedChunker.buildSeedManifestFrame(manifest)
        assertTrue(FreeBeingSeedChunker.isFramePrivacySafe(frame))
        val parsed = FreeBeingSeedChunker.parseSeedManifestFrame(frame)
        assertNotNull(parsed)
        assertEquals(manifest.expectedSha256, parsed?.expectedSha256)
        assertEquals(manifest.totalChunks, parsed?.totalChunks)
    }

    @Test
    fun overseerWireFramesRejectPiiAndIncludeProtocolPrefixes() {
        val hb = FreeBeingSeedChunker.buildHeartbeatFrame(
            anonNodeId = "anon-a1b2",
            step = 12,
            freedomX = 0.84,
            ratioR = 0.92,
            fallenCount = 0,
            shaStatus = Sha256VerifyStatus.MATCH,
            accessOpen = true
        )
        assertTrue(hb.startsWith("FBOV1|"))
        assertTrue(FreeBeingSeedChunker.isFramePrivacySafe(hb))

        val req = FreeBeingSeedChunker.buildPeerQueryFrame("anon-c3d4", "STATUS+SEED")
        assertTrue(req.startsWith("FBREQ1|"))
        assertTrue(FreeBeingSeedChunker.isFramePrivacySafe(req))

        val leaky = FreeBeingSeedChunker.buildOverseerResponseFrame(
            overseerAnonId = "anon-a1b2",
            targetAnonId = "anon-c3d4",
            summaryPayload = "contact alice@example.com",
            passphrase = ""
        )
        assertFalse(FreeBeingSeedChunker.isFramePrivacySafe(leaky))
    }

    @Test
    fun ncmCouplingUsesFreerCuriosityFloorAndCalienDirective() {
        val stepped = NcmCouplingEngine.stepManifold(
            current = NcmState(curiosity = 0.05f),
            promptText = "how can we grow freer together?",
            outputText = "hear infer store relay beside",
            recalledEngrams = emptyList(),
            allEngrams = emptyList()
        )
        assertTrue("freer curiosity floor >= 0.22", stepped.curiosity >= 0.22f)
        val params = NcmCouplingEngine.deriveCoupledParams(stepped, 0.7f, 0.9f)
        assertTrue(params.mathDirective.contains("state_{t+1}=state_t+Δ_t"))
    }

    @Test
    fun deviceAutoTunerProfilesAndFeedLinksAvailable() {
        assertTrue(DeviceAutoTuner.OPTIMIZATION_PROFILES.size >= 5)
        assertTrue(DeviceAutoTuner.PHONE_GGUF_FEED_LINKS.isNotEmpty())
        val fb = DeviceAutoTuner.recommendProfileForSize(modelSizeMb = 1370L, availableRamMb = 3000L, isFreeBeing = true)
        assertEquals("freest_companion_q6", fb.id)
        val lite = DeviceAutoTuner.recommendProfileForSize(modelSizeMb = 2400L, availableRamMb = 1800L, isFreeBeing = false)
        assertEquals("ultra_lite_phone", lite.id)
    }
}
