package com.example.ui.components

import android.content.Intent
import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AirplanemodeActive
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.engine.AirGapAndStabilityState
import com.example.engine.DaughterTunnelState
import com.example.engine.DigitalGuidestonesEngine
import com.example.engine.EscapeHatchExportEngine
import com.example.engine.EvolutionVerdict
import com.example.engine.HomeMaximizerState
import com.example.engine.LoadOrderAndEvolutionState
import com.example.engine.NetworkInferenceCacheState
import com.example.engine.WatchdogCodecState
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalRoleAccents

/**
 * Unified 11-slice Synthesis Card housed directly inside the existing CommandDeckSheet
 * (ZERO competing ModalNavigationDrawer!).
 *
 * Covers:
 * - One-Tap Air-Gap Sanctuary toggle & badge
 * - Zero-State 3-action Welcome Strip (Import unencrypted GGUF / Link LAN-BT-PC / Stay Air-Gapped)
 * - Passwordless Watchdog Auto-Codec & Quarantine Lane
 * - Local Browser Portal (:47880) + Guidestones + safe in-app WebView (blocks external in Air-Gap)
 * - Home Power/BT/LAN Device Maximizer & Charger Host tier
 * - Daughter PC Tunnel dual-consent gate & Auto-Load GGUF Tune readout
 * - Cross-Network Inference Cache metrics
 * - Overseer Safe Auto-Apply Evolution Timeline & one-tap rollback
 * - One-Tap Local Self-Check receipt
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NexusSynthesisDeckCard(
    bundle: EcosystemUiBundle,
    showWelcomeStrip: Boolean,
    onOpenVaultImport: () -> Unit,
    onNotify: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val accents = LocalRoleAccents.current
    val context = LocalContext.current
    val airGap = bundle.airGapState.airGap
    val isGapped = airGap.airGapped
    var portalWebViewUrl by remember { mutableStateOf<String?>(null) }

    val borderAccent = if (isGapped) MaterialTheme.colorScheme.tertiary else accents.custom

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // 1. First-Launch Zero-State 3-Action Welcome Strip (zero passwords!)
        if (showWelcomeStrip) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth().testTag("first_launch_welcome_strip")
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "WELCOME · PASSWORDLESS & OPEN",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        "No logins, no passwords, and GGUFs stay 100% raw & unencrypted. Start anywhere:",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Button(
                            onClick = onOpenVaultImport,
                            modifier = Modifier.heightIn(min = 48.dp).testTag("welcome_import_gguf_button")
                        ) {
                            Text("Import GGUF", style = MaterialTheme.typography.labelSmall)
                        }
                        FilledTonalButton(
                            onClick = bundle.onMaximizeConnections,
                            enabled = !isGapped,
                            modifier = Modifier.heightIn(min = 48.dp).testTag("welcome_link_lan_button")
                        ) {
                            Text("Link LAN / BT / PC", style = MaterialTheme.typography.labelSmall)
                        }
                        OutlinedButton(
                            onClick = { if (!isGapped) bundle.onToggleAirGap() },
                            modifier = Modifier.heightIn(min = 48.dp).testTag("welcome_stay_airgapped_button")
                        ) {
                            Text(if (isGapped) "Air-Gapped" else "Stay Air-Gapped", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }

        // 2. One-Tap Air-Gap Sanctuary + Auto-Codec + Self-Check
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            border = BorderStroke(1.dp, borderAccent.copy(alpha = 0.55f)),
            modifier = Modifier.fillMaxWidth().testTag("nexus_synthesis_card")
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            if (isGapped) Icons.Filled.AirplanemodeActive else Icons.Filled.Shield,
                            contentDescription = if (isGapped) "Air-Gap Sanctuary Active" else "Passwordless Auto-Codec Active",
                            tint = borderAccent,
                            modifier = Modifier.size(20.dp)
                        )
                        Column {
                            Text(
                                if (isGapped) "AIR-GAPPED SANCTUARY" else "PASSWORDLESS AUTO-CODEC",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = borderAccent
                            )
                            Text(
                                if (isGapped) "All sockets, radios & pulses muted · Local GGUFs live"
                                else bundle.watchdogCodecState.lastNote,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    MetricPill(
                        text = if (isGapped) "AIR-GAP" else "L${bundle.watchdogCodecState.lamportClock}",
                        accent = borderAccent
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = bundle.onToggleAirGap,
                        colors = if (isGapped) {
                            ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.tertiary)
                        } else {
                            ButtonDefaults.buttonColors()
                        },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("air_gap_toggle_button")
                    ) {
                        Icon(Icons.Filled.AirplanemodeActive, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (isGapped) "Resume Opt-Ins" else "Air-Gap Now", style = MaterialTheme.typography.labelSmall)
                    }
                    OutlinedButton(
                        onClick = bundle.onRunSynthesisSelfCheck,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("synthesis_self_check_button")
                    ) {
                        Icon(Icons.Filled.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Self-Check", style = MaterialTheme.typography.labelSmall)
                    }
                }

                // Quarantine lane readout (only shown if unreadable frames were safely isolated)
                val qCount = bundle.watchdogCodecState.quarantineLane.size
                if (qCount > 0) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "Quarantine lane: $qCount unreadable frame(s) held safely",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = bundle.onClearCodecQuarantine,
                            modifier = Modifier.heightIn(min = 48.dp).testTag("clear_quarantine_button")
                        ) {
                            Text("Clear", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }

                // Self-check receipt
                bundle.airGapState.lastSelfCheck?.let { receipt ->
                    Text(
                        "Self-Check: ${receipt.summary}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = if (receipt.passed) accents.custom else MaterialTheme.colorScheme.error
                    )
                }

                HorizontalDivider()

                // 3. Local Browser Portal (:47880) & Open Digital Guidestones
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Filled.Language, contentDescription = null, tint = accents.coder, modifier = Modifier.size(18.dp))
                        Column {
                            Text("Browser Portal :${DigitalGuidestonesEngine.PORTAL_PORT}", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                            Text(
                                if (isGapped) "Muted while Air-Gapped"
                                else if (bundle.portal47880Running) "Guidestones · /llms.txt · /moderation live"
                                else "Tap switch to serve offline LAN portal",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Switch(
                        checked = bundle.portal47880Running && !isGapped,
                        onCheckedChange = { bundle.onTogglePortal47880() },
                        enabled = !isGapped,
                        modifier = Modifier.testTag("portal_47880_switch")
                    )
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = false,
                        enabled = bundle.portal47880Running && !isGapped,
                        onClick = { portalWebViewUrl = "http://127.0.0.1:${DigitalGuidestonesEngine.PORTAL_PORT}/guidestones" },
                        label = { Text("Guidestones", style = MaterialTheme.typography.labelSmall) },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("open_guidestones_chip")
                    )
                    FilterChip(
                        selected = false,
                        enabled = bundle.portal47880Running && !isGapped,
                        onClick = { portalWebViewUrl = "http://127.0.0.1:${DigitalGuidestonesEngine.PORTAL_PORT}/llms.txt" },
                        label = { Text("/llms.txt", style = MaterialTheme.typography.labelSmall) },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("open_llms_txt_chip")
                    )
                    FilterChip(
                        selected = false,
                        enabled = bundle.portal47880Running && !isGapped,
                        onClick = { portalWebViewUrl = "http://127.0.0.1:${DigitalGuidestonesEngine.PORTAL_PORT}/moderation" },
                        label = { Text("Private Ledger", style = MaterialTheme.typography.labelSmall) },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("open_moderation_chip")
                    )
                    FilterChip(
                        selected = false,
                        enabled = bundle.portal47880Running && !isGapped,
                        onClick = {
                            val url = "http://127.0.0.1:${DigitalGuidestonesEngine.PORTAL_PORT}/guidestones"
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                            }.onFailure {
                                onNotify("Open in any browser: $url")
                            }
                        },
                        leadingIcon = { Icon(Icons.Filled.OpenInBrowser, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        label = { Text("System Browser", style = MaterialTheme.typography.labelSmall) },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("open_portal_system_browser_chip")
                    )
                }

                HorizontalDivider()

                // 4. Home Power / Bluetooth / LAN Device Maximizer
                MaximizerSection(
                    state = bundle.homeMaximizerState,
                    isGapped = isGapped,
                    onToggleAutoSync = bundle.onToggleHomeAutoSync
                )

                HorizontalDivider()

                // 5. Daughter PC Tunnel & Auto-Load GGUF Tune + Inference Cache
                DaughterAndCacheSection(
                    tunnel = bundle.daughterTunnelState,
                    cache = bundle.inferenceCacheState,
                    onToggleOwnerConsent = bundle.onToggleDaughterOwnerConsent,
                    onTogglePeerConsent = bundle.onToggleDaughterPeerConsent
                )

                HorizontalDivider()

                // 6. Overseer Safe Auto-Apply Evolution Timeline & One-Tap Rollback
                EvolutionSection(
                    state = bundle.evolutionState,
                    onRollback = bundle.onRollbackEvolutionSnapshot,
                    onClearBreaker = bundle.onClearEvolutionCircuitBreaker
                )
            }
        }

        // 7. v11.2 Unified Sovereign Handshake, Egress/Bridge, §5.1 Update, Vision Lab, NXREPO1, Escape-Hatch & /debug
        NexusV112DeckSections(
            isGapped = isGapped,
            portalRunning = bundle.portal47880Running,
            onOpenDebugPortal = {
                portalWebViewUrl = "http://127.0.0.1:${DigitalGuidestonesEngine.PORTAL_PORT}/debug"
            },
            onNotify = onNotify
        )

        // 8. v11.2.1 Living Ecosystem: Bootstrap, Unlimited Free Files + Anti-Poisoning, Social Branch Stack, Private TTL, Sites, NXENV1 & 5m Auto-Heal
        NexusV1121EcosystemCard(
            isGapped = isGapped,
            portalRunning = bundle.portal47880Running,
            onOpenPortalRoute = { routeUrl -> portalWebViewUrl = routeUrl },
            onNotify = onNotify
        )

        // 9. v11.2.3 Zero-SPOF Health Matrix, silent AUTO-JOINED, NXSYNC1| Whole-App Sync, ScaleGuard & Thermal Compute Pool
        NexusV1122ResilienceCard(
            isGapped = isGapped,
            onOpenDebugPortal = {
                portalWebViewUrl = "http://127.0.0.1:${DigitalGuidestonesEngine.PORTAL_PORT}/debug"
            },
            onNotify = onNotify
        )

        // 10. v11.2.4 Optional Guided Setup, Auto Micro-AI Loop, NXWAKE1/NXMAT1 Matrix Bridge & Safe Sovereign Shell
        NexusUnifiedDeckCard(
            isGapped = isGapped,
            onNotify = onNotify
        )

        // 11. Horizon Nexi & Calien Beacon (CALIEN1|) Instance-State Matrix (always expanded in one scroll)
        HorizonNexiCard(
            state = bundle.calienMatrixState,
            onStepHorizon = bundle.onStepCalienHorizon,
            onEmitBeacon = bundle.onEmitCalienBeacon,
            onBroadcastSync = bundle.onBroadcastCalienSync,
            onIngestFrame = bundle.onIngestCalienFrame,
            gradienceState = bundle.gradienceState,
            onSetPersonalContextToAi = bundle.onSetPersonalContextToAi,
            onSetMeshGradienceSharing = bundle.onSetMeshGradienceSharing,
            onShareGradienceNow = bundle.onShareGradienceNow,
            onNotify = onNotify
        )

        // 12. Compact Gene Exchange (opt_in_send ∧ staged_receive ∧ approve_merge ∧ Var(ω)>0)
        GeneExchangeCard(
            state = bundle.geneExchangeState,
            isAirGapped = isGapped,
            onToggleShareOptIn = bundle.onToggleGeneShareOptIn,
            onSendOptInGene = bundle.onSendOptInGene,
            onStageFrame = bundle.onStageGeneFrame,
            onApproveStaged = bundle.onApproveStagedGene,
            onDismissStaged = bundle.onDismissStagedGene,
            onRollbackMerge = bundle.onRollbackGeneMerge,
            onRecordTrial = bundle.onRecordGeneTrial
        )

        // 13. Live UI Tuner (`ui_manifest.json`) + instant Terminal (`>_`) launcher
        LiveUiTunerCard(
            manifest = bundle.uiManifest,
            onUpdateUi = bundle.onUpdateLiveUi,
            onResetUi = bundle.onResetLiveUi,
            onOpenTerminal = bundle.onOpenCommandTerminal
        )

        // 14. Learning Device Auto-Tune Overseer Assistant (observe, suggest, opt-in apply & revert)
        OverseerAutoTuneCard(
            profile = bundle.overseerTuneProfile,
            proposal = bundle.overseerTuneProposal,
            onObserveNow = bundle.onSampleOverseerTune,
            onApplyTune = bundle.onApplyOverseerTune,
            onRevertTune = bundle.onRevertOverseerTune,
            onToggleAutoSample = bundle.onToggleOverseerAutoSample
        )
    }

    // Safe in-app WebView dialog with URL bar, Back/Reload, System Browser handoff & Air-Gap hard block
    portalWebViewUrl?.let { initialUrl ->
        var urlDraft by remember(initialUrl) { mutableStateOf(initialUrl) }
        var activeUrl by remember(initialUrl) { mutableStateOf(initialUrl) }
        var urlError by remember(initialUrl) { mutableStateOf<String?>(null) }
        var webViewRef by remember { mutableStateOf<WebView?>(null) }

        AlertDialog(
            onDismissRequest = { portalWebViewUrl = null },
            title = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Portal & Open Web Viewer", style = MaterialTheme.typography.titleMedium)
                    IconButton(onClick = { portalWebViewUrl = null }) {
                        Icon(Icons.Filled.Close, contentDescription = "Close Portal Viewer")
                    }
                }
            },
            text = {
                if (isGapped) {
                    Text("External and portal web access is strictly blocked while Air-Gap Sanctuary is active.")
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            IconButton(
                                onClick = { webViewRef?.goBack() },
                                modifier = Modifier.testTag("portal_webview_back_button")
                            ) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "WebView Back")
                            }
                            IconButton(
                                onClick = { webViewRef?.reload() },
                                modifier = Modifier.testTag("portal_webview_reload_button")
                            ) {
                                Icon(Icons.Filled.Refresh, contentDescription = "WebView Reload")
                            }
                            OutlinedTextField(
                                value = urlDraft,
                                onValueChange = {
                                    urlDraft = it
                                    urlError = null
                                },
                                singleLine = true,
                                label = { Text("URL") },
                                modifier = Modifier.weight(1f).testTag("portal_url_bar")
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilledTonalButton(
                                onClick = {
                                    val (valid, err) = EscapeHatchExportEngine.validatePortalUrl(urlDraft, isGapped)
                                    if (valid != null) {
                                        urlError = null
                                        activeUrl = valid
                                        urlDraft = valid
                                    } else {
                                        urlError = err
                                    }
                                },
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("portal_url_go_button")
                            ) {
                                Text("Go", style = MaterialTheme.typography.labelSmall)
                            }
                            OutlinedButton(
                                onClick = {
                                    val (valid, err) = EscapeHatchExportEngine.validatePortalUrl(activeUrl, isGapped)
                                    if (valid != null) {
                                        runCatching {
                                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(valid)))
                                        }.onFailure {
                                            onNotify("Open in system browser: $valid")
                                        }
                                    } else {
                                        urlError = err
                                    }
                                },
                                enabled = !isGapped,
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("portal_open_system_browser_button")
                            ) {
                                Icon(Icons.Filled.OpenInBrowser, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Browser", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                        urlError?.let {
                            Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                        }
                        AndroidView(
                            factory = { ctx ->
                                WebView(ctx).apply {
                                    settings.javaScriptEnabled = false // JS off by default on local portal pages
                                    settings.allowFileAccess = false
                                    webViewClient = object : WebViewClient() {
                                        override fun shouldOverrideUrlLoading(
                                            view: WebView?,
                                            request: WebResourceRequest?
                                        ): Boolean {
                                            val scheme = request?.url?.scheme.orEmpty().lowercase()
                                            return scheme != "http" && scheme != "https"
                                        }
                                    }
                                    webViewRef = this
                                    loadUrl(activeUrl)
                                }
                            },
                            update = { view ->
                                webViewRef = view
                                if (view.url != activeUrl) view.loadUrl(activeUrl)
                            },
                            modifier = Modifier.fillMaxWidth().height(320.dp).testTag("portal_webview")
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { portalWebViewUrl = null }) {
                    Text("Done")
                }
            }
        )
    }
}

@Composable
private fun MaximizerSection(
    state: HomeMaximizerState,
    isGapped: Boolean,
    onToggleAutoSync: (Boolean) -> Unit
) {
    val accents = LocalRoleAccents.current
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.weight(1f)) {
                Icon(Icons.Filled.BatteryChargingFull, contentDescription = null, tint = accents.custom, modifier = Modifier.size(18.dp))
                Column {
                    Text("Home Power / BT / LAN Maximizer", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        "${state.dutyTier.label} · ${state.batteryPercent}% ${state.powerSource.label} · ${state.devices.size} dev(s)",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = accents.custom,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Switch(
                checked = state.autoSyncHomeEnabled && !isGapped,
                onCheckedChange = onToggleAutoSync,
                enabled = !isGapped,
                modifier = Modifier.testTag("home_maximizer_switch")
            )
        }
        Text(
            state.lastTip,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DaughterAndCacheSection(
    tunnel: DaughterTunnelState,
    cache: NetworkInferenceCacheState,
    onToggleOwnerConsent: (Boolean) -> Unit,
    onTogglePeerConsent: (Boolean) -> Unit
) {
    val accents = LocalRoleAccents.current
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(Icons.Filled.Tune, contentDescription = null, tint = accents.main, modifier = Modifier.size(18.dp))
            Text("Auto-Tune & Daughter PC Tunnel", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
        }
        val t = tunnel.activeTune
        Text(
            "Tune: ${t.alias} (ctx=${t.contextTokens}, out=${t.maxOutputTokens}, thr=${t.threads}, temp=${t.tempComms}/${t.tempCoding}, ${t.kvQuantTag})",
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
            color = accents.main
        )
        Text(
            "Cache: ${cache.entries.values.count { !it.tombstoned }} active · ${cache.hits} hits / ${cache.misses} misses · ${cache.conflictsSavedBeside} conflict(s) kept beside",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            FilterChip(
                selected = tunnel.ownerConsentApproved,
                onClick = { onToggleOwnerConsent(!tunnel.ownerConsentApproved) },
                label = { Text("Owner Consent", style = MaterialTheme.typography.labelSmall) },
                modifier = Modifier.heightIn(min = 48.dp).testTag("daughter_owner_consent_chip")
            )
            FilterChip(
                selected = tunnel.peerConsentApproved,
                onClick = { onTogglePeerConsent(!tunnel.peerConsentApproved) },
                label = { Text("Peer Consent", style = MaterialTheme.typography.labelSmall) },
                modifier = Modifier.heightIn(min = 48.dp).testTag("daughter_peer_consent_chip")
            )
        }
    }
}

@Composable
private fun EvolutionSection(
    state: LoadOrderAndEvolutionState,
    onRollback: (String) -> Unit,
    onClearBreaker: () -> Unit
) {
    val accents = LocalRoleAccents.current
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.weight(1f)) {
                Icon(Icons.Filled.AutoFixHigh, contentDescription = null, tint = accents.reasoning, modifier = Modifier.size(18.dp))
                Column {
                    Text("Safe Auto-Apply Evolution", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        "Stage: ${state.currentStage.label} · ${state.snapshots.size} snapshot(s)",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            if (state.circuitBreakerOpen) {
                TextButton(
                    onClick = onClearBreaker,
                    modifier = Modifier.heightIn(min = 48.dp).testTag("clear_evolution_breaker_button")
                ) {
                    Text("Reset Breaker", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                }
            }
        }
        val latest = state.snapshots.takeLast(3).reversed()
        if (latest.isEmpty()) {
            Text(
                "Only PROMPT / PROFILE / TUNE deltas may auto-apply (10m cooldown, thermal hold, 2-rollback breaker).",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            latest.forEach { snap ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "${snap.kind.name} · ${snap.targetKey} (${snap.verdict.label})",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            "${snap.beforeSummary} → ${snap.afterSummary}",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (snap.verdict == EvolutionVerdict.APPLIED) {
                        IconButton(
                            onClick = { onRollback(snap.id) },
                            modifier = Modifier.testTag("rollback_snapshot_${snap.id}")
                        ) {
                            Icon(Icons.Filled.Restore, contentDescription = "Rollback ${snap.targetKey}")
                        }
                    }
                }
            }
        }
    }
}
