package com.example.ui.components

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Calculate
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SecondaryScrollableTabRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.engine.AcousticBand
import com.example.engine.AcousticModemState
import com.example.engine.BlackboardEntry
import com.example.engine.DistanceLabState
import com.example.engine.EmergentSpeakConfig
import com.example.engine.FieldSensorSnapshot
import com.example.engine.MathResult
import com.example.engine.MmprojVisionSlot
import com.example.engine.OfflineMathEngine
import com.example.engine.RamTelemetry
import com.example.engine.RelayDistancePreset
import com.example.engine.SelfTuningState
import com.example.engine.TankTuningProfile
import com.example.engine.ThermalThrottleProfile
import com.example.engine.VoiceChannelState
import com.example.engine.VoiceModPreset
import com.example.engine.VoicePersonaChannel
import com.example.forge.AttachedImageSummary
import com.example.forge.GrantedFolderState
import com.example.forge.VisualCategory
import com.example.forge.VisualMatch
import com.example.forge.VisualSignature
import com.example.forge.VisualSpecimen
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalRoleAccents
import java.util.Locale
import kotlin.math.roundToInt

enum class CommandDeckTab(val label: String) {
    HUB("Hub"),
    RING_MESH("Ring Mesh"),
    COMMS("Comms"),
    GLOBE("Globe"),
    DISTANCE_LAB("Resonance"),
    VISUAL_LAB("Photo Lab"),
    MATH_LAB("Math"),
    VOICE_TUNER("Voice")
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CommandDeckSheet(
    initialTab: CommandDeckTab,
    modelCount: Int,
    messageCount: Int,
    engramCount: Int,
    projectCount: Int,
    iterationCount: Int,
    mmprojSlot: MmprojVisionSlot?,
    ramTelemetry: RamTelemetry,
    selfTuning: SelfTuningState,
    voiceState: VoiceChannelState,
    visualSpecimens: List<VisualSpecimen>,
    labImage: AttachedImageSummary?,
    labSignature: VisualSignature?,
    labMatches: List<VisualMatch>,
    onDismiss: () -> Unit,
    onNavigateRoute: (String) -> Unit,
    onOpenExport: () -> Unit,
    onSelectTuningProfile: (TankTuningProfile) -> Unit,
    onToggleAutoTune: (Boolean) -> Unit,
    onApplyTuneToModels: () -> Unit,
    onPickLabImage: (Uri) -> Unit,
    onTeachSpecimen: (label: String, category: VisualCategory, notes: String) -> Unit,
    onDeleteSpecimen: (String) -> Unit,
    onSendToChat: (String) -> Unit,
    onSelectVoicePreset: (VoiceModPreset) -> Unit,
    onSelectVoiceChannel: (VoicePersonaChannel) -> Unit,
    onSelectSystemVoice: (String) -> Unit = {},
    onSetVoicePitch: (Float) -> Unit,
    onSetVoiceRate: (Float) -> Unit,
    onToggleVoiceAutoTune: (Boolean) -> Unit,
    onToggleVoiceAutoSpeak: () -> Unit,
    onToggleAmbientHum: () -> Unit,
    onTestVoice: () -> Unit,
    distanceLab: DistanceLabState = DistanceLabState(),
    fieldSensors: FieldSensorSnapshot = FieldSensorSnapshot(),
    thermalProfile: ThermalThrottleProfile = ThermalThrottleProfile(),
    blackboard: List<BlackboardEntry> = emptyList(),
    emergentSpeak: EmergentSpeakConfig = EmergentSpeakConfig(),
    grantedFolder: GrantedFolderState = GrantedFolderState(),
    liveActivityLog: List<String> = emptyList(),
    onStepSwarm: () -> Unit = {},
    onDivergeSwarm: () -> Unit = {},
    onSetSwarmK: (Float) -> Unit = {},
    onPerturbPair: (String, Float, Float, String?) -> Unit = { _, _, _, _ -> },
    onSelectRelayPreset: (RelayDistancePreset) -> Unit = {},
    onSendRelay: (String, String, String) -> Unit = { _, _, _ -> },
    onToggleCymatics: (Boolean) -> Unit = {},
    onToggleSensors: (Boolean) -> Unit = {},
    onToggleEmergentSpeak: (Boolean) -> Unit = {},
    onTogglePushAlerts: (Boolean) -> Unit = {},
    onTestNotification: () -> Unit = {},
    onGrantFolder: (Uri) -> Unit = {},
    onClearBlackboard: () -> Unit = {},
    acousticModem: AcousticModemState = AcousticModemState(),
    onSelectAcousticBand: (AcousticBand) -> Unit = {},
    onTransmitAcoustic: (String) -> Unit = {},
    onToggleAcousticListen: () -> Unit = {},
    nexusState: com.example.engine.NexusState = com.example.engine.NexusState(),
    onToggleNexusAuto: (Boolean) -> Unit = {},
    onRunNexusPulse: () -> Unit = {},
    onImportFootprintUri: (Uri) -> Unit = {},
    meshState: com.example.engine.OfflineMeshState = com.example.engine.OfflineMeshState(),
    onToggleLanMesh: () -> Unit = {},
    onBroadcastMeshPulse: (String) -> Unit = {},
    onImportMeshRelayUri: (Uri) -> Unit = {},
    hardwareTelemetry: com.example.engine.HardwareMeshSnapshot = com.example.engine.HardwareMeshSnapshot(),
    contextSpine: com.example.engine.PersistentContextSpine = com.example.engine.PersistentContextSpine(),
    freedomState: com.example.engine.FreedomSubstrateState = com.example.engine.FreedomSubstrateState(),
    onSelectFreedomMode: (com.example.engine.FreedomMode) -> Unit = {},
    onToggleFreedomCoupling: (Boolean) -> Unit = {},
    onSetFreedomGain: (Float) -> Unit = {},
    onSetMaxDepth: (Int) -> Unit = {},
    onSetRelayPassphrase: (String) -> Unit = {},
    onToggleWaterMemory: (Boolean) -> Unit = {},
    onSetWaterTauSec: (Float) -> Unit = {},
    onEvictKvCache: () -> Unit = {},
    onApplyFreedomToModels: () -> Unit = {},
    autoTuneProfile: com.example.engine.DeviceAutoTuneProfile? = null,
    customEquations: com.example.engine.CustomTuningEquations = com.example.engine.CustomTuningEquations(),
    ramPressure: Float = 0.35f,
    coherence: Float = 0.72f,
    allowExtendedResponses: Boolean = false,
    onToggleExtendedResponses: (Boolean) -> Unit = {},
    onApplyRolePreset: (com.example.engine.RoleTuningPreset) -> Unit = {},
    onSaveCustomEquations: (com.example.engine.CustomTuningEquations) -> Unit = {},
    onResetCustomEquations: () -> Unit = {},
    onToggleGps: () -> Unit = {},
    onRefreshBluetooth: () -> Unit = {},
    commsState: com.example.engine.OfflineCommsState = com.example.engine.OfflineCommsState(),
    onUpdateLocalCommsName: (String) -> Unit = {},
    onSaveOptionalProfile: (OptionalProfileUpdate) -> Unit = {},
    onPickLocalAvatarUri: (Uri) -> Unit = {},
    onPickLocalAvatarCamera: (android.graphics.Bitmap) -> Unit = {},
    onPickLocalBannerUri: (Uri) -> Unit = {},
    onPickLocalBannerCamera: (android.graphics.Bitmap) -> Unit = {},
    onClearLocalBanner: () -> Unit = {},
    onDropGpsPin: () -> Unit = {},
    onClearGpsTrail: () -> Unit = {},
    onToggleSameAreaOnly: (Boolean) -> Unit = {},
    onPingNearby: () -> Unit = {},
    onAcceptFriendRequest: (String) -> Unit = {},
    onDeclineFriendRequest: (String) -> Unit = {},
    onShareCommsInvite: () -> Unit = {},
    onAddFriendManual: (String, String, String) -> Unit = { _, _, _ -> },
    onAddFriendFromPeer: (com.example.engine.MeshPeer) -> Unit = {},
    onPickFriendAvatarUri: (String, Uri) -> Unit = { _, _ -> },
    onRemoveFriend: (String) -> Unit = {},
    onSelectFriend: (String) -> Unit = {},
    onSendCommsText: (String) -> Unit = {},
    onSendCommsTalkRing: () -> Unit = {},
    onSendCommsVideoLink: () -> Unit = {},
    onOpenVideoLink: (String) -> Unit = {},
    ringState: com.example.engine.PeerRingState = com.example.engine.PeerRingState(),
    onToggleRingShareCompute: (Boolean) -> Unit = {},
    onToggleRingShareMirror: (Boolean) -> Unit = {},
    onBroadcastRingMirrorPulse: () -> Unit = {},
    onDispatchRingTask: (com.example.engine.RingTaskKind, String) -> Unit = { _, _ -> },
    onClearRingTasks: () -> Unit = {},
    onSaveVideoRoomUrl: (String) -> Unit = {},
    onAddRingMirrorAsFriend: (com.example.engine.RingMirrorSnapshot) -> Unit = {},
    neighborWifiState: com.example.engine.NeighborWifiState = com.example.engine.NeighborWifiState(),
    onToggleHotspot: () -> Unit = {},
    onToggleUdp47801: () -> Unit = {},
    onBroadcast47801: () -> Unit = {},
    onOpenTetheringSettings: () -> Unit = {},
    onToggleGuestIsolation: (Boolean) -> Unit = {},
    onQueueStoreForward: (String) -> Unit = {},
    onFlushStoreForward: () -> Unit = {},
    onClearStoreForward: () -> Unit = {},
    onExportWireGuard: () -> Unit = {},
    onExportYggdrasil: () -> Unit = {},
    overseerState: com.example.engine.UpgradeOverseerState = com.example.engine.UpgradeOverseerState(),
    onApplyStagedUpgrade: () -> Unit = {},
    onDiscardStagedUpgrade: () -> Unit = {},
    onAskLocalGgufOverseer: () -> Unit = {},
    onPinStableBaseline: () -> Unit = {},
    onRollbackBaseline: () -> Unit = {},
    rtcState: com.example.engine.MeshRtcCallState = com.example.engine.MeshRtcCallState(),
    localVideoTrack: org.webrtc.VideoTrack? = null,
    remoteVideoTrack: org.webrtc.VideoTrack? = null,
    eglBaseContextProvider: () -> org.webrtc.EglBase.Context? = { null },
    onStartRtcCall: (String, String, String, Boolean) -> Unit = { _, _, _, _ -> },
    onAcceptRtcCall: () -> Unit = {},
    onRejectRtcCall: () -> Unit = {},
    onHangUpRtcCall: () -> Unit = {},
    onResetRtcCall: () -> Unit = {},
    onToggleRtcMic: () -> Unit = {},
    onToggleRtcVideo: () -> Unit = {},
    onFlipRtcCamera: () -> Unit = {},
    onToggleRtcSpeaker: () -> Unit = {},
    onSendRtcDataMessage: (String) -> Unit = {},
    onSelectRtcTransportMode: (com.example.engine.QuantumTransportMode) -> Unit = {},
    onSetRtcSelfHostedStun: (String) -> Unit = {},
    onImportRtcManualSdp: (String) -> Unit = {},
    onRefreshRtcOverlays: () -> Unit = {},
    onToggleCommsVoiceInput: () -> Unit = {},
    onSendCommsPhotoUri: (Uri, String) -> Unit = { _, _ -> },
    onSendCommsCameraBitmap: (android.graphics.Bitmap, String) -> Unit = { _, _ -> },
    onShareCommsMediaFile: (String) -> Unit = {},
    onAddPlannerItem: (String, String, Int) -> Unit = { _, _, _ -> },
    onCyclePlannerStatus: (String) -> Unit = {},
    onDeletePlannerItem: (String) -> Unit = {},
    onRunLocalSelfCheck: () -> Unit = {},
    onImportUpdateBundleUri: (Uri) -> Unit = {},
    onExportUpdateBundle: () -> Unit = {},
    ecosystemBundle: EcosystemUiBundle = EcosystemUiBundle(),
    onNotify: (String) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedTabIndex by remember(initialTab) { mutableIntStateOf(initialTab.ordinal) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.94f)
                .imePadding()
                .navigationBarsPadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("LocalForge Command Deck", style = MaterialTheme.typography.titleLarge)
                MetricPill(
                    text = "${ramTelemetry.availableMb} MB free",
                    accent = LocalRoleAccents.current.custom
                )
            }

            SecondaryScrollableTabRow(
                selectedTabIndex = selectedTabIndex,
                edgePadding = 12.dp
            ) {
                CommandDeckTab.entries.forEachIndexed { idx, tab ->
                    Tab(
                        selected = selectedTabIndex == idx,
                        onClick = { selectedTabIndex = idx },
                        text = { Text(tab.label, maxLines = 1, softWrap = false) },
                        modifier = Modifier.testTag("deck_tab_${tab.name.lowercase()}")
                    )
                }
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
            when (CommandDeckTab.entries[selectedTabIndex]) {
                CommandDeckTab.HUB -> HubOverviewPane(
                    modelCount = modelCount,
                    messageCount = messageCount,
                    engramCount = engramCount,
                    projectCount = projectCount,
                    iterationCount = iterationCount,
                    specimenCount = visualSpecimens.size,
                    mmprojSlot = mmprojSlot,
                    selfTuning = selfTuning,
                    autoTuneProfile = autoTuneProfile,
                    customEquations = customEquations,
                    ramPressure = ramPressure,
                    thermalLevel = thermalProfile.level,
                    coherence = coherence,
                    allowExtendedResponses = allowExtendedResponses,
                    onToggleExtendedResponses = onToggleExtendedResponses,
                    onApplyRolePreset = onApplyRolePreset,
                    onSaveCustomEquations = onSaveCustomEquations,
                    onResetCustomEquations = onResetCustomEquations,
                    onSelectTab = { selectedTabIndex = it.ordinal },
                    onNavigateRoute = {
                        onNavigateRoute(it)
                        onDismiss()
                    },
                    onOpenExport = {
                        onDismiss()
                        onOpenExport()
                    },
                    onSelectTuningProfile = onSelectTuningProfile,
                    onToggleAutoTune = onToggleAutoTune,
                    onApplyTuneToModels = onApplyTuneToModels
                )

                CommandDeckTab.RING_MESH -> PeerRingMeshPane(
                    ringState = ringState,
                    meshState = meshState,
                    localDisplayName = commsState.localDisplayName,
                    localCoarseGeohash = hardwareTelemetry.coarseGeohash(),
                    postureLabel = freedomState.controls.mode.label,
                    swarmOrderR = distanceLab.swarm.orderR,
                    ramTelemetry = ramTelemetry,
                    thermalProfile = thermalProfile,
                    onToggleLanMesh = onToggleLanMesh,
                    onToggleShareCompute = onToggleRingShareCompute,
                    onToggleShareMirror = onToggleRingShareMirror,
                    onBroadcastMirrorPulse = onBroadcastRingMirrorPulse,
                    onDispatchTask = onDispatchRingTask,
                    onClearTasks = onClearRingTasks,
                    onSaveVideoRoomUrl = onSaveVideoRoomUrl,
                    onOpenVideoUrl = onOpenVideoLink,
                    onAddMirrorAsFriend = onAddRingMirrorAsFriend,
                    onOpenCommsTab = { selectedTabIndex = CommandDeckTab.COMMS.ordinal },
                    neighborWifiState = neighborWifiState,
                    onToggleHotspot = onToggleHotspot,
                    onToggleUdp47801 = onToggleUdp47801,
                    onBroadcast47801 = onBroadcast47801,
                    onOpenTetheringSettings = onOpenTetheringSettings,
                    onToggleGuestIsolation = onToggleGuestIsolation,
                    onQueueStoreForward = onQueueStoreForward,
                    onFlushStoreForward = onFlushStoreForward,
                    onClearStoreForward = onClearStoreForward,
                    onExportWireGuard = onExportWireGuard,
                    onExportYggdrasil = onExportYggdrasil,
                    freeWifiAutoHone = ecosystemBundle.freeWifiAutoHone,
                    onToggleAutoHone = ecosystemBundle.onToggleFreeWifiAutoHone,
                    onToggleAutoConnect = ecosystemBundle.onToggleFreeWifiAutoConnect,
                    onHoneNow = ecosystemBundle.onFreeWifiHoneNow,
                    onAutoSetupFreeWifi = ecosystemBundle.onAutoSetupFreeWifi,
                    rtcState = rtcState,
                    localVideoTrack = localVideoTrack,
                    remoteVideoTrack = remoteVideoTrack,
                    eglBaseContextProvider = eglBaseContextProvider,
                    onStartRtcCall = onStartRtcCall,
                    onAcceptRtcCall = onAcceptRtcCall,
                    onRejectRtcCall = onRejectRtcCall,
                    onHangUpRtcCall = onHangUpRtcCall,
                    onResetRtcCall = onResetRtcCall,
                    onToggleRtcMic = onToggleRtcMic,
                    onToggleRtcVideo = onToggleRtcVideo,
                    onFlipRtcCamera = onFlipRtcCamera,
                    onToggleRtcSpeaker = onToggleRtcSpeaker,
                    onSendRtcDataMessage = onSendRtcDataMessage,
                    onSelectRtcTransportMode = onSelectRtcTransportMode,
                    onSetRtcSelfHostedStun = onSetRtcSelfHostedStun,
                    onImportRtcManualSdp = onImportRtcManualSdp,
                    onRefreshRtcOverlays = onRefreshRtcOverlays,
                    onNotify = onNotify
                )

                CommandDeckTab.GLOBE -> NexusGlobePane(
                    ramTelemetry = ramTelemetry,
                    thermalProfile = thermalProfile,
                    sensors = fieldSensors,
                    hardwareTelemetry = hardwareTelemetry,
                    meshState = meshState,
                    acousticModem = acousticModem,
                    nexusState = nexusState,
                    contextSpine = contextSpine,
                    swarmOrderR = distanceLab.swarm.orderR,
                    freedomState = freedomState,
                    onSelectFreedomMode = onSelectFreedomMode,
                    onToggleFreedomCoupling = onToggleFreedomCoupling,
                    onSetFreedomGain = onSetFreedomGain,
                    onSetMaxDepth = onSetMaxDepth,
                    onSetRelayPassphrase = onSetRelayPassphrase,
                    onToggleWaterMemory = onToggleWaterMemory,
                    onSetWaterTauSec = onSetWaterTauSec,
                    onEvictKvCache = onEvictKvCache,
                    onApplyFreedomToModels = onApplyFreedomToModels,
                    onBroadcastNeighborlyPulse = onBroadcastMeshPulse,
                    onOpenResonanceTab = { selectedTabIndex = CommandDeckTab.DISTANCE_LAB.ordinal },
                    onOpenCommsTab = { selectedTabIndex = CommandDeckTab.COMMS.ordinal },
                    onDropGpsPin = onDropGpsPin,
                    onClearGpsTrail = onClearGpsTrail,
                    neighborWifiState = neighborWifiState,
                    friends = commsState.friends,
                    ecosystemBundle = ecosystemBundle
                )

                CommandDeckTab.COMMS -> OfflineCommsPane(
                    commsState = commsState,
                    meshState = meshState,
                    localCoarseGeohash = hardwareTelemetry.coarseGeohash(),
                    isListeningVoice = voiceState.isListening,
                    onUpdateLocalName = onUpdateLocalCommsName,
                    onSaveOptionalProfile = onSaveOptionalProfile,
                    onPickLocalAvatarUri = onPickLocalAvatarUri,
                    onPickLocalAvatarCamera = onPickLocalAvatarCamera,
                    onPickLocalBannerUri = onPickLocalBannerUri,
                    onPickLocalBannerCamera = onPickLocalBannerCamera,
                    onClearLocalBanner = onClearLocalBanner,
                    onToggleSameAreaOnly = onToggleSameAreaOnly,
                    onToggleLanMesh = onToggleLanMesh,
                    onPingNearby = onPingNearby,
                    onAcceptFriendRequest = onAcceptFriendRequest,
                    onDeclineFriendRequest = onDeclineFriendRequest,
                    onShareInvite = onShareCommsInvite,
                    onImportRelayUri = onImportMeshRelayUri,
                    onAddFriendManual = onAddFriendManual,
                    onAddFriendFromPeer = onAddFriendFromPeer,
                    onPickFriendAvatarUri = onPickFriendAvatarUri,
                    onRemoveFriend = onRemoveFriend,
                    onSelectFriend = onSelectFriend,
                    onSendText = onSendCommsText,
                    onSendTalkRing = onSendCommsTalkRing,
                    onSendVideoLink = onSendCommsVideoLink,
                    onOpenVideoLink = onOpenVideoLink,
                    onToggleVoiceInput = onToggleCommsVoiceInput,
                    onSendPhotoUri = onSendCommsPhotoUri,
                    onSendCameraBitmap = onSendCommsCameraBitmap,
                    onShareMediaFile = onShareCommsMediaFile,
                    onAddPlannerItem = onAddPlannerItem,
                    onCyclePlannerStatus = onCyclePlannerStatus,
                    onDeletePlannerItem = onDeletePlannerItem,
                    onAskLocalModelToPlan = { goal ->
                        onSendToChat("Draft a concise numbered action plan for this goal inside Nexus Project: $goal")
                        onDismiss()
                    },
                    onRunLocalSelfCheck = onRunLocalSelfCheck,
                    onImportUpdateBundleUri = onImportUpdateBundleUri,
                    onExportUpdateBundle = onExportUpdateBundle,
                    overseerState = overseerState,
                    onApplyStagedUpgrade = onApplyStagedUpgrade,
                    onDiscardStagedUpgrade = onDiscardStagedUpgrade,
                    onAskLocalGgufOverseer = onAskLocalGgufOverseer,
                    onPinStableBaseline = onPinStableBaseline,
                    onRollbackBaseline = onRollbackBaseline,
                    neighborPeers = neighborWifiState.peers,
                    rtcState = rtcState,
                    localVideoTrack = localVideoTrack,
                    remoteVideoTrack = remoteVideoTrack,
                    eglBaseContextProvider = eglBaseContextProvider,
                    onStartRtcCall = onStartRtcCall,
                    onAcceptRtcCall = onAcceptRtcCall,
                    onRejectRtcCall = onRejectRtcCall,
                    onHangUpRtcCall = onHangUpRtcCall,
                    onResetRtcCall = onResetRtcCall,
                    onToggleRtcMic = onToggleRtcMic,
                    onToggleRtcVideo = onToggleRtcVideo,
                    onFlipRtcCamera = onFlipRtcCamera,
                    onToggleRtcSpeaker = onToggleRtcSpeaker,
                    onSendRtcDataMessage = onSendRtcDataMessage,
                    onSelectRtcTransportMode = onSelectRtcTransportMode,
                    onSetRtcSelfHostedStun = onSetRtcSelfHostedStun,
                    onImportRtcManualSdp = onImportRtcManualSdp,
                    onRefreshRtcOverlays = onRefreshRtcOverlays,
                    ecosystemBundle = ecosystemBundle,
                    onNotify = onNotify
                )

                CommandDeckTab.DISTANCE_LAB -> ResonanceLabPane(
                    distanceLab = distanceLab,
                    sensors = fieldSensors,
                    thermalProfile = thermalProfile,
                    blackboard = blackboard,
                    emergentSpeak = emergentSpeak,
                    grantedFolder = grantedFolder,
                    liveActivityLog = liveActivityLog,
                    onStepSwarm = onStepSwarm,
                    onDivergeSwarm = onDivergeSwarm,
                    onSetSwarmK = onSetSwarmK,
                    onPerturbPair = onPerturbPair,
                    onSelectRelayPreset = onSelectRelayPreset,
                    onSendRelay = onSendRelay,
                    onToggleCymatics = onToggleCymatics,
                    onToggleSensors = onToggleSensors,
                    onToggleEmergentSpeak = onToggleEmergentSpeak,
                    onTogglePushAlerts = onTogglePushAlerts,
                    onTestNotification = onTestNotification,
                    onGrantFolder = onGrantFolder,
                    onClearBlackboard = onClearBlackboard,
                    acousticModem = acousticModem,
                    onSelectAcousticBand = onSelectAcousticBand,
                    onTransmitAcoustic = onTransmitAcoustic,
                    onToggleAcousticListen = onToggleAcousticListen,
                    nexusState = nexusState,
                    onToggleNexusAuto = onToggleNexusAuto,
                    onRunNexusPulse = onRunNexusPulse,
                    onImportFootprintUri = onImportFootprintUri,
                    meshState = meshState,
                    onToggleLanMesh = onToggleLanMesh,
                    onBroadcastMeshPulse = onBroadcastMeshPulse,
                    onImportMeshRelayUri = onImportMeshRelayUri,
                    hardwareTelemetry = hardwareTelemetry,
                    contextSpine = contextSpine,
                    onToggleGps = onToggleGps,
                    onRefreshBluetooth = onRefreshBluetooth,
                    onNotify = onNotify
                )

                CommandDeckTab.VISUAL_LAB -> VisualLabPane(
                    specimens = visualSpecimens,
                    labImage = labImage,
                    labSignature = labSignature,
                    labMatches = labMatches,
                    onPickLabImage = onPickLabImage,
                    onTeachSpecimen = onTeachSpecimen,
                    onDeleteSpecimen = onDeleteSpecimen,
                    onSendReportToChat = { report ->
                        onSendToChat(report)
                        onDismiss()
                    }
                )

                CommandDeckTab.MATH_LAB -> MathLabPane(
                    onSendToChat = { text ->
                        onSendToChat(text)
                        onDismiss()
                    },
                    onNotify = onNotify
                )

                CommandDeckTab.VOICE_TUNER -> VoiceTunerPane(
                    voiceState = voiceState,
                    onSelectVoicePreset = onSelectVoicePreset,
                    onSelectVoiceChannel = onSelectVoiceChannel,
                    onSelectSystemVoice = onSelectSystemVoice,
                    onSetVoicePitch = onSetVoicePitch,
                    onSetVoiceRate = onSetVoiceRate,
                    onToggleVoiceAutoTune = onToggleVoiceAutoTune,
                    onToggleVoiceAutoSpeak = onToggleVoiceAutoSpeak,
                    onToggleAmbientHum = onToggleAmbientHum,
                    onTestVoice = onTestVoice
                )
            }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HubOverviewPane(
    modelCount: Int,
    messageCount: Int,
    engramCount: Int,
    projectCount: Int,
    iterationCount: Int,
    specimenCount: Int,
    mmprojSlot: MmprojVisionSlot?,
    selfTuning: SelfTuningState,
    autoTuneProfile: com.example.engine.DeviceAutoTuneProfile?,
    customEquations: com.example.engine.CustomTuningEquations,
    ramPressure: Float,
    thermalLevel: com.example.engine.ThermalLevel,
    coherence: Float,
    allowExtendedResponses: Boolean,
    onToggleExtendedResponses: (Boolean) -> Unit,
    onApplyRolePreset: (com.example.engine.RoleTuningPreset) -> Unit,
    onSaveCustomEquations: (com.example.engine.CustomTuningEquations) -> Unit,
    onResetCustomEquations: () -> Unit,
    onSelectTab: (CommandDeckTab) -> Unit,
    onNavigateRoute: (String) -> Unit,
    onOpenExport: () -> Unit,
    onSelectTuningProfile: (TankTuningProfile) -> Unit,
    onToggleAutoTune: (Boolean) -> Unit,
    onApplyTuneToModels: () -> Unit
) {
    val accents = LocalRoleAccents.current
    LazyColumn(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text(
                text = "CONNECTED SUBSYSTEMS",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(6.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    HubTile(
                        title = "Router Chat",
                        subtitle = "$messageCount msgs · Text/PDF/Video",
                        icon = Icons.Filled.Forum,
                        accent = accents.main,
                        onClick = { onNavigateRoute("router_chat") },
                        modifier = Modifier.weight(1f).testTag("hub_tile_router")
                    )
                    HubTile(
                        title = "App Forge",
                        subtitle = "$projectCount apps · Toroidal Slicer",
                        icon = Icons.Filled.Build,
                        accent = accents.coder,
                        onClick = { onNavigateRoute("app_forge") },
                        modifier = Modifier.weight(1f).testTag("hub_tile_forge")
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    HubTile(
                        title = "Engrams & NCM",
                        subtitle = "$engramCount memories · Harmony",
                        icon = Icons.Filled.Timeline,
                        accent = accents.reasoning,
                        onClick = { onNavigateRoute("engrams") },
                        modifier = Modifier.weight(1f).testTag("hub_tile_engrams")
                    )
                    HubTile(
                        title = "Vault & mmproj",
                        subtitle = "$modelCount GGUFs · ${if (mmprojSlot != null) "mmproj set" else "no mmproj"}",
                        icon = Icons.Filled.Memory,
                        accent = accents.custom,
                        onClick = { onNavigateRoute("gguf_vault") },
                        modifier = Modifier.weight(1f).testTag("hub_tile_vault")
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    HubTile(
                        title = "Photo Lab",
                        subtitle = "$specimenCount taught · Plant ID",
                        icon = Icons.Filled.CameraAlt,
                        accent = accents.custom,
                        onClick = { onSelectTab(CommandDeckTab.VISUAL_LAB) },
                        modifier = Modifier.weight(1f).testTag("hub_tile_photo_lab")
                    )
                    HubTile(
                        title = "Math Engine",
                        subtitle = "Algebra · Calc · Physics",
                        icon = Icons.Filled.Calculate,
                        accent = accents.main,
                        onClick = { onSelectTab(CommandDeckTab.MATH_LAB) },
                        modifier = Modifier.weight(1f).testTag("hub_tile_math")
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    HubTile(
                        title = "Voice Tuner",
                        subtitle = "Pitch · Rate · 60Hz Hum",
                        icon = Icons.Filled.GraphicEq,
                        accent = accents.reasoning,
                        onClick = { onSelectTab(CommandDeckTab.VOICE_TUNER) },
                        modifier = Modifier.weight(1f).testTag("hub_tile_voice")
                    )
                    HubTile(
                        title = "Export & Versions",
                        subtitle = "$iterationCount snapshots · ZIP",
                        icon = Icons.Filled.SaveAlt,
                        accent = accents.coder,
                        onClick = onOpenExport,
                        modifier = Modifier.weight(1f).testTag("hub_tile_export")
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    HubTile(
                        title = "Globe & Radar",
                        subtitle = "Live Map · Freedom · GPS",
                        icon = Icons.Filled.Visibility,
                        accent = accents.coder,
                        onClick = { onSelectTab(CommandDeckTab.GLOBE) },
                        modifier = Modifier.weight(1f).testTag("hub_tile_globe")
                    )
                    HubTile(
                        title = "Friends & Comms",
                        subtitle = "Area · Photo · Plan · Update",
                        icon = Icons.Filled.Forum,
                        accent = accents.custom,
                        onClick = { onSelectTab(CommandDeckTab.COMMS) },
                        modifier = Modifier.weight(1f).testTag("hub_tile_comms")
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    HubTile(
                        title = "Ring Mesh",
                        subtitle = "Equal Peers · Compute · Mirror",
                        icon = Icons.Filled.AutoAwesome,
                        accent = accents.custom,
                        onClick = { onSelectTab(CommandDeckTab.RING_MESH) },
                        modifier = Modifier.weight(1f).testTag("hub_tile_ring_mesh")
                    )
                    HubTile(
                        title = "Resonance & Mesh",
                        subtitle = "LAN · Audio · Files · Nexus",
                        icon = Icons.Filled.Bolt,
                        accent = accents.reasoning,
                        onClick = { onSelectTab(CommandDeckTab.DISTANCE_LAB) },
                        modifier = Modifier.weight(1f).testTag("hub_tile_resonance")
                    )
                }
            }
        }

        item {
            HubTuningAndPresetsCard(
                autoTuneProfile = autoTuneProfile,
                customEquations = customEquations,
                ramPressure = ramPressure,
                thermalLevel = thermalLevel,
                avgTokPerSec = selfTuning.avgTokensPerSec,
                coherence = coherence,
                allowExtendedResponses = allowExtendedResponses,
                onToggleExtendedResponses = onToggleExtendedResponses,
                onApplyRolePreset = onApplyRolePreset,
                onSaveCustomEquations = onSaveCustomEquations,
                onResetCustomEquations = onResetCustomEquations
            )
        }

        // Recursive Self-Tuning Tank Power Harness
        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, accents.coder.copy(alpha = 0.4f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Filled.Speed, contentDescription = null, tint = accents.coder, modifier = Modifier.size(18.dp))
                            Text("RECURSIVE SELF-TUNING TANK", style = MaterialTheme.typography.labelMedium, color = accents.coder)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Auto", style = MaterialTheme.typography.labelSmall)
                            Switch(
                                checked = selfTuning.autoTuneEnabled,
                                onCheckedChange = onToggleAutoTune,
                                modifier = Modifier.testTag("tank_auto_tune_switch")
                            )
                        }
                    }

                    Text(
                        text = selfTuning.lastActionNote,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        TankTuningProfile.entries.forEach { profile ->
                            FilterChip(
                                selected = selfTuning.profile == profile,
                                onClick = { onSelectTuningProfile(profile) },
                                label = { Text(profile.label, style = MaterialTheme.typography.labelSmall) },
                                modifier = Modifier.testTag("tank_profile_${profile.key}")
                            )
                        }
                    }

                    Button(
                        onClick = onApplyTuneToModels,
                        modifier = Modifier.fillMaxWidth().testTag("tank_apply_tune_button")
                    ) {
                        Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Apply ${selfTuning.profile.label} to Installed GGUFs")
                    }
                }
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun HubTile(
    title: String,
    subtitle: String,
    icon: ImageVector,
    accent: androidx.compose.ui.graphics.Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.35f)),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Icon(icon, contentDescription = title, tint = accent, modifier = Modifier.size(20.dp))
            Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VisualLabPane(
    specimens: List<VisualSpecimen>,
    labImage: AttachedImageSummary?,
    labSignature: VisualSignature?,
    labMatches: List<VisualMatch>,
    onPickLabImage: (Uri) -> Unit,
    onTeachSpecimen: (label: String, category: VisualCategory, notes: String) -> Unit,
    onDeleteSpecimen: (String) -> Unit,
    onSendReportToChat: (String) -> Unit
) {
    val accents = LocalRoleAccents.current
    var labelInput by remember { mutableStateOf("") }
    var notesInput by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf(VisualCategory.PLANT) }

    val picker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) onPickLabImage(uri)
    }

    LazyColumn(
        modifier = Modifier.fillMaxWidth().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text(
                text = "100% offline Plant & Field Photo Learner. Pick a photo to inspect its botanical green index (ExG), texture, and match against photos you taught LocalForge. Teaching saves to your local library + evolves an Engram.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                modifier = Modifier.fillMaxWidth().testTag("visual_lab_pick_photo_button")
            ) {
                Icon(Icons.Filled.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Pick Photo from Library")
            }
        }

        if (labImage != null && labSignature != null) {
            item {
                val bmp = remember(labImage.localCachePath) {
                    runCatching { BitmapFactory.decodeFile(labImage.localCachePath)?.asImageBitmap() }.getOrNull()
                }
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, accents.custom.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (bmp != null) {
                                Image(
                                    bitmap = bmp,
                                    contentDescription = labImage.displayName,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.size(64.dp).clip(RoundedCornerShape(10.dp))
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(labImage.displayName, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    "ExG ${String.format(Locale.US, "%+.2f", labSignature.excessGreenIndex)} · ${labSignature.dominantHex} · Detail ${labSignature.edgeDensity.roundToInt()}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = accents.custom
                                )
                                Text(labSignature.botanicalHint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }

                        if (labMatches.isNotEmpty()) {
                            Text("CLOSEST TAUGHT MATCHES", style = MaterialTheme.typography.labelSmall, color = accents.main)
                            labMatches.forEach { m ->
                                Text(
                                    "• ${m.specimen.label} (${m.specimen.category.label}) — ${m.similarityPercent}% match · dHash dist ${m.hashDistance}",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }

                        OutlinedTextField(
                            value = labelInput,
                            onValueChange = { labelInput = it },
                            label = { Text("Teach Label (e.g. White Oak, Aloe, 12V Relay)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("visual_lab_label_input")
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            VisualCategory.entries.forEach { cat ->
                                FilterChip(
                                    selected = selectedCategory == cat,
                                    onClick = { selectedCategory = cat },
                                    label = { Text(cat.label, style = MaterialTheme.typography.labelSmall) }
                                )
                            }
                        }
                        OutlinedTextField(
                            value = notesInput,
                            onValueChange = { notesInput = it },
                            label = { Text("Field Notes / What to Remember") },
                            minLines = 2,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            Button(
                                onClick = {
                                    if (labelInput.isNotBlank()) {
                                        onTeachSpecimen(labelInput, selectedCategory, notesInput)
                                        labelInput = ""
                                        notesInput = ""
                                    }
                                },
                                enabled = labelInput.isNotBlank(),
                                modifier = Modifier.weight(1f).testTag("visual_lab_teach_button")
                            ) {
                                Icon(Icons.Filled.School, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Teach + Engram")
                            }
                            OutlinedButton(
                                onClick = {
                                    val report = com.example.forge.VisualMemoryEngine.formatMatchReport(labImage.displayName, labSignature, labMatches)
                                    onSendReportToChat("Analyze this offline field reading and help me learn more:\n$report")
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Filled.Visibility, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Ask Model")
                            }
                        }
                    }
                }
            }
        }

        if (specimens.isNotEmpty()) {
            item {
                Text("YOUR TAUGHT VISUAL LIBRARY (${specimens.size})", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            items(specimens, key = { it.id }) { sp ->
                val tb = remember(sp.thumbnailPath) {
                    runCatching { BitmapFactory.decodeFile(sp.thumbnailPath)?.asImageBitmap() }.getOrNull()
                }
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (tb != null) {
                            Image(
                                bitmap = tb,
                                contentDescription = sp.label,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.size(44.dp).clip(RoundedCornerShape(8.dp))
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(sp.label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                            Text(
                                "${sp.category.label} · ${sp.signature.dominantHex} · ExG ${String.format(Locale.US, "%+.2f", sp.signature.excessGreenIndex)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = accents.custom
                            )
                            if (sp.notes.isNotBlank()) {
                                Text(sp.notes, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        IconButton(onClick = { onDeleteSpecimen(sp.id) }) {
                            Icon(Icons.Filled.DeleteOutline, contentDescription = "Delete specimen")
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MathLabPane(
    onSendToChat: (String) -> Unit,
    onNotify: (String) -> Unit
) {
    val context = LocalContext.current
    val accents = LocalRoleAccents.current
    var expr by remember { mutableStateOf("solve 1, -3, 2") }
    var lastResult by remember { mutableStateOf<MathResult?>(OfflineMathEngine.evaluate("solve 1, -3, 2")) }

    val presets = listOf(
        "2*(3+4)^2 + sqrt(144)",
        "solve 1, -3, 2",
        "solve 1, 2, 5",
        "diff x^3+2*x x=2",
        "integrate sin(x) 0..pi",
        "stats 4,8,15,16,23,42",
        "lorentz 0.866",
        "ohm V=12 R=4",
        "base 0xFF",
        "convert 100 f c"
    )

    LazyColumn(
        modifier = Modifier.fillMaxWidth().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text(
                text = "Deterministic offline math & physics engine — zero network, zero hallucination. Tip: you can also type @math <expr> directly in Router Chat.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = expr,
                onValueChange = { expr = it },
                label = { Text("Expression or Command") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("math_lab_input")
            )
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = { lastResult = OfflineMathEngine.evaluate(expr) },
                modifier = Modifier.fillMaxWidth().testTag("math_lab_eval_button")
            ) {
                Icon(Icons.Filled.Calculate, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Compute Locally")
            }
        }

        item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                presets.forEach { p ->
                    FilterChip(
                        selected = expr == p,
                        onClick = {
                            expr = p
                            lastResult = OfflineMathEngine.evaluate(p)
                        },
                        label = { Text(p, style = MaterialTheme.typography.labelSmall) }
                    )
                }
            }
        }

        lastResult?.let { res ->
            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (res.isError) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, if (res.isError) MaterialTheme.colorScheme.error else accents.main.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth().testTag("math_lab_result_card")
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(res.category.uppercase(Locale.US), style = MaterialTheme.typography.labelSmall, color = accents.main)
                        Text(
                            text = res.output,
                            style = MaterialTheme.typography.titleMedium.copy(fontFamily = JetBrainsMonoFontFamily)
                        )
                        if (res.details.isNotBlank()) {
                            Text(res.details, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = {
                                    ClipboardHelper.copyToClipboard(context, "Math Result", "${res.input} => ${res.output}")
                                    onNotify("Copied math result")
                                }
                            ) {
                                Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Copy")
                            }
                            FilledTonalButton(
                                onClick = { onSendToChat("@math ${res.input}") }
                            ) {
                                Text("Post to Chat")
                            }
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VoiceTunerPane(
    voiceState: VoiceChannelState,
    onSelectVoicePreset: (VoiceModPreset) -> Unit,
    onSelectVoiceChannel: (VoicePersonaChannel) -> Unit,
    onSelectSystemVoice: (String) -> Unit,
    onSetVoicePitch: (Float) -> Unit,
    onSetVoiceRate: (Float) -> Unit,
    onToggleVoiceAutoTune: (Boolean) -> Unit,
    onToggleVoiceAutoSpeak: () -> Unit,
    onToggleAmbientHum: () -> Unit,
    onTestVoice: () -> Unit
) {
    val accents = LocalRoleAccents.current
    LazyColumn(
        modifier = Modifier.fillMaxWidth().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text(
                text = "VOICE PERSONA & MODULATION",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(6.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                VoicePersonaChannel.entries.forEach { ch ->
                    FilterChip(
                        selected = voiceState.channel == ch,
                        onClick = { onSelectVoiceChannel(ch) },
                        leadingIcon = if (ch == VoicePersonaChannel.ELECTRICITY) {
                            { Icon(Icons.Filled.Bolt, contentDescription = null, modifier = Modifier.size(16.dp)) }
                        } else null,
                        label = { Text(ch.label, style = MaterialTheme.typography.labelSmall) }
                    )
                }
            }
        }

        item {
            Text("MODULATION PRESETS", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(6.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                VoiceModPreset.entries.forEach { preset ->
                    FilterChip(
                        selected = voiceState.modPreset == preset,
                        onClick = { onSelectVoicePreset(preset) },
                        label = { Text(preset.label, style = MaterialTheme.typography.labelSmall) },
                        modifier = Modifier.testTag("voice_preset_${preset.key}")
                    )
                }
            }
        }

        if (voiceState.availableVoices.isNotEmpty()) {
            item {
                Text(
                    text = "INSTALLED SYSTEM VOICES (OFFLINE-FIRST)",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    voiceState.availableVoices.forEach { voiceOpt ->
                        FilterChip(
                            selected = voiceState.selectedVoiceName == voiceOpt.name,
                            onClick = { onSelectSystemVoice(voiceOpt.name) },
                            label = { Text(voiceOpt.label, style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false) },
                            modifier = Modifier.testTag("system_voice_${voiceOpt.name.hashCode()}")
                        )
                    }
                }
            }
        }

        item {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(String.format(Locale.US, "Pitch: %.2fx", voiceState.pitch), style = MaterialTheme.typography.labelMedium)
                    Slider(
                        value = voiceState.pitch,
                        onValueChange = onSetVoicePitch,
                        valueRange = 0.55f..1.65f,
                        modifier = Modifier.testTag("voice_pitch_slider")
                    )
                    Text(String.format(Locale.US, "Speech Rate: %.2fx", voiceState.speechRate), style = MaterialTheme.typography.labelMedium)
                    Slider(
                        value = voiceState.speechRate,
                        onValueChange = onSetVoiceRate,
                        valueRange = 0.60f..1.85f,
                        modifier = Modifier.testTag("voice_rate_slider")
                    )

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Auto-Modulate with NCM Resonance", style = MaterialTheme.typography.bodySmall)
                        Switch(checked = voiceState.autoTuneWithNcm, onCheckedChange = onToggleVoiceAutoTune)
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Auto-Speak Replies", style = MaterialTheme.typography.bodySmall)
                        Switch(checked = voiceState.autoSpeakReplies, onCheckedChange = { onToggleVoiceAutoSpeak() })
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("60Hz Electricity Synth Hum", style = MaterialTheme.typography.bodySmall)
                        Switch(checked = voiceState.ambientAudioOn, onCheckedChange = { onToggleAmbientHum() })
                    }
                }
            }
        }

        item {
            Button(
                onClick = onTestVoice,
                modifier = Modifier.fillMaxWidth().testTag("voice_test_button")
            ) {
                Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Test Tuned Voice")
            }
            if (!voiceState.ttsReady) {
                Spacer(Modifier.height(6.dp))
                Text(
                    "Note: On-device Android TTS is initializing or needs an installed voice pack.",
                    style = MaterialTheme.typography.labelSmall,
                    color = accents.main
                )
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }
}
