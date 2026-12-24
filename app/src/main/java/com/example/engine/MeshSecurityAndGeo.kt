package com.example.engine

import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Privacy-preserving location quantization, SHA-256 content-addressing, and HMAC-SHA256
 * envelope authentication for offline neighbor mesh relays.
 * Zero third-party deps — pure JDK/Android stdlib.
 */
object MeshSecurityAndGeo {

    private const val GEOHASH_ALPHABET = "0123456789bcdefghjkmnpqrstuvwxyz"
    const val DEFAULT_GEOHASH_PRECISION = 4 // ~39km x 19km coarse cell — never leaks exact GPS

    /** Computes lowercase hex SHA-256 digest of UTF-8 text (truncated optionally to hexLen). */
    fun sha256Hex(input: String, hexLen: Int = 64): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        val sb = StringBuilder(digest.size * 2)
        for (b in digest) {
            sb.append(Character.forDigit((b.toInt() ushr 4) and 0x0F, 16))
            sb.append(Character.forDigit(b.toInt() and 0x0F, 16))
        }
        return if (hexLen in 1 until sb.length) sb.substring(0, hexLen) else sb.toString()
    }

    /**
     * Computes HMAC-SHA256 hex tag for a canonical envelope string using a shared mesh passphrase.
     * Returns empty string when passphrase is blank (unsigned open neighbor mode).
     */
    fun computeHmacHex(canonical: String, passphrase: String): String {
        if (passphrase.isBlank()) return ""
        val key = SecretKeySpec(passphrase.trim().toByteArray(Charsets.UTF_8), "HmacSHA256")
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(key)
        val raw = mac.doFinal(canonical.toByteArray(Charsets.UTF_8))
        val sb = StringBuilder(raw.size * 2)
        for (b in raw) {
            sb.append(Character.forDigit((b.toInt() ushr 4) and 0x0F, 16))
            sb.append(Character.forDigit(b.toInt() and 0x0F, 16))
        }
        return sb.toString()
    }

    /** Constant-time verification of HMAC-SHA256 tag to prevent timing side-channels. */
    fun verifyHmacHex(canonical: String, passphrase: String, providedMac: String): Boolean {
        if (passphrase.isBlank()) return true // open unsigned mode when user sets no shared key
        if (providedMac.isBlank()) return false
        val expected = computeHmacHex(canonical, passphrase)
        return MessageDigest.isEqual(
            expected.lowercase().toByteArray(Charsets.UTF_8),
            providedMac.lowercase().toByteArray(Charsets.UTF_8)
        )
    }

    /**
     * Quantizes GPS lat/lon to a coarse base32 geohash cell so nodes can "light up" on a neighbor
     * globe without ever transmitting exact home coordinates or PII.
     * Default precision 4 ≈ ~39km × 19km cell.
     */
    fun quantizeGeohash(
        latitude: Double,
        longitude: Double,
        precision: Int = DEFAULT_GEOHASH_PRECISION
    ): String {
        val safePrec = precision.coerceIn(1, 6) // hard cap at 6 (~1.2km) for privacy
        var minLat = -90.0
        var maxLat = 90.0
        var minLon = -180.0
        var maxLon = 180.0
        var isEven = true
        var bit = 0
        var ch = 0
        val out = StringBuilder(safePrec)

        val lat = latitude.coerceIn(-90.0, 90.0)
        val lon = longitude.coerceIn(-180.0, 180.0)

        while (out.length < safePrec) {
            if (isEven) {
                val mid = (minLon + maxLon) / 2.0
                if (lon >= mid) {
                    ch = ch or (1 shl (4 - bit))
                    minLon = mid
                } else {
                    maxLon = mid
                }
            } else {
                val mid = (minLat + maxLat) / 2.0
                if (lat >= mid) {
                    ch = ch or (1 shl (4 - bit))
                    minLat = mid
                } else {
                    maxLat = mid
                }
            }
            isEven = !isEven
            if (bit < 4) {
                bit++
            } else {
                out.append(GEOHASH_ALPHABET[ch])
                bit = 0
                ch = 0
            }
        }
        return out.toString()
    }

    /** Decodes a coarse geohash back to the CENTER of its privacy cell (never original coords). */
    fun decodeGeohashCenter(geohash: String): Pair<Double, Double>? {
        val clean = geohash.trim().lowercase()
        if (clean.isEmpty()) return null
        var minLat = -90.0
        var maxLat = 90.0
        var minLon = -180.0
        var maxLon = 180.0
        var isEven = true
        for (c in clean) {
            val idx = GEOHASH_ALPHABET.indexOf(c)
            if (idx < 0) return null
            for (mask in listOf(16, 8, 4, 2, 1)) {
                if (isEven) {
                    val mid = (minLon + maxLon) / 2.0
                    if ((idx and mask) != 0) minLon = mid else maxLon = mid
                } else {
                    val mid = (minLat + maxLat) / 2.0
                    if ((idx and mask) != 0) minLat = mid else maxLat = mid
                }
                isEven = !isEven
            }
        }
        return ((minLat + maxLat) / 2.0) to ((minLon + maxLon) / 2.0)
    }

    /** Simple per-node beacon rate limiter (default ≥ 15s between coarse location pulses). */
    fun canSendBeacon(lastSentMs: Long, nowMs: Long, minIntervalMs: Long = 15_000L): Boolean =
        lastSentMs <= 0L || (nowMs - lastSentMs) >= minIntervalMs
}
