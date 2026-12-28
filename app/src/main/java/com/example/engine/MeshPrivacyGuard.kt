package com.example.engine

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Pure-Kotlin privacy guard & authenticated encryption helper for ALL outbound
 * Nexus mesh broadcasts (LAN UDP :47470, Freeinternet dongle LAN, Neighbor Wi-Fi :47801).
 *
 * Hard rules enforced:
 *  - Broadcasts carry ONLY anonymous/rotating nodeId, broadcast name "Freewifi",
 *    protocol version, link type/generation, coarse capabilities, and the anonymous
 *    link chain (`3G>4G>5G>WIFI_MESH` — hops/generations only, never who owns a hop).
 *  - No names, emails, phone numbers, IMEI, MAC, exact device IDs, contacts,
 *    messages, transcripts, files, or location in default broadcasts.
 *  - Peer-to-peer payloads leaving the device use AES-256-GCM authenticated encryption
 *    when a shared key/passphrase is configured; plaintext broadcast is blocked unless
 *    the user explicitly opts in.
 */
object MeshPrivacyGuard {
    const val PROTOCOL_VERSION = 1
    const val BROADCAST_NAME = "Freewifi"
    val ANONYMOUS_LINK_CHAIN: List<String> = listOf("PAGER", "1G", "2G", "3G", "4G", "5G", "WIFI_MESH")
    const val LINK_CHAIN_WIRE = "PAGER>1G>2G>3G>4G>5G>WIFI_MESH"
    const val ENCRYPTED_PREFIX = "ENC1:"
    private const val GCM_IV_BYTES = 12
    private const val GCM_TAG_BITS = 128

    private val EMAIL_REGEX = Regex("[A-Za-z0-9._%+\\-]+@[A-Za-z0-9.\\-]+\\.[A-Za-z]{2,}")
    private val MAC_REGEX = Regex("\\b([0-9A-Fa-f]{2}[:\\-]){5}[0-9A-Fa-f]{2}\\b")
    private val IMEI_REGEX = Regex("\\b\\d{15}\\b")
    private val PHONE_REGEX = Regex("(\\+?1[\\s\\-.]?)?\\(?\\d{3}\\)?[\\s\\-.]\\d{3}[\\s\\-.]\\d{4}")

    private val FORBIDDEN_JSON_KEYS = listOf(
        "\"email\"",
        "\"phone\"",
        "\"imei\"",
        "\"macAddr\"",
        "\"deviceMac\"",
        "\"owner\"",
        "\"fullName\"",
        "\"displayName\"",
        "\"address\"",
        "\"contacts\"",
        "\"geo\"",
        "\"lat\"",
        "\"lon\"",
        "\"location\"",
        "\"transcript\""
    )

    data class CapabilityMetadata(
        val version: Int = PROTOCOL_VERSION,
        val broadcastName: String = BROADCAST_NAME,
        val linkType: String = "wifi_mesh",
        val linkChain: String = LINK_CHAIN_WIRE,
        val canRelay: Boolean = true,
        val hasMic: Boolean = false,
        val batteryClass: String = "mid"
    ) {
        fun toCompactTag(): String =
            "v$version;chain=$linkChain;link=$linkType;relay=${if (canRelay) 1 else 0};mic=${if (hasMic) 1 else 0};bat=$batteryClass"
    }

    /**
     * Generates a rotating anonymous node ID (`anon-XXXXXXXX`) bucketed per hour by default
     * so passive broadcast listeners cannot permanently track a physical device.
     */
    fun rotateAnonNodeId(
        seed: String,
        nowMs: Long = System.currentTimeMillis(),
        windowMs: Long = 3_600_000L
    ): String {
        val bucket = if (windowMs > 0L) nowMs / windowMs else 0L
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("${seed.trim()}|nexus_anon|$bucket".toByteArray(Charsets.UTF_8))
        val hex = digest.joinToString("") { "%02x".format(it) }
        return "anon-${hex.take(8)}"
    }

    /** Inspects an outbound broadcast string for likely personal info or forbidden keys. */
    fun findPersonalInfoViolations(rawPacket: String): List<String> {
        val hits = mutableListOf<String>()
        if (EMAIL_REGEX.containsMatchIn(rawPacket)) hits += "email"
        if (MAC_REGEX.containsMatchIn(rawPacket)) hits += "mac_address"
        if (IMEI_REGEX.containsMatchIn(rawPacket)) hits += "imei"
        if (PHONE_REGEX.containsMatchIn(rawPacket)) hits += "phone_number"
        FORBIDDEN_JSON_KEYS.forEach { key ->
            if (rawPacket.contains(key, ignoreCase = true)) {
                hits += "key:${key.trim('"')}"
            }
        }
        return hits.distinct()
    }

    fun isEncryptedEnvelope(raw: String): Boolean = raw.startsWith(ENCRYPTED_PREFIX)

    private fun deriveAesKey(passphrase: String): SecretKeySpec {
        val hash = MessageDigest.getInstance("SHA-256")
            .digest("nexus-gcm-v1|${passphrase.trim()}".toByteArray(Charsets.UTF_8))
        return SecretKeySpec(hash, "AES")
    }

    /**
     * Encrypts a payload with AES-256-GCM using a key derived from the user's shared
     * passphrase (never hardcoded). Returns `null` if passphrase is blank.
     */
    fun encryptPayload(plaintext: String, passphrase: String): String? {
        val cleanKey = passphrase.trim()
        if (cleanKey.isEmpty()) return null
        return runCatching {
            val iv = ByteArray(GCM_IV_BYTES)
            SecureRandom().nextBytes(iv)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, deriveAesKey(cleanKey), GCMParameterSpec(GCM_TAG_BITS, iv))
            val ct = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
            val combined = ByteArray(iv.size + ct.size)
            System.arraycopy(iv, 0, combined, 0, iv.size)
            System.arraycopy(ct, 0, combined, iv.size, ct.size)
            ENCRYPTED_PREFIX + Base64.getEncoder().encodeToString(combined)
        }.getOrNull()
    }

    /** Decrypts an `ENC1:` AES-256-GCM envelope. Returns `null` on wrong key/tampering. */
    fun decryptPayload(envelope: String, passphrase: String): String? {
        val cleanKey = passphrase.trim()
        if (cleanKey.isEmpty() || !isEncryptedEnvelope(envelope)) return null
        return runCatching {
            val b64 = envelope.removePrefix(ENCRYPTED_PREFIX).trim()
            val combined = Base64.getDecoder().decode(b64)
            if (combined.size <= GCM_IV_BYTES) return null
            val iv = combined.copyOfRange(0, GCM_IV_BYTES)
            val ct = combined.copyOfRange(GCM_IV_BYTES, combined.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, deriveAesKey(cleanKey), GCMParameterSpec(GCM_TAG_BITS, iv))
            String(cipher.doFinal(ct), Charsets.UTF_8)
        }.getOrNull()
    }
}
