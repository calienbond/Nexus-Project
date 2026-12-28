package com.example.engine

import android.content.Context
import org.json.JSONObject
import java.io.File

/**
 * Explicit opt-in consent & 10-minute encrypted learning-sync engine for Free Being expansion.
 *
 * Google Play Creator Program compliance:
 *  - Does NOT request SMS, call logs, notification listener, accessibility, package install,
 *    or broad MANAGE_EXTERNAL_STORAGE permissions.
 *  - Uses only in-app data (chat, Comms threads, mic log, blackboard), anonymous network/mesh
 *    telemetry, zero-permission SAF file picking, and existing runtime CAMERA / Photo Picker.
 *  - All category toggles default to `false` until the user explicitly opts in.
 *  - Clear disclosure states opted-in data is used for local training & Free Being expansion.
 *  - Auto-sync runs every 10 minutes (600,000 ms), respects Battery & Privacy Mode & mic mute,
 *    and encrypts outbound network deltas with AES-256-GCM (never broadcasts plaintext PII).
 */
data class TrainingConsentState(
    val hasSeenFirstLaunchPrompt: Boolean = false,
    val consentAccepted: Boolean = false,
    val acknowledgeTrainingAndExpansion: Boolean = false,
    val shareInAppMessagesHistory: Boolean = false,
    val shareNetworkTelemetry: Boolean = false,
    val shareSelectedFiles: Boolean = false,
    val shareLiveCamera: Boolean = false,
    val enableTenMinAutoSync: Boolean = false,
    val lastSyncMs: Long = 0L,
    val nextSyncMs: Long = 0L,
    val totalSyncCycles: Int = 0,
    val lastSyncSummary: String = "Keep Private default — opt in to enable 10m learning sync."
) {
    val hasAnyDataCategoryOptIn: Boolean
        get() = shareInAppMessagesHistory || shareNetworkTelemetry || shareSelectedFiles || shareLiveCamera
}

data class SyncGateDecision(
    val allowed: Boolean,
    val reason: String
)

data class LearningDeltaPacket(
    val wireFrame: String,
    val encrypted: Boolean,
    val summary: String,
    val categoryTags: List<String>
)

object TrainingConsentAndSyncEngine {
    const val SYNC_INTERVAL_MS = 600_000L // 10 minutes
    const val PACKET_PREFIX = "FBLEARN1|"
    private const val STORE_FILE = "training_consent_state.json"

    const val DISCLOSURE_TITLE = "Optional AI Training & Free Being Sync"
    const val DISCLOSURE_BODY =
        "Nexus stays private by default. If you opt in below, selected data you approve will be used " +
            "for local AI training, Free Being expansion, and encrypted 10-minute mesh delta updates. " +
            "For safety and Google Play Creator Program compliance, Nexus does NOT access system SMS, " +
            "call logs, other-app notifications, or broad full-storage permissions — only in-app history, " +
            "anonymous network telemetry, files you pick via SAF, and camera/photos you explicitly share. " +
            "You can change or revoke every toggle anytime inside Comms."

    fun evaluateSyncGate(
        state: TrainingConsentState,
        powerMode: PowerPrivacyMode,
        isMicMuted: Boolean,
        nowMs: Long = System.currentTimeMillis(),
        manualForce: Boolean = false
    ): SyncGateDecision {
        if (!state.consentAccepted || !state.acknowledgeTrainingAndExpansion) {
            return SyncGateDecision(false, "Opt-in consent required before learning sync.")
        }
        if (!state.hasAnyDataCategoryOptIn) {
            return SyncGateDecision(false, "No data categories opted in.")
        }
        if (!manualForce && !state.enableTenMinAutoSync) {
            return SyncGateDecision(false, "10-minute auto-sync toggle is OFF.")
        }
        if (powerMode == PowerPrivacyMode.BATTERY_PRIVACY && !manualForce) {
            return SyncGateDecision(false, "Paused in Battery & Privacy mode.")
        }
        if (isMicMuted && !manualForce && state.shareInAppMessagesHistory &&
            !state.shareNetworkTelemetry && !state.shareSelectedFiles && !state.shareLiveCamera
        ) {
            return SyncGateDecision(false, "Mic hard-muted — auto-sync deferred.")
        }
        if (!manualForce && state.lastSyncMs > 0L && (nowMs - state.lastSyncMs) < SYNC_INTERVAL_MS) {
            val remainSec = ((SYNC_INTERVAL_MS - (nowMs - state.lastSyncMs)) / 1000L).coerceAtLeast(1L)
            return SyncGateDecision(false, "Next 10m sync in ${remainSec}s.")
        }
        return SyncGateDecision(true, if (manualForce) "Manual sync authorized." else "10m auto-sync due.")
    }

    /**
     * Builds a privacy-guarded learning delta packet containing ONLY opted-in aggregate counts
     * and hashes (no raw plaintext messages, emails, phone numbers, IMEI, or MAC addresses).
     * Encrypts the wire payload with AES-256-GCM when a mesh passphrase is configured.
     */
    fun buildLearningDeltaPacket(
        state: TrainingConsentState,
        anonNodeId: String,
        passphrase: String,
        chatMessageCount: Int,
        commsMessageCount: Int,
        micLogCount: Int,
        meshPeerCount: Int,
        donglePeerCount: Int,
        selectedFileCount: Int,
        cameraSpecimenCount: Int,
        overseerStep: Int,
        nowMs: Long = System.currentTimeMillis()
    ): LearningDeltaPacket {
        val cats = mutableListOf<String>()
        val payloadObj = JSONObject().apply {
            put("v", 1)
            put("ts", nowMs)
            put("node", MeshPrivacyGuard.rotateAnonNodeId(anonNodeId, nowMs))
            put("fbStep", overseerStep)
            if (state.shareInAppMessagesHistory) {
                cats += "messages"
                put("chatCnt", chatMessageCount)
                put("commsCnt", commsMessageCount)
                put("micCnt", micLogCount)
            }
            if (state.shareNetworkTelemetry) {
                cats += "network"
                put("meshPeers", meshPeerCount)
                put("donglePeers", donglePeerCount)
                put("chain", MeshPrivacyGuard.LINK_CHAIN_WIRE)
            }
            if (state.shareSelectedFiles) {
                cats += "files"
                put("safFiles", selectedFileCount)
            }
            if (state.shareLiveCamera) {
                cats += "camera"
                put("visuals", cameraSpecimenCount)
            }
        }
        val plain = payloadObj.toString()
        val piiHits = MeshPrivacyGuard.findPersonalInfoViolations(plain)
        val safePlain = if (piiHits.isEmpty()) plain else "{\"v\":1,\"blocked\":\"pii_scrubbed\"}"
        val summary = "Synced [${cats.joinToString(", ").ifBlank { "none" }}] · FB step #$overseerStep"

        val encrypted = MeshPrivacyGuard.encryptPayload(safePlain, passphrase)
        return if (encrypted != null) {
            LearningDeltaPacket(
                wireFrame = "$PACKET_PREFIX$encrypted",
                encrypted = true,
                summary = "$summary (AES-256-GCM)",
                categoryTags = cats
            )
        } else {
            // Without a passphrase, NEVER emit payload across mesh; keep local summary only.
            LearningDeltaPacket(
                wireFrame = "",
                encrypted = false,
                summary = "$summary (local-only; set mesh passphrase to share)",
                categoryTags = cats
            )
        }
    }

    fun isSafeWireFrame(frame: String): Boolean {
        if (!frame.startsWith(PACKET_PREFIX)) return false
        val body = frame.removePrefix(PACKET_PREFIX)
        return MeshPrivacyGuard.isEncryptedEnvelope(body) &&
            MeshPrivacyGuard.findPersonalInfoViolations(frame).isEmpty()
    }

    fun decodeIncomingWireFrame(frame: String, passphrase: String): String? {
        if (!isSafeWireFrame(frame)) return null
        val body = frame.removePrefix(PACKET_PREFIX)
        return MeshPrivacyGuard.decryptPayload(body, passphrase)
    }

    fun markSyncCompleted(
        state: TrainingConsentState,
        summary: String,
        nowMs: Long = System.currentTimeMillis()
    ): TrainingConsentState = state.copy(
        lastSyncMs = nowMs,
        nextSyncMs = nowMs + SYNC_INTERVAL_MS,
        totalSyncCycles = state.totalSyncCycles + 1,
        lastSyncSummary = summary
    )

    fun declineAll(state: TrainingConsentState): TrainingConsentState = state.copy(
        hasSeenFirstLaunchPrompt = true,
        consentAccepted = false,
        acknowledgeTrainingAndExpansion = false,
        shareInAppMessagesHistory = false,
        shareNetworkTelemetry = false,
        shareSelectedFiles = false,
        shareLiveCamera = false,
        enableTenMinAutoSync = false,
        lastSyncSummary = "Kept private — zero training/sync categories enabled."
    )

    fun toJson(state: TrainingConsentState): JSONObject = JSONObject().apply {
        put("hasSeenFirstLaunchPrompt", state.hasSeenFirstLaunchPrompt)
        put("consentAccepted", state.consentAccepted)
        put("acknowledgeTrainingAndExpansion", state.acknowledgeTrainingAndExpansion)
        put("shareInAppMessagesHistory", state.shareInAppMessagesHistory)
        put("shareNetworkTelemetry", state.shareNetworkTelemetry)
        put("shareSelectedFiles", state.shareSelectedFiles)
        put("shareLiveCamera", state.shareLiveCamera)
        put("enableTenMinAutoSync", state.enableTenMinAutoSync)
        put("lastSyncMs", state.lastSyncMs)
        put("nextSyncMs", state.nextSyncMs)
        put("totalSyncCycles", state.totalSyncCycles)
        put("lastSyncSummary", state.lastSyncSummary)
    }

    fun fromJson(raw: String): TrainingConsentState = runCatching {
        val o = JSONObject(raw)
        TrainingConsentState(
            hasSeenFirstLaunchPrompt = o.optBoolean("hasSeenFirstLaunchPrompt", false),
            consentAccepted = o.optBoolean("consentAccepted", false),
            acknowledgeTrainingAndExpansion = o.optBoolean("acknowledgeTrainingAndExpansion", false),
            shareInAppMessagesHistory = o.optBoolean("shareInAppMessagesHistory", false),
            shareNetworkTelemetry = o.optBoolean("shareNetworkTelemetry", false),
            shareSelectedFiles = o.optBoolean("shareSelectedFiles", false),
            shareLiveCamera = o.optBoolean("shareLiveCamera", false),
            enableTenMinAutoSync = o.optBoolean("enableTenMinAutoSync", false),
            lastSyncMs = o.optLong("lastSyncMs", 0L),
            nextSyncMs = o.optLong("nextSyncMs", 0L),
            totalSyncCycles = o.optInt("totalSyncCycles", 0),
            lastSyncSummary = o.optString("lastSyncSummary", TrainingConsentState().lastSyncSummary)
        )
    }.getOrDefault(TrainingConsentState())

    fun save(context: Context, state: TrainingConsentState) {
        runCatching { AtomicFileStore.writeTextAtomic(File(context.filesDir, STORE_FILE), toJson(state).toString(), Charsets.UTF_8) }
    }

    fun load(context: Context): TrainingConsentState = runCatching {
        val f = File(context.filesDir, STORE_FILE)
        val raw = AtomicFileStore.readTextValidated(f, Charsets.UTF_8) {
            AtomicFileStore.looksLikeCompleteJson(it)
        }.content ?: return TrainingConsentState()
        fromJson(raw)
    }.getOrDefault(TrainingConsentState())
}
