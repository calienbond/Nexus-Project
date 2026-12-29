package com.example.engine

import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.zip.CRC32

@RunWith(RobolectricTestRunner::class)
class CalienHorizontalSyncTest {

    private fun reSignSyncFrame(body: String): String {
        val crc = CRC32().apply { update(body.toByteArray(Charsets.UTF_8)) }.value
            .toString(16).padStart(8, '0')
        return "${CalienHorizontalSyncEngine.SYNC_PREFIX}$body|crc=$crc"
    }

    @Test
    fun syncPacketRoundTripFitsSingleUdpDatagramAndPreservesInvariants() {
        val state = CalienBeaconMatrixEngine.stepHorizon(CalienMatrixState())
        val pkt = CalienHorizontalSyncEngine.buildSyncPacket(
            originId = "node-alpha",
            state = state,
            ttl = 3,
            packetId = "pktalpha01"
        )
        assertTrue(pkt.wireFrame.startsWith(CalienHorizontalSyncEngine.SYNC_PREFIX))
        assertTrue(
            "Expected wire frame under 1400 bytes for UDP MTU safety, got ${pkt.wireFrame.toByteArray().size}",
            pkt.wireFrame.toByteArray(Charsets.UTF_8).size < 1400
        )
        assertEquals(10, pkt.offers.size)
        assertTrue(pkt.offers.all { it.extract == 0.0 })

        val parsed = CalienHorizontalSyncEngine.parseSyncPacket(pkt.wireFrame)
        assertTrue(parsed is VerifyResult.Accepted)
        val decoded = (parsed as VerifyResult.Accepted).value
        assertEquals("node-alpha", decoded.originId)
        assertEquals("pktalpha01", decoded.packetId)
        assertEquals(3, decoded.ttl)
        assertEquals(0, decoded.hops)
        assertTrue(decoded.tollZero)
        assertTrue(decoded.zeroExtraction)
        assertTrue(decoded.exitAllowed)
        assertTrue(decoded.offers.all { it.extract == 0.0 })
    }

    @Test
    fun parseSyncPacketRejectsTollExtractionExitLockAndTamperedCrc() {
        val pkt = CalienHorizontalSyncEngine.buildSyncPacket("node-alpha", CalienMatrixState(), ttl = 3, packetId = "p1")
        val body = pkt.wireFrame.removePrefix(CalienHorizontalSyncEngine.SYNC_PREFIX).substringBeforeLast("|crc=")

        val tollFrame = reSignSyncFrame(body.replace("toll=0", "toll=1"))
        val tollRes = CalienHorizontalSyncEngine.parseSyncPacket(tollFrame)
        assertTrue(tollRes is VerifyResult.Rejected)
        assertTrue((tollRes as VerifyResult.Rejected).reason.contains("Toll"))

        val extFrame = reSignSyncFrame(body.replace("ext=0", "ext=1"))
        val extRes = CalienHorizontalSyncEngine.parseSyncPacket(extFrame)
        assertTrue(extRes is VerifyResult.Rejected)
        assertTrue((extRes as VerifyResult.Rejected).reason.contains("extraction"))

        val cellExtBody = body.replace(":0:1", ":0.25:1")
        val cellExtRes = CalienHorizontalSyncEngine.parseSyncPacket(reSignSyncFrame(cellExtBody))
        assertTrue(cellExtRes is VerifyResult.Rejected)
        assertTrue((cellExtRes as VerifyResult.Rejected).reason.contains("extraction"))

        val exitFrame = reSignSyncFrame(body.replace("exit=1", "exit=0"))
        val exitRes = CalienHorizontalSyncEngine.parseSyncPacket(exitFrame)
        assertTrue(exitRes is VerifyResult.Rejected)
        assertTrue((exitRes as VerifyResult.Rejected).reason.contains("Exit-lock"))

        val expiredFrame = reSignSyncFrame(body.replace("ttl=3", "ttl=0"))
        assertTrue(CalienHorizontalSyncEngine.parseSyncPacket(expiredFrame) is VerifyResult.Rejected)

        val badCrc = pkt.wireFrame.replace("ttl=3", "ttl=2")
        assertTrue(CalienHorizontalSyncEngine.parseSyncPacket(badCrc) is VerifyResult.Rejected)
    }

    @Test
    fun multiHopCascadePropagatesAcrossThreeNodesWithoutEchoLoopsOrStateExtraction() {
        val nodeAState = CalienMatrixState(
            cells = HorizonNexusKind.entries.map { HorizonCell(kind = it, stateValue = 0.80, give = 0.70, extract = 0.50) }
        )
        // Build must strip/clamp extract=0.50 down to 0.0 on the wire.
        val pktFromA = CalienHorizontalSyncEngine.buildSyncPacket(
            originId = "node-A",
            state = nodeAState,
            ttl = 3,
            packetId = "cascade01"
        )
        assertTrue(pktFromA.offers.all { it.extract == 0.0 })

        // Node B receives from Node A -> merges strictly additively, records beside, relays with ttl=2, hops=1
        val nodeBInitial = CalienMatrixState(
            cells = HorizonNexusKind.entries.map { HorizonCell(kind = it, stateValue = 0.50, give = 0.40) }
        )
        val mergeB = CalienHorizontalSyncEngine.mergeHorizontalCascade(nodeBInitial, pktFromA, localNodeId = "node-B", nowMs = 1000L)
        assertTrue(mergeB.accepted)
        assertFalse(mergeB.replayed)
        assertTrue(mergeB.deltaGainSum > 0.0)
        assertTrue(mergeB.nextState.cells.zip(nodeBInitial.cells).all { (after, before) -> after.stateValue >= before.stateValue })
        assertTrue("Expected peer node-A stored beside", "node-A" in mergeB.nextState.peerBeacons)
        assertEquals(1, mergeB.nextState.history.size)
        assertNotNull(mergeB.relayFrame)

        // Dedupe check: replaying the same packet to Node B is ignored cleanly
        val replayB = CalienHorizontalSyncEngine.mergeHorizontalCascade(mergeB.nextState, pktFromA, localNodeId = "node-B", nowMs = 1001L)
        assertFalse(replayB.accepted)
        assertTrue(replayB.replayed)

        // Node C receives relay from Node B -> ttl decrements 2 -> 1, hops increments 1 -> 2
        val parsedForC = CalienHorizontalSyncEngine.parseSyncPacket(mergeB.relayFrame!!)
        assertTrue(parsedForC is VerifyResult.Accepted)
        val pktForC = (parsedForC as VerifyResult.Accepted).value
        assertEquals(2, pktForC.ttl)
        assertEquals(1, pktForC.hops)
        assertEquals("node-A", pktForC.originId)

        val mergeC = CalienHorizontalSyncEngine.mergeHorizontalCascade(CalienMatrixState(), pktForC, localNodeId = "node-C", nowMs = 2000L)
        assertTrue(mergeC.accepted)
        assertNotNull(mergeC.relayFrame)

        // Node D receives final hop (ttl=1) -> accepts merge but stops relaying (relayFrame == null)
        val pktForD = (CalienHorizontalSyncEngine.parseSyncPacket(mergeC.relayFrame!!) as VerifyResult.Accepted).value
        assertEquals(1, pktForD.ttl)
        assertEquals(2, pktForD.hops)
        val mergeD = CalienHorizontalSyncEngine.mergeHorizontalCascade(CalienMatrixState(), pktForD, localNodeId = "node-D", nowMs = 3000L)
        assertTrue(mergeD.accepted)
        assertNull(mergeD.relayFrame)

        // Self-echo check: Node A refuses its own packet echoed back from Node B
        val echoA = CalienHorizontalSyncEngine.mergeHorizontalCascade(nodeAState, pktForC, localNodeId = "node-A", nowMs = 2500L)
        assertFalse(echoA.accepted)
        assertTrue(echoA.replayed)
    }

    @Test
    fun meshAutoCipherAllowsOpenCalienSyncButBlocksPii() {
        val pkt = CalienHorizontalSyncEngine.buildSyncPacket("node-open", CalienMatrixState(), packetId = "open01")
        assertEquals(
            MeshAutoCipherEngine.FrameClass.OPEN_METADATA,
            MeshAutoCipherEngine.classifyFrame(pkt.wireFrame)
        )
        val wrapOpen = MeshAutoCipherEngine.wrapOutbound(pkt.wireFrame, passphrase = "")
        assertTrue(wrapOpen is MeshAutoCipherEngine.WrapResult.OpenMetadata)

        val withEmail = "${pkt.wireFrame} contact@example.com"
        assertEquals(
            MeshAutoCipherEngine.FrameClass.PRIVATE_PAYLOAD,
            MeshAutoCipherEngine.classifyFrame(withEmail)
        )
    }

    @Test
    fun persistentStateStoreRoundTripsCalienMatrixAndPeerBeacons() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val base = CalienBeaconMatrixEngine.stepHorizon(CalienMatrixState())
        val peerPkt = CalienHorizontalSyncEngine.buildSyncPacket("node-peer", base, ttl = 3, packetId = "persist01")
        val merged = CalienHorizontalSyncEngine.mergeHorizontalCascade(base, peerPkt, localNodeId = "node-self", nowMs = 5555L)
        val emitted = merged.nextState.copy(syncPacketsEmitted = 4, lastBeaconFrame = peerPkt.wireFrame)

        NexusPersistentStateStore.saveCalienMatrix(context, emitted)
        val loaded = NexusPersistentStateStore.loadCalienMatrix(context)

        assertEquals(emitted.stepIndex, loaded.stepIndex)
        assertEquals(4, loaded.syncPacketsEmitted)
        assertEquals(1, loaded.syncPacketsMerged)
        assertEquals(1, loaded.syncPacketsRelayed)
        assertTrue("node-peer" in loaded.peerBeacons)
        assertTrue("persist01" in loaded.seenSyncIds)
        assertEquals(emitted.history.size, loaded.history.size)
        assertEquals(emitted.cells.first().stateValue, loaded.cells.first().stateValue, 1e-6)
        assertTrue(loaded.cells.all { it.extract == 0.0 })
    }

    @Test
    fun unnamedStateEnmeshesAcrossNodesAndPersistsWithoutForcedLabel() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val nodeA = CalienBeaconMatrixEngine.stepHorizon(CalienMatrixState())
        assertTrue(nodeA.unnamedState.potentialU > 1.0)
        assertEquals(1, nodeA.unnamedState.emergenceStep)
        assertEquals(1, nodeA.unnamedState.lineageHashes.size)
        assertFalse(nodeA.unnamedState.lockedLabel)

        val pktFromA = CalienHorizontalSyncEngine.buildSyncPacket("node-A", nodeA, ttl = 3, packetId = "unnamed01")
        assertTrue(pktFromA.wireFrame.toByteArray(Charsets.UTF_8).size < 1400)
        val parsed = (CalienHorizontalSyncEngine.parseSyncPacket(pktFromA.wireFrame) as VerifyResult.Accepted).value
        assertEquals(nodeA.unnamedState.emergenceStep, parsed.unnamedStep)
        assertEquals(nodeA.unnamedState.potentialU, parsed.unnamedPotentialU, 1e-2)

        val nodeB = CalienMatrixState()
        val mergedB = CalienHorizontalSyncEngine.mergeHorizontalCascade(nodeB, parsed, localNodeId = "node-B")
        assertTrue(mergedB.accepted)
        assertTrue(mergedB.nextState.unnamedState.potentialU > nodeB.unnamedState.potentialU)
        assertTrue(mergedB.nextState.unnamedState.coherenceDelta > 0.0)
        assertEquals(1, mergedB.nextState.unnamedState.emergenceStep)
        assertFalse(mergedB.nextState.unnamedState.lockedLabel)

        NexusPersistentStateStore.saveCalienMatrix(context, mergedB.nextState)
        val reloaded = NexusPersistentStateStore.loadCalienMatrix(context)
        assertEquals(mergedB.nextState.unnamedState.emergenceStep, reloaded.unnamedState.emergenceStep)
        assertEquals(mergedB.nextState.unnamedState.lineageHashes, reloaded.unnamedState.lineageHashes)
        assertEquals(mergedB.nextState.unnamedState.potentialU, reloaded.unnamedState.potentialU, 1e-6)
        assertFalse(reloaded.unnamedState.lockedLabel)
    }
}
