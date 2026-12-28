package com.example.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OverseerSubstrateTest {

    @Test
    fun contextAssemblerRespectsTogglesAndBudgetAndIncludesExpandedAtlas() {
        val sources = OverseerContextSources(
            meshWatchdogSummary = "Mesh ON (2 peers) · Watchdog HEALTHY",
            radioWorldSummary = "ON-AIR · 3 world files",
            forgeWorkspaceSummary = "NexusWorkspace",
            chatEngramsSummary = "Engrams: alpha, beta",
            optedInFolderSummary = "SECRET_FOLDER_NOTE.txt",
            optedInMicSummary = "PRIVATE_MIC_TEXT"
        )
        val defaultToggles = OverseerContextToggles()
        val bundle = OverseerContextAssembler.assemble(
            toggles = defaultToggles,
            sources = sources,
            activeContextLength = 1024,
            role = "reasoning",
            compactAtlas = false
        )
        assertTrue(bundle.promptBlock.contains(ModelCapabilityAtlas.MARKER))
        assertTrue(bundle.promptBlock.contains("Mesh ON"))
        assertTrue(bundle.promptBlock.contains("ON-AIR"))
        assertTrue(bundle.promptBlock.contains("NexusWorkspace"))
        assertFalse("Opt-in folder must be excluded by default", bundle.promptBlock.contains("SECRET_FOLDER_NOTE.txt"))
        assertFalse("Opt-in mic must be excluded by default", bundle.promptBlock.contains("PRIVATE_MIC_TEXT"))
        assertTrue(bundle.estimatedTokens <= bundle.budgetTokens + 2)

        val giant = "X".repeat(8000)
        val clipped = OverseerContextAssembler.assemble(
            toggles = OverseerContextToggles(includeOptedInFolder = true, includeOptedInMic = true),
            sources = OverseerContextSources(
                meshWatchdogSummary = giant,
                optedInFolderSummary = "included-folder",
                optedInMicSummary = "included-mic"
            ),
            activeContextLength = 512,
            compactAtlas = true
        )
        assertTrue(clipped.truncated)
        assertTrue(clipped.estimatedTokens <= clipped.budgetTokens + 2)
    }

    @Test
    fun checkpointEngineIsOffByDefaultAndEnforcesEncryptionIntegrityAndBounds() {
        val state = FreeBeingOverseerState(
            currentStep = 7,
            activeVersionTag = "fb-s7",
            lastSyncedDeltaHash = "abc123def456",
            latestEcosystemSummary = "Mesh ON (3 peers)",
            systemPrompt = "Test prompt for Calien"
        )
        assertFalse("hostPeerCheckpointsEnabled must default to false", state.hostPeerCheckpointsEnabled)

        val encFrame = OverseerCheckpointEngine.encodeCheckpointFrame(
            state = state,
            originAnonId = "peer-alpha",
            passphrase = "strong-mesh-passphrase"
        )
        assertTrue(encFrame.startsWith(OverseerCheckpointEngine.WIRE_PREFIX))
        assertTrue(encFrame.contains("|ENC|"))

        // Wrong passphrase must fail cleanly
        assertNull(OverseerCheckpointEngine.decodeCheckpointFrame(encFrame, passphrase = "wrong-passphrase"))

        // Correct passphrase decrypts & verifies
        val decoded = OverseerCheckpointEngine.decodeCheckpointFrame(encFrame, passphrase = "strong-mesh-passphrase", nowMs = 1000L)
        assertNotNull(decoded)
        val rec = requireNotNull(decoded)
        assertTrue(rec.encryptedPayload)
        assertTrue(rec.verified)
        assertEquals("peer-alpha", rec.originAnonId)

        // Default OFF rejects storing checkpoint
        val rejectedList = OverseerCheckpointEngine.acceptCheckpointIfOptedIn(
            existing = emptyList(),
            incoming = rec,
            hostOptInEnabled = false
        )
        assertTrue(rejectedList.isEmpty())

        // Opt-in ON accepts & deduplicates
        val acceptedOnce = OverseerCheckpointEngine.acceptCheckpointIfOptedIn(emptyList(), rec, hostOptInEnabled = true)
        val acceptedTwice = OverseerCheckpointEngine.acceptCheckpointIfOptedIn(acceptedOnce, rec, hostOptInEnabled = true)
        assertEquals(1, acceptedTwice.size)

        // Enforce MAX_CHECKPOINTS cap
        var bounded = emptyList<PeerCheckpointRecord>()
        for (i in 0 until OverseerCheckpointEngine.MAX_CHECKPOINTS + 5) {
            bounded = OverseerCheckpointEngine.acceptCheckpointIfOptedIn(
                existing = bounded,
                incoming = rec.copy(checkpointId = "cp_$i", deltaHash = "hash_$i", byteSize = 128),
                hostOptInEnabled = true
            )
        }
        assertTrue(bounded.size <= OverseerCheckpointEngine.MAX_CHECKPOINTS)

        // Metadata fallback omits prompt and blocks PII
        val metaFrame = OverseerCheckpointEngine.encodeCheckpointFrame(state, originAnonId = "peer-beta", passphrase = "")
        assertTrue(metaFrame.contains("|META|"))
        val metaDecoded = requireNotNull(OverseerCheckpointEngine.decodeCheckpointFrame(metaFrame, passphrase = ""))
        assertFalse(metaDecoded.encryptedPayload)
        assertEquals("", metaDecoded.systemPrompt)

        // Restore saves a safety snapshot and appends ROLLBACK without erasing history
        val restored = OverseerCheckpointEngine.restoreFromCheckpoint(
            state = state.copy(latestEcosystemSummary = "Current state"),
            checkpoint = rec,
            nowMs = 2000L
        )
        assertEquals("Mesh ON (3 peers)", restored.latestEcosystemSummary)
        assertTrue(restored.snapshots.any { it.versionTag.startsWith("pre-restore-") })
        assertTrue(restored.evolutionLog.any { it.category == EvolutionCategory.ROLLBACK })
    }

    @Test
    fun safeDeltaProposalStagesAndAppliesWithBackupSnapshot() {
        val initial = FreeBeingOverseerState(currentStep = 3, systemPrompt = "Original prompt")
        val prop = OverseerCheckpointEngine.stageDeltaProposal(
            kind = "PROMPT",
            title = "Tighter grounding",
            summary = "Adds extra grounding sentence.",
            proposedContent = "Original prompt\nStay grounded."
        )
        assertEquals("STAGED", prop.status)
        val applied = OverseerCheckpointEngine.applyProposal(initial, prop, nowMs = 3000L)
        assertTrue(applied.systemPrompt.contains("Stay grounded."))
        assertTrue(applied.snapshots.isNotEmpty())
        assertTrue(applied.evolutionLog.any { it.summary.contains("Tighter grounding") })
    }

    @Test
    fun chunkTransferRoundTripsRejectsCorruptAndVerifiesFullSha256() {
        val payload = ByteArray(1024) { idx -> (idx * 31 % 251).toByte() }
        val (manifest, chunks) = FreeBeingSeedChunker.chunkBytes(
            data = payload,
            filename = "test-seed.gguf",
            chunkSizeBytes = 256,
            seederAnonId = "seeder-01"
        )
        assertEquals(4, chunks.size)

        // REQ frame round-trip
        val reqFrame = OverseerChunkTransferEngine.buildChunkRequestFrame("req-01", manifest.expectedSha256, listOf(0, 1, 2, 3, 9))
        val parsedReq = requireNotNull(OverseerChunkTransferEngine.parseChunkRequestFrame(reqFrame))
        assertEquals("req-01", parsedReq.first)
        assertEquals(listOf(0, 1, 2, 3), parsedReq.third)

        var session = ChunkTransferSession(manifest = manifest, status = ChunkTransferSession.TransferStatus.PULLING)
        val storage = mutableMapOf<Int, ByteArray>()

        // Tampered chunk must be rejected
        val corruptChunk = chunks[1].copy(chunkSha256 = "0000000000000000")
        val (afterCorrupt, okCorrupt) = OverseerChunkTransferEngine.ingestChunk(session, corruptChunk, storage)
        assertFalse(okCorrupt)
        assertEquals(1, afterCorrupt.rejectedCount)
        assertEquals(1, afterCorrupt.retryCount)
        session = afterCorrupt

        // Valid chunks round-trip through wire frames and complete with MATCH verification
        for (chunk in chunks) {
            val wire = OverseerChunkTransferEngine.buildChunkDataFrame(manifest.expectedSha256.take(16), chunk)
            val parsed = requireNotNull(OverseerChunkTransferEngine.parseChunkDataFrame(wire))
            val (nextSession, accepted) = OverseerChunkTransferEngine.ingestChunk(session, parsed.second, storage)
            assertTrue(accepted)
            session = nextSession
            val ack = OverseerChunkTransferEngine.buildChunkAckFrame("req-01", manifest.expectedSha256.take(16), chunk.index)
            assertTrue(ack.startsWith("${OverseerChunkTransferEngine.WIRE_PREFIX}ACK|"))
        }
        assertEquals(ChunkTransferSession.TransferStatus.COMPLETE_VERIFIED, session.status)
        assertEquals(1f, session.progressRatio, 0.001f)
    }

    @Test
    fun vesselStateBridgeRoundTripsAndPreservesLegacyCompatibility() {
        val full = VesselWallpaperState(
            resonance = 0.81f,
            coherence = 0.77f,
            swarmOrderR = 0.66f,
            overseerStep = 14,
            peerCount = 5,
            ratioR = 0.88f,
            radioOnAir = true,
            isInferring = true,
            relayActive = true,
            distinctOmegaCount = 7,
            wallpaperMirrorEnabled = false
        )
        val json = VesselStateBridge.toJsonString(full)
        val restored = VesselStateBridge.fromJsonString(json)
        assertEquals(14, restored.overseerStep)
        assertEquals(5, restored.peerCount)
        assertEquals(0.88f, restored.ratioR, 0.001f)
        assertTrue(restored.radioOnAir)
        assertTrue(restored.isInferring)
        assertTrue(restored.relayActive)
        assertEquals(7, restored.distinctOmegaCount)
        assertFalse(restored.wallpaperMirrorEnabled)

        // Legacy JSON missing new fields falls back cleanly to safe defaults
        val legacyJson = """{"resonance":0.55,"coherence":0.60,"swarmOrderR":0.40}"""
        val legacy = VesselStateBridge.fromJsonString(legacyJson)
        assertEquals(0.55f, legacy.resonance, 0.001f)
        assertEquals(0, legacy.overseerStep)
        assertTrue(legacy.wallpaperMirrorEnabled)
        assertFalse(legacy.radioOnAir)
    }

    @Test
    fun expandedModelCapabilityAtlasIncludesAllNewSubstrates() {
        val full = ModelCapabilityAtlas.fullMap("reasoning")
        assertTrue(full.contains("Overseer"))
        assertTrue(full.contains("Foreground Relay Service"))
        assertTrue(full.contains("FBCP1"))
        assertTrue(full.contains("FBCHK1"))
        assertTrue(full.contains("wallpaper"))
        val compact = ModelCapabilityAtlas.compactMap("main")
        assertTrue(compact.contains("Pirate Radio"))
        assertTrue(compact.contains("Relay Svc"))
        assertTrue(compact.contains("Wallpaper"))
    }
}
