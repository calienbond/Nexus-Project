package com.example.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MeshPrivacyGuardTest {

    @Test
    fun broadcastPackets_containNoPersonalFieldsAndInclude1GThroughWifiChain() {
        val anonId = MeshPrivacyGuard.rotateAnonNodeId("device-seed-xyz", nowMs = 1_700_000_000_000L)
        assertTrue(anonId.startsWith("anon-"))
        assertFalse(anonId.contains("device-seed"))

        // Next hour window rotates ID so passive listeners cannot track permanently
        val rotated = MeshPrivacyGuard.rotateAnonNodeId("device-seed-xyz", nowMs = 1_700_003_600_000L)
        assertNotEquals(anonId, rotated)

        val caps = MeshPrivacyGuard.CapabilityMetadata(canRelay = true, hasMic = false, batteryClass = "high")
        val beacon = NexusNeighborWifiEngine.encodeBeaconJson(
            peerId = anonId,
            label = MeshPrivacyGuard.BROADCAST_NAME,
            coarseGeohash = "9q8yy", // must be stripped when includeLocation=false (default)
            hasGatewayUplink = false,
            guestIsolated = true,
            swarmOrderR = 0.5f,
            includeLocation = false,
            capabilityTag = caps.toCompactTag()
        )
        assertTrue(beacon.contains("\"ssid\":\"Freewifi\""))
        assertTrue(beacon.contains("PAGER>1G>2G>3G>4G>5G>WIFI_MESH"))
        assertTrue(beacon.contains("\"ver\":1"))
        assertTrue(MeshPrivacyGuard.findPersonalInfoViolations(beacon).isEmpty())

        val hello = DongleHandshakeProtocol.formatHello(anonId, MeshPrivacyGuard.BROADCAST_NAME, caps.toCompactTag())
        assertTrue(hello.contains("Freewifi"))
        assertTrue(hello.contains("PAGER>1G>2G>3G>4G>5G>WIFI_MESH"))
        assertTrue(MeshPrivacyGuard.findPersonalInfoViolations(hello).isEmpty())
        val parsed = DongleHandshakeProtocol.parseHandshake(hello)
        assertNotNull(parsed)
        assertEquals(caps.toCompactTag(), parsed!!.capabilityTag)
    }

    @Test
    fun piiScanner_catchesEmailsPhonesImeiMacAndForbiddenKeys() {
        assertTrue(MeshPrivacyGuard.findPersonalInfoViolations("contact alice@example.com").contains("email"))
        assertTrue(MeshPrivacyGuard.findPersonalInfoViolations("call 555-867-5309").contains("phone_number"))
        assertTrue(MeshPrivacyGuard.findPersonalInfoViolations("imei 123456789012345").contains("imei"))
        assertTrue(MeshPrivacyGuard.findPersonalInfoViolations("mac AA:BB:CC:DD:EE:FF").contains("mac_address"))
        assertTrue(MeshPrivacyGuard.findPersonalInfoViolations("{\"geo\":\"9q8y\"}").contains("key:geo"))
        assertTrue(MeshPrivacyGuard.findPersonalInfoViolations("{\"email\":\"x\"}").contains("key:email"))
    }

    @Test
    fun aesGcm_encryptsAndDecryptsPayloadsAndRejectsWrongKeyOrTamper() {
        val secret = "mesh-shared-passphrase-test"
        val plaintext = "private transcript heard on device"
        val enc = MeshPrivacyGuard.encryptPayload(plaintext, secret)
        assertNotNull(enc)
        assertTrue(MeshPrivacyGuard.isEncryptedEnvelope(enc!!))
        assertFalse(enc.contains(plaintext))

        assertEquals(plaintext, MeshPrivacyGuard.decryptPayload(enc, secret))
        assertNull(MeshPrivacyGuard.decryptPayload(enc, "wrong-key"))
        assertNull(MeshPrivacyGuard.decryptPayload(enc + "A", secret))
        assertNull(MeshPrivacyGuard.encryptPayload(plaintext, "   "))
    }

    @Test
    fun micListenerDefaultsToPrivateNoPlaintextBroadcast() {
        val state = NexusMicListenerState()
        assertFalse(state.shareTranscriptsOverMesh)
        assertFalse(state.isEncryptedBroadcastReady)
    }

    @Test
    fun linkChainIncludesPager1GAnd2GWithoutDeviceOwnerNames() {
        assertEquals(listOf("PAGER", "1G", "2G", "3G", "4G", "5G", "WIFI_MESH"), MeshPrivacyGuard.ANONYMOUS_LINK_CHAIN)
        assertFalse(DongleLanSpec.LINK_CHAIN_LABEL.contains("Calien", ignoreCase = true))
        assertFalse(DongleLanSpec.LINK_CHAIN_LABEL.contains("Nexus", ignoreCase = true))
        assertFalse(DongleLanSpec.LINK_CHAIN_LABEL.contains("A26", ignoreCase = true))
        assertTrue(
            DongleLanSpec.LINK_CHAIN_LABEL.contains("PAGER") &&
                DongleLanSpec.LINK_CHAIN_LABEL.contains("1G") &&
                DongleLanSpec.LINK_CHAIN_LABEL.contains("2G")
        )
    }
}
