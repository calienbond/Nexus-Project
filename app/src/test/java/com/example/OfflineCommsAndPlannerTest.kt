package com.example

import com.example.engine.CommMessageKind
import com.example.engine.CustomTuningEquations
import com.example.engine.FriendContact
import com.example.engine.MeshPeer
import com.example.engine.OfflineCommsEngine
import com.example.engine.PlanGoalStatus
import com.example.engine.PlannerItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class OfflineCommsAndPlannerTest {

    @Test
    fun wirePayloadRoundTripsCleanly() {
        val wire = OfflineCommsEngine.encodeWirePayload(
            kind = CommMessageKind.TALK_RING,
            targetPeerId = "peer42",
            body = "Ready to talk now!"
        )
        val decoded = OfflineCommsEngine.decodeWirePayload(wire)
        assertNotNull(decoded)
        assertEquals(CommMessageKind.TALK_RING, decoded!!.kind)
        assertEquals("peer42", decoded.targetPeerId)
        assertEquals("Ready to talk now!", decoded.body)
        assertNull(OfflineCommsEngine.decodeWirePayload("plain legacy mesh payload"))
    }

    @Test
    fun coarseAreaPeerFilterMatchesCellPrefix() {
        val p1 = MeshPeer("a1", "Neighbor", "LAN", "192.168.1.5", "h1", 0.7f, 100L, geohash = "dr5r")
        val p2 = MeshPeer("b2", "Far Peer", "Relay", "file", "h2", 0.6f, 200L, geohash = "9q8y")
        val p3 = MeshPeer("c3", "No Geo", "Acoustic", "mic", "h3", 0.5f, 300L, geohash = "")

        val same = OfflineCommsEngine.filterNearbyPeers(listOf(p1, p2, p3), localCoarseGeohash = "dr5x", sameAreaOnly = true)
        assertEquals(1, same.size)
        assertEquals("a1", same.first().peerId)

        val all = OfflineCommsEngine.filterNearbyPeers(listOf(p1, p2, p3), localCoarseGeohash = "dr5x", sameAreaOnly = false)
        assertEquals(3, all.size)
    }

    @Test
    fun upsertFriendPreservesAvatarPath() {
        val original = FriendContact(id = "f1", displayName = "Sam", peerId = "p99", avatarPath = "/files/avatars/sam.jpg")
        val refresh = FriendContact(id = "f2", displayName = "Sam A16", peerId = "p99", coarseGeohash = "dr5r", lastSeenMs = 5000L)
        val merged = OfflineCommsEngine.upsertFriend(listOf(original), refresh)
        assertEquals(1, merged.size)
        assertEquals("/files/avatars/sam.jpg", merged.first().avatarPath)
        assertEquals("Sam A16", merged.first().displayName)
        assertEquals("dr5r", merged.first().coarseGeohash)
    }

    @Test
    fun configUpdateBundleVerifiesSha256AndRejectsTampering() {
        val raw = OfflineCommsEngine.buildConfigUpdateBundleJson(
            versionLabel = "v7.1-cfg",
            summary = "Sample verified config",
            customEquations = CustomTuningEquations(enabled = true, temperatureExpr = "0.42"),
            plannerItems = listOf(PlannerItem("p1", "Test local mesh", status = PlanGoalStatus.ACTIVE))
        )
        val ok = OfflineCommsEngine.parseConfigUpdateBundle(raw)
        assertTrue(ok.isSuccess)
        assertEquals("v7.1-cfg", ok.getOrThrow().versionLabel)
        assertEquals(listOf("Test local mesh"), ok.getOrThrow().plannerTitles)
        assertEquals("0.42", ok.getOrThrow().customEquations?.temperatureExpr)

        val tampered = raw.replace("Test local mesh", "Tampered task")
        val bad = OfflineCommsEngine.parseConfigUpdateBundle(tampered)
        assertTrue(bad.isFailure)
    }

    @Test
    fun plannerStatusCyclesCleanly() {
        assertEquals(PlanGoalStatus.ACTIVE, PlanGoalStatus.PLANNED.next())
        assertEquals(PlanGoalStatus.DONE, PlanGoalStatus.ACTIVE.next())
        assertEquals(PlanGoalStatus.PLANNED, PlanGoalStatus.DONE.next())
    }

    @Test
    fun friendPingYesNoFlowWorksAndRespectsDecline() {
        val accWire = OfflineCommsEngine.encodeWirePayload(CommMessageKind.FRIEND_ACCEPT, "p1", "Accepted!")
        val accDecoded = OfflineCommsEngine.decodeWirePayload(accWire)
        assertEquals(CommMessageKind.FRIEND_ACCEPT, accDecoded?.kind)

        val base = com.example.engine.OfflineCommsState()
        val req1 = com.example.engine.PendingFriendRequest(id = "r1", peerId = "peerA", displayName = "Alex")
        val req2 = com.example.engine.PendingFriendRequest(id = "r2", peerId = "peerB", displayName = "Blake")
        val queued = OfflineCommsEngine.enqueuePendingRequest(
            OfflineCommsEngine.enqueuePendingRequest(base, req1),
            req2
        )
        assertEquals(2, queued.pendingRequests.size)

        val (afterYes, added) = OfflineCommsEngine.acceptPendingRequest(queued, "r1")
        assertNotNull(added)
        assertEquals("Alex", added!!.displayName)
        assertEquals(added.id, afterYes.selectedFriendId)
        assertEquals(1, afterYes.pendingRequests.size)

        val afterNo = OfflineCommsEngine.declinePendingRequest(afterYes, "r2")
        assertTrue(afterNo.pendingRequests.isEmpty())
        assertTrue("peerB" in afterNo.declinedPeerIds)

        // Declined peer should not re-queue
        val ignored = OfflineCommsEngine.enqueuePendingRequest(afterNo, req2.copy(id = "r3"))
        assertTrue(ignored.pendingRequests.isEmpty())
    }
}
