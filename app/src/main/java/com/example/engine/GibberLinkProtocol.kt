package com.example.engine

/**
 * Pure-Kotlin GibberLink-style AI-to-AI acoustic & mesh protocol codec + session controller.
 *
 * Two compatible wire formats:
 *  1. Full Mesh Frame (`GL1`, for UDP :47470, optional Freeinternet dongle LAN, store-forward):
 *       `GL1|<mode>|<anonNodeId>|<langPair>|<payload>|<crc16Hex>`
 *  2. Compact Acoustic Frame (`GLC`, guaranteed <= 48 UTF-8 bytes for `AcousticModemEngine`):
 *       `GLC|<c>|<ss>|<id6>|<lang>|<body?>|<crc16Hex>`
 *
 * Error detection & correction reuse [LegacyPagerCodec]:
 *  - CRC-16-CCITT (`crc16Ccitt`) on every frame
 *  - BCH(31,21) checkword helper (`encodeSeqHeaderBch` / `verifySeqHeaderBch`)
 *  - 3-copy majority-vote recovery (`recoverCompactFrame`)
 *
 * Privacy hard rules:
 *  - Handshakes (`OFFER`, `ACCEPT`, `CAPABILITY`, `ACK`, `BYE`) carry ONLY anonymous
 *    rotating IDs, broadcast name `Freewifi`, link chain, coarse capabilities, and
 *    supported translator language codes — NEVER personal info.
 *  - Private payloads (`TRANSLATE`, `DATA`) are encrypted with AES-256-GCM (`ENC1:...`)
 *    whenever a passphrase is provided. `isSafeForMeshBroadcast` blocks unencrypted
 *    `TRANSLATE` / `DATA` frames from leaving the device over broadcast transports.
 */
enum class GibberLinkSessionPhase(val label: String) {
    OFF("Off"),
    LISTENING_FOR_AI("Listening for peer AI"),
    PEER_AI_DETECTED("Peer AI detected"),
    GIBBERLINK_MODE("Gibberlink mode"),
    TRANSLATING("Translating"),
    FALLBACK_TEXT("Fallback text")
}

data class GibberLinkSessionState(
    val phase: GibberLinkSessionPhase = GibberLinkSessionPhase.OFF,
    val enabled: Boolean = false,
    val activePeerAnonId: String = "",
    val activePeerLangs: String = "",
    val activeTransport: String = "",
    val sourceLang: SupportedLanguage = SupportedLanguage.AUTO,
    val targetLang: SupportedLanguage = SupportedLanguage.ES,
    val pendingAckSeq: Int? = null,
    val retryCount: Int = 0,
    val maxRetries: Int = GibberLinkProtocol.MAX_RETRIES,
    val lastPeerSeenMs: Long = 0L,
    val acksReceived: Int = 0,
    val framesRecovered: Int = 0,
    val humanInterruptCount: Int = 0,
    val lastFrame: String = "",
    val statusNote: String = "Off — normal voice/text active. Enable to listen for a peer AI.",
    val lastReceivedOriginal: String = "",
    val lastReceivedTranslation: String = ""
)

object GibberLinkProtocol {
    const val MAGIC = "GL1"
    const val COMPACT_MAGIC = "GLC"
    const val MAX_ACOUSTIC_BYTES = 48
    const val MAX_RETRIES = 2
    const val PEER_TIMEOUT_MS = 45_000L
    const val RETRY_INTERVAL_MS = 6_000L
    const val SUPPORTED_LANG_CODES = "en,es,fr,de,pt,it,ar,hi,zh,ja,ru,sw"

    enum class Mode(val code: String, val compactCode: String, val isControlOnly: Boolean) {
        OFFER("OFFER", "O", true),
        ACCEPT("ACCEPT", "A", true),
        ACK("ACK", "K", true),
        BYE("BYE", "B", true),
        CAPABILITY("CAP", "C", true),
        TRANSLATE("TR", "T", false),
        DATA("DATA", "D", false)
    }

    data class Frame(
        val mode: Mode,
        val anonNodeId: String,
        val langPair: String,
        val payload: String,
        val crc16Hex: String,
        val encrypted: Boolean,
        val seq: Int = 0,
        val isCompact: Boolean = false
    ) {
        val isAiHandshake: Boolean
            get() = mode == Mode.OFFER || mode == Mode.ACCEPT || mode == Mode.CAPABILITY
    }

    /** Reuses POCSAG BCH(31,21) parity coding for a compact 21-bit (seq + mode + flags) header checkword. */
    fun encodeSeqHeaderBch(seq: Int, mode: Mode, aiCapable: Boolean = true): Int {
        val flags = if (aiCapable) 1 else 0
        val data21 = ((seq and 0xFF) shl 13) or ((mode.ordinal and 0x0F) shl 9) or (flags shl 8)
        return LegacyPagerCodec.encodeBch3121Word(data21)
    }

    fun verifySeqHeaderBch(codeword: Int): Boolean = LegacyPagerCodec.verifyBch3121Word(codeword)

    fun extractSeqFromBch(codeword: Int): Int? {
        if (!verifySeqHeaderBch(codeword)) return null
        val data21 = (codeword ushr 11) and LegacyPagerCodec.CAPCODE_MAX
        return (data21 ushr 13) and 0xFF
    }

    fun encodeFrame(
        mode: Mode,
        nodeIdSeed: String,
        langPair: String = "en>en",
        payload: String = "",
        passphrase: String = "",
        seq: Int = 0,
        nowMs: Long = System.currentTimeMillis()
    ): String {
        val anonId = toAnonId(nodeIdSeed, nowMs)
        val cleanLang = sanitize(langPair.ifBlank { "en>en" }, 12)
        val cleanSeq = seq and 0xFF
        val rawBody = if (mode.isControlOnly && mode != Mode.ACK && mode != Mode.BYE) {
            payload.ifBlank { buildCapabilityPayload(cleanSeq) }
        } else if (mode == Mode.ACK || mode == Mode.BYE) {
            payload.ifBlank { "s=$cleanSeq" }
        } else {
            payload
        }
        val bodySanitized = sanitize(rawBody, 180)
        val wireBody = if (!mode.isControlOnly && passphrase.isNotBlank()) {
            MeshPrivacyGuard.encryptPayload(bodySanitized, passphrase) ?: ""
        } else {
            bodySanitized
        }
        val core = "$MAGIC|${mode.code}|$anonId|$cleanLang|$wireBody"
        val crcHex = "%04X".format(LegacyPagerCodec.crc16Ccitt(core.toByteArray(Charsets.UTF_8)))
        return "$core|$crcHex"
    }

    /**
     * Encodes a compact acoustic frame guaranteed to fit inside [MAX_ACOUSTIC_BYTES] (48 bytes)
     * so `AcousticModemEngine` never truncates the CRC-16 trailer.
     */
    fun encodeCompactAcousticFrame(
        mode: Mode,
        nodeIdSeed: String,
        langPair: String = "en>es",
        payload: String = "",
        seq: Int = 0,
        nowMs: Long = System.currentTimeMillis()
    ): String {
        val anonId = toAnonId(nodeIdSeed, nowMs)
        val id6 = anonId.removePrefix("anon-").take(6).padEnd(6, '0')
        val seqHex = "%02X".format(seq and 0xFF)
        val cleanLang = sanitize(langPair.ifBlank { "en>*" }, 5)
        val headerPrefix = "$COMPACT_MAGIC|${mode.compactCode}|$seqHex|$id6|$cleanLang|"
        // Overhead = headerPrefix + "|" + 4 hex CRC chars
        val maxBodyBytes = (MAX_ACOUSTIC_BYTES - headerPrefix.toByteArray(Charsets.UTF_8).size - 5).coerceAtLeast(0)
        val safeBody = trimToUtf8Bytes(sanitize(payload, maxBodyBytes), maxBodyBytes)
        val core = "$headerPrefix$safeBody"
        val crcHex = "%04X".format(LegacyPagerCodec.crc16Ccitt(core.toByteArray(Charsets.UTF_8)))
        return "$core|$crcHex"
    }

    fun decodeAnyFrame(raw: String, passphrase: String = ""): Frame? {
        val clean = raw.trim()
        return when {
            clean.startsWith("$COMPACT_MAGIC|") -> decodeCompactAcousticFrame(clean, passphrase)
            clean.startsWith("$MAGIC|") -> decodeFrame(clean, passphrase)
            else -> null
        }
    }

    fun decodeCompactAcousticFrame(raw: String, passphrase: String = ""): Frame? {
        val clean = raw.trim()
        if (!clean.startsWith("$COMPACT_MAGIC|")) return null
        val parts = clean.split('|', limit = 7)
        if (parts.size != 7) return null
        val mode = Mode.entries.firstOrNull { it.compactCode == parts[1] } ?: return null
        val seq = parts[2].toIntOrNull(16) ?: return null
        val id6 = parts[3].trim()
        val langPair = parts[4].trim()
        val wireBody = parts[5]
        val crcHex = parts[6].uppercase()
        if (id6.isBlank() || langPair.isBlank()) return null

        val core = clean.substringBeforeLast('|')
        val expectedCrc = "%04X".format(LegacyPagerCodec.crc16Ccitt(core.toByteArray(Charsets.UTF_8)))
        if (crcHex != expectedCrc) return null

        val isEnc = MeshPrivacyGuard.isEncryptedEnvelope(wireBody)
        val decodedBody = if (isEnc && passphrase.isNotBlank()) {
            MeshPrivacyGuard.decryptPayload(wireBody, passphrase) ?: return null
        } else {
            wireBody
        }

        return Frame(
            mode = mode,
            anonNodeId = "anon-$id6",
            langPair = langPair,
            payload = decodedBody,
            crc16Hex = crcHex,
            encrypted = isEnc,
            seq = seq,
            isCompact = true
        )
    }

    fun decodeFrame(raw: String, passphrase: String = ""): Frame? {
        val clean = raw.trim()
        if (!clean.startsWith("$MAGIC|")) return null
        val parts = clean.split('|', limit = 6)
        if (parts.size != 6) return null
        val mode = Mode.entries.firstOrNull { it.code == parts[1] } ?: return null
        val anonId = parts[2].trim()
        val langPair = parts[3].trim()
        val wireBody = parts[4]
        val crcHex = parts[5].uppercase()
        if (anonId.isBlank() || langPair.isBlank()) return null

        val core = clean.substringBeforeLast('|')
        val expectedCrc = "%04X".format(LegacyPagerCodec.crc16Ccitt(core.toByteArray(Charsets.UTF_8)))
        if (crcHex != expectedCrc) return null

        val isEnc = MeshPrivacyGuard.isEncryptedEnvelope(wireBody)
        val decodedBody = if (isEnc) {
            if (passphrase.isBlank()) wireBody
            else MeshPrivacyGuard.decryptPayload(wireBody, passphrase) ?: return null
        } else {
            wireBody
        }
        val parsedSeq = parseSeqTag(decodedBody)

        return Frame(
            mode = mode,
            anonNodeId = anonId,
            langPair = langPair,
            payload = decodedBody,
            crc16Hex = crcHex,
            encrypted = isEnc,
            seq = parsedSeq,
            isCompact = false
        )
    }

    /**
     * 3-copy majority-vote error recovery across redundant noisy acoustic/relay transmissions,
     * reusing the exact voting pattern from [LegacyPagerCodec].
     */
    fun recoverFrameFromCopies(copies: List<String>, passphrase: String = ""): Frame? {
        if (copies.isEmpty()) return null
        copies.forEach { c ->
            decodeAnyFrame(c, passphrase)?.let { return it }
        }
        if (copies.size < 3) return null
        val minLen = copies.minOf { it.length }
        if (minLen == 0) return null
        val voted = buildString(minLen) {
            for (i in 0 until minLen) {
                val freq = HashMap<Char, Int>()
                copies.forEach { c -> freq[c[i]] = (freq[c[i]] ?: 0) + 1 }
                append(freq.maxByOrNull { it.value }!!.key)
            }
        }
        return decodeAnyFrame(voted, passphrase)
    }

    /**
     * Privacy gate for broadcast mesh transports (UDP :47470, dongle LAN, store-forward):
     * - Control frames (`OFFER`, `ACCEPT`, `CAP`, `ACK`, `BYE`) are allowed ONLY if they
     *   pass [MeshPrivacyGuard.findPersonalInfoViolations].
     * - Payload frames (`TRANSLATE`, `DATA`) are allowed ONLY when encrypted (`ENC1:...`).
     */
    fun isSafeForMeshBroadcast(rawFrame: String): Boolean {
        val frame = decodeAnyFrame(rawFrame) ?: return false
        if (MeshPrivacyGuard.findPersonalInfoViolations(rawFrame).isNotEmpty()) return false
        return if (frame.mode.isControlOnly) {
            true
        } else {
            frame.encrypted
        }
    }

    fun buildCapabilityPayload(seq: Int = 0): String =
        "s=$seq;ai=1;gl=1;fw=${MeshPrivacyGuard.BROADCAST_NAME};langs=$SUPPORTED_LANG_CODES;${MeshPrivacyGuard.CapabilityMetadata(hasMic = true).toCompactTag()}"

    fun buildOfferHandshake(
        nodeIdSeed: String,
        preferredLang: String = "en",
        seq: Int = 1,
        nowMs: Long = System.currentTimeMillis()
    ): String = encodeFrame(
        mode = Mode.OFFER,
        nodeIdSeed = nodeIdSeed,
        langPair = "$preferredLang>any",
        payload = "gibberlink=bfsk;${buildCapabilityPayload(seq)}",
        seq = seq,
        nowMs = nowMs
    )

    fun buildCompactOfferHandshake(
        nodeIdSeed: String,
        preferredLang: String = "en",
        targetLang: String = "*",
        seq: Int = 1,
        nowMs: Long = System.currentTimeMillis()
    ): String = encodeCompactAcousticFrame(
        mode = Mode.OFFER,
        nodeIdSeed = nodeIdSeed,
        langPair = "${preferredLang.take(2)}>${targetLang.take(2)}",
        payload = "ai1;fw;g1",
        seq = seq,
        nowMs = nowMs
    )

    fun buildAcceptHandshake(
        nodeIdSeed: String,
        preferredLang: String = "en",
        seq: Int = 1,
        nowMs: Long = System.currentTimeMillis()
    ): String = encodeFrame(
        mode = Mode.ACCEPT,
        nodeIdSeed = nodeIdSeed,
        langPair = "$preferredLang>$preferredLang",
        payload = "gibberlink=bfsk_ack;s=$seq;ai=1;gl=1;chain=${MeshPrivacyGuard.LINK_CHAIN_WIRE};langs=$SUPPORTED_LANG_CODES",
        seq = seq,
        nowMs = nowMs
    )

    fun buildCompactAcceptHandshake(
        nodeIdSeed: String,
        preferredLang: String = "en",
        seq: Int = 1,
        nowMs: Long = System.currentTimeMillis()
    ): String = encodeCompactAcousticFrame(
        mode = Mode.ACCEPT,
        nodeIdSeed = nodeIdSeed,
        langPair = "${preferredLang.take(2)}>${preferredLang.take(2)}",
        payload = "ai1;ack",
        seq = seq,
        nowMs = nowMs
    )

    fun buildAckFrame(
        nodeIdSeed: String,
        seq: Int,
        langPair: String = "en>en",
        compact: Boolean = false,
        nowMs: Long = System.currentTimeMillis()
    ): String = if (compact) {
        encodeCompactAcousticFrame(Mode.ACK, nodeIdSeed, langPair, "", seq = seq, nowMs = nowMs)
    } else {
        encodeFrame(Mode.ACK, nodeIdSeed, langPair, "s=$seq;ok=1", seq = seq, nowMs = nowMs)
    }

    fun buildByeFrame(
        nodeIdSeed: String,
        seq: Int = 0,
        langPair: String = "en>en",
        compact: Boolean = false,
        nowMs: Long = System.currentTimeMillis()
    ): String = if (compact) {
        encodeCompactAcousticFrame(Mode.BYE, nodeIdSeed, langPair, "voice", seq = seq, nowMs = nowMs)
    } else {
        encodeFrame(Mode.BYE, nodeIdSeed, langPair, "s=$seq;mode=voice", seq = seq, nowMs = nowMs)
    }

    fun isAiPeerHandshake(frame: Frame): Boolean {
        if (!frame.isAiHandshake) return false
        if (frame.isCompact) {
            return frame.payload.contains("ai1") || frame.payload.contains("g1") || frame.payload.contains("ack")
        }
        return frame.payload.contains("ai=1") ||
            frame.payload.contains("gibberlink=") ||
            frame.payload.contains("gl=1")
    }

    fun extractSupportedLanguages(frame: Frame): String {
        val m = Regex("langs=([a-z,]+)").find(frame.payload)
        return m?.groupValues?.get(1) ?: if (frame.langPair.contains('>')) frame.langPair else ""
    }

    private fun toAnonId(seed: String, nowMs: Long): String =
        if (seed.startsWith("anon-")) seed else MeshPrivacyGuard.rotateAnonNodeId(seed, nowMs)

    private fun parseSeqTag(payload: String): Int {
        val m = Regex("(?:^|;)s=(\\d+)").find(payload)
        return (m?.groupValues?.get(1)?.toIntOrNull() ?: 0) and 0xFF
    }

    private fun trimToUtf8Bytes(raw: String, maxBytes: Int): String {
        if (maxBytes <= 0) return ""
        val sb = StringBuilder()
        var used = 0
        for (ch in raw) {
            val bytes = ch.toString().toByteArray(Charsets.UTF_8).size
            if (used + bytes > maxBytes) break
            sb.append(ch)
            used += bytes
        }
        return sb.toString()
    }

    private fun sanitize(raw: String, maxLen: Int): String = raw
        .trim()
        .replace("|", "/")
        .replace("\r", " ")
        .replace("\n", " ")
        .take(maxLen)
}

/**
 * Pure-Kotlin state machine driving GibberLink peer-AI handshake, ACKs, bounded retry,
 * peer timeout fallback, and human interrupt back to normal voice/text.
 */
class GibberLinkSessionController {
    var state: GibberLinkSessionState = GibberLinkSessionState()
        private set

    private var seqCounter: Int = 1
    private var lastTxMs: Long = 0L
    private var pendingMeshFrame: String = ""
    private var pendingCompactFrame: String = ""

    fun nextSeq(): Int {
        val out = seqCounter and 0xFF
        seqCounter = (seqCounter + 1) and 0xFF
        if (seqCounter == 0) seqCounter = 1
        return out
    }

    fun enableListening(
        sourceLang: SupportedLanguage = state.sourceLang,
        targetLang: SupportedLanguage = state.targetLang,
        powerMode: PowerPrivacyMode = PowerPrivacyMode.BALANCED,
        isMicMuted: Boolean = false
    ): GibberLinkSessionState {
        if (isMicMuted) {
            state = state.copy(
                phase = GibberLinkSessionPhase.OFF,
                enabled = false,
                statusNote = "Mic is hard-muted — unmute mic first to enable GibberLink audio."
            )
            return state
        }
        val modeNote = if (powerMode == PowerPrivacyMode.BATTERY_PRIVACY) {
            "Listening (Battery & Privacy: quiet passive mode, no auto-retries)."
        } else {
            "Listening for peer AI handshake (GLC/GL1 · Freewifi · anonymous ID)."
        }
        state = state.copy(
            phase = GibberLinkSessionPhase.LISTENING_FOR_AI,
            enabled = true,
            sourceLang = sourceLang,
            targetLang = targetLang,
            pendingAckSeq = null,
            retryCount = 0,
            statusNote = modeNote
        )
        return state
    }

    fun updateLanguages(source: SupportedLanguage, target: SupportedLanguage): GibberLinkSessionState {
        state = state.copy(sourceLang = source, targetLang = target)
        return state
    }

    fun markTranslating(note: String = "Translating locally…"): GibberLinkSessionState {
        if (!state.enabled) {
            state = state.copy(phase = GibberLinkSessionPhase.TRANSLATING, statusNote = note)
        } else {
            state = state.copy(phase = GibberLinkSessionPhase.TRANSLATING, statusNote = note)
        }
        return state
    }

    fun finishTranslation(result: TranslationResult): GibberLinkSessionState {
        val nextPhase = when {
            result.offlineUnavailable -> GibberLinkSessionPhase.FALLBACK_TEXT
            state.activePeerAnonId.isNotBlank() && state.enabled -> GibberLinkSessionPhase.GIBBERLINK_MODE
            state.enabled -> GibberLinkSessionPhase.LISTENING_FOR_AI
            else -> GibberLinkSessionPhase.OFF
        }
        val note = when {
            result.offlineUnavailable ->
                "Fallback text — translation unavailable offline (original preserved, no cloud API)."
            nextPhase == GibberLinkSessionPhase.GIBBERLINK_MODE ->
                "Gibberlink mode active with ${state.activePeerAnonId} (${result.sourceLang.code}→${result.targetLang.code})."
            else ->
                "Translated via ${result.method} (${result.sourceLang.code}→${result.targetLang.code})."
        }
        state = state.copy(
            phase = nextPhase,
            statusNote = note,
            lastReceivedOriginal = result.originalText,
            lastReceivedTranslation = result.translatedText,
            lastFrame = result.gibberLinkFrame.ifBlank { result.compactAcousticFrame }
        )
        return state
    }

    /** Records an outbound OFFER handshake awaiting an ACCEPT/ACK reply. */
    fun recordOfferSent(
        seq: Int,
        meshFrame: String,
        compactFrame: String,
        nowMs: Long = System.currentTimeMillis()
    ): GibberLinkSessionState {
        lastTxMs = nowMs
        pendingMeshFrame = meshFrame
        pendingCompactFrame = compactFrame
        state = state.copy(
            pendingAckSeq = seq,
            retryCount = 0,
            lastFrame = compactFrame.ifBlank { meshFrame },
            statusNote = "Handshake OFFER #$seq sent — awaiting peer AI accept/ACK."
        )
        return state
    }

    data class IncomingReaction(
        val state: GibberLinkSessionState,
        val replyMeshFrame: String? = null,
        val replyCompactFrame: String? = null,
        val shouldTransmitReply: Boolean = false
    )

    fun onPeerFrameReceived(
        frame: GibberLinkProtocol.Frame,
        localNodeSeed: String,
        transport: String,
        nowMs: Long = System.currentTimeMillis(),
        isMicMuted: Boolean = false
    ): IncomingReaction {
        if (isMicMuted) {
            return IncomingReaction(state = state)
        }
        return when (frame.mode) {
            GibberLinkProtocol.Mode.OFFER -> {
                if (!GibberLinkProtocol.isAiPeerHandshake(frame)) {
                    return IncomingReaction(state = state)
                }
                val peerLangs = GibberLinkProtocol.extractSupportedLanguages(frame)
                val acceptMesh = GibberLinkProtocol.buildAcceptHandshake(localNodeSeed, state.targetLang.code, frame.seq, nowMs)
                val acceptCompact = GibberLinkProtocol.buildCompactAcceptHandshake(localNodeSeed, state.targetLang.code, frame.seq, nowMs)
                val nextPhase = if (state.enabled) {
                    GibberLinkSessionPhase.GIBBERLINK_MODE
                } else {
                    GibberLinkSessionPhase.PEER_AI_DETECTED
                }
                state = state.copy(
                    phase = nextPhase,
                    activePeerAnonId = frame.anonNodeId,
                    activePeerLangs = peerLangs,
                    activeTransport = transport,
                    lastPeerSeenMs = nowMs,
                    lastFrame = acceptCompact,
                    statusNote = if (nextPhase == GibberLinkSessionPhase.GIBBERLINK_MODE) {
                        "Peer AI ${frame.anonNodeId} accepted over $transport — Gibberlink mode active."
                    } else {
                        "Peer AI ${frame.anonNodeId} detected over $transport — enable GibberLink to switch."
                    }
                )
                IncomingReaction(
                    state = state,
                    replyMeshFrame = if (state.enabled) acceptMesh else null,
                    replyCompactFrame = if (state.enabled) acceptCompact else null,
                    shouldTransmitReply = state.enabled
                )
            }

            GibberLinkProtocol.Mode.ACCEPT -> {
                val peerLangs = GibberLinkProtocol.extractSupportedLanguages(frame)
                val ackMesh = GibberLinkProtocol.buildAckFrame(localNodeSeed, frame.seq, frame.langPair, compact = false, nowMs = nowMs)
                val ackCompact = GibberLinkProtocol.buildAckFrame(localNodeSeed, frame.seq, frame.langPair, compact = true, nowMs = nowMs)
                state = state.copy(
                    phase = GibberLinkSessionPhase.GIBBERLINK_MODE,
                    enabled = true,
                    activePeerAnonId = frame.anonNodeId,
                    activePeerLangs = peerLangs,
                    activeTransport = transport,
                    pendingAckSeq = null,
                    retryCount = 0,
                    lastPeerSeenMs = nowMs,
                    acksReceived = state.acksReceived + 1,
                    lastFrame = ackCompact,
                    statusNote = "Gibberlink mode locked with ${frame.anonNodeId} ($transport)."
                )
                pendingMeshFrame = ""
                pendingCompactFrame = ""
                IncomingReaction(state = state, replyMeshFrame = ackMesh, replyCompactFrame = ackCompact, shouldTransmitReply = true)
            }

            GibberLinkProtocol.Mode.CAPABILITY -> {
                if (!GibberLinkProtocol.isAiPeerHandshake(frame)) return IncomingReaction(state)
                state = state.copy(
                    phase = if (state.phase == GibberLinkSessionPhase.GIBBERLINK_MODE) {
                        GibberLinkSessionPhase.GIBBERLINK_MODE
                    } else {
                        GibberLinkSessionPhase.PEER_AI_DETECTED
                    },
                    activePeerAnonId = frame.anonNodeId,
                    activePeerLangs = GibberLinkProtocol.extractSupportedLanguages(frame),
                    activeTransport = transport,
                    lastPeerSeenMs = nowMs,
                    statusNote = "Peer AI capability beacon from ${frame.anonNodeId} ($transport)."
                )
                IncomingReaction(state = state)
            }

            GibberLinkProtocol.Mode.ACK -> {
                val matched = state.pendingAckSeq == null || state.pendingAckSeq == frame.seq
                state = state.copy(
                    pendingAckSeq = if (matched) null else state.pendingAckSeq,
                    retryCount = if (matched) 0 else state.retryCount,
                    lastPeerSeenMs = nowMs,
                    acksReceived = state.acksReceived + 1,
                    statusNote = "ACK #${frame.seq} received from ${frame.anonNodeId}."
                )
                if (matched) {
                    pendingMeshFrame = ""
                    pendingCompactFrame = ""
                }
                IncomingReaction(state = state)
            }

            GibberLinkProtocol.Mode.BYE -> {
                state = state.copy(
                    phase = GibberLinkSessionPhase.FALLBACK_TEXT,
                    activePeerAnonId = "",
                    activePeerLangs = "",
                    activeTransport = "",
                    pendingAckSeq = null,
                    retryCount = 0,
                    statusNote = "Peer ${frame.anonNodeId} returned to voice/text."
                )
                pendingMeshFrame = ""
                pendingCompactFrame = ""
                IncomingReaction(state = state)
            }

            GibberLinkProtocol.Mode.TRANSLATE, GibberLinkProtocol.Mode.DATA -> {
                val ackMesh = GibberLinkProtocol.buildAckFrame(localNodeSeed, frame.seq, frame.langPair, compact = false, nowMs = nowMs)
                val ackCompact = GibberLinkProtocol.buildAckFrame(localNodeSeed, frame.seq, frame.langPair, compact = true, nowMs = nowMs)
                val displayBody = if (frame.encrypted) "[Encrypted payload — key required]" else frame.payload
                state = state.copy(
                    phase = if (state.enabled) GibberLinkSessionPhase.GIBBERLINK_MODE else GibberLinkSessionPhase.FALLBACK_TEXT,
                    activePeerAnonId = frame.anonNodeId,
                    activeTransport = transport,
                    lastPeerSeenMs = nowMs,
                    lastReceivedTranslation = displayBody,
                    lastFrame = ackCompact,
                    statusNote = "RX ${frame.mode.code} (${frame.langPair}) from ${frame.anonNodeId} over $transport."
                )
                IncomingReaction(state = state, replyMeshFrame = ackMesh, replyCompactFrame = ackCompact, shouldTransmitReply = state.enabled)
            }
        }
    }

    /** Human interrupt: immediately stops GibberLink and returns to normal voice/text. */
    fun hardStopToVoiceText(
        localNodeSeed: String,
        nowMs: Long = System.currentTimeMillis()
    ): Pair<GibberLinkSessionState, String?> {
        val hadPeer = state.activePeerAnonId.isNotBlank() || state.phase == GibberLinkSessionPhase.GIBBERLINK_MODE
        val byeFrame = if (hadPeer) {
            GibberLinkProtocol.buildByeFrame(
                nodeIdSeed = localNodeSeed,
                seq = nextSeq(),
                langPair = "${state.sourceLang.code}>${state.targetLang.code}",
                compact = true,
                nowMs = nowMs
            )
        } else null
        pendingMeshFrame = ""
        pendingCompactFrame = ""
        state = state.copy(
            phase = GibberLinkSessionPhase.OFF,
            enabled = false,
            activePeerAnonId = "",
            activePeerLangs = "",
            activeTransport = "",
            pendingAckSeq = null,
            retryCount = 0,
            humanInterruptCount = state.humanInterruptCount + 1,
            lastFrame = byeFrame ?: state.lastFrame,
            statusNote = "Stopped — returned to normal voice/text."
        )
        return state to byeFrame
    }

    data class TickAction(
        val state: GibberLinkSessionState,
        val retryMeshFrame: String? = null,
        val retryCompactFrame: String? = null,
        val peerTimedOut: Boolean = false
    )

    /** Periodic check for peer drop/timeout and bounded retry (skipped in Battery & Privacy mode). */
    fun checkTimeoutAndRetries(
        nowMs: Long = System.currentTimeMillis(),
        powerMode: PowerPrivacyMode = PowerPrivacyMode.BALANCED
    ): TickAction {
        if (state.activePeerAnonId.isNotBlank() && state.lastPeerSeenMs > 0L &&
            (nowMs - state.lastPeerSeenMs) > GibberLinkProtocol.PEER_TIMEOUT_MS
        ) {
            pendingMeshFrame = ""
            pendingCompactFrame = ""
            state = state.copy(
                phase = if (state.enabled) GibberLinkSessionPhase.LISTENING_FOR_AI else GibberLinkSessionPhase.FALLBACK_TEXT,
                activePeerAnonId = "",
                activePeerLangs = "",
                activeTransport = "",
                pendingAckSeq = null,
                retryCount = 0,
                statusNote = "Peer timed out — switched back to voice/text."
            )
            return TickAction(state = state, peerTimedOut = true)
        }

        val pendingSeq = state.pendingAckSeq
        if (pendingSeq != null && powerMode != PowerPrivacyMode.BATTERY_PRIVACY &&
            (nowMs - lastTxMs) >= GibberLinkProtocol.RETRY_INTERVAL_MS
        ) {
            if (state.retryCount < state.maxRetries) {
                lastTxMs = nowMs
                val nextTry = state.retryCount + 1
                state = state.copy(
                    retryCount = nextTry,
                    statusNote = "Retrying handshake #$pendingSeq ($nextTry/${state.maxRetries})…"
                )
                return TickAction(
                    state = state,
                    retryMeshFrame = pendingMeshFrame.ifBlank { null },
                    retryCompactFrame = pendingCompactFrame.ifBlank { null }
                )
            } else {
                pendingMeshFrame = ""
                pendingCompactFrame = ""
                state = state.copy(
                    phase = GibberLinkSessionPhase.FALLBACK_TEXT,
                    pendingAckSeq = null,
                    retryCount = 0,
                    statusNote = "No peer AI ACK — staying in normal voice/text fallback."
                )
            }
        }
        return TickAction(state = state)
    }

    fun recordRecoveredFrame() {
        state = state.copy(framesRecovered = state.framesRecovered + 1)
    }
}
