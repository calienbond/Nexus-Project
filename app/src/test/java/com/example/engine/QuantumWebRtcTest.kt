package com.example.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuantumWebRtcTest {

    @Test
    fun chunkedSdpReassemblesOutOfOrderOverUdp47801() {
        val fakeSdp = buildString {
            appendLine("v=0")
            appendLine("o=- 123456 2 IN IP4 10.77.0.2")
            appendLine("s=NexusMeshCall")
            repeat(20) { i ->
                appendLine("a=candidate:$i 1 udp 2122260223 10.77.0.2 ${40000 + i} typ host")
            }
        }
        val chunks = MeshRtcSignalCodec.encodeChunked(
            callId = "call_42",
            kind = RtcSignalKind.SDP_OFFER,
            fromPeerId = "peer_a",
            fromLabel = "Neighbor A",
            toPeerId = "peer_b",
            transportMode = QuantumTransportMode.QUANTUM_PREFERRED_FALLBACK,
            isVideo = true,
            payload = fakeSdp,
            maxChunkChars = 220,
            seqId = "seq_99"
        )
        assertTrue("Expected multi-chunk SDP, got ${chunks.size}", chunks.size >= 4)
        chunks.forEach { raw ->
            assertTrue(MeshRtcSignalCodec.isRtcSignalJson(raw))
        }

        val assembler = SignalChunkAssembler()
        // Feed reversed (out of order)
        val reversed = chunks.reversed()
        var completed: RtcSignalEnvelope? = null
        reversed.forEachIndexed { idx, raw ->
            val env = MeshRtcSignalCodec.decodeChunk(raw)
            assertNotNull(env)
            val result = assembler.ingest(env!!)
            if (idx < reversed.lastIndex) {
                assertNull(result)
            } else {
                completed = result
            }
        }
        assertNotNull(completed)
        val finalEnvelope = requireNotNull(completed)
        assertEquals("call_42", finalEnvelope.callId)
        assertEquals(RtcSignalKind.SDP_OFFER, finalEnvelope.kind)
        assertEquals(fakeSdp, finalEnvelope.payload)
    }

    @Test
    fun iceCandidateRoundTripHandlesPipesInSdp() {
        val raw = MeshRtcSignalCodec.encodeIceCandidate(
            sdpMid = "video",
            sdpMLineIndex = 1,
            sdp = "candidate:1 1 udp 2122260223 10.77.0.2 50000 typ host"
        )
        val decoded = MeshRtcSignalCodec.decodeIceCandidate(raw)
        assertNotNull(decoded)
        assertEquals("video", decoded!!.first)
        assertEquals(1, decoded.second)
        assertTrue(decoded.third.contains("10.77.0.2 50000"))
    }

    @Test
    fun overlayClassifierSeparatesWireGuardYggdrasilAndLan() {
        assertEquals(MeshOverlayKind.WIREGUARD_SELF_HOSTED, QuantumTransportRouter.classifyAddress("10.77.0.5"))
        assertEquals(MeshOverlayKind.YGGDRASIL_SELF_HOSTED, QuantumTransportRouter.classifyAddress("fd77::2"))
        assertEquals(MeshOverlayKind.YGGDRASIL_SELF_HOSTED, QuantumTransportRouter.classifyAddress("201:abcd:1234::1"))
        assertEquals(MeshOverlayKind.LAN_LOCAL_47801, QuantumTransportRouter.classifyAddress("192.168.43.12"))
    }

    @Test
    fun quantumRouterHonestlyFallsBackToClassicalWithoutHardware() {
        val neg = QuantumTransportRouter.negotiate(
            requestedMode = QuantumTransportMode.QUANTUM_PREFERRED_FALLBACK,
            localPeerId = "local_1",
            remotePeerId = "peer_2",
            remoteIpHint = "10.77.0.3",
            qkdProvider = NullHardwareQkdProvider()
        )
        assertTrue(neg.didFallbackToClassical)
        assertEquals(SpeculationGrade.GRADE_A_LIVE_CLASSICAL, neg.speculationGrade)
        assertEquals(SpeculationGrade.GRADE_C_QUANTUM_SPECULATIVE, neg.stubGradeInspected)
        assertEquals(MeshOverlayKind.WIREGUARD_SELF_HOSTED, neg.overlayKind)
        assertTrue(neg.fallbackReason.contains("falling back", ignoreCase = true))
    }

    @Test
    fun quantumRouterUsesInjectedQkdProviderWhenAvailable() {
        val stubProvider = object : QkdKeyProvider {
            override val protocol = QkdProtocol.HYBRID_PQC_MLKEM_STUB
            override val speculationGrade = SpeculationGrade.GRADE_B_POST_QUANTUM_STUB
            override fun isHardwareAvailable() = true
            override fun requestKeyMaterial(remotePeerId: String, bitLength: Int): QkdResult =
                QkdResult.Available(
                    keyBytes = ByteArray(32) { 0x5A },
                    protocol = protocol,
                    slot = EntanglementSlot(
                        slotId = "slot_test_1",
                        localNodeId = "local_1",
                        remoteNodeId = remotePeerId,
                        bellPairState = "PHI_PLUS",
                        estimatedFidelity = 0.94f,
                        coherenceWindowMs = 500L,
                        isHardwareBacked = true
                    )
                )
            override fun requestEntanglementSlot(localPeerId: String, remotePeerId: String): EntanglementSlot? = null
        }

        val neg = QuantumTransportRouter.negotiate(
            requestedMode = QuantumTransportMode.QUANTUM_PREFERRED_FALLBACK,
            localPeerId = "local_1",
            remotePeerId = "peer_2",
            remoteIpHint = "fd77::9",
            qkdProvider = stubProvider
        )
        assertFalse(neg.didFallbackToClassical)
        assertEquals(SpeculationGrade.GRADE_B_POST_QUANTUM_STUB, neg.speculationGrade)
        assertEquals(MeshOverlayKind.YGGDRASIL_SELF_HOSTED, neg.overlayKind)
        assertEquals("slot_test_1", neg.activeSlot?.slotId)
    }
}
