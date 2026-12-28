package com.example.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class GibberTranslatorAndFederationTest {

    @Test
    fun gibberLink_handshakeAndEncryptedDataRoundTrip() {
        val offer = GibberLinkProtocol.buildOfferHandshake("node-seed", "en", seq = 7)
        val parsedOffer = GibberLinkProtocol.decodeFrame(offer)
        assertNotNull(parsedOffer)
        assertEquals(GibberLinkProtocol.Mode.OFFER, parsedOffer!!.mode)
        assertEquals(7, parsedOffer.seq)
        assertTrue(parsedOffer.anonNodeId.startsWith("anon-"))
        assertTrue(parsedOffer.payload.contains("PAGER>1G>2G>3G>4G>5G>WIFI_MESH"))
        assertTrue(parsedOffer.payload.contains("fw=Freewifi"))
        assertTrue(parsedOffer.payload.contains("langs="))
        assertTrue(GibberLinkProtocol.isAiPeerHandshake(parsedOffer))
        assertTrue(MeshPrivacyGuard.findPersonalInfoViolations(offer).isEmpty())
        assertTrue(GibberLinkProtocol.isSafeForMeshBroadcast(offer))

        val accept = GibberLinkProtocol.buildAcceptHandshake("node-seed-2", "es", seq = 7)
        val parsedAccept = GibberLinkProtocol.decodeFrame(accept)
        assertEquals(GibberLinkProtocol.Mode.ACCEPT, parsedAccept?.mode)
        assertTrue(GibberLinkProtocol.isAiPeerHandshake(parsedAccept!!))
        assertTrue(MeshPrivacyGuard.findPersonalInfoViolations(accept).isEmpty())

        // Encrypted TRANSLATE frame hides plaintext and decrypts only with matching key
        val secret = "open-mesh-key"
        val enc = GibberLinkProtocol.encodeFrame(
            mode = GibberLinkProtocol.Mode.TRANSLATE,
            nodeIdSeed = "node-seed",
            langPair = "en>es",
            payload = "Wi-Fi gratis",
            passphrase = secret,
            seq = 3
        )
        assertFalse(enc.contains("Wi-Fi gratis"))
        assertTrue(GibberLinkProtocol.isSafeForMeshBroadcast(enc))
        assertNull(GibberLinkProtocol.decodeFrame(enc, "wrong-key"))
        val dec = GibberLinkProtocol.decodeFrame(enc, secret)
        assertNotNull(dec)
        assertTrue(dec!!.encrypted)
        assertEquals("Wi-Fi gratis", dec.payload)

        // Plaintext TRANSLATE frame MUST be blocked from mesh broadcast
        val plain = GibberLinkProtocol.encodeFrame(
            mode = GibberLinkProtocol.Mode.TRANSLATE,
            nodeIdSeed = "node-seed",
            langPair = "en>es",
            payload = "Wi-Fi gratis",
            passphrase = ""
        )
        assertFalse(GibberLinkProtocol.isSafeForMeshBroadcast(plain))

        // PII inside a control frame MUST be blocked
        val leaky = GibberLinkProtocol.encodeFrame(
            mode = GibberLinkProtocol.Mode.CAPABILITY,
            nodeIdSeed = "node-seed",
            payload = "email=test@example.com"
        )
        assertFalse(GibberLinkProtocol.isSafeForMeshBroadcast(leaky))

        // Tampered CRC fails decoding
        assertNull(GibberLinkProtocol.decodeFrame(offer.dropLast(1) + if (offer.last() == '0') "1" else "0"))
    }

    @Test
    fun gibberLink_compactAcousticFrameFitsBfskAndSupportsErrorCorrection() {
        val offer = GibberLinkProtocol.buildCompactOfferHandshake("node-seed", "en", "es", seq = 5)
        assertTrue(
            "Compact frame must fit <= ${AcousticModemEngine.MAX_PAYLOAD_BYTES}B, was ${offer.toByteArray(Charsets.UTF_8).size}B: $offer",
            offer.toByteArray(Charsets.UTF_8).size <= AcousticModemEngine.MAX_PAYLOAD_BYTES
        )
        assertTrue(MeshPrivacyGuard.findPersonalInfoViolations(offer).isEmpty())

        val decoded = GibberLinkProtocol.decodeCompactAcousticFrame(offer)
        assertNotNull(decoded)
        assertEquals(GibberLinkProtocol.Mode.OFFER, decoded!!.mode)
        assertEquals(5, decoded.seq)
        assertTrue(decoded.isCompact)
        assertTrue(GibberLinkProtocol.isAiPeerHandshake(decoded))

        // Real DSP BFSK round-trip using existing AcousticModemEngine
        val pcm = AcousticModemEngine.modulateFrame(offer, AcousticBand.AUDIBLE_CHIME)
        val demod = AcousticModemEngine.demodulateBuffer(pcm, AcousticBand.AUDIBLE_CHIME)
        assertEquals(offer, demod)

        // BCH(31,21) header checkword round-trip & tamper detection
        val cw = GibberLinkProtocol.encodeSeqHeaderBch(42, GibberLinkProtocol.Mode.TRANSLATE, aiCapable = true)
        assertTrue(GibberLinkProtocol.verifySeqHeaderBch(cw))
        assertEquals(42, GibberLinkProtocol.extractSeqFromBch(cw))
        assertFalse(GibberLinkProtocol.verifySeqHeaderBch(cw xor 0x04))
        assertNull(GibberLinkProtocol.extractSeqFromBch(cw xor 0x04))

        // 3-copy majority-vote error recovery across differently corrupted copies
        val bad1 = offer.replaceRange(0, 1, "X")
        val bad2 = offer.replaceRange(offer.length - 1, offer.length, if (offer.last() == 'A') "B" else "A")
        val bad3 = offer.replaceRange(6, 7, "?")
        val recovered = GibberLinkProtocol.recoverFrameFromCopies(listOf(bad1, bad2, bad3))
        assertNotNull(recovered)
        assertEquals(5, recovered!!.seq)
        assertEquals(GibberLinkProtocol.Mode.OFFER, recovered.mode)
    }

    @Test
    fun gibberLink_sessionStateMachineHandlesHandshakeAckRetryTimeoutAndInterrupt() {
        val ctrl = GibberLinkSessionController()
        assertEquals(GibberLinkSessionPhase.OFF, ctrl.state.phase)

        // Mic mute blocks enabling
        val blocked = ctrl.enableListening(isMicMuted = true)
        assertEquals(GibberLinkSessionPhase.OFF, blocked.phase)
        assertFalse(blocked.enabled)

        // Passive peer AI detection while OFF
        val offerFrame = GibberLinkProtocol.decodeAnyFrame(
            GibberLinkProtocol.buildOfferHandshake("peer-seed", "fr", seq = 2)
        )!!
        val detected = ctrl.onPeerFrameReceived(offerFrame, "local-seed", "ACOUSTIC_BFSK", nowMs = 1_000L)
        assertEquals(GibberLinkSessionPhase.PEER_AI_DETECTED, detected.state.phase)
        assertFalse(detected.shouldTransmitReply)

        // Enable -> send OFFER -> retry bounded -> BATTERY_PRIVACY suppresses retry -> ACCEPT locks mode
        ctrl.enableListening(SupportedLanguage.AUTO, SupportedLanguage.ES, PowerPrivacyMode.BALANCED, isMicMuted = false)
        assertEquals(GibberLinkSessionPhase.LISTENING_FOR_AI, ctrl.state.phase)
        val outOffer = GibberLinkProtocol.buildOfferHandshake("local-seed", "en", seq = 9)
        val outCompact = GibberLinkProtocol.buildCompactOfferHandshake("local-seed", "en", "es", seq = 9)
        ctrl.recordOfferSent(9, outOffer, outCompact, nowMs = 2_000L)

        // Battery & Privacy mode skips auto retry
        val quietTick = ctrl.checkTimeoutAndRetries(nowMs = 20_000L, powerMode = PowerPrivacyMode.BATTERY_PRIVACY)
        assertNull(quietTick.retryMeshFrame)

        // Balanced mode triggers retry #1
        val retry1 = ctrl.checkTimeoutAndRetries(nowMs = 10_000L, powerMode = PowerPrivacyMode.BALANCED)
        assertNotNull(retry1.retryMeshFrame)
        assertEquals(1, retry1.state.retryCount)

        // ACCEPT switches to GIBBERLINK_MODE and clears pending retry
        val acceptFrame = GibberLinkProtocol.decodeAnyFrame(
            GibberLinkProtocol.buildAcceptHandshake("peer-seed", "es", seq = 9)
        )!!
        val accepted = ctrl.onPeerFrameReceived(acceptFrame, "local-seed", "LAN_UDP", nowMs = 11_000L)
        assertEquals(GibberLinkSessionPhase.GIBBERLINK_MODE, accepted.state.phase)
        assertNull(accepted.state.pendingAckSeq)
        assertTrue(accepted.shouldTransmitReply)

        // Human hard-stop immediately returns to OFF and produces a privacy-safe BYE frame
        val (stopped, bye) = ctrl.hardStopToVoiceText("local-seed", nowMs = 12_000L)
        assertEquals(GibberLinkSessionPhase.OFF, stopped.phase)
        assertFalse(stopped.enabled)
        assertNotNull(bye)
        assertTrue(GibberLinkProtocol.isSafeForMeshBroadcast(bye!!))
        assertEquals(GibberLinkProtocol.Mode.BYE, GibberLinkProtocol.decodeAnyFrame(bye)?.mode)

        // Peer timeout returns cleanly to fallback text when disabled
        ctrl.onPeerFrameReceived(acceptFrame, "local-seed", "DONGLE_LAN", nowMs = 20_000L)
        val timedOut = ctrl.checkTimeoutAndRetries(nowMs = 20_000L + GibberLinkProtocol.PEER_TIMEOUT_MS + 1_000L)
        assertTrue(timedOut.peerTimedOut)
        assertEquals("", timedOut.state.activePeerAnonId)
    }

    @Test
    fun universalTranslator_detectsTranslatesAndFallsBackGracefullyOffline() {
        assertEquals(SupportedLanguage.ES, UniversalTranslatorEngine.detectLanguage("Hola"))
        assertEquals(SupportedLanguage.AR, UniversalTranslatorEngine.detectLanguage("مرحبا"))
        assertEquals(SupportedLanguage.JA, UniversalTranslatorEngine.detectLanguage("こんにちは"))
        assertEquals(SupportedLanguage.ZH, UniversalTranslatorEngine.detectLanguage("你好"))
        assertEquals(SupportedLanguage.HI, UniversalTranslatorEngine.detectLanguage("नमस्ते"))
        assertEquals(SupportedLanguage.RU, UniversalTranslatorEngine.detectLanguage("Привет"))

        // Without passphrase: mesh broadcast is LOCKED (no plaintext broadcast frame!)
        val toEsNoKey = UniversalTranslatorEngine.translateOffline("free wifi", SupportedLanguage.AUTO, SupportedLanguage.ES, "seed")
        assertTrue(toEsNoKey.matchedOffline)
        assertFalse(toEsNoKey.offlineUnavailable)
        assertEquals("Wi-Fi gratis", toEsNoKey.translatedText)
        assertFalse(toEsNoKey.meshBroadcastAllowed)
        assertEquals("", toEsNoKey.gibberLinkFrame)
        assertTrue(toEsNoKey.compactAcousticFrame.toByteArray(Charsets.UTF_8).size <= AcousticModemEngine.MAX_PAYLOAD_BYTES)

        // With passphrase: encrypted GL1 mesh frame is produced and safe for broadcast
        val toEsEnc = UniversalTranslatorEngine.translateOffline("free wifi", SupportedLanguage.AUTO, SupportedLanguage.ES, "seed", passphrase = "secret")
        assertTrue(toEsEnc.meshBroadcastAllowed)
        assertFalse(toEsEnc.gibberLinkFrame.contains("Wi-Fi gratis"))
        assertTrue(GibberLinkProtocol.isSafeForMeshBroadcast(toEsEnc.gibberLinkFrame))

        // Unknown sentence falls back cleanly with original text preserved & explicit offline note
        val fallback = UniversalTranslatorEngine.translateOffline("custom sentence", SupportedLanguage.EN, SupportedLanguage.FR, "seed")
        assertFalse(fallback.matchedOffline)
        assertTrue(fallback.offlineUnavailable)
        assertEquals("custom sentence", fallback.translatedText)
        assertTrue(fallback.method.lowercase().contains("unavailable offline"))
        assertTrue(fallback.fallbackNote.lowercase().contains("unavailable offline"))
        assertTrue(
            UniversalTranslatorEngine.buildLocalGgufTranslationPrompt("custom sentence", SupportedLanguage.EN, SupportedLanguage.FR)
                .contains("French")
        )
    }

    @Test
    fun openAiFederation_validatesUrlsAndPersistsCleanly() {
        assertEquals("http://127.0.0.1:8080", OpenAiFederationStore.normalizeAndValidateBaseUrl("http://127.0.0.1:8080/"))
        assertEquals("https://example.org", OpenAiFederationStore.normalizeAndValidateBaseUrl("https://example.org"))
        assertNull(OpenAiFederationStore.normalizeAndValidateBaseUrl("file:///etc/passwd"))
        assertNull(OpenAiFederationStore.normalizeAndValidateBaseUrl("javascript:alert(1)"))
        assertNull(OpenAiFederationStore.normalizeAndValidateBaseUrl("   "))

        val tmp = File.createTempFile("open_ai_fed_test", ".txt")
        try {
            val nodes = listOf(
                OpenAiFederationNode(
                    id = "n1",
                    label = "Meta Llama Local",
                    modelFamily = "Llama",
                    protocol = OpenAiNodeProtocol.OLLAMA,
                    baseUrl = "http://127.0.0.1:11434",
                    modelId = "llama3"
                ),
                OpenAiFederationNode(
                    id = "n2",
                    label = "Translator | Local",
                    modelFamily = "LibreTranslate",
                    protocol = OpenAiNodeProtocol.LIBRE_TRANSLATE,
                    baseUrl = "http://127.0.0.1:5000",
                    supportsGibberLink = false
                )
            )
            OpenAiFederationStore.saveToFile(tmp, nodes)
            val loaded = OpenAiFederationStore.loadFromFile(tmp)
            assertEquals(2, loaded.size)
            assertEquals("Meta Llama Local", loaded[0].label)
            assertEquals("Translator | Local", loaded[1].label)
            assertEquals(OpenAiNodeStatus.STANDBY, loaded[0].status)
            assertFalse(loaded[1].supportsGibberLink)
        } finally {
            tmp.delete()
        }
    }
}
