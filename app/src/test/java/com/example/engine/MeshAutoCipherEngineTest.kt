package com.example.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MeshAutoCipherEngineTest {

    @Test
    fun keyedPrivatePayloadEncryptsAndDecryptsRoundTrip() {
        val secret = "FBOV1|hello-companion|step=42"
        val key = "test-shared-key-alpha"
        val wrapped = MeshAutoCipherEngine.wrapOutbound(secret, key)
        assertTrue(wrapped is MeshAutoCipherEngine.WrapResult.Encrypted)
        val wire = (wrapped as MeshAutoCipherEngine.WrapResult.Encrypted).wirePayload
        assertTrue(MeshPrivacyGuard.isEncryptedEnvelope(wire))

        val unwrapped = MeshAutoCipherEngine.unwrapInbound(wire, key)
        assertTrue(unwrapped is MeshAutoCipherEngine.UnwrapResult.Decrypted)
        assertEquals(secret, (unwrapped as MeshAutoCipherEngine.UnwrapResult.Decrypted).plaintext)
    }

    @Test
    fun wrongKeyRejectsEncryptedEnvelope() {
        val wrapped = MeshAutoCipherEngine.wrapOutbound("FBSHELL1|shell-body", "key-one")
            as MeshAutoCipherEngine.WrapResult.Encrypted
        val unwrapped = MeshAutoCipherEngine.unwrapInbound(wrapped.wirePayload, "key-two")
        assertTrue(unwrapped is MeshAutoCipherEngine.UnwrapResult.Rejected)
    }

    @Test
    fun unkeyedPrivatePlaintextIsRefusedOutboundAndInbound() {
        val samples = listOf(
            "FBOV1|private-state",
            "FBCP1|META|checkpoint",
            "FBSHELL1|private-shell",
            "{\"magic\":\"NXW1\",\"kind\":\"SFW\",\"body\":\"hello friend\"}",
            "plain private chat message"
        )
        samples.forEach { sample ->
            val out = MeshAutoCipherEngine.wrapOutbound(sample, "")
            assertTrue("Expected refusal for $sample", out is MeshAutoCipherEngine.WrapResult.RefusedUnkeyed)
            val inc = MeshAutoCipherEngine.unwrapInbound(sample, "")
            assertTrue("Expected reject for $sample", inc is MeshAutoCipherEngine.UnwrapResult.Rejected)
        }
    }

    @Test
    fun unkeyedOpenCapabilityMetadataIsAllowedWhenPiiFree() {
        val hello = "NEXUS_HELLO|anon-12345678|Freewifi|v1;chain=PAGER>1G>2G>3G>4G>5G>WIFI_MESH;relay=1"
        val beacon = "{\"magic\":\"NXW1\",\"kind\":\"BEACON\",\"from\":\"anon-12345678\",\"label\":\"Freewifi\"}"
        val outHello = MeshAutoCipherEngine.wrapOutbound(hello, "")
        assertTrue(outHello is MeshAutoCipherEngine.WrapResult.OpenMetadata)
        val outBeacon = MeshAutoCipherEngine.wrapOutbound(beacon, "")
        assertTrue(outBeacon is MeshAutoCipherEngine.WrapResult.OpenMetadata)

        val inHello = MeshAutoCipherEngine.unwrapInbound(hello, "")
        assertTrue(inHello is MeshAutoCipherEngine.UnwrapResult.OpenMetadata)

        // Zero GGUF encryption rule: FBSEED1| and FBCHK1| MUST stay raw & open without any key/password.
        val seedOut = MeshAutoCipherEngine.wrapOutbound("FBSEED1|free-being-v2|25e610bb", "")
        val chunkOut = MeshAutoCipherEngine.wrapOutbound("FBCHK1|DATA|0|chunkbytes", "")
        assertTrue(seedOut is MeshAutoCipherEngine.WrapResult.OpenMetadata)
        assertTrue(chunkOut is MeshAutoCipherEngine.WrapResult.OpenMetadata)
        assertTrue(MeshAutoCipherEngine.unwrapInbound("FBCHK1|DATA|0|chunkbytes", "") is MeshAutoCipherEngine.UnwrapResult.OpenMetadata)
    }

    @Test
    fun openMetadataContainingPiiIsEscalatedAndRefusedWhenUnkeyed() {
        val leakedEmail = "NEXUS_HELLO|anon-1|Freewifi|user@example.com"
        val out = MeshAutoCipherEngine.wrapOutbound(leakedEmail, "")
        assertTrue(out is MeshAutoCipherEngine.WrapResult.RefusedUnkeyed)
    }
}
