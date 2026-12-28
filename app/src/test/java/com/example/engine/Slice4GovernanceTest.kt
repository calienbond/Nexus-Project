package com.example.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class Slice4GovernanceTest {

    @Test
    fun identitySignsVerifiesAndRotatesWithLineage() {
        val dir = Files.createTempDirectory("id_test").toFile()
        try {
            val file = File(dir, MeshIdentityEngine.STORE_FILE)
            val id1 = MeshIdentityEngine.loadOrCreate(file, nowMs = 1_000L)
            val sig = MeshIdentityEngine.signPayload("hello-mesh", id1)
            assertTrue(MeshIdentityEngine.verifySignature("hello-mesh", sig, id1.publicKeyB64))
            assertFalse(MeshIdentityEngine.verifySignature("tampered", sig, id1.publicKeyB64))

            val id2 = MeshIdentityEngine.rotateIdentity(id1, nowMs = 2_000L)
            assertNotEquals(id1.keyFingerprint, id2.keyFingerprint)
            assertEquals(id1.keyFingerprint, id2.previousKeyFingerprint)
            assertEquals(1, id2.rotationIndex)
            MeshIdentityEngine.saveToFile(file, id2)
            assertEquals(id2.keyFingerprint, MeshIdentityEngine.loadOrCreate(file).keyFingerprint)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun meshPacketSupportsPriorityOrderingExpiryAndSizeCap() {
        val pPub = MeshPacket("1", "a", "A", "LAN", "feed", "h", 0.5f, priority = MeshPriority.PUBLIC_FEEDS, senderKind = SenderKind.AI_AGENT)
        val pEmg = MeshPacket("2", "a", "A", "LAN", "help", "h", 0.5f, priority = MeshPriority.EMERGENCY, expiresAtMs = 5_000L)
        val ordered = listOf(pPub, pEmg).sortedBy { it.priority.rank }
        assertEquals("2", ordered.first().id)
        assertFalse(pEmg.isExpired(4_999L))
        assertTrue(pEmg.isExpired(5_001L))
        assertEquals(SenderKind.AI_AGENT, pPub.senderKind)
        val huge = MeshPacket("3", "a", "A", "LAN", "x".repeat(MeshPacket.MAX_PACKET_BYTES + 10), "h", 0.5f)
        assertTrue(huge.exceedsSizeCap())
    }

    @Test
    fun updateManifestSchedulerEnforces12hAndRejectsExecutablePayloads() {
        val id = MeshIdentityEngine.generateIdentity()
        assertTrue(UpdateManifestScheduler.isCheckDue(0L, 1_000L))
        assertFalse(UpdateManifestScheduler.isCheckDue(1_000L, 1_000L + 60_000L))
        assertTrue(UpdateManifestScheduler.isCheckDue(1_000L, 1_000L + UpdateManifestScheduler.CHECK_INTERVAL_MS))

        val goodUnsigned = UpdateManifestRecord(
            manifestId = "m1",
            versionTag = "11.0-catalog",
            entryKind = "PROFILE",
            title = "Cool Night Preset",
            summary = "Lower temp for quiet battery.",
            dataBody = "ctx=1024;temp=0.6",
            publishedAtMs = 1_000L,
            signatureB64 = "",
            signerPubKeyB64 = id.publicKeyB64
        )
        val good = goodUnsigned.copy(signatureB64 = MeshIdentityEngine.signPayload(goodUnsigned.canonical(), id))
        val res = UpdateManifestScheduler.validateAndStage(good, setOf(id.publicKeyB64))
        assertTrue(res is ManifestCheckResult.Staged)

        val evilUnsigned = goodUnsigned.copy(entryKind = "APK", dataBody = "https://bad.example/app.apk")
        val evil = evilUnsigned.copy(signatureB64 = MeshIdentityEngine.signPayload(evilUnsigned.canonical(), id))
        assertTrue(UpdateManifestScheduler.validateAndStage(evil) is ManifestCheckResult.Rejected)

        val sneakyUnsigned = goodUnsigned.copy(dataBody = "load plugin.dex silently")
        val sneaky = sneakyUnsigned.copy(signatureB64 = MeshIdentityEngine.signPayload(sneakyUnsigned.canonical(), id))
        assertTrue(UpdateManifestScheduler.validateAndStage(sneaky) is ManifestCheckResult.Rejected)
    }

    @Test
    fun localModerationBlocksRateLimitsAppealsAndVerifiesZeroPiiReport() {
        val id = MeshIdentityEngine.generateIdentity()
        val peer = "peer-noisy-99"
        val (st1, ev) = LocalModerationEngine.recordTechnicalViolation(
            LocalModerationState(), peer, TechnicalViolationType.SPAM_FLOOD, "abc12345", id, nowMs = 1_000L
        )
        assertTrue(LocalModerationEngine.isAllowed(st1, peer, nowMs = 1_000L))
        val cooled = LocalModerationEngine.applyCooldown(st1, peer, durationMs = 5_000L, nowMs = 1_000L)
        assertFalse(LocalModerationEngine.isAllowed(cooled, peer, nowMs = 2_000L))
        assertTrue(LocalModerationEngine.isAllowed(cooled, peer, nowMs = 7_000L))

        val blocked = LocalModerationEngine.blockPeer(cooled, peer)
        assertFalse(LocalModerationEngine.isAllowed(blocked, peer, nowMs = 99_000L))
        val appealed = LocalModerationEngine.unblockOrAppeal(blocked, peer)
        assertTrue(LocalModerationEngine.isAllowed(appealed, peer, nowMs = 99_000L))

        val wire = LocalModerationEngine.exportSignedTechnicalReport(ev)
        assertNotNull(wire)
        val verified = LocalModerationEngine.verifyTechnicalReport(wire!!)
        assertNotNull(verified)
        assertNull(LocalModerationEngine.verifyTechnicalReport(wire.replace("SPAM_FLOOD", "BAD_HASH")))
    }
}
