package com.example.ui.components

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.CellTower
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.WifiTethering
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.engine.FreeWifiAutoHoneState
import com.example.engine.NeighborWifiState
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalRoleAccents
import java.util.Locale

/**
 * Nexus Free Neighbor Wi-Fi Broadcast card:
 * - Real Android LocalOnlyHotspot + runtime Wi-Fi permission request
 * - Real UDP :47801 mesh discovery, guest isolation & per-client rate limiter
 * - Real 4G gateway uplink status + system tethering settings shortcut
 * - Store-and-forward offline queue & honest flow counters (r, dN/dt, b, take·give·store)
 * - Self-hosted WireGuard & Yggdrasil config exports (zero paid systems)
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NeighborWifiCard(
    wifiState: NeighborWifiState,
    swarmOrderR: Float,
    onToggleHotspot: () -> Unit,
    onToggleUdp47801: () -> Unit,
    onBroadcast47801: () -> Unit,
    onOpenTetheringSettings: () -> Unit,
    onToggleGuestIsolation: (Boolean) -> Unit,
    onQueueStoreForward: (String) -> Unit,
    onFlushStoreForward: () -> Unit,
    onClearStoreForward: () -> Unit,
    onExportWireGuard: () -> Unit,
    onExportYggdrasil: () -> Unit,
    onNotify: (String) -> Unit,
    freeWifiAutoHone: FreeWifiAutoHoneState = FreeWifiAutoHoneState(),
    onToggleAutoHone: (Boolean) -> Unit = {},
    onToggleAutoConnect: (Boolean) -> Unit = {},
    onHoneNow: () -> Unit = {},
    onAutoSetupFreeWifi: () -> Unit = {}
) {
    val accents = LocalRoleAccents.current
    val context = LocalContext.current
    var relayDraft by remember { mutableStateOf("") }

    fun copyToClipboard(label: String, value: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText(label, value))
        onNotify("Copied $label: $value")
    }

    val hotspotPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val ok = grants.values.any { it }
        if (ok) {
            onToggleHotspot()
        } else {
            onNotify("Nearby Wi-Fi / Location permission needed to start LocalOnlyHotspot.")
        }
    }

    val requiredHotspotPerms = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            arrayOf(Manifest.permission.NEARBY_WIFI_DEVICES, Manifest.permission.ACCESS_FINE_LOCATION)
        } else {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, accents.coder.copy(alpha = 0.50f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Filled.WifiTethering, contentDescription = null, tint = accents.coder, modifier = Modifier.size(18.dp))
                    Text("NEIGHBOR WI-FI · UDP :47801", style = MaterialTheme.typography.labelMedium, color = accents.coder)
                }
                MetricPill(
                    text = "${wifiState.peers.size} node(s)",
                    accent = if (wifiState.udp47801Running) accents.custom else accents.coder
                )
            }

            // Honest live metrics line: r, dN/dt, b, take·give·store
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = String.format(
                        Locale.US,
                        "r=%.2f · dN/dt=%+.2f/m · b=%.2f · take=%d give=%d store=%d (drop=%d)",
                        swarmOrderR,
                        wifiState.dNdtPerMin,
                        wifiState.balanceRatioB,
                        wifiState.takeCount,
                        wifiState.giveCount,
                        wifiState.storeForwardQueue.size,
                        wifiState.droppedRateLimitCount
                    ),
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = accents.custom,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }

            // 4G Gateway Uplink Status
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.weight(1f)) {
                    Icon(
                        Icons.Filled.CellTower,
                        contentDescription = null,
                        tint = if (wifiState.cellular4gGatewayActive) accents.custom else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        wifiState.gatewayLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                OutlinedButton(
                    onClick = onOpenTetheringSettings,
                    modifier = Modifier.testTag("wifi_open_tethering_button")
                ) {
                    Text("4G Hotspot", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                }
            }

            // Target Always-Broadcast Wi-Fi Profile (Freewifi / Freewifi)
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, accents.coder.copy(alpha = 0.40f)),
                modifier = Modifier.fillMaxWidth().testTag("wifi_target_profile_card")
            ) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "TARGET NETWORK PROFILE",
                            style = MaterialTheme.typography.labelSmall,
                            color = accents.coder,
                            fontWeight = FontWeight.Bold
                        )
                        MetricPill(
                            text = if (wifiState.alwaysBroadcastHotspot) "Auto-broadcast ON" else "Paused",
                            accent = if (wifiState.alwaysBroadcastHotspot) accents.custom else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "Name: ${wifiState.configuredSsid}",
                            style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = { copyToClipboard("Wi-Fi Name", wifiState.configuredSsid) },
                            modifier = Modifier.testTag("wifi_copy_ssid_button")
                        ) {
                            Icon(
                                Icons.Filled.ContentCopy,
                                contentDescription = "Copy Wi-Fi name",
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "Password: ${wifiState.configuredPassphrase}",
                            style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = { copyToClipboard("Wi-Fi Password", wifiState.configuredPassphrase) },
                            modifier = Modifier.testTag("wifi_copy_password_button")
                        ) {
                            Icon(
                                Icons.Filled.ContentCopy,
                                contentDescription = "Copy Wi-Fi password",
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    Text(
                        "Android restricts non-root apps from setting a custom SSID/password on LocalOnlyHotspot. Paste these into 4G Hotspot (System Settings) to broadcast literally '${wifiState.configuredSsid}'.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Live OS-assigned LocalOnlyHotspot Credentials
            if (wifiState.hotspotActive && wifiState.hotspotSsid.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = accents.custom.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, accents.custom.copy(alpha = 0.50f)),
                    modifier = Modifier.fillMaxWidth().testTag("wifi_live_os_hotspot_card")
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            if (wifiState.usingOsAssignedCredentials) "LIVE OS-ASSIGNED HOTSPOT" else "LIVE HOTSPOT",
                            style = MaterialTheme.typography.labelSmall,
                            color = accents.custom,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            "SSID: ${wifiState.hotspotSsid}",
                            style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                            fontWeight = FontWeight.Bold
                        )
                        if (wifiState.hotspotPassphrase.isNotBlank()) {
                            Text(
                                "Key: ${wifiState.hotspotPassphrase}",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily)
                            )
                        }
                        if (wifiState.usingOsAssignedCredentials) {
                            Text(
                                "Assigned by Android OS (WPA2/WPA3 local-only). Use 4G Hotspot settings above for exact '${wifiState.configuredSsid}' / '${wifiState.configuredPassphrase}'.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                Text(
                    wifiState.hotspotNote,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = {
                        if (wifiState.hotspotActive) {
                            onToggleHotspot()
                        } else {
                            hotspotPermLauncher.launch(requiredHotspotPerms)
                        }
                    },
                    modifier = Modifier.weight(1f).testTag("wifi_toggle_hotspot_button")
                ) {
                    Text(if (wifiState.hotspotActive) "Stop Hotspot" else "Start Wi-Fi", maxLines = 1)
                }
                OutlinedButton(
                    onClick = onToggleUdp47801,
                    modifier = Modifier.weight(1f).testTag("wifi_toggle_47801_button")
                ) {
                    Text(if (wifiState.udp47801Running) ":47801 ON" else "Listen :47801", maxLines = 1)
                }
            }

            OutlinedButton(
                onClick = onBroadcast47801,
                modifier = Modifier.fillMaxWidth().testTag("wifi_beacon_47801_button")
            ) {
                Icon(Icons.Filled.Router, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Broadcast Neighbor Beacon (:47801)", maxLines = 1)
            }

            // Freewifi Auto-Hone, Auto-Connect & One-Tap Auto-Setup
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                border = BorderStroke(1.dp, accents.main.copy(alpha = 0.28f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "AUTO-HONE & AUTO-SETUP (${freeWifiAutoHone.targetSsid})",
                        style = MaterialTheme.typography.labelSmall,
                        color = accents.main
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "Auto-Hone (${freeWifiAutoHone.honeIntervalSec}s · #${freeWifiAutoHone.honeTickCount})",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(
                            checked = freeWifiAutoHone.autoHoneEnabled,
                            onCheckedChange = onToggleAutoHone,
                            modifier = Modifier.testTag("wifi_autohone_switch")
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "Auto-Connect (:47470 + :47801)",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(
                            checked = freeWifiAutoHone.autoConnectEnabled,
                            onCheckedChange = onToggleAutoConnect,
                            modifier = Modifier.testTag("wifi_autoconnect_switch")
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = onHoneNow,
                            modifier = Modifier.weight(1f).testTag("wifi_hone_now_button")
                        ) {
                            Text("Hone Now", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Button(
                            onClick = onAutoSetupFreeWifi,
                            modifier = Modifier.weight(1f).testTag("wifi_auto_setup_button")
                        ) {
                            Text("Setup Freewifi", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    freeWifiAutoHone.bestCandidate?.let { best ->
                        Text(
                            "Best peer: ${best.label} (${best.endpoint}, ${best.transport}, ${String.format(Locale.US, "%.2f", best.score)}${if (best.hasGatewayUplink) ", 4G GW" else ""})",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = JetBrainsMonoFontFamily,
                            color = accents.main
                        )
                    }
                    Text(
                        freeWifiAutoHone.lastSetupNote,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Guest Isolation + Rate Limit
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.weight(1f)) {
                    Icon(Icons.Filled.Lock, contentDescription = null, tint = accents.main, modifier = Modifier.size(16.dp))
                    Column {
                        Text("Guest Isolation · Rate Limit", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                        Text(
                            "Sandboxed frames · max ${wifiState.rateLimitPer10s} pkt / 10s per client",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Switch(
                    checked = wifiState.guestIsolationEnabled,
                    onCheckedChange = onToggleGuestIsolation,
                    modifier = Modifier.testTag("wifi_guest_isolation_switch")
                )
            }

            // Offline Store-and-Forward Queue
            Text("STORE & FORWARD (OFFLINE QUEUE: ${wifiState.storeForwardQueue.size})", style = MaterialTheme.typography.labelSmall, color = accents.main)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = relayDraft,
                    onValueChange = { relayDraft = it.take(180) },
                    label = { Text("Offline note to relay") },
                    singleLine = true,
                    modifier = Modifier.weight(1f).testTag("wifi_sfw_input")
                )
                IconButton(
                    onClick = {
                        if (relayDraft.isNotBlank()) {
                            onQueueStoreForward(relayDraft.trim())
                            relayDraft = ""
                        }
                    },
                    modifier = Modifier.testTag("wifi_sfw_send_button")
                ) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Store and broadcast")
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(
                    onClick = onFlushStoreForward,
                    enabled = wifiState.storeForwardQueue.isNotEmpty(),
                    modifier = Modifier.weight(1f).testTag("wifi_sfw_flush_button")
                ) { Text("Flush Queue", style = MaterialTheme.typography.labelSmall, maxLines = 1) }
                IconButton(
                    onClick = onClearStoreForward,
                    enabled = wifiState.storeForwardQueue.isNotEmpty(),
                    modifier = Modifier.testTag("wifi_sfw_clear_button")
                ) {
                    Icon(Icons.Filled.Delete, contentDescription = "Clear offline queue")
                }
            }

            // Self-hosted WireGuard & Yggdrasil ONLY
            Text(
                "SELF-HOSTED OVERLAYS (ZERO PAID SYSTEMS)",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                OutlinedButton(
                    onClick = onExportWireGuard,
                    modifier = Modifier.testTag("wifi_export_wg_button")
                ) {
                    Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("WireGuard .conf", style = MaterialTheme.typography.labelSmall)
                }
                OutlinedButton(
                    onClick = onExportYggdrasil,
                    modifier = Modifier.testTag("wifi_export_ygg_button")
                ) {
                    Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Yggdrasil .conf", style = MaterialTheme.typography.labelSmall)
                }
            }

            Text(
                wifiState.lastActivityNote,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
