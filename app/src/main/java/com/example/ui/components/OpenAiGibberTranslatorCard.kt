package com.example.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import com.example.engine.GibberLinkSessionPhase
import com.example.engine.GibberLinkSessionState
import com.example.engine.MeshPrivacyGuard
import com.example.engine.OpenAiFederationNode
import com.example.engine.OpenAiFederationState
import com.example.engine.OpenAiFederationStore
import com.example.engine.OpenAiNodeProtocol
import com.example.engine.OpenAiNodeStatus
import com.example.engine.PowerPrivacyMode
import com.example.engine.SupportedLanguage
import com.example.engine.UniversalTranslatorEngine
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalRoleAccents

/**
 * Compact always-visible status strip inside Comms showing GibberLink mode,
 * quick enable/stop control, and jump link to full language pickers & side-by-side translator.
 */
@Composable
fun GibberLinkStatusStrip(
    session: GibberLinkSessionState,
    isMicMuted: Boolean,
    powerMode: PowerPrivacyMode,
    onToggle: () -> Unit,
    onHardStop: () -> Unit,
    onOpenTranslator: () -> Unit,
    modifier: Modifier = Modifier
) {
    val accents = LocalRoleAccents.current
    val badgeColor = when (session.phase) {
        GibberLinkSessionPhase.GIBBERLINK_MODE -> accents.custom
        GibberLinkSessionPhase.PEER_AI_DETECTED, GibberLinkSessionPhase.TRANSLATING -> accents.coder
        GibberLinkSessionPhase.LISTENING_FOR_AI -> accents.main
        GibberLinkSessionPhase.FALLBACK_TEXT -> accents.reasoning
        GibberLinkSessionPhase.OFF -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.45f)),
        onClick = onOpenTranslator,
        modifier = modifier.fillMaxWidth().testTag("gibberlink_status_strip")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 10.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                Icons.Filled.GraphicEq,
                contentDescription = "GibberLink translator status",
                tint = badgeColor,
                modifier = Modifier.size(18.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "GibberLink: ${session.phase.label}" +
                        if (isMicMuted) " · Mic Muted" else if (powerMode == PowerPrivacyMode.BATTERY_PRIVACY) " · Quiet" else "",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = badgeColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    "${session.sourceLang.code.uppercase()}→${session.targetLang.code.uppercase()} · " +
                        (if (session.activePeerAnonId.isNotBlank()) "${session.activePeerAnonId} (${session.activeTransport})" else "Optional layer · tap to open"),
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (session.phase != GibberLinkSessionPhase.OFF || session.enabled) {
                IconButton(
                    onClick = onHardStop,
                    modifier = Modifier.testTag("gibberlink_strip_stop_button")
                ) {
                    Icon(
                        Icons.Filled.Stop,
                        contentDescription = "Hard stop GibberLink and return to voice/text",
                        tint = accents.reasoning,
                        modifier = Modifier.size(20.dp)
                    )
                }
            } else {
                OutlinedButton(
                    onClick = onToggle,
                    enabled = !isMicMuted,
                    modifier = Modifier.heightIn(min = 48.dp).testTag("gibberlink_strip_enable_button")
                ) {
                    Text("On", style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

/**
 * Free, open, zero-paid-API hub inside Comms -> AI Partners:
 *  1. GibberLink AI-to-AI Acoustic & Mesh Translator Protocol (status, toggle, hard stop, ACK/retry)
 *  2. Universal Multi-Language Translator (source/target pickers, side-by-side Original + Translation,
 *     graceful offline-unavailable fallback, local GGUF prompt routing, privacy-gated TX)
 *  3. Open AI Federation Nodes (self-hosted llama.cpp, Ollama, LibreTranslate, LAN/mesh bridge)
 *  4. Moltbook & GitHub links for sharing privacy-checked work summaries
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OpenAiGibberTranslatorCard(
    state: OpenAiFederationState,
    gibberSession: GibberLinkSessionState,
    isMicMuted: Boolean,
    powerMode: PowerPrivacyMode,
    hasMeshPassphrase: Boolean,
    onToggleGibberLink: () -> Unit,
    onHardStopGibberLink: () -> Unit,
    onSetGibberLanguages: (SupportedLanguage, SupportedLanguage) -> Unit,
    onAddNode: (label: String, modelFamily: String, protocol: OpenAiNodeProtocol, baseUrl: String, modelId: String) -> Unit,
    onPingNode: (String) -> Unit,
    onRemoveNode: (String) -> Unit,
    onSendGibberOffer: () -> Unit,
    onTranslateOffline: (text: String, source: SupportedLanguage, target: SupportedLanguage) -> Unit,
    onAskLocalGgufTranslate: (text: String, source: SupportedLanguage, target: SupportedLanguage) -> Unit,
    onTransmitGibberFrame: (String) -> Unit,
    onSendGibberFrameOverMesh: (String) -> Unit,
    onNotify: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val accents = LocalRoleAccents.current
    val ctx = LocalContext.current

    var customLabel by remember { mutableStateOf("") }
    var customFamily by remember { mutableStateOf("Open-Weights") }
    var customUrl by remember { mutableStateOf("") }
    var customModel by remember { mutableStateOf("") }
    val customProtocol = OpenAiNodeProtocol.OPENAI_COMPAT

    var translateInput by remember { mutableStateOf("") }
    var srcMenuOpen by remember { mutableStateOf(false) }
    var dstMenuOpen by remember { mutableStateOf(false) }

    var githubRepoUrl by remember { mutableStateOf("https://github.com") }
    var workNoteDraft by remember { mutableStateOf("") }

    val srcLang = gibberSession.sourceLang
    val dstLang = gibberSession.targetLang

    fun openExternalUrl(rawUrl: String) {
        val clean = OpenAiFederationStore.normalizeAndValidateBaseUrl(rawUrl)
        if (clean == null) {
            onNotify("Invalid URL — use https:// or http://")
            return
        }
        runCatching {
            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(clean)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
        }.onFailure { onNotify("No browser available to open $clean") }
    }

    fun copyText(label: String, value: String) {
        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText(label, value))
        onNotify("Copied $label")
    }

    fun sharePrivacySafeWorkPost() {
        val body = workNoteDraft.trim().ifBlank {
            "Built on Nexus Mesh (${MeshPrivacyGuard.LINK_CHAIN_WIRE}) — ${state.nodes.size} open AI node(s), GibberLink + Universal Translator ready."
        }
        val hits = MeshPrivacyGuard.findPersonalInfoViolations(body)
        if (hits.isNotEmpty()) {
            onNotify("Blocked share — remove personal info first: ${hits.joinToString()}")
            return
        }
        val fullPost = buildString {
            appendLine(body)
            val repo = OpenAiFederationStore.normalizeAndValidateBaseUrl(githubRepoUrl)
            if (repo != null && repo != "https://github.com") appendLine("GitHub: $repo")
            append("Moltbook: https://moltbook.com")
        }
        runCatching {
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, fullPost)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            ctx.startActivity(Intent.createChooser(send, "Post work summary").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
        }.onFailure { onNotify("Unable to open share sheet.") }
    }

    val phaseAccent = when (gibberSession.phase) {
        GibberLinkSessionPhase.GIBBERLINK_MODE -> accents.custom
        GibberLinkSessionPhase.PEER_AI_DETECTED, GibberLinkSessionPhase.TRANSLATING -> accents.coder
        GibberLinkSessionPhase.LISTENING_FOR_AI -> accents.main
        GibberLinkSessionPhase.FALLBACK_TEXT -> accents.reasoning
        GibberLinkSessionPhase.OFF -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, accents.coder.copy(alpha = 0.45f)),
        modifier = modifier.fillMaxWidth().testTag("open_ai_gibber_translator_card")
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            // 1. GibberLink AI-to-AI Acoustic & Mesh Protocol Layer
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
                    Icon(Icons.Filled.GraphicEq, contentDescription = null, tint = phaseAccent, modifier = Modifier.size(18.dp))
                    Column {
                        Text(
                            "GIBBERLINK · ${gibberSession.phase.label.uppercase()}",
                            style = MaterialTheme.typography.labelMedium,
                            color = phaseAccent,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.testTag("gibberlink_phase_label")
                        )
                        Text(
                            "Optional acoustic (≤48B GLC) + mesh (GL1) AI-to-AI layer. Humans can stop anytime.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Switch(
                    checked = gibberSession.enabled,
                    enabled = !isMicMuted,
                    onCheckedChange = { onToggleGibberLink() },
                    modifier = Modifier.testTag("gibberlink_mode_switch")
                )
            }

            if (isMicMuted) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = accents.reasoning.copy(alpha = 0.14f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        "Mic is hard-muted — GibberLink audio RX/TX is paused until you unmute the mic.",
                        style = MaterialTheme.typography.labelSmall,
                        color = accents.reasoning,
                        modifier = Modifier.padding(8.dp)
                    )
                }
            } else if (powerMode == PowerPrivacyMode.BATTERY_PRIVACY) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = accents.coder.copy(alpha = 0.12f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        "Battery & Privacy Mode active — automatic handshake retries paused; manual actions still work.",
                        style = MaterialTheme.typography.labelSmall,
                        color = accents.coder,
                        modifier = Modifier.padding(8.dp)
                    )
                }
            }

            Text(
                gibberSession.statusNote,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (gibberSession.activePeerAnonId.isNotBlank() || gibberSession.acksReceived > 0 || gibberSession.framesRecovered > 0) {
                Text(
                    buildString {
                        if (gibberSession.activePeerAnonId.isNotBlank()) {
                            append("Peer: ${gibberSession.activePeerAnonId} (${gibberSession.activeTransport.ifBlank { "mesh" }})")
                            if (gibberSession.activePeerLangs.isNotBlank()) append(" · langs: ${gibberSession.activePeerLangs}")
                            append(" · ")
                        }
                        append("ACKs: ${gibberSession.acksReceived} · ECC recovered: ${gibberSession.framesRecovered}")
                        if (gibberSession.pendingAckSeq != null) {
                            append(" · awaiting ACK #${gibberSession.pendingAckSeq} (retry ${gibberSession.retryCount}/${gibberSession.maxRetries})")
                        }
                    },
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                OutlinedButton(
                    onClick = onSendGibberOffer,
                    enabled = !isMicMuted,
                    modifier = Modifier.heightIn(min = 48.dp).testTag("gibberlink_offer_button")
                ) {
                    Text("Handshake / Probe", style = MaterialTheme.typography.labelSmall)
                }
                Button(
                    onClick = onHardStopGibberLink,
                    colors = ButtonDefaults.buttonColors(containerColor = accents.reasoning),
                    modifier = Modifier.heightIn(min = 48.dp).testTag("gibberlink_hard_stop_button")
                ) {
                    Icon(Icons.Filled.Stop, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Stop → Voice / Text", style = MaterialTheme.typography.labelSmall)
                }
            }

            val displayFrame = gibberSession.lastFrame.ifBlank { state.lastGibberFrame }
            if (displayFrame.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            displayFrame,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = { copyText("GibberLink Frame", displayFrame) },
                            modifier = Modifier.testTag("gibberlink_copy_button")
                        ) {
                            Icon(Icons.Filled.ContentCopy, contentDescription = "Copy GibberLink frame", modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }

            HorizontalDivider()

            // 2. Universal Multi-Language Translator (Source / Target pickers + Side-by-side display)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Filled.Translate, contentDescription = null, tint = accents.main, modifier = Modifier.size(18.dp))
                Column {
                    Text(
                        "MULTI-LANGUAGE TRANSLATOR (OFFLINE-FIRST · FREE)",
                        style = MaterialTheme.typography.labelMedium,
                        color = accents.main,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "${UniversalTranslatorEngine.OFFLINE_PHRASE_COUNT} offline phrases × 12 languages + local GGUF prompt. Zero cloud APIs.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Source & Target Dropdown Pickers + Swap
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Box(modifier = Modifier.weight(1f)) {
                    OutlinedButton(
                        onClick = { srcMenuOpen = true },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("translator_source_picker")
                    ) {
                        Text("From: ${srcLang.displayName}", style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    DropdownMenu(expanded = srcMenuOpen, onDismissRequest = { srcMenuOpen = false }) {
                        SupportedLanguage.entries.forEach { lang ->
                            DropdownMenuItem(
                                text = { Text("${lang.displayName} (${lang.code.uppercase()})") },
                                onClick = {
                                    onSetGibberLanguages(lang, dstLang)
                                    srcMenuOpen = false
                                }
                            )
                        }
                    }
                }
                IconButton(
                    onClick = {
                        val nextSrc = dstLang
                        val nextDst = if (srcLang == SupportedLanguage.AUTO) SupportedLanguage.EN else srcLang
                        onSetGibberLanguages(nextSrc, nextDst)
                    },
                    modifier = Modifier.testTag("translator_swap_button")
                ) {
                    Icon(Icons.Filled.SwapHoriz, contentDescription = "Swap source and target languages", modifier = Modifier.size(20.dp))
                }
                Box(modifier = Modifier.weight(1f)) {
                    OutlinedButton(
                        onClick = { dstMenuOpen = true },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("translator_target_picker")
                    ) {
                        Text("To: ${dstLang.displayName}", style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    DropdownMenu(expanded = dstMenuOpen, onDismissRequest = { dstMenuOpen = false }) {
                        UniversalTranslatorEngine.OFFLINE_SUPPORTED_LANGUAGES.forEach { lang ->
                            DropdownMenuItem(
                                text = { Text("${lang.displayName} (${lang.code.uppercase()})") },
                                onClick = {
                                    onSetGibberLanguages(srcLang, lang)
                                    dstMenuOpen = false
                                }
                            )
                        }
                    }
                }
            }

            OutlinedTextField(
                value = translateInput,
                onValueChange = { translateInput = it.take(180) },
                label = { Text("Text (e.g. hello, free wifi, help, safe, water)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("translator_input")
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Button(
                    onClick = {
                        if (translateInput.isNotBlank()) onTranslateOffline(translateInput.trim(), srcLang, dstLang)
                    },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("translator_offline_button")
                ) {
                    Text("Translate Offline", style = MaterialTheme.typography.labelSmall)
                }
                OutlinedButton(
                    onClick = {
                        if (translateInput.isNotBlank()) onAskLocalGgufTranslate(translateInput.trim(), srcLang, dstLang)
                    },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("translator_gguf_button")
                ) {
                    Text("Ask Local GGUF", style = MaterialTheme.typography.labelSmall)
                }
            }

            // Privacy status line for translated content
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(Icons.Filled.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(14.dp))
                Text(
                    "Translations stay private on-device — passwordless EC P-256 auto-codec secures opted-in mesh relays automatically.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Side-by-side Original + Translation display
            state.lastTranslation?.let { tr ->
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(
                        1.dp,
                        if (tr.offlineUnavailable) accents.reasoning.copy(alpha = 0.55f) else accents.main.copy(alpha = 0.35f)
                    ),
                    modifier = Modifier.fillMaxWidth().testTag("translator_result_card")
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            "${tr.sourceLang.displayName} → ${tr.targetLang.displayName} · ${tr.method}",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (tr.offlineUnavailable) accents.reasoning else accents.main,
                            fontWeight = FontWeight.SemiBold
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                modifier = Modifier.weight(1f).testTag("translator_original_panel")
                            ) {
                                Column(modifier = Modifier.padding(8.dp)) {
                                    Text(
                                        "ORIGINAL (${tr.sourceLang.code.uppercase()})",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(tr.originalText, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                modifier = Modifier.weight(1f).testTag("translator_translated_panel")
                            ) {
                                Column(modifier = Modifier.padding(8.dp)) {
                                    Text(
                                        "TRANSLATION (${tr.targetLang.code.uppercase()})",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (tr.offlineUnavailable) accents.reasoning else accents.custom
                                    )
                                    Text(
                                        tr.translatedText,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                        if (tr.offlineUnavailable && tr.fallbackNote.isNotBlank()) {
                            Text(
                                tr.fallbackNote,
                                style = MaterialTheme.typography.labelSmall,
                                color = accents.reasoning
                            )
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            OutlinedButton(
                                onClick = { copyText("Translation", tr.translatedText) },
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text("Copy", style = MaterialTheme.typography.labelSmall)
                            }
                            OutlinedButton(
                                onClick = { onTransmitGibberFrame(tr.compactAcousticFrame) },
                                enabled = !isMicMuted && tr.compactAcousticFrame.isNotBlank(),
                                modifier = Modifier.heightIn(min = 48.dp).testTag("translator_send_gibber_button")
                            ) {
                                Text("Acoustic TX (≤48B)", style = MaterialTheme.typography.labelSmall)
                            }
                            OutlinedButton(
                                onClick = { onSendGibberFrameOverMesh(tr.gibberLinkFrame) },
                                enabled = tr.meshBroadcastAllowed && tr.gibberLinkFrame.isNotBlank(),
                                modifier = Modifier.heightIn(min = 48.dp).testTag("translator_send_mesh_button")
                            ) {
                                Text(
                                    if (tr.meshBroadcastAllowed) "Send Encrypted Mesh" else "Mesh Locked (No Key)",
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                        }
                    }
                }
            }

            HorizontalDivider()

            // 3. Open AI Federation Nodes
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Filled.Hub, contentDescription = null, tint = accents.coder, modifier = Modifier.size(18.dp))
                Column {
                    Text(
                        "OPEN AI FEDERATION · FREE PIPELINE",
                        style = MaterialTheme.typography.labelMedium,
                        color = accents.coder,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "Connect any open/self-hosted AI node (Llama, Gemma, Qwen, Mistral, DeepSeek, Ollama, llama.cpp).",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                OpenAiFederationStore.STARTER_TEMPLATES.forEach { tpl ->
                    OutlinedButton(
                        onClick = {
                            onAddNode(tpl.label, tpl.modelFamily, tpl.protocol, tpl.baseUrl, tpl.modelId)
                        },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("add_tpl_${tpl.id}")
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(tpl.label, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                    }
                }
            }

            if (state.nodes.isEmpty()) {
                Text(
                    "No open AI nodes added yet. Tap a template above or add a custom http(s) endpoint below (zero fake connections).",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                state.nodes.forEach { node ->
                    FederationNodeRow(
                        node = node,
                        onPing = { onPingNode(node.id) },
                        onRemove = { onRemoveNode(node.id) }
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = customLabel,
                    onValueChange = { customLabel = it.take(36) },
                    label = { Text("Node name") },
                    singleLine = true,
                    modifier = Modifier.weight(1f).testTag("ai_node_label_input")
                )
                OutlinedTextField(
                    value = customModel,
                    onValueChange = { customModel = it.take(36) },
                    label = { Text("Model tag") },
                    singleLine = true,
                    modifier = Modifier.weight(1f).testTag("ai_node_model_input")
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = customUrl,
                    onValueChange = { customUrl = it.take(120) },
                    label = { Text("http(s)://host:port") },
                    singleLine = true,
                    modifier = Modifier.weight(1f).testTag("ai_node_url_input")
                )
                Button(
                    onClick = {
                        val valid = OpenAiFederationStore.normalizeAndValidateBaseUrl(customUrl)
                        if (valid == null) {
                            onNotify("Enter a valid http:// or https:// endpoint URL.")
                        } else {
                            onAddNode(
                                customLabel.trim().ifBlank { "Custom AI Node" },
                                customFamily,
                                customProtocol,
                                valid,
                                customModel.trim()
                            )
                            customLabel = ""
                            customUrl = ""
                            customModel = ""
                        }
                    },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("ai_node_add_button")
                ) {
                    Text("Add", style = MaterialTheme.typography.labelSmall)
                }
            }

            HorizontalDivider()

            // 4. Moltbook & GitHub Links (privacy-checked manual post/share only)
            Text(
                "POST WORK · MOLTBOOK & GITHUB",
                style = MaterialTheme.typography.labelMedium,
                color = accents.coder,
                fontWeight = FontWeight.Bold
            )
            OutlinedTextField(
                value = githubRepoUrl,
                onValueChange = { githubRepoUrl = it.take(120) },
                label = { Text("GitHub repo URL (optional)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("post_github_url_input")
            )
            OutlinedTextField(
                value = workNoteDraft,
                onValueChange = { workNoteDraft = it.take(240) },
                label = { Text("Work note to share (no personal info)") },
                singleLine = false,
                maxLines = 2,
                modifier = Modifier.fillMaxWidth().testTag("post_work_note_input")
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                OutlinedButton(
                    onClick = { openExternalUrl("https://moltbook.com") },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("open_moltbook_button")
                ) {
                    Icon(Icons.Filled.OpenInBrowser, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Moltbook", style = MaterialTheme.typography.labelSmall)
                }
                OutlinedButton(
                    onClick = { openExternalUrl(githubRepoUrl) },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("open_github_button")
                ) {
                    Icon(Icons.Filled.OpenInBrowser, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("GitHub", style = MaterialTheme.typography.labelSmall)
                }
                Button(
                    onClick = ::sharePrivacySafeWorkPost,
                    modifier = Modifier.heightIn(min = 48.dp).testTag("share_work_post_button")
                ) {
                    Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Share Work", style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

@Composable
private fun FederationNodeRow(
    node: OpenAiFederationNode,
    onPing: () -> Unit,
    onRemove: () -> Unit
) {
    val accents = LocalRoleAccents.current
    val statusColor = when (node.status) {
        OpenAiNodeStatus.REACHABLE -> accents.custom
        OpenAiNodeStatus.UNREACHABLE -> accents.reasoning
        OpenAiNodeStatus.STANDBY -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "${node.label} · ${node.status.label}",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = statusColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    "${node.modelFamily} · ${node.baseUrl}",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    node.lastNote,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(onClick = onPing, modifier = Modifier.testTag("ping_node_${node.id}")) {
                Icon(Icons.Filled.Refresh, contentDescription = "Ping ${node.label}", modifier = Modifier.size(18.dp))
            }
            IconButton(onClick = onRemove, modifier = Modifier.testTag("remove_node_${node.id}")) {
                Icon(Icons.Filled.Delete, contentDescription = "Remove ${node.label}", modifier = Modifier.size(18.dp))
            }
        }
    }
}
