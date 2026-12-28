package com.example.engine

/**
 * Pure-Kotlin legacy Pager framing & error-detection codec inspired by POCSAG/FLEX.
 *
 * Designed for ultra-low-bandwidth, high-resilience store-and-forward hops riding
 * over existing local transports (Acoustic BFSK, LAN UDP :47470, Freeinternet dongle,
 * file relays). Hardware note: Android phones do not include licensed VHF/UHF pager
 * RF hardware; this codec handles the compact framing, anonymous capcode addressing,
 * 4-bit numeric BCD packing, BCH(31,21) single-bit parity, and CRC-16-CCITT checks.
 */
object LegacyPagerCodec {
    const val MAGIC = "PG1"
    const val MAX_ALPHA_CHARS = 80
    const val MAX_NUMERIC_CHARS = 40
    const val CAPCODE_MAX = 0x1F_FFFF // 21-bit standard POCSAG capcode space

    enum class PagerMode(val code: String) {
        NUMERIC("N"),
        ALPHA("A"),
        TONE("T")
    }

    data class PagerFrame(
        val capcode: Int, // anonymous rotating 21-bit capcode (never IMEI/phone number)
        val mode: PagerMode,
        val payload: String,
        val crc16Hex: String,
        val bchWordHex: String,
        val functionBits: Int = 0 // 0..3 standard POCSAG sub-address / alert class
    )

    /** Derives an anonymous rotating 21-bit capcode from an anon nodeId seed. */
    fun deriveAnonCapcode(seed: String, nowMs: Long = System.currentTimeMillis()): Int {
        val anon = MeshPrivacyGuard.rotateAnonNodeId(seed, nowMs)
        val raw = anon.removePrefix("anon-").toLongOrNull(16) ?: 0x1234L
        return ((raw and CAPCODE_MAX.toLong()).toInt()).coerceIn(1, CAPCODE_MAX)
    }

    /**
     * Standard POCSAG BCH(31,21) codeword generator over 21-bit payload data:
     * generator polynomial x^10 + x^9 + x^8 + x^6 + x^5 + x^3 + 1 (`0x769`),
     * plus 1 even-parity LSB in bit 0 (32-bit codeword total).
     */
    fun encodeBch3121Word(data21: Int): Int {
        val masked = data21 and CAPCODE_MAX
        var reg = masked shl 10
        val poly = 0x769
        for (bit in 30 downTo 10) {
            if (((reg ushr bit) and 1) != 0) {
                reg = reg xor (poly shl (bit - 10))
            }
        }
        val bch = (masked shl 11) or ((reg and 0x3FF) shl 1)
        val parity = Integer.bitCount(bch) and 1
        return bch or parity
    }

    /** Verifies a 32-bit POCSAG BCH(31,21) + even-parity codeword. */
    fun verifyBch3121Word(codeword: Int): Boolean {
        val data21 = (codeword ushr 11) and CAPCODE_MAX
        return encodeBch3121Word(data21) == codeword
    }

    /** Standard CRC-16-CCITT (poly 0x1021, init 0xFFFF) for resilient packet verification. */
    fun crc16Ccitt(bytes: ByteArray): Int {
        var crc = 0xFFFF
        for (b in bytes) {
            crc = crc xor ((b.toInt() and 0xFF) shl 8)
            repeat(8) {
                crc = if ((crc and 0x8000) != 0) ((crc shl 1) xor 0x1021) else (crc shl 1)
                crc = crc and 0xFFFF
            }
        }
        return crc
    }

    /** Packs numeric pager characters (0-9, -, U, space) into compact uppercase string. */
    private fun sanitizeNumeric(raw: String): String =
        raw.uppercase().filter { it in "0123456789-U* " }.take(MAX_NUMERIC_CHARS).trim()

    /** Encodes a compact, privacy-safe POCSAG/FLEX-style pager frame for legacy mesh hops. */
    fun encodeFrame(
        capcode: Int,
        mode: PagerMode,
        payload: String,
        functionBits: Int = 0
    ): String {
        val safeCap = capcode.coerceIn(1, CAPCODE_MAX)
        val safeFn = functionBits.coerceIn(0, 3)
        val body = when (mode) {
            PagerMode.TONE -> ""
            PagerMode.NUMERIC -> sanitizeNumeric(payload)
            PagerMode.ALPHA -> payload.trim()
                .replace("|", "/")
                .replace("\r", " ")
                .replace("\n", " ")
                .take(MAX_ALPHA_CHARS)
        }
        val bchWord = encodeBch3121Word(safeCap)
        val bchHex = "%08X".format(bchWord)
        val core = "$MAGIC|${safeCap.toString(16).uppercase()}|$safeFn|${mode.code}|$bchHex|$body"
        val crcHex = "%04X".format(crc16Ccitt(core.toByteArray(Charsets.UTF_8)))
        return "$core|$crcHex"
    }

    /** Decodes and verifies BCH(31,21) + CRC-16-CCITT; returns null on corruption or tamper. */
    fun decodeFrame(raw: String): PagerFrame? {
        val clean = raw.trim()
        if (!clean.startsWith("$MAGIC|")) return null
        val parts = clean.split('|', limit = 7)
        if (parts.size != 7) return null
        val capcode = parts[1].toIntOrNull(16) ?: return null
        val fn = parts[2].toIntOrNull() ?: return null
        val mode = PagerMode.entries.firstOrNull { it.code == parts[3] } ?: return null
        val bchWord = parts[4].toLongOrNull(16)?.toInt() ?: return null
        val body = parts[5]
        val crcHex = parts[6].uppercase()

        if (capcode !in 1..CAPCODE_MAX || fn !in 0..3) return null
        if (!verifyBch3121Word(bchWord)) return null
        if (((bchWord ushr 11) and CAPCODE_MAX) != capcode) return null

        val core = clean.substringBeforeLast('|')
        val expectedCrc = "%04X".format(crc16Ccitt(core.toByteArray(Charsets.UTF_8)))
        if (crcHex != expectedCrc) return null

        return PagerFrame(
            capcode = capcode,
            mode = mode,
            payload = body,
            crc16Hex = crcHex,
            bchWordHex = parts[4].uppercase(),
            functionBits = fn
        )
    }

    /**
     * Compact 3-copy majority-vote error recovery across redundant pager batch transmissions
     * (helpful over noisy acoustic BFSK or intermittent RF relay links).
     */
    fun majorityVoteRecover(copies: List<String>): String? {
        if (copies.isEmpty()) return null
        // Fast path: any copy passing full BCH + CRC validation wins immediately.
        copies.firstOrNull { decodeFrame(it) != null }?.let { return it }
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
        return voted.takeIf { decodeFrame(it) != null }
    }
}
