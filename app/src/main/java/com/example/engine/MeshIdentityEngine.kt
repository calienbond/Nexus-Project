package com.example.engine

import java.io.File
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

/**
 * Per-device asymmetric signing identity (EC P-256 `SHA256withECDSA`) with key rotation/
 * replacement lineage — pure Kotlin/JVM, persisted atomically via [AtomicFileStore].
 */
data class DeviceSigningIdentity(
    val publicKeyB64: String,
    val privateKeyB64: String,
    val keyFingerprint: String,
    val createdAtMs: Long,
    val rotationIndex: Int = 0,
    val previousKeyFingerprint: String = ""
)

object MeshIdentityEngine {

    const val STORE_FILE = "nexus_device_identity_v11.json"
    private const val CURVE = "secp256r1"
    private const val SIGN_ALG = "SHA256withECDSA"

    fun fingerprintOf(publicKeyB64: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(publicKeyB64.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(16)
    }

    fun generateIdentity(
        nowMs: Long = System.currentTimeMillis(),
        rotationIndex: Int = 0,
        previousFingerprint: String = ""
    ): DeviceSigningIdentity {
        val gen = KeyPairGenerator.getInstance("EC")
        gen.initialize(ECGenParameterSpec(CURVE))
        val kp = gen.generateKeyPair()
        val pubB64 = Base64.getEncoder().encodeToString(kp.public.encoded)
        val privB64 = Base64.getEncoder().encodeToString(kp.private.encoded)
        return DeviceSigningIdentity(
            publicKeyB64 = pubB64,
            privateKeyB64 = privB64,
            keyFingerprint = fingerprintOf(pubB64),
            createdAtMs = nowMs,
            rotationIndex = rotationIndex,
            previousKeyFingerprint = previousFingerprint
        )
    }

    fun rotateIdentity(
        current: DeviceSigningIdentity,
        nowMs: Long = System.currentTimeMillis()
    ): DeviceSigningIdentity = generateIdentity(
        nowMs = nowMs,
        rotationIndex = current.rotationIndex + 1,
        previousFingerprint = current.keyFingerprint
    )

    fun signPayload(payload: String, identity: DeviceSigningIdentity): String = runCatching {
        val kf = KeyFactory.getInstance("EC")
        val privBytes = Base64.getDecoder().decode(identity.privateKeyB64)
        val privKey = kf.generatePrivate(PKCS8EncodedKeySpec(privBytes))
        val sig = Signature.getInstance(SIGN_ALG)
        sig.initSign(privKey)
        sig.update(payload.toByteArray(Charsets.UTF_8))
        Base64.getEncoder().encodeToString(sig.sign())
    }.getOrDefault("")

    fun verifySignature(
        payload: String,
        signatureB64: String,
        publicKeyB64: String
    ): Boolean {
        if (signatureB64.isBlank() || publicKeyB64.isBlank()) return false
        return runCatching {
            val kf = KeyFactory.getInstance("EC")
            val pubBytes = Base64.getDecoder().decode(publicKeyB64)
            val pubKey = kf.generatePublic(X509EncodedKeySpec(pubBytes))
            val sig = Signature.getInstance(SIGN_ALG)
            sig.initVerify(pubKey)
            sig.update(payload.toByteArray(Charsets.UTF_8))
            sig.verify(Base64.getDecoder().decode(signatureB64))
        }.getOrDefault(false)
    }

    fun saveToFile(file: File, identity: DeviceSigningIdentity): Result<Unit> {
        val raw = listOf(
            identity.publicKeyB64,
            identity.privateKeyB64,
            identity.keyFingerprint,
            identity.createdAtMs.toString(),
            identity.rotationIndex.toString(),
            identity.previousKeyFingerprint
        ).joinToString("|")
        return AtomicFileStore.writeTextAtomic(file, raw, Charsets.UTF_8)
    }

    fun loadOrCreate(file: File, nowMs: Long = System.currentTimeMillis()): DeviceSigningIdentity {
        val existing = AtomicFileStore.readTextOrBackup(file, Charsets.UTF_8)
        if (!existing.isNullOrBlank()) {
            val p = existing.split('|', limit = 6)
            if (p.size >= 5 && p[0].isNotBlank() && p[1].isNotBlank()) {
                return DeviceSigningIdentity(
                    publicKeyB64 = p[0],
                    privateKeyB64 = p[1],
                    keyFingerprint = p[2].ifBlank { fingerprintOf(p[0]) },
                    createdAtMs = p[3].toLongOrNull() ?: nowMs,
                    rotationIndex = p[4].toIntOrNull() ?: 0,
                    previousKeyFingerprint = p.getOrNull(5).orEmpty()
                )
            }
        }
        val fresh = generateIdentity(nowMs)
        saveToFile(file, fresh)
        return fresh
    }
}
