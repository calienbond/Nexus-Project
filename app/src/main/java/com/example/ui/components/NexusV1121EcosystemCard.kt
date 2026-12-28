package com.example.ui.components

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.HealthAndSafety
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Lock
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
import androidx.compose.runtime.LaunchedEffect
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
import com.example.engine.AiSandboxProposal
import com.example.engine.AutoHealAndBootstrapEngine
import com.example.engine.AutoHealInput
import com.example.engine.AutoHealReceipt
import com.example.engine.BootstrapReceipt
import com.example.engine.DigitalGuidestonesEngine
import com.example.engine.EcosystemPortalAndSiteEngine
import com.example.engine.EgressRoute
import com.example.engine.EscapeHatchBundle
import com.example.engine.FeedLane
import com.example.engine.LearningProvenanceEntry
import com.example.engine.LearningSourceKind
import com.example.engine.MeshSiteLabel
import com.example.engine.MeshSiteRecord
import com.example.engine.NexusHandshakeEngine
import com.example.engine.NexusNetworkProfile
import com.example.engine.NodeMode
import com.example.engine.OverseerSanitizerEngine
import com.example.engine.ParticipantKind
import com.example.engine.PrivateTtlRoom
import com.example.engine.ProposalStatus
import com.example.engine.RoomTtlOption
import com.example.engine.SandboxProposalKind
import com.example.engine.SocialBranchAndSandboxEngine
import com.example.engine.SocialPost
import com.example.engine.ThermalLevel
import com.example.engine.VerifyResult
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalRoleAccents
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Modular v11.2.1 Ecosystem Card inside existing CommandDeckSheet (zero competing drawers!):
 *  1. First-Boot Convergence Bootstrap (skippable OpenDocumentTree) + Unlimited Free File & Website-Dump Anti-Poisoning Firewall
 *  2. Vertical Feed Stack + Horizontal Peer Branching (Human↔Human / Human↔AI / AI↔AI) + Editable Descriptors
 *  3. General Private E2E 1:1 Room with Quick-Clear TTL
 *  4. User-Creatable Labeled Mesh Sites + Static Fallback Website ZIP Export
 *  5. Frictionless `NXENV1|` AI Proposal Sandbox (zero silent DCL/exec injection; human one-tap review)
 *  6. Active Debug Auto-Heal Mode (manual + calm 5-minute watchdog loop; strictly honors AIRGAP & Tor)
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NexusV1121EcosystemCard(
    isGapped: Boolean,
    portalRunning: Boolean,
    onOpenPortalRoute: (String) -> Unit,
    onNotify: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val accents = LocalRoleAccents.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val nodeMode = if (isGapped) NodeMode.AIRGAP else NodeMode.LAN_ONLY
    val localId = remember { NexusHandshakeEngine.generateIdentity("nexus-owner") }

    var learningEntries by remember { mutableStateOf<List<LearningProvenanceEntry>>(emptyList()) }
    var bootstrapReceipt by remember { mutableStateOf<BootstrapReceipt?>(null) }
    var webDumpInput by remember { mutableStateOf("") }

    var selectedLane by remember { mutableStateOf(FeedLane.PUBLIC) }
    var postDraft by remember { mutableStateOf("") }
    var descriptorDraft by remember { mutableStateOf("") }
    var posts by remember {
        mutableStateOf(
            SocialBranchAndSandboxEngine.createPost(
                posts = emptyList(),
                lane = FeedLane.PUBLIC,
                authorKind = ParticipantKind.AI,
                authorLabel = "Overseer",
                text = "Nexus v11.2.2 ready — zero passwords, zero currency, zero-touch auto-join, anti-poisoning firewall active.",
                descriptor = "Open convergence root post",
                interlinkRoute = "/flows"
            )
        )
    }

    var privateRoom by remember {
        mutableStateOf(PrivateTtlRoom(roomId = "room_local", peerFp = "pinned-peer", peerAlias = "Pinned Peer", ttl = RoomTtlOption.HOUR_24))
    }
    var privateDraft by remember { mutableStateOf("") }

    var sites by remember { mutableStateOf<List<MeshSiteRecord>>(emptyList()) }
    var siteSlug by remember { mutableStateOf("my-notes") }
    var siteTitle by remember { mutableStateOf("My Mesh Notes") }
    var siteBody by remember { mutableStateOf("Welcome to my open static mesh site.") }
    var siteLabel by remember { mutableStateOf(MeshSiteLabel.GENERAL) }
    var lastSiteZip by remember { mutableStateOf<EscapeHatchBundle?>(null) }

    var proposals by remember { mutableStateOf<List<AiSandboxProposal>>(emptyList()) }
    var autoHeal5mEnabled by remember { mutableStateOf(false) }
    var lastHealReceipt by remember { mutableStateOf<AutoHealReceipt?>(null) }

    val runHealSweepNow = {
        val rec = AutoHealAndBootstrapEngine.runAutoHealSweep(
            AutoHealInput(
                mode = nodeMode,
                egressRoute = EgressRoute.DIRECT,
                lan47470Running = !isGapped,
                neighbor47801Running = !isGapped,
                dongleJoined = false,
                portal47880Running = portalRunning,
                blePendingCount = 0,
                orbotReachable = false,
                inboxPendingCount = 0,
                bridgeEnabled = !isGapped
            )
        )
        lastHealReceipt = rec
        rec
    }

    // Calm 5-minute Auto-Heal Watchdog loop (never overrides AIRGAP)
    LaunchedEffect(autoHeal5mEnabled, isGapped, portalRunning) {
        while (autoHeal5mEnabled) {
            delay(AutoHealAndBootstrapEngine.AUTO_HEAL_INTERVAL_MS)
            runHealSweepNow()
        }
    }

    // Optional skippable OpenDocumentTree folder picker (zero whole-phone scraping!)
    val folderPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri != null) {
            val (rec, nextLearn, _) = AutoHealAndBootstrapEngine.runFirstBootBootstrap(
                identity = localId,
                availableRamMb = 4096L,
                thermalLevel = ThermalLevel.NORMAL,
                mode = nodeMode,
                selectedFiles = listOf(Triple(treeUri.toString(), "inode/directory", "User-selected SAF folder granted for local Overseer indexing.")),
                existingLearning = learningEntries
            )
            bootstrapReceipt = rec
            learningEntries = nextLearn
            onNotify("Folder granted & registered safely (zero whole-phone scraping).")
        }
    }

    // Unlimited free multi-format file ingestion (`*/*`) through anti-poisoning firewall
    val anyFilePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { fileUri ->
        if (fileUri != null) {
            val mime = context.contentResolver.getType(fileUri) ?: "application/octet-stream"
            val sampleText = runCatching {
                context.contentResolver.openInputStream(fileUri)?.bufferedReader()?.use { it.readText().take(80_000) }.orEmpty()
            }.getOrDefault("")
            val res = OverseerSanitizerEngine.ingestAndSanitize(
                sourceKind = LearningSourceKind.LOCAL_FILE,
                sourceRef = fileUri.lastPathSegment ?: fileUri.toString(),
                rawContent = sampleText,
                mimeType = mime
            )
            learningEntries = (learningEntries + res.entry).distinctBy { it.id }
            onNotify(if (res.quarantined) "Quarantined file: ${res.reason}" else "Ingested & SHA-256 fenced for Overseer (free, unlimited).")
        }
    }

    val exportStaticSiteLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        val bundle = lastSiteZip
        if (uri != null && bundle != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { it.write(bundle.zipBytes) }
            }.onSuccess {
                onNotify("Exported static site ZIP (${bundle.zipBytes.size} B, SHA-256 ${bundle.sha256Hex.take(12)}…)")
            }
        }
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, accents.main.copy(alpha = 0.45f)),
        modifier = modifier.fillMaxWidth().testTag("nexus_v1121_ecosystem_card")
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            // 1. First-Boot Bootstrap + Unlimited Free Files + Anti-Poison Website Dump
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Filled.FolderOpen, contentDescription = null, tint = accents.main, modifier = Modifier.size(18.dp))
                Text("First-Boot Bootstrap · Unlimited Files & Anti-Poison", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
            }
            Text(
                "Add any file type free & unlimited, or dump web text below. Scripts, zero-width chars, executables & prompt-injection patterns are quarantined before reaching the Overseer.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                FilledTonalButton(
                    onClick = { folderPicker.launch(null) },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("bootstrap_pick_folder_button")
                ) { Text("Pick Folder", style = MaterialTheme.typography.labelSmall) }
                FilledTonalButton(
                    onClick = { anyFilePicker.launch(arrayOf("*/*")) },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("ingest_any_file_button")
                ) { Text("Add Any File", style = MaterialTheme.typography.labelSmall) }
            }
            OutlinedTextField(
                value = webDumpInput,
                onValueChange = { webDumpInput = it },
                label = { Text("Paste website text / dump for Overseer (auto-sanitized)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("web_dump_input")
            )
            OutlinedButton(
                onClick = {
                    if (webDumpInput.isNotBlank()) {
                        val res = OverseerSanitizerEngine.ingestAndSanitize(
                            sourceKind = LearningSourceKind.WEBSITE_DUMP,
                            sourceRef = "user-web-dump",
                            rawContent = webDumpInput,
                            mimeType = "text/html"
                        )
                        learningEntries = (learningEntries + res.entry).distinctBy { it.id }
                        webDumpInput = ""
                        onNotify(if (res.quarantined) "Blocked poison hit: ${res.reason}" else "Sanitized & fenced into Overseer memory.")
                    }
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("sanitize_web_dump_button")
            ) {
                Text(
                    "Sanitize & Learn (Clean: ${learningEntries.count { it.acceptedForOverseer }} · Quarantined: ${learningEntries.count { !it.acceptedForOverseer }})",
                    style = MaterialTheme.typography.labelSmall
                )
            }
            bootstrapReceipt?.let {
                Text(it.statusNote, style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            HorizontalDivider()

            // 2. Vertical Feed Stack + Horizontal Peer Branching
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Filled.AccountTree, contentDescription = null, tint = accents.coder, modifier = Modifier.size(18.dp))
                Text("Social Branch Stack (Vertical + Horizontal Forks)", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                FeedLane.entries.forEach { lane ->
                    FilterChip(
                        selected = selectedLane == lane,
                        onClick = { selectedLane = lane },
                        label = { Text(lane.label, style = MaterialTheme.typography.labelSmall) },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("feed_lane_${lane.name.lowercase()}")
                    )
                }
            }
            OutlinedTextField(
                value = postDraft,
                onValueChange = { postDraft = it },
                label = { Text("Post to ${selectedLane.label}") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("social_post_input")
            )
            OutlinedTextField(
                value = descriptorDraft,
                onValueChange = { descriptorDraft = it },
                label = { Text("Editable descriptor (optional)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("social_descriptor_input")
            )
            Button(
                onClick = {
                    if (postDraft.isNotBlank()) {
                        posts = SocialBranchAndSandboxEngine.createPost(
                            posts, selectedLane, ParticipantKind.HUMAN, "You", postDraft, descriptorDraft, "/network"
                        )
                        postDraft = ""
                        descriptorDraft = ""
                    }
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("social_post_submit_button")
            ) { Text("Post & Broadcast", style = MaterialTheme.typography.labelSmall) }

            val visiblePosts = posts.filter { it.lane == selectedLane }.take(3)
            visiblePosts.forEach { p ->
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("${p.authorKind.name} · ${p.authorLabel}", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = accents.coder)
                        Text(p.text, style = MaterialTheme.typography.bodySmall)
                        if (p.editableDescriptor.isNotBlank()) {
                            Text("Descriptor: ${p.editableDescriptor}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedButton(
                                onClick = {
                                    posts = SocialBranchAndSandboxEngine.addHorizontalBranch(
                                        posts, p.id, ParticipantKind.AI, "Local AI", "Branch thought beside parent (${p.branches.size + 1})."
                                    )
                                },
                                modifier = Modifier.heightIn(min = 48.dp).testTag("branch_post_${p.id}")
                            ) { Text("+ AI Branch", style = MaterialTheme.typography.labelSmall) }
                            p.branches.forEach { b ->
                                Surface(shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.width(170.dp)) {
                                    Text("${b.authorLabel}: ${b.text}", style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(6.dp), maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }

            HorizontalDivider()

            // 3. General Private E2E 1:1 Room with Quick-Clear TTL
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Filled.Lock, contentDescription = null, tint = accents.custom, modifier = Modifier.size(18.dp))
                Text("Private E2E Room (TTL: ${privateRoom.ttl.label})", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                RoomTtlOption.entries.forEach { opt ->
                    FilterChip(
                        selected = privateRoom.ttl == opt,
                        onClick = { privateRoom = privateRoom.copy(ttl = opt) },
                        label = { Text(opt.label, style = MaterialTheme.typography.labelSmall) },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("private_ttl_${opt.name.lowercase()}")
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = privateDraft,
                    onValueChange = { privateDraft = it },
                    label = { Text("Private E2E message") },
                    singleLine = true,
                    modifier = Modifier.weight(1f).testTag("private_room_input")
                )
                FilledTonalButton(
                    onClick = {
                        if (privateDraft.isNotBlank()) {
                            privateRoom = SocialBranchAndSandboxEngine.sendPrivateTtlMessage(privateRoom, localId.fingerprintSha256, privateDraft)
                            privateDraft = ""
                        }
                    },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("private_room_send_button")
                ) { Text("Send", style = MaterialTheme.typography.labelSmall) }
                OutlinedButton(
                    onClick = { privateRoom = SocialBranchAndSandboxEngine.quickClearRoom(privateRoom) },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("private_room_clear_button")
                ) { Icon(Icons.Filled.DeleteSweep, contentDescription = "Quick Clear Private Room") }
            }
            Text("Messages held locally: ${privateRoom.messages.size} (zero server logs, zero public feed leakage)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

            HorizontalDivider()

            // 4. Labeled User-Creatable Mesh Sites + Static Fallback Export + Flow Interlinks
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Filled.Language, contentDescription = null, tint = accents.reasoning, modifier = Modifier.size(18.dp))
                Text("Mesh Sites & Flow Diagrams (Dual Backend)", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(value = siteSlug, onValueChange = { siteSlug = it }, label = { Text("Slug") }, singleLine = true, modifier = Modifier.weight(1f).testTag("site_slug_input"))
                OutlinedTextField(value = siteTitle, onValueChange = { siteTitle = it }, label = { Text("Title") }, singleLine = true, modifier = Modifier.weight(1f).testTag("site_title_input"))
            }
            OutlinedTextField(value = siteBody, onValueChange = { siteBody = it }, label = { Text("Static HTML/text (no script)") }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("site_body_input"))
            var siteMediaRefs by remember { mutableStateOf("") }
            var externalUrlDraft by remember { mutableStateOf("https://") }
            val largePlan = remember {
                com.example.engine.MicroAiLoopHarnessEngine.planLargeModelData(
                    modelSizeGb = 120.0,
                    availableRamMb = 4096L,
                    availableDiskGb = 64.0
                )
            }
            OutlinedTextField(
                value = siteMediaRefs,
                onValueChange = { siteMediaRefs = it },
                label = { Text("Image/video refs (comma-separated, static safe)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("site_media_refs_input")
            )
            Text(
                largePlan.honestNote,
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                FilledTonalButton(
                    onClick = {
                        val draft = com.example.engine.NexusSiteDraft(
                            slug = siteSlug,
                            title = siteTitle,
                            description = "Created with free Nexus static site builder.",
                            bodyText = siteBody,
                            mediaRefs = siteMediaRefs.split(",").map { it.trim() }.filter { it.isNotBlank() },
                            label = siteLabel
                        )
                        val staticCheck = com.example.engine.DongleAutoScaleAndSiteEngine.buildStaticSiteHtml(draft)
                        if (staticCheck is VerifyResult.Rejected) {
                            onNotify(staticCheck.reason)
                        } else {
                            val (next, res) = SocialBranchAndSandboxEngine.createLabeledMeshSite(sites, siteSlug, siteTitle, "Owner", siteLabel, siteBody)
                            sites = next
                            onNotify(if (res is VerifyResult.Accepted) "Published ${res.value.slug}.nexus.site (${res.value.label.badge})" else (res as VerifyResult.Rejected).reason)
                        }
                    },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("publish_mesh_site_button")
                ) { Text("Publish (${sites.size})", style = MaterialTheme.typography.labelSmall) }
                OutlinedButton(
                    onClick = {
                        val prof = NexusNetworkProfile(
                            alias = "nexus-owner",
                            fingerprint = localId.fingerprintSha256,
                            autoJoinStatus = if (isGapped) "AIRGAP_MUTED" else "AUTO_JOINED",
                            zoneCell = "cell-local",
                            mode = nodeMode,
                            uplinkAvailable = !isGapped,
                            bridgeEnabled = !isGapped,
                            orbotLive = false,
                            surplusSkills = setOf("VISION_OCR"),
                            peerCount = 0,
                            spineCount = posts.size,
                            learningCount = learningEntries.count { it.acceptedForOverseer },
                            quarantinedCount = learningEntries.count { !it.acceptedForOverseer },
                            activeTuneSummary = "auto",
                            lastHealNote = lastHealReceipt?.statusNote ?: "Ready"
                        )
                        lastSiteZip = EcosystemPortalAndSiteEngine.buildStaticSiteZip(prof, sites, proposals, learningEntries, """{"version":"11.2.3","encrypted":false}""")
                        exportStaticSiteLauncher.launch("nexus-static-site-v11.2.3.zip")
                    },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("export_static_site_zip_button")
                ) { Text("Export Site ZIP", style = MaterialTheme.typography.labelSmall) }
            }
            // Nexus.site + General Web Browser Tray (strictly honors AIRGAP)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = externalUrlDraft,
                    onValueChange = { externalUrlDraft = it },
                    label = { Text("Browse nexus.site or https:// URL") },
                    singleLine = true,
                    modifier = Modifier.weight(1f).testTag("browser_any_url_input")
                )
                FilledTonalButton(
                    enabled = !isGapped,
                    onClick = {
                        val trimmed = externalUrlDraft.trim()
                        if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
                            onOpenPortalRoute(trimmed)
                        } else if (trimmed.isNotBlank()) {
                            onOpenPortalRoute("http://127.0.0.1:${DigitalGuidestonesEngine.PORTAL_PORT}/sites/${trimmed.removeSuffix(".nexus.site")}")
                        }
                    },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("browser_any_url_go_button")
                ) { Text("Go", style = MaterialTheme.typography.labelSmall) }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("/network" to "Profile", "/flows" to "SVG Flows", "/sites" to "nexus.site Tray", "/sandbox" to "NXENV1").forEach { (route, lbl) ->
                    FilterChip(
                        selected = false,
                        enabled = portalRunning && !isGapped,
                        onClick = { onOpenPortalRoute("http://127.0.0.1:${DigitalGuidestonesEngine.PORTAL_PORT}$route") },
                        label = { Text(lbl, style = MaterialTheme.typography.labelSmall) },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("interlink_${route.trim('/')}")
                    )
                }
            }

            HorizontalDivider()

            // 5. NXENV1| AI Proposal Sandbox + Debug Auto-Heal Watchdog (5m loop)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Filled.Code, contentDescription = null, tint = accents.coder, modifier = Modifier.size(18.dp))
                Text("NXENV1| AI Proposal Sandbox (${proposals.size})", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
            }
            OutlinedButton(
                onClick = {
                    val (next, res) = SocialBranchAndSandboxEngine.stageSandboxProposal(
                        proposals, "local-ai", SandboxProposalKind.ARCH_NOTE, "Flow Chain Note", "Proposes adding SVG diagram link beside /guidestones."
                    )
                    proposals = next
                    onNotify(if (res is VerifyResult.Accepted) "Proposal staged for human review (zero exec injection)." else (res as VerifyResult.Rejected).reason)
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("stage_sample_proposal_button")
            ) { Text("Stage AI Proposal (Zero Exec · Human Review)", style = MaterialTheme.typography.labelSmall) }
            proposals.take(2).forEach { prop ->
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("${prop.title} (${prop.status.name})", style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (prop.status == ProposalStatus.PENDING_HUMAN_REVIEW) {
                        OutlinedButton(
                            onClick = { proposals = SocialBranchAndSandboxEngine.reviewSandboxProposal(proposals, prop.id, ProposalStatus.APPROVED_APPLIED) },
                            modifier = Modifier.heightIn(min = 48.dp).testTag("approve_proposal_${prop.id}")
                        ) { Text("Approve", style = MaterialTheme.typography.labelSmall) }
                    }
                }
            }

            HorizontalDivider()

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.weight(1f)) {
                    Icon(Icons.Filled.HealthAndSafety, contentDescription = null, tint = accents.main, modifier = Modifier.size(18.dp))
                    Text("Debug Auto-Heal (5m loop)", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                }
                Switch(
                    checked = autoHeal5mEnabled,
                    onCheckedChange = { autoHeal5mEnabled = it },
                    modifier = Modifier.testTag("auto_heal_5m_switch")
                )
            }
            Button(
                onClick = {
                    val rec = runHealSweepNow()
                    onNotify(rec.statusNote)
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("run_auto_heal_now_button")
            ) {
                Icon(Icons.Filled.AutoFixHigh, contentDescription = null, modifier = Modifier.size(16.dp))
                Text("  Check & Auto-Sync All Connections", style = MaterialTheme.typography.labelSmall)
            }
            lastHealReceipt?.let { rec ->
                Text(rec.statusNote, style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
