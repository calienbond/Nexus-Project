package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.ModelRole
import com.example.engine.ContextChainEngine
import com.example.engine.DeviceThermalGovernor
import com.example.engine.DistanceResonanceLab
import com.example.engine.EmergentSpeakConfig
import com.example.engine.EmergentSpeechDirector
import com.example.engine.NcmState
import com.example.engine.PairedNodeSync
import com.example.engine.PersonaSwarmState
import com.example.engine.RamTelemetry
import com.example.engine.RelayDistancePreset
import com.example.engine.ScalarCouplingBus
import com.example.engine.SelfTuningState
import com.example.engine.SharedBlackboard
import com.example.engine.ThermalLevel
import com.example.engine.VesselStateBridge
import com.example.engine.VesselWallpaperState
import com.example.engine.VisionBackendRegistry
import com.example.engine.VisionEncodingResult
import com.example.forge.AttachedImageSummary
import com.example.forge.ExtractedFilePatch
import com.example.forge.PatchRollbackManager
import com.example.forge.ToroidalSliceConfig
import com.example.forge.WorkspaceManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ClosedLoopAndResonanceTest {

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Test
    fun sharedBlackboardRingBufferCompressesAndPersists() {
        var entries = emptyList<com.example.engine.BlackboardEntry>()
        repeat(20) { idx ->
            entries = SharedBlackboard.append(
                current = entries,
                source = "math",
                rawText = "<think>secret</think> Entry #$idx ```kotlin\nfun x(){}\n``` ok",
                quantTag = "Q2"
            )
        }
        assertEquals(SharedBlackboard.MAX_SLOTS, entries.size)
        assertFalse(entries.last().summary.contains("secret"))
        assertTrue(entries.last().summary.contains("[code]"))

        SharedBlackboard.save(context, entries)
        val reloaded = SharedBlackboard.load(context)
        assertEquals(entries.size, reloaded.size)
        val promptBlock = SharedBlackboard.formatForPrompt(reloaded, maxEntries = 4, budgetChars = 400)
        assertTrue(promptBlock.contains("SHARED BLACKBOARD RING"))
    }

    @Test
    fun contextChainAssemblesAndFeedbackTunesNcm() {
        val bb = SharedBlackboard.append(emptyList(), "vision", "Oak leaf ExG +0.28", "Q4")
        val scalars = ScalarCouplingBus.compute(
            ncm = NcmState(),
            ram = RamTelemetry(availableMb = 3000, totalMb = 6000),
            avgTokensPerSec = 10f,
            isGenerating = true,
            isVoiceActive = false,
            swarmOrderR = 0.8f,
            sensorEnergy = 0.5f,
            thermalLevel = ThermalLevel.NORMAL
        )
        val packet = ContextChainEngine.assemblePromptContext(
            baseSystemPrompt = "Base",
            query = "oak",
            activeProjectSummary = "LocalForge",
            recalledEngrams = emptyList(),
            blackboard = bb,
            scalars = scalars,
            ncmState = NcmState(),
            sliceConfig = ToroidalSliceConfig(),
            autoContextEnabled = true,
            voiceDirective = null,
            coupledDirective = "[NCM]"
        )
        assertTrue(packet.systemPrompt.contains("Oak leaf ExG +0.28"))
        assertEquals(1, packet.blackboardEntryCount)

        val fb = ContextChainEngine.applyUserFeedback(
            accepted = true,
            roleUsed = ModelRole.CODER,
            currentTuning = SelfTuningState(),
            currentNcm = NcmState(coherence = 0.6f),
            currentSlice = ToroidalSliceConfig(),
            lastTokensPerSec = 12f,
            availableRamMb = 3000L
        )
        assertTrue(fb.nextNcm.coherence > 0.6f)
        assertEquals(1, fb.nextTuning.tuningCycles)
    }

    @Test
    fun patchRollbackRestoresModifiedAndDeletesNewFiles() = kotlinx.coroutines.runBlocking {
        val wm = WorkspaceManager(context)
        val projId = "rollback_test_proj"
        wm.writeFile(projId, "a.kt", "line1\nline2\n")

        val patches = listOf(
            ExtractedFilePatch("a.kt", "kotlin", "line1\nline2_mod\nline3\n"),
            ExtractedFilePatch("new_file.kt", "kotlin", "fun fresh() {}\n")
        )
        val snap = PatchRollbackManager.captureBeforePatch(context, projId, wm, patches, "Test Patch")
        assertTrue(snap.diffSummary.contains("MOD a.kt"))
        assertTrue(snap.diffSummary.contains("NEW new_file.kt"))

        patches.forEach { wm.writeFile(projId, it.relativePath, it.code) }
        assertTrue(wm.readFile(projId, "a.kt").contains("line2_mod"))
        assertTrue(wm.readFile(projId, "new_file.kt").contains("fresh"))

        val restored = PatchRollbackManager.rollback(context, projId, wm)
        assertNotNull(restored)
        assertEquals("line1\nline2\n", wm.readFile(projId, "a.kt"))
        assertEquals("", wm.readFile(projId, "new_file.kt"))
    }

    @Test
    fun thermalGovernorAndScalarCouplingRespondToLoad() {
        val cool = DeviceThermalGovernor.computeProfile(0, 80, false)
        val crit = DeviceThermalGovernor.computeProfile(4, 5, false)
        assertEquals(ThermalLevel.NORMAL, cool.level)
        assertEquals(ThermalLevel.CRITICAL, crit.level)
        assertTrue(crit.cymaticsSteps < cool.cymaticsSteps)

        val highSensor = ScalarCouplingBus.compute(
            ncm = NcmState(),
            ram = RamTelemetry(3000, 6000),
            avgTokensPerSec = 10f,
            isGenerating = false,
            isVoiceActive = false,
            swarmOrderR = 0.9f,
            sensorEnergy = 0.85f,
            thermalLevel = ThermalLevel.NORMAL
        )
        val zeroSensor = ScalarCouplingBus.compute(
            ncm = NcmState(),
            ram = RamTelemetry(3000, 6000),
            avgTokensPerSec = 10f,
            isGenerating = false,
            isVoiceActive = false,
            swarmOrderR = 0.9f,
            sensorEnergy = 0f,
            thermalLevel = ThermalLevel.CRITICAL
        )
        assertTrue(highSensor.harmonicRatio > zeroSensor.harmonicRatio)
        assertTrue(highSensor.contextBudgetScale > zeroSensor.contextBudgetScale)
    }

    @Test
    fun distanceResonanceLabSwarmPairAndRelayWork() {
        var swarm = PersonaSwarmState(couplingK = 1.8f)
        repeat(8) { swarm = DistanceResonanceLab.stepSwarm(swarm, dt = 0.45f) }
        val highR = swarm.orderR
        val diverged = DistanceResonanceLab.divergeSwarm(swarm)
        assertTrue(highR > diverged.orderR)
        assertEquals("Creative Friction", diverged.regime)

        val pairs = listOf(PairedNodeSync(id = "p1", labelA = "Mirror", labelB = "Forge", curiosity = 0.5f, lorentzGamma = 1.0f))
        val perturbed = DistanceResonanceLab.perturbPair(pairs, "p1", curiosityDelta = 0.2f, gammaDelta = 0.5f, newSeed = "pulse")
        assertEquals(0.7f, perturbed.first().curiosity, 0.001f)
        assertEquals(1.5f, perturbed.first().lorentzGamma, 0.001f)
        assertEquals("pulse", perturbed.first().seedNote)

        val queue = DistanceResonanceLab.enqueueDelayedMessage(
            emptyList(),
            RelayDistancePreset.EARTH_MOON,
            "Reasoning",
            "Coder",
            "Sync now",
            nowMs = 1000L
        )
        assertFalse(queue.first().isDelivered(1500L))
        assertTrue(queue.first().isDelivered(2500L))
    }

    @Test
    fun emergentSpeakVesselBridgeAndVisionAdapterWork() {
        val cfg = EmergentSpeakConfig(enabled = true, lastSpokenAtMs = 0L)
        assertNotNull(EmergentSpeechDirector.maybeTrigger(cfg, "swarm", "Locked", nowMs = 20_000L))
        assertNull(EmergentSpeechDirector.maybeTrigger(cfg.copy(lastSpokenAtMs = 19_000L), "swarm", "Too soon", nowMs = 20_000L))

        val ws = VesselWallpaperState(resonance = 0.88f, swarmOrderR = 0.77f, sensorEnergy = 0.42f, voicePitch = 1.15f)
        VesselStateBridge.write(context, ws)
        val back = VesselStateBridge.read(context)
        assertEquals(0.88f, back.resonance, 0.001f)
        assertEquals(0.42f, back.sensorEnergy, 0.001f)

        val img = AttachedImageSummary(
            id = "img1",
            displayName = "leaf.jpg",
            localCachePath = "/tmp/leaf.jpg",
            widthPx = 640,
            heightPx = 480,
            sizeBytes = 12_000L,
            dominantHex = "#3A7A42",
            brightnessLabel = "Medium"
        )
        val encoded = VisionBackendRegistry.activeAdapter.encode(img, null, null)
        assertTrue(encoded is VisionEncodingResult.TelemetryText)
    }

    @Test
    fun acousticModemRoundTripsAcrossAllBands() {
        val sample = "A16 SYNC 42"
        com.example.engine.AcousticBand.entries.forEach { band ->
            val pcm = com.example.engine.AcousticModemEngine.modulateFrame(sample, band)
            val decoded = com.example.engine.AcousticModemEngine.demodulateBuffer(pcm, band)
            assertEquals("Failed loopback on ${band.label}", sample, decoded)
        }
    }

    @Test
    fun iosCompanionExporterPackagesWebAndSwiftUiKit() {
        val assets = com.example.forge.IosCompanionExporter.listCompanionAssets(context)
        assertTrue(assets.any { it.endsWith("localforge_ios_companion.html") })
        assertTrue(assets.any { it.endsWith("LocalForgeIOS/AcousticModem.swift") })
        assertTrue(assets.any { it.endsWith("LocalForgeIOS/ContentView.swift") })
        assertTrue(assets.any { it.endsWith("LocalForgeIOS/project.yml") })
        assertTrue(assets.any { it.endsWith("README_IOS.md") })

        val webFile = com.example.forge.IosCompanionExporter.exportWebAppFile(context)
        assertTrue(webFile.exists() && webFile.length() > 1000L)
        val html = webFile.readText()
        assertTrue(html.contains("0xA5"))
        assertTrue(html.contains("0x07"))

        val zipFile = com.example.forge.IosCompanionExporter.exportSwiftUiKitZip(context)
        assertTrue(zipFile.exists() && zipFile.length() > 2000L)
        val entryNames = mutableListOf<String>()
        java.util.zip.ZipInputStream(zipFile.inputStream()).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                entryNames.add(entry.name)
                entry = zis.nextEntry
            }
        }
        assertTrue(entryNames.contains("LocalForgeIOS/AcousticModem.swift"))
        assertTrue(entryNames.contains("LocalForgeIOS/LocalForgeIOSApp.swift"))
        assertTrue(entryNames.contains("localforge_ios_companion.html"))
        assertTrue(entryNames.contains("README_IOS.md"))
    }

    @Test
    fun nexusFootprintEngineDetectsRealDeltasAndParsesExports() {
        val c1 = com.example.engine.NexusSourceCounters(
            folderFileCount = 3,
            engramCount = 5,
            specimenCount = 2
        )
        val p1 = com.example.engine.NexusFootprintEngine.evaluatePulse(
            com.example.engine.NexusState(),
            c1,
            nowMs = 1_000L
        )
        assertTrue(p1.hasMaterialChange)
        assertEquals(1, p1.nextState.pulseCount)

        // Unchanged counters -> steady state, no fabricated delta
        val pSteady = com.example.engine.NexusFootprintEngine.evaluatePulse(
            p1.nextState,
            c1,
            nowMs = 7_000L
        )
        assertFalse(pSteady.hasMaterialChange)
        assertTrue(pSteady.nextState.lastDeltaSummary.contains("Steady state"))

        // Real change -> detects exact deltas & persists cleanly
        val c2 = c1.copy(folderFileCount = 5, engramCount = 6, lastAirLinkRx = "SYNC 99")
        val p2 = com.example.engine.NexusFootprintEngine.evaluatePulse(
            pSteady.nextState,
            c2,
            nowMs = 13_000L
        )
        assertTrue(p2.hasMaterialChange)
        assertTrue(p2.nextState.lastDeltaSummary.contains("+2 folder file(s)"))
        assertTrue(p2.nextState.lastDeltaSummary.contains("Air-Link RX"))

        com.example.engine.NexusFootprintEngine.save(context, p2.nextState)
        val reloaded = com.example.engine.NexusFootprintEngine.load(context)
        assertEquals(p2.nextState.fingerprintHash, reloaded.fingerprintHash)
        assertEquals(3, reloaded.pulseCount)

        val bookmarks = """<html><body><a href="https://example.org/resonance">Resonance Physics</a><a href="https://example.org/kotlin">Kotlin Compose</a></body></html>"""
        val parsed = com.example.engine.NexusFootprintEngine.parseFootprintExport("bookmarks.html", bookmarks)
        assertEquals("HTML Bookmarks", parsed.kindLabel)
        assertEquals(2, parsed.itemCount)
        assertTrue(parsed.topKeywords.contains("resonance"))
        val engram = com.example.engine.NexusFootprintEngine.toEngram(parsed)
        assertEquals("nexus", engram.sourceRole)
    }

    @Test
    fun offlineMeshEngineDeduplicatesAndRelaysBundles() {
        val mesh = com.example.engine.OfflineMeshEngine(localPeerId = "node_a", localLabel = "A16-A")
        val pkt = com.example.engine.MeshPacket(
            id = "pkt_001",
            fromPeerId = "node_b",
            fromLabel = "A16-B",
            transport = com.example.engine.MeshTransport.LAN_UDP.label,
            payload = "Swarm check",
            nexusHash = "deadbeef",
            swarmOrderR = 0.84f
        )
        assertTrue(mesh.ingestPacket(pkt, "192.168.43.2"))
        // Duplicate packet across another transport must be ignored
        assertFalse(mesh.ingestPacket(pkt, "Speaker/Mic"))
        assertEquals(1, mesh.state.value.peers.size)
        assertEquals(1, mesh.state.value.packetsReceived)

        val raw = com.example.engine.OfflineMeshEngine.encodePacketJson(pkt)
        val decoded = com.example.engine.OfflineMeshEngine.decodePacketJson(raw, "fallback")
        assertNotNull(decoded)
        assertEquals("Swarm check", decoded?.payload)

        val bb = listOf(com.example.engine.BlackboardEntry(source = "nexus", summary = "Updated +2 files", quantTag = "Q2"))
        val file = com.example.engine.OfflineMeshEngine.exportRelayBundle(
            context = context,
            meshState = mesh.state.value,
            nexusState = com.example.engine.NexusState(fingerprintHash = "cafebabe", lastDeltaSummary = "test delta"),
            swarmOrderR = 0.75f,
            blackboard = bb
        )
        assertTrue(file.exists())
        val parsed = com.example.engine.OfflineMeshEngine.parseRelayBundle(file.readText())
        assertNotNull(parsed)
        assertEquals("cafebabe", parsed?.first?.nexusHash)
        assertTrue(parsed?.second?.firstOrNull()?.contains("Updated +2 files") == true)
    }

    @Test
    fun recursiveTurnPipelineAndEngramGuardWork() {
        val pre = com.example.engine.RecursiveTurnPipeline.evaluatePreMessage(
            userText = "Check coupling equation 2*(3+4)^2 and explain the phase",
            spine = com.example.engine.PersistentContextSpine(),
            nexusHash = "abc12345",
            folderSummary = "Docs (4 files)",
            meshSummary = "1 peer",
            hardwareTelemetrySummary = "No LiDAR/Depth"
        )
        assertTrue(pre.precomputedMathLines.any { it.contains("98") })
        assertTrue(pre.contextDirective.contains("Verified Math Truth"))
        assertTrue(pre.effectiveTempDelta < 0f)

        val loopText = "phase harmony is resonant here now. ".repeat(5)
        val during = com.example.engine.RecursiveTurnPipeline.monitorDuringStream(loopText)
        assertTrue(during.loopDetected)

        // Post guard MUST reject "(No tokens returned)" so it never poisons memory!
        val blocked = com.example.engine.RecursiveTurnPipeline.evaluatePostMessage(
            userText = "How beautiful cosmology",
            assistantText = "(No tokens returned)",
            roleUsed = "reasoning",
            preEval = pre,
            duringStatus = com.example.engine.DuringStreamStatus(),
            prevSpine = com.example.engine.PersistentContextSpine()
        )
        assertFalse(blocked.isValidOutput)
        assertEquals(1, blocked.nextSpine.rejectedEmptyTurns)

        val valid = com.example.engine.RecursiveTurnPipeline.evaluatePostMessage(
            userText = "Check coupling equation 2*(3+4)^2 and explain the phase",
            assistantText = "The verified value is 98 and phase alignment increases coupling stability.",
            roleUsed = "reasoning",
            preEval = pre,
            duringStatus = com.example.engine.DuringStreamStatus(),
            prevSpine = blocked.nextSpine
        )
        assertTrue(valid.isValidOutput)
        assertEquals(1, valid.nextSpine.evaluatedTurns)

        com.example.engine.RecursiveTurnPipeline.save(context, valid.nextSpine)
        val reloaded = com.example.engine.RecursiveTurnPipeline.load(context)
        assertEquals(1, reloaded.evaluatedTurns)
        assertEquals(1, reloaded.rejectedEmptyTurns)
        assertTrue(reloaded.lastEquations.any { it.contains("98") })

        // Verify unrelated cosmology engram and poisoned engram are NOT recalled for photo query!
        val badEngram = com.example.data.model.EngramEntity(
            id = "bad1",
            title = "How beautiful cosmology",
            summary = "Outcome: (No tokens returned)",
            domain = "reasoning_insight",
            keywords = "cosmology, beautiful",
            salience = 1.0f
        )
        val unrelatedEngram = com.example.data.model.EngramEntity(
            id = "cosmo1",
            title = "Cosmology notes",
            summary = "Deep space nebula void studies",
            domain = "reasoning_insight",
            keywords = "cosmology, space, nebula",
            salience = 1.0f
        )
        val recalled = com.example.engine.EngramEngine.recallRelevant(
            query = "Identify this green oak leaf from my garden photo",
            activeProjectName = null,
            allEngrams = listOf(badEngram, unrelatedEngram)
        )
        assertTrue(recalled.isEmpty())
    }
}
