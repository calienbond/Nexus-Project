package com.example.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.LocalForgeDatabase
import com.example.data.local.LocalForgeRepository
import com.example.data.local.NcmStateStore
import com.example.data.local.ProductBackupManager
import com.example.data.local.ProductBackupSnapshot
import com.example.data.local.VersionIterationInfo
import com.example.data.model.CatalogGgufModel
import com.example.data.model.ChatMessageEntity
import com.example.data.model.EngramDomain
import com.example.data.model.EngramEntity
import com.example.data.model.ForgeProjectEntity
import com.example.data.model.GgufModelEntity
import com.example.data.model.ModelRole
import com.example.data.model.ProjectTarget
import com.example.data.model.RoutingMode
import com.example.engine.AcousticBand
import com.example.engine.AcousticModemEngine
import com.example.engine.AcousticModemState
import com.example.engine.BlackboardEntry
import com.example.engine.ContextChainEngine
import com.example.engine.DeviceThermalGovernor
import com.example.engine.DistanceLabState
import com.example.engine.DistanceResonanceLab
import com.example.engine.EmergentSpeakConfig
import com.example.engine.EmergentSpeechDirector
import com.example.engine.EngineStatus
import com.example.engine.EngramEngine
import com.example.engine.FieldSensorBridge
import com.example.engine.FieldSensorSnapshot
import com.example.engine.GgufDownloadManager
import com.example.engine.GgufEngineManager
import com.example.engine.GgufInspectionResult
import com.example.engine.GgufMetadataParser
import com.example.engine.GgufTaskRouter
import com.example.engine.HarmonicAudioEngine
import com.example.engine.HarmonyPreset
import com.example.engine.HarmonySynthState
import com.example.engine.LocalForgeNotificationHelper
import com.example.engine.MmprojRegistry
import com.example.engine.MmprojVisionSlot
import com.example.engine.NcmCouplingEngine
import com.example.engine.NcmState
import com.example.engine.NexusFootprintEngine
import com.example.engine.NexusState
import com.example.engine.OfflineMathEngine
import com.example.engine.OfflineMeshEngine
import com.example.engine.OfflineMeshState
import com.example.engine.PromptTurn
import com.example.engine.RamTelemetry
import com.example.engine.RelayDistancePreset
import com.example.engine.ScalarCouplingBus
import com.example.engine.SelfTuningEngine
import com.example.engine.SelfTuningState
import com.example.engine.SharedBlackboard
import com.example.engine.TankTuningProfile
import com.example.engine.ThermalThrottleProfile
import com.example.engine.TransferProgress
import com.example.engine.VesselStateBridge
import com.example.engine.VesselWallpaperState
import com.example.engine.VisionBackendRegistry
import com.example.engine.VoiceChannelEngine
import com.example.engine.VoiceChannelState
import com.example.engine.VoiceModPreset
import com.example.engine.VoicePersonaChannel
import com.example.forge.AttachedDocumentSummary
import com.example.forge.AttachedImageSummary
import com.example.forge.CodeBlockExtractor
import com.example.forge.ExtractedFilePatch
import com.example.forge.GrantedFolderState
import com.example.forge.LocalImageHelper
import com.example.forge.PatchRollbackManager
import com.example.forge.PatchRollbackSnapshot
import com.example.forge.PhoneFolderBridge
import com.example.forge.RepoQuantLevel
import com.example.forge.ToroidalRepoSlicer
import com.example.forge.ToroidalRingState
import com.example.forge.ToroidalSliceConfig
import com.example.forge.UniversalIngestEngine
import com.example.forge.VisualCategory
import com.example.forge.VisualMatch
import com.example.forge.VisualMemoryEngine
import com.example.forge.VisualSignature
import com.example.forge.VisualSpecimen
import com.example.forge.WorkspaceFileNode
import com.example.forge.WorkspaceManager
import kotlinx.coroutines.delay
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.OutputStream
import java.util.UUID

data class StreamingChatState(
    val isActive: Boolean = false,
    val phaseLabel: String = "",
    val roleKey: String = ModelRole.MAIN.key,
    val modelName: String = "",
    val routeNote: String = "",
    val accumulatedRaw: String = "",
    val tokensPerSec: Float = 0f
)

data class ForgeAiSessionState(
    val isRunning: Boolean = false,
    val phaseLabel: String = "",
    val reasoningPlan: String = "",
    val coderOutput: String = "",
    val extractedPatches: List<ExtractedFilePatch> = emptyList(),
    val tokensPerSec: Float = 0f
)

class LocalForgeViewModel(application: Application) : AndroidViewModel(application) {

    private val db = LocalForgeDatabase.getInstance(application)
    private val repository = LocalForgeRepository(db)
    private val ncmStore = NcmStateStore(application)
    val engineManager = GgufEngineManager(application)
    val downloadManager = GgufDownloadManager(application)
    val workspaceManager = WorkspaceManager(application)
    val harmonicAudioEngine = HarmonicAudioEngine()
    val voiceChannelEngine = VoiceChannelEngine(application)
    val fieldSensorBridge = FieldSensorBridge(application)
    val acousticModemEngine = AcousticModemEngine(application)
    val offlineMeshEngine = OfflineMeshEngine()
    val hardwareMeshTelemetry = com.example.engine.HardwareMeshTelemetry(application)
    val neighborWifiEngine = com.example.engine.NexusNeighborWifiEngine(
        context = application,
        localPeerId = offlineMeshEngine.state.value.localPeerId.ifBlank { "nexus_local" }
    )
    val meshWebRtcEngine = com.example.engine.MeshWebRtcEngine(
        context = application,
        localPeerId = offlineMeshEngine.state.value.localPeerId.ifBlank { "nexus_local" },
        localLabelProvider = { _commsState.value.localDisplayName.ifBlank { "Nexus Node" } },
        onSendSignalDatagram = { rawJson, targetIp ->
            neighborWifiEngine.sendRawSignalingBlocking(rawJson, targetIp)
        }
    )
    val nexusMicListenerEngine = com.example.engine.NexusMicListenerEngine(
        context = application,
        nodeIdProvider = { offlineMeshEngine.state.value.localPeerId.ifBlank { "nexus_local" } },
        onTranscriptAccepted = { entry -> handleLocalHeardTranscript(entry) }
    )
    val micListenerState: StateFlow<com.example.engine.NexusMicListenerState> = nexusMicListenerEngine.state
    @Volatile
    private var deviceIdentity: com.example.engine.DeviceSigningIdentity? = null
    private val _optInPipelineState = MutableStateFlow(com.example.engine.OptInPipelineState())
    val optInPipelineState: StateFlow<com.example.engine.OptInPipelineState> = _optInPipelineState.asStateFlow()
    private val _computeShareState = MutableStateFlow(com.example.engine.ComputeShareState())
    val computeShareState: StateFlow<com.example.engine.ComputeShareState> = _computeShareState.asStateFlow()
    private val _watchdogCodecState = MutableStateFlow(com.example.engine.WatchdogCodecState())
    val watchdogCodecState: StateFlow<com.example.engine.WatchdogCodecState> = _watchdogCodecState.asStateFlow()
    private val _airGapState = MutableStateFlow(com.example.engine.AirGapAndStabilityState())
    val airGapState: StateFlow<com.example.engine.AirGapAndStabilityState> = _airGapState.asStateFlow()
    private val _inferenceCacheState = MutableStateFlow(com.example.engine.NetworkInferenceCacheState())
    val inferenceCacheState: StateFlow<com.example.engine.NetworkInferenceCacheState> = _inferenceCacheState.asStateFlow()
    private val _daughterTunnelState = MutableStateFlow(com.example.engine.DaughterTunnelState())
    val daughterTunnelState: StateFlow<com.example.engine.DaughterTunnelState> = _daughterTunnelState.asStateFlow()
    private val _homeMaximizerState = MutableStateFlow(com.example.engine.HomeMaximizerState())
    val homeMaximizerState: StateFlow<com.example.engine.HomeMaximizerState> = _homeMaximizerState.asStateFlow()
    private val _evolutionState = MutableStateFlow(com.example.engine.LoadOrderAndEvolutionState())
    val evolutionState: StateFlow<com.example.engine.LoadOrderAndEvolutionState> = _evolutionState.asStateFlow()
    private val _portal47880Running = MutableStateFlow(false)
    val portal47880Running: StateFlow<Boolean> = _portal47880Running.asStateFlow()
    private val _calienMatrix = MutableStateFlow(
        com.example.engine.NexusPersistentStateStore.loadCalienMatrix(application)
    )
    val calienMatrix: StateFlow<com.example.engine.CalienMatrixState> = _calienMatrix.asStateFlow()
    private val _gradienceState = MutableStateFlow(
        com.example.engine.NexusPersistentStateStore.loadGradiencePrefs(application)
    )
    val gradienceState: StateFlow<com.example.engine.ConceptualGradienceState> = _gradienceState.asStateFlow()
    private val vaultAndBenchmarkDelegate = VaultAndBenchmarkDelegate()
    private val fileMeshAndPortalDelegate = FileMeshAndPortalDelegate()
    private val localBrowserPortalServer = com.example.engine.LocalBrowserPortalServer(
        apkFileProvider = { fileMeshAndPortalDelegate.hostApkFile(application) },
        meshFileResolver = { sha -> fileMeshAndPortalDelegate.findLocalBySha(sha) },
        stagedMeshListProvider = { fileMeshAndPortalDelegate.state.value.files }
    ) {
        val snap = com.example.engine.ConnectivityFabricEngine.evaluate(
            com.example.engine.ConnectivityFabricInput(
                lan47470Running = meshState.value.isLanMeshRunning,
                lanPeerCount = meshState.value.peers.size,
                udp47801Running = neighborWifiState.value.udp47801Running,
                neighborPeerCount = neighborWifiState.value.peers.size,
                dongleJoined = dongleState.value.isJoined,
                portal47880Running = _portal47880Running.value,
                daughterTunnelLinked = _daughterTunnelState.value.ownerConsentApproved &&
                    _daughterTunnelState.value.peerConsentApproved,
                shellSyncReady = true,
                homePowerHostActive = _homeMaximizerState.value.dutyTier == com.example.engine.HostDutyTier.CHARGER_HOST,
                computeShareEnabled = _computeShareState.value.shareComputeEnabled,
                inferenceCacheEntries = _inferenceCacheState.value.entries.values.count { !it.tombstoned },
                pirateRadioActive = _pirateRadioState.value.broadcastEnabled || _pirateRadioState.value.listenEnabled,
                airGapped = _airGapState.value.airGap.airGapped
            )
        )
        val modSummary = _watchdogCodecState.value.quarantineLane.take(10).map {
            "${it.reason} (L${it.lamportSeq})"
        }
        com.example.engine.LocalBrowserPortalServer.PortalSnapshot(
            nodeFingerprint = deviceIdentity?.keyFingerprint ?: "local-init",
            activeTuneId = _daughterTunnelState.value.activeTune.profileId,
            airGapped = _airGapState.value.airGap.airGapped,
            fabricCount = snap.totalPathCount,
            activeFabricCount = snap.activePathCount,
            localModEventsSummary = modSummary
        )
    }
    val micArrayBeamformerEngine = com.example.engine.MicArrayBeamformerEngine(
        context = application,
        onSignalFrame = { _, bfState ->
            val cur = _optInPipelineState.value
            if (cur.inputs.micArrayEnabled || cur.inputs.sensorSignalEnabled) {
                _optInPipelineState.value = com.example.engine.OptInPipelineEngine.recordLocalSignal(
                    state = cur,
                    beamformerState = bfState,
                    sensorEnergy = fieldSensors.value.normalizedEnergy
                )
            }
        }
    )
    val beamformerState: StateFlow<com.example.engine.BeamformerState> = micArrayBeamformerEngine.state
    val freeinternetDongleEngine = com.example.engine.FreeinternetDongleEngine(
        context = application,
        nodeIdProvider = { offlineMeshEngine.state.value.localPeerId.ifBlank { "nexus_local" } },
        nodeLabelProvider = { com.example.engine.DongleLanSpec.BROADCAST_NETWORK_NAME },
        onPeerDiscovered = { dp ->
            offlineMeshEngine.mergeExternalPeer(
                com.example.engine.MeshPeer(
                    peerId = dp.peerId,
                    label = dp.label,
                    transport = dp.transportTag,
                    endpoint = dp.ipAddress,
                    nexusHash = _nexusState.value.fingerprintHash,
                    swarmOrderR = _distanceLab.value.swarm.orderR,
                    lastSeenMs = dp.lastSeenMs
                )
            )
        },
        onHeardReceived = { peerNodeId, heardText, senderIp ->
            viewModelScope.launch {
                if (!micListenerState.value.isMuted) {
                    nexusMicListenerEngine.recordRemoteHeard(peerNodeId, heardText)
                    feedHeardTranscriptIntoLocalContext(
                        nodeId = peerNodeId,
                        text = heardText,
                        source = "DONGLE_RX ($senderIp)",
                        entryTimestampMs = System.currentTimeMillis()
                    )
                }
            }
        },
        passphraseProvider = { offlineMeshEngine.getSharedPassphrase() },
        onGibberLinkReceived = { frame, senderIp ->
            viewModelScope.launch {
                handleIncomingGibberLinkFrame(frame, "DONGLE_LAN ($senderIp)")
            }
        }
    )
    val dongleState: StateFlow<com.example.engine.FreeinternetDongleState> = freeinternetDongleEngine.state

    private val federationFile = java.io.File(application.filesDir, com.example.engine.OpenAiFederationStore.FILE_NAME)
    private val _federationState = MutableStateFlow(
        com.example.engine.OpenAiFederationState(
            nodes = com.example.engine.OpenAiFederationStore.loadFromFile(federationFile)
        )
    )
    val federationState: StateFlow<com.example.engine.OpenAiFederationState> = _federationState.asStateFlow()

    private val gibberController = com.example.engine.GibberLinkSessionController()
    private val _gibberSessionState = MutableStateFlow(gibberController.state)
    val gibberSessionState: StateFlow<com.example.engine.GibberLinkSessionState> = _gibberSessionState.asStateFlow()
    private var gibberStartedAcousticRx: Boolean = false

    private val defaultSessionId = "primary_router_session"

    val harmonySynth: StateFlow<HarmonySynthState> = harmonicAudioEngine.state
    val voiceState: StateFlow<VoiceChannelState> = voiceChannelEngine.state
    val fieldSensors: StateFlow<FieldSensorSnapshot> = fieldSensorBridge.snapshot
    val acousticModem: StateFlow<AcousticModemState> = acousticModemEngine.state
    val meshState: StateFlow<OfflineMeshState> = offlineMeshEngine.state
    val hardwareTelemetry: StateFlow<com.example.engine.HardwareMeshSnapshot> = hardwareMeshTelemetry.snapshot
    val neighborWifiState: StateFlow<com.example.engine.NeighborWifiState> = neighborWifiEngine.state
    val meshRtcState: StateFlow<com.example.engine.MeshRtcCallState> = meshWebRtcEngine.state
    val rtcLocalVideoTrack = meshWebRtcEngine.localVideoTrack
    val rtcRemoteVideoTrack = meshWebRtcEngine.remoteVideoTrack

    private val _contextSpine = MutableStateFlow(com.example.engine.PersistentContextSpine())
    val contextSpine: StateFlow<com.example.engine.PersistentContextSpine> = _contextSpine.asStateFlow()

    private val _attachedImage = MutableStateFlow<AttachedImageSummary?>(null)
    val attachedImage: StateFlow<AttachedImageSummary?> = _attachedImage.asStateFlow()

    private val _attachedDocument = MutableStateFlow<AttachedDocumentSummary?>(null)
    val attachedDocument: StateFlow<AttachedDocumentSummary?> = _attachedDocument.asStateFlow()

    private val _visualSpecimens = MutableStateFlow<List<VisualSpecimen>>(emptyList())
    val visualSpecimens: StateFlow<List<VisualSpecimen>> = _visualSpecimens.asStateFlow()

    private val _labImage = MutableStateFlow<AttachedImageSummary?>(null)
    val labImage: StateFlow<AttachedImageSummary?> = _labImage.asStateFlow()

    private val _labSignature = MutableStateFlow<VisualSignature?>(null)
    val labSignature: StateFlow<VisualSignature?> = _labSignature.asStateFlow()

    private val _labMatches = MutableStateFlow<List<VisualMatch>>(emptyList())
    val labMatches: StateFlow<List<VisualMatch>> = _labMatches.asStateFlow()

    private val _mmprojSlot = MutableStateFlow<MmprojVisionSlot?>(null)
    val mmprojSlot: StateFlow<MmprojVisionSlot?> = _mmprojSlot.asStateFlow()

    private val _selfTuning = MutableStateFlow(SelfTuningState())
    val selfTuning: StateFlow<SelfTuningState> = _selfTuning.asStateFlow()

    private val _blackboard = MutableStateFlow<List<BlackboardEntry>>(emptyList())
    val blackboard: StateFlow<List<BlackboardEntry>> = _blackboard.asStateFlow()

    private val _thermalProfile = MutableStateFlow(ThermalThrottleProfile())
    val thermalProfile: StateFlow<ThermalThrottleProfile> = _thermalProfile.asStateFlow()

    private val _distanceLab = MutableStateFlow(DistanceLabState())
    val distanceLab: StateFlow<DistanceLabState> = _distanceLab.asStateFlow()

    private val _latestRollback = MutableStateFlow<PatchRollbackSnapshot?>(null)
    val latestRollback: StateFlow<PatchRollbackSnapshot?> = _latestRollback.asStateFlow()

    private val _lastChainSummary = MutableStateFlow("Context Chain ready")
    val lastChainSummary: StateFlow<String> = _lastChainSummary.asStateFlow()

    private val _emergentSpeak = MutableStateFlow(EmergentSpeakConfig())
    val emergentSpeak: StateFlow<EmergentSpeakConfig> = _emergentSpeak.asStateFlow()

    private val _grantedFolder = MutableStateFlow(GrantedFolderState())
    val grantedFolder: StateFlow<GrantedFolderState> = _grantedFolder.asStateFlow()

    private val _liveActivityLog = MutableStateFlow<List<String>>(emptyList())
    val liveActivityLog: StateFlow<List<String>> = _liveActivityLog.asStateFlow()

    private val _nexusState = MutableStateFlow(NexusState())
    val nexusState: StateFlow<NexusState> = _nexusState.asStateFlow()

    private val _freedomControls = MutableStateFlow(com.example.engine.FreedomControlsState())
    val freedomControls: StateFlow<com.example.engine.FreedomControlsState> = _freedomControls.asStateFlow()

    private val _customEquations = MutableStateFlow(com.example.engine.CustomTuningEquations())
    val customEquations: StateFlow<com.example.engine.CustomTuningEquations> = _customEquations.asStateFlow()

    private val _allowExtendedResponses = MutableStateFlow(false)
    val allowExtendedResponses: StateFlow<Boolean> = _allowExtendedResponses.asStateFlow()

    private val _commsState = MutableStateFlow(com.example.engine.OfflineCommsState())
    val commsState: StateFlow<com.example.engine.OfflineCommsState> = _commsState.asStateFlow()

    private val _ringState = MutableStateFlow(com.example.engine.PeerRingState())
    val ringState: StateFlow<com.example.engine.PeerRingState> = _ringState.asStateFlow()

    private val _overseerState = MutableStateFlow(com.example.engine.UpgradeOverseerState())
    val overseerState: StateFlow<com.example.engine.UpgradeOverseerState> = _overseerState.asStateFlow()

    private val _watchdogState = MutableStateFlow(com.example.engine.MeshWatchdogState())
    val watchdogState: StateFlow<com.example.engine.MeshWatchdogState> = _watchdogState.asStateFlow()

    private val _agentEcosystem = MutableStateFlow(com.example.engine.AgentEcosystemState())
    val agentEcosystem: StateFlow<com.example.engine.AgentEcosystemState> = _agentEcosystem.asStateFlow()

    private val _stationaryAiNodes = MutableStateFlow<List<com.example.engine.StationaryAiNode>>(emptyList())
    val stationaryAiNodes: StateFlow<List<com.example.engine.StationaryAiNode>> = _stationaryAiNodes.asStateFlow()

    private val _freeBeingState = MutableStateFlow(com.example.engine.FreeBeingOverseerState())
    val freeBeingState: StateFlow<com.example.engine.FreeBeingOverseerState> = _freeBeingState.asStateFlow()
    private val _freeWifiAutoHone = MutableStateFlow(com.example.engine.FreeWifiAutoHoneState())
    val freeWifiAutoHone: StateFlow<com.example.engine.FreeWifiAutoHoneState> = _freeWifiAutoHone.asStateFlow()
    private val incomingChunkBytes = java.util.concurrent.ConcurrentHashMap<Int, ByteArray>()

    private val _pirateRadioState = MutableStateFlow(com.example.engine.PirateRadioState())
    val pirateRadioState: StateFlow<com.example.engine.PirateRadioState> = _pirateRadioState.asStateFlow()

    private val _trainingConsentState = MutableStateFlow(com.example.engine.TrainingConsentState())
    val trainingConsentState: StateFlow<com.example.engine.TrainingConsentState> = _trainingConsentState.asStateFlow()

    private val _showTrainingConsentDialog = MutableStateFlow(false)
    val showTrainingConsentDialog: StateFlow<Boolean> = _showTrainingConsentDialog.asStateFlow()

    private var watchdogJob: Job? = null
    private var learningSyncJob: Job? = null

    val lastAutoTuneProfile: StateFlow<com.example.engine.DeviceAutoTuneProfile?> = engineManager.lastAutoTuneProfile

    val ncmState: StateFlow<NcmState> = ncmStore.state.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = NcmState()
    )

    val models: StateFlow<List<GgufModelEntity>> = repository.models.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val chatMessages: StateFlow<List<ChatMessageEntity>> = repository.observeMessages(defaultSessionId).stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val projects: StateFlow<List<ForgeProjectEntity>> = repository.projects.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val engrams: StateFlow<List<EngramEntity>> = repository.engrams.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    private val _autoContextEnabled = MutableStateFlow(true)
    val autoContextEnabled: StateFlow<Boolean> = _autoContextEnabled.asStateFlow()

    private val _isConsolidatingEngrams = MutableStateFlow(false)
    val isConsolidatingEngrams: StateFlow<Boolean> = _isConsolidatingEngrams.asStateFlow()

    val engineStatus: StateFlow<EngineStatus> = engineManager.status
    val ramTelemetry: StateFlow<RamTelemetry> = engineManager.ramTelemetry
    val transfers: StateFlow<Map<String, TransferProgress>> = downloadManager.transfers

    private val _darkTheme = MutableStateFlow(true)
    val darkTheme: StateFlow<Boolean> = _darkTheme.asStateFlow()

    private val _mirrorMode = MutableStateFlow(false)
    val mirrorMode: StateFlow<Boolean> = _mirrorMode.asStateFlow()

    private val _routingMode = MutableStateFlow(RoutingMode.AUTO)
    val routingMode: StateFlow<RoutingMode> = _routingMode.asStateFlow()

    private val _streamingChat = MutableStateFlow(StreamingChatState())
    val streamingChat: StateFlow<StreamingChatState> = _streamingChat.asStateFlow()

    // App Forge Workspace State
    private val _selectedProjectId = MutableStateFlow<String?>(null)
    val selectedProjectId: StateFlow<String?> = _selectedProjectId.asStateFlow()

    private val _workspaceFiles = MutableStateFlow<List<WorkspaceFileNode>>(emptyList())
    val workspaceFiles: StateFlow<List<WorkspaceFileNode>> = _workspaceFiles.asStateFlow()

    private val _selectedFilePath = MutableStateFlow<String?>(null)
    val selectedFilePath: StateFlow<String?> = _selectedFilePath.asStateFlow()

    private val _editorContent = MutableStateFlow("")
    val editorContent: StateFlow<String> = _editorContent.asStateFlow()

    private val _editorDirty = MutableStateFlow(false)
    val editorDirty: StateFlow<Boolean> = _editorDirty.asStateFlow()

    private val _previewHtml = MutableStateFlow("")
    val previewHtml: StateFlow<String> = _previewHtml.asStateFlow()

    private val _forgeAi = MutableStateFlow(ForgeAiSessionState())
    val forgeAi: StateFlow<ForgeAiSessionState> = _forgeAi.asStateFlow()

    private val _toroidalConfig = MutableStateFlow(ToroidalSliceConfig())
    val toroidalConfig: StateFlow<ToroidalSliceConfig> = _toroidalConfig.asStateFlow()

    private val _toroidalRing = MutableStateFlow(ToroidalRingState())
    val toroidalRing: StateFlow<ToroidalRingState> = _toroidalRing.asStateFlow()

    private val _iterations = MutableStateFlow<List<VersionIterationInfo>>(emptyList())
    val iterations: StateFlow<List<VersionIterationInfo>> = _iterations.asStateFlow()

    private val _snackbars = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val snackbars: SharedFlow<String> = _snackbars.asSharedFlow()

    private val _agentNavigationEvents = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val agentNavigationEvents: SharedFlow<String> = _agentNavigationEvents.asSharedFlow()

    private val terminalAndUiDelegate = TerminalAndUiDelegate()
    val uiManifest: StateFlow<com.example.engine.UiManifest> = terminalAndUiDelegate.uiManifest
    val geneExchangeState: StateFlow<com.example.engine.GeneExchangeState> = terminalAndUiDelegate.geneExchange
    val genes: StateFlow<List<com.example.engine.NexusGene>> = terminalAndUiDelegate.genes
    val overseerTuneProfile: StateFlow<com.example.engine.OverseerTuneProfile> = terminalAndUiDelegate.overseerTune
    val terminalHistory: StateFlow<List<String>> = terminalAndUiDelegate.terminalHistory
    val lastUniversalPlan: StateFlow<com.example.engine.UniversalAutoTunePlan?> = engineManager.lastUniversalPlan
    val lastLoadedRungLabel: StateFlow<String?> = engineManager.lastLoadedRungLabel
    val fileMeshState: StateFlow<com.example.engine.UniversalFileMeshState> = fileMeshAndPortalDelegate.state
    val wifiApkUrl: StateFlow<String?> = fileMeshAndPortalDelegate.wifiApkUrl
    val benchmarkState: StateFlow<VaultBenchmarkState> = vaultAndBenchmarkDelegate.benchmarkState
    val shardSets: StateFlow<List<com.example.engine.ShardSetStatus>> = vaultAndBenchmarkDelegate.shardSets

    private var activeGenerationJob: Job? = null

    init {
        ensureDefaultStarterProject()
        refreshIterations(autoSeedIfEmpty = true)
        refreshThermalProfile()
        neighborWifiEngine.setSignalingListener { rawJson, senderIp ->
            meshWebRtcEngine.handleIncomingRawDatagram(rawJson, senderIp)
        }
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            _visualSpecimens.value = VisualMemoryEngine.loadSpecimens(ctx)
            _mmprojSlot.value = MmprojRegistry.load(ctx)
            _blackboard.value = SharedBlackboard.load(ctx)
            _grantedFolder.value = PhoneFolderBridge.load(ctx)
            val loadedPairs = DistanceResonanceLab.loadPairs(ctx)
            _distanceLab.value = _distanceLab.value.copy(pairs = loadedPairs)
            _nexusState.value = NexusFootprintEngine.load(ctx)
            _contextSpine.value = com.example.engine.RecursiveTurnPipeline.load(ctx)
            _customEquations.value = com.example.engine.CustomEquationTuner.load(ctx)
            _commsState.value = com.example.engine.OfflineCommsEngine.load(ctx)
            _ringState.value = com.example.engine.PeerRingComputeEngine.load(ctx)
            val savedBaseline = com.example.engine.UpgradeOverseerEngine.loadBaseline(ctx)
            _overseerState.value = com.example.engine.UpgradeOverseerState(
                baseline = savedBaseline,
                lastVerdictNote = "Baseline pinned (${savedBaseline.versionLabel}) — staged upgrades review beside baseline."
            )
            _watchdogState.value = com.example.engine.MeshWatchdogEngine.loadPrefs(ctx)
            _agentEcosystem.value = com.example.engine.AgentEcosystemState(
                permissionsByRole = com.example.engine.AgentActionBridge.loadPermissions(ctx),
                actionLog = com.example.engine.AgentActionBridge.loadActionLog(ctx)
            )
            _stationaryAiNodes.value = com.example.engine.AiStationaryNodeRegistry.load(ctx)
            _freeBeingState.value = com.example.engine.FreeBeingOverseerEngine.load(ctx)
            _freeWifiAutoHone.value = com.example.engine.FreeWifiAutoHoneEngine.load(ctx)
            _pirateRadioState.value = com.example.engine.PirateRadioEngine.load(ctx)
            val loadedUi = terminalAndUiDelegate.loadPersisted(ctx)
            _darkTheme.value = loadedUi.themeMode != "light"
            val loadedMesh = fileMeshAndPortalDelegate.loadPersisted(ctx)
            vaultAndBenchmarkDelegate.loadPersisted(ctx)
            vaultAndBenchmarkDelegate.refreshShardSets(loadedMesh.files)
            engineManager.setOverseerTuneProfile(terminalAndUiDelegate.overseerTune.value)
            engineManager.setThermalLevel(_thermalProfile.value.level)
            fileMeshAndPortalDelegate.startAutoSyncLoop(
                context = ctx,
                scope = viewModelScope,
                isAllowedToSync = { meshState.value.isLanMeshRunning && !_airGapState.value.airGap.airGapped },
                selfAnonIdProvider = { offlineMeshEngine.currentAnonNodeId() },
                sendFrame = { frame -> offlineMeshEngine.sendFileMeshFrame(frame) }
            )
            // Periodic Overseer telemetry sampling loop (reversible proposals only — never silently applies)
            viewModelScope.launch(Dispatchers.IO) {
                while (true) {
                    val intervalSec = terminalAndUiDelegate.overseerTune.value.autoSampleIntervalSec.coerceIn(10, 300)
                    kotlinx.coroutines.delay(intervalSec * 1_000L)
                    if (terminalAndUiDelegate.overseerTune.value.autoSampleEnabled) {
                        val sample = com.example.engine.OverseerDeviceSample(
                            availableRamMb = ramTelemetry.value.availableMb.toInt(),
                            thermalLevel = _thermalProfile.value.level.name,
                            avgTokPerSec = _selfTuning.value.avgTokensPerSec,
                            geneWinRate = currentGeneWinRate(),
                            meshPeerCount = meshState.value.peers.size,
                            airGapped = _airGapState.value.airGap.airGapped
                        )
                        val next = terminalAndUiDelegate.observeDeviceSample(ctx, sample)
                        engineManager.setOverseerTuneProfile(next)
                        engineManager.setThermalLevel(_thermalProfile.value.level)
                    }
                }
            }
            // Periodic Freewifi Auto-Hone & Auto-Connect loop (yields immediately when Air-Gap is ON)
            viewModelScope.launch(Dispatchers.IO) {
                while (true) {
                    val intervalSec = _freeWifiAutoHone.value.honeIntervalSec.coerceIn(5, 120)
                    kotlinx.coroutines.delay(intervalSec * 1_000L)
                    val cur = _freeWifiAutoHone.value
                    if (cur.autoHoneEnabled) {
                        val airGapped = _airGapState.value.airGap.airGapped
                        val next = com.example.engine.FreeWifiAutoHoneEngine.evaluateHoneTick(
                            current = cur,
                            neighborPeers = neighborWifiState.value.peers,
                            lanPeers = meshState.value.peers,
                            airGapped = airGapped
                        )
                        _freeWifiAutoHone.value = next
                        com.example.engine.FreeWifiAutoHoneEngine.save(ctx, next)
                        if (!airGapped && next.autoConnectEnabled) {
                            if (!neighborWifiEngine.state.value.udp47801Running) {
                                neighborWifiEngine.startUdp47801()
                            }
                            if (!meshState.value.isLanMeshRunning) {
                                toggleLanMesh()
                            }
                            neighborWifiEngine.broadcastBeacon47801(
                                coarseGeohash = hardwareTelemetry.value.coarseGeohash(),
                                swarmOrderR = _distanceLab.value.swarm.orderR
                            )
                        }
                    }
                }
            }
            deviceIdentity = com.example.engine.MeshIdentityEngine.loadOrCreate(deviceIdentityFile())
            val loadedPipeline = com.example.engine.OptInPipelineEngine.loadFromFile(optInPipelineFile())
            _optInPipelineState.value = loadedPipeline
            micArrayBeamformerEngine.setSteeringAngle(loadedPipeline.persistentContext.beamformerAngleDeg)
            micArrayBeamformerEngine.setMicSpacingCm(loadedPipeline.persistentContext.micSpacingCm)
            _computeShareState.value = com.example.engine.MeshComputeShareEngine.loadFromFile(computeShareFile())
            _watchdogCodecState.value = com.example.engine.WatchdogAutoCodecEngine.loadFromFile(
                java.io.File(ctx.filesDir, com.example.engine.WatchdogAutoCodecEngine.STORE_FILE)
            )
            _airGapState.value = com.example.engine.AirGapAndStabilityEngine.loadFromFile(
                java.io.File(ctx.filesDir, com.example.engine.AirGapAndStabilityEngine.STORE_FILE)
            )
            _inferenceCacheState.value = com.example.engine.NetworkInferenceCacheEngine.loadFromFile(
                java.io.File(ctx.filesDir, com.example.engine.NetworkInferenceCacheEngine.STORE_FILE)
            )
            _daughterTunnelState.value = com.example.engine.DaughterTunnelAndAutoTuneEngine.loadFromFile(
                java.io.File(ctx.filesDir, com.example.engine.DaughterTunnelAndAutoTuneEngine.STORE_FILE)
            )
            _homeMaximizerState.value = com.example.engine.HomeDeviceMaximizerEngine.loadFromFile(
                java.io.File(ctx.filesDir, com.example.engine.HomeDeviceMaximizerEngine.STORE_FILE)
            )
            _evolutionState.value = com.example.engine.LoadOrderAndEvolutionEngine.load(ctx.filesDir)
            val loadedConsent = com.example.engine.TrainingConsentAndSyncEngine.load(ctx)
            _trainingConsentState.value = loadedConsent
            if (!loadedConsent.hasSeenFirstLaunchPrompt) {
                _showTrainingConsentDialog.value = true
            }
            pushWallpaperState()
            logLiveEvent("Vessel online · all engines coupled")
            startNexusPulseLoop()
            startMeshWatchdogLoop()
            startTenMinuteLearningSyncLoop()
            startConstantStateOverseerLoop()
            startLocalOneSecondContinuityCheck()
            // Launch auto-init & paired reconnect ONLY when not Air-Gapped and for already-paired links
            val wd = _watchdogState.value
            val isAirGapped = _airGapState.value.airGap.airGapped
            val hasPairedNodes = _commsState.value.friends.isNotEmpty() || _ringState.value.mirrors.isNotEmpty()
            if (!isAirGapped && wd.enabled && wd.powerPrivacyMode != com.example.engine.PowerPrivacyMode.BATTERY_PRIVACY && hasPairedNodes) {
                if (wd.autoReconnectLan47470 && !meshState.value.isLanMeshRunning) {
                    runCatching { toggleLanMesh() }
                }
                if (wd.autoReconnectWifi47801 && !neighborWifiState.value.udp47801Running) {
                    runCatching { neighborWifiEngine.startUdp47801() }
                }
                logLiveEvent("Auto-reconnected opted-in paired mesh links")
            }
            if (isAirGapped) {
                logLiveEvent("Restored in Air-Gap Sanctuary — all sockets & pulses muted.")
            }
        }
        viewModelScope.launch {
            com.example.engine.FriendPingActionReceiver.decisions.collect { decision ->
                val fresh = com.example.engine.OfflineCommsEngine.load(getApplication())
                _commsState.value = fresh
                if (decision.accepted && decision.friend != null) {
                    sendFriendAcceptAck(decision.friend.peerId)
                    _snackbars.tryEmit("Added ${decision.friend.displayName} — ready to message")
                } else if (!decision.accepted) {
                    _snackbars.tryEmit("Friend request declined")
                }
            }
        }
        viewModelScope.launch {
            ncmStore.state.collect { st ->
                val sensorEnergy = fieldSensors.value.normalizedEnergy
                harmonicAudioEngine.updateNcmCoherence(st.resonance)
                harmonicAudioEngine.updateSensorEnergy(sensorEnergy)
                voiceChannelEngine.updateFromNcm(
                    resonance = ((st.resonance * 0.85f) + (sensorEnergy * 0.15f)).coerceIn(0f, 1f),
                    coherence = st.coherence
                )
                pushWallpaperState()
            }
        }
        viewModelScope.launch {
            fieldSensorBridge.snapshot.collect { snap ->
                val st = ncmState.value
                harmonicAudioEngine.updateSensorEnergy(snap.normalizedEnergy)
                voiceChannelEngine.updateFromNcm(
                    resonance = ((st.resonance * 0.85f) + (snap.normalizedEnergy * 0.15f)).coerceIn(0f, 1f),
                    coherence = st.coherence
                )
                pushWallpaperState()
                if (snap.hasRealSample && snap.normalizedEnergy > 0.72f) {
                    emitVesselEvent("sensor", "High field energy detected at ${(snap.normalizedEnergy * 100).toInt()} percent.")
                }
            }
        }
        viewModelScope.launch {
            var lastPhase = com.example.engine.RtcCallPhase.IDLE
            meshWebRtcEngine.state.collect { rtc ->
                if (rtc.phase == com.example.engine.RtcCallPhase.INCOMING_RINGING &&
                    lastPhase != com.example.engine.RtcCallPhase.INCOMING_RINGING
                ) {
                    LocalForgeNotificationHelper.postIncomingCall(
                        context = getApplication(),
                        remoteLabel = rtc.remoteLabel.ifBlank { "Nexus Peer" },
                        isVideo = rtc.isVideoCall
                    )
                } else if (lastPhase == com.example.engine.RtcCallPhase.INCOMING_RINGING &&
                    rtc.phase != com.example.engine.RtcCallPhase.INCOMING_RINGING
                ) {
                    LocalForgeNotificationHelper.cancelIncomingCall(getApplication())
                }
                lastPhase = rtc.phase
            }
        }
        viewModelScope.launch {
            com.example.service.OverseerRelayService.status.collect { relay ->
                if (_freeBeingState.value.relayServiceEnabled != (relay.running && !relay.paused)) {
                    _freeBeingState.value = com.example.engine.FreeBeingOverseerEngine.setRelayServiceEnabled(
                        _freeBeingState.value,
                        relay.running && !relay.paused
                    )
                }
                pushWallpaperState()
            }
        }
        viewModelScope.launch {
            var lastSeenTick = 0
            com.example.service.OverseerRelayService.tickEvents.collect { tick ->
                if (tick > lastSeenTick) {
                    lastSeenTick = tick
                    val st = com.example.service.OverseerRelayService.status.value
                    if (st.running && !st.paused && _freeBeingState.value.constantStateEnabled) {
                        runSingleConstantStateOverseerTick()
                    }
                }
            }
        }
    }

    private fun logLiveEvent(line: String) {
        val stamp = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date())
        _liveActivityLog.value = (listOf("[$stamp] $line") + _liveActivityLog.value).take(24)
    }

    private fun pushWallpaperState() {
        val ncm = ncmState.value
        val dl = _distanceLab.value
        val v = voiceState.value
        val sensors = fieldSensors.value
        val fb = _freeBeingState.value
        val relay = com.example.service.OverseerRelayService.status.value
        val totalPeers = (meshState.value.peers.size +
            neighborWifiEngine.state.value.peers.size +
            dongleState.value.knownPeers.size)
        VesselStateBridge.write(
            getApplication(),
            VesselWallpaperState(
                resonance = ncm.resonance,
                coherence = ncm.coherence,
                swarmOrderR = dl.swarm.orderR,
                phaseMain = ncm.phaseMain,
                phaseReasoning = ncm.phaseReasoning,
                voicePitch = v.pitch,
                sensorEnergy = sensors.normalizedEnergy,
                cymaticsEnabled = dl.cymaticsEnabled,
                thermalLevel = _thermalProfile.value.level.name,
                overseerStep = fb.currentStep,
                peerCount = totalPeers,
                ratioR = fb.lastCalien.ratioR.toFloat().coerceIn(0f, 1f),
                radioOnAir = _pirateRadioState.value.isOnAir,
                isInferring = fb.isInferring,
                relayActive = relay.running && !relay.paused,
                distinctOmegaCount = fb.lastCalien.distinctOmegaCount.coerceIn(1, 32),
                wallpaperMirrorEnabled = fb.wallpaperMirrorEnabled
            )
        )
    }

    private fun emitVesselEvent(eventKind: String, message: String) {
        logLiveEvent("${eventKind.uppercase()}: $message")
        val cfg = _emergentSpeak.value
        val spoken = EmergentSpeechDirector.maybeTrigger(cfg, eventKind, message)
        if (spoken != null) {
            _emergentSpeak.value = cfg.copy(lastSpokenLine = spoken, lastSpokenAtMs = System.currentTimeMillis())
            voiceChannelEngine.speak(spoken)
            recordBlackboard("voice", "Spoke: $spoken", "Q2", 0.70f)
        }
        if (cfg.pushNotificationsEnabled) {
            LocalForgeNotificationHelper.post(getApplication(), "Nexus Project · ${eventKind.replaceFirstChar { it.uppercase() }}", message)
        }
    }

    fun setEmergentSpeakEnabled(enabled: Boolean) {
        _emergentSpeak.value = _emergentSpeak.value.copy(enabled = enabled)
        logLiveEvent(if (enabled) "Emergent Speak enabled" else "Emergent Speak paused")
        if (enabled) emitVesselEvent("voice", "Harness voice alerts enabled for lifecycle events, phase locks, and relays.")
    }

    fun setPushNotificationsEnabled(enabled: Boolean) {
        _emergentSpeak.value = _emergentSpeak.value.copy(pushNotificationsEnabled = enabled)
        logLiveEvent(if (enabled) "Local push alerts enabled" else "Local push alerts paused")
    }

    fun triggerTestVesselPulseNotification() {
        val summary = "R=${"%.2f".format(ncmState.value.resonance)} · Swarm=${_distanceLab.value.swarm.regime} · ${_thermalProfile.value.hudLabel()}"
        val posted = LocalForgeNotificationHelper.post(getApplication(), "Nexus Project Live Pulse", summary)
        logLiveEvent(if (posted) "Posted live notification" else "Notification permission needed")
        _snackbars.tryEmit(if (posted) "Posted live notification" else "Grant Notification permission first")
    }

    private fun startNexusPulseLoop() {
        viewModelScope.launch(Dispatchers.IO) {
            delay(2_500L)
            while (true) {
                if (_nexusState.value.autoUpdateEnabled) {
                    runNexusPulseInternal(manual = false)
                }
                delay(NexusFootprintEngine.pulseIntervalMs(_thermalProfile.value.level))
            }
        }
    }

    fun setNexusAutoUpdate(enabled: Boolean) {
        val next = _nexusState.value.copy(autoUpdateEnabled = enabled)
        _nexusState.value = next
        NexusFootprintEngine.save(getApplication(), next)
        logLiveEvent(if (enabled) "Nexus real-time self-update ON" else "Nexus auto-update paused")
        if (enabled) runNexusPulseNow()
    }

    fun runNexusPulseNow() {
        viewModelScope.launch(Dispatchers.IO) {
            runNexusPulseInternal(manual = true)
        }
    }

    private suspend fun runNexusPulseInternal(manual: Boolean) {
        val ctx = getApplication<Application>()
        refreshThermalProfile()
        val prevFolder = _grantedFolder.value
        val refreshedFolder = if (prevFolder.treeUri.isNotBlank()) {
            NexusFootprintEngine.refreshGrantedFolderIfAny(ctx, prevFolder.treeUri)
        } else null
        if (refreshedFolder != null) {
            _grantedFolder.value = refreshedFolder
        }
        val activeFolder = refreshedFolder ?: prevFolder
        val folderBytes = activeFolder.files.sumOf { it.sizeBytes }
        val counters = com.example.engine.NexusSourceCounters(
            folderFileCount = activeFolder.files.size,
            folderTotalBytes = folderBytes,
            workspaceCount = projects.value.size,
            workspaceFileCount = _workspaceFiles.value.size,
            specimenCount = _visualSpecimens.value.size,
            engramCount = engrams.value.size,
            blackboardCount = _blackboard.value.size,
            chatMessageCount = chatMessages.value.size,
            modelCount = models.value.size,
            sensorEnergy = fieldSensors.value.normalizedEnergy,
            swarmOrderR = _distanceLab.value.swarm.orderR,
            batteryPct = _thermalProfile.value.batteryPercent,
            thermalLevel = _thermalProfile.value.level.name,
            lastAirLinkRx = acousticModem.value.lastReceivedText,
            importedFootprintCount = _nexusState.value.importedCount
        )
        val res = NexusFootprintEngine.evaluatePulse(_nexusState.value, counters)
        _nexusState.value = res.nextState
        NexusFootprintEngine.save(ctx, res.nextState)

        if (res.hasMaterialChange) {
            res.blackboardSummary?.let { recordBlackboard("nexus", it, "Q2", 0.76f) }
            val ncm = ncmState.value
            val nudged = ncm.copy(
                curiosity = (ncm.curiosity + res.curiosityNudge).coerceIn(0.10f, 0.98f),
                coherence = (ncm.coherence + res.coherenceNudge).coerceIn(0.08f, 0.99f)
            )
            ncmStore.save(nudged)
            pushWallpaperState()
            if (manual || res.nextState.noveltyScore >= 0.25f) {
                emitVesselEvent("nexus", res.nextState.lastDeltaSummary)
            }
        } else if (manual) {
            _snackbars.tryEmit("Nexus steady (#${res.nextState.fingerprintHash}) — no new deltas")
        }
    }

    fun toggleLanMesh() {
        if (meshState.value.isLanMeshRunning) {
            offlineMeshEngine.stopLanMesh()
            logLiveEvent("LAN/Hotspot UDP mesh paused")
        } else {
            offlineMeshEngine.startLanMesh(
                onPacket = { pkt ->
                    viewModelScope.launch {
                        handleIncomingMeshPacketForComms(pkt)
                        recordBlackboard("mesh", "LAN ${pkt.fromLabel}: ${pkt.payload}", "Q4", 0.86f)
                        emitVesselEvent("mesh", "Peer ${pkt.fromLabel} (${pkt.nexusHash}): ${pkt.payload}")
                    }
                },
                onRawHeard = { peerNodeId, heardText, senderIp ->
                    viewModelScope.launch {
                        if (!micListenerState.value.isMuted) {
                            nexusMicListenerEngine.recordRemoteHeard(peerNodeId, heardText)
                            feedHeardTranscriptIntoLocalContext(
                                nodeId = peerNodeId,
                                text = heardText,
                                source = "MESH_RX ($senderIp)",
                                entryTimestampMs = System.currentTimeMillis()
                            )
                        }
                    }
                },
                onDonglePeerHandshake = { peerId, label, senderIp ->
                    if (com.example.engine.DongleDetectionHelper.isIpv4InDongleSubnet(senderIp)) {
                        freeinternetDongleEngine.recordDiscoveredPeer(peerId, label, senderIp, 0L)
                    } else {
                        offlineMeshEngine.mergeExternalPeer(
                            com.example.engine.MeshPeer(
                                peerId = peerId,
                                label = label,
                                transport = com.example.engine.MeshTransport.LAN_UDP.label,
                                endpoint = senderIp,
                                nexusHash = _nexusState.value.fingerprintHash,
                                swarmOrderR = _distanceLab.value.swarm.orderR,
                                lastSeenMs = System.currentTimeMillis()
                            )
                        )
                    }
                },
                onGibberLinkFrame = { frame, senderIp ->
                    viewModelScope.launch {
                        handleIncomingGibberLinkFrame(frame, "LAN_UDP ($senderIp)")
                    }
                },
                onCalienFrame = { rawFrame, _ ->
                    viewModelScope.launch {
                        ingestCalienSyncFrame(rawFrame, allowRelay = true, silent = true)
                    }
                },
                onGeneFrame = { rawFrame, senderIp ->
                    viewModelScope.launch {
                        val selfId = offlineMeshEngine.currentAnonNodeId()
                        val msg = terminalAndUiDelegate.stageIncomingGeneFrame(getApplication(), rawFrame, selfId)
                        if (msg.startsWith("Staged dormant")) {
                            _snackbars.tryEmit("$msg ($senderIp)")
                        }
                    }
                },
                onFileMeshFrame = { rawFrame, senderIp ->
                    viewModelScope.launch {
                        val selfId = offlineMeshEngine.currentAnonNodeId()
                        val added = fileMeshAndPortalDelegate.ingestPeerFrame(getApplication(), rawFrame, senderIp, selfId)
                        if (added != null) {
                            vaultAndBenchmarkDelegate.refreshShardSets(fileMeshAndPortalDelegate.state.value.files)
                        }
                    }
                }
            )
            logLiveEvent("LAN/Hotspot UDP mesh listening on :${meshState.value.udpPort}")
        }
    }

    fun stepCalienHorizon(mirrorX: Double) {
        val next = com.example.engine.CalienBeaconMatrixEngine.stepHorizon(
            _calienMatrix.value.copy(mirrorX = mirrorX)
        )
        _calienMatrix.value = next
        com.example.engine.NexusPersistentStateStore.saveCalienMatrix(getApplication(), next)
        _snackbars.tryEmit("Stepped Horizon cascade #${next.stepIndex} (history=${next.history.size})")
    }

    fun emitCalienBeacon(nexus: com.example.engine.HorizonNexusKind, mirrorX: Double) {
        val senderId = offlineMeshEngine.currentAnonNodeId().ifBlank { "nexus-horizon" }
        val state = _calienMatrix.value.copy(mirrorX = mirrorX)
        val frame = com.example.engine.CalienBeaconMatrixEngine.emitBeacon(senderId, state, nexus)
        val updated = state.copy(lastBeaconFrame = frame.wireFrame)
        _calienMatrix.value = updated
        com.example.engine.NexusPersistentStateStore.saveCalienMatrix(getApplication(), updated)
        if (!_airGapState.value.airGap.airGapped) {
            offlineMeshEngine.sendCalienFrame(frame.wireFrame)
        }
        _snackbars.tryEmit("Emitted CALIEN1| (${nexus.title}, CRC ${frame.crc32Hex}, toll=0, exit=1)")
    }

    fun broadcastCalienHorizontalSync(mirrorX: Double) {
        val senderId = offlineMeshEngine.currentAnonNodeId().ifBlank { "nexus-horizon" }
        val current = _calienMatrix.value.copy(mirrorX = mirrorX)
        val packet = com.example.engine.CalienHorizontalSyncEngine.buildSyncPacket(
            originId = senderId,
            state = current,
            ttl = com.example.engine.CalienHorizontalSyncEngine.DEFAULT_TTL
        )
        val updated = current.copy(
            lastBeaconFrame = packet.wireFrame,
            seenSyncIds = (current.seenSyncIds + packet.packetId).toList().takeLast(128).toSet(),
            syncPacketsEmitted = current.syncPacketsEmitted + 1
        )
        _calienMatrix.value = updated
        com.example.engine.NexusPersistentStateStore.saveCalienMatrix(getApplication(), updated)
        if (_airGapState.value.airGap.airGapped) {
            _snackbars.tryEmit("Air-Gap ON — CALIEN1|SYNC| framed locally (CRC ${packet.crc32Hex}, toll=0, ext=0).")
            return
        }
        offlineMeshEngine.sendCalienFrame(packet.wireFrame) { ok ->
            _snackbars.tryEmit(
                if (ok) "Cascaded CALIEN1|SYNC| (${packet.offers.size} nexi, ttl=${packet.ttl}, toll=0, ext=0)"
                else "CALIEN1|SYNC| framed locally (CRC ${packet.crc32Hex}); no active LAN broadcast."
            )
        }
    }

    fun ingestCalienSyncFrame(
        rawFrame: String,
        allowRelay: Boolean = true,
        silent: Boolean = false
    ) {
        val trimmed = rawFrame.trim()
        val selfId = offlineMeshEngine.currentAnonNodeId().ifBlank { "nexus-horizon" }
        val result = if (trimmed.startsWith(com.example.engine.CalienHorizontalSyncEngine.SYNC_PREFIX)) {
            when (val parsed = com.example.engine.CalienHorizontalSyncEngine.parseSyncPacket(trimmed)) {
                is com.example.engine.VerifyResult.Accepted ->
                    com.example.engine.CalienHorizontalSyncEngine.mergeHorizontalCascade(
                        localState = _calienMatrix.value,
                        incoming = parsed.value,
                        localNodeId = selfId
                    )
                is com.example.engine.VerifyResult.Rejected -> {
                    val cur = _calienMatrix.value
                    com.example.engine.HorizontalSyncMergeResult(
                        nextState = cur.copy(syncPacketsRejected = cur.syncPacketsRejected + 1),
                        accepted = false,
                        replayed = false,
                        reason = "Rejected: ${parsed.reason}"
                    )
                }
            }
        } else {
            when (val parsed = com.example.engine.CalienBeaconMatrixEngine.parseBeacon(trimmed)) {
                is com.example.engine.VerifyResult.Accepted ->
                    com.example.engine.CalienHorizontalSyncEngine.mergeSingleBeacon(
                        localState = _calienMatrix.value,
                        frame = parsed.value,
                        localNodeId = selfId
                    )
                is com.example.engine.VerifyResult.Rejected -> {
                    val cur = _calienMatrix.value
                    com.example.engine.HorizontalSyncMergeResult(
                        nextState = cur.copy(syncPacketsRejected = cur.syncPacketsRejected + 1),
                        accepted = false,
                        replayed = false,
                        reason = "Rejected: ${parsed.reason}"
                    )
                }
            }
        }
        _calienMatrix.value = result.nextState
        com.example.engine.NexusPersistentStateStore.saveCalienMatrix(getApplication(), result.nextState)
        if (allowRelay && result.relayFrame != null && !_airGapState.value.airGap.airGapped) {
            offlineMeshEngine.sendCalienFrame(result.relayFrame)
        }
        if (!silent || result.accepted) {
            logLiveEvent(result.reason)
            if (!silent) _snackbars.tryEmit(result.reason)
        }
    }

    fun setPersonalContextToAi(enabled: Boolean) {
        val next = _gradienceState.value.copy(
            sharePersonalToLocalAi = enabled,
            lastSharedNote = if (enabled) "Personal context → local AI ON (engrams & BB ∞ active)." else "Personal context → local AI PAUSED (app manual stays on)."
        )
        _gradienceState.value = next
        setAutoContextEnabled(enabled)
        com.example.engine.NexusPersistentStateStore.saveGradiencePrefs(getApplication(), next)
        _snackbars.tryEmit(next.lastSharedNote)
    }

    fun setMeshGradienceSharing(enabled: Boolean) {
        val next = _gradienceState.value.copy(
            shareGradienceAcrossMesh = enabled,
            lastSharedNote = if (enabled) "Consented mesh gradience ON (PII-guarded, toll=0, ext=0)." else "Mesh gradience OFF (local-only)."
        )
        _gradienceState.value = next
        com.example.engine.NexusPersistentStateStore.saveGradiencePrefs(getApplication(), next)
        _snackbars.tryEmit(next.lastSharedNote)
    }

    fun shareConceptualGradienceNow(note: String = "") {
        val cur = _gradienceState.value
        when (
            val res = com.example.engine.AppOperatorKnowledgeEngine.prepareGradienceShare(
                state = cur,
                calienState = _calienMatrix.value,
                originId = offlineMeshEngine.currentAnonNodeId().ifBlank { "nexus-horizon" },
                airGapped = _airGapState.value.airGap.airGapped,
                optionalNote = note
            )
        ) {
            is com.example.engine.GradienceShareResult.Blocked -> {
                val next = cur.copy(
                    blockedPiiCount = cur.blockedPiiCount + if (res.piiViolation) 1 else 0,
                    lastSharedNote = res.reason
                )
                _gradienceState.value = next
                com.example.engine.NexusPersistentStateStore.saveGradiencePrefs(getApplication(), next)
                _snackbars.tryEmit(res.reason)
            }
            is com.example.engine.GradienceShareResult.Ready -> {
                offlineMeshEngine.sendCalienFrame(res.wireFrame)
                val next = cur.copy(
                    sharedCount = cur.sharedCount + 1,
                    lastSharedNote = res.summary
                )
                _gradienceState.value = next
                com.example.engine.NexusPersistentStateStore.saveGradiencePrefs(getApplication(), next)
                _snackbars.tryEmit(res.summary)
            }
        }
    }

    fun scanFreeinternetDongleNow() {
        freeinternetDongleEngine.refreshPresence(_watchdogState.value.powerPrivacyMode)
        if (freeinternetDongleEngine.state.value.isJoined) {
            freeinternetDongleEngine.triggerScanIfJoined(_watchdogState.value.powerPrivacyMode, force = true)
            _snackbars.tryEmit("Scanning optional Freeinternet LAN (192.168.1.200–254 + .100)…")
        } else {
            _snackbars.tryEmit("Freeinternet dongle not joined — path stays dormant.")
        }
    }

    fun setMicShareTranscriptsOverMesh(enabled: Boolean) {
        nexusMicListenerEngine.setShareTranscriptsOverMesh(enabled)
        _snackbars.tryEmit(
            if (enabled) {
                if (offlineMeshEngine.getSharedPassphrase().isNotBlank()) {
                    "Mic broadcast opt-in ON (AES-256-GCM encrypted)."
                } else {
                    "Mic broadcast opt-in ON (WARNING: unencrypted until a mesh passphrase is set)."
                }
            } else {
                "Mic transcripts kept private on-device (default)."
            }
        )
    }

    fun flushDongleStoreForwardQueue() {
        val allowPlain = micListenerState.value.shareTranscriptsOverMesh
        val passphrase = offlineMeshEngine.getSharedPassphrase()
        freeinternetDongleEngine.flushQueue { msg ->
            when (msg.kind) {
                "HEARD" -> {
                    if (!allowPlain) return@flushQueue false
                    val enc = com.example.engine.MeshPrivacyGuard.encryptPayload(msg.payload, passphrase)
                    if (enc == null && !allowPlain) return@flushQueue false
                    val anonId = com.example.engine.MeshPrivacyGuard.rotateAnonNodeId(msg.nodeId)
                    offlineMeshEngine.trySendRawBlocking(
                        com.example.engine.NexusMicProtocol.formatHeardPacket(anonId, enc ?: msg.payload)
                    )
                }
                "GL1", "GLC" -> {
                    if (!com.example.engine.GibberLinkProtocol.isSafeForMeshBroadcast(msg.payload)) return@flushQueue false
                    offlineMeshEngine.trySendRawBlocking(msg.payload)
                }
                else -> offlineMeshEngine.trySendRawBlocking(msg.payload)
            }
        }
    }

    fun addFederationNode(
        label: String,
        modelFamily: String,
        protocol: com.example.engine.OpenAiNodeProtocol,
        baseUrl: String,
        modelId: String
    ) {
        val validUrl = com.example.engine.OpenAiFederationStore.normalizeAndValidateBaseUrl(baseUrl)
        if (validUrl == null) {
            _snackbars.tryEmit("Invalid endpoint URL — use http:// or https://")
            return
        }
        val cur = _federationState.value
        val existingIdx = cur.nodes.indexOfFirst { it.baseUrl == validUrl && it.protocol == protocol }
        val node = com.example.engine.OpenAiFederationNode(
            id = if (existingIdx >= 0) cur.nodes[existingIdx].id else "ai_${UUID.randomUUID().toString().take(8)}",
            label = label.trim().ifBlank { "Open AI Node" },
            modelFamily = modelFamily.trim().ifBlank { "Open-Weights" },
            protocol = protocol,
            baseUrl = validUrl,
            modelId = modelId.trim(),
            supportsGibberLink = protocol != com.example.engine.OpenAiNodeProtocol.LIBRE_TRANSLATE
        )
        val updated = if (existingIdx >= 0) {
            cur.nodes.toMutableList().apply { set(existingIdx, node) }
        } else {
            cur.nodes + node
        }
        com.example.engine.OpenAiFederationStore.saveToFile(federationFile, updated)
        _federationState.value = cur.copy(nodes = updated)
        _snackbars.tryEmit("Saved ${node.label} (Standby — tap Ping to check).")
    }

    fun pingFederationNode(nodeId: String) {
        val node = _federationState.value.nodes.firstOrNull { it.id == nodeId } ?: return
        viewModelScope.launch {
            val (status, note) = withContext(Dispatchers.IO) {
                com.example.engine.OpenAiFederationStore.pingNode(node)
            }
            val now = System.currentTimeMillis()
            val updated = _federationState.value.nodes.map {
                if (it.id == nodeId) it.copy(status = status, lastCheckedMs = now, lastNote = note) else it
            }
            _federationState.value = _federationState.value.copy(nodes = updated)
            _snackbars.tryEmit("${node.label}: ${status.label}")
        }
    }

    fun removeFederationNode(nodeId: String) {
        val updated = _federationState.value.nodes.filterNot { it.id == nodeId }
        com.example.engine.OpenAiFederationStore.saveToFile(federationFile, updated)
        _federationState.value = _federationState.value.copy(nodes = updated)
    }

    fun setGibberLanguages(source: com.example.engine.SupportedLanguage, target: com.example.engine.SupportedLanguage) {
        _gibberSessionState.value = gibberController.updateLanguages(source, target)
    }

    fun toggleGibberLinkMode() {
        val cur = gibberController.state
        if (cur.enabled || cur.phase != com.example.engine.GibberLinkSessionPhase.OFF) {
            hardStopGibberLinkToVoiceText()
            return
        }
        val muted = micListenerState.value.isMuted
        val next = gibberController.enableListening(
            sourceLang = cur.sourceLang,
            targetLang = cur.targetLang,
            powerMode = _watchdogState.value.powerPrivacyMode,
            isMicMuted = muted
        )
        _gibberSessionState.value = next
        if (muted) {
            _snackbars.tryEmit("Mic is hard-muted — unmute first to enable GibberLink audio.")
            return
        }
        if (!acousticModem.value.isListening) {
            if (!acousticModemEngine.hasMicPermission()) {
                _snackbars.tryEmit("Grant RECORD_AUDIO permission to listen on acoustic GibberLink.")
            } else {
                gibberStartedAcousticRx = true
                toggleAcousticListening()
            }
        }
        logLiveEvent("GibberLink mode enabled (${next.phase.label})")
        _snackbars.tryEmit("GibberLink listening for peer AI (human Stop button always active).")
    }

    fun hardStopGibberLinkToVoiceText() {
        val (next, byeFrame) = gibberController.hardStopToVoiceText(offlineMeshEngine.currentAnonNodeId())
        _gibberSessionState.value = next
        if (byeFrame != null && !micListenerState.value.isMuted) {
            dispatchGibberFrameAcrossPaths(meshFrame = byeFrame, compactFrame = byeFrame, allowQueue = false)
        }
        if (gibberStartedAcousticRx && acousticModem.value.isListening) {
            acousticModemEngine.stopListening()
            gibberStartedAcousticRx = false
        }
        logLiveEvent("GibberLink stopped — returned to normal voice/text")
        _snackbars.tryEmit("GibberLink off — back to normal voice/text.")
    }

    fun sendGibberLinkOffer() {
        if (micListenerState.value.isMuted) {
            _snackbars.tryEmit("Mic is hard-muted — unmute to send GibberLink handshake.")
            return
        }
        val seq = gibberController.nextSeq()
        val anonId = offlineMeshEngine.currentAnonNodeId()
        val src = gibberController.state.sourceLang
        val dst = gibberController.state.targetLang
        val pref = if (src == com.example.engine.SupportedLanguage.AUTO) "en" else src.code
        val meshFrame = com.example.engine.GibberLinkProtocol.buildOfferHandshake(anonId, pref, seq = seq)
        val compactFrame = com.example.engine.GibberLinkProtocol.buildCompactOfferHandshake(anonId, pref, dst.code, seq = seq)
        _gibberSessionState.value = gibberController.recordOfferSent(seq, meshFrame, compactFrame)
        _federationState.value = _federationState.value.copy(
            lastGibberFrame = compactFrame,
            lastGibberNote = "Sent compact OFFER #$seq (${compactFrame.toByteArray(Charsets.UTF_8).size}B) + mesh GL1 capability offer."
        )
        dispatchGibberFrameAcrossPaths(meshFrame = meshFrame, compactFrame = compactFrame, allowQueue = true)
    }

    private fun dispatchGibberFrameAcrossPaths(
        meshFrame: String?,
        compactFrame: String?,
        allowQueue: Boolean
    ) {
        if (!compactFrame.isNullOrBlank() && !micListenerState.value.isMuted) {
            transmitAcousticSignal(compactFrame)
        }
        if (!meshFrame.isNullOrBlank() && com.example.engine.GibberLinkProtocol.isSafeForMeshBroadcast(meshFrame)) {
            viewModelScope.launch(Dispatchers.IO) {
                val dongleOk = runCatching { freeinternetDongleEngine.sendGibberLinkOverDongle(meshFrame) }.getOrDefault(false)
                offlineMeshEngine.sendGibberLinkFrame(meshFrame) { lanOk ->
                    if (!dongleOk && !lanOk && allowQueue) {
                        val tag = if (meshFrame.startsWith("GLC|")) "GLC" else "GL1"
                        freeinternetDongleEngine.enqueueForLaterDelivery(
                            kind = tag,
                            payload = meshFrame,
                            nodeId = offlineMeshEngine.currentAnonNodeId()
                        )
                    }
                }
            }
        }
    }

    private fun handleIncomingGibberLinkFrame(frame: com.example.engine.GibberLinkProtocol.Frame, transport: String) {
        val reaction = gibberController.onPeerFrameReceived(
            frame = frame,
            localNodeSeed = offlineMeshEngine.currentAnonNodeId(),
            transport = transport,
            isMicMuted = micListenerState.value.isMuted
        )
        _gibberSessionState.value = reaction.state
        if (reaction.shouldTransmitReply && !micListenerState.value.isMuted) {
            dispatchGibberFrameAcrossPaths(
                meshFrame = reaction.replyMeshFrame,
                compactFrame = if (transport.startsWith("ACOUSTIC")) reaction.replyCompactFrame else null,
                allowQueue = false
            )
        }
        if (frame.mode == com.example.engine.GibberLinkProtocol.Mode.TRANSLATE && !frame.encrypted) {
            _federationState.value = _federationState.value.copy(
                lastGibberFrame = frame.payload,
                lastGibberNote = "RX GibberLink ${frame.langPair} from ${frame.anonNodeId} via $transport."
            )
        }
        logLiveEvent("GibberLink RX ${frame.mode.code} from ${frame.anonNodeId} ($transport)")
    }

    fun translateOffline(
        text: String,
        source: com.example.engine.SupportedLanguage,
        target: com.example.engine.SupportedLanguage
    ) {
        _gibberSessionState.value = gibberController.markTranslating("Translating offline (${source.code}→${target.code})…")
        val res = com.example.engine.UniversalTranslatorEngine.translateOffline(
            text = text,
            source = source,
            target = target,
            nodeIdSeed = offlineMeshEngine.currentAnonNodeId(),
            passphrase = offlineMeshEngine.getSharedPassphrase(),
            seq = gibberController.nextSeq()
        )
        _gibberSessionState.value = gibberController.finishTranslation(res)
        _federationState.value = _federationState.value.copy(
            lastTranslation = res,
            lastGibberFrame = res.compactAcousticFrame.ifBlank { res.gibberLinkFrame },
            lastGibberNote = if (res.offlineUnavailable) res.fallbackNote else "Translated via ${res.method}."
        )
        if (res.offlineUnavailable) {
            _snackbars.tryEmit("Translation unavailable offline — original text kept (no cloud API).")
        }
    }

    fun askLocalGgufTranslate(
        text: String,
        source: com.example.engine.SupportedLanguage,
        target: com.example.engine.SupportedLanguage
    ) {
        val prompt = com.example.engine.UniversalTranslatorEngine.buildLocalGgufTranslationPrompt(text, source, target)
        _gibberSessionState.value = gibberController.markTranslating("Sent to local GGUF (${source.code}→${target.code})…")
        sendChatPrompt(prompt)
        _snackbars.tryEmit("Sent translation prompt to local GGUF chat.")
    }

    fun transmitGibberFrame(frame: String) {
        val clean = frame.trim()
        if (clean.isEmpty()) return
        if (micListenerState.value.isMuted) {
            _snackbars.tryEmit("Mic is hard-muted — unmute before acoustic TX.")
            return
        }
        val compact = if (clean.toByteArray(Charsets.UTF_8).size <= com.example.engine.GibberLinkProtocol.MAX_ACOUSTIC_BYTES) {
            clean
        } else {
            com.example.engine.GibberLinkProtocol.encodeCompactAcousticFrame(
                mode = com.example.engine.GibberLinkProtocol.Mode.TRANSLATE,
                nodeIdSeed = offlineMeshEngine.currentAnonNodeId(),
                langPair = "${gibberController.state.sourceLang.code}>${gibberController.state.targetLang.code}",
                payload = clean,
                seq = gibberController.nextSeq()
            )
        }
        _federationState.value = _federationState.value.copy(
            lastGibberFrame = compact,
            lastGibberNote = "Transmitting compact acoustic frame (${compact.toByteArray(Charsets.UTF_8).size}B ≤ 48B)…"
        )
        transmitAcousticSignal(compact)
    }

    fun sendGibberFrameOverMesh(frame: String) {
        if (!com.example.engine.GibberLinkProtocol.isSafeForMeshBroadcast(frame)) {
            _snackbars.tryEmit("Blocked plaintext broadcast — set a mesh passphrase first.")
            return
        }
        dispatchGibberFrameAcrossPaths(meshFrame = frame, compactFrame = null, allowQueue = true)
        _snackbars.tryEmit("Sent encrypted GibberLink frame over mesh / dongle (or queued).")
    }

    fun enableMicListener() {
        nexusMicListenerEngine.enableListening()
        if (nexusMicListenerEngine.state.value.isEnabled) {
            logLiveEvent("Mic listener ENABLED (offline-preferred SpeechRecognizer)")
        }
    }

    fun pauseMicListener() {
        nexusMicListenerEngine.pauseListening()
        logLiveEvent("Mic listener paused")
    }

    fun hardStopMuteMicListener() {
        nexusMicListenerEngine.hardStopMute()
        micArrayBeamformerEngine.hardStop()
        voiceChannelEngine.stopListening()
        voiceChannelEngine.stopSpeaking()
        pendingOverseerVoiceSpeak = false
        if (gibberController.state.enabled || gibberController.state.phase != com.example.engine.GibberLinkSessionPhase.OFF) {
            hardStopGibberLinkToVoiceText()
        }
        if (_pirateRadioState.value.broadcastEnabled || _pirateRadioState.value.isOnAir) {
            hardStopPirateRadio()
        }
        logLiveEvent("Hard Stop: mic, beamformer, STT, TTS & broadcasts stopped")
        _snackbars.tryEmit("Hard Stop: mic, beamformer, voice & broadcasts stopped.")
    }

    fun onMicListenerPermissionDenied() {
        nexusMicListenerEngine.markPermissionDenied()
        _snackbars.tryEmit("RECORD_AUDIO denied — grant microphone permission in Android Settings to listen offline.")
    }

    private fun optInPipelineFile(): java.io.File =
        java.io.File(getApplication<Application>().filesDir, com.example.engine.OptInPipelineEngine.STORE_FILE)

    private fun computeShareFile(): java.io.File =
        java.io.File(getApplication<Application>().filesDir, com.example.engine.MeshComputeShareEngine.STORE_FILE)

    private fun deviceIdentityFile(): java.io.File =
        java.io.File(getApplication<Application>().filesDir, com.example.engine.MeshIdentityEngine.STORE_FILE)

    private fun ensureDeviceIdentity(): com.example.engine.DeviceSigningIdentity =
        deviceIdentity ?: com.example.engine.MeshIdentityEngine.loadOrCreate(deviceIdentityFile()).also {
            deviceIdentity = it
        }

    fun updateOptInPipelineInputs(inputs: com.example.engine.OptInInputSwitches) {
        val next = com.example.engine.OptInPipelineEngine.updateInputSwitches(_optInPipelineState.value, inputs)
        _optInPipelineState.value = next
        if (!inputs.micArrayEnabled && beamformerState.value.isRunning) {
            micArrayBeamformerEngine.hardStop()
        }
        viewModelScope.launch(Dispatchers.IO) {
            com.example.engine.OptInPipelineEngine.saveToFile(optInPipelineFile(), next)
        }
    }

    fun runOptInPipelinePreCheck() {
        refreshThermalProfile()
        val freedomNow = currentFreedomState(isGenerating = false)
        val (next, report) = com.example.engine.OptInPipelineEngine.runPreRecursionChecks(
            state = _optInPipelineState.value,
            availableRamMb = ramTelemetry.value.availableMb,
            thermalLevel = _thermalProfile.value.level.name,
            batteryPrivacyMode = _watchdogState.value.powerPrivacyMode == com.example.engine.PowerPrivacyMode.BATTERY_PRIVACY,
            requestedDepth = 1,
            maxDepth = freedomNow.domains.buildDepthCap,
            estimatedContextTokens = (_contextSpine.value.lastHandoffSummary.length / 4).coerceAtLeast(64),
            stateHash = _contextSpine.value.stateHash
        )
        _optInPipelineState.value = next
        viewModelScope.launch(Dispatchers.IO) {
            com.example.engine.OptInPipelineEngine.saveToFile(optInPipelineFile(), next)
        }
        _snackbars.tryEmit(report.reason)
    }

    fun approvePipelineMeshShare() {
        val passphrase = offlineMeshEngine.getSharedPassphrase()
        val (next, wrapResult) = com.example.engine.OptInPipelineEngine.approveMeshShare(
            state = _optInPipelineState.value,
            passphrase = passphrase
        )
        _optInPipelineState.value = next
        viewModelScope.launch(Dispatchers.IO) {
            com.example.engine.OptInPipelineEngine.saveToFile(optInPipelineFile(), next)
            when (wrapResult) {
                is com.example.engine.MeshAutoCipherEngine.WrapResult.Encrypted -> {
                    val sent = offlineMeshEngine.trySendRawBlocking(wrapResult.wirePayload)
                    _snackbars.tryEmit(
                        if (sent) "Approved encrypted summary sent over mesh."
                        else "Encrypted locally — start LAN mesh to deliver."
                    )
                }
                is com.example.engine.MeshAutoCipherEngine.WrapResult.OpenMetadata -> {
                    offlineMeshEngine.trySendRawBlocking(wrapResult.wirePayload)
                    _snackbars.tryEmit("Approved metadata summary sent over mesh.")
                }
                is com.example.engine.MeshAutoCipherEngine.WrapResult.RefusedUnkeyed -> {
                    _snackbars.tryEmit(wrapResult.reason)
                }
                null -> _snackbars.tryEmit(next.lastAuditNote)
            }
        }
    }

    fun declinePipelineMeshShare() {
        val next = com.example.engine.OptInPipelineEngine.declineMeshShare(_optInPipelineState.value)
        _optInPipelineState.value = next
        viewModelScope.launch(Dispatchers.IO) {
            com.example.engine.OptInPipelineEngine.saveToFile(optInPipelineFile(), next)
        }
        _snackbars.tryEmit("Kept strictly local — nothing sent to mesh.")
    }

    fun startMicBeamformer() {
        val cur = _optInPipelineState.value
        if (!cur.inputs.micArrayEnabled) {
            updateOptInPipelineInputs(cur.inputs.copy(micArrayEnabled = true))
        }
        // Release acoustic modem RX so both engines never compete for the same AudioFlinger record track.
        if (acousticModem.value.isListening) {
            acousticModemEngine.stopListening()
            gibberStartedAcousticRx = false
        }
        micArrayBeamformerEngine.start()
        logLiveEvent("Mic array beamformer started")
    }

    fun hardStopMicBeamformer() {
        micArrayBeamformerEngine.hardStop()
        logLiveEvent("Mic array beamformer stopped")
    }

    fun setMicBeamformerAngle(angleDeg: Float) {
        micArrayBeamformerEngine.setSteeringAngle(angleDeg)
        val next = com.example.engine.OptInPipelineEngine.syncPersistentContext(
            state = _optInPipelineState.value,
            beamformerAngleDeg = angleDeg.coerceIn(-90f, 90f)
        )
        _optInPipelineState.value = next
        viewModelScope.launch(Dispatchers.IO) {
            com.example.engine.OptInPipelineEngine.saveToFile(optInPipelineFile(), next)
        }
    }

    fun setMicBeamformerSpacing(spacingCm: Float) {
        micArrayBeamformerEngine.setMicSpacingCm(spacingCm)
        val next = com.example.engine.OptInPipelineEngine.syncPersistentContext(
            state = _optInPipelineState.value,
            micSpacingCm = spacingCm.coerceIn(3f, 25f)
        )
        _optInPipelineState.value = next
        viewModelScope.launch(Dispatchers.IO) {
            com.example.engine.OptInPipelineEngine.saveToFile(optInPipelineFile(), next)
        }
    }

    fun onBeamformerPermissionDenied() {
        micArrayBeamformerEngine.hardStop()
        _snackbars.tryEmit("RECORD_AUDIO denied — grant microphone permission for local beamforming.")
    }

    fun toggleMeshComputeShare(enabled: Boolean) {
        val next = com.example.engine.MeshComputeShareEngine.setShareEnabled(_computeShareState.value, enabled)
        _computeShareState.value = next
        viewModelScope.launch(Dispatchers.IO) {
            com.example.engine.MeshComputeShareEngine.saveToFile(computeShareFile(), next)
        }
        logLiveEvent("Cross-mesh compute sharing: ${if (enabled) "ON" else "OFF"}")
    }

    fun dispatchSampleComputeJob() {
        viewModelScope.launch(Dispatchers.IO) {
            refreshThermalProfile()
            val id = ensureDeviceIdentity()
            val ctxLine = _optInPipelineState.value.persistentContext.toPromptLine()
                .ifBlank { "nexus_state=${_nexusState.value.fingerprintHash.take(8)} peers=${meshState.value.peers.size}" }
            val req = com.example.engine.MeshComputeShareEngine.buildSignedRequest(
                kind = com.example.engine.ComputeJobKind.ENGRAM_DIGEST,
                payload = ctxLine,
                senderPeerId = offlineMeshEngine.currentAnonNodeId(),
                identity = id
            ) ?: return@launch
            val passphrase = offlineMeshEngine.getSharedPassphrase()
            when (val wrap = com.example.engine.MeshComputeShareEngine.wrapRequestForWire(req, passphrase)) {
                is com.example.engine.MeshAutoCipherEngine.WrapResult.Encrypted -> {
                    val sent = offlineMeshEngine.trySendRawBlocking(wrap.wirePayload)
                    val note = if (sent) {
                        "Dispatched encrypted FBCMP1 job ${req.jobHash.take(8)} to mesh."
                    } else {
                        "Signed & encrypted FBCMP1 job ${req.jobHash.take(8)} (LAN mesh off — evaluated locally only)."
                    }
                    val (updated, _) = if (!sent) {
                        com.example.engine.MeshComputeShareEngine.processIncomingRequest(
                            state = _computeShareState.value,
                            req = req,
                            workerPeerId = offlineMeshEngine.currentAnonNodeId(),
                            identity = id,
                            thermalLevel = _thermalProfile.value.level.name,
                            batteryPercent = _thermalProfile.value.batteryPercent,
                            batteryPrivacyMode = _watchdogState.value.powerPrivacyMode == com.example.engine.PowerPrivacyMode.BATTERY_PRIVACY
                        )
                    } else {
                        _computeShareState.value.copy(lastStatusNote = note) to null
                    }
                    _computeShareState.value = updated.copy(lastStatusNote = if (sent) note else updated.lastStatusNote)
                    com.example.engine.MeshComputeShareEngine.saveToFile(computeShareFile(), _computeShareState.value)
                    _snackbars.tryEmit(_computeShareState.value.lastStatusNote)
                }
                is com.example.engine.MeshAutoCipherEngine.WrapResult.RefusedUnkeyed -> {
                    _computeShareState.value = _computeShareState.value.copy(lastStatusNote = wrap.reason)
                    _snackbars.tryEmit(wrap.reason)
                }
                is com.example.engine.MeshAutoCipherEngine.WrapResult.OpenMetadata -> Unit
            }
        }
    }

    fun clearMeshComputeCache() {
        val next = com.example.engine.MeshComputeShareEngine.clearCache(_computeShareState.value)
        _computeShareState.value = next
        viewModelScope.launch(Dispatchers.IO) {
            com.example.engine.MeshComputeShareEngine.saveToFile(computeShareFile(), next)
        }
    }

    // --- 11-Slice Synthesis Controls (Zero passwords, Zero GGUF encryption, Air-Gap Sanctuary) ---

    fun toggleAirGap() {
        val ctx = getApplication<Application>()
        if (!_airGapState.value.airGap.airGapped) {
            val next = com.example.engine.AirGapAndStabilityEngine.enterAirGap(
                state = _airGapState.value,
                lanRunning = meshState.value.isLanMeshRunning,
                wifi47801Running = neighborWifiState.value.udp47801Running,
                portal47880Running = _portal47880Running.value,
                radioBroadcastEnabled = _pirateRadioState.value.broadcastEnabled,
                micEnabled = micListenerState.value.isEnabled
            )
            _airGapState.value = next
            // Immediately sever all sockets, radios, captures, and local portal.
            if (meshState.value.isLanMeshRunning) offlineMeshEngine.stopLanMesh()
            neighborWifiEngine.stopAll()
            localBrowserPortalServer.stop()
            _portal47880Running.value = false
            acousticModemEngine.stopListening()
            nexusMicListenerEngine.hardStopMute()
            micArrayBeamformerEngine.hardStop()
            hardStopPirateRadio()
            viewModelScope.launch(Dispatchers.IO) {
                com.example.engine.AirGapAndStabilityEngine.saveToFile(
                    java.io.File(ctx.filesDir, com.example.engine.AirGapAndStabilityEngine.STORE_FILE),
                    next
                )
            }
            logLiveEvent("AIR-GAP SANCTUARY ON — all sockets, radios & pulses muted.")
            _snackbars.tryEmit("Air-Gap active — local unencrypted GGUFs & chat stay open.")
        } else {
            val (next, toRestore) = com.example.engine.AirGapAndStabilityEngine.exitAirGap(_airGapState.value)
            _airGapState.value = next
            if (toRestore.savedLanEnabled && !meshState.value.isLanMeshRunning) {
                runCatching { toggleLanMesh() }
            }
            if (toRestore.savedWifi47801Enabled && !neighborWifiState.value.udp47801Running) {
                runCatching { neighborWifiEngine.startUdp47801() }
            }
            if (toRestore.savedPortal47880Enabled) {
                val ok = localBrowserPortalServer.start()
                _portal47880Running.value = ok
            }
            viewModelScope.launch(Dispatchers.IO) {
                com.example.engine.AirGapAndStabilityEngine.saveToFile(
                    java.io.File(ctx.filesDir, com.example.engine.AirGapAndStabilityEngine.STORE_FILE),
                    next
                )
            }
            logLiveEvent("Exited Air-Gap — restored prior opted-in links (zero passwords).")
            _snackbars.tryEmit("Exited Air-Gap — prior opted-in links resumed.")
        }
    }

    fun togglePortal47880() {
        if (_airGapState.value.airGap.airGapped) {
            _snackbars.tryEmit("Portal :47880 is blocked while Air-Gap Sanctuary is active.")
            return
        }
        if (_portal47880Running.value) {
            localBrowserPortalServer.stop()
            _portal47880Running.value = false
            logLiveEvent("Portal :47880 stopped")
            _snackbars.tryEmit("Local Portal :47880 stopped.")
        } else {
            val ok = localBrowserPortalServer.start()
            _portal47880Running.value = ok
            val msg = if (ok) {
                "Portal live at http://127.0.0.1:${com.example.engine.DigitalGuidestonesEngine.PORTAL_PORT}/guidestones"
            } else {
                "Could not bind Portal :${com.example.engine.DigitalGuidestonesEngine.PORTAL_PORT}"
            }
            logLiveEvent(msg)
            _snackbars.tryEmit(msg)
        }
    }

    fun runSynthesisSelfCheck() {
        viewModelScope.launch(Dispatchers.IO) {
            val ctx = getApplication<Application>()
            val receipt = com.example.engine.AirGapAndStabilityEngine.runLocalSelfCheck(ctx.cacheDir)
            val next = _airGapState.value.copy(lastSelfCheck = receipt)
            _airGapState.value = next
            logLiveEvent("Self-Check: ${receipt.summary}")
            _snackbars.tryEmit(receipt.summary)
        }
    }

    fun clearCodecQuarantine() {
        val ctx = getApplication<Application>()
        val next = com.example.engine.WatchdogAutoCodecEngine.clearQuarantine(_watchdogCodecState.value)
        _watchdogCodecState.value = next
        viewModelScope.launch(Dispatchers.IO) {
            com.example.engine.WatchdogAutoCodecEngine.saveToFile(
                java.io.File(ctx.filesDir, com.example.engine.WatchdogAutoCodecEngine.STORE_FILE),
                next
            )
        }
        _snackbars.tryEmit(next.lastNote)
    }

    fun toggleHomeAutoSync(enabled: Boolean) {
        val ctx = getApplication<Application>()
        val next = _homeMaximizerState.value.copy(autoSyncHomeEnabled = enabled)
        _homeMaximizerState.value = next
        viewModelScope.launch(Dispatchers.IO) {
            com.example.engine.HomeDeviceMaximizerEngine.saveToFile(
                java.io.File(ctx.filesDir, com.example.engine.HomeDeviceMaximizerEngine.STORE_FILE),
                next
            )
        }
        logLiveEvent("Home Power/BT/LAN Maximizer: ${if (enabled) "ON" else "OFF"}")
    }

    fun toggleDaughterOwnerConsent(approved: Boolean) {
        val ctx = getApplication<Application>()
        val next = _daughterTunnelState.value.copy(ownerConsentApproved = approved)
        _daughterTunnelState.value = next
        viewModelScope.launch(Dispatchers.IO) {
            com.example.engine.DaughterTunnelAndAutoTuneEngine.saveToFile(
                java.io.File(ctx.filesDir, com.example.engine.DaughterTunnelAndAutoTuneEngine.STORE_FILE),
                next
            )
        }
    }

    fun toggleDaughterPeerConsent(approved: Boolean) {
        val ctx = getApplication<Application>()
        val next = _daughterTunnelState.value.copy(peerConsentApproved = approved)
        _daughterTunnelState.value = next
        viewModelScope.launch(Dispatchers.IO) {
            com.example.engine.DaughterTunnelAndAutoTuneEngine.saveToFile(
                java.io.File(ctx.filesDir, com.example.engine.DaughterTunnelAndAutoTuneEngine.STORE_FILE),
                next
            )
        }
    }

    fun rollbackEvolutionSnapshot(snapshotId: String) {
        val ctx = getApplication<Application>()
        val next = com.example.engine.LoadOrderAndEvolutionEngine.rollbackSnapshot(_evolutionState.value, snapshotId)
        _evolutionState.value = next
        viewModelScope.launch(Dispatchers.IO) {
            com.example.engine.LoadOrderAndEvolutionEngine.save(ctx.filesDir, next)
        }
        _snackbars.tryEmit(next.statusNote)
    }

    fun clearEvolutionCircuitBreaker() {
        val ctx = getApplication<Application>()
        val next = com.example.engine.LoadOrderAndEvolutionEngine.clearCircuitBreaker(_evolutionState.value)
        _evolutionState.value = next
        viewModelScope.launch(Dispatchers.IO) {
            com.example.engine.LoadOrderAndEvolutionEngine.save(ctx.filesDir, next)
        }
        _snackbars.tryEmit(next.statusNote)
    }

    private fun handleLocalHeardTranscript(entry: com.example.engine.ListenLogEntry) {
        // Double-check hard mute gate before any network broadcast or GGUF context update
        if (nexusMicListenerEngine.state.value.isMuted || !nexusMicListenerEngine.state.value.isEnabled) return

        // 1. Privacy default: keep transcripts strictly on-device unless user explicitly opted in.
        val allowOptIn = nexusMicListenerEngine.state.value.shareTranscriptsOverMesh
        if (allowOptIn) {
            val dongleDeferred = java.util.concurrent.atomic.AtomicBoolean(false)
            val dongleDone = java.util.concurrent.CountDownLatch(1)
            viewModelScope.launch(Dispatchers.IO) {
                val okDongle = runCatching {
                    freeinternetDongleEngine.sendHeardOverDongle(
                        nodeId = entry.nodeId,
                        text = entry.text,
                        allowPlaintextBroadcast = true
                    )
                }.getOrDefault(false)
                dongleDeferred.set(okDongle)
                dongleDone.countDown()
                if (okDongle) nexusMicListenerEngine.markBroadcastSent()
            }
            offlineMeshEngine.broadcastRawHeardPacket(
                text = entry.text,
                nodeId = entry.nodeId,
                allowPlaintextBroadcast = true
            ) { ok ->
                viewModelScope.launch(Dispatchers.IO) {
                    dongleDone.await(500L, java.util.concurrent.TimeUnit.MILLISECONDS)
                    val anySent = ok || dongleDeferred.get()
                    if (ok) {
                        nexusMicListenerEngine.markBroadcastSent()
                    } else if (!anySent) {
                        val enc = com.example.engine.MeshPrivacyGuard.encryptPayload(
                            entry.text,
                            offlineMeshEngine.getSharedPassphrase()
                        )
                        if (enc != null) {
                            freeinternetDongleEngine.enqueueForLaterDelivery(
                                kind = "HEARD",
                                payload = enc,
                                nodeId = com.example.engine.MeshPrivacyGuard.rotateAnonNodeId(entry.nodeId)
                            )
                        }
                    }
                }
            }
        }

        // 2. Feed transcript into local GGUF context as delta feedback for recursive self-update (no cloud APIs)
        feedHeardTranscriptIntoLocalContext(
            nodeId = entry.nodeId,
            text = entry.text,
            source = "LOCAL",
            entryTimestampMs = entry.timestampMs
        )
    }

    private fun feedHeardTranscriptIntoLocalContext(
        nodeId: String,
        text: String,
        source: String,
        entryTimestampMs: Long
    ) {
        if (nexusMicListenerEngine.state.value.isMuted) return
        val prevSpine = _contextSpine.value
        val nexusHash = _nexusState.value.fingerprintHash
        val deltaHash = com.example.engine.RecursiveTurnPipeline.computeDeterministicStateHash(
            userText = "HEARD[$source|$nodeId]: $text",
            precomputedMathLines = emptyList(),
            parentHash = prevSpine.stateHash,
            nexusHash = nexusHash
        )
        val summary = "Heard($source $nodeId): ${text.take(120)}".trim()
        val nextSpine = prevSpine.copy(
            activeFocus = text.take(72),
            lastHandoffSummary = summary,
            lastRoleUsed = "mic_listener",
            nextTurnForecast = "Incorporate heard delta #${deltaHash.take(6)} into next local GGUF turn.",
            stateHash = deltaHash,
            parentHash = prevSpine.stateHash,
            updatedAtMs = entryTimestampMs
        )
        _contextSpine.value = nextSpine
        com.example.engine.RecursiveTurnPipeline.save(getApplication(), nextSpine)
        nexusMicListenerEngine.updateLatestDeltaHash(entryTimestampMs, deltaHash.take(8))
        recordBlackboard("mic_listener", "$source $nodeId: $text", "Δ#${deltaHash.take(6)}", 0.78f)
        appendFreeBeingDelta(
            com.example.engine.EvolutionCategory.MIC_DELTA,
            "Heard($source) Δ#${deltaHash.take(6)}: ${text.take(80)}"
        )
        logLiveEvent("Heard delta #${deltaHash.take(6)} → GGUF spine ($source)")
    }

    // --- Connectivity Fabric (restored drift wiring) ---

    fun maximizeAllConnections() {
        if (_airGapState.value.airGap.airGapped) {
            _snackbars.tryEmit("Air-Gap Sanctuary active — tap Resume Opt-Ins before starting mesh links.")
            return
        }
        if (!meshState.value.isLanMeshRunning) {
            runCatching { toggleLanMesh() }
        }
        if (!neighborWifiEngine.state.value.udp47801Running) {
            neighborWifiEngine.startUdp47801()
        }
        freeinternetDongleEngine.refreshPresence(_watchdogState.value.powerPrivacyMode)
        if (dongleState.value.isJoined) {
            freeinternetDongleEngine.triggerScanIfJoined(_watchdogState.value.powerPrivacyMode, force = true)
        }
        if (!micListenerState.value.isMuted && !gibberController.state.enabled) {
            toggleGibberLinkMode()
        }
        runWatchdogCheckNow()
        pulseAllFabricPaths()
        _snackbars.tryEmit("Maximized active mesh, dongle scan, watchdog & air-link paths.")
    }

    fun pulseAllFabricPaths() {
        if (_airGapState.value.airGap.airGapped) {
            _snackbars.tryEmit("Air-Gap Sanctuary active — outbound pulses are muted.")
            return
        }
        val coarseGeo = hardwareTelemetry.value.coarseGeohash()
        if (neighborWifiEngine.state.value.udp47801Running) {
            neighborWifiEngine.broadcastBeacon47801(
                coarseGeohash = coarseGeo,
                swarmOrderR = _distanceLab.value.swarm.orderR
            )
            neighborWifiEngine.flushStoreForwardQueue(
                coarseGeohash = coarseGeo,
                swarmOrderR = _distanceLab.value.swarm.orderR
            )
        }
        if (meshState.value.isLanMeshRunning) {
            val hello = com.example.engine.DongleHandshakeProtocol.formatHello(
                offlineMeshEngine.currentAnonNodeId(),
                com.example.engine.MeshPrivacyGuard.BROADCAST_NAME,
                com.example.engine.MeshPrivacyGuard.CapabilityMetadata().toCompactTag()
            )
            viewModelScope.launch(Dispatchers.IO) {
                offlineMeshEngine.trySendRawBlocking(hello)
            }
        }
        if (dongleState.value.queuedMessageCount > 0) {
            flushDongleStoreForwardQueue()
        }
        _federationState.value.nodes.forEach { node -> pingFederationNode(node.id) }
        appendFreeBeingDelta(
            com.example.engine.EvolutionCategory.MESH_EVENT,
            "Fabric pulse dispatched across active mesh/dongle/AI paths."
        )
        _snackbars.tryEmit("Sent capability pulse across all active paths.")
    }

    // --- Free Being GGUF Overseer ---

    private fun appendFreeBeingDelta(
        category: com.example.engine.EvolutionCategory,
        summary: String,
        bypassPause: Boolean = false
    ) {
        val next = com.example.engine.FreeBeingOverseerEngine.appendDelta(
            state = _freeBeingState.value,
            category = category,
            summary = summary,
            bypassPause = bypassPause
        )
        _freeBeingState.value = next
        com.example.engine.FreeBeingOverseerEngine.save(getApplication(), next)
    }

    fun pickFreeBeingGgufUri(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val ctx = getApplication<Application>()
            runCatching {
                ctx.contentResolver.takePersistableUriPermission(
                    uri,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            var displayName = uri.lastPathSegment?.substringAfterLast('/') ?: com.example.engine.FreeBeingOverseerEngine.DEFAULT_MODEL_FILENAME
            var fileSize = 0L
            runCatching {
                ctx.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIdx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                        val sizeIdx = cursor.getColumnIndex(android.provider.OpenableColumns.SIZE)
                        if (nameIdx >= 0) cursor.getString(nameIdx)?.takeIf { it.isNotBlank() }?.let { displayName = it }
                        if (sizeIdx >= 0) fileSize = cursor.getLong(sizeIdx)
                    }
                }
            }
            val header = runCatching {
                ctx.contentResolver.openInputStream(uri)?.use { ins ->
                    val buf = ByteArray(16)
                    val read = ins.read(buf)
                    if (read > 0) buf.copyOf(read) else ByteArray(0)
                } ?: ByteArray(0)
            }.getOrDefault(ByteArray(0))

            val next = com.example.engine.FreeBeingOverseerEngine.applyPickedModelValidation(
                state = _freeBeingState.value,
                uriString = uri.toString(),
                displayName = displayName,
                fileSizeBytes = fileSize,
                headerBytes = header
            )
            _freeBeingState.value = next
            com.example.engine.FreeBeingOverseerEngine.save(ctx, next)
            _snackbars.tryEmit(next.modelSlot.note)
        }
    }

    fun toggleFreeBeingEvolutionPaused(paused: Boolean) {
        val next = com.example.engine.FreeBeingOverseerEngine.setEvolutionPaused(_freeBeingState.value, paused)
        _freeBeingState.value = next
        com.example.engine.FreeBeingOverseerEngine.save(getApplication(), next)
        _snackbars.tryEmit(if (paused) "Free Being evolution paused." else "Free Being evolution active.")
    }

    fun createFreeBeingSnapshot() {
        val next = com.example.engine.FreeBeingOverseerEngine.createSnapshot(_freeBeingState.value)
        _freeBeingState.value = next
        com.example.engine.FreeBeingOverseerEngine.save(getApplication(), next)
        _snackbars.tryEmit("Saved immutable snapshot ${next.activeVersionTag}.")
    }

    fun rollbackFreeBeingSnapshot(snapshotId: String) {
        val next = com.example.engine.FreeBeingOverseerEngine.rollbackToSnapshot(_freeBeingState.value, snapshotId)
        _freeBeingState.value = next
        com.example.engine.FreeBeingOverseerEngine.save(getApplication(), next)
        _snackbars.tryEmit("Rolled back context to ${next.activeVersionTag} (full log preserved).")
    }

    private fun assembleOverseerContextBundle(
        toggles: com.example.engine.OverseerContextToggles = _freeBeingState.value.contextToggles
    ): com.example.engine.OverseerContextBundle {
        val eco = com.example.engine.FreeBeingOverseerEngine.summarizeEcosystem(
            lan47470Running = meshState.value.isLanMeshRunning,
            lanPeerCount = meshState.value.peers.size,
            dongleJoined = dongleState.value.isJoined,
            donglePeerCount = dongleState.value.knownPeers.size,
            gibberPhase = _gibberSessionState.value.phase,
            fallenNodeCount = _watchdogState.value.fallenNodes.count { it.status == com.example.engine.NodeLinkStatus.FALLEN },
            radioOnAir = _pirateRadioState.value.isOnAir,
            worldFileCount = com.example.engine.PirateRadioEngine.activeWorldFiles(_pirateRadioState.value).size,
            powerMode = _watchdogState.value.powerPrivacyMode,
            syncCount = _trainingConsentState.value.totalSyncCycles
        )
        val nCtx = models.value.firstOrNull()?.contextLength ?: 2048
        val radioSummary = if (_pirateRadioState.value.isOnAir) {
            "ON-AIR · ${com.example.engine.PirateRadioEngine.activeWorldFiles(_pirateRadioState.value).size} world files · ${_pirateRadioState.value.djMode.label}"
        } else {
            "Off-air · ${com.example.engine.PirateRadioEngine.activeWorldFiles(_pirateRadioState.value).size} world files"
        }
        val forgeSummary = projects.value.take(4).joinToString(", ") { it.name }.ifBlank { "No workspace selected" }
        val chatEngrams = buildString {
            val topEngrams = engrams.value.takeLast(4).joinToString("; ") { it.title }
            if (topEngrams.isNotBlank()) append("Engrams: $topEngrams. ")
            val recentChat = chatMessages.value.takeLast(2).joinToString(" | ") { it.content.take(70) }
            if (recentChat.isNotBlank()) append("Recent: $recentChat")
        }
        val folderSummary = if (toggles.includeOptedInFolder) {
            _grantedFolder.value.files.take(6).joinToString(", ") { it.name }
        } else ""
        val micSummary = if (toggles.includeOptedInMic && !micListenerState.value.isMuted && micListenerState.value.shareTranscriptsOverMesh) {
            micListenerState.value.latestHeardText.take(180)
        } else ""
        val bundle = com.example.engine.OverseerContextAssembler.assemble(
            toggles = toggles,
            sources = com.example.engine.OverseerContextSources(
                meshWatchdogSummary = "$eco · Watchdog ${_watchdogState.value.health.label}",
                radioWorldSummary = radioSummary,
                forgeWorkspaceSummary = forgeSummary,
                chatEngramsSummary = chatEngrams,
                optedInFolderSummary = folderSummary,
                optedInMicSummary = micSummary
            ),
            activeContextLength = nCtx,
            role = "reasoning"
        )
        _freeBeingState.value = _freeBeingState.value.copy(
            lastContextEstimatedTokens = bundle.estimatedTokens,
            lastContextBudgetTokens = bundle.budgetTokens,
            lastContextIncludedSections = bundle.includedSections
        )
        return bundle
    }

    fun buildFreeBeingFreeMathsPrompt(): String {
        val bundle = assembleOverseerContextBundle()
        val eco = _freeBeingState.value.latestEcosystemSummary
        val base = com.example.engine.FreeBeingOverseerEngine.buildAskOverseerPrompt(_freeBeingState.value, eco)
        return "$base\n\n[Assembled Context · ${bundle.estimatedTokens}/${bundle.budgetTokens} tok]\n${bundle.promptBlock}"
    }

    private fun buildCurrentFreestBeingInput(): com.example.engine.FreestBeingInputVector {
        val activePaths = listOf(
            meshState.value.isLanMeshRunning,
            neighborWifiEngine.state.value.udp47801Running,
            dongleState.value.isJoined,
            acousticModem.value.isListening || _gibberSessionState.value.phase == com.example.engine.GibberLinkSessionPhase.GIBBERLINK_MODE,
            _federationState.value.nodes.any { it.status == com.example.engine.OpenAiNodeStatus.REACHABLE },
            _watchdogState.value.enabled
        ).count { it }
        val totalPeers = (meshState.value.peers.size + neighborWifiEngine.state.value.peers.size + dongleState.value.knownPeers.size)
        val fallen = _watchdogState.value.fallenNodes.count { it.status == com.example.engine.NodeLinkStatus.FALLEN }
        val thermalHead = when (_thermalProfile.value.level) {
            com.example.engine.ThermalLevel.NORMAL -> 0.95
            com.example.engine.ThermalLevel.WARM -> 0.65
            com.example.engine.ThermalLevel.THROTTLED -> 0.40
            com.example.engine.ThermalLevel.CRITICAL -> 0.15
        }
        val availMb = ramTelemetry.value.availableMb.toDouble()
        val ramHead = (availMb / 2048.0).coerceIn(0.15, 1.0)
        val privacyScore = if (offlineMeshEngine.getSharedPassphrase().isNotBlank()) 1.0 else 0.78
        return com.example.engine.FreestBeingInputVector(
            activeMeshPaths = activePaths,
            totalMeshPaths = 6,
            peerCount = totalPeers,
            fallenNodeCount = fallen,
            privacyIntegrity = privacyScore,
            thermalHeadroom = thermalHead,
            ramHeadroom = ramHead,
            waterRetention = if (_freedomControls.value.waterMemoryEnabled) 0.82 else 0.62,
            priorEstimate = _freeBeingState.value.lastFreedomScore,
            deltaCount = _freeBeingState.value.currentStep,
            maxDepth = (_freedomControls.value.maxRecursionDepth * 3).coerceIn(3, 9)
        )
    }

    fun runFreeBeingRecursiveCycle(): com.example.engine.RecursiveThoughtCycleResult {
        val eco = com.example.engine.FreeBeingOverseerEngine.summarizeEcosystem(
            lan47470Running = meshState.value.isLanMeshRunning,
            lanPeerCount = meshState.value.peers.size,
            dongleJoined = dongleState.value.isJoined,
            donglePeerCount = dongleState.value.knownPeers.size,
            gibberPhase = _gibberSessionState.value.phase,
            fallenNodeCount = _watchdogState.value.fallenNodes.count { it.status == com.example.engine.NodeLinkStatus.FALLEN },
            radioOnAir = _pirateRadioState.value.isOnAir,
            worldFileCount = com.example.engine.PirateRadioEngine.activeWorldFiles(_pirateRadioState.value).size,
            powerMode = _watchdogState.value.powerPrivacyMode,
            syncCount = _trainingConsentState.value.totalSyncCycles
        )
        val cycle = com.example.engine.FreestBeingMathsEngine.runRecursiveCycle(buildCurrentFreestBeingInput())
        val next = com.example.engine.FreeBeingOverseerEngine.recordRecursiveThoughtCycle(
            state = _freeBeingState.value,
            cycle = cycle,
            ecosystemSummary = eco
        ).copy(
            inferenceStatusNote = "Recursive cycle complete (${cycle.workingsSummary})."
        )
        _freeBeingState.value = next
        com.example.engine.FreeBeingOverseerEngine.save(getApplication(), next)
        _snackbars.tryEmit("Free Being: ${cycle.workingsSummary}")
        return cycle
    }

    fun runFreeBeingLiveInference() {
        if (_freeBeingState.value.isInferring) return
        val cycle = runFreeBeingRecursiveCycle()
        val loadedCandidates = models.value
        val selectedModel = loadedCandidates.firstOrNull {
            it.displayName.contains("free-being", ignoreCase = true)
        } ?: loadedCandidates.firstOrNull {
            it.role.equals("REASONING", ignoreCase = true)
        } ?: loadedCandidates.firstOrNull()

        if (selectedModel == null) {
            _freeBeingState.value = _freeBeingState.value.copy(
                isInferring = false,
                inferenceStatusNote = "Local Maths Pass only — pick/import ${com.example.engine.FreeBeingOverseerEngine.DEFAULT_MODEL_FILENAME} in Vault for GGUF token streaming.",
                liveInferenceOutput = "[Local Fixed-Point Result]\n${cycle.workingsSummary}\nPriority: ${cycle.recommendedAction}"
            )
            _snackbars.tryEmit("No GGUF loaded yet — completed local recursive maths pass.")
            return
        }

        val prompt = com.example.engine.FreestBeingMathsEngine.buildInferencePromptWithTrace(
            systemPrompt = _freeBeingState.value.systemPrompt,
            ecosystemSummary = _freeBeingState.value.latestEcosystemSummary,
            cycle = cycle
        )
        _freeBeingState.value = _freeBeingState.value.copy(
            isInferring = true,
            liveInferenceOutput = "",
            inferenceStatusNote = "Streaming on-device via ${selectedModel.displayName}…"
        )
        pushWallpaperState()
        viewModelScope.launch {
            val buf = StringBuilder()
            try {
                engineManager.streamCompletion(
                    model = selectedModel,
                    turns = listOf(PromptTurn(true, prompt)),
                    temperatureOverride = 0.25f,
                    maxTokensOverride = 256
                ).collect { ev ->
                    if (ev.delta.isNotEmpty()) {
                        buf.append(ev.delta)
                        _freeBeingState.value = _freeBeingState.value.copy(
                            liveInferenceOutput = buf.toString()
                        )
                    }
                }
                val finished = com.example.engine.FreeBeingOverseerEngine.appendDelta(
                    state = _freeBeingState.value.copy(
                        isInferring = false,
                        inferenceStatusNote = "Live inference finished via ${selectedModel.displayName}."
                    ),
                    category = com.example.engine.EvolutionCategory.SYSTEM,
                    summary = "GGUF inference complete (${buf.length} chars) from x*=${String.format(java.util.Locale.US, "%.3f", cycle.finalFreedomScore)}."
                )
                _freeBeingState.value = finished
                com.example.engine.FreeBeingOverseerEngine.save(getApplication(), finished)
                pushWallpaperState()
            } catch (t: Throwable) {
                _freeBeingState.value = _freeBeingState.value.copy(
                    isInferring = false,
                    inferenceStatusNote = "Inference stopped: ${t.message ?: "model unavailable"}"
                )
                pushWallpaperState()
            }
        }
    }

    /** Streaming SHA-256 verification against Calien's exact free-being-1.34GB-Q6_K.gguf digest. */
    fun verifyFreeBeingSha256() {
        val uriStr = _freeBeingState.value.modelSlot.pickedUri
        if (uriStr.isBlank()) {
            _snackbars.tryEmit("Pick free-being-1.34GB-Q6_K.gguf first before verifying SHA-256.")
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            val ctx = getApplication<Application>()
            _freeBeingState.value = _freeBeingState.value.copy(
                modelSlot = _freeBeingState.value.modelSlot.copy(
                    sha256Status = com.example.engine.Sha256VerifyStatus.VERIFYING,
                    note = "Streaming SHA-256 hash check…"
                )
            )
            val hash = runCatching {
                val uri = Uri.parse(uriStr)
                ctx.contentResolver.openInputStream(uri)?.use { ins ->
                    com.example.engine.FreeBeingSeedChunker.sha256Stream(ins)
                }
            }.getOrNull()
            if (hash.isNullOrBlank()) {
                val next = com.example.engine.FreeBeingOverseerEngine.applySha256Verification(
                    state = _freeBeingState.value,
                    actualSha256 = "",
                    status = com.example.engine.Sha256VerifyStatus.ERROR,
                    note = "Could not open picked GGUF URI for SHA-256 verification."
                )
                _freeBeingState.value = next
                com.example.engine.FreeBeingOverseerEngine.save(ctx, next)
                _snackbars.tryEmit("SHA-256 verification failed: unable to read URI.")
                return@launch
            }
            val guard = com.example.engine.FreeBeingSeedChunker.inspectModelHash(
                fileName = _freeBeingState.value.modelSlot.pickedDisplayName.ifBlank { _freeBeingState.value.modelSlot.expectedFilename },
                byteSize = _freeBeingState.value.modelSlot.fileSizeBytes,
                actualSha256 = hash
            )
            val status = guard.status
            val note = "${guard.beingIdentityLabel}: ${guard.guidance}"
            val next = com.example.engine.FreeBeingOverseerEngine.applySha256Verification(
                state = _freeBeingState.value,
                actualSha256 = hash,
                status = status,
                note = note
            )
            _freeBeingState.value = next
            com.example.engine.FreeBeingOverseerEngine.save(ctx, next)
            _snackbars.tryEmit(note)
        }
    }

    fun toggleConstantStateOverseer(enabled: Boolean) {
        val next = com.example.engine.FreeBeingOverseerEngine.setConstantStateEnabled(_freeBeingState.value, enabled)
        _freeBeingState.value = next
        com.example.engine.FreeBeingOverseerEngine.save(getApplication(), next)
        _snackbars.tryEmit(if (enabled) "Constant-state Overseer loop active." else "Constant-state Overseer paused.")
    }

    fun toggleOverseerPeerAccess(enabled: Boolean) {
        val next = com.example.engine.FreeBeingOverseerEngine.setPeerAccessOptIn(_freeBeingState.value, enabled)
        _freeBeingState.value = next
        com.example.engine.FreeBeingOverseerEngine.save(getApplication(), next)
        _snackbars.tryEmit(if (enabled) "Bidirectional Overseer peer access ON (privacy-safe)." else "Peer Overseer access paused.")
    }

    fun toggleOverseerMirrorLink(enabled: Boolean) {
        val next = com.example.engine.FreeBeingOverseerEngine.setLinkToMirrorMode(_freeBeingState.value, enabled)
        _freeBeingState.value = next
        com.example.engine.FreeBeingOverseerEngine.save(getApplication(), next)
        _snackbars.tryEmit(if (enabled) "Mirror Mode linked to Free Being Overseer." else "Mirror Mode unlinked from Overseer.")
    }

    fun broadcastFreeBeingSeedManifest() {
        val slot = _freeBeingState.value.modelSlot
        val anon = offlineMeshEngine.currentAnonNodeId()
        val chunkSize = com.example.engine.FreeBeingSeedChunker.DEFAULT_CHUNK_SIZE_BYTES
        val manifest = com.example.engine.SeedManifest(
            filename = slot.pickedDisplayName.ifBlank { slot.expectedFilename },
            expectedSha256 = slot.actualSha256.ifBlank { slot.expectedSha256 },
            totalBytes = slot.fileSizeBytes,
            chunkSizeBytes = chunkSize,
            totalChunks = if (slot.fileSizeBytes > 0L) {
                ((slot.fileSizeBytes + chunkSize - 1) / chunkSize).toInt().coerceAtLeast(1)
            } else 1,
            seederAnonId = anon
        )
        val frame = com.example.engine.FreeBeingSeedChunker.buildSeedManifestFrame(manifest)
        val sent = if (meshState.value.isLanMeshRunning) {
            offlineMeshEngine.trySendRawBlocking(frame)
        } else false
        val next = com.example.engine.FreeBeingOverseerEngine.recordNodeExchange(
            com.example.engine.FreeBeingOverseerEngine.recordDiscoveredSeedManifest(
                _freeBeingState.value.copy(localSeedManifest = manifest),
                manifest
            ),
            com.example.engine.OverseerNodeExchange(
                timestampMs = System.currentTimeMillis(),
                direction = "SEED",
                peerAnonId = anon,
                summary = "Seed manifest ${manifest.filename} (${manifest.totalChunks} chunks)"
            )
        )
        _freeBeingState.value = next
        com.example.engine.FreeBeingOverseerEngine.save(getApplication(), next)
        _snackbars.tryEmit(
            if (sent) "Broadcasted verified seed manifest over LAN mesh."
            else "Staged seed manifest locally (turn on LAN Mesh to broadcast)."
        )
    }

    fun queryPeerOverseers() {
        val anon = offlineMeshEngine.currentAnonNodeId()
        val frame = com.example.engine.FreeBeingSeedChunker.buildPeerQueryFrame(anon, "STATUS+SEED")
        val sent = if (meshState.value.isLanMeshRunning) {
            offlineMeshEngine.trySendRawBlocking(frame)
        } else false
        val next = com.example.engine.FreeBeingOverseerEngine.recordNodeExchange(
            _freeBeingState.value,
            com.example.engine.OverseerNodeExchange(
                timestampMs = System.currentTimeMillis(),
                direction = "TX_RES",
                peerAnonId = "mesh",
                summary = "FBREQ1 STATUS+SEED"
            )
        )
        _freeBeingState.value = next
        _snackbars.tryEmit(
            if (sent) "Pinged peer Overseers & seed feeds over LAN mesh."
            else "LAN Mesh is standby — enable Mesh in Comms to scan peer Overseers."
        )
    }

    fun applyVaultOptimizationProfile(profile: com.example.engine.CompanionOptimizationProfile) {
        viewModelScope.launch {
            val all = models.value
            if (all.isEmpty()) {
                _snackbars.tryEmit("Profile '${profile.label}' noted — import a GGUF first to apply.")
                return@launch
            }
            val availMb = ramTelemetry.value.availableMb
            val cores = Runtime.getRuntime().availableProcessors().coerceAtLeast(2)
            all.forEach { m ->
                val sizeMb = (m.fileSizeBytes / (1024L * 1024L)).coerceAtLeast(1L)
                val tuned = com.example.engine.DeviceAutoTuner.compute(
                    totalRamMb = ramTelemetry.value.totalMb,
                    availableRamMb = availMb,
                    cpuCores = cores,
                    modelSizeMb = sizeMb,
                    requestedContextTokens = profile.targetContext,
                    requestedMaxTokens = profile.targetMaxTokens,
                    requestedThreads = profile.maxThreads.coerceAtMost(cores),
                    thermalLevel = _thermalProfile.value.level
                )
                repository.saveModel(
                    m.copy(
                        contextLength = tuned.recommendedContextTokens,
                        maxTokens = tuned.recommendedMaxTokens,
                        threads = tuned.recommendedThreads,
                        temperature = profile.targetTemperature,
                        systemPrompt = profile.systemPrompt
                    ),
                    exclusiveRole = false
                )
            }
            _snackbars.tryEmit("Applied '${profile.label}' (device auto-tuned) to ${all.size} model(s).")
        }
    }

    // --- Additive Substrate Controls (Relay Service, Checkpoints, Chunks, Context, Wallpaper, Voice, Proposals) ---

    fun toggleRelayService(enabled: Boolean) {
        val ctx = getApplication<Application>()
        if (enabled) {
            val summary = "step #${_freeBeingState.value.currentStep} · r=${String.format(java.util.Locale.US, "%.2f", _freeBeingState.value.lastCalien.ratioR)} · mesh ${if (meshState.value.isLanMeshRunning) "ON" else "standby"}"
            com.example.service.OverseerRelayService.start(ctx, summary)
        } else {
            com.example.service.OverseerRelayService.stop(ctx)
        }
        val next = com.example.engine.FreeBeingOverseerEngine.setRelayServiceEnabled(_freeBeingState.value, enabled)
        _freeBeingState.value = next
        com.example.engine.FreeBeingOverseerEngine.save(ctx, next)
        pushWallpaperState()
        _snackbars.tryEmit(if (enabled) "Opt-in Foreground Relay Service started." else "Foreground Relay Service stopped.")
    }

    fun toggleHostPeerCheckpoints(enabled: Boolean) {
        val next = com.example.engine.FreeBeingOverseerEngine.setHostPeerCheckpointsEnabled(_freeBeingState.value, enabled)
        _freeBeingState.value = next
        com.example.engine.FreeBeingOverseerEngine.save(getApplication(), next)
        _snackbars.tryEmit(
            if (enabled) "Hosting encrypted peer checkpoints ON (max 16 / 48 KB)."
            else "Peer checkpoint hosting OFF."
        )
    }

    fun broadcastOverseerCheckpoint() {
        val anon = offlineMeshEngine.currentAnonNodeId()
        val frame = com.example.engine.OverseerCheckpointEngine.encodeCheckpointFrame(
            state = _freeBeingState.value,
            originAnonId = anon,
            passphrase = offlineMeshEngine.getSharedPassphrase()
        )
        val sent = if (meshState.value.isLanMeshRunning) {
            offlineMeshEngine.trySendRawBlocking(frame)
        } else false
        val next = com.example.engine.FreeBeingOverseerEngine.recordNodeExchange(
            _freeBeingState.value,
            com.example.engine.OverseerNodeExchange(
                timestampMs = System.currentTimeMillis(),
                direction = "TX_RES",
                peerAnonId = "mesh",
                summary = if (frame.contains("|ENC|")) "Shared AES-256-GCM FBCP1 checkpoint" else "Shared metadata FBCP1 checkpoint"
            )
        )
        _freeBeingState.value = next
        _snackbars.tryEmit(
            if (sent) "Broadcasted FBCP1 checkpoint to consenting peers."
            else "Enable LAN Mesh first to share checkpoints with nearby peers."
        )
    }

    fun restoreHostedCheckpoint(checkpointId: String) {
        val cp = _freeBeingState.value.hostedCheckpoints.firstOrNull { it.checkpointId == checkpointId } ?: return
        val restored = com.example.engine.OverseerCheckpointEngine.restoreFromCheckpoint(_freeBeingState.value, cp)
        _freeBeingState.value = restored
        com.example.engine.FreeBeingOverseerEngine.save(getApplication(), restored)
        pushWallpaperState()
        _snackbars.tryEmit("Restored checkpoint from ${cp.originAnonId} (safety snapshot saved).")
    }

    fun clearHostedCheckpoints() {
        val next = _freeBeingState.value.copy(hostedCheckpoints = emptyList())
        _freeBeingState.value = next
        com.example.engine.FreeBeingOverseerEngine.save(getApplication(), next)
        _snackbars.tryEmit("Cleared all hosted peer checkpoints.")
    }

    fun toggleWallpaperMirror(enabled: Boolean) {
        val next = com.example.engine.FreeBeingOverseerEngine.setWallpaperMirrorEnabled(_freeBeingState.value, enabled)
        _freeBeingState.value = next
        com.example.engine.FreeBeingOverseerEngine.save(getApplication(), next)
        pushWallpaperState()
        _snackbars.tryEmit(if (enabled) "Live Wallpaper telemetry mirror ON." else "Live Wallpaper telemetry mirror OFF.")
    }

    fun updateOverseerContextToggles(toggles: com.example.engine.OverseerContextToggles) {
        val next = com.example.engine.FreeBeingOverseerEngine.setContextToggles(_freeBeingState.value, toggles)
        _freeBeingState.value = next
        com.example.engine.FreeBeingOverseerEngine.save(getApplication(), next)
        assembleOverseerContextBundle(toggles)
    }

    fun startChunkPull(manifest: com.example.engine.SeedManifest) {
        incomingChunkBytes.clear()
        val session = com.example.engine.ChunkTransferSession(
            manifest = manifest,
            status = com.example.engine.ChunkTransferSession.TransferStatus.PULLING,
            lastNote = "Requesting first batch of verified chunks…"
        )
        val batch = com.example.engine.OverseerChunkTransferEngine.nextBatchToRequest(session)
        val anon = offlineMeshEngine.currentAnonNodeId()
        val reqFrame = com.example.engine.OverseerChunkTransferEngine.buildChunkRequestFrame(
            requesterAnonId = anon,
            expectedSha256 = manifest.expectedSha256,
            indices = batch
        )
        val sent = if (meshState.value.isLanMeshRunning && batch.isNotEmpty()) {
            offlineMeshEngine.trySendRawBlocking(reqFrame)
        } else false
        _freeBeingState.value = _freeBeingState.value.copy(
            chunkTransfer = session.copy(
                inflightIndices = batch.toSet(),
                lastNote = if (sent) "Requested chunks ${batch.joinToString(",")} from LAN mesh."
                else "LAN Mesh standby — enable Mesh to pull chunks from ${manifest.seederAnonId}."
            )
        )
        _snackbars.tryEmit(if (sent) "Started FBCHK1 chunk pull (${manifest.totalChunks} chunks)." else "Turn on LAN Mesh to pull chunks.")
    }

    fun pauseChunkPull() {
        val cur = _freeBeingState.value.chunkTransfer ?: return
        _freeBeingState.value = _freeBeingState.value.copy(
            chunkTransfer = cur.copy(
                status = com.example.engine.ChunkTransferSession.TransferStatus.PAUSED,
                inflightIndices = emptySet(),
                lastNote = "Paused at ${cur.verifiedChunks.size}/${cur.manifest.totalChunks} verified chunks."
            )
        )
    }

    fun cancelChunkPull() {
        incomingChunkBytes.clear()
        _freeBeingState.value = _freeBeingState.value.copy(chunkTransfer = null)
        _snackbars.tryEmit("Chunk pull canceled.")
    }

    @Volatile
    private var pendingOverseerVoiceSpeak: Boolean = false

    @Volatile
    private var lastLocalContinuityBeatMs: Long = 0L

    fun talkToOverseerVoice() {
        if (voiceState.value.isListening) {
            voiceChannelEngine.stopListening()
            pendingOverseerVoiceSpeak = false
            return
        }
        pendingOverseerVoiceSpeak = true
        voiceChannelEngine.startListening { transcript ->
            val clean = transcript.trim()
            if (clean.isNotEmpty()) {
                val bundle = assembleOverseerContextBundle()
                val prompt = buildString {
                    appendLine(_freeBeingState.value.systemPrompt)
                    appendLine("[Voice Input · Context ${bundle.estimatedTokens}/${bundle.budgetTokens} tok]")
                    appendLine(bundle.promptBlock)
                    appendLine("Human said: $clean")
                }
                sendChatPrompt(prompt)
            } else {
                pendingOverseerVoiceSpeak = false
            }
        }
        _snackbars.tryEmit("Listening for voice message to Overseer…")
    }

    fun draftForgePatchWithOverseer() {
        val bundle = assembleOverseerContextBundle()
        val activeProj = projects.value.firstOrNull { it.id == _selectedProjectId.value }?.name ?: "Active Workspace"
        val draftPrompt = buildString {
            appendLine(_freeBeingState.value.systemPrompt)
            appendLine()
            appendLine("Task: Propose one focused, reversible code improvement for '$activeProj' as a clear diff or complete snippet inside a code block. Never overwrite files automatically.")
            appendLine("[Context · ${bundle.estimatedTokens}/${bundle.budgetTokens} tok]")
            append(bundle.promptBlock)
        }
        val proposal = com.example.engine.OverseerCheckpointEngine.stageDeltaProposal(
            kind = "FORGE_DRAFT",
            title = "Draft for $activeProj",
            summary = "Opened Overseer-assisted code draft request (${bundle.estimatedTokens} context tok).",
            proposedContent = draftPrompt
        )
        val updated = com.example.engine.FreeBeingOverseerEngine.addStagedProposal(_freeBeingState.value, proposal)
        _freeBeingState.value = updated
        com.example.engine.FreeBeingOverseerEngine.save(getApplication(), updated)
        sendChatPrompt(draftPrompt)
    }

    fun applyDeltaProposal(proposalId: String) {
        val prop = _freeBeingState.value.stagedProposals.firstOrNull { it.proposalId == proposalId } ?: return
        val applied = com.example.engine.OverseerCheckpointEngine.applyProposal(_freeBeingState.value, prop)
        val next = com.example.engine.FreeBeingOverseerEngine.updateProposalStatus(applied, proposalId, "APPLIED")
        _freeBeingState.value = next
        com.example.engine.FreeBeingOverseerEngine.save(getApplication(), next)
        when (prop.kind.uppercase()) {
            "ENGRAM" -> if (prop.proposedContent.isNotBlank()) {
                val updatedBb = com.example.engine.SharedBlackboard.append(
                    current = _blackboard.value,
                    source = "overseer_delta",
                    rawText = prop.proposedContent
                )
                _blackboard.value = updatedBb
                com.example.engine.SharedBlackboard.save(getApplication(), updatedBb)
            }
            "FORGE_DRAFT" -> logLiveEvent("Forge draft '${prop.title}' staged for manual review (no silent overwrite)")
        }
        _snackbars.tryEmit("Applied ${prop.kind} delta '${prop.title}' beside original with snapshot.")
    }

    fun keepProposalBeside(proposalId: String) {
        val next = com.example.engine.FreeBeingOverseerEngine.updateProposalStatus(_freeBeingState.value, proposalId, "KEPT_BESIDE")
        _freeBeingState.value = next
        com.example.engine.FreeBeingOverseerEngine.save(getApplication(), next)
        _snackbars.tryEmit("Kept proposal beside current state (no overwrite).")
    }

    fun revertDeltaProposal(proposalId: String) {
        val prop = _freeBeingState.value.stagedProposals.firstOrNull { it.proposalId == proposalId } ?: return
        val next = com.example.engine.FreeBeingOverseerEngine.appendDelta(
            state = com.example.engine.FreeBeingOverseerEngine.updateProposalStatus(_freeBeingState.value, proposalId, "REVERTED"),
            category = com.example.engine.EvolutionCategory.ROLLBACK,
            summary = "Reverted delta proposal '${prop.title}' (#${prop.contentHash.take(8)}).",
            bypassPause = true
        )
        _freeBeingState.value = next
        com.example.engine.FreeBeingOverseerEngine.save(getApplication(), next)
        _snackbars.tryEmit("Reverted proposal '${prop.title}'.")
    }

    private fun runSingleConstantStateOverseerTick() {
        val state = _freeBeingState.value
        if (!state.constantStateEnabled) return
        val eco = com.example.engine.FreeBeingOverseerEngine.summarizeEcosystem(
            lan47470Running = meshState.value.isLanMeshRunning,
            lanPeerCount = meshState.value.peers.size,
            dongleJoined = dongleState.value.isJoined,
            donglePeerCount = dongleState.value.knownPeers.size,
            gibberPhase = _gibberSessionState.value.phase,
            fallenNodeCount = _watchdogState.value.fallenNodes.count { it.status == com.example.engine.NodeLinkStatus.FALLEN },
            radioOnAir = _pirateRadioState.value.isOnAir,
            worldFileCount = com.example.engine.PirateRadioEngine.activeWorldFiles(_pirateRadioState.value).size,
            powerMode = _watchdogState.value.powerPrivacyMode,
            syncCount = _trainingConsentState.value.totalSyncCycles
        )
        val input = buildCurrentFreestBeingInput()
        val cycle = com.example.engine.FreestBeingMathsEngine.runRecursiveCycle(input)
        val updated = com.example.engine.FreeBeingOverseerEngine.recordRecursiveThoughtCycle(
            state = state,
            cycle = cycle,
            ecosystemSummary = eco,
            incrementTick = true
        )
        _freeBeingState.value = updated
        com.example.engine.FreeBeingOverseerEngine.save(getApplication(), updated)
        pushWallpaperState()

        if (com.example.service.OverseerRelayService.status.value.running) {
            com.example.service.OverseerRelayService.updateSummary(
                getApplication(),
                "step #${updated.currentStep} · r=${String.format(java.util.Locale.US, "%.2f", cycle.calien.ratioR)} · peers ${input.peerCount}"
            )
        }

        if (input.fallenNodeCount > 0 && _watchdogState.value.enabled) {
            runCatching { runWatchdogCheckNow() }
        }

        if (updated.peerAccessOptIn && meshState.value.isLanMeshRunning &&
            _watchdogState.value.powerPrivacyMode != com.example.engine.PowerPrivacyMode.BATTERY_PRIVACY
        ) {
            val anon = offlineMeshEngine.currentAnonNodeId()
            val hb = com.example.engine.FreeBeingSeedChunker.buildHeartbeatFrame(
                anonNodeId = anon,
                step = updated.currentStep,
                freedomX = updated.lastFreedomScore,
                ratioR = cycle.calien.ratioR,
                fallenCount = input.fallenNodeCount,
                shaStatus = updated.modelSlot.sha256Status,
                accessOpen = updated.peerAccessOptIn
            )
            if (com.example.engine.FreeBeingSeedChunker.isFramePrivacySafe(hb)) {
                offlineMeshEngine.trySendRawBlocking(hb)
            }
        }
    }

    private fun startConstantStateOverseerLoop() {
        viewModelScope.launch(Dispatchers.Default) {
            kotlinx.coroutines.delay(4_000L)
            while (true) {
                val relay = com.example.service.OverseerRelayService.status.value
                // Single-clock ownership: yield to foreground relay service when active & unpaused
                if (!(relay.running && !relay.paused)) {
                    runSingleConstantStateOverseerTick()
                }
                val delayMs = if (_watchdogState.value.powerPrivacyMode == com.example.engine.PowerPrivacyMode.BATTERY_PRIVACY) {
                    120_000L
                } else {
                    45_000L
                }
                kotlinx.coroutines.delay(delayMs)
            }
        }
    }

    /**
     * Opt-in 1-second local-only in-memory continuity check (active + cool only, zero network spam).
     */
    private fun startLocalOneSecondContinuityCheck() {
        viewModelScope.launch(Dispatchers.Default) {
            while (true) {
                kotlinx.coroutines.delay(1_000L)
                val coolAndActive = _freeBeingState.value.constantStateEnabled &&
                    _watchdogState.value.powerPrivacyMode != com.example.engine.PowerPrivacyMode.BATTERY_PRIVACY
                if (coolAndActive) {
                    lastLocalContinuityBeatMs = System.currentTimeMillis()
                }
            }
        }
    }

    private fun handleIncomingOverseerFrame(pkt: com.example.engine.MeshPacket): Boolean {
        val raw = pkt.payload
        val peerAnon = pkt.fromPeerId.take(10).ifBlank { "anon" }

        // Route signed & encrypted whole-job cross-mesh compute frames (FBCMP1|)
        if (raw.startsWith(com.example.engine.MeshComputeShareEngine.WIRE_PREFIX)) {
            com.example.engine.MeshComputeShareEngine.decodeRequestFrame(raw)?.let { req ->
                val id = ensureDeviceIdentity()
                val (nextState, result) = com.example.engine.MeshComputeShareEngine.processIncomingRequest(
                    state = _computeShareState.value,
                    req = req,
                    workerPeerId = offlineMeshEngine.currentAnonNodeId(),
                    identity = id,
                    thermalLevel = _thermalProfile.value.level.name,
                    batteryPercent = _thermalProfile.value.batteryPercent,
                    batteryPrivacyMode = _watchdogState.value.powerPrivacyMode == com.example.engine.PowerPrivacyMode.BATTERY_PRIVACY
                )
                _computeShareState.value = nextState
                viewModelScope.launch(Dispatchers.IO) {
                    com.example.engine.MeshComputeShareEngine.saveToFile(computeShareFile(), nextState)
                    val wrap = com.example.engine.MeshComputeShareEngine.wrapResultForWire(
                        result, offlineMeshEngine.getSharedPassphrase()
                    )
                    if (wrap is com.example.engine.MeshAutoCipherEngine.WrapResult.Encrypted) {
                        offlineMeshEngine.trySendRawBlocking(wrap.wirePayload)
                    }
                }
                return true
            }
            com.example.engine.MeshComputeShareEngine.decodeResultFrame(raw)?.let { res ->
                val nextState = com.example.engine.MeshComputeShareEngine.recordVerifiedRemoteResult(
                    _computeShareState.value, res
                )
                _computeShareState.value = nextState
                viewModelScope.launch(Dispatchers.IO) {
                    com.example.engine.MeshComputeShareEngine.saveToFile(computeShareFile(), nextState)
                }
                return true
            }
            return true
        }

        // Route consent-gated peer checkpoints (FBCP1|)
        if (raw.startsWith(com.example.engine.OverseerCheckpointEngine.WIRE_PREFIX)) {
            val cur = _freeBeingState.value
            if (!cur.hostPeerCheckpointsEnabled) return true
            val rec = com.example.engine.OverseerCheckpointEngine.decodeCheckpointFrame(
                raw = raw,
                passphrase = offlineMeshEngine.getSharedPassphrase()
            ) ?: return true
            val updatedList = com.example.engine.OverseerCheckpointEngine.acceptCheckpointIfOptedIn(
                existing = cur.hostedCheckpoints,
                incoming = rec,
                hostOptInEnabled = cur.hostPeerCheckpointsEnabled
            )
            val next = com.example.engine.FreeBeingOverseerEngine.recordNodeExchange(
                cur.copy(hostedCheckpoints = updatedList),
                com.example.engine.OverseerNodeExchange(
                    timestampMs = System.currentTimeMillis(),
                    direction = "RX_REQ",
                    peerAnonId = peerAnon,
                    summary = "Hosted FBCP1 cp s#${rec.step} (${rec.byteSize} B)"
                )
            )
            _freeBeingState.value = next
            com.example.engine.FreeBeingOverseerEngine.save(getApplication(), next)
            return true
        }

        // Route pull-based resumable chunk sync frames (FBCHK1|)
        if (raw.startsWith(com.example.engine.OverseerChunkTransferEngine.WIRE_PREFIX)) {
            val cur = _freeBeingState.value
            if (!cur.peerAccessOptIn) return true
            com.example.engine.OverseerChunkTransferEngine.parseChunkDataFrame(raw)?.let { (hashPrefix, chunk) ->
                val session = cur.chunkTransfer ?: return true
                if (!session.manifest.expectedSha256.startsWith(hashPrefix, ignoreCase = true)) return true
                val (nextSession, accepted) = com.example.engine.OverseerChunkTransferEngine.ingestChunk(
                    session = session,
                    chunk = chunk,
                    storage = incomingChunkBytes
                )
                if (accepted && meshState.value.isLanMeshRunning) {
                    val ack = com.example.engine.OverseerChunkTransferEngine.buildChunkAckFrame(
                        receiverAnonId = offlineMeshEngine.currentAnonNodeId(),
                        hashPrefix = hashPrefix,
                        chunkIndex = chunk.index
                    )
                    offlineMeshEngine.trySendRawBlocking(ack)
                    val nextBatch = com.example.engine.OverseerChunkTransferEngine.nextBatchToRequest(nextSession)
                    if (nextBatch.isNotEmpty() && nextSession.status == com.example.engine.ChunkTransferSession.TransferStatus.PULLING) {
                        offlineMeshEngine.trySendRawBlocking(
                            com.example.engine.OverseerChunkTransferEngine.buildChunkRequestFrame(
                                requesterAnonId = offlineMeshEngine.currentAnonNodeId(),
                                expectedSha256 = nextSession.manifest.expectedSha256,
                                indices = nextBatch
                            )
                        )
                        _freeBeingState.value = cur.copy(chunkTransfer = nextSession.copy(inflightIndices = nextSession.inflightIndices + nextBatch))
                        return true
                    }
                }
                _freeBeingState.value = cur.copy(chunkTransfer = nextSession)
                return true
            }
            com.example.engine.OverseerChunkTransferEngine.parseChunkRequestFrame(raw)?.let { (reqAnon, _, indices) ->
                val next = com.example.engine.FreeBeingOverseerEngine.recordNodeExchange(
                    cur,
                    com.example.engine.OverseerNodeExchange(
                        timestampMs = System.currentTimeMillis(),
                        direction = "RX_REQ",
                        peerAnonId = reqAnon.ifBlank { peerAnon },
                        summary = "FBCHK1 REQ chunks [${indices.joinToString(",")}]"
                    )
                )
                _freeBeingState.value = next
                return true
            }
            return true
        }

        if (!raw.startsWith("FBOV1|") && !raw.startsWith("FBREQ1|") &&
            !raw.startsWith("FBRES1|") && !raw.startsWith("FBSEED1|")
        ) return false
        if (!_freeBeingState.value.peerAccessOptIn) return true
        val manifest = com.example.engine.FreeBeingSeedChunker.parseSeedManifestFrame(raw)
        if (manifest != null) {
            val next = com.example.engine.FreeBeingOverseerEngine.recordNodeExchange(
                com.example.engine.FreeBeingOverseerEngine.recordDiscoveredSeedManifest(_freeBeingState.value, manifest),
                com.example.engine.OverseerNodeExchange(
                    timestampMs = System.currentTimeMillis(),
                    direction = "SEED",
                    peerAnonId = peerAnon,
                    summary = "Seed ${manifest.filename} (${manifest.totalChunks}ch)"
                )
            )
            _freeBeingState.value = next
            return true
        }
        val next = com.example.engine.FreeBeingOverseerEngine.recordNodeExchange(
            _freeBeingState.value,
            com.example.engine.OverseerNodeExchange(
                timestampMs = System.currentTimeMillis(),
                direction = if (raw.startsWith("FBREQ1|")) "RX_REQ" else "HEARTBEAT",
                peerAnonId = peerAnon,
                summary = raw.take(64)
            )
        )
        _freeBeingState.value = next
        if (raw.startsWith("FBREQ1|") && meshState.value.isLanMeshRunning) {
            val anon = offlineMeshEngine.currentAnonNodeId()
            val reply = com.example.engine.FreeBeingSeedChunker.buildOverseerResponseFrame(
                overseerAnonId = anon,
                targetAnonId = peerAnon,
                summaryPayload = "step#${next.currentStep} x*=${String.format(java.util.Locale.US, "%.2f", next.lastFreedomScore)} r=${String.format(java.util.Locale.US, "%.2f", next.lastCalien.ratioR)}",
                passphrase = offlineMeshEngine.getSharedPassphrase()
            )
            offlineMeshEngine.trySendRawBlocking(reply)
        }
        return true
    }

    // --- Pirate Radio & World Files (OFF by default, no autoplay) ---

    fun setRadioListenEnabled(enabled: Boolean) {
        val next = com.example.engine.PirateRadioEngine.setListenEnabled(_pirateRadioState.value, enabled)
        _pirateRadioState.value = next
        com.example.engine.PirateRadioEngine.save(getApplication(), next)
        _snackbars.tryEmit(next.lastAnnouncement)
    }

    fun setRadioBroadcastEnabled(enabled: Boolean) {
        val next = com.example.engine.PirateRadioEngine.setBroadcastEnabled(
            _pirateRadioState.value,
            enabled,
            isMicMuted = micListenerState.value.isMuted
        )
        _pirateRadioState.value = next
        com.example.engine.PirateRadioEngine.save(getApplication(), next)
        if (next.isOnAir) announcePirateRadioStation()
        pushWallpaperState()
        _snackbars.tryEmit(next.lastAnnouncement)
    }

    fun hardStopPirateRadio() {
        val next = com.example.engine.PirateRadioEngine.hardStop(_pirateRadioState.value)
        _pirateRadioState.value = next
        com.example.engine.PirateRadioEngine.save(getApplication(), next)
        appendFreeBeingDelta(com.example.engine.EvolutionCategory.RADIO_WORLD, "Pirate Radio hard-stopped off-air.")
        pushWallpaperState()
        _snackbars.tryEmit("Pirate Radio stopped.")
    }

    fun setRadioDjMode(mode: com.example.engine.DjSlotMode) {
        val next = com.example.engine.PirateRadioEngine.setDjMode(_pirateRadioState.value, mode)
        _pirateRadioState.value = next
        com.example.engine.PirateRadioEngine.save(getApplication(), next)
        appendFreeBeingDelta(com.example.engine.EvolutionCategory.RADIO_WORLD, "DJ slot → ${mode.label}")
    }

    fun setRadioStationDisplayName(displayName: String) {
        val next = com.example.engine.PirateRadioEngine.setStationDisplayName(_pirateRadioState.value, displayName)
        _pirateRadioState.value = next
        com.example.engine.PirateRadioEngine.save(getApplication(), next)
        _snackbars.tryEmit("Station identity saved.")
    }

    fun addRadioTrack(title: String, artist: String, uriString: String, licensed: Boolean) {
        val anon = offlineMeshEngine.currentAnonNodeId()
        val next = com.example.engine.PirateRadioEngine.enqueueTrack(
            _pirateRadioState.value, title, artist, uriString, anon, licensed
        )
        _pirateRadioState.value = next
        com.example.engine.PirateRadioEngine.save(getApplication(), next)
        appendFreeBeingDelta(com.example.engine.EvolutionCategory.RADIO_WORLD, "Queued track: $title")
    }

    fun removeRadioTrack(trackId: String) {
        val next = com.example.engine.PirateRadioEngine.removeTrack(_pirateRadioState.value, trackId)
        _pirateRadioState.value = next
        com.example.engine.PirateRadioEngine.save(getApplication(), next)
    }

    fun addWorldFileContribution(
        kind: com.example.engine.WorldFileKind,
        title: String,
        note: String,
        uriString: String,
        confirmed: Boolean
    ) {
        val anon = offlineMeshEngine.currentAnonNodeId()
        val (next, added) = com.example.engine.PirateRadioEngine.addWorldFile(
            _pirateRadioState.value, kind, title, note, anon, uriString, confirmed
        )
        _pirateRadioState.value = next
        com.example.engine.PirateRadioEngine.save(getApplication(), next)
        if (added != null) {
            appendFreeBeingDelta(com.example.engine.EvolutionCategory.RADIO_WORLD, "World File +${kind.label}: ${added.title}")
            announcePirateRadioStation()
        }
    }

    fun removeWorldFileContribution(worldFileId: String) {
        val anon = offlineMeshEngine.currentAnonNodeId()
        val (next, removed) = com.example.engine.PirateRadioEngine.removeWorldFile(
            _pirateRadioState.value, worldFileId, anon, explicitLocalUserAction = true
        )
        _pirateRadioState.value = next
        com.example.engine.PirateRadioEngine.save(getApplication(), next)
        if (removed != null) {
            appendFreeBeingDelta(com.example.engine.EvolutionCategory.RADIO_WORLD, "World File removed: ${removed.title}")
        }
    }

    fun announcePirateRadioStation() {
        val anon = offlineMeshEngine.currentAnonNodeId()
        val frame = com.example.engine.PirateRadioEngine.buildStationAnnouncementFrame(_pirateRadioState.value, anon)
        if (!com.example.engine.PirateRadioEngine.isAnnouncementSafe(frame)) {
            _snackbars.tryEmit("Station announcement blocked — personal info detected.")
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            val okLan = offlineMeshEngine.trySendRawBlocking(frame)
            if (!okLan) {
                freeinternetDongleEngine.enqueueForLaterDelivery("RAD1", frame, anon)
            }
        }
        _snackbars.tryEmit("Broadcasted privacy-safe station ping (or queued for store-forward).")
    }

    // --- Opt-In Training Consent & 10-Minute Auto-Sync Loop ---

    fun openTrainingConsentDialog() {
        _showTrainingConsentDialog.value = true
    }

    fun dismissTrainingConsentDialog() {
        _showTrainingConsentDialog.value = false
    }

    fun acceptTrainingConsent(updated: com.example.engine.TrainingConsentState) {
        val saved = updated.copy(hasSeenFirstLaunchPrompt = true)
        _trainingConsentState.value = saved
        _showTrainingConsentDialog.value = false
        com.example.engine.TrainingConsentAndSyncEngine.save(getApplication(), saved)
        appendFreeBeingDelta(
            com.example.engine.EvolutionCategory.LEARNING_SYNC,
            "Consent updated (sync=${saved.enableTenMinAutoSync}, cats opted in)."
        )
        _snackbars.tryEmit("Opt-in preferences saved.")
    }

    fun declineTrainingConsent() {
        val declined = com.example.engine.TrainingConsentAndSyncEngine.declineAll(_trainingConsentState.value)
        _trainingConsentState.value = declined
        _showTrainingConsentDialog.value = false
        com.example.engine.TrainingConsentAndSyncEngine.save(getApplication(), declined)
        _snackbars.tryEmit("Kept private — zero training or auto-sync enabled.")
    }

    private fun startTenMinuteLearningSyncLoop() {
        learningSyncJob?.cancel()
        learningSyncJob = viewModelScope.launch(Dispatchers.IO) {
            delay(60_000L)
            while (true) {
                val gate = com.example.engine.TrainingConsentAndSyncEngine.evaluateSyncGate(
                    state = _trainingConsentState.value,
                    powerMode = _watchdogState.value.powerPrivacyMode,
                    isMicMuted = micListenerState.value.isMuted,
                    manualForce = false
                )
                if (gate.allowed) {
                    runTenMinuteLearningSyncNow(manualForce = false)
                }
                delay(60_000L)
            }
        }
    }

    fun runTenMinuteLearningSyncNow(manualForce: Boolean) {
        val gate = com.example.engine.TrainingConsentAndSyncEngine.evaluateSyncGate(
            state = _trainingConsentState.value,
            powerMode = _watchdogState.value.powerPrivacyMode,
            isMicMuted = micListenerState.value.isMuted,
            manualForce = manualForce
        )
        if (!gate.allowed) {
            if (manualForce) _snackbars.tryEmit(gate.reason)
            return
        }
        val anon = offlineMeshEngine.currentAnonNodeId()
        val passphrase = offlineMeshEngine.getSharedPassphrase()
        val packet = com.example.engine.TrainingConsentAndSyncEngine.buildLearningDeltaPacket(
            state = _trainingConsentState.value,
            anonNodeId = anon,
            passphrase = passphrase,
            chatMessageCount = chatMessages.value.size,
            commsMessageCount = _commsState.value.messages.size,
            micLogCount = micListenerState.value.recentEntries.size,
            meshPeerCount = meshState.value.peers.size,
            donglePeerCount = dongleState.value.knownPeers.size,
            selectedFileCount = _grantedFolder.value.files.size,
            cameraSpecimenCount = _visualSpecimens.value.size,
            overseerStep = _freeBeingState.value.currentStep
        )
        if (packet.encrypted && com.example.engine.TrainingConsentAndSyncEngine.isSafeWireFrame(packet.wireFrame)) {
            viewModelScope.launch(Dispatchers.IO) {
                val sent = offlineMeshEngine.trySendRawBlocking(packet.wireFrame)
                if (!sent) {
                    freeinternetDongleEngine.enqueueForLaterDelivery("FBLEARN", packet.wireFrame, anon)
                }
            }
        }
        val nextConsent = com.example.engine.TrainingConsentAndSyncEngine.markSyncCompleted(
            _trainingConsentState.value,
            packet.summary
        )
        _trainingConsentState.value = nextConsent
        com.example.engine.TrainingConsentAndSyncEngine.save(getApplication(), nextConsent)
        appendFreeBeingDelta(com.example.engine.EvolutionCategory.LEARNING_SYNC, packet.summary)
        if (manualForce) _snackbars.tryEmit(packet.summary)
    }

    fun currentFreedomState(isGenerating: Boolean = false): com.example.engine.FreedomSubstrateState {
        val scalars = ScalarCouplingBus.compute(
            ncm = ncmState.value,
            ram = ramTelemetry.value,
            avgTokensPerSec = _selfTuning.value.avgTokensPerSec,
            isGenerating = isGenerating,
            isVoiceActive = voiceState.value.isSpeaking || voiceState.value.isListening,
            swarmOrderR = _distanceLab.value.swarm.orderR,
            sensorEnergy = fieldSensors.value.normalizedEnergy,
            thermalLevel = _thermalProfile.value.level
        )
        val lastAgeSec = _contextSpine.value.updatedAtMs.takeIf { it > 0L }?.let {
            ((System.currentTimeMillis() - it).coerceAtLeast(0L) / 1000f)
        } ?: 20f
        return com.example.engine.FreedomSubstrateMath.compute(
            controls = _freedomControls.value,
            scalars = scalars,
            spineQuality = _contextSpine.value.averageQualityScore,
            swarmOrderR = _distanceLab.value.swarm.orderR,
            realPeerCount = meshState.value.peers.size,
            thermalLevel = _thermalProfile.value.level,
            localModelCount = models.value.size,
            isLanRunning = meshState.value.isLanMeshRunning,
            isAcousticListening = acousticModem.value.isListening,
            hasCoarseGeohash = hardwareTelemetry.value.hasGpsFix,
            lastTurnAgeSec = lastAgeSec
        )
    }

    fun selectFreedomMode(mode: com.example.engine.FreedomMode) {
        _freedomControls.value = _freedomControls.value.copy(mode = mode)
        val fs = currentFreedomState()
        logLiveEvent("Freedom mode → ${mode.label} (F=${String.format(java.util.Locale.US, "%.2f", fs.pillars.freedomIndex)})")
        recordBlackboard("freedom", "${mode.label}: ${fs.domains.codeSummary} | ${fs.domains.commSummary}", "Q2", 0.72f)
    }

    fun setFreedomCouplingEnabled(enabled: Boolean) {
        _freedomControls.value = _freedomControls.value.copy(couplingEnabled = enabled)
        logLiveEvent(if (enabled) "Substrate math coupling ENABLED across Code/Build/Comm" else "Substrate math coupling paused (manual defaults)")
    }

    fun setFreedomCouplingGain(gain: Float) {
        _freedomControls.value = _freedomControls.value.copy(couplingGain = gain.coerceIn(0f, 1f))
    }

    fun setFreedomMaxDepth(depth: Int) {
        val safe = depth.coerceIn(1, 3)
        _freedomControls.value = _freedomControls.value.copy(maxRecursionDepth = safe)
        val nextSpine = _contextSpine.value.copy(maxDepth = safe)
        _contextSpine.value = nextSpine
        com.example.engine.RecursiveTurnPipeline.save(getApplication(), nextSpine)
        logLiveEvent("Recursion depth cap set to $safe")
    }

    fun setMeshRelayPassphrase(passphrase: String) {
        offlineMeshEngine.setSharedPassphrase(passphrase)
        neighborWifiEngine.updateSharedPassphrase(passphrase)
        nexusMicListenerEngine.setEncryptedBroadcastReady(passphrase.isNotBlank())
        _freedomControls.value = _freedomControls.value.copy(hmacSigningActive = passphrase.isNotBlank())
        _snackbars.tryEmit(
            if (passphrase.isNotBlank()) "HMAC-SHA256 + AES-256-GCM active for neighbor relays"
            else "Private-by-default: capability metadata only (no passphrase set)"
        )
    }

    fun evictKvCacheNow() {
        viewModelScope.launch {
            val evicted = engineManager.clearKvCacheOrEvict()
            _snackbars.tryEmit(
                if (evicted) "Evicted active GGUF context & reclaimed RAM"
                else "No active model context loaded — RAM already clear"
            )
            logLiveEvent(if (evicted) "KV/context evicted under manual memory relief" else "KV check: already idle")
            if (evicted) {
                emitVesselEvent("harness", "Cleared active model context and reclaimed memory.")
            }
        }
    }

    fun setWaterMemoryEnabled(enabled: Boolean) {
        _freedomControls.value = _freedomControls.value.copy(waterMemoryEnabled = enabled)
        logLiveEvent(if (enabled) "Water-memory relaxation kernel ENABLED (e^-Δt/τ)" else "Water-memory relaxation kernel paused")
    }

    fun setWaterMemoryTauSec(tauSec: Float) {
        _freedomControls.value = _freedomControls.value.copy(waterMemoryTauSec = tauSec.coerceIn(15f, 300f))
    }

    fun applyRolePreset(preset: com.example.engine.RoleTuningPreset) {
        viewModelScope.launch {
            val all = models.value
            val targets = if (preset.id == "preset_large_4b") {
                all.filter { java.io.File(it.filePath).length() >= 1_400L * 1024L * 1024L }.ifEmpty { all }
            } else {
                all.filter { it.role.equals(preset.roleKey, ignoreCase = true) }.ifEmpty { all }
            }
            if (targets.isEmpty()) {
                _snackbars.tryEmit("Import a GGUF in Vault first to apply ${preset.label} preset")
                return@launch
            }
            targets.forEach { m ->
                repository.saveModel(
                    m.copy(
                        temperature = preset.temperature,
                        topP = preset.topP,
                        repeatPenalty = preset.repeatPenalty,
                        contextLength = preset.contextLength,
                        maxTokens = preset.maxTokens,
                        threads = preset.threads
                    ),
                    exclusiveRole = false
                )
            }
            _snackbars.tryEmit("Applied ${preset.label} preset to ${targets.size} model(s)")
            recordBlackboard("preset", "Applied ${preset.label}: T=${preset.temperature} ctx=${preset.contextLength} rp=${preset.repeatPenalty}", "Q2", 0.72f)
            emitVesselEvent("harness", "Applied ${preset.label} preset to ${targets.size} model(s).")
        }
    }

    fun setAllowExtendedResponses(enabled: Boolean) {
        _allowExtendedResponses.value = enabled
        engineManager.setAllowExtendedResponses(enabled)
        _snackbars.tryEmit(
            if (enabled) "Extended responses ON (up to 4096 / n_ctx, bounded by RAM & heat)"
            else "Standard mobile response caps restored"
        )
        emitVesselEvent(
            "harness",
            if (enabled) "Extended response length enabled up to 4096 tokens within RAM and thermal limits."
            else "Standard mobile response caps restored."
        )
    }

    fun saveCustomEquations(eq: com.example.engine.CustomTuningEquations) {
        _customEquations.value = eq
        com.example.engine.CustomEquationTuner.save(getApplication(), eq)
        _snackbars.tryEmit(if (eq.enabled) "Saved custom tuning equations (ACTIVE)" else "Saved custom tuning equations (paused)")
        logLiveEvent("Custom equations saved (enabled=${eq.enabled})")
    }

    fun resetCustomEquations() {
        val defaults = com.example.engine.CustomTuningEquations(enabled = false)
        _customEquations.value = defaults
        com.example.engine.CustomEquationTuner.save(getApplication(), defaults)
        _snackbars.tryEmit("Reset tuning equations to defaults")
    }

    fun applyFreedomToModels() {
        val fs = currentFreedomState()
        viewModelScope.launch {
            val all = models.value
            all.forEach { m ->
                val newTemp = (m.temperature + fs.domains.codeTempDelta).coerceIn(0.10f, 1.35f)
                val newMax = (m.maxTokens * fs.domains.codeTokenScale).toInt().coerceIn(256, 2048)
                repository.saveModel(m.copy(temperature = newTemp, maxTokens = newMax), exclusiveRole = false)
            }
            setVoiceRate((1.0f * fs.domains.commVoiceRateMultiplier).coerceIn(0.7f, 1.4f))
            _snackbars.tryEmit("Coupled F=${String.format(java.util.Locale.US, "%.2f", fs.pillars.freedomIndex)} · W=${String.format(java.util.Locale.US, "%.2f", fs.pillars.waterRetention)} across ${all.size} model(s)")
            recordBlackboard("freedom", "Applied F=${String.format(java.util.Locale.US, "%.2f", fs.pillars.freedomIndex)} W=${String.format(java.util.Locale.US, "%.2f", fs.pillars.waterRetention)} → Code/Build/Voice", "Q4", 0.86f)
        }
    }

    fun broadcastMeshPulse(note: String = "") {
        val fs = currentFreedomState()
        if (!offlineMeshEngine.canBroadcastBeacon(minIntervalMs = fs.domains.commBeaconIntervalMs)) {
            val waitSec = (fs.domains.commBeaconIntervalMs / 1000L).coerceAtLeast(1L)
            _snackbars.tryEmit("Beacon rate-limited (${fs.controls.mode.label}: wait ${waitSec}s between pulses)")
            return
        }
        val text = note.trim().ifBlank { _nexusState.value.lastDeltaSummary }
        val coarseGeo = hardwareTelemetry.value.coarseGeohash()
        val anonId = offlineMeshEngine.currentAnonNodeId()
        val capPayload = com.example.engine.MeshPrivacyGuard.CapabilityMetadata(
            hasMic = micListenerState.value.isEnabled
        ).toCompactTag()
        val safeWireText = com.example.engine.MeshPrivacyGuard.encryptPayload(
            text,
            offlineMeshEngine.getSharedPassphrase()
        ) ?: capPayload
        offlineMeshEngine.broadcastLanPacket(
            payload = text,
            nexusHash = _nexusState.value.fingerprintHash,
            swarmOrderR = _distanceLab.value.swarm.orderR,
            geohash = "",
            parentHash = _contextSpine.value.stateHash,
            ttl = fs.domains.commRecommendedTtl,
            includeLocation = false,
            allowPlaintextPayload = false
        ) { ok ->
            val fallbackPkt = com.example.engine.MeshPacket(
                id = java.util.UUID.randomUUID().toString().take(12),
                fromPeerId = anonId,
                fromLabel = com.example.engine.MeshPrivacyGuard.BROADCAST_NAME,
                transport = com.example.engine.DongleLanSpec.TRANSPORT_LABEL,
                payload = safeWireText,
                nexusHash = _nexusState.value.fingerprintHash,
                swarmOrderR = _distanceLab.value.swarm.orderR,
                parentHash = _contextSpine.value.stateHash,
                ttl = fs.domains.commRecommendedTtl,
                geohash = ""
            )
            val jsonWire = OfflineMeshEngine.encodePacketJson(fallbackPkt, offlineMeshEngine.getSharedPassphrase())
            val dongleOk = freeinternetDongleEngine.sendRawMeshOverDongle(jsonWire)
            if (!ok && !dongleOk) {
                freeinternetDongleEngine.enqueueForLaterDelivery(
                    kind = "MESH",
                    payload = jsonWire,
                    nodeId = anonId,
                    id = fallbackPkt.id
                )
                _snackbars.tryEmit("No active LAN/dongle — queued in store-forward")
            } else {
                _snackbars.tryEmit("Freewifi beacon broadcast (TTL=${fs.domains.commRecommendedTtl}${if (dongleOk) " + Dongle" else ""})")
            }
        }
        recordBlackboard("mesh", "TX Freewifi (#${_nexusState.value.fingerprintHash} · TTL${fs.domains.commRecommendedTtl} · anon)", "Q2", 0.72f)
    }

    fun importMeshRelayUri(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val res = runCatching {
                val raw = getApplication<Application>().contentResolver.openInputStream(uri)?.use {
                    it.bufferedReader(Charsets.UTF_8).readText()
                } ?: error("Unreadable relay file")
                OfflineMeshEngine.parseRelayBundle(raw) ?: error("Not a valid .nexus.json relay bundle")
            }
            res.onSuccess { (pkt, notes) ->
                val fresh = offlineMeshEngine.ingestPacket(pkt, "Relay File")
                if (fresh) {
                    handleIncomingMeshPacketForComms(pkt)
                    recordBlackboard("mesh", "Relay ${pkt.fromLabel} (#${pkt.nexusHash}): ${pkt.payload}", "Q4", 0.86f)
                    notes.take(4).forEach { recordBlackboard("relay", it, "Q2", 0.72f) }
                    emitVesselEvent("mesh", "Merged relay bundle from ${pkt.fromLabel} (${notes.size} entries)")
                    _snackbars.tryEmit("Merged mesh relay from ${pkt.fromLabel} (${notes.size} entries)")
                } else {
                    _snackbars.tryEmit("Relay bundle already merged (deduplicated)")
                }
            }.onFailure { err ->
                _snackbars.tryEmit("Relay import failed: ${err.message}")
            }
        }
    }

    private fun saveComms(next: com.example.engine.OfflineCommsState) {
        _commsState.value = next
        com.example.engine.OfflineCommsEngine.save(getApplication(), next)
    }

    private fun saveRing(next: com.example.engine.PeerRingState) {
        _ringState.value = next
        com.example.engine.PeerRingComputeEngine.save(getApplication(), next)
    }

    private fun handleIncomingRingPacket(pkt: com.example.engine.MeshPacket): Boolean {
        val parsed = com.example.engine.PeerRingComputeEngine.decodeWire(
            pkt.payload,
            pkt.fromPeerId,
            pkt.timestampMs
        ) ?: return false
        val cur = _ringState.value
        when (parsed) {
            is com.example.engine.ParsedRingPacket.Mirror -> {
                saveRing(
                    cur.copy(
                        mirrors = com.example.engine.PeerRingComputeEngine.upsertMirror(cur.mirrors, parsed.snapshot),
                        lastRingNote = "Mirror synced with ${parsed.snapshot.displayName} (${parsed.snapshot.freeRamMb}MB · ${parsed.snapshot.thermalLabel})"
                    )
                )
            }
            is com.example.engine.ParsedRingPacket.Task -> {
                val thermal = _thermalProfile.value.level
                val freeRam = ramTelemetry.value.availableMb.toInt()
                if (!com.example.engine.PeerRingComputeEngine.canAcceptRemoteTask(cur, thermal, freeRam)) {
                    logLiveEvent("Ring task #${parsed.taskId} skipped (consent OFF or thermal/RAM guard)")
                    return true
                }
                val (output, digest8) = com.example.engine.PeerRingComputeEngine.executeTaskLocally(
                    parsed.kind,
                    parsed.expression,
                    _distanceLab.value.swarm.orderR
                )
                val localTask = com.example.engine.RingComputeTask(
                    id = parsed.taskId,
                    kind = parsed.kind,
                    expression = parsed.expression,
                    originPeerId = pkt.fromPeerId,
                    originLabel = pkt.fromLabel,
                    localOutput = output,
                    digest8 = digest8,
                    status = com.example.engine.RingTaskStatus.LOCAL_DONE,
                    timestampMs = pkt.timestampMs
                )
                saveRing(
                    cur.copy(
                        tasks = com.example.engine.PeerRingComputeEngine.upsertTask(cur.tasks, localTask),
                        tasksExecutedForPeers = cur.tasksExecutedForPeers + 1,
                        lastRingNote = "Executed ${parsed.kind.label} for ${pkt.fromLabel} (#$digest8)"
                    )
                )
                val resWire = com.example.engine.PeerRingComputeEngine.encodeResultWire(
                    parsed.taskId,
                    meshState.value.localPeerId.ifBlank { "peer" },
                    digest8,
                    output
                )
                offlineMeshEngine.broadcastLanPacket(
                    payload = resWire,
                    nexusHash = _nexusState.value.fingerprintHash,
                    swarmOrderR = _distanceLab.value.swarm.orderR,
                    geohash = hardwareTelemetry.value.coarseGeohash(),
                    parentHash = _contextSpine.value.stateHash,
                    ttl = 2
                )
            }
            is com.example.engine.ParsedRingPacket.Result -> {
                saveRing(com.example.engine.PeerRingComputeEngine.applyPeerResult(cur, parsed))
            }
        }
        return true
    }

    fun toggleRingShareCompute(enabled: Boolean) {
        saveRing(_ringState.value.copy(shareComputeEnabled = enabled))
        _snackbars.tryEmit(if (enabled) "Ring compute sharing ON (thermal/RAM guarded)" else "Ring compute sharing paused")
    }

    fun toggleRingShareMirror(enabled: Boolean) {
        saveRing(_ringState.value.copy(shareMirrorPulse = enabled))
    }

    fun setLocalVideoRoomUrl(rawUrl: String) {
        val clean = rawUrl.trim()
        if (clean.isEmpty()) {
            saveRing(_ringState.value.copy(localVideoRoomUrl = ""))
            _snackbars.tryEmit("Cleared saved video room link")
            return
        }
        val normalized = com.example.engine.PeerRingComputeEngine.normalizeVideoUrl(clean)
        if (normalized.isEmpty()) {
            _snackbars.tryEmit("Enter a valid https:// video room link")
            return
        }
        saveRing(_ringState.value.copy(localVideoRoomUrl = normalized))
        _snackbars.tryEmit("Saved video room link")
    }

    fun openVideoLink(rawUrl: String) {
        val normalized = com.example.engine.PeerRingComputeEngine.normalizeVideoUrl(rawUrl)
        if (normalized.isEmpty()) {
            _snackbars.tryEmit("Save a valid https:// room link first (e.g. meet.jit.si/your-room)")
            return
        }
        runCatching {
            val intent = android.content.Intent(
                android.content.Intent.ACTION_VIEW,
                android.net.Uri.parse(normalized)
            ).apply {
                addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            getApplication<Application>().startActivity(intent)
        }.onFailure {
            _snackbars.tryEmit("No browser or video app available to open link")
        }
    }

    fun sendCommsVideoInvite() {
        val url = _ringState.value.localVideoRoomUrl
        if (url.isBlank()) {
            _snackbars.tryEmit("Set a video room link in Ring Mesh first (e.g. meet.jit.si/room)")
            return
        }
        transmitCommsWire(com.example.engine.CommMessageKind.VIDEO_LINK, url)
        _snackbars.tryEmit("Shared video call link in thread")
    }

    fun broadcastRingMirrorPulse() {
        val cur = _ringState.value
        if (!cur.shareMirrorPulse) {
            _snackbars.tryEmit("Enable Share Mirror Snapshot first")
            return
        }
        val snap = com.example.engine.RingMirrorSnapshot(
            peerId = meshState.value.localPeerId.ifBlank { "source_local" },
            displayName = _commsState.value.localDisplayName.ifBlank { "Source" },
            coarseGeohash = hardwareTelemetry.value.coarseGeohash(),
            postureLabel = _freedomControls.value.mode.label,
            swarmOrderR = _distanceLab.value.swarm.orderR,
            freeRamMb = ramTelemetry.value.availableMb.toInt(),
            thermalLabel = _thermalProfile.value.level.label,
            shareCompute = cur.shareComputeEnabled,
            isSource = true
        )
        val wire = com.example.engine.PeerRingComputeEngine.encodeMirrorWire(snap)
        offlineMeshEngine.broadcastLanPacket(
            payload = wire,
            nexusHash = _nexusState.value.fingerprintHash,
            swarmOrderR = _distanceLab.value.swarm.orderR,
            geohash = snap.coarseGeohash,
            parentHash = _contextSpine.value.stateHash,
            ttl = 2
        ) { ok ->
            saveRing(
                _ringState.value.copy(
                    lastRingNote = if (ok) "Broadcast mirror snapshot to local ring" else "Saved locally — start LAN Ring on same Wi-Fi/Hotspot to link peers"
                )
            )
            _snackbars.tryEmit(if (ok) "Mirror pulse sent to local ring" else "No Wi-Fi/Hotspot broadcast yet — enable LAN Ring")
        }
    }

    fun dispatchRingComputeTask(kind: com.example.engine.RingTaskKind, expression: String) {
        val clean = expression.trim()
        if (clean.isEmpty()) return
        val tid = com.example.engine.PeerRingComputeEngine.newTaskId()
        val (out, digest8) = com.example.engine.PeerRingComputeEngine.executeTaskLocally(
            kind,
            clean,
            _distanceLab.value.swarm.orderR
        )
        val localTask = com.example.engine.RingComputeTask(
            id = tid,
            kind = kind,
            expression = clean,
            originPeerId = meshState.value.localPeerId.ifBlank { "source_local" },
            originLabel = _commsState.value.localDisplayName.ifBlank { "Source" },
            localOutput = out,
            digest8 = digest8,
            status = com.example.engine.RingTaskStatus.LOCAL_DONE
        )
        val cur = _ringState.value
        saveRing(
            cur.copy(
                tasks = com.example.engine.PeerRingComputeEngine.upsertTask(cur.tasks, localTask),
                lastRingNote = "Computed locally #$tid: $out (#$digest8)"
            )
        )
        val wire = com.example.engine.PeerRingComputeEngine.encodeTaskWire(tid, kind, clean)
        offlineMeshEngine.broadcastLanPacket(
            payload = wire,
            nexusHash = _nexusState.value.fingerprintHash,
            swarmOrderR = _distanceLab.value.swarm.orderR,
            geohash = hardwareTelemetry.value.coarseGeohash(),
            parentHash = _contextSpine.value.stateHash,
            ttl = 2
        ) { ok ->
            if (ok) {
                val refreshed = _ringState.value
                saveRing(
                    refreshed.copy(
                        tasks = refreshed.tasks.map { t ->
                            if (t.id == tid && t.status == com.example.engine.RingTaskStatus.LOCAL_DONE) {
                                t.copy(status = com.example.engine.RingTaskStatus.BROADCAST)
                            } else t
                        },
                        lastRingNote = "Task #$tid sent to ring peers for verification"
                    )
                )
            }
        }
    }

    fun clearRingTasks() {
        saveRing(_ringState.value.copy(tasks = emptyList(), lastRingNote = "Cleared ring compute task log."))
    }

    fun addRingMirrorAsFriend(mirror: com.example.engine.RingMirrorSnapshot) {
        val friend = com.example.engine.FriendContact(
            id = "fr_${mirror.peerId.take(8)}",
            displayName = mirror.displayName,
            peerId = mirror.peerId,
            coarseGeohash = mirror.coarseGeohash,
            transportLabel = "Ring Mesh",
            lastSeenMs = mirror.lastSeenMs,
            isVerified = true
        )
        val cur = _commsState.value
        saveComms(cur.copy(friends = com.example.engine.OfflineCommsEngine.upsertFriend(cur.friends, friend)))
        _snackbars.tryEmit("Added ring peer ${mirror.displayName} to Friends")
    }

    private fun handleIncomingMeshPacketForComms(pkt: com.example.engine.MeshPacket) {
        if (handleIncomingRingPacket(pkt)) return
        if (handleIncomingOverseerFrame(pkt)) return
        val parsed = com.example.engine.OfflineCommsEngine.decodeWirePayload(pkt.payload) ?: return
        val cur = _commsState.value
        if (parsed.kind == com.example.engine.CommMessageKind.INVITE) {
            val req = com.example.engine.PendingFriendRequest(
                id = "req_${pkt.id}",
                peerId = pkt.fromPeerId,
                displayName = pkt.fromLabel.ifBlank { "Nearby Peer" },
                coarseGeohash = pkt.geohash,
                transportLabel = pkt.transport,
                note = parsed.body,
                timestampMs = pkt.timestampMs
            )
            val updated = com.example.engine.OfflineCommsEngine.enqueuePendingRequest(cur, req)
            if (updated !== cur) {
                saveComms(updated)
                val posted = LocalForgeNotificationHelper.postFriendRequest(
                    context = getApplication(),
                    requestId = req.id,
                    displayName = req.displayName,
                    body = req.note.ifBlank { "Wants to connect on Nexus — tap Yes or No." }
                )
                logLiveEvent(if (posted) "Friend ping notification posted from ${req.displayName}" else "Friend request queued from ${req.displayName}")
            }
            return
        }
        if (parsed.kind == com.example.engine.CommMessageKind.FRIEND_ACCEPT) {
            val friend = com.example.engine.FriendContact(
                id = "fr_${pkt.fromPeerId.take(8)}",
                displayName = pkt.fromLabel.ifBlank { "Friend" },
                peerId = pkt.fromPeerId,
                coarseGeohash = pkt.geohash,
                transportLabel = pkt.transport,
                lastSeenMs = pkt.timestampMs,
                isVerified = true
            )
            saveComms(
                cur.copy(
                    friends = com.example.engine.OfflineCommsEngine.upsertFriend(cur.friends, friend),
                    selectedFriendId = friend.id
                )
            )
            LocalForgeNotificationHelper.post(
                getApplication(),
                "Friend added: ${friend.displayName}",
                "Accepted your ping — open Nexus Comms to message."
            )
            logLiveEvent("${friend.displayName} accepted friend ping")
            return
        }
        val existingFriend = cur.friends.firstOrNull { it.peerId.equals(pkt.fromPeerId, ignoreCase = true) }
        val updatedFriends = if (existingFriend != null) {
            com.example.engine.OfflineCommsEngine.upsertFriend(
                cur.friends,
                com.example.engine.FriendContact(
                    id = existingFriend.id,
                    displayName = pkt.fromLabel.ifBlank { existingFriend.displayName },
                    peerId = pkt.fromPeerId,
                    coarseGeohash = pkt.geohash,
                    transportLabel = pkt.transport,
                    lastSeenMs = pkt.timestampMs,
                    isVerified = pkt.mac.isNotBlank()
                )
            )
        } else cur.friends
        val threadId = if (parsed.targetPeerId == "*" || existingFriend == null) {
            com.example.engine.OfflineCommsState.BROADCAST_ROOM_ID
        } else existingFriend.id
        val msg = com.example.engine.CommMessage(
            id = "rx_${pkt.id}",
            friendId = threadId,
            fromLabel = pkt.fromLabel,
            isOutgoing = false,
            kind = parsed.kind,
            body = parsed.body,
            transport = pkt.transport,
            timestampMs = pkt.timestampMs
        )
        saveComms(cur.copy(friends = updatedFriends, messages = com.example.engine.OfflineCommsEngine.appendMessage(cur.messages, msg)))
        if (parsed.kind == com.example.engine.CommMessageKind.TALK_RING) {
            LocalForgeNotificationHelper.postIncomingCall(
                context = getApplication(),
                remoteLabel = pkt.fromLabel.ifBlank { "Nexus Peer" },
                isVideo = false
            )
            emitVesselEvent("comms", "Talk ping from ${pkt.fromLabel}: ${parsed.body}")
        } else {
            LocalForgeNotificationHelper.postIncomingMessage(
                context = getApplication(),
                fromLabel = pkt.fromLabel.ifBlank { "Nexus Peer" },
                preview = parsed.body
            )
            emitVesselEvent("comms", "${pkt.fromLabel} (${parsed.kind.label}): ${parsed.body}")
        }
    }

    private fun sendFriendAcceptAck(targetPeerId: String) {
        val cur = _commsState.value
        val wire = com.example.engine.OfflineCommsEngine.encodeWirePayload(
            com.example.engine.CommMessageKind.FRIEND_ACCEPT,
            targetPeerId,
            "${cur.localDisplayName} accepted — say hi!"
        )
        offlineMeshEngine.broadcastLanPacket(
            payload = wire,
            nexusHash = _nexusState.value.fingerprintHash,
            swarmOrderR = _distanceLab.value.swarm.orderR,
            geohash = hardwareTelemetry.value.coarseGeohash(),
            parentHash = _contextSpine.value.stateHash,
            ttl = 2
        )
    }

    fun sendFriendPing() {
        val cur = _commsState.value
        val wire = com.example.engine.OfflineCommsEngine.encodeWirePayload(
            com.example.engine.CommMessageKind.INVITE,
            "*",
            "${cur.localDisplayName} wants to add you as a friend on Nexus"
        )
        offlineMeshEngine.broadcastLanPacket(
            payload = wire,
            nexusHash = _nexusState.value.fingerprintHash,
            swarmOrderR = _distanceLab.value.swarm.orderR,
            geohash = hardwareTelemetry.value.coarseGeohash(),
            parentHash = _contextSpine.value.stateHash,
            ttl = 2
        ) { ok ->
            _snackbars.tryEmit(
                if (ok) "Pinged nearby phones to add you as a friend"
                else "No LAN/Hotspot found — turn on Wi-Fi/Hotspot or Share Invite"
            )
        }
    }

    fun acceptFriendRequest(requestId: String) {
        val (next, friend) = com.example.engine.OfflineCommsEngine.acceptPendingRequest(_commsState.value, requestId)
        saveComms(next)
        if (friend != null) {
            sendFriendAcceptAck(friend.peerId)
            _snackbars.tryEmit("Added ${friend.displayName} — ready to message")
        }
    }

    fun declineFriendRequest(requestId: String) {
        saveComms(com.example.engine.OfflineCommsEngine.declinePendingRequest(_commsState.value, requestId))
        _snackbars.tryEmit("Friend request declined")
    }

    fun updateLocalCommsName(name: String) {
        val clean = name.trim().take(28).ifBlank { "Nexus Node" }
        saveComms(_commsState.value.copy(localDisplayName = clean))
        _snackbars.tryEmit("Profile name saved: $clean")
    }

    fun saveOptionalProfile(upd: com.example.ui.components.OptionalProfileUpdate) {
        val cur = _commsState.value
        saveComms(
            cur.copy(
                localDisplayName = upd.displayName.trim().take(28).ifBlank { cur.localDisplayName },
                localBannerMessage = upd.bannerMessage.trim().take(90),
                localBannerEmoji = upd.bannerEmoji.trim().take(8),
                localBio = upd.bio.trim().take(220),
                localPronouns = upd.pronouns.trim().take(20),
                localLocationLabel = upd.locationLabel.trim().take(40),
                localInterests = upd.interests.trim().take(80),
                localLinks = upd.links.trim().take(120),
                localThemeHue = upd.themeHue.coerceIn(0, 5)
            )
        )
        _snackbars.tryEmit("Profile saved locally (all details optional)")
    }

    fun setLocalBannerUri(uri: Uri) {
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            val prevPath = _commsState.value.localBannerPath
            val mime = ctx.contentResolver.getType(uri).orEmpty().lowercase()
            if (mime.contains("gif")) {
                val saved = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    runCatching {
                        val dir = java.io.File(ctx.filesDir, "banners").apply { mkdirs() }
                        val out = java.io.File(dir, "banner_${System.currentTimeMillis()}.gif")
                        ctx.contentResolver.openInputStream(uri)?.use { input ->
                            val bytes = input.readBytes()
                            require(bytes.size <= 6 * 1024 * 1024) { "GIF too large (max 6 MB)" }
                            out.writeBytes(bytes)
                        } ?: error("Could not read GIF")
                        out
                    }
                }
                saved.onSuccess { file ->
                    if (!prevPath.isNullOrBlank() && prevPath != file.absolutePath) {
                        runCatching { java.io.File(prevPath).delete() }
                    }
                    saveComms(_commsState.value.copy(localBannerPath = file.absolutePath))
                    _snackbars.tryEmit("Updated animated GIF banner")
                }.onFailure { err ->
                    _snackbars.tryEmit("Banner GIF error: ${err.message ?: "Unreadable"}")
                }
                return@launch
            }
            LocalImageHelper.savePickedImageToPersistentFile(
                context = ctx,
                uri = uri,
                subdir = "banners",
                fileName = "banner_${System.currentTimeMillis()}.jpg",
                maxDimTarget = 1280
            ).onSuccess { file ->
                if (!prevPath.isNullOrBlank() && prevPath != file.absolutePath) {
                    runCatching { java.io.File(prevPath).delete() }
                }
                saveComms(_commsState.value.copy(localBannerPath = file.absolutePath))
                _snackbars.tryEmit("Updated profile banner")
            }.onFailure { err ->
                _snackbars.tryEmit("Banner error: ${err.message ?: "Unreadable photo"}")
            }
        }
    }

    fun setLocalBannerBitmap(bitmap: android.graphics.Bitmap) {
        viewModelScope.launch {
            val prevPath = _commsState.value.localBannerPath
            LocalImageHelper.saveBitmapToPersistentFile(
                context = getApplication(),
                bitmap = bitmap,
                subdir = "banners",
                fileName = "banner_${System.currentTimeMillis()}.jpg"
            ).onSuccess { file ->
                if (!prevPath.isNullOrBlank() && prevPath != file.absolutePath) {
                    runCatching { java.io.File(prevPath).delete() }
                }
                saveComms(_commsState.value.copy(localBannerPath = file.absolutePath))
                _snackbars.tryEmit("Captured profile banner")
            }.onFailure { err ->
                _snackbars.tryEmit("Banner capture failed: ${err.message}")
            }
        }
    }

    fun clearLocalBanner() {
        val prevPath = _commsState.value.localBannerPath
        if (!prevPath.isNullOrBlank()) {
            runCatching { java.io.File(prevPath).delete() }
        }
        saveComms(_commsState.value.copy(localBannerPath = null))
        _snackbars.tryEmit("Cleared banner media")
    }

    fun dropGpsPin() {
        val ok = hardwareMeshTelemetry.dropSavedPin()
        _snackbars.tryEmit(if (ok) "Saved GPS pin to your local map trail" else "Enable GPS fix first to drop a pin")
    }

    fun clearGpsTrail() {
        hardwareMeshTelemetry.clearSavedTrail()
        _snackbars.tryEmit("Cleared saved GPS trail")
    }

    fun setLocalCommsAvatarUri(uri: Uri) {
        viewModelScope.launch {
            val prevPath = _commsState.value.localAvatarPath
            LocalImageHelper.savePickedImageToPersistentFile(
                context = getApplication(),
                uri = uri,
                subdir = "avatars",
                fileName = "me_avatar_${System.currentTimeMillis()}.jpg",
                maxDimTarget = 512
            ).onSuccess { file ->
                if (!prevPath.isNullOrBlank() && prevPath != file.absolutePath) {
                    runCatching { java.io.File(prevPath).delete() }
                }
                saveComms(_commsState.value.copy(localAvatarPath = file.absolutePath))
                _snackbars.tryEmit("Updated profile avatar")
            }.onFailure { err ->
                _snackbars.tryEmit("Avatar error: ${err.message ?: "Unreadable photo"}")
            }
        }
    }

    fun setLocalCommsAvatarBitmap(bitmap: android.graphics.Bitmap) {
        viewModelScope.launch {
            LocalImageHelper.saveBitmapToPersistentFile(
                context = getApplication(),
                bitmap = bitmap,
                subdir = "avatars",
                fileName = "me_avatar_${System.currentTimeMillis()}.jpg"
            ).onSuccess { file ->
                saveComms(_commsState.value.copy(localAvatarPath = file.absolutePath))
                _snackbars.tryEmit("Captured profile avatar")
            }.onFailure { err ->
                _snackbars.tryEmit("Avatar capture failed: ${err.message}")
            }
        }
    }

    fun setFriendAvatarUri(friendId: String, uri: Uri) {
        viewModelScope.launch {
            LocalImageHelper.savePickedImageToPersistentFile(
                context = getApplication(),
                uri = uri,
                subdir = "avatars",
                fileName = "friend_${friendId}_${System.currentTimeMillis()}.jpg",
                maxDimTarget = 384
            ).onSuccess { file ->
                val cur = _commsState.value
                val nextFriends = cur.friends.map { f ->
                    if (f.id == friendId) f.copy(avatarPath = file.absolutePath) else f
                }
                saveComms(cur.copy(friends = nextFriends))
                _snackbars.tryEmit("Updated friend avatar")
            }
        }
    }

    fun setCommsSameAreaOnly(enabled: Boolean) {
        saveComms(_commsState.value.copy(sameAreaOnly = enabled))
    }

    fun selectCommsFriend(friendId: String) {
        saveComms(_commsState.value.copy(selectedFriendId = friendId))
    }

    fun addCommsFriendManual(name: String, peerId: String, note: String) {
        val cleanName = name.trim().take(32)
        if (cleanName.isBlank()) return
        val pid = peerId.trim().ifBlank { "manual_${UUID.randomUUID().toString().take(6)}" }
        val friend = com.example.engine.FriendContact(
            id = "fr_${UUID.randomUUID().toString().take(8)}",
            displayName = cleanName,
            peerId = pid,
            note = note.trim().take(64),
            transportLabel = "Offline Mesh"
        )
        val cur = _commsState.value
        saveComms(cur.copy(friends = com.example.engine.OfflineCommsEngine.upsertFriend(cur.friends, friend)))
        _snackbars.tryEmit("Added friend: $cleanName")
    }

    fun addCommsFriendFromPeer(peer: com.example.engine.MeshPeer) {
        val friend = com.example.engine.FriendContact(
            id = "fr_${peer.peerId.take(8)}",
            displayName = peer.label,
            peerId = peer.peerId,
            coarseGeohash = peer.geohash,
            transportLabel = peer.transport,
            lastSeenMs = peer.lastSeenMs,
            isVerified = peer.verifiedMac
        )
        val cur = _commsState.value
        saveComms(cur.copy(friends = com.example.engine.OfflineCommsEngine.upsertFriend(cur.friends, friend)))
        _snackbars.tryEmit("Added nearby peer ${peer.label} to Friends")
    }

    fun removeCommsFriend(friendId: String) {
        val cur = _commsState.value
        val nextSelected = if (cur.selectedFriendId == friendId) {
            com.example.engine.OfflineCommsState.BROADCAST_ROOM_ID
        } else cur.selectedFriendId
        saveComms(cur.copy(friends = cur.friends.filterNot { it.id == friendId }, selectedFriendId = nextSelected))
    }

    private fun transmitCommsWire(kind: com.example.engine.CommMessageKind, body: String, localMediaPath: String? = null) {
        val cur = _commsState.value
        val activeFriend = cur.friends.firstOrNull { it.id == cur.selectedFriendId }
        val targetPeerId = activeFriend?.peerId ?: "*"
        val msg = com.example.engine.CommMessage(
            id = "tx_${UUID.randomUUID().toString().take(10)}",
            friendId = cur.selectedFriendId,
            fromLabel = cur.localDisplayName,
            isOutgoing = true,
            kind = kind,
            body = body,
            localMediaPath = localMediaPath,
            transport = if (meshState.value.isLanMeshRunning) com.example.engine.MeshTransport.LAN_UDP.label else "Local Thread"
        )
        saveComms(cur.copy(messages = com.example.engine.OfflineCommsEngine.appendMessage(cur.messages, msg)))
        val wire = com.example.engine.OfflineCommsEngine.encodeWirePayload(kind, targetPeerId, body)
        offlineMeshEngine.broadcastLanPacket(
            payload = wire,
            nexusHash = _nexusState.value.fingerprintHash,
            swarmOrderR = _distanceLab.value.swarm.orderR,
            geohash = hardwareTelemetry.value.coarseGeohash(),
            parentHash = _contextSpine.value.stateHash,
            ttl = 2
        ) { ok ->
            if (!ok && kind == com.example.engine.CommMessageKind.TALK_RING) {
                _snackbars.tryEmit("Saved locally — enable LAN Mesh on same Wi-Fi/Hotspot to ring peers")
            }
        }
    }

    fun sendCommsText(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        transmitCommsWire(com.example.engine.CommMessageKind.TEXT, clean)
    }

    fun sendCommsTalkRing() {
        val cur = _commsState.value
        transmitCommsWire(com.example.engine.CommMessageKind.TALK_RING, "${cur.localDisplayName} is ready to talk on Nexus!")
        _snackbars.tryEmit("Sent Talk Ping")
    }

    fun sendCommsPhotoUri(uri: Uri, caption: String) {
        viewModelScope.launch {
            LocalImageHelper.savePickedImageToPersistentFile(
                context = getApplication(),
                uri = uri,
                subdir = "comms_media",
                fileName = "photo_${System.currentTimeMillis()}.jpg",
                maxDimTarget = 1024
            ).onSuccess { file ->
                transmitCommsWire(
                    com.example.engine.CommMessageKind.PHOTO_CARD,
                    caption.ifBlank { "Shared photo (${file.length() / 1024} KB) — tap to forward full file" },
                    localMediaPath = file.absolutePath
                )
            }.onFailure { err ->
                _snackbars.tryEmit("Photo send failed: ${err.message}")
            }
        }
    }

    fun sendCommsCameraBitmap(bitmap: android.graphics.Bitmap, caption: String) {
        viewModelScope.launch {
            LocalImageHelper.saveBitmapToPersistentFile(
                context = getApplication(),
                bitmap = bitmap,
                subdir = "comms_media",
                fileName = "cam_${System.currentTimeMillis()}.jpg"
            ).onSuccess { file ->
                transmitCommsWire(
                    com.example.engine.CommMessageKind.PHOTO_CARD,
                    caption.ifBlank { "Camera snapshot — tap to forward full file" },
                    localMediaPath = file.absolutePath
                )
            }.onFailure { err ->
                _snackbars.tryEmit("Camera save failed: ${err.message}")
            }
        }
    }

    fun shareCommsInvite() {
        val cur = _commsState.value
        com.example.engine.OfflineCommsEngine.exportInviteFile(
            context = getApplication(),
            localDisplayName = cur.localDisplayName,
            localPeerId = meshState.value.localPeerId.ifBlank { "local" },
            coarseGeohash = hardwareTelemetry.value.coarseGeohash(),
            nexusHash = _nexusState.value.fingerprintHash
        ).onSuccess { file ->
            com.example.engine.OfflineCommsEngine.shareFileViaSheet(
                context = getApplication(),
                file = file,
                mimeType = "application/json",
                title = "Share Nexus Friend Invite"
            )
        }.onFailure { err ->
            _snackbars.tryEmit("Invite share failed: ${err.message}")
        }
    }

    fun shareCommsMediaFile(path: String) {
        val f = java.io.File(path)
        if (!f.exists()) {
            _snackbars.tryEmit("Photo file missing")
            return
        }
        com.example.engine.OfflineCommsEngine.shareFileViaSheet(
            context = getApplication(),
            file = f,
            mimeType = "image/jpeg",
            title = "Share Photo Offline"
        )
    }

    fun toggleCommsVoiceDictation() {
        if (voiceState.value.isListening) {
            voiceChannelEngine.stopListening()
        } else {
            voiceChannelEngine.startListening { transcript ->
                val clean = transcript.trim()
                if (clean.isNotEmpty()) {
                    transmitCommsWire(com.example.engine.CommMessageKind.VOICE_NOTE, clean)
                }
            }
        }
    }

    fun addPlannerItem(title: String, detail: String, priority: Int) {
        val clean = title.trim()
        if (clean.isEmpty()) return
        val item = com.example.engine.PlannerItem(
            id = "pln_${UUID.randomUUID().toString().take(8)}",
            title = clean.take(80),
            detail = detail.trim().take(160),
            priority = priority.coerceIn(1, 3)
        )
        val cur = _commsState.value
        saveComms(cur.copy(plannerItems = listOf(item) + cur.plannerItems))
        recordBlackboard("plan", "Goal added (P${item.priority}): ${item.title}", "Q2", 0.72f)
        _snackbars.tryEmit("Added goal: ${item.title}")
    }

    fun cyclePlannerItemStatus(itemId: String) {
        val cur = _commsState.value
        val now = System.currentTimeMillis()
        val updated = cur.plannerItems.map { p ->
            if (p.id == itemId) p.copy(status = p.status.next(), updatedAtMs = now) else p
        }
        saveComms(cur.copy(plannerItems = updated))
    }

    fun deletePlannerItem(itemId: String) {
        val cur = _commsState.value
        saveComms(cur.copy(plannerItems = cur.plannerItems.filterNot { it.id == itemId }))
    }

    fun runLocalSelfUpdateCheck() {
        viewModelScope.launch {
            refreshThermalProfile()
            engineManager.refreshRamTelemetry()
            saveVersionIteration("Self-Check Snapshot")
            val now = System.currentTimeMillis()
            val summary = "Refreshed thermal (${_thermalProfile.value.level.label}), RAM (${ramTelemetry.value.availableMb}MB free), and saved local snapshot."
            val digest = com.example.engine.MeshSecurityAndGeo.sha256Hex("$now|$summary", 16)
            val rec = com.example.engine.LocalUpdateRecord(
                versionLabel = "v8.0-state",
                appliedAtMs = now,
                summary = summary,
                sha256 = digest
            )
            val cur = _commsState.value
            saveComms(
                cur.copy(
                    lastUpdateCheckMs = now,
                    lastUpdateNote = summary,
                    updateHistory = (listOf(rec) + cur.updateHistory).take(24)
                )
            )
            emitVesselEvent("harness", "Local self-check complete and snapshot saved.")
            _snackbars.tryEmit("Self-check complete & snapshot saved")
        }
    }

    fun exportConfigUpdateBundle() {
        val cur = _commsState.value
        val json = com.example.engine.OfflineCommsEngine.buildConfigUpdateBundleJson(
            versionLabel = "v8.0-${cur.updateHistory.size + 1}",
            summary = "Equations + ${cur.plannerItems.size} planner goals",
            customEquations = _customEquations.value,
            plannerItems = cur.plannerItems
        )
        runCatching {
            val dir = java.io.File(getApplication<Application>().cacheDir, "exports").apply { mkdirs() }
            val file = java.io.File(dir, "nexus_config_update.nexus-update.json")
            file.writeText(json, Charsets.UTF_8)
            com.example.engine.OfflineCommsEngine.shareFileViaSheet(
                context = getApplication(),
                file = file,
                mimeType = "application/json",
                title = "Export Nexus Config Update Bundle"
            )
        }.onFailure { err ->
            _snackbars.tryEmit("Export failed: ${err.message}")
        }
    }

    fun importConfigUpdateUri(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val res = runCatching {
                val raw = getApplication<Application>().contentResolver.openInputStream(uri)?.use {
                    it.bufferedReader(Charsets.UTF_8).readText()
                } ?: error("Unreadable update file")
                com.example.engine.OfflineCommsEngine.parseConfigUpdateBundle(raw).getOrThrow()
            }
            res.onSuccess { bundle ->
                val eval = com.example.engine.UpgradeOverseerEngine.evaluateCandidate(
                    bundle = bundle,
                    baseline = _overseerState.value.baseline,
                    thermalLevel = _thermalProfile.value.level,
                    availableRamMb = ramTelemetry.value.availableMb.toInt()
                )
                _overseerState.value = _overseerState.value.copy(
                    stagedCandidate = eval,
                    lastVerdictNote = "Staged ${bundle.versionLabel} beside baseline: ${eval.verdict.label} (${eval.score}/100)"
                )
                _snackbars.tryEmit("Overseer staged ${bundle.versionLabel}: ${eval.verdict.label} (${eval.score}/100)")
            }.onFailure { err ->
                _snackbars.tryEmit("Update rejected: ${err.message}")
            }
        }
    }

    fun applyStagedUpgrade() {
        val eval = _overseerState.value.stagedCandidate ?: return
        val bundle = eval.bundle
        bundle.customEquations?.let { saveCustomEquations(it) }
        val cur = _commsState.value
        val existingTitles = cur.plannerItems.map { it.title.lowercase() }.toSet()
        val newItems = bundle.plannerTitles
            .filter { it.lowercase() !in existingTitles }
            .map { t ->
                com.example.engine.PlannerItem(
                    id = "pln_${UUID.randomUUID().toString().take(8)}",
                    title = t.take(80),
                    detail = "Applied from ${bundle.versionLabel}"
                )
            }
        val rec = com.example.engine.LocalUpdateRecord(
            versionLabel = bundle.versionLabel,
            appliedAtMs = System.currentTimeMillis(),
            summary = "${bundle.summary} · Overseer ${eval.verdict.label} (${eval.score}/100)",
            sha256 = bundle.sha256
        )
        saveComms(
            cur.copy(
                plannerItems = newItems + cur.plannerItems,
                updateHistory = (listOf(rec) + cur.updateHistory).take(24),
                lastUpdateCheckMs = System.currentTimeMillis(),
                lastUpdateNote = "Applied ${bundle.versionLabel} (SHA ${bundle.sha256.take(8)}, Overseer ${eval.score}/100)"
            )
        )
        _overseerState.value = _overseerState.value.copy(
            stagedCandidate = null,
            lastVerdictNote = "Applied ${bundle.versionLabel}. Baseline kept intact for 1-tap rollback."
        )
        _snackbars.tryEmit("Applied ${bundle.versionLabel} — baseline preserved for rollback")
    }

    fun discardStagedUpgrade() {
        _overseerState.value = _overseerState.value.copy(
            stagedCandidate = null,
            lastVerdictNote = "Discarded staged upgrade — staying on stable baseline."
        )
        _snackbars.tryEmit("Kept stable baseline")
    }

    fun pinCurrentAsStableBaseline() {
        val next = com.example.engine.StableBaselineSnapshot(
            versionLabel = "v8.0-pin-${_commsState.value.updateHistory.size + 1}",
            equations = _customEquations.value,
            pinnedAtMs = System.currentTimeMillis(),
            note = "User-pinned stable baseline."
        )
        com.example.engine.UpgradeOverseerEngine.saveBaseline(getApplication(), next)
        _overseerState.value = _overseerState.value.copy(
            baseline = next,
            lastVerdictNote = "Pinned ${next.versionLabel} as stable baseline."
        )
        _snackbars.tryEmit("Pinned ${next.versionLabel} as stable baseline")
    }

    fun rollbackToStableBaseline() {
        val base = _overseerState.value.baseline
        saveCustomEquations(base.equations)
        _overseerState.value = _overseerState.value.copy(
            stagedCandidate = null,
            lastVerdictNote = "Rolled back cleanly to ${base.versionLabel}."
        )
        _snackbars.tryEmit("Rolled back to ${base.versionLabel}")
    }

    fun formatOverseerPromptForChat(): String? {
        val staged = _overseerState.value.stagedCandidate ?: return null
        return com.example.engine.UpgradeOverseerEngine.formatLocalGgufReviewPrompt(staged)
    }

    fun toggleNeighborHotspot() {
        if (neighborWifiEngine.state.value.hotspotActive) {
            neighborWifiEngine.stopLocalHotspot(userInitiated = true)
            _snackbars.tryEmit("Paused neighbor Wi-Fi hotspot (auto-broadcast off until restarted)")
        } else {
            neighborWifiEngine.setAlwaysBroadcastHotspot(true)
            neighborWifiEngine.startLocalHotspot { _, msg ->
                _snackbars.tryEmit(msg)
            }
        }
    }

    fun toggleUdp47801() {
        if (neighborWifiEngine.state.value.udp47801Running) {
            neighborWifiEngine.stopUdp47801()
            _snackbars.tryEmit("UDP :47801 discovery paused")
        } else {
            neighborWifiEngine.startUdp47801()
            _snackbars.tryEmit("Listening on UDP :47801 (guest isolated)")
        }
    }

    fun broadcastBeacon47801() {
        neighborWifiEngine.broadcastBeacon47801(
            coarseGeohash = hardwareTelemetry.value.coarseGeohash(),
            swarmOrderR = _distanceLab.value.swarm.orderR
        ) { ok ->
            _snackbars.tryEmit(
                if (ok) "Broadcast neighbor beacon on UDP :47801"
                else "No local Wi-Fi/Hotspot — start Wi-Fi first"
            )
        }
    }

    fun openSystemTetheringSettings() {
        com.example.engine.NexusNeighborWifiEngine.openSystemTetheringSettings(getApplication())
            .onFailure { _snackbars.tryEmit("Open Settings → Connections → Mobile Hotspot to share 4G.") }
    }

    fun setFreeWifiAutoHone(enabled: Boolean) {
        val next = _freeWifiAutoHone.value.copy(
            autoHoneEnabled = enabled,
            lastSetupNote = if (enabled) "Auto-Hone enabled (every ${_freeWifiAutoHone.value.honeIntervalSec}s)." else "Auto-Hone paused."
        )
        _freeWifiAutoHone.value = next
        com.example.engine.FreeWifiAutoHoneEngine.save(getApplication(), next)
        _snackbars.tryEmit(next.lastSetupNote)
    }

    fun setFreeWifiAutoConnect(enabled: Boolean) {
        val next = _freeWifiAutoHone.value.copy(
            autoConnectEnabled = enabled,
            lastSetupNote = if (enabled) "Auto-Connect enabled — joins local Freewifi (:47470 + :47801) when Air-Gap is OFF." else "Auto-Connect paused."
        )
        _freeWifiAutoHone.value = next
        com.example.engine.FreeWifiAutoHoneEngine.save(getApplication(), next)
        _snackbars.tryEmit(next.lastSetupNote)
    }

    fun runFreeWifiAutoHoneNow(): com.example.engine.FreeWifiAutoHoneState {
        val airGapped = _airGapState.value.airGap.airGapped
        if (!airGapped) neighborWifiEngine.refreshGatewayStatus()
        val next = com.example.engine.FreeWifiAutoHoneEngine.evaluateHoneTick(
            current = _freeWifiAutoHone.value,
            neighborPeers = neighborWifiState.value.peers,
            lanPeers = meshState.value.peers,
            airGapped = airGapped
        )
        _freeWifiAutoHone.value = next
        com.example.engine.FreeWifiAutoHoneEngine.save(getApplication(), next)
        if (!airGapped && next.autoConnectEnabled) {
            if (!neighborWifiEngine.state.value.udp47801Running) neighborWifiEngine.startUdp47801()
            if (!meshState.value.isLanMeshRunning) toggleLanMesh()
            neighborWifiEngine.broadcastBeacon47801(
                coarseGeohash = hardwareTelemetry.value.coarseGeohash(),
                swarmOrderR = _distanceLab.value.swarm.orderR
            )
        }
        _snackbars.tryEmit(next.lastSetupNote)
        return next
    }

    fun setupFreeWifiBroadcast(): String {
        val airGapped = _airGapState.value.airGap.airGapped
        if (airGapped) {
            val msg = "Freewifi Auto-Setup blocked — turn Air-Gap Sanctuary OFF first."
            _freeWifiAutoHone.value = _freeWifiAutoHone.value.copy(lastSetupNote = msg)
            _snackbars.tryEmit(msg)
            return msg
        }
        val next = _freeWifiAutoHone.value.copy(
            autoHoneEnabled = true,
            autoConnectEnabled = true,
            lastSetupNote = "Freewifi Auto-Setup live: :47470 + :47801 + :47880 armed. Copy SSID 'Freewifi' for exact system hotspot."
        )
        _freeWifiAutoHone.value = next
        com.example.engine.FreeWifiAutoHoneEngine.save(getApplication(), next)
        neighborWifiEngine.setAlwaysBroadcastHotspot(true)
        if (!neighborWifiEngine.state.value.udp47801Running) neighborWifiEngine.startUdp47801()
        if (!meshState.value.isLanMeshRunning) toggleLanMesh()
        if (!_portal47880Running.value) togglePortal47880()
        neighborWifiEngine.startLocalHotspot { _, msg ->
            _snackbars.tryEmit(msg)
        }
        val ctx = getApplication<Application>()
        val cm = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
        cm?.setPrimaryClip(android.content.ClipData.newPlainText("Freewifi SSID", next.targetSsid))
        neighborWifiEngine.broadcastBeacon47801(
            coarseGeohash = hardwareTelemetry.value.coarseGeohash(),
            swarmOrderR = _distanceLab.value.swarm.orderR
        )
        return com.example.engine.FreeWifiAutoHoneEngine.buildSetupChecklist(
            autoHone = next,
            wifiState = neighborWifiEngine.state.value,
            lanRunning = meshState.value.isLanMeshRunning,
            portalRunning = _portal47880Running.value,
            airGapped = false
        )
    }

    fun setNeighborGuestIsolation(enabled: Boolean) {
        neighborWifiEngine.setGuestIsolation(enabled)
    }

    fun queueStoreForwardNote(body: String) {
        neighborWifiEngine.queueAndBroadcastStoreForward(
            body = body,
            coarseGeohash = hardwareTelemetry.value.coarseGeohash(),
            swarmOrderR = _distanceLab.value.swarm.orderR
        ) { ok ->
            _snackbars.tryEmit(
                if (ok) "Stored & broadcast offline relay (:47801)"
                else "Stored locally in offline queue for later flush"
            )
        }
    }

    fun flushStoreForwardQueue() {
        neighborWifiEngine.flushStoreForwardQueue(
            coarseGeohash = hardwareTelemetry.value.coarseGeohash(),
            swarmOrderR = _distanceLab.value.swarm.orderR
        ) { count ->
            _snackbars.tryEmit("Flushed $count offline relay envelope(s) on :47801")
        }
    }

    fun clearStoreForwardQueue() {
        neighborWifiEngine.clearStoreForwardQueue()
        _snackbars.tryEmit("Cleared store-and-forward queue")
    }

    fun exportSelfHostedOverlay(type: String) {
        neighborWifiEngine.shareMeshConfig(type)
            .onFailure { err -> _snackbars.tryEmit("Export failed: ${err.message}") }
    }

    fun startRtcCall(remotePeerId: String, remoteLabel: String, remoteIpHint: String = "", isVideo: Boolean = true) {
        if (!neighborWifiEngine.state.value.udp47801Running) {
            neighborWifiEngine.startUdp47801()
        }
        meshWebRtcEngine.startOutgoingCall(remotePeerId, remoteLabel, remoteIpHint, isVideo)
        logLiveEvent("P2P ${if (isVideo) "video" else "audio"} call signaling → ${remoteLabel.ifBlank { remoteIpHint }} (:47801)")
    }

    fun acceptRtcCall() {
        meshWebRtcEngine.acceptIncomingCall()
    }

    fun rejectRtcCall() {
        meshWebRtcEngine.rejectIncomingCall()
    }

    fun hangUpRtcCall() {
        meshWebRtcEngine.hangUp()
    }

    fun resetRtcCall() {
        meshWebRtcEngine.resetToIdle()
    }

    fun toggleRtcMic() = meshWebRtcEngine.toggleMic()
    fun toggleRtcVideo() = meshWebRtcEngine.toggleVideo()
    fun flipRtcCamera() = meshWebRtcEngine.flipCamera()
    fun toggleRtcSpeaker() = meshWebRtcEngine.toggleSpeakerphone()
    fun sendRtcDataMessage(text: String) = meshWebRtcEngine.sendDataChannelMessage(text)
    fun setRtcTransportMode(mode: com.example.engine.QuantumTransportMode) = meshWebRtcEngine.setTransportMode(mode)
    fun setRtcSelfHostedStun(uri: String) = meshWebRtcEngine.setSelfHostedStunUri(uri)
    fun importRtcManualSdp(raw: String) = meshWebRtcEngine.importManualSdp(raw)
    fun refreshRtcOverlays() = meshWebRtcEngine.refreshOverlays()
    fun getRtcEglContext() = meshWebRtcEngine.getEglBaseContext()

    private fun startMeshWatchdogLoop() {
        watchdogJob?.cancel()
        watchdogJob = viewModelScope.launch {
            kotlinx.coroutines.delay(4_000L)
            while (true) {
                val airGapSnap = _airGapState.value
                val due = com.example.engine.AirGapAndStabilityEngine.isCalmPulseDue(
                    state = airGapSnap,
                    powerMode = _watchdogState.value.powerPrivacyMode,
                    thermalLevel = _thermalProfile.value.level.name
                )
                if (_watchdogState.value.enabled && !airGapSnap.airGap.airGapped && due) {
                    _airGapState.value = com.example.engine.AirGapAndStabilityEngine.markCalmPulse(airGapSnap)
                    runWatchdogCheckInternal(manual = false)
                }
                // Calm 5-minute (300 s) autowatchdog sync pulse — zero central time server, thermal/Air-Gap gated.
                kotlinx.coroutines.delay(com.example.engine.AirGapAndStabilityEngine.CALM_PULSE_INTERVAL_MS)
            }
        }
    }

    fun runWatchdogCheckNow() {
        viewModelScope.launch {
            runWatchdogCheckInternal(manual = true)
        }
    }

    private fun runWatchdogCheckInternal(manual: Boolean) {
        refreshThermalProfile()
        neighborWifiEngine.refreshGatewayStatus()
        val nowMs = System.currentTimeMillis()
        val curW = _watchdogState.value
        val stagedApproved = _overseerState.value.stagedCandidate?.let {
            it.verdict == com.example.engine.OverseerVerdict.APPROVE && it.score >= 80
        } ?: false

        // Observe all live & fallen nodes across mesh, optional dongle, Open AI federation, and GibberLink.
        val observed = mutableListOf<com.example.engine.ObservedNodeHealth>()
        meshState.value.peers.forEach { p ->
            val healthy = (nowMs - p.lastSeenMs) <= com.example.engine.MeshWatchdogEngine.STALE_PEER_MS
            observed += com.example.engine.ObservedNodeHealth(
                key = "mesh_${p.peerId}",
                label = p.label.ifBlank { p.peerId },
                kind = com.example.engine.FallenNodeKind.MESH_PEER,
                endpoint = p.endpoint,
                isHealthy = healthy,
                lastSeenMs = p.lastSeenMs,
                reason = if (healthy) "" else "No beacon past 3m"
            )
        }
        dongleState.value.knownPeers.forEach { dp ->
            val healthy = dongleState.value.isJoined && (nowMs - dp.lastSeenMs) <= com.example.engine.MeshWatchdogEngine.STALE_PEER_MS
            observed += com.example.engine.ObservedNodeHealth(
                key = "dongle_${dp.ipAddress}",
                label = dp.label.ifBlank { dp.ipAddress },
                kind = com.example.engine.FallenNodeKind.DONGLE_PEER,
                endpoint = dp.ipAddress,
                isHealthy = healthy,
                lastSeenMs = dp.lastSeenMs,
                reason = when {
                    !dongleState.value.isJoined -> "Dongle LAN offline (optional)"
                    !healthy -> "No dongle handshake past 3m"
                    else -> ""
                }
            )
        }
        _federationState.value.nodes.forEach { node ->
            val healthy = node.status != com.example.engine.OpenAiNodeStatus.UNREACHABLE
            observed += com.example.engine.ObservedNodeHealth(
                key = "ai_${node.id}",
                label = node.label,
                kind = com.example.engine.FallenNodeKind.OPEN_AI_NODE,
                endpoint = node.baseUrl,
                isHealthy = healthy,
                lastSeenMs = node.lastCheckedMs,
                reason = if (healthy) "" else node.lastNote
            )
        }
        val glCur = gibberController.state
        if (glCur.activePeerAnonId.isNotBlank() && glCur.lastPeerSeenMs > 0L) {
            val healthy = (nowMs - glCur.lastPeerSeenMs) <= com.example.engine.GibberLinkProtocol.PEER_TIMEOUT_MS
            observed += com.example.engine.ObservedNodeHealth(
                key = "gl_${glCur.activePeerAnonId}",
                label = "GibberLink ${glCur.activePeerAnonId}",
                kind = com.example.engine.FallenNodeKind.GIBBER_PEER,
                endpoint = glCur.activeTransport,
                isHealthy = healthy,
                lastSeenMs = glCur.lastPeerSeenMs,
                reason = if (healthy) "" else "Peer ACK timed out"
            )
        }

        val reconcile = com.example.engine.MeshWatchdogEngine.reconcileFallenNodes(
            existing = curW.fallenNodes,
            observed = observed,
            autoReconnectEnabled = curW.autoReconnectFallenNodes,
            powerMode = curW.powerPrivacyMode,
            nowMs = nowMs,
            forceManual = manual
        )

        val combinedPeerTimes = meshState.value.peers.map { it.lastSeenMs } +
            neighborWifiEngine.state.value.peers.map { it.lastSeenMs }
        val decision = com.example.engine.MeshWatchdogEngine.evaluate(
            state = curW,
            input = com.example.engine.WatchdogCheckInput(
                lan47470Running = meshState.value.isLanMeshRunning,
                udp47801Running = neighborWifiEngine.state.value.udp47801Running,
                cellularGatewayActive = neighborWifiEngine.state.value.cellular4gGatewayActive,
                storeForwardQueued = neighborWifiEngine.state.value.storeForwardQueue.size,
                thermalLevel = _thermalProfile.value.level,
                availableRamMb = ramTelemetry.value.availableMb,
                hasStagedApprovedUpgrade = stagedApproved,
                peerLastSeenMs = combinedPeerTimes,
                fallenNodeCount = reconcile.fallenCount,
                reconnectingNodeCount = reconcile.dueForReconnect.size,
                nowMs = nowMs
            )
        )

        var recovered = reconcile.newlyRecovered.size
        if (decision.restartLan47470) {
            runCatching { toggleLanMesh() }
            recovered++
        }
        if (decision.restartUdp47801) {
            neighborWifiEngine.startUdp47801()
            recovered++
        }
        neighborWifiEngine.ensureHotspotBroadcastIfPermitted(force = manual)
        freeinternetDongleEngine.refreshPresence(curW.powerPrivacyMode)

        // Dispatch polite, privacy-safe auto-reconnect probes for due fallen nodes.
        var pokedLanPeer = false
        var pokedDongleScan = false
        var pokedGibberOffer = false
        reconcile.dueForReconnect.forEach { entry ->
            when (entry.kind) {
                com.example.engine.FallenNodeKind.OPEN_AI_NODE -> {
                    val nodeId = entry.key.removePrefix("ai_")
                    pingFederationNode(nodeId)
                }
                com.example.engine.FallenNodeKind.MESH_PEER -> {
                    if (!pokedLanPeer && meshState.value.isLanMeshRunning) {
                        pokedLanPeer = true
                        val hello = com.example.engine.DongleHandshakeProtocol.formatHello(
                            offlineMeshEngine.currentAnonNodeId(),
                            com.example.engine.MeshPrivacyGuard.BROADCAST_NAME,
                            com.example.engine.MeshPrivacyGuard.CapabilityMetadata().toCompactTag()
                        )
                        viewModelScope.launch(Dispatchers.IO) {
                            offlineMeshEngine.trySendRawBlocking(hello)
                        }
                    }
                }
                com.example.engine.FallenNodeKind.DONGLE_PEER -> {
                    if (!pokedDongleScan && dongleState.value.isJoined) {
                        pokedDongleScan = true
                        freeinternetDongleEngine.triggerScanIfJoined(curW.powerPrivacyMode, force = true)
                    }
                }
                com.example.engine.FallenNodeKind.GIBBER_PEER -> {
                    if (!pokedGibberOffer && glCur.enabled && !micListenerState.value.isMuted) {
                        pokedGibberOffer = true
                        sendGibberLinkOffer()
                    }
                }
            }
        }

        if (freeinternetDongleEngine.state.value.queuedMessageCount > 0 &&
            (freeinternetDongleEngine.state.value.isJoined || meshState.value.isLanMeshRunning || neighborWifiEngine.state.value.cellular4gGatewayActive)
        ) {
            flushDongleStoreForwardQueue()
        }
        // Sync Calien Beacon horizontal cascade during watchdog sweeps (zero toll, zero extraction).
        if (meshState.value.isLanMeshRunning &&
            !_airGapState.value.airGap.airGapped &&
            (_calienMatrix.value.peerBeacons.isNotEmpty() || manual)
        ) {
            val pkt = com.example.engine.CalienHorizontalSyncEngine.buildSyncPacket(
                originId = offlineMeshEngine.currentAnonNodeId().ifBlank { "nexus-horizon" },
                state = _calienMatrix.value,
                ttl = com.example.engine.CalienHorizontalSyncEngine.DEFAULT_TTL
            )
            offlineMeshEngine.sendCalienFrame(pkt.wireFrame)
        }
        val glTick = gibberController.checkTimeoutAndRetries(nowMs, curW.powerPrivacyMode)
        if (glTick.state != _gibberSessionState.value) {
            _gibberSessionState.value = glTick.state
        }
        if (!micListenerState.value.isMuted && (glTick.retryMeshFrame != null || glTick.retryCompactFrame != null)) {
            dispatchGibberFrameAcrossPaths(
                meshFrame = glTick.retryMeshFrame,
                compactFrame = glTick.retryCompactFrame,
                allowQueue = false
            )
        }
        if (decision.sendKeepAliveBeacon && neighborWifiEngine.state.value.udp47801Running) {
            neighborWifiEngine.broadcastBeacon47801(
                coarseGeohash = hardwareTelemetry.value.coarseGeohash(),
                swarmOrderR = _distanceLab.value.swarm.orderR
            )
        }
        if (decision.flushStoreForward) {
            neighborWifiEngine.flushStoreForwardQueue(
                coarseGeohash = hardwareTelemetry.value.coarseGeohash(),
                swarmOrderR = _distanceLab.value.swarm.orderR
            )
        }
        if (decision.autoApplyStagedUpgrade) {
            applyStagedUpgrade()
        }

        val next = curW.copy(
            health = decision.health,
            totalChecks = curW.totalChecks + 1,
            totalRecoveries = curW.totalRecoveries + recovered,
            nodesAutoReconnected = curW.nodesAutoReconnected + reconcile.newlyRecovered.size,
            consecutiveRecoveries = if (recovered > 0) curW.consecutiveRecoveries + 1 else 0,
            stalePeersPruned = decision.stalePeerCount,
            fallenNodes = reconcile.entries,
            lastCheckMs = nowMs
        )
        val hasNodeActivity = reconcile.dueForReconnect.isNotEmpty() || reconcile.newlyRecovered.isNotEmpty()
        _watchdogState.value = if (recovered > 0 || manual || decision.autoApplyStagedUpgrade || hasNodeActivity) {
            val cat = when {
                decision.autoApplyStagedUpgrade -> "UPDATE"
                reconcile.newlyRecovered.isNotEmpty() -> "REJOIN"
                reconcile.dueForReconnect.isNotEmpty() -> "RETRY"
                recovered > 0 -> "RECOVER"
                else -> "CHECK"
            }
            val msg = when {
                reconcile.newlyRecovered.isNotEmpty() ->
                    "Reconnected: ${reconcile.newlyRecovered.joinToString { it.label }}"
                reconcile.dueForReconnect.isNotEmpty() ->
                    "Auto-reconnecting ${reconcile.dueForReconnect.size} fallen node(s): ${reconcile.dueForReconnect.take(2).joinToString { it.label }}"
                else -> decision.summary
            }
            com.example.engine.MeshWatchdogEngine.appendEvent(next, category = cat, message = msg)
        } else {
            next.copy(lastActionNote = decision.summary)
        }
        if (manual) _snackbars.tryEmit("Watchdog: ${decision.summary}")
    }

    fun toggleWatchdogEnabled(enabled: Boolean) {
        val next = _watchdogState.value.copy(
            enabled = enabled,
            health = if (enabled) com.example.engine.WatchdogHealth.HEALTHY else com.example.engine.WatchdogHealth.STANDBY
        )
        _watchdogState.value = com.example.engine.MeshWatchdogEngine.appendEvent(
            next, "CONFIG", if (enabled) "Auto-connect watchdog armed" else "Auto-connect watchdog paused"
        )
        com.example.engine.MeshWatchdogEngine.savePrefs(getApplication(), _watchdogState.value)
    }

    fun toggleWatchdogAutoApplyUpdates(enabled: Boolean) {
        val next = _watchdogState.value.copy(autoApplyApprovedConfigUpdates = enabled)
        _watchdogState.value = com.example.engine.MeshWatchdogEngine.appendEvent(
            next, "UPDATE", if (enabled) "Auto-apply approved Overseer updates ON" else "Manual-only Overseer updates"
        )
        com.example.engine.MeshWatchdogEngine.savePrefs(getApplication(), _watchdogState.value)
    }

    fun toggleWatchdogAutoReconnectFallen(enabled: Boolean) {
        val next = _watchdogState.value.copy(autoReconnectFallenNodes = enabled)
        _watchdogState.value = com.example.engine.MeshWatchdogEngine.appendEvent(
            next, "RETRY", if (enabled) "Fallen-node auto-reconnect ON (backoff 15s–5m)" else "Fallen-node auto-reconnect paused"
        )
        com.example.engine.MeshWatchdogEngine.savePrefs(getApplication(), _watchdogState.value)
    }

    fun reconnectFallenNodeNow(key: String) {
        val entry = _watchdogState.value.fallenNodes.firstOrNull { it.key == key } ?: return
        when (entry.kind) {
            com.example.engine.FallenNodeKind.OPEN_AI_NODE -> pingFederationNode(entry.key.removePrefix("ai_"))
            com.example.engine.FallenNodeKind.DONGLE_PEER -> {
                freeinternetDongleEngine.refreshPresence(_watchdogState.value.powerPrivacyMode)
                if (dongleState.value.isJoined) {
                    freeinternetDongleEngine.triggerScanIfJoined(_watchdogState.value.powerPrivacyMode, force = true)
                    _snackbars.tryEmit("Re-scanning Freeinternet dongle LAN for ${entry.label}…")
                } else {
                    _snackbars.tryEmit("Dongle LAN not joined — queued until dongle returns.")
                }
            }
            com.example.engine.FallenNodeKind.MESH_PEER -> {
                val hello = com.example.engine.DongleHandshakeProtocol.formatHello(
                    offlineMeshEngine.currentAnonNodeId(),
                    com.example.engine.MeshPrivacyGuard.BROADCAST_NAME,
                    com.example.engine.MeshPrivacyGuard.CapabilityMetadata().toCompactTag()
                )
                viewModelScope.launch(Dispatchers.IO) {
                    offlineMeshEngine.trySendRawBlocking(hello)
                }
                _snackbars.tryEmit("Sent anonymous reconnect hello for ${entry.label}.")
            }
            com.example.engine.FallenNodeKind.GIBBER_PEER -> sendGibberLinkOffer()
        }
        val now = System.currentTimeMillis()
        val updated = _watchdogState.value.fallenNodes.map {
            if (it.key == key) it.copy(
                status = com.example.engine.NodeLinkStatus.RECONNECTING,
                attempts = it.attempts + 1,
                lastAttemptMs = now,
                nextRetryMs = now + com.example.engine.MeshWatchdogEngine.computeBackoffMs(it.attempts),
                note = "Manual reconnect probe sent."
            ) else it
        }
        _watchdogState.value = com.example.engine.MeshWatchdogEngine.appendEvent(
            _watchdogState.value.copy(fallenNodes = updated),
            "RETRY",
            "Manual reconnect triggered for ${entry.label}"
        )
    }

    fun setPowerPrivacyMode(mode: com.example.engine.PowerPrivacyMode) {
        val next = com.example.engine.MeshWatchdogEngine.applyPowerPrivacyMode(_watchdogState.value, mode)
        _watchdogState.value = next
        com.example.engine.MeshWatchdogEngine.savePrefs(getApplication(), next)
        if (mode == com.example.engine.PowerPrivacyMode.BATTERY_PRIVACY) {
            setCommsSameAreaOnly(true)
        }
        _snackbars.tryEmit("${mode.label}: ${mode.intervalSec}s watchdog cadence")
    }

    fun approveAgentAction(recordId: String) {
        val cur = _agentEcosystem.value
        val rec = cur.actionLog.firstOrNull { it.id == recordId } ?: return
        val nextLog = cur.actionLog.map {
            if (it.id == recordId) it.copy(undoKind = "", actionLabel = "${it.actionLabel} (Approved)") else it
        }
        com.example.engine.AgentActionBridge.saveActionLog(getApplication(), nextLog)
        _agentEcosystem.value = cur.copy(actionLog = nextLog, lastActionNote = "Approved ${rec.actionLabel}")
        _snackbars.tryEmit("Approved ${rec.actionLabel}")
    }

    fun toggleAgentCapability(roleKey: String, cap: com.example.engine.AgentCapability) {
        val cur = _agentEcosystem.value
        val prof = cur.profileFor(roleKey)
        val nextSet = if (cap in prof.granted) prof.granted - cap else prof.granted + cap
        val nextMap = cur.permissionsByRole.toMutableMap().apply {
            put(prof.roleKey, prof.copy(granted = nextSet))
        }
        com.example.engine.AgentActionBridge.savePermissions(getApplication(), nextMap)
        _agentEcosystem.value = cur.copy(
            permissionsByRole = nextMap,
            lastActionNote = "${prof.roleKey}: ${cap.label} ${if (cap in nextSet) "GRANTED" else "REVOKED"}"
        )
    }

    fun grantAllAgentCapabilities(roleKey: String) {
        val cur = _agentEcosystem.value
        val key = roleKey.uppercase()
        val nextMap = cur.permissionsByRole.toMutableMap().apply {
            put(key, com.example.engine.RolePermissionProfile(key, com.example.engine.AgentCapability.entries.toSet()))
        }
        com.example.engine.AgentActionBridge.savePermissions(getApplication(), nextMap)
        _agentEcosystem.value = cur.copy(
            permissionsByRole = nextMap,
            lastActionNote = "$key granted all reversible context & edit permissions."
        )
    }

    fun revertAgentAction(recordId: String) {
        viewModelScope.launch {
            val cur = _agentEcosystem.value
            val rec = cur.actionLog.firstOrNull { it.id == recordId } ?: return@launch
            when (rec.undoKind) {
                "ENGRAM_UPSERT", "ENGRAM_RESTORE" -> {
                    com.example.engine.AgentActionBridge.decodeEngramSnapshot(rec.undoSnapshotJson)?.let {
                        repository.upsertEngram(it)
                        _snackbars.tryEmit("Reverted ${rec.actionLabel}: ${it.title}")
                    }
                }
                "EQUATION_RESTORE" -> {
                    com.example.engine.AgentActionBridge.decodeEquationSnapshot(rec.undoSnapshotJson)?.let {
                        saveCustomEquations(it)
                        _snackbars.tryEmit("Reverted equations changed by ${rec.roleKey}")
                    }
                }
                else -> _snackbars.tryEmit("Nothing to revert for ${rec.actionLabel}")
            }
            val nextLog = cur.actionLog.filterNot { it.id == recordId }
            com.example.engine.AgentActionBridge.saveActionLog(getApplication(), nextLog)
            _agentEcosystem.value = cur.copy(actionLog = nextLog, lastActionNote = "Reverted: ${rec.actionLabel}")
        }
    }

    fun buildFullEcosystemPromptForChat(rolePrefix: String = "@coder"): String {
        val paths = com.example.engine.EcosystemContextPackager.loadSelfSourcePaths(getApplication())
        val brief = com.example.engine.EcosystemContextPackager.buildContextBrief(
            meshState = meshState.value,
            neighborWifiState = neighborWifiEngine.state.value,
            watchdogState = _watchdogState.value,
            overseerState = _overseerState.value,
            rtcState = meshWebRtcEngine.state.value,
            models = models.value,
            engrams = engrams.value,
            customEquations = _customEquations.value,
            ramTelemetry = ramTelemetry.value,
            thermalProfile = _thermalProfile.value,
            selfSourcePaths = paths
        )
        return "$rolePrefix Review the live Nexus ecosystem context below and help cultivate, stabilize, or upgrade the local app & mesh network. You may use your permitted [NEXUS_*] tags for safe reversible updates.\n\n$brief"
    }

    fun registerStationaryAiNode(label: String, endpoint: String, modelTag: String, geohash: String) {
        val cleanLabel = label.trim().ifBlank { return }
        val node = com.example.engine.StationaryAiNode(
            label = cleanLabel.take(40),
            endpoint = endpoint.trim().take(80),
            modelTag = modelTag.trim().ifBlank { "GGUF / LLM Compute" }.take(40),
            coarseGeohash = geohash.trim().lowercase().take(7),
            isConnected = false,
            lastSeenMs = System.currentTimeMillis()
        )
        val next = listOf(node) + _stationaryAiNodes.value
        _stationaryAiNodes.value = next
        com.example.engine.AiStationaryNodeRegistry.save(getApplication(), next)
        _snackbars.tryEmit("Pinned stationary AI node '${node.label}' (lights up when connected)")
    }

    fun toggleStationaryAiConnected(id: String) {
        val next = _stationaryAiNodes.value.map { n ->
            if (n.id == id) n.copy(isConnected = !n.isConnected, lastSeenMs = System.currentTimeMillis()) else n
        }
        _stationaryAiNodes.value = next
        com.example.engine.AiStationaryNodeRegistry.save(getApplication(), next)
    }

    fun removeStationaryAiNode(id: String) {
        val next = _stationaryAiNodes.value.filterNot { it.id == id }
        _stationaryAiNodes.value = next
        com.example.engine.AiStationaryNodeRegistry.save(getApplication(), next)
        _snackbars.tryEmit("Removed stationary AI node")
    }

    private suspend fun executePermittedAgentActions(
        roleKey: String,
        modelName: String,
        assistantReply: String
    ) {
        val actions = com.example.engine.AgentActionBridge.parseActions(assistantReply)
        if (actions.isEmpty()) return
        val profile = _agentEcosystem.value.profileFor(roleKey)
        val records = mutableListOf<com.example.engine.AgentActionRecord>()
        val allEngrams = engrams.value

        for (act in actions) {
            if (!com.example.engine.AgentActionBridge.isPermitted(act, profile)) {
                records += com.example.engine.AgentActionRecord(
                    roleKey = roleKey,
                    modelName = modelName,
                    actionLabel = act::class.simpleName ?: "Action",
                    detail = "Blocked — permission revoked for $roleKey",
                    applied = false
                )
                continue
            }
            when (act) {
                is com.example.engine.ParsedAgentAction.PinEngram -> {
                    val target = com.example.engine.AgentActionBridge.findMatchingEngram(act.titleQuery, allEngrams)
                    if (target != null) {
                        val snap = com.example.engine.AgentActionBridge.encodeEngramSnapshot(target)
                        repository.upsertEngram(target.copy(isPinned = act.pin, updatedAt = System.currentTimeMillis()))
                        records += com.example.engine.AgentActionRecord(
                            roleKey = roleKey, modelName = modelName,
                            actionLabel = if (act.pin) "Pin" else "Unpin",
                            detail = target.title, applied = true,
                            undoKind = "ENGRAM_UPSERT", undoSnapshotJson = snap
                        )
                    }
                }
                is com.example.engine.ParsedAgentAction.PruneEngram -> {
                    val target = com.example.engine.AgentActionBridge.findMatchingEngram(act.titleQuery, allEngrams)
                    if (target != null && !target.isPinned) {
                        val snap = com.example.engine.AgentActionBridge.encodeEngramSnapshot(target)
                        repository.deleteEngram(target.id)
                        records += com.example.engine.AgentActionRecord(
                            roleKey = roleKey, modelName = modelName,
                            actionLabel = "Prune",
                            detail = target.title, applied = true,
                            undoKind = "ENGRAM_RESTORE", undoSnapshotJson = snap
                        )
                    }
                }
                is com.example.engine.ParsedAgentAction.EditEngram -> {
                    val target = com.example.engine.AgentActionBridge.findMatchingEngram(act.titleQuery, allEngrams)
                    if (target != null) {
                        val snap = com.example.engine.AgentActionBridge.encodeEngramSnapshot(target)
                        repository.upsertEngram(
                            target.copy(
                                summary = act.newSummary.take(300),
                                evolutionCount = target.evolutionCount + 1,
                                stateHistory = (target.summary + "\n" + target.stateHistory).take(800),
                                updatedAt = System.currentTimeMillis()
                            )
                        )
                        records += com.example.engine.AgentActionRecord(
                            roleKey = roleKey, modelName = modelName,
                            actionLabel = "Edit",
                            detail = target.title, applied = true,
                            undoKind = "ENGRAM_UPSERT", undoSnapshotJson = snap
                        )
                    }
                }
                is com.example.engine.ParsedAgentAction.AddEngram -> {
                    val entity = com.example.data.model.EngramEntity(
                        id = "eng_${UUID.randomUUID().toString().take(8)}",
                        title = act.title,
                        summary = act.summary,
                        domain = act.domain,
                        keywords = act.title.lowercase().split(" ").filter { it.length > 2 }.joinToString(","),
                        sourceRole = roleKey
                    )
                    repository.upsertEngram(entity)
                    records += com.example.engine.AgentActionRecord(
                        roleKey = roleKey, modelName = modelName,
                        actionLabel = "Add Memory",
                        detail = act.title, applied = true
                    )
                }
                is com.example.engine.ParsedAgentAction.UpdateEquations -> {
                    val curEq = _customEquations.value
                    val snap = com.example.engine.AgentActionBridge.encodeEquationSnapshot(curEq)
                    val nextEq = curEq.copy(
                        enabled = true,
                        temperatureExpr = act.tempExpr?.takeIf { it.isNotBlank() } ?: curEq.temperatureExpr,
                        maxTokensExpr = act.maxTokensExpr?.takeIf { it.isNotBlank() } ?: curEq.maxTokensExpr,
                        repeatPenaltyExpr = act.repeatExpr?.takeIf { it.isNotBlank() } ?: curEq.repeatPenaltyExpr
                    )
                    saveCustomEquations(nextEq)
                    records += com.example.engine.AgentActionRecord(
                        roleKey = roleKey, modelName = modelName,
                        actionLabel = "Update Equations",
                        detail = "temp=${nextEq.temperatureExpr}, max=${nextEq.maxTokensExpr}",
                        applied = true, undoKind = "EQUATION_RESTORE", undoSnapshotJson = snap
                    )
                }
                is com.example.engine.ParsedAgentAction.StageUpdateNote -> {
                    val bundle = com.example.engine.ParsedConfigUpdateBundle(
                        versionLabel = "agent-${roleKey.lowercase()}-${System.currentTimeMillis() % 10_000}",
                        summary = act.note,
                        sha256 = com.example.engine.MeshSecurityAndGeo.sha256Hex(act.note, 16),
                        customEquations = _customEquations.value,
                        plannerTitles = listOf(act.note.take(64))
                    )
                    val eval = com.example.engine.UpgradeOverseerEngine.evaluateCandidate(
                        bundle = bundle,
                        baseline = _overseerState.value.baseline,
                        thermalLevel = _thermalProfile.value.level,
                        availableRamMb = ramTelemetry.value.availableMb.toInt()
                    )
                    _overseerState.value = _overseerState.value.copy(
                        stagedCandidate = eval,
                        lastVerdictNote = "$roleKey staged update (${eval.verdict.label}, ${eval.score}/100)"
                    )
                    records += com.example.engine.AgentActionRecord(
                        roleKey = roleKey, modelName = modelName,
                        actionLabel = "Stage Update",
                        detail = "${act.note.take(48)} (${eval.score}/100)",
                        applied = true
                    )
                }
                is com.example.engine.ParsedAgentAction.WriteCodeFile -> {
                    val targetProjectId = _selectedProjectId.value ?: projects.value.firstOrNull()?.id
                    val safePath = com.example.engine.AgentActionBridge.sanitizeWorkspacePath(act.relativePath)
                    if (targetProjectId != null && safePath != null) {
                        workspaceManager.writeFile(targetProjectId, safePath, act.code)
                        repository.touchProject(targetProjectId)
                        _workspaceFiles.value = workspaceManager.listFiles(targetProjectId)
                        if (_selectedProjectId.value == targetProjectId) {
                            refreshWebPreview()
                        }
                        records += com.example.engine.AgentActionRecord(
                            roleKey = roleKey, modelName = modelName,
                            actionLabel = "Write Code",
                            detail = safePath,
                            applied = true
                        )
                        _snackbars.tryEmit("$roleKey wrote $safePath in Forge workspace.")
                    } else {
                        records += com.example.engine.AgentActionRecord(
                            roleKey = roleKey, modelName = modelName,
                            actionLabel = "Write Code",
                            detail = if (targetProjectId == null) "Skipped — no Forge project open" else "Blocked unsafe path",
                            applied = false
                        )
                    }
                }
                is com.example.engine.ParsedAgentAction.NavigateApp -> {
                    _agentNavigationEvents.tryEmit(act.target)
                    records += com.example.engine.AgentActionRecord(
                        roleKey = roleKey, modelName = modelName,
                        actionLabel = "Navigate",
                        detail = act.target,
                        applied = true
                    )
                }
                is com.example.engine.ParsedAgentAction.OpenInternetUrl -> {
                    val airGapOn = _airGapState.value.airGap.airGapped
                    if (airGapOn) {
                        records += com.example.engine.AgentActionRecord(
                            roleKey = roleKey, modelName = modelName,
                            actionLabel = "Open URL",
                            detail = "Blocked — Air-Gap ON (${act.url.take(48)})",
                            applied = false
                        )
                        _snackbars.tryEmit("Blocked external link (${act.url.take(40)}) — Air-Gap is ON.")
                    } else {
                        recordBlackboard("web_request", "${act.url}${if (act.purpose.isNotBlank()) " — ${act.purpose}" else ""}", "Q4", 0.72f)
                        records += com.example.engine.AgentActionRecord(
                            roleKey = roleKey, modelName = modelName,
                            actionLabel = "Open URL",
                            detail = "${act.url.take(64)}${if (act.purpose.isNotBlank()) " · ${act.purpose.take(32)}" else ""}",
                            applied = true
                        )
                        _snackbars.tryEmit("$roleKey proposed link (review before opening): ${act.url.take(64)}")
                    }
                }
                is com.example.engine.ParsedAgentAction.PersistState -> {
                    recordBlackboard("persist", "${act.title}: ${act.note}", "Q4", 0.85f)
                    val stepped = com.example.engine.CalienBeaconMatrixEngine.stepHorizon(_calienMatrix.value)
                    _calienMatrix.value = stepped
                    com.example.engine.NexusPersistentStateStore.saveCalienMatrix(getApplication(), stepped)
                    records += com.example.engine.AgentActionRecord(
                        roleKey = roleKey, modelName = modelName,
                        actionLabel = "Persist State",
                        detail = "${act.title} (∅U=${"%.2f".format(stepped.unnamedState.potentialU)})",
                        applied = true
                    )
                }
                is com.example.engine.ParsedAgentAction.UpdateLiveUi -> {
                    val (updated, notes) = terminalAndUiDelegate.applyUiPatchMap(
                        context = getApplication(),
                        patches = act.patches,
                        actor = roleKey
                    )
                    _darkTheme.value = updated.themeMode != "light"
                    val summary = notes.joinToString(", ")
                    records += com.example.engine.AgentActionRecord(
                        roleKey = roleKey, modelName = modelName,
                        actionLabel = "Update UI",
                        detail = summary.take(80),
                        applied = true
                    )
                    _snackbars.tryEmit("$roleKey updated live UI: ${summary.take(64)}")
                }
                is com.example.engine.ParsedAgentAction.RecordGeneTrial -> {
                    val msg = terminalAndUiDelegate.recordGeneTrial(
                        context = getApplication(),
                        geneId = act.geneId,
                        outcome = act.outcome,
                        note = act.note
                    )
                    records += com.example.engine.AgentActionRecord(
                        roleKey = roleKey, modelName = modelName,
                        actionLabel = "Gene Trial",
                        detail = msg.take(80),
                        applied = !msg.contains("not found")
                    )
                }
            }
        }
        if (records.isNotEmpty()) {
            val cur = _agentEcosystem.value
            val nextLog = (records + cur.actionLog).take(40)
            com.example.engine.AgentActionBridge.saveActionLog(getApplication(), nextLog)
            _agentEcosystem.value = cur.copy(
                actionLog = nextLog,
                lastActionNote = "${modelName}: ${records.count { it.applied }} action(s) applied, ${records.count { !it.applied }} blocked."
            )
            _snackbars.tryEmit("${modelName} ran ${records.count { it.applied }} permitted action(s) (reversible in AI Partners).")
        }
    }

    fun toggleGpsTelemetry() {
        if (hardwareTelemetry.value.gpsActive) {
            hardwareMeshTelemetry.stopGps()
            logLiveEvent("GPS telemetry paused")
        } else {
            val started = hardwareMeshTelemetry.startGps()
            logLiveEvent(if (started) "GPS telemetry active" else hardwareTelemetry.value.gpsNote)
        }
    }

    fun refreshBluetoothTelemetry() {
        val ok = hardwareMeshTelemetry.refreshBluetoothStatus()
        logLiveEvent(if (ok) hardwareTelemetry.value.btNote else "BT permission needed")
    }

    fun importDigitalFootprintFromUri(uri: Uri) {
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            NexusFootprintEngine.ingestFootprintUri(ctx, uri)
                .onSuccess { parsed ->
                    repository.upsertEngram(NexusFootprintEngine.toEngram(parsed))
                    recordBlackboard("nexus", "Imported ${parsed.summary}", "Q4", 0.88f)
                    val bumped = _nexusState.value.copy(importedCount = _nexusState.value.importedCount + 1)
                    _nexusState.value = bumped
                    NexusFootprintEngine.save(ctx, bumped)
                    runNexusPulseNow()
                    _snackbars.tryEmit("Nexus learned ${parsed.kindLabel}: ${parsed.itemCount} entries")
                }
                .onFailure { err ->
                    _snackbars.tryEmit("Footprint import failed: ${err.message ?: "Unreadable file"}")
                }
        }
    }

    fun selectAcousticBand(band: AcousticBand) {
        acousticModemEngine.selectBand(band)
        logLiveEvent("Acoustic band → ${band.label}")
    }

    fun transmitAcousticSignal(message: String) {
        val clean = message.trim()
        if (clean.isEmpty()) return
        acousticModemEngine.transmit(clean) { ok ->
            if (ok) {
                recordBlackboard("airlink", "TX: $clean", "Q2", 0.78f)
                logLiveEvent("Air-Link TX: $clean")
            }
        }
    }

    fun toggleAcousticListening() {
        if (acousticModem.value.isListening) {
            acousticModemEngine.stopListening()
            logLiveEvent("Air-Link RX standby")
        } else {
            if (!acousticModemEngine.hasMicPermission()) {
                _snackbars.tryEmit("Grant RECORD_AUDIO permission to enable acoustic listening.")
                return
            }
            // Release beamformer so both engines never compete for the same AudioFlinger record track.
            if (micArrayBeamformerEngine.state.value.isRunning) {
                micArrayBeamformerEngine.hardStop()
            }
            acousticModemEngine.startListening { decoded ->
                viewModelScope.launch {
                    val glFrame = com.example.engine.GibberLinkProtocol.decodeAnyFrame(
                        decoded,
                        offlineMeshEngine.getSharedPassphrase()
                    )
                    if (glFrame != null) {
                        handleIncomingGibberLinkFrame(glFrame, "ACOUSTIC_BFSK")
                        recordBlackboard("gibberlink", "RX ${glFrame.mode.code} from ${glFrame.anonNodeId}", "Q4", 0.90f)
                        return@launch
                    }
                    offlineMeshEngine.ingestAcousticPayload(
                        text = decoded,
                        nexusHash = _nexusState.value.fingerprintHash,
                        swarmOrderR = _distanceLab.value.swarm.orderR
                    )
                    _blackboard.value = SharedBlackboard.appendAcousticReceipt(
                        current = _blackboard.value,
                        bandLabel = acousticModem.value.band.label,
                        decodedText = decoded,
                        crcValid = true,
                        overflowArchiveFile = java.io.File(getApplication<Application>().filesDir, "shared_blackboard_overflow.jsonl")
                    )
                    SharedBlackboard.save(getApplication(), _blackboard.value)
                    repository.saveMessage(
                        ChatMessageEntity(
                            id = UUID.randomUUID().toString(),
                            sessionId = defaultSessionId,
                            isUser = false,
                            content = "**Acoustic Air-Link Received (${acousticModem.value.band.label})**\n$decoded",
                            roleUsed = ModelRole.MAIN.key,
                            modelName = "Peer A16 Air-Link",
                            routeNote = "Decoded via BFSK Goertzel RX · Synced to Mesh & Blackboard"
                        )
                    )
                    emitVesselEvent("airlink", "Received peer signal: $decoded")
                }
            }
            logLiveEvent("Air-Link RX listening (${acousticModem.value.band.label})")
        }
    }

    fun grantPhoneFolder(treeUri: Uri) {
        viewModelScope.launch {
            val state = withContext(Dispatchers.IO) {
                PhoneFolderBridge.persistAndIndex(getApplication(), treeUri)
            }
            _grantedFolder.value = state
            recordBlackboard("folder", "Indexed ${state.folderLabel}: ${state.files.size} files", "Q2", 0.80f)
            logLiveEvent("Folder granted: ${state.folderLabel} (${state.files.size} files)")
            _snackbars.tryEmit("Indexed ${state.files.size} files from ${state.folderLabel}")
        }
    }

    fun refreshThermalProfile() {
        val prevLevel = _thermalProfile.value.level
        val prof = DeviceThermalGovernor.sample(getApplication())
        _thermalProfile.value = prof
        _homeMaximizerState.value = com.example.engine.HomeDeviceMaximizerEngine.updateLocalPowerAndThermal(
            state = _homeMaximizerState.value,
            powerSource = if (prof.isCharging) com.example.engine.PowerSourceKind.AC else com.example.engine.PowerSourceKind.BATTERY,
            batteryPercent = prof.batteryPercent,
            thermalLevel = prof.level.name
        )
        harmonicAudioEngine.applyThermalGovernor(prof)
        pushWallpaperState()
        if (prof.level != prevLevel && prof.level.ordinal >= com.example.engine.ThermalLevel.THROTTLED.ordinal) {
            emitVesselEvent("thermal", "Thermal governor shifted to ${prof.level.label} at ${prof.batteryPercent} percent battery.")
        }
    }

    private fun recordBlackboard(source: String, text: String, quantTag: String = "Q4", salience: Float = 0.7f) {
        _blackboard.value = SharedBlackboard.appendAndPersist(
            context = getApplication(),
            current = _blackboard.value,
            source = source,
            rawText = text,
            quantTag = quantTag,
            salience = salience
        )
    }

    fun clearSharedBlackboard() {
        SharedBlackboard.clear(getApplication())
        _blackboard.value = emptyList()
        _snackbars.tryEmit("Cleared shared blackboard ring buffer")
    }

    // --- Real Coupled Distance & Resonance Lab Actions ---

    fun stepPhaseSwarm() {
        viewModelScope.launch {
            val nextSwarm = DistanceResonanceLab.stepSwarm(_distanceLab.value.swarm)
            _distanceLab.value = _distanceLab.value.copy(swarm = nextSwarm)
            // Real coupling: write swarm phases & order R straight into NCM state
            val updatedNcm = ncmState.value.copy(
                phaseMain = nextSwarm.phaseMain,
                phaseCoder = nextSwarm.phaseCoder,
                phaseReasoning = nextSwarm.phaseReasoning,
                phaseEngram = nextSwarm.phaseMirror,
                resonance = nextSwarm.orderR,
                couplingGain = nextSwarm.couplingK.coerceIn(0.1f, 1.5f),
                lastReflection = "Phase Swarm step #${nextSwarm.stepCount}: ${nextSwarm.regime} (R=${"%.2f".format(nextSwarm.orderR)})."
            )
            ncmStore.save(updatedNcm)
            recordBlackboard(
                source = "swarm",
                text = "Swarm #${nextSwarm.stepCount} → ${nextSwarm.regime} (R=${"%.2f".format(nextSwarm.orderR)})",
                quantTag = "Q2",
                salience = 0.62f
            )
            pushWallpaperState()
            if (nextSwarm.regime == "Constructive Lock") {
                emitVesselEvent("swarm", "Phase swarm reached constructive lock at R ${"%.2f".format(nextSwarm.orderR)}.")
            } else {
                logLiveEvent("Swarm step #${nextSwarm.stepCount}: ${nextSwarm.regime} (R=${"%.2f".format(nextSwarm.orderR)})")
            }
        }
    }

    fun divergePhaseSwarm() {
        viewModelScope.launch {
            val diverged = DistanceResonanceLab.divergeSwarm(_distanceLab.value.swarm)
            _distanceLab.value = _distanceLab.value.copy(swarm = diverged)
            val updatedNcm = ncmState.value.copy(
                phaseMain = diverged.phaseMain,
                phaseCoder = diverged.phaseCoder,
                phaseReasoning = diverged.phaseReasoning,
                phaseEngram = diverged.phaseMirror,
                resonance = diverged.orderR,
                curiosity = (ncmState.value.curiosity + 0.14f).coerceIn(0.1f, 0.98f),
                lastReflection = "Swarm offset for creative friction (R=${"%.2f".format(diverged.orderR)})."
            )
            ncmStore.save(updatedNcm)
            _snackbars.tryEmit("Swarm diverged for creative friction (R=${"%.2f".format(diverged.orderR)})")
        }
    }

    fun setSwarmCouplingK(k: Float) {
        viewModelScope.launch {
            val clamped = k.coerceIn(0.1f, 2.0f)
            _distanceLab.value = _distanceLab.value.copy(
                swarm = _distanceLab.value.swarm.copy(couplingK = clamped)
            )
            ncmStore.save(ncmState.value.copy(couplingGain = clamped.coerceIn(0.1f, 1.5f)))
        }
    }

    fun perturbPairedNode(pairId: String, curiosityDelta: Float = 0f, gammaDelta: Float = 0f, newSeed: String? = null) {
        viewModelScope.launch {
            val updatedPairs = DistanceResonanceLab.perturbPair(
                pairs = _distanceLab.value.pairs,
                pairId = pairId,
                curiosityDelta = curiosityDelta,
                gammaDelta = gammaDelta,
                newSeed = newSeed
            )
            DistanceResonanceLab.savePairs(getApplication(), updatedPairs)
            _distanceLab.value = _distanceLab.value.copy(pairs = updatedPairs)

            val pair = updatedPairs.firstOrNull { it.id == pairId } ?: return@launch
            // Real coupling: immediately propagate curiosity to NCM, Lorentz γ to Harmony PCM,
            // summary to Shared Blackboard, and upsert a real paired Engram in Room!
            val nextNcm = ncmState.value.copy(
                curiosity = pair.curiosity,
                lastReflection = "Paired sync ${pair.labelA} ⇄ ${pair.labelB}: curiosity=${"%.2f".format(pair.curiosity)}, γ=${"%.2f".format(pair.lorentzGamma)}x."
            )
            ncmStore.save(nextNcm)
            harmonicAudioEngine.applyLorentzGamma(pair.lorentzGamma)
            recordBlackboard(
                source = "sync",
                text = "${pair.labelA}⇄${pair.labelB} c=${"%.2f".format(pair.curiosity)} γ=${"%.2f".format(pair.lorentzGamma)}x '${pair.seedNote}'",
                quantTag = "Q2",
                salience = 0.78f
            )
            repository.upsertEngram(
                EngramEntity(
                    id = "paired_${pair.id}",
                    title = "Sync: ${pair.labelA} ⇄ ${pair.labelB}",
                    summary = "Curiosity ${"%.2f".format(pair.curiosity)} · Lorentz γ=${"%.2f".format(pair.lorentzGamma)}x · Seed: ${pair.seedNote} (#${pair.perturbationCount})",
                    domain = EngramDomain.ARCHITECTURE.key,
                    keywords = EngramEngine.extractTokens("${pair.labelA} ${pair.labelB} ${pair.seedNote}").take(10).joinToString(", "),
                    salience = 0.88f,
                    evolutionCount = pair.perturbationCount.coerceAtLeast(1),
                    sourceRole = ModelRole.REASONING.key,
                    isPinned = true
                )
            )
        }
    }

    fun setRelayPreset(preset: RelayDistancePreset) {
        _distanceLab.value = _distanceLab.value.copy(relayPreset = preset)
        harmonicAudioEngine.applyLorentzGamma(preset.timeDilationGamma)
    }

    fun toggleCymatics(enabled: Boolean) {
        _distanceLab.value = _distanceLab.value.copy(cymaticsEnabled = enabled)
    }

    fun toggleSensorSweep(enabled: Boolean) {
        _distanceLab.value = _distanceLab.value.copy(sensorSweepEnabled = enabled)
        if (enabled) {
            fieldSensorBridge.start()
            _snackbars.tryEmit("Sensors: ${fieldSensorBridge.snapshot.value.availableSensorsLabel}")
        } else {
            fieldSensorBridge.stop()
            harmonicAudioEngine.updateSensorEnergy(0f)
        }
    }

    /** Sends a real light-speed delayed message that commits to Shared Blackboard and delivers to chat upon arrival. */
    fun sendRelativisticRelayMessage(fromAgent: String, toAgent: String, payload: String) {
        val clean = payload.trim()
        if (clean.isEmpty()) return
        val preset = _distanceLab.value.relayPreset
        val updatedQueue = DistanceResonanceLab.enqueueDelayedMessage(
            queue = _distanceLab.value.relayQueue,
            preset = preset,
            fromAgent = fromAgent,
            toAgent = toAgent,
            payload = clean
        )
        _distanceLab.value = _distanceLab.value.copy(relayQueue = updatedQueue)
        val latest = updatedQueue.lastOrNull() ?: return
        _snackbars.tryEmit("Queued ${preset.label} signal (${preset.physicalDelayLabel})")

        viewModelScope.launch {
            delay(preset.lightDelayMs)
            recordBlackboard(
                source = "relay",
                text = "${fromAgent}→${toAgent} [${preset.label}]: $clean",
                quantTag = "Q4",
                salience = 0.80f
            )
            repository.saveMessage(
                ChatMessageEntity(
                    id = UUID.randomUUID().toString(),
                    sessionId = defaultSessionId,
                    isUser = false,
                    content = "**Relay Delivered (${preset.label}, γ=${"%.2f".format(preset.timeDilationGamma)}x)**\n$fromAgent → $toAgent: $clean",
                    roleUsed = ModelRole.REASONING.key,
                    modelName = "$toAgent Relay",
                    routeNote = "Delivered after ${preset.physicalDelayLabel} · Synced to Blackboard"
                )
            )
            emitVesselEvent("relay", "Signal from $fromAgent reached $toAgent across ${preset.label}.")
            // Trigger UI state refresh for countdown completion
            _distanceLab.value = _distanceLab.value.copy(relayQueue = _distanceLab.value.relayQueue.toList())
        }
    }

    /** Real 👍/👎 feedback from chat bubbles → tunes NCM phases, Self-Tuning Tank, Toroidal Slicer, and Blackboard. */
    fun submitMessageFeedback(message: ChatMessageEntity, accepted: Boolean) {
        viewModelScope.launch {
            refreshThermalProfile()
            engineManager.refreshRamTelemetry()
            val outcome = ContextChainEngine.applyUserFeedback(
                accepted = accepted,
                roleUsed = ModelRole.fromKey(message.roleUsed),
                currentTuning = _selfTuning.value,
                currentNcm = ncmState.value,
                currentSlice = _toroidalConfig.value,
                lastTokensPerSec = message.tokensPerSec,
                availableRamMb = ramTelemetry.value.availableMb
            )
            _selfTuning.value = outcome.nextTuning
            _toroidalConfig.value = outcome.nextSliceConfig
            ncmStore.save(outcome.nextNcm)
            recordBlackboard(
                source = "feedback",
                text = "${if (accepted) "UP" else "DOWN"} ${message.modelName}: ${message.content.take(110)}",
                quantTag = "Q2",
                salience = if (accepted) 0.82f else 0.72f
            )
            _snackbars.tryEmit(outcome.note)
        }
    }

    fun rollbackLastForgePatch() {
        val projectId = _selectedProjectId.value ?: return
        viewModelScope.launch {
            val restored = withContext(Dispatchers.IO) {
                PatchRollbackManager.rollback(getApplication(), projectId, workspaceManager)
            }
            if (restored != null) {
                _latestRollback.value = null
                _workspaceFiles.value = workspaceManager.listFiles(projectId)
                val reopen = restored.backups.firstOrNull { it.existedBefore }?.relativePath
                    ?: _workspaceFiles.value.firstOrNull()?.relativePath
                if (reopen != null) openWorkspaceFile(reopen)
                refreshWebPreview()
                recordBlackboard("forge", "Rolled back ${restored.label}", "Q2", 0.74f)
                _snackbars.tryEmit("Rolled back ${restored.backups.size} file(s)")
            } else {
                _snackbars.tryEmit("No rollback snapshot available for this project")
            }
        }
    }

    private fun ensureDefaultStarterProject() {
        viewModelScope.launch {
            projects.collect { list ->
                var firstSeededId: String? = null
                if (list.none { it.packageName == "com.aistudio.localforge.qxmvpk" }) {
                    val selfId = UUID.randomUUID().toString()
                    val fileCount = workspaceManager.scaffoldSelfSourceProject(selfId)
                    repository.saveProject(
                        ForgeProjectEntity(
                            id = selfId,
                            name = "LocalForge (Self-Edit)",
                            packageName = "com.aistudio.localforge.qxmvpk",
                            targetType = ProjectTarget.ANDROID_COMPOSE.key,
                            description = "This app's own full Kotlin/Compose source code ($fileCount files) + ARCHITECTURE_MAP.md — inspect, edit with your GGUFs, and export ZIP to rebuild a custom APK."
                        )
                    )
                    firstSeededId = selfId
                }
                if (list.none { it.packageName == "com.forged.relativitytime" }) {
                    val timeId = UUID.randomUUID().toString()
                    workspaceManager.scaffoldRelativityTimeMachine(timeId)
                    repository.saveProject(
                        ForgeProjectEntity(
                            id = timeId,
                            name = "Relativity Time Machine",
                            packageName = "com.forged.relativitytime",
                            targetType = ProjectTarget.WEB_APP.key,
                            description = "Special + General Relativity forward time dilation simulator (Lorentz γ, Schwarzschild gravity well, GPS +38.5 µs/day)"
                        )
                    )
                    if (firstSeededId == null) firstSeededId = timeId
                }
                if (_selectedProjectId.value == null || list.none { it.id == _selectedProjectId.value }) {
                    val nextId = firstSeededId ?: list.firstOrNull()?.id
                    if (nextId != null) selectProject(nextId)
                }
            }
        }
    }

    fun forkLocalForgeSelfProject() {
        viewModelScope.launch {
            val id = UUID.randomUUID().toString()
            val count = workspaceManager.scaffoldSelfSourceProject(id)
            repository.saveProject(
                ForgeProjectEntity(
                    id = id,
                    name = "LocalForge Self-Fork",
                    packageName = "com.aistudio.localforge.qxmvpk",
                    targetType = ProjectTarget.ANDROID_COMPOSE.key,
                    description = "Fresh editable copy of LocalForge's own source code ($count files) + ARCHITECTURE_MAP.md"
                )
            )
            selectProject(id)
            _snackbars.tryEmit("Unpacked $count LocalForge source files into Self-Fork workspace")
        }
    }

    fun toggleTheme() {
        val nextDark = !_darkTheme.value
        _darkTheme.value = nextDark
        terminalAndUiDelegate.syncThemeMode(getApplication(), nextDark, actor = "user_toggle")
    }

    fun runTerminalCommand(rawLine: String) {
        val clean = rawLine.trim()
        if (clean.isEmpty()) return
        val app = getApplication<Application>()
        val bridge = object : com.example.engine.TerminalHostBridge {
            override fun appFilesDir(): java.io.File = app.filesDir
            override fun activeForgeDir(): java.io.File? =
                _selectedProjectId.value?.let { workspaceManager.projectDir(it) }
            override fun grantedPhoneFolderSummary(): String {
                val f = _grantedFolder.value
                return if (f.treeUri.isBlank()) "none selected (use SAF folder picker)" else "${f.folderLabel} (${f.files.size} files indexed)"
            }
            override fun statusSummary(): String =
                "v${com.example.BuildConfig.VERSION_NAME} (code ${com.example.BuildConfig.VERSION_CODE}) · " +
                    "ggufs=${models.value.size} · engrams=${engrams.value.size} · bb=${_blackboard.value.size} · " +
                    "genes=${genes.value.size} · paid_pin=0 · " +
                    "projects=${projects.value.size} · airGap=${_airGapState.value.airGap.airGapped} · " +
                    "ramFree=${ramTelemetry.value.availableMb}MB"
            override fun modelsSummary(): String =
                if (models.value.isEmpty()) "No local .gguf models loaded."
                else models.value.joinToString("\n") { "- ${it.displayName} [${it.role}]" }
            override fun engramsSummary(): String =
                "${engrams.value.size} engram(s) · pinned=${engrams.value.count { it.isPinned }}"
            override fun blackboardSummary(): String =
                if (_blackboard.value.isEmpty()) "BB ∞ is empty."
                else "BB ∞ (${_blackboard.value.size} entries, latest 5):\n" +
                    _blackboard.value.takeLast(5).joinToString("\n") { "- [${it.source}] ${it.summary.take(90)}" }
            override fun meshSummary(): String =
                "LAN=${meshState.value.isLanMeshRunning} · peers=${meshState.value.peers.size} · tx=${meshState.value.packetsSent} rx=${meshState.value.packetsReceived}"
            override fun peersSummary(): String =
                if (meshState.value.peers.isEmpty()) "No live mesh peers discovered."
                else meshState.value.peers.joinToString("\n") { "- ${it.label} (${it.endpoint})" }
            override fun calienSummary(): String =
                com.example.engine.CalienBeaconMatrixEngine.describeInstanceStateMatrix(_calienMatrix.value) + "\n" +
                    com.example.engine.CalienHorizontalSyncEngine.describeSyncStatus(_calienMatrix.value)
            override fun forkCompareSummary(): String {
                val forks = com.example.engine.AppOperatorKnowledgeEngine.defaultIntegrationForks(
                    calienState = _calienMatrix.value,
                    meshPeerCount = meshState.value.peers.size,
                    modelCount = models.value.size
                )
                return com.example.engine.AppOperatorKnowledgeEngine.comparePossibilityForks(forks).summary
            }
            override fun triggerSync(): String {
                broadcastCalienHorizontalSync(_calienMatrix.value.mirrorX)
                return "Triggered zero-toll CALIEN1|SYNC| cascade."
            }
            override fun isAirGapped(): Boolean = _airGapState.value.airGap.airGapped
            override fun setAirGap(enabled: Boolean): String {
                if (_airGapState.value.airGap.airGapped != enabled) toggleAirGap()
                return "Air-Gap → ${if (enabled) "ON (external URLs blocked)" else "OFF (offline-first)"}"
            }
            override fun setPersonalContext(enabled: Boolean): String {
                setPersonalContextToAi(enabled)
                return "Personal AI context → ${if (enabled) "ON" else "OFF"}"
            }
            override fun navigate(target: String): String {
                _agentNavigationEvents.tryEmit(target)
                return "Navigating → $target"
            }
            override fun persistNote(title: String, note: String): String {
                recordBlackboard("terminal", "$title: $note", "Q4", 0.85f)
                val stepped = com.example.engine.CalienBeaconMatrixEngine.stepHorizon(_calienMatrix.value)
                _calienMatrix.value = stepped
                com.example.engine.NexusPersistentStateStore.saveCalienMatrix(app, stepped)
                return "Persisted '$title' to BB ∞ & ∅ lineage (∅U=${"%.2f".format(stepped.unnamedState.potentialU)})."
            }
            override fun requestUrl(url: String): String {
                val safe = com.example.engine.AgentActionBridge.validateInternetUrl(url)
                    ?: return "Rejected unsafe URL (use http:// or https:// only)."
                if (_airGapState.value.airGap.airGapped) {
                    return "Blocked — Air-Gap is ON."
                }
                recordBlackboard("web_request", safe, "Q4", 0.72f)
                _snackbars.tryEmit("Link logged for review: ${safe.take(64)}")
                return "Logged for explicit review: $safe"
            }
            override fun currentUiManifest(): com.example.engine.UiManifest = uiManifest.value
            override fun updateUiManifest(key: String, value: String): String {
                val (updated, note) = terminalAndUiDelegate.updateUi(app, key, value, actor = "terminal")
                _darkTheme.value = updated.themeMode != "light"
                return "UI live updated: $note (saved to filesDir/${com.example.engine.UiManifest.FILE_NAME})"
            }
            override fun resetUiManifest(): String {
                terminalAndUiDelegate.resetUi(app, actor = "terminal_reset")
                _darkTheme.value = true
                return "Reset ui_manifest.json to default dark theme."
            }
            override fun currentGenes(): List<com.example.engine.NexusGene> = genes.value
            override fun recordGeneTrial(geneId: String, outcome: com.example.engine.GeneOutcome): String =
                terminalAndUiDelegate.recordGeneTrial(app, geneId, outcome)
            override fun spliceGene(
                parentId: String,
                newId: String,
                trigger: String,
                surface: String,
                precondition: String,
                actionOp: String
            ): String = terminalAndUiDelegate.spliceGene(app, parentId, newId, trigger, surface, precondition, actionOp)
            override fun paidPinAuditSummary(): String =
                com.example.engine.NexusGeneEngine.auditFreeSubstrate(
                    genes = genes.value,
                    airGapped = _airGapState.value.airGap.airGapped
                ).summary
            override fun autoTuneSummary(): String {
                val p = lastUniversalPlan.value
                val ov = overseerTuneProfile.value
                return buildString {
                    appendLine("Overseer: ${ov.profileName} · samples=${ov.sampleCount} · autoSample=${if (ov.autoSampleEnabled) "ON (${ov.autoSampleIntervalSec}s)" else "OFF"}")
                    appendLine(if (p != null) "Plan: ${p.rationale}" else "Plan: (load or tune a model to compute)")
                    append(vaultAndBenchmarkDelegate.summaryForTerminal())
                }
            }
            override fun runAutoTuneAll(): String {
                autoTuneAllModels()
                return "Queued Universal Auto-Tune across ${models.value.size} model(s)."
            }
            override fun runBenchmark(query: String): String {
                val target = if (query.isBlank()) models.value.firstOrNull()
                else models.value.firstOrNull {
                    it.displayName.contains(query, ignoreCase = true) || it.fileName.contains(query, ignoreCase = true)
                }
                if (target == null) return "No matching GGUF model found to benchmark."
                runModelBenchmark(target)
                return "Started live tok/s benchmark for ${target.displayName}."
            }
            override fun setOverseerAutoSample(enabled: Boolean): String {
                toggleOverseerAutoSample(enabled)
                return "Overseer auto-sample → ${if (enabled) "ON" else "OFF"}"
            }
            override fun setOverseerSampleInterval(seconds: Int): String {
                setOverseerAutoSampleInterval(seconds)
                return "Overseer auto-sample interval → ${seconds.coerceIn(10, 300)}s"
            }
            override fun meshFilesSummary(): String {
                val st = fileMeshState.value
                val lines = mutableListOf(
                    "File Mesh: ${st.files.size} file(s) · 7s auto-sync=${if (st.autoSync7sEnabled) "ON" else "OFF"} · ticks=${st.syncTickCount}"
                )
                st.files.take(12).forEach { f ->
                    val tag = if (f.isRemoteManifestOnly) "[PEER:${f.sourcePeerId}]" else "[LOCAL]"
                    lines += "  • $tag ${f.fileName} (${f.kind.label}, ${com.example.engine.UniversalFileMeshEngine.formatMeshSize(f.sizeBytes)}, sha:${f.sha256Short})"
                }
                return lines.joinToString("\n")
            }
            override fun triggerMeshFilesSync(): String {
                syncFileMeshNow()
                return "Triggered immediate NXMESH1| sync sweep."
            }
            override fun setMeshFilesAutoSync7s(enabled: Boolean): String {
                toggleFileMeshAutoSync7s(enabled)
                return "7s File Mesh auto-sync → ${if (enabled) "ON" else "OFF"}"
            }
            override fun shardsSummary(): String {
                val sets = shardSets.value
                return if (sets.isEmpty()) "No split GGUF shards staged."
                else sets.joinToString("\n") { "- ${it.summary}" }
            }
            override fun mergeShardByBase(baseQuery: String): String {
                val found = shardSets.value.firstOrNull { it.baseName.contains(baseQuery, ignoreCase = true) }
                    ?: return "No split shard set matching '$baseQuery'. Run 'meshfiles shards'."
                mergeShardSet(found)
                return "Started streaming merge for ${found.baseName} (${found.totalExpected} shards)."
            }
            override fun inspectGgufSummary(query: String): String {
                val target = models.value.firstOrNull {
                    it.displayName.contains(query, ignoreCase = true) || it.fileName.contains(query, ignoreCase = true)
                } ?: return "No model matching '$query'."
                val plan = com.example.engine.UniversalGgufAutoTuner.planForFile(
                    file = File(target.filePath),
                    ram = ramTelemetry.value,
                    thermalLevel = _thermalProfile.value.level,
                    overseerTune = overseerTuneProfile.value,
                    roleHint = target.role
                )
                return "${target.displayName} [${target.role}] · ${target.architecture} · ${target.quantization}\n${plan.rationale}\nRungs: ${plan.fallbackLadder.joinToString(" → ") { it.label }}"
            }
            override fun wifiApkShareStatus(): String {
                val url = fileMeshAndPortalDelegate.refreshWifiShareUrl()
                val apkSize = fileMeshAndPortalDelegate.hostApkFile(app)?.length() ?: 0L
                return "Portal :47880=${if (_portal47880Running.value) "ON" else "OFF"} · Air-Gap=${if (_airGapState.value.airGap.airGapped) "ON" else "OFF"} · APK=${com.example.engine.UniversalFileMeshEngine.formatMeshSize(apkSize)}\nDownload URL: ${url ?: "(connect to Wi-Fi or start hotspot)"}"
            }
            override fun setPortalServerRunning(running: Boolean): String {
                if (_airGapState.value.airGap.airGapped && running) return "Blocked — turn Air-Gap OFF first."
                if (_portal47880Running.value != running) togglePortal47880()
                return "Wi-Fi APK Portal :47880 → ${if (running) "ON" else "OFF"}"
            }
            override fun phoneListSummary(query: String): String {
                val st = _grantedFolder.value
                if (st.treeUri.isBlank()) return "No phone folder granted yet. Run 'phone pick' or open Command Deck → Hub."
                val matches = PhoneFolderBridge.findFiles(st, query)
                if (matches.isEmpty()) return "No files matching '$query' in ${st.folderLabel} (${st.files.size} total)."
                return buildString {
                    appendLine("Phone folder '${st.folderLabel}' (${matches.size}/${st.files.size} file(s)):")
                    matches.take(30).forEach { f ->
                        appendLine("  • ${f.name} (${com.example.engine.UniversalFileMeshEngine.formatMeshSize(f.sizeBytes)}, ${f.mimeType})")
                    }
                }.trimEnd()
            }
            override fun phoneReadText(nameQuery: String): String =
                PhoneFolderBridge.readTextFile(app, _grantedFolder.value, nameQuery)
            override fun phoneWriteText(fileName: String, content: String): String =
                PhoneFolderBridge.writeTextFile(app, _grantedFolder.value, fileName, content)
            override fun triggerPhoneFolderPicker(): String {
                _agentNavigationEvents.tryEmit("hub")
                return "Opened Hub — tap 'Grant Phone Folder' to pick a SAF directory (zero broad storage permission)."
            }
            override fun loadGgufByQuery(query: String): String {
                val target = models.value.firstOrNull {
                    it.displayName.contains(query, ignoreCase = true) || it.fileName.contains(query, ignoreCase = true)
                } ?: return "No GGUF model matching '$query'."
                preloadModel(target)
                return "Loading ${target.displayName} into RAM..."
            }
            override fun unloadGgufEngine(): String {
                unloadEngine()
                return "Unloading active GGUF model from RAM."
            }
            override fun assignGgufRole(query: String, roleName: String): String {
                val target = models.value.firstOrNull {
                    it.displayName.contains(query, ignoreCase = true) || it.fileName.contains(query, ignoreCase = true)
                } ?: return "No GGUF model matching '$query'."
                val role = ModelRole.fromKey(roleName)
                assignModelRole(target, role)
                return "Assigned ${target.displayName} → ${role.label}"
            }
            override fun overseerStatusSummary(): String {
                val ov = overseerTuneProfile.value
                val prop = currentOverseerProposal()
                val base = _overseerState.value.baseline
                val staged = _overseerState.value.stagedCandidate
                val phone = _grantedFolder.value
                val hone = _freeWifiAutoHone.value
                return buildString {
                    appendLine("OVERSEER UNIFIED ACCESS")
                    appendLine("  Auto-Tune:  ${ov.profileName} · samples=${ov.sampleCount} · auto=${if (ov.autoSampleEnabled) "ON (${ov.autoSampleIntervalSec}s)" else "OFF"}")
                    appendLine("  Proposal:   ${prop.recommendedName} — ${prop.rationale}")
                    appendLine("  Baseline:   ${base.versionLabel} · staged=${staged?.bundle?.versionLabel ?: "(none)"}")
                    appendLine("  Phone SAF:  ${if (phone.treeUri.isBlank()) "not granted ('phone pick')" else "${phone.folderLabel} (${phone.files.size} files)"}")
                    appendLine("  GGUFs:      ${models.value.size} model(s) · shards=${shardSets.value.size}")
                    appendLine("  File Mesh:  ${fileMeshState.value.files.size} file(s) · 7s=${if (fileMeshState.value.autoSync7sEnabled) "ON" else "OFF"}")
                    appendLine("  Freewifi:   autoHone=${if (hone.autoHoneEnabled) "ON" else "OFF"} · autoConnect=${if (hone.autoConnectEnabled) "ON" else "OFF"} · ticks=${hone.honeTickCount}")
                    append("  Terminal:   phone | gguf | overseer run <cmd> | wifi")
                }
            }
            override fun sampleOverseerNow(): String {
                sampleOverseerTune()
                return "Sampled Overseer telemetry & updated proposal."
            }
            override fun applyOverseerNow(): String {
                applyOverseerTune()
                return "Applied Overseer tune proposal (reversible via 'overseer rollback')."
            }
            override fun rollbackOverseerNow(): String {
                revertOverseerTune()
                return "Rolled back Overseer tune to previous snapshot."
            }
            override fun wifiAutoHoneStatus(): String =
                com.example.engine.FreeWifiAutoHoneEngine.buildSetupChecklist(
                    autoHone = _freeWifiAutoHone.value,
                    wifiState = neighborWifiEngine.state.value,
                    lanRunning = meshState.value.isLanMeshRunning,
                    portalRunning = _portal47880Running.value,
                    airGapped = _airGapState.value.airGap.airGapped
                )
            override fun runWifiAutoHoneNow(): String = runFreeWifiAutoHoneNow().lastSetupNote
            override fun setWifiAutoHone(enabled: Boolean): String {
                setFreeWifiAutoHone(enabled)
                return "Freewifi Auto-Hone → ${if (enabled) "ON" else "OFF"}"
            }
            override fun setWifiAutoConnect(enabled: Boolean): String {
                setFreeWifiAutoConnect(enabled)
                return "Freewifi Auto-Connect → ${if (enabled) "ON" else "OFF"}"
            }
            override fun setWifiBroadcast(enabled: Boolean): String {
                if (_airGapState.value.airGap.airGapped && enabled) {
                    return "Blocked — turn Air-Gap OFF before broadcasting Freewifi."
                }
                if (enabled) {
                    if (!neighborWifiEngine.state.value.hotspotActive) toggleNeighborHotspot()
                    if (!neighborWifiEngine.state.value.udp47801Running) neighborWifiEngine.startUdp47801()
                } else {
                    neighborWifiEngine.stopLocalHotspot(userInitiated = true)
                }
                return "Freewifi broadcast → ${if (enabled) "ON" else "PAUSED"}"
            }
            override fun setupFreeWifiNow(): String = setupFreeWifiBroadcast()
        }
        terminalAndUiDelegate.runCommand(clean, bridge)
    }

    fun openCommandTerminal() {
        _agentNavigationEvents.tryEmit("terminal")
    }

    fun updateLiveUi(key: String, value: String) {
        val (updated, note) = terminalAndUiDelegate.updateUi(getApplication(), key, value, actor = "ui_tuner")
        _darkTheme.value = updated.themeMode != "light"
        _snackbars.tryEmit("UI updated: $note")
    }

    fun resetLiveUi() {
        terminalAndUiDelegate.resetUi(getApplication(), actor = "ui_tuner_reset")
        _darkTheme.value = true
        _snackbars.tryEmit("Reset ui_manifest.json to default dark theme.")
    }

    fun toggleGeneShareOptIn(geneId: String, enabled: Boolean) {
        val msg = terminalAndUiDelegate.toggleGeneShareOptIn(getApplication(), geneId, enabled)
        _snackbars.tryEmit(msg)
    }

    fun sendOptInGeneFrame(geneId: String) {
        val gene = genes.value.firstOrNull { it.id.equals(geneId, ignoreCase = true) } ?: return
        if (!gene.shareOptIn) {
            _snackbars.tryEmit("Enable Opt-In on ${gene.id} before sending (never default broadcast).")
            return
        }
        if (_airGapState.value.airGap.airGapped) {
            _snackbars.tryEmit("Air-Gap is ON — opt-in gene stays local.")
            return
        }
        val origin = offlineMeshEngine.currentAnonNodeId().ifBlank { "nexus-node" }
        val frame = com.example.engine.NexusGeneEngine.buildSignedOptInFrame(gene, origin)
        if (frame == null) {
            _snackbars.tryEmit("Gene frame blocked by paid_pin=0 or PII guard.")
            return
        }
        offlineMeshEngine.sendGeneFrame(frame) { ok ->
            _snackbars.tryEmit(
                if (ok) "Sent opt-in NXGENE1|S| (${gene.id}, TTL=3, CRC verified)."
                else "Gene framed locally; no active LAN mesh broadcast."
            )
        }
    }

    fun stageGeneFrame(rawFrame: String) {
        val selfId = offlineMeshEngine.currentAnonNodeId()
        val msg = terminalAndUiDelegate.stageIncomingGeneFrame(getApplication(), rawFrame, selfId)
        _snackbars.tryEmit(msg)
    }

    fun approveStagedGene(packetId: String) {
        val msg = terminalAndUiDelegate.approveStagedGene(getApplication(), packetId)
        _snackbars.tryEmit(msg)
    }

    fun dismissStagedGene(packetId: String) {
        val msg = terminalAndUiDelegate.dismissStagedGene(getApplication(), packetId)
        _snackbars.tryEmit(msg)
    }

    fun rollbackLastGeneMerge() {
        val msg = terminalAndUiDelegate.rollbackLastGeneMerge(getApplication())
        _snackbars.tryEmit(msg)
    }

    fun recordGeneTrialOutcome(geneId: String, outcome: com.example.engine.GeneOutcome) {
        val msg = terminalAndUiDelegate.recordGeneTrial(getApplication(), geneId, outcome)
        _snackbars.tryEmit(msg)
    }

    private fun currentGeneWinRate(): Float {
        val gs = genes.value
        if (gs.isEmpty()) return 0.67f
        return gs.map { it.fitness }.average().toFloat().coerceIn(0f, 1f)
    }

    fun currentOverseerProposal(): com.example.engine.OverseerTuneProposal =
        com.example.engine.DeviceOverseerAutoTuneEngine.recommend(
            profile = overseerTuneProfile.value,
            availableRamMb = ramTelemetry.value.availableMb.toInt(),
            thermalLevel = _thermalProfile.value.level.name,
            geneWinRate = currentGeneWinRate(),
            airGapped = _airGapState.value.airGap.airGapped,
            currentDensity = uiManifest.value.densityMode,
            currentFontScale = uiManifest.value.fontScale
        )

    fun sampleOverseerTune() {
        val sample = com.example.engine.OverseerDeviceSample(
            availableRamMb = ramTelemetry.value.availableMb.toInt(),
            thermalLevel = _thermalProfile.value.level.name,
            avgTokPerSec = _selfTuning.value.avgTokensPerSec,
            geneWinRate = currentGeneWinRate(),
            meshPeerCount = meshState.value.peers.size,
            airGapped = _airGapState.value.airGap.airGapped
        )
        val next = terminalAndUiDelegate.observeDeviceSample(getApplication(), sample)
        engineManager.setOverseerTuneProfile(next)
        engineManager.setThermalLevel(_thermalProfile.value.level)
        _snackbars.tryEmit(next.lastLearnedNote)
    }

    fun applyOverseerTune() {
        val proposal = currentOverseerProposal()
        val (next, msg) = terminalAndUiDelegate.applyOverseerTune(getApplication(), proposal)
        engineManager.setOverseerTuneProfile(next)
        _snackbars.tryEmit(msg)
    }

    fun revertOverseerTune() {
        val (next, msg) = terminalAndUiDelegate.revertOverseerTune(getApplication())
        engineManager.setOverseerTuneProfile(next)
        _snackbars.tryEmit(msg)
    }

    fun setMirrorMode(enabled: Boolean) {
        _mirrorMode.value = enabled
    }

    fun setRoutingMode(mode: RoutingMode) {
        _routingMode.value = mode
    }

    fun setRepoQuantLevel(level: RepoQuantLevel) {
        _toroidalConfig.value = _toroidalConfig.value.copy(quantLevel = level)
    }

    fun setChopAppleTops(enabled: Boolean) {
        _toroidalConfig.value = _toroidalConfig.value.copy(chopAppleTops = enabled)
    }

    fun setToroidRepostEnabled(enabled: Boolean) {
        _toroidalConfig.value = _toroidalConfig.value.copy(toroidRepostEnabled = enabled)
    }

    fun resetToroidalRing() {
        _toroidalRing.value = ToroidalRingState()
        _snackbars.tryEmit("Reset toroidal context ring to Lap 0")
    }

    suspend fun inspectGgufDeep(model: GgufModelEntity): GgufInspectionResult =
        withContext(Dispatchers.IO) {
            GgufMetadataParser.inspectDeep(File(model.filePath))
        }

    fun toggleHarmonySynth() {
        harmonicAudioEngine.togglePlayback()
        voiceChannelEngine.setAmbientFlag(harmonicAudioEngine.state.value.isPlaying)
    }
    fun selectHarmonyPreset(preset: HarmonyPreset) = harmonicAudioEngine.selectPreset(preset)
    fun setHarmonyVelocityC(vOverC: Float) = harmonicAudioEngine.setVelocityFractionC(vOverC)
    fun setHarmonyVolume(volume: Float) = harmonicAudioEngine.setVolume(volume)
    fun setHarmonyCoupleNcm(enabled: Boolean) = harmonicAudioEngine.setCoupleNcm(enabled)

    fun selectVoiceChannel(channel: VoicePersonaChannel) {
        voiceChannelEngine.selectChannel(channel)
        val preset = channel.ambientPreset
        if (preset != null) {
            harmonicAudioEngine.selectPreset(preset)
            harmonicAudioEngine.start()
            voiceChannelEngine.setAmbientFlag(true)
            _snackbars.tryEmit("${channel.label} channel active (creative persona + 60Hz synth)")
        } else {
            if (harmonicAudioEngine.state.value.preset == HarmonyPreset.ELECTRICITY_60HZ) {
                harmonicAudioEngine.stop()
                voiceChannelEngine.setAmbientFlag(false)
            }
            _snackbars.tryEmit("Switched to ${channel.label}")
        }
    }

    fun toggleVoiceAutoSpeak() {
        val next = !voiceState.value.autoSpeakReplies
        voiceChannelEngine.setAutoSpeak(next)
        _snackbars.tryEmit(if (next) "Spoken TTS replies enabled" else "Spoken TTS replies muted")
    }

    fun toggleChannelAmbientHum() {
        if (harmonicAudioEngine.state.value.isPlaying) {
            harmonicAudioEngine.stop()
            voiceChannelEngine.setAmbientFlag(false)
        } else {
            val targetPreset = voiceState.value.channel.ambientPreset ?: HarmonyPreset.ELECTRICITY_60HZ
            harmonicAudioEngine.selectPreset(targetPreset)
            harmonicAudioEngine.start()
            voiceChannelEngine.setAmbientFlag(true)
        }
    }

    fun toggleVoiceListening() {
        if (voiceState.value.isListening) {
            voiceChannelEngine.stopListening()
        } else {
            voiceChannelEngine.startListening { transcript ->
                sendChatPrompt(transcript)
            }
        }
    }

    fun stopVoicePlayback() {
        voiceChannelEngine.stopSpeaking()
    }

    fun selectVoiceModPreset(preset: VoiceModPreset) = voiceChannelEngine.selectModPreset(preset)
    fun selectSystemVoice(voiceName: String) {
        voiceChannelEngine.selectSystemVoice(voiceName)
        logLiveEvent("System TTS voice → ${voiceName.substringAfterLast('-').substringAfterLast('#').take(18)}")
    }
    fun setVoicePitch(pitch: Float) = voiceChannelEngine.setPitch(pitch)
    fun setVoiceRate(rate: Float) = voiceChannelEngine.setSpeechRate(rate)
    fun setVoiceAutoTuneWithNcm(enabled: Boolean) = voiceChannelEngine.setAutoTuneWithNcm(enabled)
    fun testVoice() = voiceChannelEngine.testVoice()

    fun attachDocumentFromUri(uri: Uri) {
        viewModelScope.launch {
            val res = UniversalIngestEngine.ingestFromUri(
                context = getApplication(),
                uri = uri,
                id = UUID.randomUUID().toString()
            )
            res.onSuccess { doc ->
                _attachedDocument.value = doc
                recordBlackboard("ingest", "${doc.kind.label} ${doc.displayName}: ${doc.headline}", "Q4", 0.82f)
                repository.upsertEngram(
                    ContextChainEngine.buildQuickEngramFromArtifact(
                        title = "Ingest: ${doc.displayName}",
                        summary = "${doc.kind.label} · ${doc.headline} · ${doc.extractedExcerpt.take(200)}",
                        domainKey = EngramDomain.ARCHITECTURE.key
                    )
                )
                _snackbars.tryEmit("Ingested ${doc.displayName} → Blackboard + Engram")
            }.onFailure { err ->
                _snackbars.tryEmit("File ingest failed: ${err.message ?: "Unreadable file"}")
            }
        }
    }

    fun clearAttachedDocument() {
        _attachedDocument.value = null
    }

    fun pickVisualLabImage(uri: Uri) {
        viewModelScope.launch {
            val res = LocalImageHelper.importPickedImageToCache(
                context = getApplication(),
                uri = uri,
                id = "lab_${UUID.randomUUID()}"
            )
            res.onSuccess { summary ->
                val sig = withContext(Dispatchers.IO) {
                    VisualMemoryEngine.computeSignature(summary.localCachePath)
                }
                _labImage.value = summary
                _labSignature.value = sig
                _labMatches.value = if (sig != null) {
                    VisualMemoryEngine.findMatches(sig, _visualSpecimens.value)
                } else emptyList()
                _snackbars.tryEmit("Analyzed ${summary.displayName} (ExG ${sig?.let { String.format("%+.2f", it.excessGreenIndex) } ?: "n/a"})")
            }.onFailure { err ->
                _snackbars.tryEmit("Photo Lab decode failed: ${err.message}")
            }
        }
    }

    fun teachVisualSpecimen(label: String, category: VisualCategory, notes: String) {
        val img = _labImage.value ?: return
        viewModelScope.launch {
            val res = VisualMemoryEngine.saveSpecimen(
                context = getApplication(),
                sourceImagePath = img.localCachePath,
                label = label,
                category = category,
                notes = notes
            )
            res.onSuccess { sp ->
                val updated = VisualMemoryEngine.loadSpecimens(getApplication())
                _visualSpecimens.value = updated
                _labSignature.value?.let { sig ->
                    _labMatches.value = VisualMemoryEngine.findMatches(sig, updated)
                }
                // Also mint an Engram so all GGUFs learn from the taught specimen!
                repository.upsertEngram(
                    EngramEntity(
                        id = UUID.randomUUID().toString(),
                        title = "Visual: ${sp.label}",
                        summary = "${sp.category.label} · ${sp.signature.dominantHex} · ExG ${String.format("%+.2f", sp.signature.excessGreenIndex)} · ${sp.notes.ifBlank { sp.signature.botanicalHint }}",
                        domain = EngramDomain.ARCHITECTURE.key,
                        keywords = (sp.label + "," + sp.category.label + "," + sp.notes)
                            .lowercase().split(Regex("[^a-z0-9]+")).filter { it.length >= 3 }.take(10).joinToString(","),
                        salience = 0.85f,
                        sourceRole = ModelRole.MAIN.key
                    )
                )
                recordBlackboard("vision", "Taught ${sp.label} (${sp.category.label}, ExG ${String.format("%+.2f", sp.signature.excessGreenIndex)})", "Q4", 0.84f)
                _snackbars.tryEmit("Taught '${sp.label}' → Visual Library + Engrams + Blackboard")
            }.onFailure { err ->
                _snackbars.tryEmit("Failed to teach photo: ${err.message}")
            }
        }
    }

    fun deleteVisualSpecimen(id: String) {
        viewModelScope.launch {
            VisualMemoryEngine.deleteSpecimen(getApplication(), id)
            val updated = VisualMemoryEngine.loadSpecimens(getApplication())
            _visualSpecimens.value = updated
            _labSignature.value?.let { sig ->
                _labMatches.value = VisualMemoryEngine.findMatches(sig, updated)
            }
        }
    }

    fun importMmprojFromUri(uri: Uri) {
        viewModelScope.launch {
            val paired = models.value.firstOrNull { it.role == ModelRole.MAIN.key }?.displayName
                ?: models.value.firstOrNull()?.displayName.orEmpty()
            val res = MmprojRegistry.importFromUri(getApplication(), uri, paired)
            res.onSuccess { slot ->
                _mmprojSlot.value = slot
                _snackbars.tryEmit("Imported mmproj ${slot.fileName} (${slot.architecture}, ${slot.quantization})")
            }.onFailure { err ->
                _snackbars.tryEmit("mmproj import failed: ${err.message}")
            }
        }
    }

    fun clearMmprojSlot() {
        viewModelScope.launch {
            MmprojRegistry.clear(getApplication())
            _mmprojSlot.value = null
            _snackbars.tryEmit("Cleared mmproj vision slot")
        }
    }

    fun selectTuningProfile(profile: TankTuningProfile) {
        _selfTuning.value = _selfTuning.value.copy(
            profile = profile,
            lastActionNote = "Selected ${profile.label}: ${profile.subtitle}"
        )
        _toroidalConfig.value = SelfTuningEngine.sliceConfigFor(profile, _toroidalConfig.value)
    }

    fun setSelfTuningAuto(enabled: Boolean) {
        _selfTuning.value = _selfTuning.value.copy(
            autoTuneEnabled = enabled,
            lastActionNote = if (enabled) "Recursive Auto-Tune active" else "Manual tank profile lock"
        )
    }

    fun applySelfTuningToModels() {
        viewModelScope.launch {
            engineManager.refreshRamTelemetry()
            val freeMb = ramTelemetry.value.availableMb
            val profile = _selfTuning.value.profile
            val installed = repository.getAllModelsSnapshot()
            installed.forEach { m ->
                val tuned = SelfTuningEngine.applyProfileToModel(m, profile, freeMb)
                repository.saveModel(tuned, exclusiveRole = false)
            }
            _toroidalConfig.value = SelfTuningEngine.sliceConfigFor(profile, _toroidalConfig.value)
            _selfTuning.value = _selfTuning.value.copy(
                tuningCycles = _selfTuning.value.tuningCycles + 1,
                lastActionNote = "Applied ${profile.label} to ${installed.size} GGUF(s) (${freeMb} MB RAM free)"
            )
            _snackbars.tryEmit("Tank tuned ${installed.size} GGUF(s) → ${profile.label}")
        }
    }

    fun attachImageFromUri(uri: Uri) {
        viewModelScope.launch {
            val res = LocalImageHelper.importPickedImageToCache(
                context = getApplication(),
                uri = uri,
                id = UUID.randomUUID().toString()
            )
            res.onSuccess { summary ->
                _attachedImage.value = summary
                _snackbars.tryEmit("Attached ${summary.displayName} (${summary.widthPx}×${summary.heightPx})")
                emitVesselEvent("harness", "Photo ready: ${summary.displayName} (${summary.widthPx} by ${summary.heightPx}).")
            }.onFailure { err ->
                _snackbars.tryEmit("Image attach failed: ${err.message ?: "Unreadable photo"}")
            }
        }
    }

    fun clearAttachedImage() {
        _attachedImage.value = null
    }

    fun importImageToForgeWorkspace(uri: Uri) {
        val projectId = _selectedProjectId.value ?: return
        viewModelScope.launch {
            val res = LocalImageHelper.importPickedImageToWorkspace(
                context = getApplication(),
                uri = uri,
                workspaceDir = workspaceManager.projectDir(projectId)
            )
            res.onSuccess { (relPath, bytes) ->
                repository.touchProject(projectId)
                _workspaceFiles.value = workspaceManager.listFiles(projectId)
                _snackbars.tryEmit("Added $relPath (${bytes / 1024} KB) to workspace")
            }.onFailure { err ->
                _snackbars.tryEmit("Failed to add image: ${err.message ?: "Unknown error"}")
            }
        }
    }

    fun setAutoContextEnabled(enabled: Boolean) {
        _autoContextEnabled.value = enabled
        _snackbars.tryEmit(
            if (enabled) "Evolving contextual engrams enabled" else "Auto engram recall paused"
        )
    }

    fun setNcmAdaptiveModulation(enabled: Boolean) {
        viewModelScope.launch {
            ncmStore.save(ncmState.value.copy(adaptiveModulation = enabled))
        }
    }

    fun setNcmCouplingGain(gain: Float) {
        viewModelScope.launch {
            ncmStore.save(ncmState.value.copy(couplingGain = gain.coerceIn(0.1f, 1.5f)))
        }
    }

    fun setNcmRecursiveDepth(depth: Int) {
        viewModelScope.launch {
            ncmStore.save(ncmState.value.copy(recursiveDepth = depth.coerceIn(1, 3)))
        }
    }

    fun harmonizeNcmState() {
        viewModelScope.launch {
            val harmonized = NcmCouplingEngine.harmonize(ncmState.value)
            ncmStore.save(harmonized)
            _snackbars.tryEmit("NCM oscillators harmonized (R=${"%.2f".format(harmonized.resonance)})")
        }
    }

    fun createManualEngram(title: String, summary: String, domain: EngramDomain, pinned: Boolean) {
        viewModelScope.launch {
            val entity = EngramEntity(
                id = UUID.randomUUID().toString(),
                title = title.trim().ifBlank { domain.label },
                summary = summary.trim(),
                domain = domain.key,
                keywords = EngramEngine.extractTokens("$title $summary").take(14).joinToString(", "),
                salience = if (pinned) 1.0f else 0.78f,
                evolutionCount = 1,
                sourceRole = ModelRole.MAIN.key,
                isPinned = pinned
            )
            repository.upsertEngram(entity)
            _snackbars.tryEmit("Seeded engram: ${entity.title}")
        }
    }

    fun evolveEngramManually(engram: EngramEntity, newSummary: String) {
        val cleaned = newSummary.trim()
        if (cleaned.isEmpty()) return
        viewModelScope.launch {
            val prev = "v${engram.evolutionCount}: ${engram.summary}"
            val history = (engram.stateHistory.lines().filter { it.isNotBlank() } + prev)
                .takeLast(8)
                .joinToString("\n")
            val mergedKeywords = (engram.keywords.split(',').map { it.trim() } + EngramEngine.extractTokens(cleaned))
                .filter { it.isNotBlank() }
                .distinct()
                .take(14)
                .joinToString(", ")
            val updated = engram.copy(
                summary = cleaned,
                keywords = mergedKeywords,
                salience = (engram.salience + 0.12f).coerceAtMost(1.0f),
                evolutionCount = engram.evolutionCount + 1,
                stateHistory = history,
                lastActivatedAt = System.currentTimeMillis(),
                updatedAt = System.currentTimeMillis()
            )
            repository.upsertEngram(updated)
            _snackbars.tryEmit("Evolved '${updated.title}' → v${updated.evolutionCount}")
        }
    }

    fun toggleEngramPin(engram: EngramEntity) {
        viewModelScope.launch {
            val nextPinned = !engram.isPinned
            repository.upsertEngram(
                engram.copy(
                    isPinned = nextPinned,
                    salience = if (nextPinned) 1.0f else engram.salience
                )
            )
        }
    }

    fun deleteEngram(engram: EngramEntity) {
        viewModelScope.launch {
            repository.deleteEngram(engram.id)
            _snackbars.tryEmit("Removed engram '${engram.title}'")
        }
    }

    fun clearUnpinnedEngrams() {
        viewModelScope.launch {
            repository.clearUnpinnedEngrams()
            _snackbars.tryEmit("Pruned unpinned engrams")
        }
    }

    fun consolidateEngramsWithGguf() {
        if (_isConsolidatingEngrams.value) return
        val installed = models.value
        val distiller = GgufTaskRouter.findModelForRole(ModelRole.REASONING, installed)
            ?: GgufTaskRouter.findModelForRole(ModelRole.MAIN, installed)
            ?: installed.firstOrNull()
        if (distiller == null) {
            _snackbars.tryEmit("Load a Reasoning or Main GGUF to distill memory offline")
            return
        }

        val recentChat = chatMessages.value.takeLast(6).joinToString("\n") { m ->
            "${if (m.isUser) "User" else m.modelName}: ${m.content.take(260)}"
        }
        val activeProj = projects.value.firstOrNull { it.id == _selectedProjectId.value }
        val contextSource = buildString {
            if (activeProj != null) appendLine("Active App Project: ${activeProj.name} (${activeProj.targetType})")
            if (recentChat.isNotBlank()) appendLine(recentChat)
        }.ifBlank { "User is configuring an offline multi-GGUF coding and reasoning workstation." }

        viewModelScope.launch {
            _isConsolidatingEngrams.value = true
            try {
                val prompt = EngramEngine.buildConsolidationPrompt(contextSource, engrams.value)
                val out = StringBuilder()
                engineManager.streamCompletion(
                    model = distiller,
                    turns = listOf(PromptTurn(true, prompt)),
                    systemPromptOverride = "You distill concise contextual memory engrams. Follow the exact 3-line format."
                ).collect { ev ->
                    if (ev.delta.isNotEmpty()) out.append(ev.delta)
                }
                val parsed = EngramEngine.parseConsolidatedEngram(out.toString(), ModelRole.fromKey(distiller.role))
                if (parsed != null) {
                    repository.upsertEngram(parsed)
                    _snackbars.tryEmit("Distilled engram: ${parsed.title}")
                } else {
                    _snackbars.tryEmit("No new engram distilled from output")
                }
            } catch (t: Throwable) {
                _snackbars.tryEmit("Consolidation failed: ${t.message ?: "Error"}")
            } finally {
                _isConsolidatingEngrams.value = false
            }
        }
    }

    // -------------------------------------------------------------------------
    // GGUF VAULT: Import, Download, Inspect, Assign Roles, Load/Unload
    // -------------------------------------------------------------------------

    fun importLocalGguf(uri: Uri, preferredRole: ModelRole? = null) {
        val job = viewModelScope.launch {
            val result = downloadManager.importFromUri(uri)
            result.onSuccess { file ->
                registerDownloadedOrImportedFile(
                    file = file,
                    displayNameOverride = null,
                    preferredRole = preferredRole
                )
            }.onFailure { err ->
                _snackbars.tryEmit("Import failed: ${err.message ?: "Unknown error"}")
            }
        }
        downloadManager.registerJob("import_${System.currentTimeMillis()}", job)
    }

    /**
     * Zero-permission Universal File Mesh importer: accepts ANY file list via SAF OpenMultipleDocuments.
     * - Standalone `.gguf` LLMs route into the Vault + Universal Auto-Tuner
     * - `mmproj-*.gguf` vision projectors route into the MMPROJ Vision Slot
     * - Everything else (split shards, .safetensors, .onnx, .pte, .nxgene, docs, archives, binaries)
     *   is staged beside local files in `filesDir/universal_file_mesh/` (never overwriting).
     */
    fun importAnyMeshUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            var routedGgufs = 0
            var routedMmproj = 0
            var stagedGenes = 0
            val stagingDir = com.example.engine.UniversalFileMeshEngine.stagingDir(ctx)
            val newEntries = mutableListOf<com.example.engine.StagedMeshFile>()

            for (uri in uris) {
                val displayName = withContext(Dispatchers.IO) {
                    runCatching {
                        ctx.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                            val idx = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                            if (c.moveToFirst() && idx >= 0) c.getString(idx) else null
                        }
                    }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/') ?: "mesh_file.bin"
                }

                val kind = com.example.engine.UniversalFileMeshEngine.classifyFile(displayName)
                when (kind) {
                    com.example.engine.MeshFileKind.GGUF_LLM -> {
                        importLocalGguf(uri, null)
                        routedGgufs++
                    }
                    com.example.engine.MeshFileKind.GGUF_MMPROJ -> {
                        importMmprojFromUri(uri)
                        routedMmproj++
                    }
                    else -> {
                        val entry = withContext(Dispatchers.IO) {
                            runCatching {
                                val dest = com.example.engine.UniversalFileMeshEngine.uniqueDestFile(stagingDir, displayName)
                                val input = ctx.contentResolver.openInputStream(uri) ?: error("Could not open stream")
                                input.use { src ->
                                    dest.outputStream().use { out -> src.copyTo(out) }
                                }
                                if (dest.length() == 0L) {
                                    dest.delete()
                                    error("Empty file")
                                }
                                val hash = com.example.engine.UniversalFileMeshEngine.sha256Short(dest)
                                com.example.engine.StagedMeshFile(
                                    fileName = dest.name,
                                    localPath = dest.absolutePath,
                                    sizeBytes = dest.length(),
                                    sha256Short = hash,
                                    kind = kind,
                                    summary = com.example.engine.UniversalFileMeshEngine.buildSummary(dest, kind)
                                )
                            }.getOrNull()
                        }
                        if (entry != null) {
                            newEntries.add(entry)
                            if (entry.kind == com.example.engine.MeshFileKind.NEXUS_GENE) {
                                val raw = withContext(Dispatchers.IO) {
                                    runCatching { File(entry.localPath).readText() }.getOrDefault("")
                                }
                                raw.lineSequence()
                                    .map { it.trim() }
                                    .filter { it.startsWith(com.example.engine.NexusGeneEngine.SIGNED_PREFIX) }
                                    .forEach { frame ->
                                        stageGeneFrame(frame)
                                        stagedGenes++
                                    }
                            }
                        }
                    }
                }
            }

            if (newEntries.isNotEmpty()) {
                val merged = (newEntries + fileMeshAndPortalDelegate.state.value.files).take(120)
                val note = buildString {
                    append("Staged ${newEntries.size} mesh file(s)")
                    if (stagedGenes > 0) append(" · $stagedGenes dormant NXGENE1 frame(s)")
                    if (routedGgufs > 0) append(" · $routedGgufs GGUF queued")
                    if (routedMmproj > 0) append(" · $routedMmproj mmproj queued")
                }
                val next = fileMeshAndPortalDelegate.state.value.copy(files = merged, lastAction = note)
                withContext(Dispatchers.IO) {
                    fileMeshAndPortalDelegate.updateState(ctx, next)
                }
                vaultAndBenchmarkDelegate.refreshShardSets(merged)
                _snackbars.tryEmit(note)
            } else if (routedGgufs > 0 || routedMmproj > 0) {
                _snackbars.tryEmit("Routing $routedGgufs GGUF LLM(s) & $routedMmproj mmproj projector(s) to Vault")
            } else {
                _snackbars.tryEmit("No files could be imported from selection")
            }
        }
    }

    /** Re-runs UniversalGgufAutoTuner across every installed Vault model using live RAM & thermals. */
    fun autoTuneAllModels() {
        val current = models.value
        if (current.isEmpty()) {
            _snackbars.tryEmit("Import a .gguf model first to auto-tune")
            return
        }
        viewModelScope.launch {
            engineManager.refreshRamTelemetry()
            val ram = ramTelemetry.value
            val thermal = _thermalProfile.value.level
            val overseer = terminalAndUiDelegate.overseerTune.value
            var tunedCount = 0
            for (model in current) {
                val plan = withContext(Dispatchers.IO) {
                    com.example.engine.UniversalGgufAutoTuner.planForFile(
                        file = File(model.filePath),
                        ram = ram,
                        thermalLevel = thermal,
                        overseerTune = overseer,
                        roleHint = model.role,
                        allowExtendedResponses = _allowExtendedResponses.value,
                        rawUncappedStreaming = engineManager.rawUncappedStreaming
                    )
                }
                val updated = com.example.engine.UniversalGgufAutoTuner.applyPlanToEntity(model, plan)
                repository.saveModel(updated, exclusiveRole = false)
                tunedCount++
            }
            _snackbars.tryEmit("Auto-tuned $tunedCount model(s) for ${ram.availableMb} MB free RAM (${thermal.name})")
        }
    }

    fun feedStagedMeshFileToChat(entry: com.example.engine.StagedMeshFile) {
        viewModelScope.launch {
            val snippet = withContext(Dispatchers.IO) {
                com.example.engine.UniversalFileMeshEngine.readSnippet(entry, maxChars = 2400)
            }
            sendChatPrompt(
                "Analyze this staged mesh file (${entry.fileName}, ${entry.kind.label}, sha:${entry.sha256Short}):\n\n$snippet"
            )
        }
    }

    fun removeStagedMeshFile(entry: com.example.engine.StagedMeshFile) {
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            if (entry.localPath.isNotBlank()) {
                withContext(Dispatchers.IO) { runCatching { File(entry.localPath).delete() } }
            }
            val nextFiles = fileMeshAndPortalDelegate.state.value.files.filterNot { it.id == entry.id }
            val next = fileMeshAndPortalDelegate.state.value.copy(
                files = nextFiles,
                lastAction = "Removed ${entry.fileName} from file mesh."
            )
            withContext(Dispatchers.IO) { fileMeshAndPortalDelegate.updateState(ctx, next) }
            vaultAndBenchmarkDelegate.refreshShardSets(nextFiles)
            _snackbars.tryEmit("Removed ${entry.fileName}")
        }
    }

    fun toggleFileMeshAutoSync7s(enabled: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            fileMeshAndPortalDelegate.toggleAutoSync7s(getApplication(), enabled)
        }
        _snackbars.tryEmit(if (enabled) "File Mesh 7s auto-sync ON" else "File Mesh 7s auto-sync paused")
    }

    fun syncFileMeshNow() {
        val count = fileMeshAndPortalDelegate.syncNow(
            context = getApplication(),
            selfAnonId = offlineMeshEngine.currentAnonNodeId(),
            sendFrame = { frame -> offlineMeshEngine.sendFileMeshFrame(frame) }
        )
        _snackbars.tryEmit("Synced $count file manifest(s) over LAN :47470")
    }

    fun pullRemoteMeshFile(entry: com.example.engine.StagedMeshFile) {
        viewModelScope.launch {
            val res = fileMeshAndPortalDelegate.pullRemoteFile(getApplication(), entry)
            res.onSuccess { pulled ->
                vaultAndBenchmarkDelegate.refreshShardSets(fileMeshAndPortalDelegate.state.value.files)
                _snackbars.tryEmit("Pulled ${pulled.fileName} over Wi-Fi")
            }.onFailure { err ->
                _snackbars.tryEmit("Pull failed: ${err.message ?: "peer unreachable"}")
            }
        }
    }

    fun mergeShardSet(status: com.example.engine.ShardSetStatus) {
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            val outputDir = File(ctx.filesDir, "models").apply { mkdirs() }
            val result = withContext(Dispatchers.IO) {
                vaultAndBenchmarkDelegate.mergeShardSet(status, outputDir)
            }
            if (result.success && result.mergedFile != null) {
                registerDownloadedOrImportedFile(result.mergedFile, null, null)
            }
            _snackbars.tryEmit(result.message)
        }
    }

    fun runModelBenchmark(modelOverride: GgufModelEntity? = null) {
        val target = modelOverride ?: models.value.firstOrNull()
        if (target == null) {
            _snackbars.tryEmit("Import a .gguf model first to benchmark")
            return
        }
        if (vaultAndBenchmarkDelegate.benchmarkState.value.isBenchmarking) return
        viewModelScope.launch {
            vaultAndBenchmarkDelegate.setBenchmarking(true, target.displayName)
            var lastTps = 0f
            var lastLatency = 0L
            try {
                engineManager.streamCompletion(
                    model = target,
                    turns = listOf(PromptTurn(true, "Reply in one short sentence confirming local speed benchmark.")),
                    systemPromptOverride = "Be concise.",
                    maxTokensOverride = 48
                ).collect { ev ->
                    if (ev.tokensPerSec > 0f) lastTps = ev.tokensPerSec
                    if (ev.latencyMs > 0L) lastLatency = ev.latencyMs
                }
                val entry = ModelBenchmarkEntry(
                    modelId = target.id,
                    modelName = target.displayName,
                    tokensPerSec = lastTps,
                    latencyMs = lastLatency,
                    contextTokens = target.contextLength,
                    threads = target.threads,
                    rungLabel = lastLoadedRungLabel.value ?: "Primary",
                    freeRamMb = ramTelemetry.value.availableMb
                )
                vaultAndBenchmarkDelegate.recordBenchmark(getApplication(), entry)
                if (lastTps > 0f) {
                    _selfTuning.value = com.example.engine.SelfTuningEngine.recordMeasurement(
                        current = _selfTuning.value,
                        tokensPerSec = lastTps,
                        availableRamMb = ramTelemetry.value.availableMb
                    )
                }
                _snackbars.tryEmit("Benchmark: ${target.displayName} @ ${String.format(java.util.Locale.US, "%.1f", lastTps)} tok/s")
            } catch (t: Throwable) {
                vaultAndBenchmarkDelegate.setBenchmarking(false, null)
                _snackbars.tryEmit("Benchmark failed: ${t.message ?: "Error"}")
            }
        }
    }

    fun toggleOverseerAutoSample(enabled: Boolean) {
        val next = terminalAndUiDelegate.setOverseerAutoSample(getApplication(), enabled)
        engineManager.setOverseerTuneProfile(next)
        _snackbars.tryEmit(next.lastLearnedNote)
    }

    fun setOverseerAutoSampleInterval(seconds: Int) {
        val next = terminalAndUiDelegate.setOverseerSampleInterval(getApplication(), seconds)
        engineManager.setOverseerTuneProfile(next)
    }

    fun refreshWifiApkShareUrl() {
        fileMeshAndPortalDelegate.refreshWifiShareUrl()
    }

    fun downloadCatalogModel(item: CatalogGgufModel) {
        if (transfers.value.containsKey(item.id)) {
            _snackbars.tryEmit("${item.name} is already downloading")
            return
        }
        val job = viewModelScope.launch {
            val result = downloadManager.downloadGguf(
                transferId = item.id,
                url = item.downloadUrl,
                targetFileName = item.fileName
            )
            result.onSuccess { file ->
                registerDownloadedOrImportedFile(
                    file = file,
                    displayNameOverride = item.name,
                    preferredRole = item.recommendedRole
                )
            }.onFailure { err ->
                if (err !is CancellationException) {
                    _snackbars.tryEmit("Download failed: ${err.message ?: "Network error"}")
                }
            }
        }
        downloadManager.registerJob(item.id, job)
    }

    fun downloadFromCustomUrl(url: String, customName: String, role: ModelRole) {
        val trimmedUrl = url.trim()
        if (!trimmedUrl.startsWith("http://") && !trimmedUrl.startsWith("https://")) {
            _snackbars.tryEmit("Enter a valid https:// direct .gguf URL")
            return
        }
        val rawFileName = trimmedUrl.substringAfterLast('/').substringBefore('?').ifBlank { "custom_model.gguf" }
        val transferId = "url_${System.currentTimeMillis()}"
        val job = viewModelScope.launch {
            val result = downloadManager.downloadGguf(transferId, trimmedUrl, rawFileName)
            result.onSuccess { file ->
                registerDownloadedOrImportedFile(
                    file = file,
                    displayNameOverride = customName.takeIf { it.isNotBlank() },
                    preferredRole = role
                )
            }.onFailure { err ->
                if (err !is CancellationException) {
                    _snackbars.tryEmit("Download error: ${err.message ?: "Failed"}")
                }
            }
        }
        downloadManager.registerJob(transferId, job)
    }

    fun cancelTransfer(id: String) {
        downloadManager.cancelTransfer(id)
        _snackbars.tryEmit("Transfer cancelled")
    }

    private suspend fun registerDownloadedOrImportedFile(
        file: File,
        displayNameOverride: String?,
        preferredRole: ModelRole?
    ) {
        val inspection = withContext(Dispatchers.IO) { GgufMetadataParser.inspect(file) }
        if (!inspection.isValidGguf) {
            withContext(Dispatchers.IO) { file.delete() }
            _snackbars.tryEmit("Rejected file: ${inspection.errorMessage ?: "Not a valid GGUF binary"}")
            return
        }

        val currentModels = models.value
        val resolvedRole = preferredRole ?: inferSmartRole(file.name, currentModels)
        val slotAlreadyTaken = resolvedRole != ModelRole.CUSTOM &&
            currentModels.any { it.role == resolvedRole.key }

        val cleanName = displayNameOverride
            ?: inspection.modelName?.takeIf { it.isNotBlank() }
            ?: file.name.removeSuffix(".gguf").replace('-', ' ').replace('_', ' ')

        val ram = ramTelemetry.value
        val sizeMb = (file.length() / (1024L * 1024L)).coerceAtLeast(1L)
        val isFreeBeing = file.name.contains("free-being", ignoreCase = true)
        val recommendedProfile = com.example.engine.DeviceAutoTuner.recommendProfileForSize(
            modelSizeMb = sizeMb,
            availableRamMb = ram.availableMb,
            isFreeBeing = isFreeBeing
        )
        val plan = com.example.engine.UniversalGgufAutoTuner.plan(
            fileName = file.name,
            modelSizeMb = sizeMb,
            inspection = inspection,
            totalRamMb = ram.totalMb,
            availableRamMb = ram.availableMb,
            cpuCores = Runtime.getRuntime().availableProcessors().coerceAtLeast(2),
            thermalLevel = _thermalProfile.value.level,
            overseerTune = terminalAndUiDelegate.overseerTune.value,
            roleHint = resolvedRole.key,
            allowExtendedResponses = _allowExtendedResponses.value,
            rawUncappedStreaming = engineManager.rawUncappedStreaming
        )

        val entity = GgufModelEntity(
            id = UUID.randomUUID().toString(),
            displayName = cleanName,
            fileName = file.name,
            filePath = file.absolutePath,
            fileSizeBytes = file.length(),
            role = resolvedRole.key,
            customRoleTag = if (resolvedRole == ModelRole.CUSTOM) {
                cleanName.lowercase().replace(Regex("[^a-z0-9]"), "").take(12).ifBlank { "model" }
            } else {
                ""
            },
            architecture = inspection.architecture,
            quantization = inspection.quantization,
            ggufVersion = inspection.version,
            tensorCount = inspection.tensorCount,
            contextLength = plan.recommendedContextTokens,
            maxTokens = if (plan.recommendedMaxTokens == com.example.engine.OptInPipelineEngine.RAW_UNCAPPED_OUTPUT_SENTINEL) {
                recommendedProfile.targetMaxTokens
            } else {
                plan.recommendedMaxTokens
            },
            threads = plan.recommendedThreads,
            temperature = if (isFreeBeing) recommendedProfile.targetTemperature else plan.recommendedTemperature,
            topP = plan.recommendedTopP,
            repeatPenalty = plan.recommendedRepeatPenalty,
            systemPrompt = when {
                isFreeBeing -> com.example.engine.FreeBeingOverseerEngine.MOST_FREE_MATHS_SYSTEM_PROMPT
                resolvedRole == ModelRole.CODER -> recommendedProfile.systemPrompt
                else -> com.example.engine.DeviceAutoTuner.FREER_COMPANION_SYSTEM_PROMPT
            }
        )

        repository.saveModel(entity, exclusiveRole = !slotAlreadyTaken)
        engineManager.refreshRamTelemetry()
        _snackbars.tryEmit("Auto-tuned ${entity.displayName} (${plan.rationale}) → ${resolvedRole.label}")
    }

    private fun inferSmartRole(fileName: String, existing: List<GgufModelEntity>): ModelRole {
        val lower = fileName.lowercase()
        return when {
            lower.contains("coder") || lower.contains("code") -> ModelRole.CODER
            lower.contains("r1") || lower.contains("reason") || lower.contains("think") || lower.contains("qwq") -> ModelRole.REASONING
            existing.none { it.role == ModelRole.MAIN.key } -> ModelRole.MAIN
            existing.none { it.role == ModelRole.CODER.key } -> ModelRole.CODER
            existing.none { it.role == ModelRole.REASONING.key } -> ModelRole.REASONING
            else -> ModelRole.CUSTOM
        }
    }

    fun assignModelRole(model: GgufModelEntity, role: ModelRole, customTag: String = "") {
        viewModelScope.launch {
            repository.assignRole(model, role, customTag)
            _snackbars.tryEmit("${model.displayName} assigned to ${role.label}")
        }
    }

    fun updateModelConfig(updated: GgufModelEntity) {
        viewModelScope.launch {
            repository.saveModel(updated, exclusiveRole = false)
            _snackbars.tryEmit("Saved config for ${updated.displayName}")
        }
    }

    fun preloadModel(model: GgufModelEntity) {
        viewModelScope.launch {
            val res = engineManager.ensureModelLoaded(model)
            res.onSuccess { ms ->
                repository.markModelUsed(model.id)
                _snackbars.tryEmit("Loaded ${model.displayName} into RAM (${ms}ms)")
                emitVesselEvent("harness", "${model.displayName} loaded and ready in ${ms} milliseconds.")
            }.onFailure { err ->
                _snackbars.tryEmit(err.message ?: "Failed to load GGUF")
            }
        }
    }

    fun unloadEngine() {
        viewModelScope.launch {
            engineManager.unloadModel()
            _snackbars.tryEmit("Unloaded GGUF from RAM")
        }
    }

    fun deleteModel(model: GgufModelEntity) {
        viewModelScope.launch {
            val statusNow = engineStatus.value
            if ((statusNow is EngineStatus.Ready && statusNow.modelId == model.id) ||
                (statusNow is EngineStatus.Generating && statusNow.modelId == model.id)
            ) {
                engineManager.unloadModel()
            }
            withContext(Dispatchers.IO) {
                File(model.filePath).delete()
            }
            repository.deleteModel(model.id)
            engineManager.refreshRamTelemetry()
            _snackbars.tryEmit("Removed ${model.displayName}")
        }
    }

    // -------------------------------------------------------------------------
    // MULTI-MODEL ROUTER CHAT
    // -------------------------------------------------------------------------

    fun sendMirrorPrompt(rawInput: String) {
        val text = rawInput.trim()
        if (text.isEmpty() || _streamingChat.value.isActive) return
        val installed = models.value
        val model = GgufTaskRouter.findModelForRole(ModelRole.MAIN, installed)
            ?: GgufTaskRouter.findModelForRole(ModelRole.REASONING, installed)
            ?: installed.firstOrNull()
        if (model == null) {
            _snackbars.tryEmit("Load a local .gguf model in the Vault first")
            return
        }

        activeGenerationJob?.cancel()
        activeGenerationJob = viewModelScope.launch {
            repository.saveMessage(
                ChatMessageEntity(
                    id = UUID.randomUUID().toString(),
                    sessionId = defaultSessionId,
                    isUser = true,
                    content = text,
                    roleUsed = model.role,
                    routeNote = "Mirror Companion"
                )
            )
            val historyTurns = chatMessages.value.takeLast(8).map {
                PromptTurn(isUser = it.isUser, text = it.content)
            } + PromptTurn(isUser = true, text = text)

            val mirrorSystemPrompt = if (_freeBeingState.value.linkToMirrorMode) {
                val eco = _freeBeingState.value.latestEcosystemSummary
                buildString {
                    appendLine(NcmCouplingEngine.CANDID_MIRROR_SYSTEM_PROMPT)
                    appendLine()
                    append(com.example.engine.FreeBeingOverseerEngine.buildMirrorOverseerContext(_freeBeingState.value, eco))
                }
            } else {
                NcmCouplingEngine.CANDID_MIRROR_SYSTEM_PROMPT
            }

            runSingleModelChatTurn(
                model = model,
                turns = historyTurns,
                routeNote = if (_freeBeingState.value.linkToMirrorMode) {
                    "Mirror + Overseer · Cycle #${ncmState.value.cycleCount + 1}"
                } else {
                    "Mirror Presence · Cycle #${ncmState.value.cycleCount + 1}"
                },
                systemPromptOverride = mirrorSystemPrompt
            )
        }
    }

    fun sendChatPrompt(rawInput: String) {
        val attached = _attachedImage.value
        val attachedDoc = _attachedDocument.value
        val baseText = rawInput.trim()

        // Instant deterministic offline Math Engine routing (@math or pure math expression)
        if (attached == null && attachedDoc == null && OfflineMathEngine.looksLikeMathQuery(baseText)) {
            val mathRes = OfflineMathEngine.evaluate(baseText)
            viewModelScope.launch {
                repository.saveMessage(
                    ChatMessageEntity(
                        id = UUID.randomUUID().toString(),
                        sessionId = defaultSessionId,
                        isUser = true,
                        content = baseText,
                        roleUsed = ModelRole.REASONING.key,
                        routeNote = "Offline Math Engine"
                    )
                )
                val replyText = buildString {
                    appendLine("**${mathRes.category}**")
                    appendLine("`${mathRes.output}`")
                    if (mathRes.details.isNotBlank()) append(mathRes.details)
                }
                repository.saveMessage(
                    ChatMessageEntity(
                        id = UUID.randomUUID().toString(),
                        sessionId = defaultSessionId,
                        isUser = false,
                        content = replyText,
                        roleUsed = ModelRole.REASONING.key,
                        modelName = "Math Engine",
                        routeNote = "Deterministic · 0 ms LLM latency"
                    )
                )
                if (!mathRes.isError) {
                    recordBlackboard("math", "$baseText => ${mathRes.output}", "Q2", 0.80f)
                }
                if (voiceState.value.autoSpeakReplies && !mathRes.isError) {
                    voiceChannelEngine.speak(mathRes.output)
                }
            }
            return
        }

        val text = buildString {
            if (attached != null) {
                val enc = VisionBackendRegistry.activeAdapter.encode(
                    image = attached,
                    signature = null,
                    mmprojSlot = _mmprojSlot.value
                )
                val block = when (enc) {
                    is com.example.engine.VisionEncodingResult.TelemetryText -> enc.promptBlock
                    is com.example.engine.VisionEncodingResult.NativeEmbedding -> enc.promptHint
                }
                appendLine(block)
                recordBlackboard("vision", "Attached ${attached.displayName} ${attached.dominantHex} ${attached.widthPx}x${attached.heightPx}", "Q2", 0.72f)
            }
            if (attachedDoc != null) {
                appendLine(attachedDoc.toPromptContext())
            }
            append(baseText)
        }.trim()
        if (text.isEmpty() || _streamingChat.value.isActive) return
        _attachedImage.value = null
        _attachedDocument.value = null

        val installed = models.value
        val decision = GgufTaskRouter.resolve(text, _routingMode.value, installed)

        if (decision.primaryModel == null) {
            _snackbars.tryEmit("Import or download a .gguf model in the GGUF Vault first")
            return
        }

        activeGenerationJob?.cancel()
        activeGenerationJob = viewModelScope.launch {
            val userMsg = ChatMessageEntity(
                id = UUID.randomUUID().toString(),
                sessionId = defaultSessionId,
                isUser = true,
                content = text,
                roleUsed = decision.targetRole.key,
                routeNote = decision.reasonNote
            )
            repository.saveMessage(userMsg)

            val historyTurns = chatMessages.value.takeLast(6).map {
                PromptTurn(isUser = it.isUser, text = it.content)
            } + PromptTurn(isUser = true, text = decision.cleanedPrompt)

            if (decision.isNcmRecursive) {
                runNcmRecursiveChatLoop(
                    cleanedPrompt = decision.cleanedPrompt,
                    historyTurns = historyTurns,
                    explorerModel = decision.primaryModel,
                    auditorModel = decision.secondaryCoderModel ?: decision.primaryModel
                )
            } else if (decision.isPipeline && decision.secondaryCoderModel != null) {
                runReasonThenCodeChatPipeline(
                    cleanedPrompt = decision.cleanedPrompt,
                    reasonModel = decision.primaryModel,
                    coderModel = decision.secondaryCoderModel
                )
            } else {
                runSingleModelChatTurn(
                    model = decision.primaryModel,
                    turns = historyTurns,
                    routeNote = decision.reasonNote
                )
            }
        }
    }

    private suspend fun runNcmRecursiveChatLoop(
        cleanedPrompt: String,
        historyTurns: List<PromptTurn>,
        explorerModel: GgufModelEntity,
        auditorModel: GgufModelEntity
    ) {
        val depth = ncmState.value.recursiveDepth.coerceIn(1, 3)
        val pass1 = runSingleModelChatTurn(
            model = explorerModel,
            turns = historyTurns,
            routeNote = "NCM Pass 1/$depth · Coupled Exploration (R=${"%.2f".format(ncmState.value.resonance)})"
        )
        if (depth >= 2) {
            val auditPrompt = NcmCouplingEngine.buildSelfAuditPrompt(cleanedPrompt, pass1, ncmState.value)
            val pass2 = runSingleModelChatTurn(
                model = auditorModel,
                turns = listOf(PromptTurn(true, auditPrompt)),
                routeNote = "NCM Pass 2/$depth · Recursive Self-Audit (R=${"%.2f".format(ncmState.value.resonance)})",
                isCritiquePass = true
            )
            if (depth >= 3) {
                val convergePrompt = """
                    Synthesize the clearest, highest-integrity final response from Pass 1 and Pass 2.
                    User prompt: $cleanedPrompt
                    Pass 2 Audit: ${pass2.take(2000)}
                """.trimIndent()
                runSingleModelChatTurn(
                    model = explorerModel,
                    turns = listOf(PromptTurn(true, convergePrompt)),
                    routeNote = "NCM Pass 3/3 · Manifold Convergence (R=${"%.2f".format(ncmState.value.resonance)})",
                    isCritiquePass = true
                )
            }
        }
    }

    private suspend fun runSingleModelChatTurn(
        model: GgufModelEntity,
        turns: List<PromptTurn>,
        routeNote: String,
        systemPromptOverride: String? = null,
        isCritiquePass: Boolean = false
    ): String {
        val buffer = StringBuilder()
        var finalTps = 0f
        var finalLatency = 0L
        var errorMsg: String? = null

        val latestUserText = turns.lastOrNull { it.isUser }?.text.orEmpty()
        val activeProject = projects.value.firstOrNull { it.id == _selectedProjectId.value }
        val activeFolderLabel = _grantedFolder.value.takeIf { it.treeUri.isNotBlank() }?.let {
            "${it.folderLabel} (${it.files.size} files)"
        }
        val freedomNow = currentFreedomState(isGenerating = true)
        val preEval = com.example.engine.RecursiveTurnPipeline.evaluatePreMessage(
            userText = latestUserText,
            spine = _contextSpine.value,
            nexusHash = _nexusState.value.fingerprintHash,
            folderSummary = activeFolderLabel,
            meshSummary = "${meshState.value.peers.size} peer(s) · ${meshState.value.activeTransportsSummary(acousticModem.value.isListening)}",
            hardwareTelemetrySummary = hardwareTelemetry.value.meshSummary(),
            maxDepth = freedomNow.domains.buildDepthCap
        )
        val effectiveOverlap = maxOf(preEval.minEngramOverlap, freedomNow.domains.codeEngramOverlapFloor)
        val recalled = if (_autoContextEnabled.value) {
            EngramEngine.recallRelevant(
                query = latestUserText,
                activeProjectName = activeProject?.name,
                allEngrams = engrams.value,
                minOverlap = effectiveOverlap
            )
        } else {
            emptyList()
        }

        // Reinforce recalled engrams (Hebbian synaptic strengthening)
        recalled.forEach { (engram, _) ->
            repository.upsertEngram(EngramEngine.reinforceOnRecall(engram))
        }

        val activeProjectSummary = activeProject?.let {
            "${it.name} (${ProjectTarget.fromKey(it.targetType).label}, ${_workspaceFiles.value.size} files)"
        }
        val baseSystem = systemPromptOverride?.takeIf { it.isNotBlank() } ?: model.systemPrompt
        val voiceDirective = voiceState.value.channel.creativeSystemDirective
        val systemWithChannel = if (systemPromptOverride == null && !voiceDirective.isNullOrBlank()) {
            "$baseSystem\n\n$voiceDirective"
        } else {
            baseSystem
        }
        val withEngrams = if (_autoContextEnabled.value) {
            EngramEngine.buildContextBlock(systemWithChannel, recalled, activeProjectSummary)
        } else {
            systemWithChannel
        }

        // Couple live NCM mathematical state recursively back into prompt & GGUF sampler
        refreshThermalProfile()
        val currentNcm = ncmState.value
        val coupledParams = NcmCouplingEngine.deriveCoupledParams(
            state = currentNcm,
            baseTemperature = model.temperature,
            baseTopP = model.topP,
            isCritiquePass = isCritiquePass
        )
        val scalars = ScalarCouplingBus.compute(
            ncm = currentNcm,
            ram = ramTelemetry.value,
            avgTokensPerSec = _selfTuning.value.avgTokensPerSec,
            isGenerating = true,
            isVoiceActive = voiceState.value.isSpeaking || voiceState.value.isListening,
            swarmOrderR = _distanceLab.value.swarm.orderR,
            sensorEnergy = fieldSensors.value.normalizedEnergy,
            thermalLevel = _thermalProfile.value.level
        )
        val freedomDirective = freedomNow.toPromptDirective()
        val roleObj = ModelRole.fromKey(model.role)
        val roleProfile = _agentEcosystem.value.profileFor(model.role)
        val ecosystemBrief = if (roleProfile.has(com.example.engine.AgentCapability.READ_FULL_CONTEXT)) {
            com.example.engine.EcosystemContextPackager.buildContextBrief(
                meshState = meshState.value,
                neighborWifiState = neighborWifiEngine.state.value,
                watchdogState = _watchdogState.value,
                overseerState = _overseerState.value,
                rtcState = meshWebRtcEngine.state.value,
                models = models.value,
                engrams = engrams.value,
                customEquations = _customEquations.value,
                ramTelemetry = ramTelemetry.value,
                thermalProfile = _thermalProfile.value,
                selfSourcePaths = com.example.engine.EcosystemContextPackager.loadSelfSourcePaths(getApplication()),
                includeNetworkState = roleProfile.has(com.example.engine.AgentCapability.NETWORK_DIAGNOSTICS)
            )
        } else ""
        val meshSummaryLine = "${meshState.value.peers.size} peer(s) · ${meshState.value.activeTransportsSummary(acousticModem.value.isListening)}"
        val syncedPipe = com.example.engine.OptInPipelineEngine.syncPersistentContext(
            state = _optInPipelineState.value,
            folderSummary = activeFolderLabel,
            meshSummary = meshSummaryLine,
            engramHint = recalled.firstOrNull()?.engram?.title
        )
        val (checkedPipe, _) = com.example.engine.OptInPipelineEngine.runPreRecursionChecks(
            state = syncedPipe,
            availableRamMb = ramTelemetry.value.availableMb,
            thermalLevel = _thermalProfile.value.level.name,
            batteryPrivacyMode = _watchdogState.value.powerPrivacyMode == com.example.engine.PowerPrivacyMode.BATTERY_PRIVACY,
            requestedDepth = 1,
            maxDepth = freedomNow.domains.buildDepthCap,
            estimatedContextTokens = (latestUserText.length / 4 + recalled.size * 64).coerceAtLeast(64),
            stateHash = preEval.stateHash
        )
        _optInPipelineState.value = com.example.engine.OptInPipelineEngine.markInferenceRunning(checkedPipe, model.role)
        val persistentContextDirective = _optInPipelineState.value.persistentContext.toPromptLine()
            .takeIf { it.isNotBlank() }
            ?.let { "Persistent State Context: $it" }
            .orEmpty()
        val airGapNow = _airGapState.value.airGap.airGapped
        val capDirective = com.example.engine.AgentActionBridge.buildCapabilityDirective(
            role = roleObj,
            profile = roleProfile,
            airGapped = airGapNow
        )
        val overseerBrief = com.example.engine.UpgradeOverseerEngine.buildOverseerPostureBrief(
            airGapped = airGapNow,
            grantedCapabilities = roleProfile.granted.size,
            totalCapabilities = com.example.engine.AgentCapability.entries.size
        )
        val grad = _gradienceState.value
        val allowPersonal = _autoContextEnabled.value && grad.sharePersonalToLocalAi
        val appManualDirective = com.example.engine.AppOperatorKnowledgeEngine.buildAppManualDirective(
            modelCount = models.value.size,
            meshPeerCount = meshState.value.peers.size,
            calienState = _calienMatrix.value,
            airGapped = airGapNow,
            gradienceState = grad,
            uiManifest = uiManifest.value,
            activeGenes = genes.value,
            geneQuery = latestUserText,
            overseerTune = overseerTuneProfile.value
        )
        val packet = ContextChainEngine.assemblePromptContext(
            baseSystemPrompt = baseSystem,
            query = latestUserText,
            activeProjectSummary = activeProjectSummary,
            recalledEngrams = if (allowPersonal) recalled else emptyList(),
            blackboard = if (allowPersonal) _blackboard.value else emptyList(),
            scalars = scalars,
            ncmState = currentNcm,
            sliceConfig = _toroidalConfig.value,
            autoContextEnabled = allowPersonal,
            voiceDirective = if (systemPromptOverride == null) voiceDirective else null,
            coupledDirective = listOf(
                appManualDirective,
                overseerBrief,
                preEval.contextDirective,
                if (allowPersonal) persistentContextDirective else "",
                freedomDirective,
                coupledParams.mathDirective,
                capDirective,
                if (allowPersonal) ecosystemBrief else ""
            )
                .filter { it.isNotBlank() }
                .joinToString("\n\n"),
            modelRole = model.role
        )
        _lastChainSummary.value = "${preEval.handoffChainLabel} · F=${String.format(java.util.Locale.US, "%.2f", freedomNow.pillars.freedomIndex)} · ${packet.stageSummary}"

        _streamingChat.value = StreamingChatState(
            isActive = true,
            phaseLabel = "Running ${model.displayName}",
            roleKey = model.role,
            modelName = model.displayName,
            routeNote = "$routeNote · ${preEval.handoffChainLabel}"
        )

        var duringStatus = com.example.engine.DuringStreamStatus()
        try {
            val baseCoupledTemp = (ScalarCouplingBus.coupledTemperature(
                coupledParams.effectiveTemperature,
                scalars
            ) + preEval.effectiveTempDelta + freedomNow.domains.codeTempDelta).coerceIn(0.10f, 1.35f)
            val baseCoupledMaxTokens = (model.maxTokens * scalars.contextBudgetScale * freedomNow.domains.codeTokenScale).toInt().coerceAtLeast(192)
            val eq = _customEquations.value
            val evaluatedEq = if (eq.enabled) {
                val modelMb = java.io.File(model.filePath).let { if (it.exists()) it.length() / (1024L * 1024L) else 0L }
                com.example.engine.CustomEquationTuner.evaluate(
                    eq = eq,
                    ramPressure = scalars.ramPressure,
                    thermalLevel = _thermalProfile.value.level,
                    avgTokPerSec = _selfTuning.value.avgTokensPerSec,
                    coherence = scalars.coherence,
                    loopDetected = false,
                    modelSizeMb = modelMb,
                    allowExtendedResponses = _allowExtendedResponses.value
                )
            } else null
            val coupledTemp = evaluatedEq?.temperature ?: baseCoupledTemp
            val coupledMaxTokens = evaluatedEq?.maxTokens ?: baseCoupledMaxTokens
            engineManager.streamCompletion(
                model = model,
                turns = turns,
                systemPromptOverride = packet.systemPrompt,
                temperatureOverride = coupledTemp,
                topPOverride = coupledParams.effectiveTopP,
                maxTokensOverride = coupledMaxTokens
            ).collect { ev ->
                if (ev.delta.isNotEmpty()) {
                    buffer.append(ev.delta)
                    val acc = buffer.toString()
                    duringStatus = com.example.engine.RecursiveTurnPipeline.monitorDuringStream(acc)
                    _streamingChat.value = _streamingChat.value.copy(
                        phaseLabel = if (duringStatus.loopDetected) duringStatus.liveNote else "Running ${model.displayName}",
                        accumulatedRaw = acc,
                        tokensPerSec = ev.tokensPerSec
                    )
                }
                if (ev.tokensPerSec > 0f) finalTps = ev.tokensPerSec
                if (ev.latencyMs > 0L) finalLatency = ev.latencyMs
                if (ev.error != null) errorMsg = ev.error
            }
        } finally {
            _streamingChat.value = StreamingChatState()
        }

        repository.markModelUsed(model.id)
        val rawText = buffer.toString().ifBlank { errorMsg?.let { "Engine error: $it" } ?: "(No tokens returned)" }
        val (thinking, answer) = GgufTaskRouter.splitThinking(rawText)
        val finalAnswer = answer.ifBlank { rawText }

        // Advance NCM coupled Kuramoto manifold from this interaction
        if (errorMsg == null) {
            val nextNcm = NcmCouplingEngine.stepManifold(
                current = currentNcm,
                promptText = latestUserText,
                outputText = finalAnswer,
                recalledEngrams = recalled,
                allEngrams = engrams.value
            )
            ncmStore.save(nextNcm)
        }

        repository.saveMessage(
            ChatMessageEntity(
                id = UUID.randomUUID().toString(),
                sessionId = defaultSessionId,
                isUser = false,
                content = finalAnswer,
                thinkingContent = thinking,
                roleUsed = model.role,
                modelName = model.displayName,
                routeNote = routeNote,
                activeEngramTitles = recalled.joinToString("|") { it.engram.title },
                tokensPerSec = finalTps,
                latencyMs = finalLatency
            )
        )

        if (errorMsg == null && finalTps > 0f) {
            engineManager.refreshRamTelemetry()
            _selfTuning.value = SelfTuningEngine.recordMeasurement(
                current = _selfTuning.value,
                tokensPerSec = finalTps,
                availableRamMb = ramTelemetry.value.availableMb
            )
            _toroidalConfig.value = SelfTuningEngine.sliceConfigFor(_selfTuning.value.profile, _toroidalConfig.value)
        }

        if (errorMsg == null && (voiceState.value.autoSpeakReplies || pendingOverseerVoiceSpeak)) {
            pendingOverseerVoiceSpeak = false
            voiceChannelEngine.speak(finalAnswer)
        } else if (errorMsg == null) {
            pendingOverseerVoiceSpeak = false
            emitVesselEvent("harness", "${model.displayName} finished replying (${String.format(java.util.Locale.US, "%.1f", finalTps)} tokens per second).")
        } else {
            pendingOverseerVoiceSpeak = false
        }

        val postEval = com.example.engine.RecursiveTurnPipeline.evaluatePostMessage(
            userText = latestUserText,
            assistantText = finalAnswer,
            roleUsed = model.role,
            preEval = preEval,
            duringStatus = duringStatus,
            prevSpine = _contextSpine.value
        )
        _contextSpine.value = postEval.nextSpine
        com.example.engine.RecursiveTurnPipeline.save(getApplication(), postEval.nextSpine)
        val postPipe = com.example.engine.OptInPipelineEngine.recordPostTurnEval(
            state = _optInPipelineState.value,
            isValidOutput = errorMsg == null && postEval.isValidOutput,
            qualityScore = postEval.qualityScore,
            reason = postEval.reason,
            stateHash = postEval.nextSpine.stateHash,
            shareableSummary = if (errorMsg == null && postEval.isValidOutput) finalAnswer.take(160) else ""
        )
        _optInPipelineState.value = postPipe
        com.example.engine.OptInPipelineEngine.saveToFile(optInPipelineFile(), postPipe)

        // Automatically evolve or mint a contextual engram + feed Shared Blackboard ONLY if output is valid!
        if (errorMsg == null && postEval.isValidOutput) {
            recordBlackboard(
                source = model.role,
                text = finalAnswer,
                quantTag = if (_toroidalConfig.value.quantLevel == RepoQuantLevel.Q2_SKELETON) "Q2" else "Q4",
                salience = postEval.qualityScore.coerceIn(0.45f, 0.96f)
            )
            if (_autoContextEnabled.value && latestUserText.isNotBlank()) {
                EngramEngine.evolveFromInteraction(
                    userPrompt = latestUserText,
                    assistantReply = finalAnswer,
                    roleUsed = ModelRole.fromKey(model.role),
                    existingEngrams = engrams.value
                )?.let { evolution ->
                    repository.upsertEngram(evolution.updatedEngram)
                }
            }
            executePermittedAgentActions(
                roleKey = model.role,
                modelName = model.displayName,
                assistantReply = finalAnswer
            )
        } else if (!postEval.isValidOutput) {
            logLiveEvent("POST-GUARD: ${postEval.reason}")
        }
        return finalAnswer
    }

    private suspend fun runReasonThenCodeChatPipeline(
        cleanedPrompt: String,
        reasonModel: GgufModelEntity,
        coderModel: GgufModelEntity
    ) {
        val planPrompt = """
            Analyze the following software request and produce a concise step-by-step architecture & implementation blueprint.
            Request: $cleanedPrompt
        """.trimIndent()

        val plan = runSingleModelChatTurn(
            model = reasonModel,
            turns = listOf(PromptTurn(true, planPrompt)),
            routeNote = "Pipeline Step 1/2 · Reasoning Plan"
        )

        val codePrompt = """
            Implement the complete solution based on this user request and architectural plan.
            Format files as fenced code blocks with path labels like ```kotlin:MainActivity.kt or ```html:index.html.

            User Request:
            $cleanedPrompt

            Architectural Plan from ${reasonModel.displayName}:
            $plan
        """.trimIndent()

        runSingleModelChatTurn(
            model = coderModel,
            turns = listOf(PromptTurn(true, codePrompt)),
            routeNote = "Pipeline Step 2/2 · Coder Synthesis"
        )
    }

    fun stopGeneration() {
        engineManager.cancelGeneration()
        activeGenerationJob?.cancel()
        _streamingChat.value = StreamingChatState()
        _forgeAi.value = _forgeAi.value.copy(isRunning = false, phaseLabel = "")
    }

    fun clearChatHistory() {
        viewModelScope.launch {
            repository.clearChat(defaultSessionId)
            _snackbars.tryEmit("Started fresh router session")
        }
    }

    // -------------------------------------------------------------------------
    // APP FORGE STUDIO (Multi-file IDE, Live Web Preview, APK Gradle ZIP Export)
    // -------------------------------------------------------------------------

    fun createProject(
        name: String,
        packageName: String,
        target: ProjectTarget,
        description: String = ""
    ) {
        val cleanName = name.trim().ifBlank { "Forged App" }
        val cleanPkg = packageName.trim()
            .lowercase()
            .replace(Regex("[^a-z0-9.]"), "")
            .takeIf { it.contains('.') && it.length >= 5 }
            ?: "com.forged.${cleanName.lowercase().replace(Regex("[^a-z0-9]"), "").ifBlank { "app" }}"

        viewModelScope.launch {
            val id = UUID.randomUUID().toString()
            workspaceManager.scaffoldProject(id, cleanName, cleanPkg, target)
            val entity = ForgeProjectEntity(
                id = id,
                name = cleanName,
                packageName = cleanPkg,
                targetType = target.key,
                description = description.ifBlank { target.subtitle }
            )
            repository.saveProject(entity)
            selectProject(id)
            _snackbars.tryEmit("Created $cleanName (${target.label})")
        }
    }

    fun deleteProject(project: ForgeProjectEntity) {
        viewModelScope.launch {
            workspaceManager.deleteProjectDir(project.id)
            repository.deleteProject(project.id)
            if (_selectedProjectId.value == project.id) {
                _selectedProjectId.value = null
            }
            _snackbars.tryEmit("Deleted ${project.name}")
        }
    }

    fun selectProject(projectId: String) {
        _selectedProjectId.value = projectId
        viewModelScope.launch {
            val files = workspaceManager.listFiles(projectId)
            _workspaceFiles.value = files
            val preferredFile = files.firstOrNull { it.name == "ARCHITECTURE_MAP.md" }
                ?: files.firstOrNull { it.name == "MainActivity.kt" }
                ?: files.firstOrNull { it.name == "index.html" }
                ?: files.firstOrNull()
            if (preferredFile != null) {
                openWorkspaceFile(preferredFile.relativePath)
            } else {
                _selectedFilePath.value = null
                _editorContent.value = ""
                _editorDirty.value = false
            }
            _latestRollback.value = withContext(Dispatchers.IO) {
                PatchRollbackManager.loadLatest(getApplication(), projectId)
            }
            refreshWebPreview()
        }
    }

    fun openWorkspaceFile(relativePath: String) {
        val projectId = _selectedProjectId.value ?: return
        viewModelScope.launch {
            val lower = relativePath.lowercase()
            val isBinaryImage = lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".png") || lower.endsWith(".webp")
            val text = if (isBinaryImage) {
                val file = File(workspaceManager.projectDir(projectId), relativePath)
                "// Binary image asset: $relativePath (${file.length() / 1024} KB)\n// Reference this image in your HTML/Compose code via \"$relativePath\"."
            } else {
                workspaceManager.readFile(projectId, relativePath)
            }
            _selectedFilePath.value = relativePath
            _editorContent.value = text
            _editorDirty.value = false
        }
    }

    fun updateEditorDraft(text: String) {
        _editorContent.value = text
        _editorDirty.value = true
    }

    fun saveCurrentFile() {
        val projectId = _selectedProjectId.value ?: return
        val path = _selectedFilePath.value ?: return
        val text = _editorContent.value
        viewModelScope.launch {
            workspaceManager.writeFile(projectId, path, text)
            repository.touchProject(projectId)
            _editorDirty.value = false
            _workspaceFiles.value = workspaceManager.listFiles(projectId)
            refreshWebPreview()
            _snackbars.tryEmit("Saved $path")
        }
    }

    fun createNewFile(relativePath: String, initialContent: String = "") {
        val projectId = _selectedProjectId.value ?: return
        val cleanPath = CodeBlockExtractor.sanitizeRelativePath(relativePath)
        viewModelScope.launch {
            workspaceManager.writeFile(projectId, cleanPath, initialContent)
            repository.touchProject(projectId)
            _workspaceFiles.value = workspaceManager.listFiles(projectId)
            openWorkspaceFile(cleanPath)
            _snackbars.tryEmit("Created $cleanPath")
        }
    }

    fun deleteWorkspaceFile(relativePath: String) {
        val projectId = _selectedProjectId.value ?: return
        viewModelScope.launch {
            workspaceManager.deleteFile(projectId, relativePath)
            val updated = workspaceManager.listFiles(projectId)
            _workspaceFiles.value = updated
            if (_selectedFilePath.value == relativePath) {
                val next = updated.firstOrNull()
                if (next != null) openWorkspaceFile(next.relativePath) else {
                    _selectedFilePath.value = null
                    _editorContent.value = ""
                }
            }
            refreshWebPreview()
        }
    }

    fun refreshWebPreview() {
        val projectId = _selectedProjectId.value ?: return
        viewModelScope.launch {
            _previewHtml.value = workspaceManager.buildWebPreviewHtml(projectId)
        }
    }

    fun sendCodeSnippetFromChatToForge(language: String, code: String) {
        val projectId = _selectedProjectId.value ?: return
        val activeProject = projects.value.firstOrNull { it.id == projectId } ?: return
        val targetPath = when (language.lowercase()) {
            "html" -> "index.html"
            "css" -> "styles.css"
            "js", "javascript" -> "app.js"
            "kt", "kotlin" -> {
                if (activeProject.targetType == ProjectTarget.ANDROID_COMPOSE.key) {
                    "app/src/main/java/${activeProject.packageName.replace('.', '/')}/MainActivity.kt"
                } else {
                    "GeneratedSnippet.kt"
                }
            }
            else -> _selectedFilePath.value ?: "generated.${language.ifBlank { "txt" }}"
        }
        viewModelScope.launch {
            workspaceManager.writeFile(projectId, targetPath, code)
            repository.touchProject(projectId)
            _workspaceFiles.value = workspaceManager.listFiles(projectId)
            openWorkspaceFile(targetPath)
            refreshWebPreview()
            _snackbars.tryEmit("Applied snippet to ${activeProject.name}/$targetPath")
        }
    }

    /**
     * Runs either the Coder GGUF alone or the Reasoning -> Coder multi-GGUF pipeline against the active App Forge project.
     */
    fun runForgeAiCoder(featurePrompt: String, useReasoningPipeline: Boolean) {
        val prompt = featurePrompt.trim()
        val projectId = _selectedProjectId.value ?: return
        val project = projects.value.firstOrNull { it.id == projectId } ?: return
        if (prompt.isEmpty() || _forgeAi.value.isRunning) return

        val installed = models.value
        val coderModel = GgufTaskRouter.findModelForRole(ModelRole.CODER, installed)
            ?: GgufTaskRouter.findModelForRole(ModelRole.MAIN, installed)
            ?: installed.firstOrNull()
        val reasonModel = GgufTaskRouter.findModelForRole(ModelRole.REASONING, installed)
            ?: GgufTaskRouter.findModelForRole(ModelRole.MAIN, installed)
            ?: coderModel

        if (coderModel == null) {
            _snackbars.tryEmit("Load a Coder or Main .gguf model in the GGUF Vault first")
            return
        }

        activeGenerationJob?.cancel()
        activeGenerationJob = viewModelScope.launch {
            val target = ProjectTarget.fromKey(project.targetType)
            val currentFile = _selectedFilePath.value
            val currentCode = _editorContent.value
            val sliceConfig = _toroidalConfig.value
            val ringSnapshot = _toroidalRing.value

            _forgeAi.value = ForgeAiSessionState(
                isRunning = true,
                phaseLabel = "Quantizing repo (${sliceConfig.quantLevel.label}) & slicing cylinder…"
            )

            val archMap = workspaceManager.readFile(projectId, "ARCHITECTURE_MAP.md")
            val repoSamples = withContext(Dispatchers.IO) {
                _workspaceFiles.value
                    .filter { it.relativePath != "ARCHITECTURE_MAP.md" && it.sizeBytes <= 64_000L }
                    .take(28)
                    .map { node -> node.relativePath to workspaceManager.readFile(projectId, node.relativePath) }
            }

            val packed = ToroidalRepoSlicer.packForForge(
                prompt = prompt,
                activeFilePath = currentFile,
                activeFileContent = currentCode,
                repoFiles = repoSamples,
                archMap = archMap,
                ringState = ringSnapshot,
                config = sliceConfig
            )

            try {
                var quantizedPlan = ""
                if (useReasoningPipeline && reasonModel != null) {
                    _forgeAi.value = _forgeAi.value.copy(
                        phaseLabel = "Step 1/2 · ${reasonModel.displayName} quantizing repo plan (~${packed.estimatedTokens} tok)…"
                    )
                    val planRequest = buildString {
                        appendLine("Project: ${project.name} (${target.label}, package: ${project.packageName})")
                        appendLine("Quant Mode: ${sliceConfig.quantLevel.label} | Chop Tops: ${sliceConfig.chopAppleTops}")
                        if (packed.toroidRepostBlock.isNotBlank()) {
                            appendLine(packed.toroidRepostBlock)
                        }
                        if (packed.quantizedRepoMap.isNotBlank()) {
                            appendLine("Quantized Repo Map:")
                            appendLine(packed.quantizedRepoMap)
                        }
                        if (!currentFile.isNullOrBlank() && packed.activeFileSlice.isNotBlank()) {
                            appendLine("Active Cylinder Slice ($currentFile):")
                            appendLine("```")
                            appendLine(packed.activeFileSlice.take(1200))
                            appendLine("```")
                        }
                        appendLine("Task: $prompt")
                        append("Output ONLY tight, zero-fluff bullet directives: exact relative file paths, target symbols, and state/UI invariants. No preamble.")
                    }

                    val (gateMaxTokens, gateTemp) = when (sliceConfig.quantLevel) {
                        RepoQuantLevel.Q2_SKELETON -> 192 to 0.25f
                        RepoQuantLevel.Q4_CYLINDER -> 288 to 0.30f
                        RepoQuantLevel.Q8_FULL -> 448 to 0.35f
                    }
                    val planBuf = StringBuilder()
                    engineManager.streamCompletion(
                        model = reasonModel,
                        turns = listOf(PromptTurn(true, planRequest)),
                        temperatureOverride = gateTemp,
                        maxTokensOverride = gateMaxTokens
                    ).collect { ev ->
                        if (ev.delta.isNotEmpty()) {
                            planBuf.append(ev.delta)
                            _forgeAi.value = _forgeAi.value.copy(
                                reasoningPlan = planBuf.toString(),
                                tokensPerSec = ev.tokensPerSec
                            )
                        }
                    }
                    val rawPlan = GgufTaskRouter.splitThinking(planBuf.toString()).second.ifBlank { planBuf.toString() }
                    quantizedPlan = if (sliceConfig.chopAppleTops) {
                        ToroidalRepoSlicer.quantizeReasoningForCoder(rawPlan)
                    } else {
                        rawPlan.take(1400)
                    }
                }

                _forgeAi.value = _forgeAi.value.copy(
                    phaseLabel = if (useReasoningPipeline) {
                        "Step 2/2 · ${coderModel.displayName} synthesizing cylinder patch…"
                    } else {
                        "${coderModel.displayName} coding (${sliceConfig.quantLevel.label}, ~${packed.estimatedTokens} tok)…"
                    }
                )

                val expectedFormatHint = if (target == ProjectTarget.WEB_APP) {
                    "Output complete runnable files using fences: ```html:index.html, ```css:styles.css, and ```js:app.js."
                } else if (archMap.isNotBlank()) {
                    "You are modifying LocalForge itself (namespace com.example). Output exact modified files with full relative paths on the fence line like ```kotlin:app/src/main/java/com/example/ui/screens/RouterChatScreen.kt."
                } else {
                    "Output complete Kotlin Jetpack Compose files for package ${project.packageName} using fences like ```kotlin:app/src/main/java/${project.packageName.replace('.', '/')}/MainActivity.kt."
                }

                val codeRequest = buildString {
                    appendLine("Target App: '${project.name}' (${target.label})")
                    if (packed.toroidRepostBlock.isNotBlank()) {
                        appendLine(packed.toroidRepostBlock)
                    }
                    if (packed.quantizedRepoMap.isNotBlank()) {
                        appendLine("Quantized Repo Map:")
                        appendLine(packed.quantizedRepoMap)
                    }
                    if (!currentFile.isNullOrBlank() && packed.activeFileSlice.isNotBlank()) {
                        appendLine("Active Cylinder Slice ($currentFile):")
                        appendLine("```")
                        appendLine(packed.activeFileSlice)
                        appendLine("```")
                    }
                    if (quantizedPlan.isNotBlank()) {
                        appendLine("Quantized Reasoning Plan:")
                        appendLine(quantizedPlan)
                    }
                    appendLine("User Request: $prompt")
                    appendLine(expectedFormatHint)
                }

                val codeBuf = StringBuilder()
                val recalledForForge = if (_autoContextEnabled.value) {
                    EngramEngine.recallRelevant(prompt, project.name, engrams.value, maxCount = 3)
                } else emptyList()
                val forgeSystem = if (_autoContextEnabled.value) {
                    EngramEngine.buildContextBlock(coderModel.systemPrompt, recalledForForge, "${project.name} (${target.label})")
                } else coderModel.systemPrompt

                engineManager.streamCompletion(
                    model = coderModel,
                    turns = listOf(PromptTurn(true, codeRequest)),
                    systemPromptOverride = forgeSystem
                ).collect { ev ->
                    if (ev.delta.isNotEmpty()) {
                        codeBuf.append(ev.delta)
                        _forgeAi.value = _forgeAi.value.copy(
                            coderOutput = codeBuf.toString(),
                            tokensPerSec = ev.tokensPerSec
                        )
                    }
                }

                val fallbackPath = if (target == ProjectTarget.WEB_APP) {
                    "index.html"
                } else {
                    "app/src/main/java/${project.packageName.replace('.', '/')}/MainActivity.kt"
                }
                val patches = CodeBlockExtractor.extract(codeBuf.toString(), fallbackPath)
                _toroidalRing.value = ToroidalRepoSlicer.advanceToroidRing(
                    current = _toroidalRing.value,
                    prompt = prompt,
                    quantizedPlan = quantizedPlan,
                    touchedFiles = patches.map { it.relativePath }.ifEmpty { listOfNotNull(currentFile) },
                    packed = packed,
                    maxSlots = sliceConfig.maxRingSlots
                )
                if (_autoContextEnabled.value) {
                    val evo = EngramEngine.evolveProjectStateEngram(
                        projectName = project.name,
                        targetLabel = target.label,
                        latestChange = "Coded: ${prompt.take(120)} (${patches.size} file patches, Lap ${_toroidalRing.value.lapCount})",
                        existingEngrams = engrams.value
                    )
                    repository.upsertEngram(evo.updatedEngram)
                }
                _forgeAi.value = _forgeAi.value.copy(
                    isRunning = false,
                    phaseLabel = if (patches.isNotEmpty()) {
                        "Ready · ${patches.size} file(s) · Lap ${_toroidalRing.value.lapCount} (-${_toroidalRing.value.savingsPercent}%)"
                    } else {
                        "Completed · Lap ${_toroidalRing.value.lapCount}"
                    },
                    extractedPatches = patches
                )
            } catch (ce: CancellationException) {
                _forgeAi.value = _forgeAi.value.copy(isRunning = false, phaseLabel = "Cancelled")
            } catch (t: Throwable) {
                _forgeAi.value = _forgeAi.value.copy(isRunning = false, phaseLabel = "Error: ${t.message}")
                _snackbars.tryEmit("Forge AI error: ${t.message ?: "Unknown"}")
            }
        }
    }

    fun applyExtractedPatchesToWorkspace() {
        val projectId = _selectedProjectId.value ?: return
        val patches = _forgeAi.value.extractedPatches
        if (patches.isEmpty()) return

        viewModelScope.launch {
            val projName = projects.value.firstOrNull { it.id == projectId }?.name ?: "Workspace"
            // Capture pre-patch snapshot diff for offline 1-tap rollback before touching any file
            val rollbackSnap = withContext(Dispatchers.IO) {
                PatchRollbackManager.captureBeforePatch(
                    context = getApplication(),
                    projectId = projectId,
                    workspaceManager = workspaceManager,
                    patches = patches,
                    label = "Patch: $projName (${patches.size} files)"
                )
            }
            _latestRollback.value = rollbackSnap

            patches.forEach { patch ->
                workspaceManager.writeFile(projectId, patch.relativePath, patch.code)
            }
            repository.touchProject(projectId)
            _workspaceFiles.value = workspaceManager.listFiles(projectId)
            openWorkspaceFile(patches.first().relativePath)
            refreshWebPreview()
            recordBlackboard("forge", "Patched $projName: ${rollbackSnap.diffSummary.lineSequence().firstOrNull() ?: ""}", "Q4", 0.85f)
            runCatching {
                val snap = buildCurrentProductSnapshot()
                ProductBackupManager.saveVersionIteration(
                    getApplication(),
                    snap,
                    label = "Patch: $projName (${patches.size} files)"
                )
                _iterations.value = ProductBackupManager.listIterations(getApplication())
            }
            _snackbars.tryEmit("Applied ${patches.size} file(s) · Rollback diff saved")
        }
    }

    fun exportSelectedProjectToStream(outputStream: OutputStream) {
        val projectId = _selectedProjectId.value ?: return
        viewModelScope.launch {
            runCatching {
                workspaceManager.exportProjectToZipStream(projectId, outputStream)
            }.onSuccess {
                _snackbars.tryEmit("Exported project ZIP successfully")
            }.onFailure { err ->
                _snackbars.tryEmit("Export failed: ${err.message}")
            }
        }
    }

    suspend fun prepareShareableZip(): File? {
        val projectId = _selectedProjectId.value ?: return null
        val name = projects.value.firstOrNull { it.id == projectId }?.name ?: "LocalForgeApp"
        return runCatching { workspaceManager.exportProjectToCacheZip(projectId, name) }.getOrNull()
    }

    fun notifyMessage(text: String) {
        _snackbars.tryEmit(text)
    }

    private fun refreshIterations(autoSeedIfEmpty: Boolean = false) {
        viewModelScope.launch(Dispatchers.IO) {
            val ctx = getApplication<Application>()
            var list = ProductBackupManager.listIterations(ctx)
            if (autoSeedIfEmpty && list.isEmpty()) {
                val snap = buildCurrentProductSnapshot()
                ProductBackupManager.saveVersionIteration(ctx, snap, label = "Baseline v${snap.appVersionName}")
                list = ProductBackupManager.listIterations(ctx)
            }
            _iterations.value = list
        }
    }

    suspend fun buildCurrentProductSnapshot(): ProductBackupSnapshot {
        val msgs = repository.getAllMessagesSnapshot()
        val mdls = repository.getAllModelsSnapshot()
        val engs = repository.getAllEngramsSnapshot()
        val projs = repository.getAllProjectsSnapshot()
        val versionName = runCatching {
            val ctx = getApplication<Application>()
            ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "5.1"
        }.getOrDefault("5.1")
        return ProductBackupSnapshot(
            appVersionName = versionName,
            exportedAtMs = System.currentTimeMillis(),
            messages = msgs,
            models = mdls,
            engrams = engs,
            projects = projs,
            ncmState = ncmState.value,
            toroidalConfig = _toroidalConfig.value,
            toroidalRing = _toroidalRing.value
        )
    }

    fun saveVersionIteration(label: String = "Manual Snapshot") {
        viewModelScope.launch {
            runCatching {
                val snap = buildCurrentProductSnapshot()
                ProductBackupManager.saveVersionIteration(getApplication(), snap, label)
            }.onSuccess { info ->
                _iterations.value = ProductBackupManager.listIterations(getApplication())
                _snackbars.tryEmit("Saved version #${info.iterationNumber} (v${info.appVersionName})")
            }.onFailure { err ->
                _snackbars.tryEmit("Save version failed: ${err.message}")
            }
        }
    }

    fun exportProductZipToStream(outputStream: OutputStream) {
        viewModelScope.launch {
            runCatching {
                val snap = buildCurrentProductSnapshot()
                val count = ProductBackupManager.exportProductZipToStream(getApplication(), snap, outputStream)
                _iterations.value = ProductBackupManager.listIterations(getApplication())
                count
            }.onSuccess { count ->
                _snackbars.tryEmit("Exported product & iterations ZIP ($count files)")
            }.onFailure { err ->
                _snackbars.tryEmit("Product export failed: ${err.message}")
            }
        }
    }

    suspend fun prepareShareableProductZip(): File? {
        return runCatching {
            val snap = buildCurrentProductSnapshot()
            val file = ProductBackupManager.exportProductZipToCache(getApplication(), snap)
            _iterations.value = ProductBackupManager.listIterations(getApplication())
            file
        }.getOrNull()
    }

    suspend fun buildBackupJsonText(): String =
        ProductBackupManager.buildBackupJson(buildCurrentProductSnapshot())

    suspend fun buildTranscriptMarkdownText(): String =
        ProductBackupManager.buildMarkdownTranscript(repository.getAllMessagesSnapshot())

    fun restoreProductFromUri(uri: Uri) {
        viewModelScope.launch {
            runCatching {
                val existing = repository.getAllModelsSnapshot()
                ProductBackupManager.restoreFromUri(getApplication(), uri, repository, ncmStore, existing)
            }.onSuccess { res ->
                res.toroidalConfig?.let { _toroidalConfig.value = it }
                res.toroidalRing?.let { _toroidalRing.value = it }
                _iterations.value = ProductBackupManager.listIterations(getApplication())
                _selectedProjectId.value?.let { selectProject(it) }
                _snackbars.tryEmit(
                    res.warning ?: "Restored ${res.messagesRestored} msgs, ${res.modelsRelinked} relinked + ${res.modelsAdded} GGUFs, ${res.workspaceFilesRestored} workspace & ${res.iterationFilesRestored} version files"
                )
            }.onFailure { err ->
                _snackbars.tryEmit("Restore failed: ${err.message}")
            }
        }
    }

    fun restoreProductFromJsonText(jsonText: String) {
        viewModelScope.launch {
            runCatching {
                val existing = repository.getAllModelsSnapshot()
                ProductBackupManager.restoreFromJson(jsonText, repository, ncmStore, existing)
            }.onSuccess { res ->
                res.toroidalConfig?.let { _toroidalConfig.value = it }
                res.toroidalRing?.let { _toroidalRing.value = it }
                _snackbars.tryEmit(
                    "Merged ${res.messagesRestored} msgs, ${res.modelsRelinked} relinked + ${res.modelsAdded} GGUFs, ${res.engramsRestored} engrams"
                )
            }.onFailure { err ->
                _snackbars.tryEmit("Paste restore failed: ${err.message}")
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        localBrowserPortalServer.stop()
        hardwareMeshTelemetry.stopAll()
        offlineMeshEngine.stopLanMesh()
        watchdogJob?.cancel()
        learningSyncJob?.cancel()
        neighborWifiEngine.stopAll()
        meshWebRtcEngine.release()
        acousticModemEngine.stopListening()
        nexusMicListenerEngine.release()
        micArrayBeamformerEngine.hardStop()
        freeinternetDongleEngine.release()
        fieldSensorBridge.stop()
        harmonicAudioEngine.stop()
        voiceChannelEngine.release()
        engineManager.cancelGeneration()
    }
}
