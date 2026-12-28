package com.example.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TrainingConsentAndSyncTest {

    @Test
    fun allConsentTogglesDefaultFalseAndDisclosureIsClear() {
        val st = TrainingConsentState()
        assertFalse(st.hasSeenFirstLaunchPrompt)
        assertFalse(st.consentAccepted)
        assertFalse(st.acknowledgeTrainingAndExpansion)
        assertFalse(st.shareInAppMessagesHistory)
        assertFalse(st.shareNetworkTelemetry)
        assertFalse(st.shareSelectedFiles)
        assertFalse(st.shareLiveCamera)
        assertFalse(st.enableTenMinAutoSync)
        assertFalse(st.hasAnyDataCategoryOptIn)

        val body = TrainingConsentAndSyncEngine.DISCLOSURE_BODY.lowercase()
        assertTrue(body.contains("training"))
        assertTrue(body.contains("free being"))
        assertTrue(body.contains("does not access system sms"))
        assertTrue(body.contains("call logs"))
    }

    @Test
    fun syncGateRespectsConsentIntervalAndBatteryPrivacyMode() {
        val now = 10_000_000L
        val baseOptedIn = TrainingConsentState(
            hasSeenFirstLaunchPrompt = true,
            consentAccepted = true,
            acknowledgeTrainingAndExpansion = true,
            shareNetworkTelemetry = true,
            enableTenMinAutoSync = true,
            lastSyncMs = now - 60_000L
        )

        // Declined defaults blocked
        assertFalse(
            TrainingConsentAndSyncEngine.evaluateSyncGate(
                TrainingConsentState(), PowerPrivacyMode.BALANCED, false, now
            ).allowed
        )

        // Blocked before 10 minutes elapse
        assertFalse(
            TrainingConsentAndSyncEngine.evaluateSyncGate(
                baseOptedIn, PowerPrivacyMode.BALANCED, false, now
            ).allowed
        )

        // Blocked in Battery & Privacy mode
        val dueState = baseOptedIn.copy(lastSyncMs = now - TrainingConsentAndSyncEngine.SYNC_INTERVAL_MS - 1L)
        assertFalse(
            TrainingConsentAndSyncEngine.evaluateSyncGate(
                dueState, PowerPrivacyMode.BATTERY_PRIVACY, false, now
            ).allowed
        )

        // Allowed once >= 10 minutes elapsed in Balanced mode
        assertTrue(
            TrainingConsentAndSyncEngine.evaluateSyncGate(
                dueState, PowerPrivacyMode.BALANCED, false, now
            ).allowed
        )
    }

    @Test
    fun deltaPacketRefusesPlaintextBroadcastAndEncryptsWithPassphrase() {
        val optedIn = TrainingConsentState(
            hasSeenFirstLaunchPrompt = true,
            consentAccepted = true,
            acknowledgeTrainingAndExpansion = true,
            shareInAppMessagesHistory = true,
            shareNetworkTelemetry = true,
            enableTenMinAutoSync = true
        )

        // Without passphrase: stays strictly local-only
        val localOnly = TrainingConsentAndSyncEngine.buildLearningDeltaPacket(
            state = optedIn,
            anonNodeId = "seed-user",
            passphrase = "",
            chatMessageCount = 12,
            commsMessageCount = 4,
            micLogCount = 3,
            meshPeerCount = 2,
            donglePeerCount = 1,
            selectedFileCount = 5,
            cameraSpecimenCount = 2,
            overseerStep = 7,
            nowMs = 1_700_000_000_000L
        )
        assertFalse(localOnly.encrypted)
        assertEquals("", localOnly.wireFrame)

        // With passphrase: AES-256-GCM envelope passes safety check & round-trips
        val pass = "nexus-shared-secret-key"
        val enc = TrainingConsentAndSyncEngine.buildLearningDeltaPacket(
            state = optedIn,
            anonNodeId = "seed-user",
            passphrase = pass,
            chatMessageCount = 12,
            commsMessageCount = 4,
            micLogCount = 3,
            meshPeerCount = 2,
            donglePeerCount = 1,
            selectedFileCount = 5,
            cameraSpecimenCount = 2,
            overseerStep = 7,
            nowMs = 1_700_000_000_000L
        )
        assertTrue(enc.encrypted)
        assertTrue(TrainingConsentAndSyncEngine.isSafeWireFrame(enc.wireFrame))
        val decrypted = TrainingConsentAndSyncEngine.decodeIncomingWireFrame(enc.wireFrame, pass)
        assertNotNull(decrypted)
        assertTrue(decrypted!!.contains("\"fbStep\":7"))
        assertTrue(decrypted.contains("\"chatCnt\":12"))
        // Excluded categories must NOT appear in payload
        assertFalse(decrypted.contains("\"safFiles\""))
        assertFalse(decrypted.contains("\"visuals\""))
    }

    @Test
    fun declineAllResetsAllFlagsAndMarksPromptSeen() {
        val prev = TrainingConsentState(
            consentAccepted = true,
            acknowledgeTrainingAndExpansion = true,
            shareInAppMessagesHistory = true,
            enableTenMinAutoSync = true
        )
        val declined = TrainingConsentAndSyncEngine.declineAll(prev)
        assertTrue(declined.hasSeenFirstLaunchPrompt)
        assertFalse(declined.consentAccepted)
        assertFalse(declined.acknowledgeTrainingAndExpansion)
        assertFalse(declined.hasAnyDataCategoryOptIn)
        assertFalse(declined.enableTenMinAutoSync)
    }
}
