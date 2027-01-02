package com.example.ui.components

import android.net.Uri
import com.example.data.model.EngramEntity
import com.example.data.model.GgufModelEntity
import com.example.engine.AgentCapability
import com.example.engine.AgentEcosystemState
import com.example.engine.BeamformerState
import com.example.engine.ComputeShareState
import com.example.engine.DjSlotMode
import com.example.engine.FreeBeingOverseerState
import com.example.engine.FreeinternetDongleState
import com.example.engine.GibberLinkSessionState
import com.example.engine.MeshWatchdogState
import com.example.engine.NexusMicListenerState
import com.example.engine.OpenAiFederationState
import com.example.engine.OpenAiNodeProtocol
import com.example.engine.OptInInputSwitches
import com.example.engine.OptInPipelineState
import com.example.engine.OverseerContextToggles
import com.example.engine.PirateRadioState
import com.example.engine.PowerPrivacyMode
import com.example.engine.SeedManifest
import com.example.engine.StationaryAiNode
import com.example.engine.SupportedLanguage
import com.example.engine.TrainingConsentState
import com.example.engine.WorldFileKind

/**
 * Bundled UI state + callbacks for the Watchdog, AI Partners permissions/actions,
 * shared AI Memory Search/Diff, continuous offline Mic Listener, full ecosystem
 * context feeding, optional Freeinternet dongle, Open AI federation, GibberLink
 * multi-language translator, Connectivity Fabric matrix, Free Being GGUF Overseer,
 * Pirate Radio / World Files, Opt-in 10m Learning Sync, and stationary AI nodes.
 * Keeps Compose methods well below the 64 KB JVM limit.
 */
data class EcosystemUiBundle(
    val watchdogState: MeshWatchdogState = MeshWatchdogState(),
    val agentEcosystem: AgentEcosystemState = AgentEcosystemState(),
    val models: List<GgufModelEntity> = emptyList(),
    val engrams: List<EngramEntity> = emptyList(),
    val stationaryAiNodes: List<StationaryAiNode> = emptyList(),
    val micListenerState: NexusMicListenerState = NexusMicListenerState(),
    val onEnableMicListener: () -> Unit = {},
    val onPauseMicListener: () -> Unit = {},
    val onHardStopMuteMicListener: () -> Unit = {},
    val onMicListenerPermissionDenied: () -> Unit = {},
    val onToggleMicShareTranscripts: (Boolean) -> Unit = {},
    val dongleState: FreeinternetDongleState = FreeinternetDongleState(),
    val onScanDongleNow: () -> Unit = {},
    val onFlushDongleQueue: () -> Unit = {},
    val federationState: OpenAiFederationState = OpenAiFederationState(),
    val gibberSessionState: GibberLinkSessionState = GibberLinkSessionState(),
    val onToggleGibberLinkMode: () -> Unit = {},
    val onHardStopGibberLink: () -> Unit = {},
    val onSetGibberLanguages: (SupportedLanguage, SupportedLanguage) -> Unit = { _, _ -> },
    val onAddFederationNode: (String, String, OpenAiNodeProtocol, String, String) -> Unit = { _, _, _, _, _ -> },
    val onPingFederationNode: (String) -> Unit = {},
    val onRemoveFederationNode: (String) -> Unit = {},
    val onSendGibberOffer: () -> Unit = {},
    val onTranslateOffline: (String, SupportedLanguage, SupportedLanguage) -> Unit = { _, _, _ -> },
    val onAskLocalGgufTranslate: (String, SupportedLanguage, SupportedLanguage) -> Unit = { _, _, _ -> },
    val onTransmitGibberFrame: (String) -> Unit = {},
    val onSendGibberFrameOverMesh: (String) -> Unit = {},
    val hasMeshPassphrase: Boolean = false,
    // Restored Connectivity Fabric drift fields & callbacks
    val neighborUdp47801Running: Boolean = false,
    val neighborQueueCount: Int = 0,
    val acousticListening: Boolean = false,
    val onMaximizeConnections: () -> Unit = {},
    val onPulseAllPaths: () -> Unit = {},
    // Free Being GGUF Overseer + 10-minute Learning Sync
    val freeBeingState: FreeBeingOverseerState = FreeBeingOverseerState(),
    val trainingConsentState: TrainingConsentState = TrainingConsentState(),
    val onPickFreeBeingModelUri: (Uri) -> Unit = {},
    val onToggleFreeBeingEvolutionPaused: (Boolean) -> Unit = {},
    val onCreateFreeBeingSnapshot: () -> Unit = {},
    val onRollbackFreeBeingSnapshot: (String) -> Unit = {},
    val onAskFreeBeingFreeMaths: () -> Unit = {},
    val onRunFreeBeingRecursiveCycle: () -> Unit = {},
    val onRunFreeBeingLiveInference: () -> Unit = {},
    val onVerifyFreeBeingSha256: () -> Unit = {},
    val onToggleConstantStateOverseer: (Boolean) -> Unit = {},
    val onToggleOverseerPeerAccess: (Boolean) -> Unit = {},
    val onToggleOverseerMirrorLink: (Boolean) -> Unit = {},
    val onBroadcastFreeBeingSeed: () -> Unit = {},
    val onQueryPeerOverseer: () -> Unit = {},
    // Additive substrate controls (relay service, checkpoints, chunks, context, wallpaper, voice, Forge drafts)
    val relayServiceRunning: Boolean = false,
    val relayServicePaused: Boolean = false,
    val onToggleRelayService: (Boolean) -> Unit = {},
    val onToggleHostPeerCheckpoints: (Boolean) -> Unit = {},
    val onBroadcastCheckpoint: () -> Unit = {},
    val onRestoreCheckpoint: (String) -> Unit = {},
    val onClearHostedCheckpoints: () -> Unit = {},
    val onToggleWallpaperMirror: (Boolean) -> Unit = {},
    val onUpdateContextToggles: (OverseerContextToggles) -> Unit = {},
    val onStartChunkPull: (SeedManifest) -> Unit = {},
    val onPauseChunkPull: () -> Unit = {},
    val onCancelChunkPull: () -> Unit = {},
    val onTalkToOverseerVoice: () -> Unit = {},
    val onDraftForgePatchWithOverseer: () -> Unit = {},
    val onApplyDeltaProposal: (String) -> Unit = {},
    val onKeepProposalBeside: (String) -> Unit = {},
    val onRevertDeltaProposal: (String) -> Unit = {},
    val onSyncLearningNow: () -> Unit = {},
    val onOpenTrainingConsentDialog: () -> Unit = {},
    // Pirate Radio / World Files
    val pirateRadioState: PirateRadioState = PirateRadioState(),
    val anonNodeId: String = "anon-local",
    val onToggleRadioListen: (Boolean) -> Unit = {},
    val onToggleRadioBroadcast: (Boolean) -> Unit = {},
    val onHardStopPirateRadio: () -> Unit = {},
    val onSetRadioDjMode: (DjSlotMode) -> Unit = {},
    val onSetRadioDisplayName: (String) -> Unit = {},
    val onAddRadioTrack: (String, String, String, Boolean) -> Unit = { _, _, _, _ -> },
    val onRemoveRadioTrack: (String) -> Unit = {},
    val onAddWorldFile: (WorldFileKind, String, String, String, Boolean) -> Unit = { _, _, _, _, _ -> },
    val onRemoveWorldFile: (String) -> Unit = {},
    val onAnnounceRadioStation: () -> Unit = {},
    // Watchdog & Agent Actions
    val onRunWatchdogNow: () -> Unit = {},
    val onToggleWatchdogEnabled: (Boolean) -> Unit = {},
    val onToggleWatchdogAutoApply: (Boolean) -> Unit = {},
    val onToggleWatchdogAutoReconnectFallen: (Boolean) -> Unit = {},
    val onReconnectFallenNodeNow: (String) -> Unit = {},
    val onSelectPowerPrivacyMode: (PowerPrivacyMode) -> Unit = {},
    val onToggleAgentCapability: (roleKey: String, cap: AgentCapability) -> Unit = { _, _ -> },
    val onGrantAllAgentCapabilities: (roleKey: String) -> Unit = {},
    val onRevertAgentAction: (recordId: String) -> Unit = {},
    val onApproveAgentAction: (recordId: String) -> Unit = {},
    val onToggleEngramPin: (EngramEntity) -> Unit = {},
    val onDeleteEngram: (EngramEntity) -> Unit = {},
    val onFeedFullContextToChat: (rolePrefix: String) -> Unit = {},
    val onSendTextToAiChat: (String) -> Unit = {},
    val onRegisterStationaryAiNode: (label: String, endpoint: String, modelTag: String, geohash: String) -> Unit = { _, _, _, _ -> },
    val onToggleStationaryAiConnected: (id: String) -> Unit = {},
    val onRemoveStationaryAiNode: (id: String) -> Unit = {},
    // 6-Stage Opt-in Pipeline, Mic Array Beamformer, Persistent Context & Cross-Mesh Compute Sharing
    val optInPipelineState: OptInPipelineState = OptInPipelineState(),
    val beamformerState: BeamformerState = BeamformerState(),
    val computeShareState: ComputeShareState = ComputeShareState(),
    val onUpdatePipelineInputs: (OptInInputSwitches) -> Unit = {},
    val onRunPipelinePreCheck: () -> Unit = {},
    val onApprovePipelineShare: () -> Unit = {},
    val onDeclinePipelineShare: () -> Unit = {},
    val onStartBeamformer: () -> Unit = {},
    val onHardStopBeamformer: () -> Unit = {},
    val onSetBeamformerAngle: (Float) -> Unit = {},
    val onSetBeamformerSpacing: (Float) -> Unit = {},
    val onBeamformerPermissionDenied: () -> Unit = {},
    val onToggleMeshComputeShare: (Boolean) -> Unit = {},
    val onDispatchComputeJob: () -> Unit = {},
    val onClearComputeCache: () -> Unit = {},
    // 11-Slice Synthesis: Passwordless Auto-Codec, Air-Gap, Portal :47880, Maximizer, Daughter PC, Cache, Evolution
    val watchdogCodecState: com.example.engine.WatchdogCodecState = com.example.engine.WatchdogCodecState(),
    val airGapState: com.example.engine.AirGapAndStabilityState = com.example.engine.AirGapAndStabilityState(),
    val inferenceCacheState: com.example.engine.NetworkInferenceCacheState = com.example.engine.NetworkInferenceCacheState(),
    val daughterTunnelState: com.example.engine.DaughterTunnelState = com.example.engine.DaughterTunnelState(),
    val homeMaximizerState: com.example.engine.HomeMaximizerState = com.example.engine.HomeMaximizerState(),
    val evolutionState: com.example.engine.LoadOrderAndEvolutionState = com.example.engine.LoadOrderAndEvolutionState(),
    val portal47880Running: Boolean = false,
    val onToggleAirGap: () -> Unit = {},
    val onTogglePortal47880: () -> Unit = {},
    val onRunSynthesisSelfCheck: () -> Unit = {},
    val onClearCodecQuarantine: () -> Unit = {},
    val onToggleHomeAutoSync: (Boolean) -> Unit = {},
    val onToggleDaughterOwnerConsent: (Boolean) -> Unit = {},
    val onToggleDaughterPeerConsent: (Boolean) -> Unit = {},
    val onRollbackEvolutionSnapshot: (String) -> Unit = {},
    val onClearEvolutionCircuitBreaker: () -> Unit = {},
    val onOpenVaultImport: () -> Unit = {},
    // Calien Beacon Matrix multi-node horizontal cascading sync (zero toll, zero extraction)
    val calienMatrixState: com.example.engine.CalienMatrixState = com.example.engine.CalienMatrixState(),
    val onStepCalienHorizon: (Double) -> Unit = {},
    val onEmitCalienBeacon: (com.example.engine.HorizonNexusKind, Double) -> Unit = { _, _ -> },
    val onBroadcastCalienSync: (Double) -> Unit = {},
    val onIngestCalienFrame: (String) -> Unit = {},
    // App Operator Knowledge & PII-guarded conceptual gradience sharing across phones/networks
    val gradienceState: com.example.engine.ConceptualGradienceState = com.example.engine.ConceptualGradienceState(),
    val onSetPersonalContextToAi: (Boolean) -> Unit = {},
    val onSetMeshGradienceSharing: (Boolean) -> Unit = {},
    val onShareGradienceNow: (String) -> Unit = {},
    // Compact Gene Exchange (opt_in_send ∧ staged_receive ∧ approve_merge), Live UI Tuner & Overseer Auto-Tune
    val geneExchangeState: com.example.engine.GeneExchangeState = com.example.engine.GeneExchangeState(),
    val onToggleGeneShareOptIn: (String, Boolean) -> Unit = { _, _ -> },
    val onSendOptInGene: (String) -> Unit = {},
    val onStageGeneFrame: (String) -> Unit = {},
    val onApproveStagedGene: (String) -> Unit = {},
    val onDismissStagedGene: (String) -> Unit = {},
    val onRollbackGeneMerge: () -> Unit = {},
    val onRecordGeneTrial: (String, com.example.engine.GeneOutcome) -> Unit = { _, _ -> },
    val uiManifest: com.example.engine.UiManifest = com.example.engine.UiManifest(),
    val onUpdateLiveUi: (String, String) -> Unit = { _, _ -> },
    val onResetLiveUi: () -> Unit = {},
    val onOpenCommandTerminal: () -> Unit = {},
    val overseerTuneProfile: com.example.engine.OverseerTuneProfile = com.example.engine.OverseerTuneProfile(),
    val overseerTuneProposal: com.example.engine.OverseerTuneProposal? = null,
    val onSampleOverseerTune: () -> Unit = {},
    val onApplyOverseerTune: () -> Unit = {},
    val onRevertOverseerTune: () -> Unit = {},
    val onToggleOverseerAutoSample: (Boolean) -> Unit = {},
    // Freewifi Auto-Hone, Auto-Connect & Auto-Setup
    val freeWifiAutoHone: com.example.engine.FreeWifiAutoHoneState = com.example.engine.FreeWifiAutoHoneState(),
    val onToggleFreeWifiAutoHone: (Boolean) -> Unit = {},
    val onToggleFreeWifiAutoConnect: (Boolean) -> Unit = {},
    val onFreeWifiHoneNow: () -> Unit = {},
    val onAutoSetupFreeWifi: () -> Unit = {}
)
