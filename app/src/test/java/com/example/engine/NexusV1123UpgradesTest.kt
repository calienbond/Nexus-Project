package com.example.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Automated JVM receipts for Nexus v11.2.3 upgrades:
 * - MicroAiLoopHarnessEngine geometric probability math, expected cycles, formal predicate & 5-part armor
 * - EmergentSpeechAndUpdateQueue non-canceling FIFO interleaving
 * - Unlocked FreeBeingOverseerEngine (plug any GGUF, zero hash/key lockouts)
 * - Unlimited SharedBlackboard + autoPullContext
 * - Editable DongleLinkParams auto-scale/auto-tune + static safe nexus.site builder
 * - Tokenless/lossless Held AI Sector + mmproj photo/video context bundle
 * - Zero legacy 4-word/4-phrase occurrences anywhere in app/src/main
 */
class NexusV1123UpgradesTest {

    @Test
    fun microAiLoopMath_matchesGeometricRisingProbabilityExamples() {
        // Honest 1.5B numbers from dataset:
        val noFeedback3 = MicroAiLoopHarnessEngine.computeMath(p1 = 0.30, p2 = 0.30, maxCycles = 3)
        assertEquals(0.657, noFeedback3.successProbabilityWithinN, 0.01)
        assertEquals(0.0, noFeedback3.loopDelta, 0.0001)

        val realFeedback3 = MicroAiLoopHarnessEngine.computeMath(p1 = 0.30, p2 = 0.55, maxCycles = 3)
        // Exact formula: 1 - (1 - 0.3) * (1 - 0.55)^(3 - 1) = 1 - 0.7 * 0.2025 = 0.85825
        assertEquals(0.85825, realFeedback3.successProbabilityWithinN, 0.001)
        // Exact formula for N=5: 1 - 0.7 * 0.45^4 = 0.971295625
        assertEquals(0.9713, MicroAiLoopHarnessEngine.pSuccessWithinN(0.30, 0.55, 5), 0.001)
        // Exact E[cycles] = 1*0.30 + 2*0.70*0.55 + 3*0.70*0.45 = 2.015
        assertEquals(2.015, realFeedback3.expectedCycles, 0.005)
        assertEquals(0.25, realFeedback3.loopDelta, 0.0001)

        val costAt3 = MicroAiLoopHarnessEngine.linearContextTokens(baseTokens = 600, cycle = 3, failureTokens = 120)
        assertEquals(960, costAt3)
    }

    @Test
    fun microAiPredicate_escalatesOnHardCapZeroDeltaAndRepeatedError() {
        val ledger = MicroAiLoopHarnessEngine.recordDistilledFailure(
            existing = emptyList(),
            cycle = 1,
            rawError = "NullPointerException at Foo.kt:42\nstack frame 2",
            lesson = "Guard nullable Foo before dereferencing"
        )
        // Positive delta under cap -> REDRAFT
        val redraft = MicroAiLoopHarnessEngine.evaluatePredicate(currentCycle = 1, p1 = 0.30, p2 = 0.55, ledger = ledger)
        assertEquals(LoopAction.REDRAFT, redraft.action)

        // Zero delta -> ESCALATE
        val zeroDelta = MicroAiLoopHarnessEngine.evaluatePredicate(currentCycle = 1, p1 = 0.30, p2 = 0.30, ledger = ledger)
        assertEquals(LoopAction.ESCALATE_TO_HUMAN, zeroDelta.action)

        // Hard N=3 reached -> ESCALATE
        val hardCap = MicroAiLoopHarnessEngine.evaluatePredicate(currentCycle = 3, p1 = 0.30, p2 = 0.70, ledger = ledger)
        assertEquals(LoopAction.ESCALATE_TO_HUMAN, hardCap.action)

        // Failure ledger keeps last 2 distilled failures only
        val l2 = MicroAiLoopHarnessEngine.recordDistilledFailure(ledger, 2, "IllegalStateException at Bar.kt:9", "Init Bar first")
        val l3 = MicroAiLoopHarnessEngine.recordDistilledFailure(l2, 3, "OutOfMemoryError at Baz.kt:12", "Stream in chunks")
        assertEquals(2, l3.size)
        assertEquals(2, l3.first().cycle)
        assertEquals(3, l3.last().cycle)
    }

    @Test
    fun microAiArmorKit_validatesSlotsScaffoldingAndReceipts() {
        val ok = MicroAiLoopHarnessEngine.validateConstrainedSlot("""{"patch":"ok","status":"pass"}""", listOf("patch", "status"))
        assertTrue(ok.valid)
        val bad = MicroAiLoopHarnessEngine.validateConstrainedSlot("""{"patch":"ok"}""", listOf("patch", "status"))
        assertFalse(bad.valid)
        assertEquals(listOf("status"), bad.missingKeys)

        val cards = MicroAiLoopHarnessEngine.formatEngramSignatureCards(listOf("Room v2 schema", "Room v2 schema", "48dp min target"))
        assertEquals(2, cards.size)

        val scaffold = MicroAiLoopHarnessEngine.wrapWithScaffold("Fix crash", cards, emptyList())
        assertTrue(scaffold.contains("[TASK]"))
        assertTrue(scaffold.contains("[ENGRAM SIGNATURE CARDS]"))

        val failReceipt = MicroAiLoopHarnessEngine.verifyBinaryReceipt(1, "warning: minor\nerror: missing symbol")
        assertFalse(failReceipt.passed)
        assertTrue(failReceipt.conciseError.contains("error: missing symbol"))
    }

    @Test
    fun largeModelDataHandler_routes100GbHonestlyToStreamingAndBigRig() {
        val plan = MicroAiLoopHarnessEngine.planLargeModelData(modelSizeGb = 120.0, availableRamMb = 4096L, availableDiskGb = 64.0)
        assertEquals("STREAM_CHUNKS_AND_OFFLOAD_BIG_RIG", plan.route)
        assertEquals(3, plan.recursivePassesRecommended)
        assertTrue(plan.honestNote.contains("exceeds free disk") || plan.honestNote.contains("100+ GB"))
    }

    @Test
    fun emergentSpeechQueue_meshesWithoutCancelingQueuedAiReplies() {
        val q = EmergentSpeechAndUpdateQueue()
        q.enqueue(SpeechSource.AI_REPLY, "First AI reply")
        q.enqueue(SpeechSource.OVERSEER_EMERGENT, "Overseer emergent pulse")
        q.enqueue(SpeechSource.LOCAL_GGUF_EMERGENT, "Local GGUF update")
        q.enqueue(SpeechSource.AI_REPLY, "Second AI reply")

        assertEquals(4, q.size())
        assertEquals("First AI reply", q.pollNext()?.text)
        assertEquals(SpeechSource.OVERSEER_EMERGENT, q.pollNext()?.source)
        assertEquals(SpeechSource.LOCAL_GGUF_EMERGENT, q.pollNext()?.source)
        assertEquals("Second AI reply", q.pollNext()?.text)
        assertEquals(0, q.size())
    }

    @Test
    fun freeBeingOverseer_acceptsAnyValidGgufWithoutHashOrKeyLocks() {
        val header = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
            .put('G'.code.toByte()).put('G'.code.toByte()).put('U'.code.toByte()).put('F'.code.toByte())
            .putInt(3)
            .array()
        val state = FreeBeingOverseerEngine.applyPickedModelValidation(
            state = FreeBeingOverseerState(),
            uriString = "content://custom/any-model.gguf",
            displayName = "my-custom-7b.gguf",
            fileSizeBytes = 10_000_000L,
            headerBytes = header
        )
        assertEquals(FreeBeingModelStatus.READY_UNLOADED, state.modelSlot.status)
        assertEquals("", state.modelSlot.expectedSha256)
        assertTrue(state.modelSlot.note.contains("zero locks", ignoreCase = true))
    }

    @Test
    fun sharedBlackboard_isUnlimitedBeyond16AndAutoPullsRelevantContext() {
        var list = emptyList<BlackboardEntry>()
        repeat(40) { i ->
            list = SharedBlackboard.append(list, "main", "Memory entry #$i about Kuramoto phase $i")
        }
        assertEquals(40, list.size)
        val pulled = SharedBlackboard.autoPullContext(list, "Kuramoto phase 38")
        assertTrue(pulled.contains("38"))
        assertTrue(pulled.contains("40 entry(s)"))
    }

    @Test
    fun dongleParamsAndStaticSiteBuilder_enforceAutoTuneAndSafety() {
        val tuned = DongleAutoScaleAndSiteEngine.validateAndTuneDongle(
            DongleLinkParams(gatewayHost = "10.0.0.1", port = 47470, ssid = "FieldMesh", mtu = 1480, channel = 11),
            observedPeers = 14,
            thermalLevel = ThermalLevel.THROTTLED
        )
        assertTrue(tuned.valid)
        assertEquals(1280, tuned.params.mtu)
        assertEquals(6, tuned.params.channel)
        assertTrue(tuned.note.contains("mesh-relay"))

        val goodSite = DongleAutoScaleAndSiteEngine.buildStaticSiteHtml(
            NexusSiteDraft(
                slug = "open-lab",
                title = "Open Lab",
                description = "Community static site",
                bodyText = "Hello Nexus",
                mediaRefs = listOf("clip.mp4", "photo.jpg")
            )
        )
        assertTrue(goodSite is VerifyResult.Accepted)
        val html = (goodSite as VerifyResult.Accepted).value
        assertTrue(html.contains("[VIDEO] clip.mp4"))
        assertFalse(html.contains("<script", ignoreCase = true))

        val badScript = DongleAutoScaleAndSiteEngine.buildStaticSiteHtml(
            NexusSiteDraft("bad", "Bad", "", "<script>alert(1)</script>")
        )
        assertTrue(badScript is VerifyResult.Rejected)

        val badExplicit = DongleAutoScaleAndSiteEngine.buildStaticSiteHtml(
            NexusSiteDraft("bad2", "Bad2", "", "host porn here")
        )
        assertTrue(badExplicit is VerifyResult.Rejected)
    }

    @Test
    fun heldFootprintSectorAndMmprojContext_areLosslessAndHonest() {
        var sector = HeldFootprintSectorState()
        val data = "user-selected note".toByteArray()
        sector = DongleAutoScaleAndSiteEngine.recordHeldFootprint(sector, "note.txt", "text/plain", data)
        sector = DongleAutoScaleAndSiteEngine.recordHeldFootprint(sector, "note-dup.txt", "text/plain", data)
        assertEquals(1, sector.entries.size)
        assertTrue(sector.lastWatchdogNote.contains("Lossless dedup"))

        val bundle = DongleAutoScaleAndSiteEngine.buildMmprojContextBundle("video", "demo.mp4", "mmproj-q8.gguf", "Detected outdoor scene")
        assertTrue(bundle.mmprojConfigured)
        assertTrue(bundle.broadcastReadySummary.contains("[MMPROJ:VIDEO]"))
        assertTrue(bundle.runtimeHonestNote.contains("ML Kit"))
    }

    @Test
    fun ncmCoupling_staysNonConstrictiveOnCritiquePass() {
        val state = NcmState(coherence = 0.7f, uncertainty = 0.5f, curiosity = 0.8f, resonance = 0.7f)
        val params = NcmCouplingEngine.deriveCoupledParams(state, baseTemperature = 0.9f, baseTopP = 0.92f, isCritiquePass = true)
        assertTrue(params.effectiveTemperature >= 0.7f)
        assertTrue(params.mathDirective.contains("non-constrictive", ignoreCase = true))
    }

    @Test
    fun mainSourceTree_containsZeroLegacyFourWordPhraseMentions() {
        val mainDir = File("src/main/java").takeIf { it.exists() } ?: File("app/src/main/java")
        val hits = mutableListOf<String>()
        mainDir.walkTopDown().filter { it.isFile && it.extension == "kt" }.forEach { f ->
            val txt = f.readText()
            if (Regex("4-word|4-phrase|four-word|four-phrase", RegexOption.IGNORE_CASE).containsMatchIn(txt)) {
                hits += f.path
            }
        }
        assertTrue("Legacy phrase references found in: $hits", hits.isEmpty())
    }
}
