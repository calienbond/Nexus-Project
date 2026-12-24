package com.example.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PeerRingComputeEngineTest {

    @Test
    fun mirrorTaskAndResultWireRoundTrip() {
        val snap = RingMirrorSnapshot(
            peerId = "src1",
            displayName = "Calien Source",
            coarseGeohash = "9q8y",
            postureLabel = "Balanced",
            swarmOrderR = 0.74f,
            freeRamMb = 1850,
            thermalLabel = "Cool",
            shareCompute = true,
            isSource = true
        )
        val mirWire = PeerRingComputeEngine.encodeMirrorWire(snap)
        val parsedMir = PeerRingComputeEngine.decodeWire(mirWire, "peerA", 1234L)
        assertTrue(parsedMir is ParsedRingPacket.Mirror)
        val m = (parsedMir as ParsedRingPacket.Mirror).snapshot
        assertEquals("peerA", m.peerId)
        assertEquals("Calien Source", m.displayName)
        assertEquals("9q8y", m.coarseGeohash)
        assertEquals(1850, m.freeRamMb)
        assertTrue(m.shareCompute)

        val taskWire = PeerRingComputeEngine.encodeTaskWire("t1", RingTaskKind.MATH_EVAL, "2+2*5")
        val parsedTask = PeerRingComputeEngine.decodeWire(taskWire, "peerA", 1235L)
        assertTrue(parsedTask is ParsedRingPacket.Task)
        val t = parsedTask as ParsedRingPacket.Task
        assertEquals("t1", t.taskId)
        assertEquals(RingTaskKind.MATH_EVAL, t.kind)
        assertEquals("2+2*5", t.expression)

        val resWire = PeerRingComputeEngine.encodeResultWire("t1", "peerB", "abcd1234", "12")
        val parsedRes = PeerRingComputeEngine.decodeWire(resWire, "peerB", 1236L)
        assertTrue(parsedRes is ParsedRingPacket.Result)
        val r = parsedRes as ParsedRingPacket.Result
        assertEquals("t1", r.taskId)
        assertEquals("peerB", r.workerPeerId)
        assertEquals("abcd1234", r.digest8)
        assertEquals("12", r.output)
    }

    @Test
    fun sourceAnchoredRingPlacesSourceFirstAndLinksEquals() {
        val source = RingMirrorSnapshot(peerId = "me", displayName = "Me", isSource = true)
        val peers = listOf(
            MeshPeer("p_z", "Zoe", "LAN", "10.0.0.3", "aaa", 0.5f, 10L),
            MeshPeer("p_a", "Ari", "LAN", "10.0.0.2", "bbb", 0.6f, 11L)
        )
        val ring = PeerRingComputeEngine.buildRingTopology(source, emptyList(), peers)
        assertEquals(3, ring.size)
        assertEquals("me", ring[0].node.peerId)
        assertTrue(ring[0].node.isSource)
        assertEquals("p_a", ring[1].node.peerId)
        assertEquals("p_z", ring[2].node.peerId)
        // Closed equal ring
        assertEquals("p_z", ring[0].predecessorId)
        assertEquals("p_a", ring[0].successorId)
        assertEquals("me", ring[2].successorId)
    }

    @Test
    fun consentAndThermalGuardBlockRemoteComputeWhenUnsafe() {
        assertFalse(PeerRingComputeEngine.canAcceptRemoteTask(PeerRingState(shareComputeEnabled = false), ThermalLevel.NORMAL, 2000))
        assertFalse(PeerRingComputeEngine.canAcceptRemoteTask(PeerRingState(shareComputeEnabled = true), ThermalLevel.CRITICAL, 2000))
        assertFalse(PeerRingComputeEngine.canAcceptRemoteTask(PeerRingState(shareComputeEnabled = true), ThermalLevel.NORMAL, 180))
        assertTrue(PeerRingComputeEngine.canAcceptRemoteTask(PeerRingState(shareComputeEnabled = true), ThermalLevel.NORMAL, 1500))
    }

    @Test
    fun localExecuteAndPeerResultVerificationMarksVerified() {
        val (out, digest) = PeerRingComputeEngine.executeTaskLocally(RingTaskKind.MATH_EVAL, "2*(3+4)")
        assertEquals("14", out)
        assertEquals(8, digest.length)

        val task = RingComputeTask(
            id = "task42",
            kind = RingTaskKind.MATH_EVAL,
            expression = "2*(3+4)",
            originPeerId = "me",
            originLabel = "Source",
            localOutput = out,
            digest8 = digest,
            status = RingTaskStatus.BROADCAST
        )
        val state = PeerRingState(tasks = listOf(task))
        val updated = PeerRingComputeEngine.applyPeerResult(
            state,
            ParsedRingPacket.Result("task42", "peerB", digest, out)
        )
        assertEquals(RingTaskStatus.VERIFIED, updated.tasks.first().status)
        assertTrue(updated.tasks.first().contributorPeerIds.contains("peerB"))
    }

    @Test
    fun videoUrlNormalizerAcceptsOnlySafeHttpsLinks() {
        assertEquals("https://meet.jit.si/nexus-circle", PeerRingComputeEngine.normalizeVideoUrl("meet.jit.si/nexus-circle"))
        assertEquals("https://meet.jit.si/room1", PeerRingComputeEngine.normalizeVideoUrl("https://meet.jit.si/room1"))
        assertEquals("", PeerRingComputeEngine.normalizeVideoUrl("javascript:alert(1)"))
        assertEquals("", PeerRingComputeEngine.normalizeVideoUrl("http://insecure.example/room"))
        assertNotNull(PeerRingComputeEngine.normalizeVideoUrl("https://signal.group/test"))
    }
}
