package com.example.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.engine.BlackboardEntry
import com.example.engine.CustomTuningEquations
import com.example.engine.DeviceAutoTuneProfile
import com.example.engine.DistanceLabState
import com.example.engine.EmergentSpeakConfig
import com.example.engine.FieldSensorSnapshot
import com.example.engine.FreedomSubstrateState
import com.example.engine.MmprojVisionSlot
import com.example.engine.NexusState
import com.example.engine.OfflineCommsState
import com.example.engine.OfflineMeshState
import com.example.engine.PeerRingState
import com.example.engine.PersistentContextSpine
import com.example.engine.RamTelemetry
import com.example.engine.RtcCallPhase
import com.example.engine.SelfTuningState
import com.example.engine.ThermalThrottleProfile
import com.example.engine.VoiceChannelState
import com.example.forge.AttachedImageSummary
import com.example.forge.GrantedFolderState
import com.example.forge.VisualMatch
import com.example.forge.VisualSignature
import com.example.forge.VisualSpecimen
import com.example.ui.components.CommandDeckSheet
import com.example.ui.components.CommandDeckTab
import com.example.ui.components.EcosystemUiBundle

/** Bundled snapshot passed into [CommandDeckHost] to keep Compose `$dirty` bytecode tiny. */
data class CommandDeckHostState(
    val modelCount: Int,
    val messageCount: Int,
    val engramCount: Int,
    val projectCount: Int,
    val iterationCount: Int,
    val mmprojSlot: MmprojVisionSlot?,
    val ramTelemetry: RamTelemetry,
    val selfTuning: SelfTuningState,
    val voiceState: VoiceChannelState,
    val visualSpecimens: List<VisualSpecimen>,
    val labImage: AttachedImageSummary?,
    val labSignature: VisualSignature?,
    val labMatches: List<VisualMatch>,
    val distanceLab: DistanceLabState,
    val fieldSensors: FieldSensorSnapshot,
    val thermalProfile: ThermalThrottleProfile,
    val blackboard: List<BlackboardEntry>,
    val emergentSpeak: EmergentSpeakConfig,
    val grantedFolder: GrantedFolderState,
    val liveActivityLog: List<String>,
    val nexusState: NexusState,
    val meshState: OfflineMeshState,
    val contextSpine: PersistentContextSpine,
    val freedomState: FreedomSubstrateState,
    val autoTuneProfile: DeviceAutoTuneProfile?,
    val customEquations: CustomTuningEquations,
    val ramPressure: Float,
    val coherence: Float,
    val allowExtendedResponses: Boolean,
    val commsState: OfflineCommsState,
    val ringState: PeerRingState
)

/**
 * Isolated host composable for the global incoming P2P WebRTC call banner and
 * [CommandDeckSheet]. Extracted from `LocalForgeApp` with a single bundled state
 * object so both composables stay far below the 64 KB JVM method bytecode limit.
 */
@Composable
fun CommandDeckHost(
    viewModel: LocalForgeViewModel,
    showCommandDeck: Boolean,
    deckInitialTab: CommandDeckTab,
    state: CommandDeckHostState,
    onSetShowCommandDeck: (Boolean) -> Unit,
    onSetDeckInitialTab: (CommandDeckTab) -> Unit,
    onNavigateRoute: (String) -> Unit,
    onOpenExport: () -> Unit
) {
    val neighborWifiState by viewModel.neighborWifiState.collectAsStateWithLifecycle()
    val meshRtcState by viewModel.meshRtcState.collectAsStateWithLifecycle()
    val rtcLocalVideoTrack by viewModel.rtcLocalVideoTrack.collectAsStateWithLifecycle()
    val rtcRemoteVideoTrack by viewModel.rtcRemoteVideoTrack.collectAsStateWithLifecycle()
    val overseerState by viewModel.overseerState.collectAsStateWithLifecycle()
    val acousticModem by viewModel.acousticModem.collectAsStateWithLifecycle()
    val hardwareTelemetry by viewModel.hardwareTelemetry.collectAsStateWithLifecycle()
    val watchdogState by viewModel.watchdogState.collectAsStateWithLifecycle()
    val agentEcosystem by viewModel.agentEcosystem.collectAsStateWithLifecycle()
    val stationaryAiNodes by viewModel.stationaryAiNodes.collectAsStateWithLifecycle()
    val allModels by viewModel.models.collectAsStateWithLifecycle()
    val allEngrams by viewModel.engrams.collectAsStateWithLifecycle()

    if (!showCommandDeck && meshRtcState.phase == RtcCallPhase.INCOMING_RINGING) {
        IncomingRtcCallBanner(
            isVideoCall = meshRtcState.isVideoCall,
            remoteLabel = meshRtcState.remoteLabel,
            onDecline = viewModel::rejectRtcCall,
            onOpen = {
                onSetDeckInitialTab(CommandDeckTab.RING_MESH)
                onSetShowCommandDeck(true)
            }
        )
    }

    if (showCommandDeck) {
        val ecosystemBundle = buildEcosystemUiBundle(
            viewModel = viewModel,
            watchdogState = watchdogState,
            agentEcosystem = agentEcosystem,
            allModels = allModels,
            allEngrams = allEngrams,
            stationaryAiNodes = stationaryAiNodes,
            onSetShowCommandDeck = onSetShowCommandDeck,
            onNavigateRoute = onNavigateRoute
        )
        CommandDeckSheet(
            initialTab = deckInitialTab,
            modelCount = state.modelCount,
            messageCount = state.messageCount,
            engramCount = state.engramCount,
            projectCount = state.projectCount,
            iterationCount = state.iterationCount,
            mmprojSlot = state.mmprojSlot,
            ramTelemetry = state.ramTelemetry,
            selfTuning = state.selfTuning,
            voiceState = state.voiceState,
            visualSpecimens = state.visualSpecimens,
            labImage = state.labImage,
            labSignature = state.labSignature,
            labMatches = state.labMatches,
            onDismiss = { onSetShowCommandDeck(false) },
            onNavigateRoute = { route ->
                viewModel.setMirrorMode(false)
                onNavigateRoute(route)
            },
            onOpenExport = onOpenExport,
            onSelectTuningProfile = viewModel::selectTuningProfile,
            onToggleAutoTune = viewModel::setSelfTuningAuto,
            onApplyTuneToModels = viewModel::applySelfTuningToModels,
            onPickLabImage = viewModel::pickVisualLabImage,
            onTeachSpecimen = viewModel::teachVisualSpecimen,
            onDeleteSpecimen = viewModel::deleteVisualSpecimen,
            onSendToChat = { text ->
                viewModel.setMirrorMode(false)
                onNavigateRoute(ROUTE_ROUTER_CHAT)
                viewModel.sendChatPrompt(text)
            },
            onSelectVoicePreset = viewModel::selectVoiceModPreset,
            onSelectVoiceChannel = viewModel::selectVoiceChannel,
            onSelectSystemVoice = viewModel::selectSystemVoice,
            onSetVoicePitch = viewModel::setVoicePitch,
            onSetVoiceRate = viewModel::setVoiceRate,
            onToggleVoiceAutoTune = viewModel::setVoiceAutoTuneWithNcm,
            onToggleVoiceAutoSpeak = viewModel::toggleVoiceAutoSpeak,
            onToggleAmbientHum = viewModel::toggleChannelAmbientHum,
            onTestVoice = viewModel::testVoice,
            distanceLab = state.distanceLab,
            fieldSensors = state.fieldSensors,
            thermalProfile = state.thermalProfile,
            blackboard = state.blackboard,
            emergentSpeak = state.emergentSpeak,
            grantedFolder = state.grantedFolder,
            liveActivityLog = state.liveActivityLog,
            onStepSwarm = viewModel::stepPhaseSwarm,
            onDivergeSwarm = viewModel::divergePhaseSwarm,
            onSetSwarmK = viewModel::setSwarmCouplingK,
            onPerturbPair = viewModel::perturbPairedNode,
            onSelectRelayPreset = viewModel::setRelayPreset,
            onSendRelay = viewModel::sendRelativisticRelayMessage,
            onToggleCymatics = viewModel::toggleCymatics,
            onToggleSensors = viewModel::toggleSensorSweep,
            onToggleEmergentSpeak = viewModel::setEmergentSpeakEnabled,
            onTogglePushAlerts = viewModel::setPushNotificationsEnabled,
            onTestNotification = viewModel::triggerTestVesselPulseNotification,
            onGrantFolder = viewModel::grantPhoneFolder,
            onClearBlackboard = viewModel::clearSharedBlackboard,
            acousticModem = acousticModem,
            onSelectAcousticBand = viewModel::selectAcousticBand,
            onTransmitAcoustic = viewModel::transmitAcousticSignal,
            onToggleAcousticListen = viewModel::toggleAcousticListening,
            nexusState = state.nexusState,
            onToggleNexusAuto = viewModel::setNexusAutoUpdate,
            onRunNexusPulse = viewModel::runNexusPulseNow,
            onImportFootprintUri = viewModel::importDigitalFootprintFromUri,
            meshState = state.meshState,
            onToggleLanMesh = viewModel::toggleLanMesh,
            onBroadcastMeshPulse = viewModel::broadcastMeshPulse,
            onImportMeshRelayUri = viewModel::importMeshRelayUri,
            hardwareTelemetry = hardwareTelemetry,
            contextSpine = state.contextSpine,
            freedomState = state.freedomState,
            onSelectFreedomMode = viewModel::selectFreedomMode,
            onToggleFreedomCoupling = viewModel::setFreedomCouplingEnabled,
            onSetFreedomGain = viewModel::setFreedomCouplingGain,
            onSetMaxDepth = viewModel::setFreedomMaxDepth,
            onSetRelayPassphrase = viewModel::setMeshRelayPassphrase,
            onToggleWaterMemory = viewModel::setWaterMemoryEnabled,
            onSetWaterTauSec = viewModel::setWaterMemoryTauSec,
            onEvictKvCache = viewModel::evictKvCacheNow,
            onApplyFreedomToModels = viewModel::applyFreedomToModels,
            autoTuneProfile = state.autoTuneProfile,
            customEquations = state.customEquations,
            ramPressure = state.ramPressure,
            coherence = state.coherence,
            allowExtendedResponses = state.allowExtendedResponses,
            onToggleExtendedResponses = viewModel::setAllowExtendedResponses,
            onApplyRolePreset = viewModel::applyRolePreset,
            onSaveCustomEquations = viewModel::saveCustomEquations,
            onResetCustomEquations = viewModel::resetCustomEquations,
            onToggleGps = viewModel::toggleGpsTelemetry,
            onRefreshBluetooth = viewModel::refreshBluetoothTelemetry,
            commsState = state.commsState,
            onUpdateLocalCommsName = viewModel::updateLocalCommsName,
            onSaveOptionalProfile = viewModel::saveOptionalProfile,
            onPickLocalAvatarUri = viewModel::setLocalCommsAvatarUri,
            onPickLocalAvatarCamera = viewModel::setLocalCommsAvatarBitmap,
            onPickLocalBannerUri = viewModel::setLocalBannerUri,
            onPickLocalBannerCamera = viewModel::setLocalBannerBitmap,
            onClearLocalBanner = viewModel::clearLocalBanner,
            onDropGpsPin = viewModel::dropGpsPin,
            onClearGpsTrail = viewModel::clearGpsTrail,
            onToggleSameAreaOnly = viewModel::setCommsSameAreaOnly,
            onPingNearby = viewModel::sendFriendPing,
            onAcceptFriendRequest = viewModel::acceptFriendRequest,
            onDeclineFriendRequest = viewModel::declineFriendRequest,
            onShareCommsInvite = viewModel::shareCommsInvite,
            onAddFriendManual = viewModel::addCommsFriendManual,
            onAddFriendFromPeer = viewModel::addCommsFriendFromPeer,
            onPickFriendAvatarUri = viewModel::setFriendAvatarUri,
            onRemoveFriend = viewModel::removeCommsFriend,
            onSelectFriend = viewModel::selectCommsFriend,
            onSendCommsText = viewModel::sendCommsText,
            onSendCommsTalkRing = viewModel::sendCommsTalkRing,
            onSendCommsVideoLink = viewModel::sendCommsVideoInvite,
            onOpenVideoLink = viewModel::openVideoLink,
            ringState = state.ringState,
            onToggleRingShareCompute = viewModel::toggleRingShareCompute,
            onToggleRingShareMirror = viewModel::toggleRingShareMirror,
            onBroadcastRingMirrorPulse = viewModel::broadcastRingMirrorPulse,
            onDispatchRingTask = viewModel::dispatchRingComputeTask,
            onClearRingTasks = viewModel::clearRingTasks,
            onSaveVideoRoomUrl = viewModel::setLocalVideoRoomUrl,
            onAddRingMirrorAsFriend = viewModel::addRingMirrorAsFriend,
            neighborWifiState = neighborWifiState,
            onToggleHotspot = viewModel::toggleNeighborHotspot,
            onToggleUdp47801 = viewModel::toggleUdp47801,
            onBroadcast47801 = viewModel::broadcastBeacon47801,
            onOpenTetheringSettings = viewModel::openSystemTetheringSettings,
            onToggleGuestIsolation = viewModel::setNeighborGuestIsolation,
            onQueueStoreForward = viewModel::queueStoreForwardNote,
            onFlushStoreForward = viewModel::flushStoreForwardQueue,
            onClearStoreForward = viewModel::clearStoreForwardQueue,
            onExportWireGuard = { viewModel.exportSelfHostedOverlay("wireguard") },
            onExportYggdrasil = { viewModel.exportSelfHostedOverlay("yggdrasil") },
            overseerState = overseerState,
            onApplyStagedUpgrade = viewModel::applyStagedUpgrade,
            onDiscardStagedUpgrade = viewModel::discardStagedUpgrade,
            onAskLocalGgufOverseer = {
                viewModel.formatOverseerPromptForChat()?.let { prompt ->
                    onSetShowCommandDeck(false)
                    viewModel.setMirrorMode(false)
                    onNavigateRoute(ROUTE_ROUTER_CHAT)
                    viewModel.sendChatPrompt(prompt)
                }
            },
            onPinStableBaseline = viewModel::pinCurrentAsStableBaseline,
            onRollbackBaseline = viewModel::rollbackToStableBaseline,
            rtcState = meshRtcState,
            localVideoTrack = rtcLocalVideoTrack,
            remoteVideoTrack = rtcRemoteVideoTrack,
            eglBaseContextProvider = viewModel::getRtcEglContext,
            onStartRtcCall = viewModel::startRtcCall,
            onAcceptRtcCall = viewModel::acceptRtcCall,
            onRejectRtcCall = viewModel::rejectRtcCall,
            onHangUpRtcCall = viewModel::hangUpRtcCall,
            onResetRtcCall = viewModel::resetRtcCall,
            onToggleRtcMic = viewModel::toggleRtcMic,
            onToggleRtcVideo = viewModel::toggleRtcVideo,
            onFlipRtcCamera = viewModel::flipRtcCamera,
            onToggleRtcSpeaker = viewModel::toggleRtcSpeaker,
            onSendRtcDataMessage = viewModel::sendRtcDataMessage,
            onSelectRtcTransportMode = viewModel::setRtcTransportMode,
            onSetRtcSelfHostedStun = viewModel::setRtcSelfHostedStun,
            onImportRtcManualSdp = viewModel::importRtcManualSdp,
            onRefreshRtcOverlays = viewModel::refreshRtcOverlays,
            onToggleCommsVoiceInput = viewModel::toggleCommsVoiceDictation,
            onSendCommsPhotoUri = viewModel::sendCommsPhotoUri,
            onSendCommsCameraBitmap = viewModel::sendCommsCameraBitmap,
            onShareCommsMediaFile = viewModel::shareCommsMediaFile,
            onAddPlannerItem = viewModel::addPlannerItem,
            onCyclePlannerStatus = viewModel::cyclePlannerItemStatus,
            onDeletePlannerItem = viewModel::deletePlannerItem,
            onRunLocalSelfCheck = viewModel::runLocalSelfUpdateCheck,
            onImportUpdateBundleUri = viewModel::importConfigUpdateUri,
            onExportUpdateBundle = viewModel::exportConfigUpdateBundle,
            ecosystemBundle = ecosystemBundle,
            onNotify = viewModel::notifyMessage
        )
    }
}

@Composable
private fun IncomingRtcCallBanner(
    isVideoCall: Boolean,
    remoteLabel: String,
    onDecline: () -> Unit,
    onOpen: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer,
        tonalElevation = 8.dp,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 56.dp)
            .testTag("global_incoming_rtc_banner")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "Incoming P2P ${if (isVideoCall) "Video" else "Audio"} Call",
                    style = MaterialTheme.typography.labelLarge
                )
                Text(
                    "$remoteLabel · :47801",
                    style = MaterialTheme.typography.bodySmall
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onDecline) { Text("Decline") }
                Button(onClick = onOpen) { Text("Open") }
            }
        }
    }
}

private fun buildEcosystemUiBundle(
    viewModel: LocalForgeViewModel,
    watchdogState: com.example.engine.MeshWatchdogState,
    agentEcosystem: com.example.engine.AgentEcosystemState,
    allModels: List<com.example.data.model.GgufModelEntity>,
    allEngrams: List<com.example.data.model.EngramEntity>,
    stationaryAiNodes: List<com.example.engine.StationaryAiNode>,
    onSetShowCommandDeck: (Boolean) -> Unit,
    onNavigateRoute: (String) -> Unit
): EcosystemUiBundle = EcosystemUiBundle(
    watchdogState = watchdogState,
    agentEcosystem = agentEcosystem,
    models = allModels,
    engrams = allEngrams,
    stationaryAiNodes = stationaryAiNodes,
    onRunWatchdogNow = viewModel::runWatchdogCheckNow,
    onToggleWatchdogEnabled = viewModel::toggleWatchdogEnabled,
    onToggleWatchdogAutoApply = viewModel::toggleWatchdogAutoApplyUpdates,
    onSelectPowerPrivacyMode = viewModel::setPowerPrivacyMode,
    onToggleAgentCapability = viewModel::toggleAgentCapability,
    onGrantAllAgentCapabilities = viewModel::grantAllAgentCapabilities,
    onRevertAgentAction = viewModel::revertAgentAction,
    onApproveAgentAction = viewModel::approveAgentAction,
    onToggleEngramPin = viewModel::toggleEngramPin,
    onDeleteEngram = viewModel::deleteEngram,
    onFeedFullContextToChat = { prefix ->
        val prompt = viewModel.buildFullEcosystemPromptForChat(prefix)
        onSetShowCommandDeck(false)
        viewModel.setMirrorMode(false)
        onNavigateRoute(ROUTE_ROUTER_CHAT)
        viewModel.sendChatPrompt(prompt)
    },
    onSendTextToAiChat = { prompt ->
        onSetShowCommandDeck(false)
        viewModel.setMirrorMode(false)
        onNavigateRoute(ROUTE_ROUTER_CHAT)
        viewModel.sendChatPrompt(prompt)
    },
    onRegisterStationaryAiNode = viewModel::registerStationaryAiNode,
    onToggleStationaryAiConnected = viewModel::toggleStationaryAiConnected,
    onRemoveStationaryAiNode = viewModel::removeStationaryAiNode
)
