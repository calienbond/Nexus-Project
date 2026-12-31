package com.example.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class GeneExchangeAndOverseerAutoTuneTest {

    @Test
    fun signedGeneExchangeEnforcesOptInSendStagedReceiveApproveMergeAndRollback() {
        val seeds = NexusGeneEngine.seedGenes()
        val local = seeds.first { it.id == "G_FREE_WIFI" }

        // Never default broadcast: shareOptIn starts false
        assertFalse(local.shareOptIn)
        assertNull(NexusGeneEngine.buildSignedOptInFrame(local, originId = "peer-a"))

        // Explicit opt-in enables signed NXGENE1|S| frame generation
        val (optedList, optMsg) = NexusGeneEngine.toggleGeneShareOptIn(seeds, "G_FREE_WIFI", true)
        assertTrue(optMsg.contains("ON"))
        val optedGene = optedList.first { it.id == "G_FREE_WIFI" }
        val signedFrame = NexusGeneEngine.buildSignedOptInFrame(optedGene, originId = "peer-a", ttl = 3, packetId = "pkt001")
        assertNotNull(signedFrame)
        assertTrue(signedFrame!!.startsWith(NexusGeneEngine.SIGNED_PREFIX))

        // Verify bad CRC, expired TTL, self-origin, and unsigned frames are rejected
        var state = GeneExchangeState(genes = seeds)
        val (badCrcState, badCrcMsg) = NexusGeneEngine.verifyAndStageIncoming(state, signedFrame.replace("pkt001", "pkt002"), "self-node")
        assertTrue(badCrcMsg.contains("CRC32 mismatch"))
        assertTrue(badCrcState.stagedGenes.isEmpty())

        val (selfState, selfMsg) = NexusGeneEngine.verifyAndStageIncoming(state, signedFrame, localNodeId = "peer-a")
        assertTrue(selfMsg.contains("self-originated"))
        assertTrue(selfState.stagedGenes.isEmpty())

        val expired = NexusGeneEngine.buildSignedOptInFrame(optedGene, originId = "peer-a", ttl = 0, packetId = "pkt003")!!
        val (_, expMsg) = NexusGeneEngine.verifyAndStageIncoming(state, expired.replace("|peer-a|1|", "|peer-a|0|"), "self-node")
        assertTrue(expMsg.contains("CRC32") || expMsg.contains("TTL"))

        val (_, unsignedMsg) = NexusGeneEngine.verifyAndStageIncoming(state, NexusGeneEngine.encodeMeshFrame(optedGene), "self-node")
        assertTrue(unsignedMsg.contains("expected signed"))

        // Valid incoming frame stages DORMANT — does NOT auto-merge into active genes
        val (stagedState, stageMsg) = NexusGeneEngine.verifyAndStageIncoming(state, signedFrame, localNodeId = "self-node")
        assertTrue(stageMsg.contains("Staged dormant"))
        assertEquals(seeds.size, stagedState.genes.size)
        assertEquals(1, stagedState.stagedGenes.size)
        assertFalse(stagedState.stagedGenes.first().gene.shareOptIn)

        // Duplicate packet is deduped
        val (dupState, dupMsg) = NexusGeneEngine.verifyAndStageIncoming(stagedState, signedFrame, localNodeId = "self-node")
        assertTrue(dupMsg.contains("Deduped"))
        assertEquals(1, dupState.stagedGenes.size)

        // State JSON v2 round-trip preserves staged queue, seen IDs, and shareOptIn
        val decoded = NexusGeneEngine.parseStateJson(NexusGeneEngine.toPrettyStateJson(stagedState))
        assertEquals(1, decoded.stagedGenes.size)
        assertTrue("pkt001" in decoded.seenPacketIds)

        // Approve colliding ID forks beside local (never overwrites!) and records rollback snapshot
        val (approvedState, appMsg) = NexusGeneEngine.approveStagedGene(decoded, "pkt001")
        assertTrue(appMsg.contains("beside G_FREE_WIFI"))
        assertEquals(seeds.size + 1, approvedState.genes.size)
        assertTrue(approvedState.stagedGenes.isEmpty())
        assertEquals(seeds.size, approvedState.rollbackGenes.size)
        val forked = approvedState.genes.last()
        assertTrue(forked.id.startsWith("G_FREE_WIFI_P"))
        assertFalse(forked.shareOptIn)

        // 1-tap rollback restores prior genes cleanly
        val (rolledBack, rbMsg) = NexusGeneEngine.rollbackLastGeneMerge(approvedState)
        assertTrue(rbMsg.contains("Rolled back"))
        assertEquals(seeds.size, rolledBack.genes.size)
        assertTrue(rolledBack.rollbackGenes.isEmpty())

        // Dismiss removes staged entry without modifying active genes
        val (dismissed, disMsg) = NexusGeneEngine.dismissStagedGene(stagedState, "pkt001")
        assertTrue(disMsg.contains("Dismissed"))
        assertTrue(dismissed.stagedGenes.isEmpty())
        assertEquals(seeds.size, dismissed.genes.size)
    }

    @Test
    fun overseerAutoTuneObservesRecommendsAppliesRevertsAndPersists() {
        var profile = OverseerTuneProfile()
        profile = DeviceOverseerAutoTuneEngine.observe(
            profile,
            OverseerDeviceSample(
                availableRamMb = 720,
                thermalLevel = "MODERATE",
                avgTokPerSec = 5.4f,
                geneWinRate = 0.72f,
                meshPeerCount = 1,
                airGapped = false
            )
        )
        assertEquals(1, profile.sampleCount)
        assertTrue(profile.learnedRamSensitivity > 1.0f)

        val coolProposal = DeviceOverseerAutoTuneEngine.recommend(
            profile = profile,
            availableRamMb = 720,
            thermalLevel = "MODERATE",
            geneWinRate = 0.72f,
            airGapped = false,
            currentDensity = "balanced",
            currentFontScale = 1.0f
        )
        assertEquals("Cool Saver (Learned)", coolProposal.recommendedName)
        assertEquals(320, coolProposal.targetMaxTokens)
        assertTrue(coolProposal.differsFromCurrent)

        val (applied, appMsg) = DeviceOverseerAutoTuneEngine.applyProposal(profile, coolProposal)
        assertTrue(appMsg.contains("Cool Saver"))
        assertNotNull(applied.rollbackProfile)

        val roundTrip = DeviceOverseerAutoTuneEngine.parseJson(DeviceOverseerAutoTuneEngine.toPrettyJson(applied))
        assertEquals("Cool Saver (Learned)", roundTrip.profileName)
        assertEquals(320, roundTrip.targetMaxTokens)
        assertNotNull(roundTrip.rollbackProfile)

        val (reverted, revMsg) = DeviceOverseerAutoTuneEngine.revertLastApply(roundTrip)
        assertTrue(revMsg.contains("Reverted"))
        assertEquals("Balanced Free-Substrate", reverted.profileName)
        assertNull(reverted.rollbackProfile)

        val horizonProposal = DeviceOverseerAutoTuneEngine.recommend(
            profile = reverted.copy(learnedRamSensitivity = 0.9f),
            availableRamMb = 3600,
            thermalLevel = "NORMAL",
            geneWinRate = 0.85f,
            airGapped = false,
            currentDensity = "balanced",
            currentFontScale = 1.0f
        )
        assertEquals("Open Horizon (Learned)", horizonProposal.recommendedName)
        assertEquals(768, horizonProposal.targetMaxTokens)

        val directive = AppOperatorKnowledgeEngine.buildAppManualDirective(
            modelCount = 2,
            meshPeerCount = 1,
            calienState = CalienMatrixState(),
            airGapped = false,
            gradienceState = ConceptualGradienceState(),
            activeGenes = NexusGeneEngine.seedGenes(),
            overseerTune = applied
        )
        assertTrue(directive.contains("Overseer Auto-Tune:"))
        assertTrue(directive.length <= AppOperatorKnowledgeEngine.MAX_DIRECTIVE_CHARS)
    }
}
