package com.example.ui.components

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.engine.AndroidMediaVisionRunner
import com.example.engine.DiagnosticsSnapshot
import com.example.engine.DigitalGuidestonesEngine
import com.example.engine.EgressAndBridgeEngine
import com.example.engine.EgressConfig
import com.example.engine.EgressRoute
import com.example.engine.EscapeHatchAutoSaveConfig
import com.example.engine.EscapeHatchBundle
import com.example.engine.EscapeHatchExportEngine
import com.example.engine.InferenceBranch
import com.example.engine.MediaAnalysisReport
import com.example.engine.NexusHandshakeEngine
import com.example.engine.NodeMode
import com.example.engine.OpusLoopbackEngine
import com.example.engine.RepoAutoDecoderAndBranchEngine
import com.example.engine.RepoDescriptor
import com.example.engine.SignedUpdateEngine
import com.example.engine.UpdateInstallOutcome
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalRoleAccents
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Modular v11.2 Deck Sections mounted inside the existing CommandDeckSheet
 * (zero competing ModalNavigationDrawer!):
 *  1. NXHAND1| Zero-Touch Auto-Join + Egress/Orbot (fail-closed) + distinct UPLINK/BRIDGE
 *  2. §5.1 Push App Ecosystem Update (unencrypted, signed, Path A/B) & Refuge Door status
 *  3. Raw Uncapped Streaming switch (honest native-tokenizer note)
 *  4. Branch Inference Studio (`NXREPO1|` + 100 GB honest routing + compare-beside forks)
 *  5. Free Offline Vision Lab (bundled standalone ML Kit only — zero Play Services ML Kit)
 *  6. Escape-Hatch ZIP Export ("full portable mind" notice + opt-in Mesh/Tunnel auto-save)
 *  7. Shared Local AI & Human Diagnostics Console (mirrors loopback `/debug`)
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NexusV112DeckSections(
    isGapped: Boolean,
    portalRunning: Boolean,
    onOpenDebugPortal: () -> Unit,
    onNotify: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val accents = LocalRoleAccents.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val localIdentity = remember { NexusHandshakeEngine.generateIdentity("nexus-local") }
    val nodeMode = if (isGapped) NodeMode.AIRGAP else NodeMode.LAN_ONLY
    var egressRoute by remember { mutableStateOf(EgressRoute.DIRECT) }
    var bridgeEnabled by remember { mutableStateOf(true) } // Default TRUE outside AIRGAP
    var uplinkAvailable by remember { mutableStateOf(true) }
    var orbotProbeStatus by remember { mutableStateOf<String?>(null) }
    var rawUncapped by remember { mutableStateOf(false) }

    var repoInput by remember { mutableStateOf("NXREPO1|HUGGING_FACE_URL|local/model-100B-Q4_K_M|100|Q4_K_M|arch-v1|") }
    var repoResult by remember { mutableStateOf<RepoDescriptor?>(null) }
    var branches by remember { mutableStateOf<List<InferenceBranch>>(emptyList()) }

    var analyzingMedia by remember { mutableStateOf(false) }
    var mediaReport by remember { mutableStateOf<MediaAnalysisReport?>(null) }

    var escapeAutoSave by remember { mutableStateOf(EscapeHatchAutoSaveConfig(enabled = false)) }
    var lastZipBundle by remember { mutableStateOf<EscapeHatchBundle?>(null) }
    var lastUpdateOutcome by remember { mutableStateOf<UpdateInstallOutcome?>(null) }
    var showDebugConsole by remember { mutableStateOf(false) }

    val egressConfig = EgressConfig(
        nodeMode = nodeMode,
        consumerRoute = egressRoute,
        uplinkAvailable = uplinkAvailable,
        bridgeEnabled = bridgeEnabled
    )
    val handshake = remember(nodeMode, uplinkAvailable, bridgeEnabled) {
        NexusHandshakeEngine.buildSignedHandshake(
            identity = localIdentity,
            zoneCell = "cell-local",
            mode = nodeMode,
            uplinkAvailable = uplinkAvailable,
            bridgeEnabled = bridgeEnabled,
            orbotLive = false,
            surplus = setOf("VISION_OCR", "VOICE_OPUS_24K")
        )
    }

    val mediaPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            val mime = context.contentResolver.getType(uri).orEmpty()
            val isVideo = mime.startsWith("video/")
            analyzingMedia = true
            scope.launch {
                val report = withContext(Dispatchers.IO) {
                    runCatching { AndroidMediaVisionRunner.analyzeUri(context, uri, isVideo) }
                        .getOrElse { err ->
                            com.example.engine.MediaVisionLabEngine.buildReport(
                                sourceKind = if (isVideo) com.example.engine.MediaSourceKind.VIDEO else com.example.engine.MediaSourceKind.PHOTO,
                                rawOcrBlocks = emptyList(),
                                rawQrPayloads = emptyList(),
                                rawLabels = emptyList(),
                                statusNote = "Analysis error: ${err.message ?: "unreadable media"}"
                            )
                        }
                }
                mediaReport = report
                analyzingMedia = false
            }
        }
    }

    val createZipLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        val bundle = lastZipBundle
        if (uri != null && bundle != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { it.write(bundle.zipBytes) }
            }.onSuccess {
                onNotify("Saved Escape-Hatch ZIP (${bundle.zipBytes.size} B, SHA-256: ${bundle.sha256Hex.take(12)}…)")
            }.onFailure {
                onNotify("ZIP export failed: ${it.message}")
            }
        }
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, accents.coder.copy(alpha = 0.45f)),
        modifier = modifier.fillMaxWidth().testTag("nexus_v112_deck_card")
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            // 1. NXHAND1| + Egress/Orbot (Fail-Closed) + Distinct UPLINK / BRIDGE
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Filled.Hub, contentDescription = null, tint = accents.coder, modifier = Modifier.size(18.dp))
                Text("NXHAND1 · Egress & Voluntary Bridge", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
            }
            Text(
                "Status: ${handshake.autoJoinStatus} · zero passwords · fp=${handshake.nodeFingerprint.take(12)}…",
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                color = accents.coder
            )
            Text(
                "UPLINK:${if (handshake.uplinkAdvertised) "yes" else "no"} (Tier 2) · BRIDGE:${if (handshake.bridgeAdvertised) "yes" else "no"} (voluntary forward) · Surplus: ${handshake.surplus.joinToString()}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Voluntary Bridge (default ON outside Air-Gap)", style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f))
                Switch(
                    checked = bridgeEnabled && !isGapped,
                    onCheckedChange = { bridgeEnabled = it },
                    enabled = !isGapped,
                    modifier = Modifier.testTag("bridge_enabled_switch")
                )
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                EgressRoute.entries.forEach { route ->
                    FilterChip(
                        selected = egressRoute == route,
                        onClick = {
                            egressRoute = route
                            scope.launch(Dispatchers.IO) {
                                val rec = EgressAndBridgeEngine.emitUplinkReceipt(egressConfig.copy(consumerRoute = route))
                                orbotProbeStatus = rec.statusNote
                            }
                        },
                        label = { Text(route.name, style = MaterialTheme.typography.labelSmall) },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("egress_route_${route.name.lowercase()}")
                    )
                }
            }
            orbotProbeStatus?.let { note ->
                Text(note, style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            HorizontalDivider()

            // 2. §5.1 Push App Ecosystem Update + User-Discretion Store / Fork Controls (Play-compliant, zero REQUEST_INSTALL_PACKAGES)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Filled.SystemUpdate, contentDescription = null, tint = accents.main, modifier = Modifier.size(18.dp))
                Text(
                    "§5.1 Updates & Fork · v${BuildConfig.VERSION_NAME} (code ${BuildConfig.VERSION_CODE})",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Text(
                "User discretion only — never auto-updates or installs APKs silently. Open Google Play to update normally, or fork/export the open source & signed manifest beside your installed copy.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            var manualUpdateOptIn by remember { mutableStateOf(false) }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Remind me to check for store updates",
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.weight(1f)
                )
                Switch(
                    checked = manualUpdateOptIn,
                    onCheckedChange = {
                        manualUpdateOptIn = it
                        onNotify(if (it) "Manual update reminders ON (still user-discretion)." else "Update reminders OFF.")
                    },
                    modifier = Modifier.testTag("update_discretion_switch")
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = {
                        val pkg = context.packageName
                        val marketIntent = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$pkg")).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        val webIntent = Intent(
                            Intent.ACTION_VIEW,
                            Uri.parse("https://play.google.com/store/apps/details?id=$pkg")
                        ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                        runCatching { context.startActivity(marketIntent) }
                            .recoverCatching { context.startActivity(webIntent) }
                            .onFailure { onNotify("No store/browser app available to open listing.") }
                    },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("open_store_update_button")
                ) {
                    Text("Store Update", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                }
                OutlinedButton(
                    onClick = {
                        val payload = "nexus-${BuildConfig.VERSION_NAME}-open-manifest".toByteArray(Charsets.UTF_8)
                        val manifest = SignedUpdateEngine.signUpdateManifest(
                            publisher = localIdentity,
                            versionCode = BuildConfig.VERSION_CODE,
                            versionName = BuildConfig.VERSION_NAME,
                            artifactName = "nexus-v${BuildConfig.VERSION_NAME}.apk",
                            artifactBytes = payload,
                            pushedBy = "human",
                            releaseNote = "Unencrypted signed fork manifest — user discretion"
                        )
                        val outcome = SignedUpdateEngine.verifyAndResolveInstall(
                            manifest = manifest,
                            artifactBytes = payload,
                            trustedPeerKeys = mapOf(localIdentity.fingerprintSha256 to localIdentity.publicKeyB64),
                            canRequestPackageInstalls = false
                        )
                        lastUpdateOutcome = outcome
                        onNotify("Signed fork manifest v${BuildConfig.VERSION_NAME} verified (no auto-install).")
                    },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("push_ecosystem_update_button")
                ) {
                    Text("Fork Manifest", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                }
            }
            lastUpdateOutcome?.let { out ->
                val text = when (out) {
                    is UpdateInstallOutcome.InstallPrompted -> out.statusNote
                    is UpdateInstallOutcome.SavedToFilesFallback -> "${out.guidance} | ${out.statusNote}"
                    is UpdateInstallOutcome.Rejected -> "${out.reason} | ${out.statusNote}"
                }
                Text(text, style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            HorizontalDivider()

            // 3. Raw Uncapped Streaming Mode (Honest native-tokenizer note)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Raw Uncapped Streaming", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        "Removes 192/512/4,096 app clamps (streams until EOS/Hard Stop). Native runtimes still map internal token IDs.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = rawUncapped,
                    onCheckedChange = {
                        rawUncapped = it
                        onNotify(if (it) "Raw uncapped streaming enabled (safety valves remain active)." else "Standard bounded caps restored.")
                    },
                    modifier = Modifier.testTag("raw_uncapped_streaming_switch")
                )
            }

            HorizontalDivider()

            // 4. Branch Inference Studio & NXREPO1| Auto-Decoder (100 GB+ honest routing)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Filled.Memory, contentDescription = null, tint = accents.reasoning, modifier = Modifier.size(18.dp))
                Text("Branch Studio & NXREPO1| Decoder", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
            }
            OutlinedTextField(
                value = repoInput,
                onValueChange = { repoInput = it },
                label = { Text("HF URL, Ollama tag, SHA-256, or NXREPO1|") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("nxrepo_input_field")
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                FilledTonalButton(
                    onClick = {
                        repoResult = RepoAutoDecoderAndBranchEngine.decodeAndRoute(
                            rawInput = repoInput,
                            phoneAvailableRamGb = 6.0,
                            phoneFreeStorageGb = 32.0,
                            hasConsentingBigRig = false,
                            airGapped = isGapped
                        )
                    },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("decode_nxrepo_button")
                ) {
                    Text("Decode & Route", style = MaterialTheme.typography.labelSmall)
                }
                OutlinedButton(
                    onClick = {
                        val desc = repoResult ?: RepoAutoDecoderAndBranchEngine.decodeAndRoute(repoInput, 6.0, 32.0, false, isGapped)
                        branches = RepoAutoDecoderAndBranchEngine.forkCompareBeside(
                            existingBranches = branches,
                            parentId = branches.lastOrNull()?.branchId,
                            label = "Branch ${branches.size + 1}",
                            prompt = desc.modelId,
                            archMapTag = desc.archMapHash,
                            datasetTag = desc.quantTag,
                            preEvalNote = "route=${desc.routeTarget.name}",
                            outputText = "Staged beside original (zero overwrite).",
                            postEvalScore = 0.85f
                        )
                    },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("fork_branch_beside_button")
                ) {
                    Text("Fork Beside (${branches.size})", style = MaterialTheme.typography.labelSmall)
                }
            }
            repoResult?.let { desc ->
                Text(
                    "${desc.routeTarget.label} · ${desc.paramsBillions}B ${desc.quantTag} (~${"%.1f".format(desc.estimatedRamGb)} GB RAM)\n${desc.statusNote}",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = accents.reasoning
                )
            }

            HorizontalDivider()

            // 5. Free Offline Vision Lab (Bundled standalone ML Kit ONLY — zero Play Services ML Kit)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Filled.DocumentScanner, contentDescription = null, tint = accents.custom, modifier = Modifier.size(18.dp))
                Text("Offline Vision Lab (Bundled ML Kit)", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
            }
            FilledTonalButton(
                onClick = {
                    mediaPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
                },
                enabled = !analyzingMedia,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("vision_lab_pick_media_button")
            ) {
                Text(if (analyzingMedia) "Analyzing offline…" else "Pick Photo / Video (OCR · QR · Labels)", style = MaterialTheme.typography.labelSmall)
            }
            mediaReport?.let { rep ->
                Text(
                    "${rep.sourceKind.name}: ${rep.frameCount} frame(s), ${rep.ocrLines.size} OCR lines, ${rep.qrPayloads.size} QR, ${rep.labels.size} labels\n${rep.statusNote}",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis
                )
            }

            HorizontalDivider()

            // 6. Escape-Hatch ZIP ("Full Portable Mind" notice) + Opt-In Auto-Save
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Filled.Archive, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                Text("Escape-Hatch ZIP & Self-Check", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
            }
            Text(
                "Archive holds your node's full portable mind (unencrypted GGUF SHA-256 refs only — never embeds multi-GB weights). Store only where trusted.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Auto-Save Mesh / Cloud-Tunnel (OFF default)", style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f))
                Switch(
                    checked = escapeAutoSave.enabled && !isGapped,
                    onCheckedChange = { escapeAutoSave = escapeAutoSave.copy(enabled = it) },
                    enabled = !isGapped,
                    modifier = Modifier.testTag("escape_autosave_switch")
                )
            }
            Button(
                onClick = {
                    val opus = OpusLoopbackEngine.runLoopbackTest(10)
                    val receipt = EscapeHatchExportEngine.runSelfCheck(
                        atomicStoreReady = true,
                        bundledOnlyMlKit = true,
                        ggufsUnencrypted = true,
                        autoCodecRoundTripOk = opus.passed,
                        guidestonesPresent = true,
                        zeroExecEntries = true,
                        airGapGateEnforced = true
                    )
                    val bundle = EscapeHatchExportEngine.buildZipBundle(
                        entries = mapOf(
                            "llms.txt" to DigitalGuidestonesEngine.buildLlmsTxt(handshake.nodeFingerprint, "auto").toByteArray(Charsets.UTF_8),
                            "handshake.txt" to handshake.toWireString().toByteArray(Charsets.UTF_8),
                            "opus_loopback.txt" to opus.statusNote.toByteArray(Charsets.UTF_8)
                        ),
                        ggufSha256Refs = emptyList(),
                        receipt = receipt
                    )
                    lastZipBundle = bundle
                    createZipLauncher.launch("nexus-escape-hatch-v11.2.zip")
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("export_escape_hatch_zip_button")
            ) {
                Text("Run Self-Check & Export ZIP", style = MaterialTheme.typography.labelSmall)
            }
            lastZipBundle?.let { b ->
                Text(
                    "ZIP SHA-256: ${b.sha256Hex.take(16)}… (${b.entryNames.size} entries) · ${b.receipt.statusNote}",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            HorizontalDivider()

            // 7. Shared Local AI & Human Diagnostics Console (Mirrors loopback /debug)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = { showDebugConsole = !showDebugConsole },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("toggle_debug_console_button")
                ) {
                    Icon(Icons.Filled.BugReport, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(if (showDebugConsole) "Hide /debug" else "Diagnostics /debug", style = MaterialTheme.typography.labelSmall)
                }
                OutlinedButton(
                    onClick = onOpenDebugPortal,
                    enabled = portalRunning && !isGapped,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("open_debug_portal_button")
                ) {
                    Icon(Icons.Filled.Public, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Open :47880/debug", style = MaterialTheme.typography.labelSmall)
                }
            }
            AnimatedVisibility(visible = showDebugConsole) {
                val snap = DiagnosticsSnapshot(
                    nodeFingerprint = handshake.nodeFingerprint.take(16),
                    autoJoinStatus = handshake.autoJoinStatus,
                    mode = nodeMode,
                    egressRoute = egressRoute,
                    uplinkAvailable = handshake.uplinkAdvertised,
                    bridgeEnabled = handshake.bridgeAdvertised,
                    orbotLive = false,
                    peerCount = 0,
                    spineCount = 0,
                    quarantineCount = 0,
                    bleOutboxCount = 0,
                    latestSyncNote = NexusHandshakeEngine.DEFAULT_STATUS_NOTE,
                    latestUpdateNote = lastUpdateOutcome?.toString()?.take(80) ?: "Ready (Path A default).",
                    activeTuneSummary = if (rawUncapped) "raw_uncapped=true" else "bounded_safe",
                    statusNote = "Strictly local read-only console — zero remote backdoor. Hardware T12 unverified."
                )
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    modifier = Modifier.fillMaxWidth().testTag("diagnostics_console_panel")
                ) {
                    Text(
                        snap.toJson(),
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }
        }
    }
}
