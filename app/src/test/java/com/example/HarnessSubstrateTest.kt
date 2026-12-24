package com.example

import com.example.engine.DuringStreamStatus
import com.example.engine.HarnessMemoryPolicy
import com.example.engine.MeshPacket
import com.example.engine.MeshSecurityAndGeo
import com.example.engine.MeshTransport
import com.example.engine.OfflineMeshEngine
import com.example.engine.PersistentContextSpine
import com.example.engine.RecursiveTurnPipeline
import com.example.engine.ThermalLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Layer 4 verification suite for the zero-lock-in Nexus GGUF harness substrate:
 * 1. Golden fixture deterministic state_hash invariance (desktop/mobile parity).
 * 2. Thermal / low-RAM context bounding & KV eviction triggers.
 * 3. Privacy-preserving coarse geohash quantization & beacon rate limiting.
 * 4. Mesh envelope TTL drop, deduplication, digest check, and HMAC-SHA256 tamper rejection.
 */
@RunWith(RobolectricTestRunner::class)
class HarnessSubstrateTest {

    @Test
    fun goldenFixtureProducesDeterministicStateHashAndCapsRecursionDepth() {
        val baseSpine = PersistentContextSpine(stateHash = "0000000000000000", maxDepth = 2)
        val prompt = "Check coupling equation 2*(3+4)^2 and lorentz 0.866"

        val runA = RecursiveTurnPipeline.evaluatePreMessage(
            userText = prompt,
            spine = baseSpine,
            nexusHash = "deadbeef",
            folderSummary = "Docs (4)",
            meshSummary = "1 peer",
            hardwareTelemetrySummary = "Cell #9q8y · No LiDAR",
            requestedDepth = 0
        )
        val runB = RecursiveTurnPipeline.evaluatePreMessage(
            userText = "  Check coupling   equation 2*(3+4)^2 and lorentz 0.866  ",
            spine = baseSpine,
            nexusHash = "deadbeef",
            folderSummary = "Different display text ignored by canonical hash",
            meshSummary = "0 peers",
            hardwareTelemetrySummary = "ignored",
            requestedDepth = 5 // must cap at maxDepth=2
        )

        // Identical canonical prompt + equations + parent hash => byte-for-byte identical stateHash
        assertEquals(runA.stateHash, runB.stateHash)
        assertEquals(16, runA.stateHash.length)
        assertTrue(runA.precomputedMathLines.any { it.contains("98") })
        assertTrue(runB.depthCapped)
        assertEquals(2, runB.recursionDepth)

        // Content-addressed post-turn delta chains parentHash -> stateHash
        val post = RecursiveTurnPipeline.evaluatePostMessage(
            userText = prompt,
            assistantText = "Verified result 98 and Lorentz factor matches 2.00.",
            roleUsed = "reasoning",
            preEval = runA,
            duringStatus = DuringStreamStatus(),
            prevSpine = baseSpine,
            nowMs = 1_700_000_000_000L
        )
        assertTrue(post.isValidOutput)
        assertNotNull(post.delta)
        assertEquals(baseSpine.stateHash, post.delta?.parentHash)
        assertEquals(runA.stateHash, post.nextSpine.stateHash)
        assertEquals(baseSpine.stateHash, post.nextSpine.parentHash)
    }

    @Test
    fun memoryPolicyBoundsContextAndEvictsKvOnPressure() {
        val policy = HarnessMemoryPolicy()

        assertEquals(2048, policy.boundContextLength(4096, availableRamMb = 2400L, thermalLevel = ThermalLevel.NORMAL))
        assertEquals(1024, policy.boundContextLength(2048, availableRamMb = 750L, thermalLevel = ThermalLevel.NORMAL))
        assertEquals(512, policy.boundContextLength(2048, availableRamMb = 420L, thermalLevel = ThermalLevel.NORMAL))
        assertEquals(512, policy.boundContextLength(2048, availableRamMb = 3000L, thermalLevel = ThermalLevel.CRITICAL))
        assertEquals(1024, policy.boundContextLength(2048, availableRamMb = 3000L, thermalLevel = ThermalLevel.THROTTLED))

        assertFalse(policy.shouldEvictKvCache(availableRamMb = 2000L, thermalLevel = ThermalLevel.WARM))
        assertTrue(policy.shouldEvictKvCache(availableRamMb = 400L, thermalLevel = ThermalLevel.NORMAL))
        assertTrue(policy.shouldEvictKvCache(availableRamMb = 2000L, thermalLevel = ThermalLevel.CRITICAL))
    }

    @Test
    fun geohashQuantizesCoordinatesAndRateLimitsBeacons() {
        val lat = 37.774929
        val lon = -122.419416
        val cell = MeshSecurityAndGeo.quantizeGeohash(lat, lon, precision = 4)
        assertEquals(4, cell.length)

        val decoded = MeshSecurityAndGeo.decodeGeohashCenter(cell)
        assertNotNull(decoded)
        // Coarse cell center must be within ~0.5 deg (~50km) and NOT expose exact input coords
        assertTrue(kotlin.math.abs(decoded!!.first - lat) < 0.5)
        assertTrue(kotlin.math.abs(decoded.second - lon) < 0.5)
        assertFalse(cell.contains("37.7749"))

        assertTrue(MeshSecurityAndGeo.canSendBeacon(lastSentMs = 0L, nowMs = 1_000L))
        assertFalse(MeshSecurityAndGeo.canSendBeacon(lastSentMs = 10_000L, nowMs = 20_000L, minIntervalMs = 15_000L))
        assertTrue(MeshSecurityAndGeo.canSendBeacon(lastSentMs = 10_000L, nowMs = 26_000L, minIntervalMs = 15_000L))
    }

    @Test
    fun meshEnvelopeEnforcesHmacTamperCheckTtlAndDigest() {
        val key = "neighbor-barn-key-2026"
        val rx = OfflineMeshEngine(localPeerId = "node_rx", localLabel = "RX-A16")
        rx.setSharedPassphrase(key)

        val packet = MeshPacket(
            id = "env_01",
            fromPeerId = "node_tx",
            fromLabel = "TX-A16",
            transport = MeshTransport.LAN_UDP.label,
            payload = "Free offline mesh heartbeat",
            nexusHash = "cafebabe",
            swarmOrderR = 0.88f,
            timestampMs = 1_700_000_000_000L,
            parentHash = "0000111122223333",
            ttl = 2,
            geohash = "9q8y"
        )

        val wireSigned = OfflineMeshEngine.encodePacketJson(packet, sharedPassphrase = key)
        // Exact GPS is never serialized
        assertFalse(wireSigned.contains("37.77"))

        // Valid key decodes & verifies
        val verified = OfflineMeshEngine.decodePacketJson(wireSigned, MeshTransport.LAN_UDP.label, sharedPassphrase = key)
        assertNotNull(verified)
        assertTrue(rx.ingestPacket(verified!!, "192.168.43.5"))
        assertTrue(rx.state.value.peers.first().verifiedMac)
        assertEquals("9q8y", rx.state.value.peers.first().geohash)

        // Wrong passphrase rejects cleanly
        assertNull(OfflineMeshEngine.decodePacketJson(wireSigned, MeshTransport.LAN_UDP.label, sharedPassphrase = "wrong"))

        // Tampered payload rejects digest + MAC check
        val tamperedWire = wireSigned.replace("Free offline", "Fake offline")
        assertNull(OfflineMeshEngine.decodePacketJson(tamperedWire, MeshTransport.LAN_UDP.label, sharedPassphrase = key))

        // Expired TTL=0 frame is dropped
        val expired = packet.copy(id = "env_expired", ttl = 0)
        val expiredDecoded = OfflineMeshEngine.decodePacketJson(
            OfflineMeshEngine.encodePacketJson(expired, sharedPassphrase = key),
            MeshTransport.LAN_UDP.label,
            sharedPassphrase = key
        )
        assertNotNull(expiredDecoded)
        assertFalse(rx.ingestPacket(expiredDecoded!!, "192.168.43.5"))
        assertEquals(1, rx.state.value.packetsDroppedTtl)

        // Unsigned packet dropped when signing is enabled
        val unsigned = packet.copy(id = "env_unsigned", mac = "")
        assertFalse(rx.ingestPacket(unsigned, "192.168.43.6"))
        assertEquals(1, rx.state.value.packetsDroppedIntegrity)
    }

    @Test
    fun freedomSubstrateMathCouplesCodeBuildCreateCommunicate() {
        val coolScalars = com.example.engine.CoupledScalars(coherence = 0.85f, contextBudgetScale = 1.0f)
        val freeState = com.example.engine.FreedomSubstrateMath.compute(
            controls = com.example.engine.FreedomControlsState(
                mode = com.example.engine.FreedomMode.NEIGHBORLY,
                couplingEnabled = true,
                couplingGain = 1.0f,
                maxRecursionDepth = 3,
                hmacSigningActive = true
            ),
            scalars = coolScalars,
            spineQuality = 0.88f,
            swarmOrderR = 0.82f,
            realPeerCount = 3,
            thermalLevel = ThermalLevel.NORMAL,
            localModelCount = 4,
            isLanRunning = true,
            isAcousticListening = true,
            hasCoarseGeohash = true
        )
        assertTrue(freeState.pillars.freedomIndex > 0.75f)
        assertEquals(3, freeState.domains.buildDepthCap)
        assertTrue(freeState.domains.commRecommendedTtl >= 3)
        assertTrue(freeState.toPromptDirective().contains("FREEDOM SUBSTRATE"))

        // Critical heat must honestly drop headroom and clamp recursion depth to 1
        val hotState = com.example.engine.FreedomSubstrateMath.compute(
            controls = freeState.controls,
            scalars = coolScalars.copy(contextBudgetScale = 0.55f),
            spineQuality = 0.88f,
            swarmOrderR = 0.82f,
            realPeerCount = 3,
            thermalLevel = ThermalLevel.CRITICAL,
            localModelCount = 4,
            isLanRunning = true,
            isAcousticListening = true,
            hasCoarseGeohash = true
        )
        assertTrue(hotState.pillars.headroom < freeState.pillars.headroom)
        assertTrue(hotState.pillars.freedomIndex < freeState.pillars.freedomIndex)
        assertEquals(1, hotState.domains.buildDepthCap)

        // Conserve posture yields slower beacons and lower TTL than Neighborly
        val conserveState = com.example.engine.FreedomSubstrateMath.compute(
            controls = com.example.engine.FreedomControlsState(mode = com.example.engine.FreedomMode.CONSERVE),
            scalars = coolScalars,
            spineQuality = 0.8f,
            swarmOrderR = 0.7f,
            realPeerCount = 1,
            thermalLevel = ThermalLevel.NORMAL,
            localModelCount = 2,
            isLanRunning = true,
            isAcousticListening = false,
            hasCoarseGeohash = false
        )
        assertTrue(conserveState.domains.commBeaconIntervalMs > freeState.domains.commBeaconIntervalMs)
        assertTrue(conserveState.domains.commRecommendedTtl < freeState.domains.commRecommendedTtl)

        // Turning coupling off freezes defaults and omits prompt directive
        val offState = com.example.engine.FreedomSubstrateMath.compute(
            controls = com.example.engine.FreedomControlsState(couplingEnabled = false),
            scalars = coolScalars,
            spineQuality = 0.8f,
            swarmOrderR = 0.7f,
            realPeerCount = 0,
            thermalLevel = ThermalLevel.NORMAL,
            localModelCount = 1,
            isLanRunning = false,
            isAcousticListening = false,
            hasCoarseGeohash = false
        )
        assertEquals("", offState.toPromptDirective())
        assertTrue(offState.domains.codeSummary.contains("Frozen"))

        // Water-memory fading kernel decays exponentially with elapsed age and scales with τ
        val freshW = com.example.engine.FreedomSubstrateMath.computeWaterMemoryRetention(elapsedAgeSec = 5f, tauSec = 120f, swarmOrderR = 0.8f)
        val staleW = com.example.engine.FreedomSubstrateMath.computeWaterMemoryRetention(elapsedAgeSec = 180f, tauSec = 120f, swarmOrderR = 0.8f)
        val longTauW = com.example.engine.FreedomSubstrateMath.computeWaterMemoryRetention(elapsedAgeSec = 180f, tauSec = 280f, swarmOrderR = 0.8f)
        assertTrue(freshW > staleW)
        assertTrue(longTauW > staleW)
    }

    @Test
    fun deviceAutoTunerAdaptsAcrossDevicesAndFlagsThrash() {
        // 4 GB tight mobile phone (e.g., Galaxy A16 4GB) loading a 2.5 GB 4B Q4_K_M GGUF
        val a16Tight = com.example.engine.DeviceAutoTuner.compute(
            totalRamMb = 4096L,
            availableRamMb = 1800L,
            cpuCores = 8,
            modelSizeMb = 2500L,
            requestedContextTokens = 4096,
            requestedMaxTokens = 1024,
            requestedThreads = 8
        )
        assertEquals(com.example.engine.DeviceTier.LOW_RAM, a16Tight.tier)
        assertTrue(a16Tight.isLargeModel)
        assertTrue(a16Tight.willThrashMmap)
        assertNotNull(a16Tight.warning)
        assertTrue(a16Tight.recommendedThreads <= 3)
        assertEquals(512, a16Tight.recommendedContextTokens)
        assertEquals(128, a16Tight.recommendedBatchSize)
        assertEquals(2, a16Tight.recommendedMaxHistoryTurns)
        assertTrue(a16Tight.compactPromptMode)

        // 12 GB flagship phone loading the exact same 2.5 GB 4B GGUF
        val flagship = com.example.engine.DeviceAutoTuner.compute(
            totalRamMb = 12288L,
            availableRamMb = 6200L,
            cpuCores = 8,
            modelSizeMb = 2500L,
            requestedContextTokens = 4096,
            requestedMaxTokens = 1024,
            requestedThreads = 8
        )
        assertEquals(com.example.engine.DeviceTier.HIGH_END, flagship.tier)
        assertFalse(flagship.willThrashMmap)
        assertNull(flagship.warning)
        assertTrue(flagship.recommendedContextTokens > a16Tight.recommendedContextTokens)
        assertTrue(flagship.recommendedBatchSize > a16Tight.recommendedBatchSize)
        assertTrue(flagship.recommendedMaxHistoryTurns > a16Tight.recommendedMaxHistoryTurns)
    }

    @Test
    fun modelCapabilityAtlasFitsBudgetsAndDeduplicates() {
        val compact = com.example.engine.ModelCapabilityAtlas.selectMap("coder", compact = true)
        val full = com.example.engine.ModelCapabilityAtlas.selectMap("reasoning", compact = false)

        assertTrue(compact.contains(com.example.engine.ModelCapabilityAtlas.MARKER))
        assertTrue(compact.contains("F=(A·C·N·H)"))
        assertTrue(compact.contains("e^(-Δt/τ)"))
        assertTrue(compact.contains("CODER"))
        assertTrue(compact.length < 520)

        assertTrue(full.contains("Router"))
        assertTrue(full.contains("Globe"))
        assertTrue(full.contains("DeviceAutoTuner"))
        assertTrue(full.contains("REASONING"))
        assertTrue(full.length < 1050)

        // Calling ensureAttached twice must NOT duplicate the atlas
        val once = com.example.engine.ModelCapabilityAtlas.ensureAttached("Be helpful.", "main", compact = true)
        val twice = com.example.engine.ModelCapabilityAtlas.ensureAttached(once, "main", compact = false)
        assertEquals(once, twice)
    }

    @Test
    fun customEquationTunerAndRolePresetsWork() {
        val eq = com.example.engine.CustomTuningEquations(
            enabled = true,
            temperatureExpr = "0.50 - 0.10*ramPressure - 0.10*loopDetected",
            repeatPenaltyExpr = "1.10 + 0.05*loopDetected",
            maxTokensExpr = "512 * thermalScale"
        )
        val eval = com.example.engine.CustomEquationTuner.evaluate(
            eq = eq,
            ramPressure = 0.5f,
            thermalLevel = ThermalLevel.WARM,
            avgTokPerSec = 6f,
            coherence = 0.8f,
            loopDetected = true,
            modelSizeMb = 1900L
        )
        assertNull(eval.errorNote)
        assertEquals(0.35f, eval.temperature, 0.02f)
        assertEquals(1.15f, eval.repeatPenalty, 0.02f)
        assertTrue(eval.maxTokens in 400..460)

        // Clamp guard on extreme output
        val clamped = com.example.engine.CustomEquationTuner.evaluate(
            eq = eq.copy(temperatureExpr = "9.9", maxTokensExpr = "99999"),
            ramPressure = 0f,
            thermalLevel = ThermalLevel.NORMAL,
            avgTokPerSec = 10f,
            coherence = 1f,
            loopDetected = false,
            modelSizeMb = 500L
        )
        assertEquals(1.35f, clamped.temperature, 0.001f)
        assertEquals(2048, clamped.maxTokens)

        // Preset catalog covers all 5 roles with sane bounds
        assertEquals(5, com.example.engine.RolePresetCatalog.presets.size)
        assertTrue(com.example.engine.RolePresetCatalog.presets.any { it.id == "preset_large_4b" })
    }

    @Test
    fun extendedResponsesLiftCapsExceptCriticalThermal() {
        val standard = com.example.engine.DeviceAutoTuner.compute(
            totalRamMb = 6144L,
            availableRamMb = 3600L,
            cpuCores = 8,
            modelSizeMb = 1900L,
            requestedContextTokens = 4096,
            requestedMaxTokens = 3072,
            requestedThreads = 4,
            thermalLevel = ThermalLevel.NORMAL,
            allowExtendedResponses = false
        )
        assertEquals(320, standard.recommendedMaxTokens)

        val extended = com.example.engine.DeviceAutoTuner.compute(
            totalRamMb = 6144L,
            availableRamMb = 3600L,
            cpuCores = 8,
            modelSizeMb = 1900L,
            requestedContextTokens = 4096,
            requestedMaxTokens = 3072,
            requestedThreads = 4,
            thermalLevel = ThermalLevel.NORMAL,
            allowExtendedResponses = true
        )
        assertEquals(4096, extended.recommendedContextTokens)
        assertEquals(3072, extended.recommendedMaxTokens)

        val criticalThermal = com.example.engine.DeviceAutoTuner.compute(
            totalRamMb = 6144L,
            availableRamMb = 3600L,
            cpuCores = 8,
            modelSizeMb = 1900L,
            requestedContextTokens = 4096,
            requestedMaxTokens = 3072,
            requestedThreads = 4,
            thermalLevel = ThermalLevel.CRITICAL,
            allowExtendedResponses = true
        )
        assertEquals(192, criticalThermal.recommendedMaxTokens)

        val eqExtended = com.example.engine.CustomEquationTuner.evaluate(
            eq = com.example.engine.CustomTuningEquations(enabled = true, maxTokensExpr = "99999"),
            ramPressure = 0f,
            thermalLevel = ThermalLevel.NORMAL,
            avgTokPerSec = 10f,
            coherence = 1f,
            loopDetected = false,
            modelSizeMb = 500L,
            allowExtendedResponses = true
        )
        assertEquals(4096, eqExtended.maxTokens)
    }
}
