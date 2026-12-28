package com.example.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Full v11.2 Test Manifest Verification Suite (T1–T17, JVM gates).
 * Note: T12 (real physical A16 + second phone handshake) is a hardware gate that blocks v11.3
 * and stays honestly marked unverified in every receipt's status_note.
 */
class NexusV112ManifestTest {

    private val fakeDownProbe = object : Socks5PortProbe {
        override fun isReachable(host: String, port: Int, timeoutMs: Int): Boolean = false
    }
    private val fakeUpProbe = object : Socks5PortProbe {
        override fun isReachable(host: String, port: Int, timeoutMs: Int): Boolean = true
    }

    @Test
    fun t1_nxhand1_wellFormedAndSignatureVerifies() {
        val alice = NexusHandshakeEngine.generateIdentity("alice")
        val hs = NexusHandshakeEngine.buildSignedHandshake(
            identity = alice,
            zoneCell = "cell-42-19",
            mode = NodeMode.LAN_ONLY,
            uplinkAvailable = true,
            bridgeEnabled = true,
            orbotLive = false,
            surplus = setOf("VISION_OCR", "VOICE_OPUS_24K")
        )
        val parsed = NexusHandshakeEngine.parseHandshakeWire(hs.toWireString())
        assertNotNull(parsed)
        assertTrue(parsed!!.bridgeAdvertised)
        assertTrue(parsed.uplinkAdvertised)
        assertEquals("AUTO_JOINED", parsed.autoJoinStatus)

        val (nextStore, res) = NexusHandshakeEngine.verifyHandshake(parsed, alice.publicKeyB64, StateNodeStore())
        assertTrue(res is VerifyResult.Accepted)
        assertTrue(nextStore.pinnedPeers.containsKey(alice.fingerprintSha256))
    }

    @Test
    fun t2_badSignatureRejectedAndLogged() {
        val alice = NexusHandshakeEngine.generateIdentity("alice")
        val mallory = NexusHandshakeEngine.generateIdentity("mallory")
        val forged = NexusHandshakeEngine.buildSignedHandshake(
            identity = mallory,
            zoneCell = "cell-1-1",
            mode = NodeMode.OPEN,
            uplinkAvailable = true
        ).copy(nodeFingerprint = alice.fingerprintSha256)

        val (storeAfter, res) = NexusHandshakeEngine.verifyHandshake(forged, alice.publicKeyB64, StateNodeStore())
        assertTrue(res is VerifyResult.Rejected)
        assertEquals(1, storeAfter.quarantine.size)
    }

    @Test
    fun t3_airgapMode_zeroOutboundInitiationInCodePath() {
        val alice = NexusHandshakeEngine.generateIdentity("alice")
        val airgapped = StateNodeStore(mode = NodeMode.AIRGAP)
        assertFalse(NexusHandshakeEngine.canInitiateOutbound(airgapped.mode))
        assertNull(NexusHandshakeEngine.selectBestRadioTier(RadioLadderTier.entries.toSet(), NodeMode.AIRGAP, 100))

        val pkt = NexusStateTransceiverEngine.buildSignedStatePacket(
            alice, "dst", 1, 1, StateKind.SPINE_DELTA, "hello".toByteArray()
        )
        assertTrue(NexusStateTransceiverEngine.prepareOutbound(airgapped, pkt) is VerifyResult.Rejected)

        val hs = NexusHandshakeEngine.buildSignedHandshake(
            alice, "cell-0-0", NodeMode.AIRGAP, uplinkAvailable = true, bridgeEnabled = true, orbotLive = true
        )
        assertFalse(hs.bridgeAdvertised)
        assertFalse(hs.uplinkAdvertised)
        assertFalse(hs.caps.contains("TOR:yes"))
    }

    @Test
    fun t4_nxstate1_hashMismatchRejectedAtDoor() {
        val alice = NexusHandshakeEngine.generateIdentity("alice")
        val bobStore = StateNodeStore(pinnedPeers = mapOf(alice.fingerprintSha256 to alice.publicKeyB64))
        val pkt = NexusStateTransceiverEngine.buildSignedStatePacket(
            alice, "bob", 1, 1, StateKind.ENGRAM, "original".toByteArray()
        ).copy(payloadBytes = "tampered".toByteArray())

        val (after, res) = NexusStateTransceiverEngine.receiveStatePacket(bobStore, pkt)
        assertTrue(res is VerifyResult.Rejected)
        assertTrue(after.inboxJournal.isEmpty())
        assertEquals(1, after.quarantine.size)
    }

    @Test
    fun t5_forkHeal_preservesBothHistoriesZeroLossZeroOverwrite() {
        val alice = NexusHandshakeEngine.generateIdentity("alice")
        val bob = NexusHandshakeEngine.generateIdentity("bob")
        val pins = mapOf(alice.fingerprintSha256 to alice.publicKeyB64, bob.fingerprintSha256 to bob.publicKeyB64)

        var storeA = StateNodeStore(pinnedPeers = pins)
        var storeB = StateNodeStore(pinnedPeers = pins)

        val common = NexusStateTransceiverEngine.buildSignedStatePacket(alice, "all", 1, 1, StateKind.SPINE_DELTA, "shared-root".toByteArray())
        storeA = NexusStateTransceiverEngine.flushInboxToSpine(NexusStateTransceiverEngine.receiveStatePacket(storeA, common).first)
        storeB = NexusStateTransceiverEngine.flushInboxToSpine(NexusStateTransceiverEngine.receiveStatePacket(storeB, common).first)

        // Independent fork
        val forkA = NexusStateTransceiverEngine.buildSignedStatePacket(alice, "all", 2, 1, StateKind.SPINE_DELTA, "alice-fork".toByteArray())
        val forkB = NexusStateTransceiverEngine.buildSignedStatePacket(bob, "all", 2, 1, StateKind.SPINE_DELTA, "bob-fork".toByteArray())
        storeA = NexusStateTransceiverEngine.flushInboxToSpine(NexusStateTransceiverEngine.receiveStatePacket(storeA, forkA).first)
        storeB = NexusStateTransceiverEngine.flushInboxToSpine(NexusStateTransceiverEngine.receiveStatePacket(storeB, forkB).first)

        val (healedA, healedB) = NexusStateTransceiverEngine.healForkedSpines(storeA, storeB)
        assertEquals(3, healedA.spine.size)
        assertEquals(3, healedB.spine.size)
        assertEquals(setOf("shared-root", "alice-fork", "bob-fork"), healedA.spine.map { it.payloadText }.toSet())
        assertEquals(healedA.spine.map { it.id }, healedB.spine.map { it.id })
    }

    @Test
    fun t6_outOfOrderAndDuplicatePackets_idempotentAndOrdered() {
        val alice = NexusHandshakeEngine.generateIdentity("alice")
        var store = StateNodeStore(pinnedPeers = mapOf(alice.fingerprintSha256 to alice.publicKeyB64))
        val p2 = NexusStateTransceiverEngine.buildSignedStatePacket(alice, "bob", 1, 2, StateKind.ENGRAM, "second".toByteArray())
        val p1 = NexusStateTransceiverEngine.buildSignedStatePacket(alice, "bob", 1, 1, StateKind.ENGRAM, "first".toByteArray())

        store = NexusStateTransceiverEngine.receiveStatePacket(store, p2).first
        store = NexusStateTransceiverEngine.receiveStatePacket(store, p2).first // dup
        store = NexusStateTransceiverEngine.receiveStatePacket(store, p1).first // out of order
        store = NexusStateTransceiverEngine.flushInboxToSpine(store)

        assertEquals(listOf("first", "second"), store.spine.map { it.payloadText })
        assertTrue(store.receipts.any { it.duplicateCount == 1 })
    }

    @Test
    fun t7_bleTrickle_deltaSurvivesDisconnectMidSync() {
        val alice = NexusHandshakeEngine.generateIdentity("alice")
        var sender = StateNodeStore(mode = NodeMode.LAN_ONLY)
        val receiver = StateNodeStore(pinnedPeers = mapOf(alice.fingerprintSha256 to alice.publicKeyB64))
        val pkt = NexusStateTransceiverEngine.buildSignedStatePacket(alice, "bob", 1, 1, StateKind.ENGRAM, "ble-delta".toByteArray())

        sender = NexusStateTransceiverEngine.queueBleTrickle(sender, pkt, nowMs = 1_000L)
        // Disconnected for 30s
        val (stillQueued, stillEmpty) = NexusStateTransceiverEngine.flushBleTrickle(sender, receiver, linkConnected = false, nowMs = 31_000L)
        assertEquals(1, stillQueued.bleOutbox.size)
        assertTrue(stillEmpty.spine.isEmpty())

        // Reconnect
        val (flushedSender, syncedReceiver) = NexusStateTransceiverEngine.flushBleTrickle(stillQueued, stillEmpty, linkConnected = true, nowMs = 32_000L)
        assertTrue(flushedSender.bleOutbox.isEmpty())
        assertEquals(listOf("ble-delta"), syncedReceiver.spine.map { it.payloadText })
    }

    @Test
    fun t8_updateManifestWithWrongKeyRejected() {
        val trusted = NexusHandshakeEngine.generateIdentity("trusted")
        val attacker = NexusHandshakeEngine.generateIdentity("attacker")
        val apkBytes = "nexus-apk-bytes".toByteArray()
        val forgedManifest = SignedUpdateEngine.signUpdateManifest(
            publisher = attacker,
            versionCode = 13,
            versionName = "11.3",
            artifactName = "nexus.apk",
            artifactBytes = apkBytes
        )
        val outcome = SignedUpdateEngine.verifyAndResolveInstall(
            manifest = forgedManifest,
            artifactBytes = apkBytes,
            trustedPeerKeys = mapOf(trusted.fingerprintSha256 to trusted.publicKeyB64),
            canRequestPackageInstalls = true
        )
        assertTrue(outcome is UpdateInstallOutcome.Rejected)
    }

    @Test
    fun t9_ggufOnStateChannelRejectedByDesign() {
        val alice = NexusHandshakeEngine.generateIdentity("alice")
        val store = StateNodeStore(pinnedPeers = mapOf(alice.fingerprintSha256 to alice.publicKeyB64))
        val magicGguf = "GGUF\u0003\u0000\u0000\u0000fake-weights".toByteArray()
        val pkt = NexusStateTransceiverEngine.buildSignedStatePacket(
            alice, "bob", 1, 1, StateKind.ENGRAM, magicGguf
        )
        assertTrue(NexusStateTransceiverEngine.prepareOutbound(store, pkt) is VerifyResult.Rejected)
        val (after, rx) = NexusStateTransceiverEngine.receiveStatePacket(store, pkt)
        assertTrue(rx is VerifyResult.Rejected)
        assertTrue(after.inboxJournal.isEmpty())
    }

    @Test
    fun t10_receiptEmittedEverySyncWithMandatoryStatusNote() {
        val alice = NexusHandshakeEngine.generateIdentity("alice")
        val store = StateNodeStore(pinnedPeers = mapOf(alice.fingerprintSha256 to alice.publicKeyB64))
        val pkt = NexusStateTransceiverEngine.buildSignedStatePacket(
            alice, "bob", 1, 1, StateKind.RECEIPT, "ok".toByteArray()
        )
        val (after, _) = NexusStateTransceiverEngine.receiveStatePacket(store, pkt)
        assertEquals(1, after.receipts.size)
        val r = after.receipts.single()
        assertTrue(r.bytesIn > 0)
        assertEquals(1, r.acceptedCount)
        assertTrue(r.statusNote.isNotBlank())
    }

    @Test
    fun t11_voiceCallOpus24kbpsLoopback() {
        val receipt = OpusLoopbackEngine.runLoopbackTest(25)
        assertTrue(receipt.passed)
        assertEquals(24_000, receipt.targetBitrateBps)
        assertEquals(60, receipt.avgFrameBytes)
        assertTrue(receipt.statusNote.isNotBlank())
    }

    @Test
    fun t13_missingInstallPermissionDegradesToFilesFallback() {
        val publisher = NexusHandshakeEngine.generateIdentity("publisher")
        val apkBytes = "signed-open-apk-v11.2".toByteArray()
        val manifest = SignedUpdateEngine.signUpdateManifest(
            publisher = publisher,
            versionCode = 12,
            versionName = "11.2",
            artifactName = "nexus-11.2.apk",
            artifactBytes = apkBytes,
            pushedBy = "local_ai"
        )
        assertFalse(manifest.encrypted)
        val outcome = SignedUpdateEngine.verifyAndResolveInstall(
            manifest = manifest,
            artifactBytes = apkBytes,
            trustedPeerKeys = mapOf(publisher.fingerprintSha256 to publisher.publicKeyB64),
            canRequestPackageInstalls = false
        )
        assertTrue(outcome is UpdateInstallOutcome.SavedToFilesFallback)
        val fb = outcome as UpdateInstallOutcome.SavedToFilesFallback
        assertTrue(fb.guidance.contains("Files"))
        assertTrue(fb.statusNote.isNotBlank())
    }

    @Test
    fun t14_v111Guards_bundledMlKit_noPassphraseUi_uncapped_nxrepo100gb_escapeZip() {
        // 1. Bundled-only ML Kit check (zero play-services-mlkit-* anywhere in build files)
        val projectRoot = generateSequence(File(".").absoluteFile) { it.parentFile }
            .firstOrNull { File(it, "gradle/libs.versions.toml").exists() }
        assertNotNull(projectRoot)
        val toml = File(projectRoot!!, "gradle/libs.versions.toml").readText()
        val appGradle = File(projectRoot, "app/build.gradle.kts").readText()
        val manifest = File(projectRoot, "app/src/main/AndroidManifest.xml").readText()
        assertFalse("Must NOT use Play Services ML Kit", toml.contains("play-services-mlkit"))
        assertFalse("Must NOT use Play Services ML Kit", appGradle.contains("play-services-mlkit"))
        assertTrue(toml.contains("text-recognition"))
        assertTrue(toml.contains("barcode-scanning"))
        assertTrue(toml.contains("image-labeling"))
        // Play Creator Program compliance: zero REQUEST_INSTALL_PACKAGES in default manifest
        assertFalse("REQUEST_INSTALL_PACKAGES must be omitted from default manifest", manifest.contains("REQUEST_INSTALL_PACKAGES"))

        // 2. Zero passphrase input UI in NexusGlobePane
        val globePane = File(projectRoot, "app/src/main/java/com/example/ui/components/NexusGlobePane.kt").readText()
        assertFalse(globePane.contains("mesh_passphrase_input"))
        assertFalse(globePane.contains("PasswordVisualTransformation"))

        // 3. Raw uncapped streaming lifts 192/512/4096 app clamps
        val (pipeState, pipeReport) = OptInPipelineEngine.runPreRecursionChecks(
            state = OptInPipelineState(),
            availableRamMb = 4096L,
            thermalLevel = "COOL",
            batteryPrivacyMode = false,
            requestedDepth = 1,
            maxDepth = 2,
            estimatedContextTokens = 8192,
            stateHash = "abc",
            rawUncappedStreaming = true
        )
        assertTrue(pipeReport.allowed)
        assertEquals(OptInPipelineEngine.RAW_UNCAPPED_OUTPUT_SENTINEL, pipeState.lastOutputTokenCap)

        // 4. NXREPO1| 100 GB honest routing + branch compare-beside + Refuge door
        val bigDesc = RepoAutoDecoderAndBranchEngine.decodeAndRoute(
            rawInput = "NXREPO1|HUGGING_FACE_URL|org/giant-100B-Q4_K_M|100|Q4_K_M|arch-v1|",
            phoneAvailableRamGb = 6.0,
            phoneFreeStorageGb = 256.0,
            hasConsentingBigRig = true,
            airGapped = false
        )
        assertFalse(bigDesc.canFitOnPhoneRam)
        assertEquals(InferenceRouteTarget.PC_RIG_STREAM, bigDesc.routeTarget)
        val branches = RepoAutoDecoderAndBranchEngine.forkCompareBeside(
            emptyList(), null, "Main", "Hi", "arch", "ds", "ok", "reply", 0.9f
        )
        assertEquals(1, branches.size)

        // 5. MediaVisionLab deduplication + shell/handshake QR detection
        val mediaRep = MediaVisionLabEngine.buildReport(
            sourceKind = MediaSourceKind.VIDEO,
            frameCount = 4,
            rawOcrBlocks = listOf("Line A\nLine B", "Line B"),
            rawQrPayloads = listOf("FBSHELL1|abc", "NXHAND1|1|2|3|LAN_ONLY|BRIDGE:yes|||sig"),
            rawLabels = listOf(MediaLabelFinding("Notebook", 0.8f), MediaLabelFinding("notebook", 0.95f))
        )
        assertEquals(listOf("Line A", "Line B"), mediaRep.ocrLines)
        assertEquals(1, mediaRep.shellPayloads.size)
        assertEquals(1, mediaRep.handshakePayloads.size)
        assertEquals(0.95f, mediaRep.labels.single().confidence, 0.001f)

        // 6. Portal URL validator + Air-Gap block
        assertNull(EscapeHatchExportEngine.validatePortalUrl("https://example.org", airGapped = true).first)
        assertNull(EscapeHatchExportEngine.validatePortalUrl("file:///etc/passwd", airGapped = false).first)
        assertEquals("http://127.0.0.1:47880/debug", EscapeHatchExportEngine.validatePortalUrl("http://127.0.0.1:47880/debug", airGapped = false).first)

        // 7. Escape-Hatch ZIP + self-check + exec/traversal rejection + opt-in auto-save Air-Gap gate
        assertFalse(EscapeHatchExportEngine.isSafeEntryName("../evil.txt"))
        assertFalse(EscapeHatchExportEngine.isSafeEntryName("payload.dex"))
        val check = EscapeHatchExportEngine.runSelfCheck(true, true, true, true, true, true, true)
        assertTrue(check.allPassed)
        assertTrue(check.statusNote.isNotBlank())
        val zip = EscapeHatchExportEngine.buildZipBundle(
            entries = mapOf("llms.txt" to "nexus".toByteArray()),
            ggufSha256Refs = listOf("63a33f32... model.gguf"),
            receipt = check
        )
        assertEquals(64, zip.sha256Hex.length)
        assertFalse(EscapeHatchAutoSaveConfig(enabled = true).canAutoSaveNow(NodeMode.AIRGAP))
        assertFalse(EscapeHatchAutoSaveConfig(enabled = false).canAutoSaveNow(NodeMode.LAN_ONLY))
    }

    @Test
    fun t15_bridgeNoNodeAcceptsZeroForwardedEgressInCodePath() {
        val cfg = EgressConfig(
            nodeMode = NodeMode.OPEN,
            consumerRoute = EgressRoute.DIRECT,
            uplinkAvailable = true,   // UPLINK:yes is DISTINCT from BRIDGE:no!
            bridgeEnabled = false     // BRIDGE:no
        )
        assertTrue(cfg.effectiveUplinkActive)
        assertFalse(cfg.effectiveBridgeActive)

        val receipt = EgressAndBridgeEngine.forwardForPeer(cfg, "peer-fp-1", requestedBytes = 102_400L, probe = fakeUpProbe)
        assertFalse(receipt.accepted)
        assertEquals(0L, receipt.bytesForwarded)
        assertTrue(receipt.statusNote.contains("BRIDGE:no"))

        // Default outside AIRGAP is true:
        assertTrue(EgressConfig(nodeMode = NodeMode.LAN_ONLY).bridgeEnabled)
    }

    @Test
    fun t16_orbotAbsent_nodeAdvertisesNoTorRoutes() {
        val alice = NexusHandshakeEngine.generateIdentity("alice")
        val cfg = EgressConfig(
            nodeMode = NodeMode.OPEN,
            consumerRoute = EgressRoute.ORBOT_LOCAL,
            uplinkAvailable = true,
            bridgeEnabled = true
        )
        val uplinkReceipt = EgressAndBridgeEngine.emitUplinkReceipt(cfg, probe = fakeDownProbe)
        assertFalse(uplinkReceipt.orbotReachable)
        assertTrue(uplinkReceipt.statusNote.contains("NOT advertised"))

        val hs = NexusHandshakeEngine.buildSignedHandshake(
            identity = alice,
            zoneCell = "cell-1-1",
            mode = NodeMode.OPEN,
            uplinkAvailable = true,
            bridgeEnabled = true,
            orbotLive = uplinkReceipt.orbotReachable,
            extraCaps = setOf("TOR:yes") // Attempted false claim must be stripped!
        )
        assertFalse(hs.caps.contains("TOR:yes"))
    }

    @Test
    fun t17_dnsLeakUnderOrbotRoute_zeroPacketsOutsideProxyPath() {
        val cfgLocal = EgressConfig(nodeMode = NodeMode.OPEN, consumerRoute = EgressRoute.ORBOT_LOCAL, uplinkAvailable = true)
        val cfgBridge = EgressConfig(nodeMode = NodeMode.OPEN, consumerRoute = EgressRoute.ORBOT_VIA_BRIDGE, uplinkAvailable = true)

        // Proxy UP -> remote DNS through SOCKS5, zero direct DNS packets
        val upRes = EgressAndBridgeEngine.resolveHostname("example.onion", cfgLocal, probe = fakeUpProbe)
        assertTrue(upRes.usedProxyPath)
        assertEquals(0, upRes.directDnsPacketsSent)
        assertFalse(upRes.clearnetFallbackOccurred)
        assertFalse(upRes.blockedFailClosed)

        // Proxy DOWN -> fail-closed, zero direct DNS packets, zero clearnet fallback
        val downResLocal = EgressAndBridgeEngine.resolveHostname("example.org", cfgLocal, probe = fakeDownProbe)
        assertFalse(downResLocal.usedProxyPath)
        assertEquals(0, downResLocal.directDnsPacketsSent)
        assertFalse(downResLocal.clearnetFallbackOccurred)
        assertTrue(downResLocal.blockedFailClosed)

        val downResBridge = EgressAndBridgeEngine.resolveHostname("example.org", cfgBridge, probe = fakeDownProbe)
        assertEquals(0, downResBridge.directDnsPacketsSent)
        assertFalse(downResBridge.clearnetFallbackOccurred)
        assertTrue(downResBridge.blockedFailClosed)
    }
}
