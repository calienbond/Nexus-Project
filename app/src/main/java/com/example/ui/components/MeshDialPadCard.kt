package com.example.ui.components

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.automirrored.filled.PhoneForwarded
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.WifiTethering
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import com.example.engine.FriendContact
import com.example.engine.MeshBranchRouter
import com.example.engine.NeighborPeerNode
import com.example.engine.OfflineMeshState
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalRoleAccents

/**
 * Tactile phone dial pad with Best-Branch routing preview:
 * - "Mesh Call": free P2P WebRTC audio call over the best active mesh branch (:47801 / :47470 / WireGuard).
 * - "Phone Dialer": zero-permission ACTION_DIAL launch into the device's native phone app for off-network numbers.
 * Honesty note: regular PSTN phone calls from Wi-Fi-only peers require a carrier SIM, Wi-Fi Calling, or self-hosted SIP/PBX gateway.
 */
@Composable
fun MeshDialPadCard(
    meshState: OfflineMeshState,
    neighborPeers: List<NeighborPeerNode>,
    friends: List<FriendContact>,
    onStartMeshVoiceCall: (peerId: String, label: String, ipHint: String) -> Unit,
    onNotify: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val accents = LocalRoleAccents.current
    val ctx = LocalContext.current
    var dialInput by remember { mutableStateOf("") }

    val rankedBranches = remember(meshState.peers, neighborPeers, meshState.isLanMeshRunning) {
        MeshBranchRouter.rankBranches(
            meshState = meshState,
            neighborPeers = neighborPeers,
            udp47801Running = neighborPeers.isNotEmpty() || meshState.isLanMeshRunning,
            hasLocalCellularGateway = false
        )
    }
    val bestBranch = rankedBranches.firstOrNull()

    val keypadRows = remember {
        listOf(
            listOf("1", "2", "3"),
            listOf("4", "5", "6"),
            listOf("7", "8", "9"),
            listOf("*", "0", "#")
        )
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, accents.custom.copy(alpha = 0.45f)),
        modifier = modifier.fillMaxWidth().testTag("mesh_dial_pad_card")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        Icons.Filled.WifiTethering,
                        contentDescription = null,
                        tint = accents.custom,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        "DIAL PAD & BEST-BRANCH ROUTER",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = accents.custom
                    )
                }
                if (bestBranch != null) {
                    MetricPill(text = "Best ${bestBranch.score}%", accent = accents.coder)
                }
            }

            if (bestBranch != null) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)) {
                        Text(
                            text = "Branch: ${bestBranch.label} (${bestBranch.transport})",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = bestBranch.reason,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                OutlinedTextField(
                    value = dialInput,
                    onValueChange = { dialInput = MeshBranchRouter.sanitizeDialDigits(it) },
                    label = { Text("Number, +code, or peer digits") },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.titleMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                    modifier = Modifier.weight(1f).testTag("dial_pad_input")
                )
                IconButton(
                    onClick = { if (dialInput.isNotEmpty()) dialInput = dialInput.dropLast(1) },
                    modifier = Modifier.testTag("dial_pad_backspace")
                ) {
                    Icon(Icons.AutoMirrored.Filled.Backspace, contentDescription = "Backspace")
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                keypadRows.forEach { rowKeys ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        rowKeys.forEach { digit ->
                            OutlinedButton(
                                onClick = { dialInput = MeshBranchRouter.sanitizeDialDigits(dialInput + digit) },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("dial_key_$digit")
                            ) {
                                Text(
                                    text = digit,
                                    style = MaterialTheme.typography.titleMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = { dialInput = MeshBranchRouter.sanitizeDialDigits("$dialInput+") },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("dial_key_plus")
                ) {
                    Text("+", style = MaterialTheme.typography.titleMedium)
                }
                Button(
                    onClick = {
                        val query = dialInput.trim()
                        val matchedFriend = friends.firstOrNull {
                            query.isNotBlank() && (it.peerId.contains(query, true) || it.displayName.contains(query, true))
                        }
                        val peer = neighborPeers.firstOrNull {
                            query.isBlank() || it.peerId.contains(query, true) || it.ipAddress.contains(query, true)
                        } ?: neighborPeers.firstOrNull()
                        val meshFallback = meshState.peers.firstOrNull()
                        val targetId = matchedFriend?.peerId ?: peer?.peerId ?: meshFallback?.peerId ?: query.ifBlank { "mesh_peer" }
                        val targetLabel = matchedFriend?.displayName ?: peer?.label ?: meshFallback?.label ?: query.ifBlank { "Best Branch Peer" }
                        val targetIp = peer?.ipAddress ?: meshFallback?.endpoint ?: ""
                        onStartMeshVoiceCall(targetId, targetLabel, targetIp)
                    },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("dial_mesh_voice_call_button")
                ) {
                    Icon(Icons.Filled.Call, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Mesh Call", maxLines = 1, style = MaterialTheme.typography.labelSmall)
                }
                OutlinedButton(
                    onClick = {
                        val sanitized = MeshBranchRouter.sanitizeDialDigits(dialInput)
                        if (sanitized.isBlank()) {
                            onNotify("Type a phone number first.")
                            return@OutlinedButton
                        }
                        runCatching {
                            val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:${Uri.encode(sanitized)}"))
                            ctx.startActivity(intent)
                        }.onFailure {
                            onNotify("No phone dialer available on this device.")
                        }
                    },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("dial_system_phone_button")
                ) {
                    Icon(Icons.AutoMirrored.Filled.PhoneForwarded, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Phone App", maxLines = 1, style = MaterialTheme.typography.labelSmall)
                }
            }

            Text(
                text = "Free Mesh Call routes peer-to-peer over your best :47801 / :47470 / WireGuard branch. Off-network PSTN phone calls open your device's Phone app (zero paid relays; no silent SIM spoofing).",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
