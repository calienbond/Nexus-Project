package com.example.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class Synthesis11SliceTest {

    @Test
    fun atomicJournal_appendsReadsAndBlackboardArchivesOverflowWithBfskShortReceipt() {
        val dir = Files.createTempDirectory("nexus_jtest").toFile()
        try {
            val target = File(dir, "state.json")
            assertTrue(AtomicFileStore.appendJournalEntry(target, "line-1").isSuccess)
            assertTrue(AtomicFileStore.appendJournalEntry(target, "line-2").isSuccess)
            val entries = AtomicFileStore.readJournalEntries(target)
            assertEquals(listOf("line-1", "line-2"), entries)

            val archive = File(dir, "bb_overflow.jsonl")
            var bb = emptyList<BlackboardEntry>()
            repeat(SharedBlackboard.MAX_SLOTS) { idx ->
                bb = SharedBlackboard.append(bb, "main", "entry $idx", overflowArchiveFile = archive)
            }
            // Append BFSK receipt near/at full capacity -> triggers SHORT quantTag + overflow archive + tombstone
            bb = SharedBlackboard.appendAcousticReceipt(
                current = bb,
                bandLabel = "Audible",
                decodedText = "hello across room with a longer test payload exceeding sixty four characters easily",
                crcValid = true,
                overflowArchiveFile = archive
            )
            assertTrue(bb.size <= SharedBlackboard.MAX_SLOTS)
            assertTrue(bb.any { it.tombstoned })
            assertTrue(bb.last().source == "bfsk_rx")
            assertEquals("SHORT", bb.last().quantTag)
            assertTrue(AtomicFileStore.readJournalEntries(archive).isNotEmpty())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun watchdogAutoCodec_ecdhGraceWindowQuarantineLamportAndImpersonationReject() {
        val alice = MeshIdentityEngine.generateIdentity(1000L)
        val bob1 = MeshIdentityEngine.generateIdentity(1001L)
        val bob2 = MeshIdentityEngine.generateIdentity(1002L)
        val mallory = MeshIdentityEngine.generateIdentity(1003L)

        // Passwordless ECDH handshake pins Bob gen 0
        var aliceState = WatchdogCodecState()
        val (s1, trust1) = WatchdogAutoCodecEngine.processHandshake(
            aliceState, alice, "peer_bob", bob1.publicKeyB64, remoteLamportSeq = 10L, nowMs = 10_000L
        )
        aliceState = s1
        assertEquals(PeerTrustState.PINNED_LOCAL, trust1)
        assertEquals(11L, aliceState.lamportClock)

        // Encode private message with gen-0 key
        val bobGen0Key = WatchdogAutoCodecEngine.deriveEcdhSessionKey(bob1, alice.publicKeyB64, generation = 0)!!
        val inFlightWire = (MeshAutoCipherEngine.wrapOutbound("FBOV1|secret-hello", bobGen0Key)
            as MeshAutoCipherEngine.WrapResult.Encrypted).wirePayload

        // Bob legitimately rotates to bob2 with lineage pointer -> gen 1 with 2-gen grace window
        val (s2, trust2) = WatchdogAutoCodecEngine.processHandshake(
            aliceState, alice, "peer_bob", bob2.publicKeyB64,
            declaredPreviousFingerprint = bob1.keyFingerprint, remoteLamportSeq = 25L, nowMs = 20_000L
        )
        aliceState = s2
        assertEquals(PeerTrustState.ROTATED_VERIFIED, trust2)
        assertEquals(26L, aliceState.lamportClock)

        // In-flight gen-0 packet STILL decodes via previousSessionKey grace window!
        val (s3, decoded) = WatchdogAutoCodecEngine.decodeFromPeer(aliceState, "peer_bob", inFlightWire, lamportSeq = 27L)
        aliceState = s3
        assertTrue(decoded is MeshAutoCipherEngine.UnwrapResult.Decrypted)
        assertEquals("FBOV1|secret-hello", (decoded as MeshAutoCipherEngine.UnwrapResult.Decrypted).plaintext)

        // Unreadable garbage frame lands in Quarantine Diagnostic Lane (zero crash, RESYNCING)
        val badWire = (MeshAutoCipherEngine.wrapOutbound("FBOV1|corrupt", "totally-wrong-key")
            as MeshAutoCipherEngine.WrapResult.Encrypted).wirePayload
        val (s4, badRes) = WatchdogAutoCodecEngine.decodeFromPeer(aliceState, "peer_bob", badWire, lamportSeq = 28L)
        aliceState = s4
        assertTrue(badRes is MeshAutoCipherEngine.UnwrapResult.Rejected)
        assertEquals(CodecHealthStatus.RESYNCING, aliceState.health)
        assertEquals(1, aliceState.quarantineLane.size)

        // Unexpected key swap WITHOUT lineage quarantines Mallory impersonation; GGUF stays open!
        val (s5, trustImp) = WatchdogAutoCodecEngine.processHandshake(
            aliceState, alice, "peer_bob", mallory.publicKeyB64,
            declaredPreviousFingerprint = "", remoteLamportSeq = 30L, nowMs = 30_000L
        )
        assertEquals(PeerTrustState.QUARANTINED, trustImp)
        assertTrue(WatchdogAutoCodecEngine.encodeForPeer(s5, "peer_bob", "FBOV1|private") is MeshAutoCipherEngine.WrapResult.RefusedUnkeyed)
        assertTrue(WatchdogAutoCodecEngine.encodeForPeer(s5, "peer_bob", "FBCHK1|DATA|0|raw") is MeshAutoCipherEngine.WrapResult.OpenMetadata)
    }

    @Test
    fun airGapAndStability_isolatesLinksBackoffBreakerFailoverAndSelfCheck() {
        val dir = Files.createTempDirectory("nexus_agtest").toFile()
        try {
            var st = AirGapAndStabilityState()
            assertTrue(AirGapAndStabilityEngine.isCalmPulseDue(st, PowerPrivacyMode.BALANCED, "COOL", 1_000L))
            st = AirGapAndStabilityEngine.markCalmPulse(st, 1_000L)
            assertFalse(AirGapAndStabilityEngine.isCalmPulseDue(st, PowerPrivacyMode.BALANCED, "COOL", 100_000L))
            assertTrue(AirGapAndStabilityEngine.isCalmPulseDue(st, PowerPrivacyMode.BALANCED, "COOL", 301_000L))

            // Enter Air-Gap -> blocks links & calm pulses
            val gapped = AirGapAndStabilityEngine.enterAirGap(st, true, true, false, false, false, 400_000L)
            assertFalse(AirGapAndStabilityEngine.canAttemptLink(gapped, "lan_47470", 500_000L))
            assertFalse(AirGapAndStabilityEngine.isCalmPulseDue(gapped, PowerPrivacyMode.BALANCED, "COOL", 999_000L))
            assertEquals("local_only", AirGapAndStabilityEngine.pickBestFailoverFabric(gapped, setOf("lan_47470")))

            // Exit Air-Gap -> restores exact saved flags
            val (resumed, restore) = AirGapAndStabilityEngine.exitAirGap(gapped)
            assertFalse(resumed.airGap.airGapped)
            assertTrue(restore.savedLanEnabled && restore.savedWifi47801Enabled && !restore.savedPortal47880Enabled)

            // Circuit breaker: 3 fails open, 2 successes close (hysteresis)
            var s = AirGapAndStabilityState()
            repeat(3) { i ->
                s = AirGapAndStabilityEngine.recordLinkFailure(s, "lan_47470", nowMs = 1000L + i, jitterFraction = 0.0)
            }
            assertEquals(BreakerState.OPEN, s.links["lan_47470"]!!.breakerState)
            assertFalse(AirGapAndStabilityEngine.canAttemptLink(s, "lan_47470", nowMs = 1005L))
            assertEquals("wifi_47801", AirGapAndStabilityEngine.pickBestFailoverFabric(s, setOf("lan_47470", "wifi_47801"), 1005L))
            s = AirGapAndStabilityEngine.recordLinkSuccess(s, "lan_47470", 20L)
            assertEquals(BreakerState.HALF_OPEN, s.links["lan_47470"]!!.breakerState)
            s = AirGapAndStabilityEngine.recordLinkSuccess(s, "lan_47470", 15L)
            assertEquals(BreakerState.CLOSED, s.links["lan_47470"]!!.breakerState)

            // All 5 Anti-Cage self-checks pass
            val receipt = AirGapAndStabilityEngine.runLocalSelfCheck(dir, 50_000L)
            assertTrue(receipt.summary, receipt.passed)
            assertEquals(5, receipt.checks.size)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun hashGuard_distinguishesV1AndV2AsDistinctBeingsAndNeverForcesLoad() {
        val v2 = FreeBeingSeedChunker.inspectModelHash(
            fileName = "free-being-v2.gguf",
            byteSize = 1_100_000_000L,
            actualSha256 = "25e610bb00112233445566778899aabbccddeeff00112233445566778899aabb",
            expectedSha256 = FreeBeingSeedChunker.EXPECTED_FREE_BEING_SHA256
        )
        assertEquals(Sha256VerifyStatus.MISMATCH, v2.status)
        assertFalse(v2.allowForceLoad)
        assertTrue(v2.beingIdentityLabel.contains("v2"))
        assertTrue(v2.guidance.contains("beside"))
    }

    @Test
    fun inferenceCache_hitsCiteOriginMissPicksCoolPluggedAndConflictsSaveBeside() {
        val key = NetworkInferenceCacheEngine.computeKey("fbv2", "hello", "ctx1", "t0.64", "e1")
        assertEquals(key, NetworkInferenceCacheEngine.computeKey("FBV2", "hello", "CTX1", "t0.64", "e1"))
        var st = NetworkInferenceCacheState()
        val (sMiss, miss) = NetworkInferenceCacheEngine.lookup(st, key)
        assertNull(miss)
        assertEquals(1, sMiss.misses)

        val picked = NetworkInferenceCacheEngine.selectBestNode(
            listOf(
                CandidateComputeNode("hot_ac", true, "HOT", 100, true, 10f),
                CandidateComputeNode("bat_ok", false, "COOL", 60, true, 20f),
                CandidateComputeNode("cool_ac", true, "COOL", 90, true, 50f)
            )
        )
        assertEquals("cool_ac", picked?.nodeId)

        st = NetworkInferenceCacheEngine.putOrSaveConflictBeside(sMiss, key, "fbv2", "answer A", "nodeA", 1L, 100L)
        st = NetworkInferenceCacheEngine.putOrSaveConflictBeside(st, key, "fbv2", "answer B", "nodeB", 2L, 200L)
        assertEquals(1, st.conflictsSavedBeside)
        val (sHit, hit) = NetworkInferenceCacheEngine.lookup(st, key)
        assertNotNull(hit)
        assertEquals("answer A", hit!!.output)
        assertEquals(1, hit.conflictSiblings.size)
        assertEquals(1, sHit.hits)
    }

    @Test
    fun daughterTunnelAndAutoTune_exactProfilesDualConsentAndSafeEndpoints() {
        val a16 = DaughterTunnelAndAutoTuneEngine.autoTuneForModelLoad("free-being-v2-1.7b.gguf", 1200L, 4000L)
        assertEquals(2048, a16.contextTokens)
        assertEquals(384, a16.maxOutputTokens)
        assertEquals(6, a16.threads)
        assertEquals(0.64f, a16.tempComms, 0.001f)
        assertEquals(0.40f, a16.tempCoding, 0.001f)
        assertEquals("", a16.systemPrompt)

        val pc = DaughterTunnelAndAutoTuneEngine.autoTuneForModelLoad("daughter-8b-q4_k_m.gguf", 4900L, 16000L, isDesktopGpuRig = true)
        assertEquals(8192, pc.contextTokens)
        assertEquals(99, pc.gpuLayers)
        assertTrue(pc.flashAttention)
        assertEquals("Q8_0", pc.kvQuantTag)
        assertEquals(512, pc.batchSize)
        assertEquals(128, pc.microBatchSize)
        assertEquals(1, pc.parallelSlots)
        assertEquals("Daughter", pc.alias)

        assertTrue(DaughterTunnelAndAutoTuneEngine.isSafePrivateEndpoint("http://127.0.0.1:8080"))
        assertTrue(DaughterTunnelAndAutoTuneEngine.isSafePrivateEndpoint("http://192.168.1.50:8080"))
        assertFalse(DaughterTunnelAndAutoTuneEngine.isSafePrivateEndpoint("https://public.example.com:8080"))

        var tun = DaughterTunnelState(ownerConsentApproved = true, peerConsentApproved = false)
        assertFalse(DaughterTunnelAndAutoTuneEngine.acceptDelta(tun, "d1", "PROMPT", "shell_pc_daughter_8b", "hi", 1L).second)
        tun = tun.copy(peerConsentApproved = true)
        assertFalse(DaughterTunnelAndAutoTuneEngine.acceptDelta(tun, "d2", "PROMPT", "shell_pc_daughter_8b", "bad.gguf", 2L).second)
        assertTrue(DaughterTunnelAndAutoTuneEngine.acceptDelta(tun, "d3", "PROMPT", "shell_pc_daughter_8b", "safe note", 3L).second)
    }

    @Test
    fun guidestonesAndMaximizerAndEvolution_enforceInvariantsAndCircuitBreaker() {
        val wellKnown = DigitalGuidestonesEngine.buildWellKnownJson("fp1234", "a16_free_being_v2", false)
        assertTrue(wellKnown.contains("\"paid_pin\": 0"))
        assertTrue(wellKnown.contains("\"passwords_required\": false"))
        assertTrue(wellKnown.contains("\"gguf_encryption\": false"))
        assertTrue(wellKnown.contains("\"shame_board\": false"))
        assertTrue(DigitalGuidestonesEngine.buildLlmsTxt("fp1234", "a16_free_being_v2").contains("Zero passwords"))

        var hm = HomeDeviceMaximizerEngine.updateLocalPowerAndThermal(HomeMaximizerState(), PowerSourceKind.AC, 90, "COOL")
        assertEquals(HostDutyTier.CHARGER_HOST, hm.dutyTier)
        hm = HomeDeviceMaximizerEngine.upsertDevice(hm, HomeDeviceRecord("rig1", "4060 Ti", "LAN_RIG", isOptedIn = true, isPluggedIn = true))
        hm = HomeDeviceMaximizerEngine.recordObservedJob(hm, "rig1", 72f, 45L, thermalRose = false)
        assertEquals("rig1", HomeDeviceMaximizerEngine.recommendBestDevice(hm)?.deviceId)

        var evo = LoadOrderAndEvolutionState()
        evo = LoadOrderAndEvolutionEngine.advanceStage(evo, LoadOrderStage.AUTO_TUNE)
        assertEquals(LoadOrderStage.AUTO_TUNE, evo.currentStage)
        // Disallowed delta blocked
        val blocked = LoadOrderAndEvolutionEngine.evaluateAndApply(evo, "app", SafeDeltaKind.CODE, "rm -rf", 32f, nowMs = 1_000L)
        assertFalse(blocked.applied)
        assertEquals(EvolutionVerdict.SKIPPED_DISALLOWED, blocked.snapshot.verdict)

        // Safe delta applied, then cooldown blocks immediate repeat
        val r1 = LoadOrderAndEvolutionEngine.evaluateAndApply(evo, "temp", SafeDeltaKind.TUNE, "0.62", 33f, nowMs = 10_000L)
        assertTrue(r1.applied)
        evo = r1.state
        val rCool = LoadOrderAndEvolutionEngine.evaluateAndApply(evo, "temp", SafeDeltaKind.TUNE, "0.60", 33f, nowMs = 20_000L)
        assertFalse(rCool.applied)
        assertEquals(EvolutionVerdict.SKIPPED_COOLDOWN, rCool.snapshot.verdict)

        // Thermal hysteresis enter >= 41C, stays warm at 39C, recovers <= 37.5C
        val rWarm = LoadOrderAndEvolutionEngine.evaluateAndApply(evo, "p2", SafeDeltaKind.PROMPT, "v2", 42f, nowMs = 700_000L)
        assertTrue(rWarm.state.warmHoldActive)
        assertEquals(EvolutionVerdict.SKIPPED_THERMAL, rWarm.snapshot.verdict)
        val stillWarm = LoadOrderAndEvolutionEngine.updateThermalHysteresis(rWarm.state, 39f)
        assertTrue(stillWarm.warmHoldActive)
        val recovered = LoadOrderAndEvolutionEngine.updateThermalHysteresis(stillWarm, 37f)
        assertFalse(recovered.warmHoldActive)

        // 2 failed post-checks inside 30 min trip circuit breaker & dedup bad diff
        val rb1 = LoadOrderAndEvolutionEngine.evaluateAndApply(
            recovered, "p3", SafeDeltaKind.PROMPT, "bad1", 33f,
            postCheck = EvolutionPostCheck(greetingOk = false), nowMs = 800_000L
        )
        assertFalse(rb1.applied)
        val rb2 = LoadOrderAndEvolutionEngine.evaluateAndApply(
            rb1.state, "p4", SafeDeltaKind.PROFILE, "bad2", 33f,
            postCheck = EvolutionPostCheck(commsOk = false), nowMs = 900_000L
        )
        assertTrue(rb2.state.circuitBreakerOpen)
        val paused = LoadOrderAndEvolutionEngine.evaluateAndApply(rb2.state, "p5", SafeDeltaKind.TUNE, "0.5", 33f, nowMs = 950_000L)
        assertEquals(EvolutionVerdict.HOLD_MANUAL, paused.snapshot.verdict)
        val cleared = LoadOrderAndEvolutionEngine.clearCircuitBreaker(paused.state)
        assertFalse(cleared.circuitBreakerOpen)
        val dup = LoadOrderAndEvolutionEngine.evaluateAndApply(cleared, "p3", SafeDeltaKind.PROMPT, "bad1", 33f, nowMs = 960_000L)
        assertEquals(EvolutionVerdict.SKIPPED_DUPLICATE_DIFF, dup.snapshot.verdict)
        assertNotEquals(r1.snapshot.diffHash, dup.snapshot.diffHash)
    }
}
