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
    val acousticModemEngine = AcousticModemEngine()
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

    private var watchdogJob: Job? = null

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
            pushWallpaperState()
            logLiveEvent("Vessel online · all engines coupled")
            startNexusPulseLoop()
            startMeshWatchdogLoop()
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
                thermalLevel = _thermalProfile.value.level.name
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
            offlineMeshEngine.startLanMesh { pkt ->
                viewModelScope.launch {
                    handleIncomingMeshPacketForComms(pkt)
                    recordBlackboard("mesh", "LAN ${pkt.fromLabel}: ${pkt.payload}", "Q4", 0.86f)
                    emitVesselEvent("mesh", "Peer ${pkt.fromLabel} (${pkt.nexusHash}): ${pkt.payload}")
                }
            }
            logLiveEvent("LAN/Hotspot UDP mesh listening on :${meshState.value.udpPort}")
        }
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
        _freedomControls.value = _freedomControls.value.copy(hmacSigningActive = passphrase.isNotBlank())
        _snackbars.tryEmit(
            if (passphrase.isNotBlank()) "HMAC-SHA256 signing active for neighbor relays"
            else "Switched to open unsigned neighbor mesh"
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
        offlineMeshEngine.broadcastLanPacket(
            payload = text,
            nexusHash = _nexusState.value.fingerprintHash,
            swarmOrderR = _distanceLab.value.swarm.orderR,
            geohash = coarseGeo,
            parentHash = _contextSpine.value.stateHash,
            ttl = fs.domains.commRecommendedTtl
        ) { ok ->
            _snackbars.tryEmit(if (ok) "Mesh pulse broadcast (TTL=${fs.domains.commRecommendedTtl})" else "No active LAN/Hotspot — use Acoustic or Relay File")
        }
        recordBlackboard("mesh", "TX pulse (#${_nexusState.value.fingerprintHash} · TTL${fs.domains.commRecommendedTtl}${if (coarseGeo.isNotBlank()) " · cell#$coarseGeo" else ""}): $text", "Q2", 0.72f)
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
            neighborWifiEngine.stopLocalHotspot()
            _snackbars.tryEmit("Stopped neighbor Wi-Fi hotspot")
        } else {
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
                if (_watchdogState.value.enabled) {
                    runWatchdogCheckInternal(manual = false)
                }
                val delayMs = com.example.engine.MeshWatchdogEngine.nextDelayMs(
                    state = _watchdogState.value,
                    baseIntervalSec = _watchdogState.value.intervalSeconds
                )
                kotlinx.coroutines.delay(delayMs)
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
        val curW = _watchdogState.value
        val stagedApproved = _overseerState.value.stagedCandidate?.let {
            it.verdict == com.example.engine.OverseerVerdict.APPROVE && it.score >= 80
        } ?: false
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
                peerLastSeenMs = combinedPeerTimes
            )
        )

        var recovered = 0
        if (decision.restartLan47470) {
            runCatching { toggleLanMesh() }
            recovered++
        }
        if (decision.restartUdp47801) {
            neighborWifiEngine.startUdp47801()
            recovered++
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
            consecutiveRecoveries = if (recovered > 0) curW.consecutiveRecoveries + 1 else 0,
            stalePeersPruned = decision.stalePeerCount,
            lastCheckMs = System.currentTimeMillis()
        )
        _watchdogState.value = if (recovered > 0 || manual || decision.autoApplyStagedUpgrade) {
            com.example.engine.MeshWatchdogEngine.appendEvent(
                next,
                category = if (decision.autoApplyStagedUpgrade) "UPDATE" else if (recovered > 0) "RECOVER" else "CHECK",
                message = decision.summary
            )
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
            acousticModemEngine.startListening { decoded ->
                viewModelScope.launch {
                    offlineMeshEngine.ingestAcousticPayload(
                        text = decoded,
                        nexusHash = _nexusState.value.fingerprintHash,
                        swarmOrderR = _distanceLab.value.swarm.orderR
                    )
                    recordBlackboard("airlink", "RX: $decoded", "Q4", 0.90f)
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
        _darkTheme.value = !_darkTheme.value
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
            contextLength = (inspection.nativeContextLength ?: 2048).coerceIn(512, 4096),
            maxTokens = if (resolvedRole == ModelRole.CODER || resolvedRole == ModelRole.REASONING) 1024 else 512,
            threads = Runtime.getRuntime().availableProcessors().coerceIn(2, 6),
            temperature = when (resolvedRole) {
                ModelRole.CODER -> 0.25f
                ModelRole.REASONING -> 0.55f
                else -> 0.7f
            },
            systemPrompt = resolvedRole.defaultSystemPrompt
        )

        repository.saveModel(entity, exclusiveRole = !slotAlreadyTaken)
        engineManager.refreshRamTelemetry()
        _snackbars.tryEmit("Added ${entity.displayName} (${entity.quantization}) → ${resolvedRole.label} slot")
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

            runSingleModelChatTurn(
                model = model,
                turns = historyTurns,
                routeNote = "Mirror Presence · Cycle #${ncmState.value.cycleCount + 1}",
                systemPromptOverride = NcmCouplingEngine.CANDID_MIRROR_SYSTEM_PROMPT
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
        val capDirective = com.example.engine.AgentActionBridge.buildCapabilityDirective(roleObj, roleProfile)
        val packet = ContextChainEngine.assemblePromptContext(
            baseSystemPrompt = baseSystem,
            query = latestUserText,
            activeProjectSummary = activeProjectSummary,
            recalledEngrams = recalled,
            blackboard = _blackboard.value,
            scalars = scalars,
            ncmState = currentNcm,
            sliceConfig = _toroidalConfig.value,
            autoContextEnabled = _autoContextEnabled.value,
            voiceDirective = if (systemPromptOverride == null) voiceDirective else null,
            coupledDirective = listOf(preEval.contextDirective, freedomDirective, coupledParams.mathDirective, capDirective, ecosystemBrief)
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

        if (errorMsg == null && voiceState.value.autoSpeakReplies) {
            voiceChannelEngine.speak(finalAnswer)
        } else if (errorMsg == null) {
            emitVesselEvent("harness", "${model.displayName} finished replying (${String.format(java.util.Locale.US, "%.1f", finalTps)} tokens per second).")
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
        hardwareMeshTelemetry.stopAll()
        offlineMeshEngine.stopLanMesh()
        watchdogJob?.cancel()
        neighborWifiEngine.stopAll()
        meshWebRtcEngine.release()
        acousticModemEngine.stopListening()
        fieldSensorBridge.stop()
        harmonicAudioEngine.stop()
        voiceChannelEngine.release()
        engineManager.cancelGeneration()
    }
}
