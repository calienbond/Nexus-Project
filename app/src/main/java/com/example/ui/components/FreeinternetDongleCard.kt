package com.example.ui.components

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
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.engine.AndroidGatewayInterfaceReader
import com.example.engine.DongleAutoScaleAndSiteEngine
import com.example.engine.DongleLanSpec
import com.example.engine.DongleLinkParams
import com.example.engine.DonglePresenceState
import com.example.engine.DongleUplinkClassification
import com.example.engine.FreeinternetDongleState
import com.example.engine.GatewayNodePlatform
import com.example.engine.GatewaySecurityMode
import com.example.engine.GatewaySharingLimits
import com.example.engine.NexusConnectivityGatewayEngine
import com.example.engine.NexusConnectivityGatewayState
import com.example.engine.ThermalLevel
import com.example.engine.UpstreamDecisionLabel
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalRoleAccents
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Full Nexus Connectivity Gateway & optional Freewifi LTE/MiFi Dongle card.
 *
 * - Strictly separates local Wi-Fi AP / Dongle LAN from real validated internet uplink.
 * - Reads real device upstream interfaces via [AndroidGatewayInterfaceReader] (zero mock data).
 * - Enforces zero public admin exposure & zero automatic private device access.
 * - Never hardcodes credentials/passphrases; user enters passphrase at runtime if needed.
 * - Preserves full Freewifi dongle RF/DHCP/firewall/port-map spec alongside Auto-Scale/Auto-Tune.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FreeinternetDongleCard(
    state: FreeinternetDongleState,
    onScanNow: () -> Unit,
    onFlushQueue: () -> Unit,
    airGapped: Boolean = false,
    modifier: Modifier = Modifier
) {
    val accents = LocalRoleAccents.current
    val context = LocalContext.current
    val timeFmt = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }

    var gatewayState by remember {
        mutableStateOf(
            runCatching { com.example.engine.NexusPersistentStateStore.loadGateway(context) }
                .getOrDefault(NexusConnectivityGatewayState())
        )
    }
    var gwDraft by remember { mutableStateOf(gatewayState.dongleProfile.gatewayIp) }
    var portDraft by remember { mutableStateOf(DongleLanSpec.PORT.toString()) }
    var ssidDraft by remember { mutableStateOf(gatewayState.dongleProfile.ssid) }
    var passphraseDraft by remember { mutableStateOf("") }
    var showPassphrase by remember { mutableStateOf(false) }
    var mtuDraft by remember { mutableStateOf("1420") }
    var channelDraft by remember { mutableStateOf(DongleLanSpec.CHANNEL_MODE) }
    var autoScale by remember { mutableStateOf(true) }
    var autoTune by remember { mutableStateOf(true) }
    var autoConnect by remember { mutableStateOf(true) }
    var dataCapDraft by remember { mutableStateOf(gatewayState.sharingLimits.dataCapMb.toString()) }
    var tunedReceipt by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(gatewayState) {
        com.example.engine.NexusPersistentStateStore.saveGateway(context, gatewayState)
    }

    LaunchedEffect(state.isJoined, state.knownPeers, airGapped) {
        val realIfaces = runCatching {
            AndroidGatewayInterfaceReader.readInterfaces(context, state.isJoined)
        }.getOrDefault(emptyList())
        gatewayState = NexusConnectivityGatewayEngine.applyInterfaceSnapshot(
            state = gatewayState,
            interfaces = realIfaces,
            dongleJoined = state.isJoined,
            donglePeers = state.knownPeers,
            airGapped = airGapped
        )
    }

    val statusAccent = when {
        airGapped -> MaterialTheme.colorScheme.tertiary
        state.presence == DonglePresenceState.JOINED_LOCAL_ONLY -> accents.custom
        state.presence == DonglePresenceState.LOST_RECOVERING -> accents.reasoning
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val uplinkAccent = when (state.uplinkClassification) {
        DongleUplinkClassification.REAL_UPLINK -> accents.custom
        DongleUplinkClassification.LIMITED_NO_SIM -> accents.reasoning
        DongleUplinkClassification.NONE -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val decisionAccent = when (gatewayState.upstreamDecision.decision) {
        UpstreamDecisionLabel.EGRESS_READY -> accents.custom
        UpstreamDecisionLabel.LOCAL_MESH_ONLY -> accents.reasoning
        UpstreamDecisionLabel.AIRGAP_BLOCKED -> MaterialTheme.colorScheme.error
        UpstreamDecisionLabel.STANDBY -> accents.coder
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, statusAccent.copy(alpha = 0.45f)),
        modifier = modifier.fillMaxWidth().testTag("dongle_status_card")
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = if (state.isJoined) Icons.Filled.Router else Icons.Filled.CloudOff,
                        contentDescription = null,
                        tint = statusAccent,
                        modifier = Modifier.size(18.dp)
                    )
                    Column {
                        Text(
                            "NEXUS CONNECTIVITY GATEWAY · OPTIONAL ADAPTER",
                            style = MaterialTheme.typography.labelMedium,
                            color = statusAccent,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            "${gatewayState.gatewayIdentity} · ${gatewayState.platform.label}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                MetricPill(
                    text = if (state.isJoined) "AP Active" else state.presence.label,
                    accent = statusAccent
                )
            }

            // Critical Distinction & Decision Score
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, decisionAccent.copy(alpha = 0.35f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            gatewayState.upstreamDecision.decision.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = decisionAccent,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            "Score ${gatewayState.upstreamDecision.confidenceScore}%",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = decisionAccent
                        )
                    }
                    Text(
                        gatewayState.upstreamDecision.rationale,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        "Architecture: ${gatewayState.architecturePipeline}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = accents.coder
                    )
                }
            }

            // Gateway Telemetry Readout
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    val activeIf = gatewayState.activeUpstream
                    val connType = activeIf?.let { "${it.adapterType.label} (${it.interfaceName})" } ?: "None detected"
                    val bwText = activeIf?.let { "${"%.1f".format(it.estimatedDownMbps)}↓ / ${"%.1f".format(it.estimatedUpMbps)}↑ Mbps (Q=${it.qualityScore})" } ?: "—"
                    val mbTotal = gatewayState.bytesTransferredTotal / (1024.0 * 1024.0)
                    Text("Connection type: $connType", style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily))
                    Text("Upstream status: ${state.uplinkClassification.label}", style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily), color = uplinkAccent, fontWeight = FontWeight.SemiBold)
                    Text("Local network: ${gatewayState.localNetworkStatusLabel}", style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily))
                    Text("Bandwidth: $bwText · Transferred: ${"%.2f".format(mbTotal)} MB · Uptime: ${gatewayState.uptimeSeconds()}s", style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("Adapter RF: ${DongleLanSpec.WIFI_RADIO_SUMMARY}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("LTE FDD: ${DongleLanSpec.LTE_BANDS} · WCDMA: ${DongleLanSpec.WCDMA_BANDS} (all enabled)", style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily), color = accents.custom)
                    Text("DHCP: ${gatewayState.dongleProfile.dhcpPoolStart}–${gatewayState.dongleProfile.dhcpPoolEnd} (${gatewayState.dongleProfile.subnetMask}) · Lease ${gatewayState.dongleProfile.dhcpLeaseHours}h", style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("Rule: ${DongleLanSpec.PORT_MAP_RULE}", style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily), color = accents.coder)
                    val lastDisc = if (state.lastDiscoveryMs > 0L) timeFmt.format(Date(state.lastDiscoveryMs)) else "never"
                    Text("Peers: ${state.peerCount} (${gatewayState.authorizedParticipantCount} authorized) · Last: $lastDisc · Queue: ${state.queuedMessageCount}", style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            // Modular Platform Selector (Phone / Pi / Router / PC)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                GatewayNodePlatform.entries.forEach { plat ->
                    FilterChip(
                        selected = gatewayState.platform == plat,
                        onClick = { gatewayState = gatewayState.copy(platform = plat) },
                        label = { Text(plat.label, style = MaterialTheme.typography.labelSmall) },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("gw_platform_${plat.name.lowercase()}")
                    )
                }
            }

            // Quick Actions
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = {
                        val realIfaces = runCatching {
                            AndroidGatewayInterfaceReader.readInterfaces(context, state.isJoined)
                        }.getOrDefault(emptyList())
                        gatewayState = NexusConnectivityGatewayEngine.applyInterfaceSnapshot(
                            gatewayState, realIfaces, state.isJoined, state.knownPeers, airGapped
                        )
                        onScanNow()
                    },
                    enabled = !state.scanInProgress,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("dongle_scan_button")
                ) {
                    Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (state.scanInProgress) "Scanning…" else "Scan Gateway", maxLines = 1, style = MaterialTheme.typography.labelSmall)
                }
                OutlinedButton(
                    onClick = onFlushQueue,
                    enabled = state.queuedMessageCount > 0,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("dongle_flush_queue_button")
                ) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Flush (${state.queuedMessageCount})", maxLines = 1, style = MaterialTheme.typography.labelSmall)
                }
            }

            HorizontalDivider()

            // Security & Explicit Sharing Controls
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Filled.Lock, contentDescription = null, tint = accents.custom, modifier = Modifier.size(16.dp))
                Text("SECURITY & SHARING PERMISSIONS", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = accents.custom)
            }
            Text(
                "Hard invariants: Public Admin Exposure BLOCKED · Auto Private Device Access BLOCKED.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf(GatewaySecurityMode.WPA2_AES_PSK, GatewaySecurityMode.WPA3_SAE, GatewaySecurityMode.WPA2_WPA3_TRANSITION).forEach { mode ->
                    FilterChip(
                        selected = gatewayState.securityPolicy.securityMode == mode,
                        onClick = {
                            gatewayState = NexusConnectivityGatewayEngine.updateSecurityPolicy(
                                gatewayState, securityMode = mode
                            )
                        },
                        label = { Text(mode.label, style = MaterialTheme.typography.labelSmall) },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("gw_sec_${mode.name.lowercase()}")
                    )
                }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Client Isolation", style = MaterialTheme.typography.labelSmall)
                Switch(
                    checked = gatewayState.securityPolicy.clientIsolation,
                    onCheckedChange = {
                        gatewayState = NexusConnectivityGatewayEngine.updateSecurityPolicy(gatewayState, clientIsolation = it)
                    },
                    modifier = Modifier.testTag("gw_client_isolation_switch")
                )
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Share Validated Internet (explicit opt-in)", style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f))
                Switch(
                    checked = gatewayState.sharingLimits.sharingEnabled,
                    onCheckedChange = {
                        gatewayState = NexusConnectivityGatewayEngine.updateSharingLimits(
                            gatewayState,
                            gatewayState.sharingLimits.copy(sharingEnabled = it, dataCapMb = dataCapDraft.toLongOrNull() ?: 0L),
                            airGapped = airGapped
                        )
                    },
                    modifier = Modifier.testTag("gw_share_internet_switch")
                )
            }

            // Editable Per-Participant Trust Tiers (Local Mesh vs Share Net vs Revoke)
            if (gatewayState.participants.isNotEmpty()) {
                Text("Participants (${gatewayState.participants.size})", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                gatewayState.participants.take(6).forEach { p ->
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.fillMaxWidth()) {
                        Text(
                            "${p.label} (${p.ipAddress}) · ${p.trustTier.label}",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            listOf(
                                com.example.engine.ParticipantTrustTier.LOCAL_MESH_ALLOWED,
                                com.example.engine.ParticipantTrustTier.INTERNET_SHARED,
                                com.example.engine.ParticipantTrustTier.REVOKED
                            ).forEach { tier ->
                                FilterChip(
                                    selected = p.trustTier == tier,
                                    onClick = {
                                        gatewayState = NexusConnectivityGatewayEngine.setParticipantTrustTier(gatewayState, p.nodeId, tier)
                                    },
                                    label = { Text(tier.label, style = MaterialTheme.typography.labelSmall) },
                                    modifier = Modifier.heightIn(min = 48.dp).testTag("gw_tier_${p.nodeId}_${tier.name.lowercase()}")
                                )
                            }
                        }
                    }
                }
            }

            // Editable Dongle Link Parameters + Auto-Scale / Auto-Tune / Auto-Connect
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "OPTIONAL LOCAL AP PARAMETERS · AUTO-SCALE & AUTO-TUNE",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = accents.main
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(
                            value = gwDraft,
                            onValueChange = { gwDraft = it },
                            label = { Text("Gateway", style = MaterialTheme.typography.labelSmall) },
                            singleLine = true,
                            modifier = Modifier.weight(1.4f).testTag("dongle_param_gateway")
                        )
                        OutlinedTextField(
                            value = portDraft,
                            onValueChange = { portDraft = it },
                            label = { Text("Port", style = MaterialTheme.typography.labelSmall) },
                            singleLine = true,
                            modifier = Modifier.weight(0.8f).testTag("dongle_param_port")
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(
                            value = ssidDraft,
                            onValueChange = { ssidDraft = it },
                            label = { Text("SSID", style = MaterialTheme.typography.labelSmall) },
                            singleLine = true,
                            modifier = Modifier.weight(1.2f).testTag("dongle_param_ssid")
                        )
                        OutlinedTextField(
                            value = mtuDraft,
                            onValueChange = { mtuDraft = it },
                            label = { Text("MTU", style = MaterialTheme.typography.labelSmall) },
                            singleLine = true,
                            modifier = Modifier.weight(0.7f).testTag("dongle_param_mtu")
                        )
                        OutlinedTextField(
                            value = channelDraft,
                            onValueChange = { channelDraft = it },
                            label = { Text("Ch", style = MaterialTheme.typography.labelSmall) },
                            singleLine = true,
                            modifier = Modifier.weight(0.6f).testTag("dongle_param_channel")
                        )
                    }
                    OutlinedTextField(
                        value = passphraseDraft,
                        onValueChange = { passphraseDraft = it },
                        label = { Text("WPA2/WPA3 Passphrase (runtime only)", style = MaterialTheme.typography.labelSmall) },
                        singleLine = true,
                        visualTransformation = if (showPassphrase) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { showPassphrase = !showPassphrase }) {
                                Icon(
                                    imageVector = if (showPassphrase) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                    contentDescription = if (showPassphrase) "Hide passphrase" else "Display passphrase"
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth().testTag("dongle_param_passphrase")
                    )
                    OutlinedTextField(
                        value = dataCapDraft,
                        onValueChange = { dataCapDraft = it },
                        label = { Text("Sharing Data Cap MB (0 = unlimited)", style = MaterialTheme.typography.labelSmall) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("gw_data_cap_input")
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        FilterChip(
                            selected = autoScale,
                            onClick = { autoScale = !autoScale },
                            label = { Text("Auto-Scale", style = MaterialTheme.typography.labelSmall) },
                            modifier = Modifier.heightIn(min = 48.dp).testTag("dongle_autoscale_chip")
                        )
                        FilterChip(
                            selected = autoTune,
                            onClick = { autoTune = !autoTune },
                            label = { Text("Auto-Tune", style = MaterialTheme.typography.labelSmall) },
                            modifier = Modifier.heightIn(min = 48.dp).testTag("dongle_autotune_chip")
                        )
                        FilterChip(
                            selected = autoConnect,
                            onClick = { autoConnect = !autoConnect },
                            label = { Text("Auto-Join", style = MaterialTheme.typography.labelSmall) },
                            modifier = Modifier.heightIn(min = 48.dp).testTag("dongle_autoconnect_chip")
                        )
                    }
                    FilledTonalButton(
                        onClick = {
                            val res = DongleAutoScaleAndSiteEngine.validateAndTuneDongle(
                                raw = DongleLinkParams(
                                    gatewayHost = gwDraft,
                                    port = portDraft.toIntOrNull() ?: DongleLanSpec.PORT,
                                    ssid = ssidDraft,
                                    mtu = mtuDraft.toIntOrNull() ?: 1420,
                                    channel = channelDraft.toIntOrNull() ?: 6,
                                    autoScale = autoScale,
                                    autoTune = autoTune,
                                    autoConnect = autoConnect
                                ),
                                observedPeers = state.peerCount,
                                thermalLevel = ThermalLevel.NORMAL
                            )
                            gatewayState = NexusConnectivityGatewayEngine.updateSharingLimits(
                                gatewayState.copy(
                                    dongleProfile = gatewayState.dongleProfile.copy(
                                        ssid = res.params.ssid,
                                        gatewayIp = res.params.gatewayHost,
                                        securityMode = gatewayState.securityPolicy.securityMode
                                    )
                                ),
                                GatewaySharingLimits(
                                    sharingEnabled = gatewayState.sharingLimits.sharingEnabled,
                                    dataCapMb = dataCapDraft.toLongOrNull() ?: 0L
                                ),
                                airGapped = airGapped
                            )
                            tunedReceipt = res.note
                            onScanNow()
                        },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("dongle_apply_params_button")
                    ) {
                        Text("Apply Gateway Profile & Scan", maxLines = 1, style = MaterialTheme.typography.labelSmall)
                    }
                    tunedReceipt?.let {
                        Text(
                            it,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = accents.custom
                        )
                    }
                }
            }
        }
    }
}
