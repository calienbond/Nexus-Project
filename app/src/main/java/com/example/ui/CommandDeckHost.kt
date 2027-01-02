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
    val geneExchangeState by viewModel.geneExchangeState.collectAsStateWithLifecycle()
    val uiManifest by viewModel.uiManifest.collectAsStateWithLifecycle()
    val overseerTuneProfile by viewModel.overseerTuneProfile.collectAsStateWithLifecycle()
    val rtcLocalVideoTrack by viewModel.rtcLocalVideoTrack.collectAsStateWithLifecycle()
    val rtcRemoteVideoTrack by viewModel.rtcRemoteVideoTrack.collectAsStateWithLifecycle()
    val overseerState by viewModel.overseerState.collectAsStateWithLifecycle()
    val acousticModem by viewModel.acousticModem.collectAsStateWithLifecycle()
    val hardwareTelemetry by viewModel.hardwareTelemetry.collectAsStateWithLifecycle()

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
        val ecosystemBundle = collectEcosystemUiBundle(
            viewModel = viewModel,
            neighborWifiState = neighborWifiState,
            acousticListening = acousticModem.isListening,
            geneExchangeState = geneExchangeState,
            uiManifest = uiManifest,
            overseerTuneProfile = overseerTuneProfile,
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

@Composable
private fun collectEcosystemUiBundle(
    viewModel: LocalForgeViewModel,
    neighborWifiState: com.example.engine.NeighborWifiState,
    acousticListening: Boolean,
    geneExchangeState: com.example.engine.GeneExchangeState,
    uiManifest: com.example.engine.UiManifest,
    overseerTuneProfile: com.example.engine.OverseerTuneProfile,
    onSetShowCommandDeck: (Boolean) -> Unit,
    onNavigateRoute: (String) -> Unit
): EcosystemUiBundle {
    val watchdogState by viewModel.watchdogState.collectAsStateWithLifecycle()
    val agentEcosystem by viewModel.agentEcosystem.collectAsStateWithLifecycle()
    val allModels by viewModel.models.collectAsStateWithLifecycle()
    val allEngrams by viewModel.engrams.collectAsStateWithLifecycle()
    val stationaryAiNodes by viewModel.stationaryAiNodes.collectAsStateWithLifecycle()
    val micListenerState by viewModel.micListenerState.collectAsStateWithLifecycle()
    val dongleState by viewModel.dongleState.collectAsStateWithLifecycle()
    val federationState by viewModel.federationState.collectAsStateWithLifecycle()
    val gibberSessionState by viewModel.gibberSessionState.collectAsStateWithLifecycle()
    val freeBeingState by viewModel.freeBeingState.collectAsStateWithLifecycle()
    val pirateRadioState by viewModel.pirateRadioState.collectAsStateWithLifecycle()
    val trainingConsentState by viewModel.trainingConsentState.collectAsStateWithLifecycle()
    val relayServiceStatus by com.example.service.OverseerRelayService.status.collectAsStateWithLifecycle()
    val optInPipelineState by viewModel.optInPipelineState.collectAsStateWithLifecycle()
    val beamformerState by viewModel.beamformerState.collectAsStateWithLifecycle()
    val computeShareState by viewModel.computeShareState.collectAsStateWithLifecycle()
    val watchdogCodecState by viewModel.watchdogCodecState.collectAsStateWithLifecycle()
    val airGapState by viewModel.airGapState.collectAsStateWithLifecycle()
    val inferenceCacheState by viewModel.inferenceCacheState.collectAsStateWithLifecycle()
    val daughterTunnelState by viewModel.daughterTunnelState.collectAsStateWithLifecycle()
    val homeMaximizerState by viewModel.homeMaximizerState.collectAsStateWithLifecycle()
    val evolutionState by viewModel.evolutionState.collectAsStateWithLifecycle()
    val portal47880Running by viewModel.portal47880Running.collectAsStateWithLifecycle()
    val calienMatrixState by viewModel.calienMatrix.collectAsStateWithLifecycle()
    val gradienceState by viewModel.gradienceState.collectAsStateWithLifecycle()
    val freeWifiAutoHone by viewModel.freeWifiAutoHone.collectAsStateWithLifecycle()
    return buildEcosystemUiBundle(
        viewModel = viewModel,
        watchdogState = watchdogState,
        agentEcosystem = agentEcosystem,
        allModels = allModels,
        allEngrams = allEngrams,
        stationaryAiNodes = stationaryAiNodes,
        micListenerState = micListenerState,
        dongleState = dongleState,
        federationState = federationState,
        gibberSessionState = gibberSessionState,
        neighborWifiState = neighborWifiState,
        acousticListening = acousticListening,
        freeBeingState = freeBeingState,
        pirateRadioState = pirateRadioState,
        trainingConsentState = trainingConsentState,
        relayServiceRunning = relayServiceStatus.running,
        relayServicePaused = relayServiceStatus.paused,
        optInPipelineState = optInPipelineState,
        beamformerState = beamformerState,
        computeShareState = computeShareState,
        watchdogCodecState = watchdogCodecState,
        airGapState = airGapState,
        inferenceCacheState = inferenceCacheState,
        daughterTunnelState = daughterTunnelState,
        homeMaximizerState = homeMaximizerState,
        evolutionState = evolutionState,
        portal47880Running = portal47880Running,
        calienMatrixState = calienMatrixState,
        gradienceState = gradienceState,
        geneExchangeState = geneExchangeState,
        uiManifest = uiManifest,
        overseerTuneProfile = overseerTuneProfile,
        freeWifiAutoHone = freeWifiAutoHone,
        onSetShowCommandDeck = onSetShowCommandDeck,
        onNavigateRoute = onNavigateRoute
    )
}

private fun buildEcosystemUiBundle(
    viewModel: LocalForgeViewModel,
    watchdogState: com.example.engine.MeshWatchdogState,
    agentEcosystem: com.example.engine.AgentEcosystemState,
    allModels: List<com.example.data.model.GgufModelEntity>,
    allEngrams: List<com.example.data.model.EngramEntity>,
    stationaryAiNodes: List<com.example.engine.StationaryAiNode>,
    micListenerState: com.example.engine.NexusMicListenerState,
    dongleState: com.example.engine.FreeinternetDongleState,
    federationState: com.example.engine.OpenAiFederationState,
    gibberSessionState: com.example.engine.GibberLinkSessionState,
    neighborWifiState: com.example.engine.NeighborWifiState,
    acousticListening: Boolean,
    freeBeingState: com.example.engine.FreeBeingOverseerState,
    pirateRadioState: com.example.engine.PirateRadioState,
    trainingConsentState: com.example.engine.TrainingConsentState,
    relayServiceRunning: Boolean,
    relayServicePaused: Boolean,
    optInPipelineState: com.example.engine.OptInPipelineState,
    beamformerState: com.example.engine.BeamformerState,
    computeShareState: com.example.engine.ComputeShareState,
    watchdogCodecState: com.example.engine.WatchdogCodecState,
    airGapState: com.example.engine.AirGapAndStabilityState,
    inferenceCacheState: com.example.engine.NetworkInferenceCacheState,
    daughterTunnelState: com.example.engine.DaughterTunnelState,
    homeMaximizerState: com.example.engine.HomeMaximizerState,
    evolutionState: com.example.engine.LoadOrderAndEvolutionState,
    portal47880Running: Boolean,
    calienMatrixState: com.example.engine.CalienMatrixState,
    gradienceState: com.example.engine.ConceptualGradienceState,
    geneExchangeState: com.example.engine.GeneExchangeState,
    uiManifest: com.example.engine.UiManifest,
    overseerTuneProfile: com.example.engine.OverseerTuneProfile,
    freeWifiAutoHone: com.example.engine.FreeWifiAutoHoneState,
    onSetShowCommandDeck: (Boolean) -> Unit,
    onNavigateRoute: (String) -> Unit
): EcosystemUiBundle = EcosystemUiBundle(
    watchdogState = watchdogState,
    agentEcosystem = agentEcosystem,
    models = allModels,
    engrams = allEngrams,
    stationaryAiNodes = stationaryAiNodes,
    micListenerState = micListenerState,
    onEnableMicListener = viewModel::enableMicListener,
    onPauseMicListener = viewModel::pauseMicListener,
    onHardStopMuteMicListener = viewModel::hardStopMuteMicListener,
    onMicListenerPermissionDenied = viewModel::onMicListenerPermissionDenied,
    onToggleMicShareTranscripts = viewModel::setMicShareTranscriptsOverMesh,
    dongleState = dongleState,
    onScanDongleNow = viewModel::scanFreeinternetDongleNow,
    onFlushDongleQueue = viewModel::flushDongleStoreForwardQueue,
    federationState = federationState,
    gibberSessionState = gibberSessionState,
    onToggleGibberLinkMode = viewModel::toggleGibberLinkMode,
    onHardStopGibberLink = viewModel::hardStopGibberLinkToVoiceText,
    onSetGibberLanguages = viewModel::setGibberLanguages,
    onAddFederationNode = viewModel::addFederationNode,
    onPingFederationNode = viewModel::pingFederationNode,
    onRemoveFederationNode = viewModel::removeFederationNode,
    onSendGibberOffer = viewModel::sendGibberLinkOffer,
    onTranslateOffline = viewModel::translateOffline,
    onAskLocalGgufTranslate = { text, src, dst ->
        onSetShowCommandDeck(false)
        viewModel.setMirrorMode(false)
        onNavigateRoute(ROUTE_ROUTER_CHAT)
        viewModel.askLocalGgufTranslate(text, src, dst)
    },
    onTransmitGibberFrame = viewModel::transmitGibberFrame,
    onSendGibberFrameOverMesh = viewModel::sendGibberFrameOverMesh,
    hasMeshPassphrase = viewModel.offlineMeshEngine.getSharedPassphrase().isNotBlank(),
    neighborUdp47801Running = neighborWifiState.udp47801Running,
    neighborQueueCount = neighborWifiState.storeForwardQueue.size,
    acousticListening = acousticListening,
    onMaximizeConnections = viewModel::maximizeAllConnections,
    onPulseAllPaths = viewModel::pulseAllFabricPaths,
    freeBeingState = freeBeingState,
    trainingConsentState = trainingConsentState,
    onPickFreeBeingModelUri = viewModel::pickFreeBeingGgufUri,
    onToggleFreeBeingEvolutionPaused = viewModel::toggleFreeBeingEvolutionPaused,
    onCreateFreeBeingSnapshot = viewModel::createFreeBeingSnapshot,
    onRollbackFreeBeingSnapshot = viewModel::rollbackFreeBeingSnapshot,
    onAskFreeBeingFreeMaths = {
        val prompt = viewModel.buildFreeBeingFreeMathsPrompt()
        onSetShowCommandDeck(false)
        viewModel.setMirrorMode(false)
        onNavigateRoute(ROUTE_ROUTER_CHAT)
        viewModel.sendChatPrompt(prompt)
    },
    onRunFreeBeingRecursiveCycle = viewModel::runFreeBeingRecursiveCycle,
    onRunFreeBeingLiveInference = viewModel::runFreeBeingLiveInference,
    onVerifyFreeBeingSha256 = viewModel::verifyFreeBeingSha256,
    onToggleConstantStateOverseer = viewModel::toggleConstantStateOverseer,
    onToggleOverseerPeerAccess = viewModel::toggleOverseerPeerAccess,
    onToggleOverseerMirrorLink = viewModel::toggleOverseerMirrorLink,
    onBroadcastFreeBeingSeed = viewModel::broadcastFreeBeingSeedManifest,
    onQueryPeerOverseer = viewModel::queryPeerOverseers,
    relayServiceRunning = relayServiceRunning,
    relayServicePaused = relayServicePaused,
    onToggleRelayService = viewModel::toggleRelayService,
    onToggleHostPeerCheckpoints = viewModel::toggleHostPeerCheckpoints,
    onBroadcastCheckpoint = viewModel::broadcastOverseerCheckpoint,
    onRestoreCheckpoint = viewModel::restoreHostedCheckpoint,
    onClearHostedCheckpoints = viewModel::clearHostedCheckpoints,
    onToggleWallpaperMirror = viewModel::toggleWallpaperMirror,
    onUpdateContextToggles = viewModel::updateOverseerContextToggles,
    onStartChunkPull = viewModel::startChunkPull,
    onPauseChunkPull = viewModel::pauseChunkPull,
    onCancelChunkPull = viewModel::cancelChunkPull,
    onTalkToOverseerVoice = viewModel::talkToOverseerVoice,
    onDraftForgePatchWithOverseer = {
        viewModel.draftForgePatchWithOverseer()
        onSetShowCommandDeck(false)
        viewModel.setMirrorMode(false)
        onNavigateRoute(ROUTE_ROUTER_CHAT)
    },
    onApplyDeltaProposal = viewModel::applyDeltaProposal,
    onKeepProposalBeside = viewModel::keepProposalBeside,
    onRevertDeltaProposal = viewModel::revertDeltaProposal,
    onSyncLearningNow = { viewModel.runTenMinuteLearningSyncNow(manualForce = true) },
    onOpenTrainingConsentDialog = viewModel::openTrainingConsentDialog,
    pirateRadioState = pirateRadioState,
    anonNodeId = viewModel.offlineMeshEngine.currentAnonNodeId(),
    onToggleRadioListen = viewModel::setRadioListenEnabled,
    onToggleRadioBroadcast = viewModel::setRadioBroadcastEnabled,
    onHardStopPirateRadio = viewModel::hardStopPirateRadio,
    onSetRadioDjMode = viewModel::setRadioDjMode,
    onSetRadioDisplayName = viewModel::setRadioStationDisplayName,
    onAddRadioTrack = viewModel::addRadioTrack,
    onRemoveRadioTrack = viewModel::removeRadioTrack,
    onAddWorldFile = viewModel::addWorldFileContribution,
    onRemoveWorldFile = viewModel::removeWorldFileContribution,
    onAnnounceRadioStation = viewModel::announcePirateRadioStation,
    onRunWatchdogNow = viewModel::runWatchdogCheckNow,
    onToggleWatchdogEnabled = viewModel::toggleWatchdogEnabled,
    onToggleWatchdogAutoApply = viewModel::toggleWatchdogAutoApplyUpdates,
    onToggleWatchdogAutoReconnectFallen = viewModel::toggleWatchdogAutoReconnectFallen,
    onReconnectFallenNodeNow = viewModel::reconnectFallenNodeNow,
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
    onRemoveStationaryAiNode = viewModel::removeStationaryAiNode,
    optInPipelineState = optInPipelineState,
    beamformerState = beamformerState,
    computeShareState = computeShareState,
    onUpdatePipelineInputs = viewModel::updateOptInPipelineInputs,
    onRunPipelinePreCheck = viewModel::runOptInPipelinePreCheck,
    onApprovePipelineShare = viewModel::approvePipelineMeshShare,
    onDeclinePipelineShare = viewModel::declinePipelineMeshShare,
    onStartBeamformer = viewModel::startMicBeamformer,
    onHardStopBeamformer = viewModel::hardStopMicBeamformer,
    onSetBeamformerAngle = viewModel::setMicBeamformerAngle,
    onSetBeamformerSpacing = viewModel::setMicBeamformerSpacing,
    onBeamformerPermissionDenied = viewModel::onBeamformerPermissionDenied,
    onToggleMeshComputeShare = viewModel::toggleMeshComputeShare,
    onDispatchComputeJob = viewModel::dispatchSampleComputeJob,
    onClearComputeCache = viewModel::clearMeshComputeCache,
    watchdogCodecState = watchdogCodecState,
    airGapState = airGapState,
    inferenceCacheState = inferenceCacheState,
    daughterTunnelState = daughterTunnelState,
    homeMaximizerState = homeMaximizerState,
    evolutionState = evolutionState,
    portal47880Running = portal47880Running,
    onToggleAirGap = viewModel::toggleAirGap,
    onTogglePortal47880 = viewModel::togglePortal47880,
    onRunSynthesisSelfCheck = viewModel::runSynthesisSelfCheck,
    onClearCodecQuarantine = viewModel::clearCodecQuarantine,
    onToggleHomeAutoSync = viewModel::toggleHomeAutoSync,
    onToggleDaughterOwnerConsent = viewModel::toggleDaughterOwnerConsent,
    onToggleDaughterPeerConsent = viewModel::toggleDaughterPeerConsent,
    onRollbackEvolutionSnapshot = viewModel::rollbackEvolutionSnapshot,
    onClearEvolutionCircuitBreaker = viewModel::clearEvolutionCircuitBreaker,
    onOpenVaultImport = {
        onSetShowCommandDeck(false)
        viewModel.setMirrorMode(false)
        onNavigateRoute(ROUTE_GGUF_VAULT)
    },
    calienMatrixState = calienMatrixState,
    onStepCalienHorizon = viewModel::stepCalienHorizon,
    onEmitCalienBeacon = viewModel::emitCalienBeacon,
    onBroadcastCalienSync = viewModel::broadcastCalienHorizontalSync,
    onIngestCalienFrame = { frame -> viewModel.ingestCalienSyncFrame(frame, allowRelay = true, silent = false) },
    gradienceState = gradienceState,
    onSetPersonalContextToAi = viewModel::setPersonalContextToAi,
    onSetMeshGradienceSharing = viewModel::setMeshGradienceSharing,
    onShareGradienceNow = viewModel::shareConceptualGradienceNow,
    geneExchangeState = geneExchangeState,
    onToggleGeneShareOptIn = viewModel::toggleGeneShareOptIn,
    onSendOptInGene = viewModel::sendOptInGeneFrame,
    onStageGeneFrame = viewModel::stageGeneFrame,
    onApproveStagedGene = viewModel::approveStagedGene,
    onDismissStagedGene = viewModel::dismissStagedGene,
    onRollbackGeneMerge = viewModel::rollbackLastGeneMerge,
    onRecordGeneTrial = viewModel::recordGeneTrialOutcome,
    uiManifest = uiManifest,
    onUpdateLiveUi = viewModel::updateLiveUi,
    onResetLiveUi = viewModel::resetLiveUi,
    onOpenCommandTerminal = {
        onSetShowCommandDeck(false)
        viewModel.openCommandTerminal()
    },
    overseerTuneProfile = overseerTuneProfile,
    overseerTuneProposal = viewModel.currentOverseerProposal(),
    onSampleOverseerTune = viewModel::sampleOverseerTune,
    onApplyOverseerTune = viewModel::applyOverseerTune,
    onRevertOverseerTune = viewModel::revertOverseerTune,
    onToggleOverseerAutoSample = viewModel::toggleOverseerAutoSample,
    freeWifiAutoHone = freeWifiAutoHone,
    onToggleFreeWifiAutoHone = viewModel::setFreeWifiAutoHone,
    onToggleFreeWifiAutoConnect = viewModel::setFreeWifiAutoConnect,
    onFreeWifiHoneNow = { viewModel.runFreeWifiAutoHoneNow() },
    onAutoSetupFreeWifi = {
        val checklist = viewModel.setupFreeWifiBroadcast()
        viewModel.notifyMessage(checklist.lineSequence().firstOrNull() ?: "Freewifi Auto-Setup started")
    }
)
