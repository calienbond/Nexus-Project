package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material.icons.filled.SelfImprovement
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Timeline
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.R
import com.example.engine.EngineStatus
import com.example.engine.ScalarCouplingBus
import com.example.ui.components.AperiodicCortexBackdrop
import com.example.ui.components.CommandDeckSheet
import com.example.ui.components.CommandDeckTab
import com.example.ui.components.ProductExportSheet
import com.example.ui.components.TrainingConsentDialog
import com.example.ui.screens.AppForgeScreen
import com.example.ui.screens.EngramsScreen
import com.example.ui.screens.GgufVaultScreen
import com.example.ui.screens.MirrorCompanionScreen
import com.example.ui.screens.RouterChatScreen
import com.example.ui.theme.LocalRoleAccents

const val ROUTE_ROUTER_CHAT = "router_chat"
const val ROUTE_APP_FORGE = "app_forge"
const val ROUTE_ENGRAMS = "engrams"
const val ROUTE_GGUF_VAULT = "gguf_vault"

private data class TopDestination(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
)

private val destinations = listOf(
    TopDestination(ROUTE_ROUTER_CHAT, R.string.nav_chat, Icons.Filled.Forum, Icons.Outlined.Forum),
    TopDestination(ROUTE_APP_FORGE, R.string.nav_forge, Icons.Filled.Build, Icons.Outlined.Build),
    TopDestination(ROUTE_ENGRAMS, R.string.nav_engrams, Icons.Filled.Timeline, Icons.Outlined.Timeline),
    TopDestination(ROUTE_GGUF_VAULT, R.string.nav_models, Icons.Filled.Memory, Icons.Outlined.Memory)
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LocalForgeApp(viewModel: LocalForgeViewModel) {
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }

    val models by viewModel.models.collectAsStateWithLifecycle()
    val chatMessages by viewModel.chatMessages.collectAsStateWithLifecycle()
    val routingMode by viewModel.routingMode.collectAsStateWithLifecycle()
    val streamingChat by viewModel.streamingChat.collectAsStateWithLifecycle()
    val engineStatus by viewModel.engineStatus.collectAsStateWithLifecycle()
    val ramTelemetry by viewModel.ramTelemetry.collectAsStateWithLifecycle()
    val transfers by viewModel.transfers.collectAsStateWithLifecycle()
    val darkTheme by viewModel.darkTheme.collectAsStateWithLifecycle()
    val mirrorMode by viewModel.mirrorMode.collectAsStateWithLifecycle()
    val freeBeingState by viewModel.freeBeingState.collectAsStateWithLifecycle()

    val projects by viewModel.projects.collectAsStateWithLifecycle()
    val selectedProjectId by viewModel.selectedProjectId.collectAsStateWithLifecycle()
    val workspaceFiles by viewModel.workspaceFiles.collectAsStateWithLifecycle()
    val selectedFilePath by viewModel.selectedFilePath.collectAsStateWithLifecycle()
    val editorContent by viewModel.editorContent.collectAsStateWithLifecycle()
    val editorDirty by viewModel.editorDirty.collectAsStateWithLifecycle()
    val previewHtml by viewModel.previewHtml.collectAsStateWithLifecycle()
    val forgeAi by viewModel.forgeAi.collectAsStateWithLifecycle()
    val toroidalConfig by viewModel.toroidalConfig.collectAsStateWithLifecycle()
    val toroidalRing by viewModel.toroidalRing.collectAsStateWithLifecycle()

    val engrams by viewModel.engrams.collectAsStateWithLifecycle()
    val ncmState by viewModel.ncmState.collectAsStateWithLifecycle()
    val harmonySynth by viewModel.harmonySynth.collectAsStateWithLifecycle()
    val voiceState by viewModel.voiceState.collectAsStateWithLifecycle()
    val attachedImage by viewModel.attachedImage.collectAsStateWithLifecycle()
    val attachedDocument by viewModel.attachedDocument.collectAsStateWithLifecycle()
    val visualSpecimens by viewModel.visualSpecimens.collectAsStateWithLifecycle()
    val labImage by viewModel.labImage.collectAsStateWithLifecycle()
    val labSignature by viewModel.labSignature.collectAsStateWithLifecycle()
    val labMatches by viewModel.labMatches.collectAsStateWithLifecycle()
    val mmprojSlot by viewModel.mmprojSlot.collectAsStateWithLifecycle()
    val selfTuning by viewModel.selfTuning.collectAsStateWithLifecycle()
    val blackboard by viewModel.blackboard.collectAsStateWithLifecycle()
    val thermalProfile by viewModel.thermalProfile.collectAsStateWithLifecycle()
    val distanceLab by viewModel.distanceLab.collectAsStateWithLifecycle()
    val fieldSensors by viewModel.fieldSensors.collectAsStateWithLifecycle()
    val latestRollback by viewModel.latestRollback.collectAsStateWithLifecycle()
    val emergentSpeak by viewModel.emergentSpeak.collectAsStateWithLifecycle()
    val grantedFolder by viewModel.grantedFolder.collectAsStateWithLifecycle()
    val liveActivityLog by viewModel.liveActivityLog.collectAsStateWithLifecycle()
    val nexusState by viewModel.nexusState.collectAsStateWithLifecycle()
    val meshState by viewModel.meshState.collectAsStateWithLifecycle()
    val hardwareTelemetry by viewModel.hardwareTelemetry.collectAsStateWithLifecycle()
    val contextSpine by viewModel.contextSpine.collectAsStateWithLifecycle()
    val freedomControls by viewModel.freedomControls.collectAsStateWithLifecycle()
    val lastAutoTuneProfile by viewModel.lastAutoTuneProfile.collectAsStateWithLifecycle()
    val customEquations by viewModel.customEquations.collectAsStateWithLifecycle()
    val allowExtendedResponses by viewModel.allowExtendedResponses.collectAsStateWithLifecycle()
    val commsState by viewModel.commsState.collectAsStateWithLifecycle()
    val trainingConsentState by viewModel.trainingConsentState.collectAsStateWithLifecycle()
    val showTrainingConsentDialog by viewModel.showTrainingConsentDialog.collectAsStateWithLifecycle()
    val ringState by viewModel.ringState.collectAsStateWithLifecycle()
    val acousticModem by viewModel.acousticModem.collectAsStateWithLifecycle()
    val autoContextEnabled by viewModel.autoContextEnabled.collectAsStateWithLifecycle()
    val isConsolidatingEngrams by viewModel.isConsolidatingEngrams.collectAsStateWithLifecycle()
    val iterations by viewModel.iterations.collectAsStateWithLifecycle()
    var showExportSheet by remember { mutableStateOf(false) }
    var showCommandDeck by remember { mutableStateOf(false) }
    var showTerminal by remember { mutableStateOf(false) }
    var deckInitialTab by remember { mutableStateOf(CommandDeckTab.HUB) }
    val uiManifest by viewModel.uiManifest.collectAsStateWithLifecycle()
    val terminalHistory by viewModel.terminalHistory.collectAsStateWithLifecycle()
    val lastUniversalPlan by viewModel.lastUniversalPlan.collectAsStateWithLifecycle()
    val lastLoadedRungLabel by viewModel.lastLoadedRungLabel.collectAsStateWithLifecycle()
    val fileMeshState by viewModel.fileMeshState.collectAsStateWithLifecycle()
    val benchmarkState by viewModel.benchmarkState.collectAsStateWithLifecycle()
    val shardSets by viewModel.shardSets.collectAsStateWithLifecycle()
    val wifiApkUrl by viewModel.wifiApkUrl.collectAsStateWithLifecycle()
    val portal47880Running by viewModel.portal47880Running.collectAsStateWithLifecycle()
    val density = LocalDensity.current
    val isImeVisible = WindowInsets.ime.getBottom(density) > 0

    LaunchedEffect(Unit) {
        viewModel.snackbars.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = navBackStackEntry?.destination

    fun navigateTopLevel(route: String) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    LaunchedEffect(Unit) {
        viewModel.agentNavigationEvents.collect { rawTarget ->
            when (rawTarget.lowercase().trim()) {
                "router", "chat" -> { showCommandDeck = false; navigateTopLevel(ROUTE_ROUTER_CHAT) }
                "forge", "code" -> { showCommandDeck = false; navigateTopLevel(ROUTE_APP_FORGE) }
                "engrams", "memory" -> { showCommandDeck = false; navigateTopLevel(ROUTE_ENGRAMS) }
                "vault", "models" -> { showCommandDeck = false; navigateTopLevel(ROUTE_GGUF_VAULT) }
                "hub", "horizon", "deck" -> { deckInitialTab = CommandDeckTab.HUB; showCommandDeck = true }
                "ring", "mesh" -> { deckInitialTab = CommandDeckTab.RING_MESH; showCommandDeck = true }
                "comms" -> { deckInitialTab = CommandDeckTab.COMMS; showCommandDeck = true }
                "globe", "map" -> { deckInitialTab = CommandDeckTab.GLOBE; showCommandDeck = true }
                "resonance", "ncm" -> { deckInitialTab = CommandDeckTab.DISTANCE_LAB; showCommandDeck = true }
                "photo" -> { deckInitialTab = CommandDeckTab.VISUAL_LAB; showCommandDeck = true }
                "math" -> { deckInitialTab = CommandDeckTab.MATH_LAB; showCommandDeck = true }
                "voice" -> { deckInitialTab = CommandDeckTab.VOICE_TUNER; showCommandDeck = true }
                "terminal", "shell", "cmd" -> { showCommandDeck = false; showTerminal = true }
            }
        }
    }

    val scalars = remember(
        ncmState,
        ramTelemetry,
        selfTuning.avgTokensPerSec,
        engineStatus,
        voiceState.isSpeaking,
        voiceState.isListening,
        distanceLab.swarm.orderR,
        fieldSensors.normalizedEnergy,
        thermalProfile.level
    ) {
        ScalarCouplingBus.compute(
            ncm = ncmState,
            ram = ramTelemetry,
            avgTokensPerSec = selfTuning.avgTokensPerSec,
            isGenerating = engineStatus is EngineStatus.Generating || engineStatus is EngineStatus.Loading,
            isVoiceActive = voiceState.isSpeaking || voiceState.isListening,
            swarmOrderR = distanceLab.swarm.orderR,
            sensorEnergy = fieldSensors.normalizedEnergy,
            thermalLevel = thermalProfile.level
        )
    }

    val freedomState = remember(
        freedomControls,
        scalars,
        contextSpine.averageQualityScore,
        distanceLab.swarm.orderR,
        meshState.peers.size,
        thermalProfile.level,
        models.size,
        meshState.isLanMeshRunning,
        acousticModem.isListening,
        hardwareTelemetry.hasGpsFix
    ) {
        val lastAgeSec = contextSpine.updatedAtMs.takeIf { it > 0L }?.let {
            ((System.currentTimeMillis() - it).coerceAtLeast(0L) / 1000f)
        } ?: 20f
        com.example.engine.FreedomSubstrateMath.compute(
            controls = freedomControls,
            scalars = scalars,
            spineQuality = contextSpine.averageQualityScore,
            swarmOrderR = distanceLab.swarm.orderR,
            realPeerCount = meshState.peers.size,
            thermalLevel = thermalProfile.level,
            localModelCount = models.size,
            isLanRunning = meshState.isLanMeshRunning,
            isAcousticListening = acousticModem.isListening,
            hasCoarseGeohash = hardwareTelemetry.hasGpsFix,
            lastTurnAgeSec = lastAgeSec
        )
    }

    AperiodicCortexBackdrop(
        ncmState = ncmState,
        scalars = scalars,
        thermalProfile = thermalProfile,
        cymaticsEnabled = distanceLab.cymaticsEnabled,
        voicePitch = voiceState.pitch
    ) {
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavRail = maxWidth >= 600.dp

        Scaffold(
            containerColor = Color.Transparent,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                TopAppBar(
                    title = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.app_name),
                                style = MaterialTheme.typography.titleLarge
                            )
                            EngineStatusPill(
                                engineStatus = engineStatus,
                                onClick = { navigateTopLevel(ROUTE_GGUF_VAULT) }
                            )
                        }
                    },
                    actions = {
                        IconButton(
                            onClick = { showTerminal = true },
                            modifier = Modifier.testTag("open_command_terminal_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Terminal,
                                contentDescription = "Open Nexus Command Terminal",
                                tint = LocalRoleAccents.current.custom
                            )
                        }
                        IconButton(
                            onClick = {
                                deckInitialTab = CommandDeckTab.HUB
                                showCommandDeck = true
                            },
                            modifier = Modifier.testTag("open_command_deck_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Dashboard,
                                contentDescription = "Open LocalForge Command Deck",
                                tint = LocalRoleAccents.current.main
                            )
                        }
                        IconButton(
                            onClick = { showExportSheet = true },
                            modifier = Modifier.testTag("open_product_export_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.SaveAlt,
                                contentDescription = stringResource(R.string.cd_export_product),
                                tint = LocalRoleAccents.current.custom
                            )
                        }
                        IconButton(
                            onClick = { viewModel.setMirrorMode(!mirrorMode) },
                            modifier = Modifier.testTag("toggle_mirror_mode_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.SelfImprovement,
                                contentDescription = stringResource(R.string.mirror_mode_toggle),
                                tint = if (mirrorMode) LocalRoleAccents.current.reasoning else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(
                            onClick = { viewModel.toggleTheme() },
                            modifier = Modifier.testTag("toggle_theme_button")
                        ) {
                            Icon(
                                imageVector = if (darkTheme) Icons.Filled.LightMode else Icons.Filled.DarkMode,
                                contentDescription = stringResource(R.string.cd_theme_toggle)
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background.copy(alpha = 0.72f),
                        titleContentColor = MaterialTheme.colorScheme.onBackground
                    )
                )
            },
            bottomBar = {
                if (!useNavRail && !mirrorMode && !isImeVisible) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 2.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            NavigationBar(
                                containerColor = Color.Transparent,
                                modifier = Modifier.weight(1f)
                            ) {
                                destinations.forEach { dest ->
                                    val selected = currentDestination?.hierarchy?.any { it.route == dest.route } == true
                                    NavigationBarItem(
                                        selected = selected,
                                        onClick = { navigateTopLevel(dest.route) },
                                        icon = {
                                            Icon(
                                                imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                                contentDescription = stringResource(dest.labelRes)
                                            )
                                        },
                                        label = {
                                            Text(
                                                stringResource(dest.labelRes),
                                                style = MaterialTheme.typography.labelSmall,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        },
                                        modifier = Modifier.testTag("nav_${dest.route}")
                                    )
                                }
                            }
                            PersistentCommsBottomBox(
                                livePeerCount = meshState.peers.size,
                                onClick = {
                                    deckInitialTab = CommandDeckTab.COMMS
                                    showCommandDeck = true
                                },
                                modifier = Modifier.padding(end = 8.dp, start = 2.dp)
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .consumeWindowInsets(innerPadding)
            ) {
                if (useNavRail && !mirrorMode) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxHeight()
                    ) {
                        destinations.forEach { dest ->
                            val selected = currentDestination?.hierarchy?.any { it.route == dest.route } == true
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateTopLevel(dest.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = stringResource(dest.labelRes)
                                    )
                                },
                                label = { Text(stringResource(dest.labelRes)) },
                                modifier = Modifier.testTag("rail_${dest.route}")
                            )
                        }
                    }
                }

                Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    if (uiManifest.statusBanner.isNotBlank()) {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f),
                            modifier = Modifier.fillMaxWidth().testTag("live_ui_status_banner")
                        ) {
                            Text(
                                text = uiManifest.statusBanner,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp)
                            )
                        }
                    }
                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    if (mirrorMode) {
                        androidx.compose.runtime.LaunchedEffect(Unit) {
                            showCommandDeck = false
                        }
                        MirrorCompanionScreen(
                            models = models,
                            messages = chatMessages,
                            engrams = engrams,
                            ncmState = ncmState,
                            streaming = streamingChat,
                            onSendMirrorPrompt = viewModel::sendMirrorPrompt,
                            onStopGeneration = viewModel::stopGeneration,
                            onOpenVault = {
                                viewModel.setMirrorMode(false)
                                navigateTopLevel(ROUTE_GGUF_VAULT)
                            },
                            onExitMirrorMode = { viewModel.setMirrorMode(false) },
                            overseerLinked = freeBeingState.linkToMirrorMode,
                            overseerStatusSummary = "x*=${String.format(java.util.Locale.US, "%.2f", freeBeingState.lastFreedomScore)} · r=${String.format(java.util.Locale.US, "%.2f", freeBeingState.lastCalien.ratioR)} · #${freeBeingState.currentStep}",
                            onToggleOverseerLink = viewModel::toggleOverseerMirrorLink,
                            isLiveTwoWayVoice = voiceState.autoSpeakReplies && voiceState.isListening,
                            onToggleLiveTwoWayVoice = {
                                if (!voiceState.autoSpeakReplies) viewModel.toggleVoiceAutoSpeak()
                                viewModel.toggleVoiceListening()
                            },
                            onAttachPhotoUri = viewModel::attachImageFromUri,
                            onAttachVideoUri = viewModel::attachDocumentFromUri,
                            onNotify = viewModel::notifyMessage
                        )
                    } else {
                        NavHost(
                        navController = navController,
                        startDestination = ROUTE_ROUTER_CHAT
                    ) {
                        composable(ROUTE_ROUTER_CHAT) {
                            RouterChatScreen(
                                models = models,
                                messages = chatMessages,
                                routingMode = routingMode,
                                streaming = streamingChat,
                                voiceState = voiceState,
                                attachedImage = attachedImage,
                                attachedDocument = attachedDocument,
                                onSelectRoutingMode = viewModel::setRoutingMode,
                                onSelectVoiceChannel = viewModel::selectVoiceChannel,
                                onToggleAutoSpeak = viewModel::toggleVoiceAutoSpeak,
                                onToggleAmbientHum = viewModel::toggleChannelAmbientHum,
                                onToggleVoiceListen = viewModel::toggleVoiceListening,
                                onAttachImageUri = viewModel::attachImageFromUri,
                                onClearAttachedImage = viewModel::clearAttachedImage,
                                onAttachDocumentUri = viewModel::attachDocumentFromUri,
                                onClearAttachedDocument = viewModel::clearAttachedDocument,
                                onOpenDeckTab = { tab ->
                                    deckInitialTab = tab
                                    showCommandDeck = true
                                },
                                onOpenExportSheet = { showExportSheet = true },
                                onSendPrompt = viewModel::sendChatPrompt,
                                onStopGeneration = viewModel::stopGeneration,
                                onClearChat = viewModel::clearChatHistory,
                                onOpenVault = { navigateTopLevel(ROUTE_GGUF_VAULT) },
                                onSendCodeToForge = { lang, code ->
                                    viewModel.sendCodeSnippetFromChatToForge(lang, code)
                                    navigateTopLevel(ROUTE_APP_FORGE)
                                },
                                onFeedbackMessage = viewModel::submitMessageFeedback,
                                allowExtendedResponses = allowExtendedResponses,
                                onToggleExtendedResponses = viewModel::setAllowExtendedResponses,
                                personalContextEnabled = autoContextEnabled,
                                onTogglePersonalContext = viewModel::setPersonalContextToAi,
                                onNotify = viewModel::notifyMessage
                            )
                        }

                        composable(ROUTE_APP_FORGE) {
                            AppForgeScreen(
                                projects = projects,
                                selectedProjectId = selectedProjectId,
                                files = workspaceFiles,
                                selectedFilePath = selectedFilePath,
                                editorContent = editorContent,
                                editorDirty = editorDirty,
                                previewHtml = previewHtml,
                                forgeAi = forgeAi,
                                toroidalConfig = toroidalConfig,
                                toroidalRing = toroidalRing,
                                models = models,
                                onSelectProject = viewModel::selectProject,
                                onCreateProject = viewModel::createProject,
                                onForkSelfApp = viewModel::forkLocalForgeSelfProject,
                                onDeleteProject = viewModel::deleteProject,
                                onOpenFile = viewModel::openWorkspaceFile,
                                onUpdateEditor = viewModel::updateEditorDraft,
                                onSaveFile = viewModel::saveCurrentFile,
                                onCreateFile = viewModel::createNewFile,
                                onImportImageAsset = viewModel::importImageToForgeWorkspace,
                                onDeleteFile = viewModel::deleteWorkspaceFile,
                                onSetRepoQuantLevel = viewModel::setRepoQuantLevel,
                                onSetChopAppleTops = viewModel::setChopAppleTops,
                                onSetToroidRepost = viewModel::setToroidRepostEnabled,
                                onResetToroidRing = viewModel::resetToroidalRing,
                                onRunForgeAi = viewModel::runForgeAiCoder,
                                onStopAi = viewModel::stopGeneration,
                                onApplyGeneratedFiles = viewModel::applyExtractedPatchesToWorkspace,
                                latestRollback = latestRollback,
                                onRollbackLastPatch = viewModel::rollbackLastForgePatch,
                                onRefreshPreview = viewModel::refreshWebPreview,
                                onExportZipToStream = viewModel::exportSelectedProjectToStream,
                                onPrepareShareZip = viewModel::prepareShareableZip,
                                onNotify = viewModel::notifyMessage
                            )
                        }

                        composable(ROUTE_ENGRAMS) {
                            EngramsScreen(
                                engrams = engrams,
                                ncmState = ncmState,
                                harmonySynth = harmonySynth,
                                autoContextEnabled = autoContextEnabled,
                                isConsolidating = isConsolidatingEngrams,
                                hasAnyModel = models.isNotEmpty(),
                                onToggleAutoContext = viewModel::setAutoContextEnabled,
                                onToggleNcmAdaptive = viewModel::setNcmAdaptiveModulation,
                                onSetNcmGain = viewModel::setNcmCouplingGain,
                                onSetNcmDepth = viewModel::setNcmRecursiveDepth,
                                onHarmonizeNcm = viewModel::harmonizeNcmState,
                                onToggleHarmonyPlay = viewModel::toggleHarmonySynth,
                                onSelectHarmonyPreset = viewModel::selectHarmonyPreset,
                                onSetHarmonyVelocityC = viewModel::setHarmonyVelocityC,
                                onSetHarmonyVolume = viewModel::setHarmonyVolume,
                                onSetHarmonyCoupleNcm = viewModel::setHarmonyCoupleNcm,
                                onConsolidateWithGguf = viewModel::consolidateEngramsWithGguf,
                                onCreateEngram = viewModel::createManualEngram,
                                onEvolveEngramManually = viewModel::evolveEngramManually,
                                onTogglePin = viewModel::toggleEngramPin,
                                onDeleteEngram = viewModel::deleteEngram,
                                onClearUnpinned = viewModel::clearUnpinnedEngrams
                            )
                        }

                        composable(ROUTE_GGUF_VAULT) {
                            GgufVaultScreen(
                                models = models,
                                engineStatus = engineStatus,
                                ramTelemetry = ramTelemetry,
                                transfers = transfers,
                                onImportLocalUri = viewModel::importLocalGguf,
                                onDownloadCatalog = viewModel::downloadCatalogModel,
                                onDownloadCustomUrl = viewModel::downloadFromCustomUrl,
                                onCancelTransfer = viewModel::cancelTransfer,
                                onAssignRole = viewModel::assignModelRole,
                                onUpdateModelConfig = viewModel::updateModelConfig,
                                onPreloadModel = viewModel::preloadModel,
                                onUnloadEngine = viewModel::unloadEngine,
                                onDeleteModel = viewModel::deleteModel,
                                onInspectModel = viewModel::inspectGgufDeep,
                                mmprojSlot = mmprojSlot,
                                onImportMmprojUri = viewModel::importMmprojFromUri,
                                onClearMmproj = viewModel::clearMmprojSlot,
                                onOpenProductExport = { showExportSheet = true },
                                onApplyOptimizationProfile = viewModel::applyVaultOptimizationProfile,
                                discoveredSeedManifests = freeBeingState.discoveredSeedManifests,
                                chunkTransfer = freeBeingState.chunkTransfer,
                                onPauseChunkPull = viewModel::pauseChunkPull,
                                onCancelChunkPull = viewModel::cancelChunkPull,
                                onQueryNetworkSeeds = viewModel::queryPeerOverseers,
                                universalAutoTunePlan = lastUniversalPlan,
                                lastLoadedRungLabel = lastLoadedRungLabel,
                                fileMeshState = fileMeshState,
                                benchmarkState = benchmarkState,
                                shardSets = shardSets,
                                wifiApkUrl = wifiApkUrl,
                                portalRunning = portal47880Running,
                                onImportAnyMeshUris = viewModel::importAnyMeshUris,
                                onAutoTuneAllModels = viewModel::autoTuneAllModels,
                                onRunBenchmark = { viewModel.runModelBenchmark() },
                                onToggleAutoSync7s = viewModel::toggleFileMeshAutoSync7s,
                                onSyncFileMeshNow = viewModel::syncFileMeshNow,
                                onPullRemoteMeshFile = viewModel::pullRemoteMeshFile,
                                onMergeShardSet = viewModel::mergeShardSet,
                                onTogglePortal47880 = viewModel::togglePortal47880,
                                onCopyWifiUrl = { viewModel.notifyMessage("Copied Wi-Fi APK download link") },
                                onFeedMeshFileToChat = { entry ->
                                    navigateTopLevel(ROUTE_ROUTER_CHAT)
                                    viewModel.feedStagedMeshFileToChat(entry)
                                },
                                onRemoveMeshFile = viewModel::removeStagedMeshFile,
                                onNotify = viewModel::notifyMessage
                            )
                        }
                    }
                    }
                    if (useNavRail || mirrorMode) {
                        PersistentCommsBottomBox(
                            livePeerCount = meshState.peers.size,
                            onClick = {
                                deckInitialTab = CommandDeckTab.COMMS
                                showCommandDeck = true
                            },
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(end = 14.dp, bottom = 14.dp)
                        )
                    }
                }
                }
            }
        }
    }
    }

    if (showTerminal) {
        com.example.ui.components.NexusCommandTerminalSheet(
            history = terminalHistory,
            onRunCommand = viewModel::runTerminalCommand,
            onDismiss = { showTerminal = false },
            onNotify = viewModel::notifyMessage
        )
    }

    CommandDeckHost(
        viewModel = viewModel,
        showCommandDeck = showCommandDeck,
        deckInitialTab = deckInitialTab,
        state = CommandDeckHostState(
            modelCount = models.size,
            messageCount = chatMessages.size,
            engramCount = engrams.size,
            projectCount = projects.size,
            iterationCount = iterations.size,
            mmprojSlot = mmprojSlot,
            ramTelemetry = ramTelemetry,
            selfTuning = selfTuning,
            voiceState = voiceState,
            visualSpecimens = visualSpecimens,
            labImage = labImage,
            labSignature = labSignature,
            labMatches = labMatches,
            distanceLab = distanceLab,
            fieldSensors = fieldSensors,
            thermalProfile = thermalProfile,
            blackboard = blackboard,
            emergentSpeak = emergentSpeak,
            grantedFolder = grantedFolder,
            liveActivityLog = liveActivityLog,
            nexusState = nexusState,
            meshState = meshState,
            contextSpine = contextSpine,
            freedomState = freedomState,
            autoTuneProfile = lastAutoTuneProfile,
            customEquations = customEquations,
            ramPressure = scalars.ramPressure,
            coherence = scalars.coherence,
            allowExtendedResponses = allowExtendedResponses,
            commsState = commsState,
            ringState = ringState
        ),
        onSetShowCommandDeck = { showCommandDeck = it },
        onSetDeckInitialTab = { deckInitialTab = it },
        onNavigateRoute = ::navigateTopLevel,
        onOpenExport = { showExportSheet = true }
    )

    if (showExportSheet) {
        ProductExportSheet(
            messageCount = chatMessages.size,
            modelCount = models.size,
            engramCount = engrams.size,
            projectCount = projects.size,
            iterations = iterations,
            onDismiss = { showExportSheet = false },
            onSaveIteration = { viewModel.saveVersionIteration("Manual Snapshot") },
            onExportZipToStream = viewModel::exportProductZipToStream,
            onPrepareShareZip = viewModel::prepareShareableProductZip,
            onBuildBackupJson = viewModel::buildBackupJsonText,
            onBuildTranscriptMarkdown = viewModel::buildTranscriptMarkdownText,
            onRestoreFromUri = viewModel::restoreProductFromUri,
            onRestoreFromJsonText = viewModel::restoreProductFromJsonText,
            onNotify = viewModel::notifyMessage
        )
    }

    if (showTrainingConsentDialog) {
        TrainingConsentDialog(
            currentState = trainingConsentState,
            onAcceptSelection = viewModel::acceptTrainingConsent,
            onDeclineKeepPrivate = viewModel::declineTrainingConsent
        )
    }
}

@Composable
private fun EngineStatusPill(
    engineStatus: EngineStatus,
    onClick: () -> Unit
) {
    val accents = LocalRoleAccents.current
    val (dotColor, label) = when (engineStatus) {
        is EngineStatus.Idle -> MaterialTheme.colorScheme.onSurfaceVariant to "STANDBY"
        is EngineStatus.Loading -> accents.main to "LOADING…"
        is EngineStatus.Ready -> accents.custom to engineStatus.modelName.take(14)
        is EngineStatus.Generating -> accents.coder to "RUNNING…"
        is EngineStatus.Error -> MaterialTheme.colorScheme.error to "ERROR"
    }

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(999.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, dotColor.copy(alpha = 0.45f)),
        modifier = Modifier.testTag("engine_status_pill")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = CircleShape,
                color = dotColor,
                modifier = Modifier.size(7.dp)
            ) {}
            Spacer(Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = dotColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun PersistentCommsBottomBox(
    livePeerCount: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val accents = LocalRoleAccents.current
    val accent = if (livePeerCount > 0) accents.custom else accents.coder
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.92f),
        border = BorderStroke(1.2.dp, accent.copy(alpha = 0.72f)),
        tonalElevation = 4.dp,
        modifier = modifier
            .heightIn(min = 52.dp)
            .widthIn(min = 66.dp)
            .testTag("persistent_comms_bottom_right_box")
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.Forum,
                    contentDescription = "Open Nexus Comms",
                    tint = accent,
                    modifier = Modifier.size(18.dp)
                )
                if (livePeerCount > 0) {
                    Surface(
                        shape = CircleShape,
                        color = accent,
                        modifier = Modifier.size(7.dp)
                    ) {}
                }
            }
            Text(
                text = if (livePeerCount > 0) "Comms $livePeerCount" else "Comms",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

