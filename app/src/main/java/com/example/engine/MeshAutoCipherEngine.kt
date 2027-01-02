package com.example.engine

/**
 * Unified auto-encrypt / auto-decrypt envelope engine for ALL Nexus transports
 * (`:47470` LAN mesh, `:47801` Neighbor Wi-Fi, and optional Dongle LAN).
 *
 * - **ZERO encryption on any GGUF model, seed manifest, or weight chunk**
 *   (`FBSEED1|`, `FBCHK1|`, and `.gguf` files stay raw, open, copyable, and SHA-256
 *   verified so `llama.cpp`, Ollama, LM Studio, and any fork can load them with
 *   zero passwords or codec lock-in).
 * - **Zero user passwords**: when paired peers establish an automatic EC P-256 ECDH
 *   session key (managed by [WatchdogAutoCodecEngine]), private *messages and
 *   personal deltas* (`FBOV1|`, `FBCP1|`, `FBCMP1|`, `FBSHELL1|`, chat bodies) are
 *   transparently encrypted with AES-256-GCM (`ENC1:`) and decrypted on receipt.
 * - When unkeyed:
 *   - **Private message payloads** are refused in plaintext.
 *   - **Open capability metadata, Pirate Radio public announcements, and GGUF seeds/chunks**
 *     stay freely discoverable and SHA-256 verified.
 */
object MeshAutoCipherEngine {

    enum class FrameClass {
        OPEN_METADATA,
        PRIVATE_PAYLOAD
    }

    sealed class WrapResult {
        data class Encrypted(val wirePayload: String) : WrapResult()
        data class OpenMetadata(val wirePayload: String) : WrapResult()
        data class RefusedUnkeyed(val reason: String) : WrapResult()
    }

    sealed class UnwrapResult {
        data class Decrypted(val plaintext: String) : UnwrapResult()
        data class OpenMetadata(val plaintext: String) : UnwrapResult()
        data class Rejected(val reason: String) : UnwrapResult()
    }

    private val PRIVATE_PREFIXES = listOf(
        "FBOV1|",
        "FBCP1|",
        "FBCMP1|",
        "FBSHELL1|",
        "FBVLT1|",
        "FBP2P1|",
        "NEXUS_HEARD|"
    )

    // GGUF model manifests & raw weight chunks are ALWAYS unencrypted & SHA-256 verified.
    private val OPEN_GGUF_PREFIXES = listOf(
        "FBSEED1|",
        "FBCHK1|"
    )

    private val OPEN_PREFIXES = listOf(
        "NEXUS_HELLO|",
        "NEXUS_ACK|",
        "FBRADIO|",
        "FBGUIDE|",
        "v1;chain=",
        "GL1|HELLO|",
        "GL1|ACK|",
        "GL1|BYE|",
        "GLC|",
        "CALIEN1|",
        "NXGENE1|",
        "NXMESH1|"
    )

    /**
     * Classifies a raw frame as open capability metadata / unencrypted GGUF transfer
     * or private message payload.
     */
    fun classifyFrame(rawPayload: String): FrameClass {
        val trimmed = rawPayload.trim()
        if (trimmed.isEmpty()) return FrameClass.PRIVATE_PAYLOAD
        // Raw unencrypted GGUF manifests/chunks remain open even without a key.
        if (OPEN_GGUF_PREFIXES.any { trimmed.startsWith(it) }) {
            return FrameClass.OPEN_METADATA
        }
        if (MeshPrivacyGuard.findPersonalInfoViolations(trimmed).isNotEmpty()) {
            return FrameClass.PRIVATE_PAYLOAD
        }
        if (PRIVATE_PREFIXES.any { trimmed.startsWith(it) }) {
            return FrameClass.PRIVATE_PAYLOAD
        }
        if (OPEN_PREFIXES.any { trimmed.startsWith(it) }) {
            return FrameClass.OPEN_METADATA
        }
        // Body-less discovery BEACON JSON on :47801 (no message body, no location)
        if (trimmed.startsWith("{") &&
            trimmed.contains("\"kind\":\"BEACON\"") &&
            !trimmed.contains("\"body\":")
        ) {
            return FrameClass.OPEN_METADATA
        }
        return FrameClass.PRIVATE_PAYLOAD
    }

    /**
     * Wraps an outbound frame automatically:
     * - Keyed: always encrypts with AES-256-GCM (`ENC1:`).
     * - Unkeyed: allows only PII-free [FrameClass.OPEN_METADATA]; refuses private plaintext.
     */
    fun wrapOutbound(
        rawPayload: String,
        passphrase: String,
        explicitClass: FrameClass? = null
    ): WrapResult {
        val frameClass = explicitClass ?: classifyFrame(rawPayload)
        if (MeshPrivacyGuard.isEncryptedEnvelope(rawPayload)) {
            return WrapResult.Encrypted(rawPayload)
        }
        // GGUF manifests & chunks are NEVER encrypted (zero lock-in, raw SHA-256 verified).
        val trimmedRaw = rawPayload.trim()
        if (OPEN_GGUF_PREFIXES.any { trimmedRaw.startsWith(it) }) {
            return WrapResult.OpenMetadata(rawPayload)
        }
        val cleanKey = passphrase.trim()
        if (cleanKey.isNotEmpty()) {
            val enc = MeshPrivacyGuard.encryptPayload(rawPayload, cleanKey)
                ?: return WrapResult.RefusedUnkeyed("Watchdog auto-encoder failed.")
            return WrapResult.Encrypted(enc)
        }
        // Unkeyed path: open capability metadata, public radio & unencrypted GGUFs only.
        return if (
            frameClass == FrameClass.OPEN_METADATA &&
            MeshPrivacyGuard.findPersonalInfoViolations(rawPayload).isEmpty()
        ) {
            WrapResult.OpenMetadata(rawPayload)
        } else {
            WrapResult.RefusedUnkeyed(
                "Awaiting watchdog auto-codec pairing — no password needed (private plaintext withheld)."
            )
        }
    }

    /**
     * Unwraps an inbound wire frame automatically:
     * - `ENC1:` envelope: decrypts with [passphrase]; rejects on missing/wrong key or tamper.
     * - Unencrypted: accepts only PII-free [FrameClass.OPEN_METADATA]; rejects private plaintext.
     */
    fun unwrapInbound(
        wirePayload: String,
        passphrase: String,
        explicitClass: FrameClass? = null
    ): UnwrapResult {
        if (MeshPrivacyGuard.isEncryptedEnvelope(wirePayload)) {
            val plain = MeshPrivacyGuard.decryptPayload(wirePayload, passphrase)
                ?: return UnwrapResult.Rejected("Could not decrypt ENC1 envelope with current key.")
            return UnwrapResult.Decrypted(plain)
        }
        val frameClass = explicitClass ?: classifyFrame(wirePayload)
        return if (
            frameClass == FrameClass.OPEN_METADATA &&
            MeshPrivacyGuard.findPersonalInfoViolations(wirePayload).isEmpty()
        ) {
            UnwrapResult.OpenMetadata(wirePayload)
        } else {
            UnwrapResult.Rejected("Rejected unencrypted private plaintext frame.")
        }
    }
}
