package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Loop
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Translate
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
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.engine.AutonomousLoopState
import com.example.engine.DongleAutoScaleAndSiteEngine
import com.example.engine.DongleLinkParams
import com.example.engine.GuidedSetupState
import com.example.engine.MicroAiLoopHarnessEngine
import com.example.engine.MonitoredAiNode
import com.example.engine.NexusPersistentStateStore
import com.example.engine.NexusShellEngine
import com.example.engine.ShellCommandContext
import com.example.engine.StasisWakeAndMatrixEngine
import com.example.engine.ThermalLevel
import com.example.engine.VerifyResult
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalRoleAccents

/**
 * Unified v11.2.4 Deck Card mounted inside the single existing CommandDeckSheet:
 *  1. Optional 3-Step Guided Setup (Link Comms -> Auto-Tune -> Optional GGUF)
 *  2. Autonomous Self-Reflecting Micro-AI Loop (auto-start/stop, hard N=3, last-2 failures)
 *  3. Stasis-Wake Watchdog (`NXWAKE1|`) & Matrix Language Translator (`NXMAT1|` CRC32 codec)
 *  4. Safe Sovereign Nexus Shell (zero OS exec, zero DCL, zero paid ecosystems)
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NexusUnifiedDeckCard(
    isGapped: Boolean,
    siteCount: Int = 0,
    blackboardCount: Int = 0,
    onNotify: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val accents = LocalRoleAccents.current
    val context = LocalContext.current

    var setupState by remember { mutableStateOf(NexusPersistentStateStore.loadGuidedSetup(context)) }
    var loopState by remember { mutableStateOf(NexusPersistentStateStore.loadLoopState(context)) }
    var wakeNodes by remember {
        mutableStateOf(
            NexusPersistentStateStore.loadWakeNodes(context).ifEmpty {
                listOf(
                    MonitoredAiNode("node_local_peer", "Local Mesh Peer", "192.168.1.100:47470"),
                    MonitoredAiNode("node_ai_hub", "Federated AI Hub", "192.168.1.201:8080")
                )
            }
        )
    }
    var lastWakeNote by remember { mutableStateOf("Standby — tap Sweep to ping dormant nodes (Air-Gap aware).") }
    var matrixInput by remember { mutableStateOf("Nexus open mesh ready") }
    var matrixOutput by remember { mutableStateOf("") }
    var shellDraft by remember { mutableStateOf("") }
    var shellLog by remember {
        mutableStateOf(listOf("Nexus Safe Shell ready. Type 'help' or tap a quick command."))
    }

    LaunchedEffect(setupState) { NexusPersistentStateStore.saveGuidedSetup(context, setupState) }
    LaunchedEffect(loopState) { NexusPersistentStateStore.saveLoopState(context, loopState) }
    LaunchedEffect(wakeNodes) { NexusPersistentStateStore.saveWakeNodes(context, wakeNodes) }

    val runWakeSweep = {
        val (next, receipts) = StasisWakeAndMatrixEngine.sweepDormantNodes(
            senderId = "nexus-local",
            nodes = wakeNodes,
            airGapped = isGapped
        )
        wakeNodes = next
        val sentCount = receipts.count { it.sent }
        lastWakeNote = if (isGapped) {
            "Air-Gap active — all outbound wake beacons blocked."
        } else {
            "Sent $sentCount NXWAKE1| beacon(s) · ${receipts.firstOrNull()?.note.orEmpty()}"
        }
        onNotify(lastWakeNote)
    }

    val runShellCommand: (String) -> Unit = { cmd ->
        val gw = NexusPersistentStateStore.loadGateway(context)
        val res = NexusShellEngine.execute(
            rawInput = cmd,
            ctx = ShellCommandContext(
                gatewayState = gw,
                loopState = loopState,
                monitoredNodes = wakeNodes,
                heldSector = com.example.engine.HeldFootprintSectorState(),
                guidedSetup = setupState,
                airGapped = isGapped,
                siteCount = siteCount,
                blackboardCount = blackboardCount
            )
        )
        when (res.triggeredAction) {
            "CLEAR" -> shellLog = listOf("Shell cleared.")
            "WAKE_SWEEP" -> {
                runWakeSweep()
                shellLog = (shellLog + "> ${res.command}" + lastWakeNote).takeLast(14)
            }
            "AUTOTUNE" -> {
                val tuned = DongleAutoScaleAndSiteEngine.validateAndTuneDongle(
                    DongleLinkParams(),
                    observedPeers = gw.participants.size,
                    thermalLevel = ThermalLevel.NORMAL
                )
                setupState = setupState.copy(stepAutoTuned = true)
                shellLog = (shellLog + "> ${res.command}" + tuned.note).takeLast(14)
            }
            else -> shellLog = (shellLog + "> ${res.command}" + res.output).takeLast(14)
        }
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, accents.coder.copy(alpha = 0.45f)),
        modifier = modifier.fillMaxWidth().testTag("nexus_unified_deck_card")
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            // 1. Optional 3-Step Guided Setup
            if (!setupState.dismissed) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Filled.AutoAwesome, contentDescription = null, tint = accents.main, modifier = Modifier.size(18.dp))
                        Text("Optional Quick Setup (${setupState.completedCount}/3)", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    }
                    TextButton(
                        onClick = { setupState = setupState.copy(dismissed = true) },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("setup_skip_button")
                    ) { Text("Skip", style = MaterialTheme.typography.labelSmall) }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    FilterChip(
                        selected = setupState.stepCommsLinked,
                        onClick = { setupState = setupState.copy(stepCommsLinked = !setupState.stepCommsLinked) },
                        leadingIcon = if (setupState.stepCommsLinked) { { Icon(Icons.Filled.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp)) } } else null,
                        label = { Text("1. Link Comms & Gateway", style = MaterialTheme.typography.labelSmall) },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("setup_step_comms")
                    )
                    FilterChip(
                        selected = setupState.stepAutoTuned,
                        onClick = { setupState = setupState.copy(stepAutoTuned = !setupState.stepAutoTuned) },
                        leadingIcon = if (setupState.stepAutoTuned) { { Icon(Icons.Filled.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp)) } } else null,
                        label = { Text("2. Auto-Tune RF/RAM", style = MaterialTheme.typography.labelSmall) },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("setup_step_autotune")
                    )
                    FilterChip(
                        selected = setupState.stepGgufChecked,
                        onClick = { setupState = setupState.copy(stepGgufChecked = !setupState.stepGgufChecked) },
                        leadingIcon = if (setupState.stepGgufChecked) { { Icon(Icons.Filled.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp)) } } else null,
                        label = { Text("3. Optional GGUF", style = MaterialTheme.typography.labelSmall) },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("setup_step_gguf")
                    )
                }
                HorizontalDivider()
            } else {
                OutlinedButton(
                    onClick = { setupState = setupState.copy(dismissed = false) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("setup_reopen_button")
                ) { Text("Reopen Optional Guided Setup (${setupState.completedCount}/3)", style = MaterialTheme.typography.labelSmall) }
            }

            // 2. Autonomous Self-Reflecting Micro-AI Loop
            val math = remember(loopState.p1Estimate, loopState.p2Estimate) {
                MicroAiLoopHarnessEngine.computeMath(loopState.p1Estimate, loopState.p2Estimate, MicroAiLoopHarnessEngine.HARD_MAX_CYCLES)
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.weight(1f)) {
                    Icon(Icons.Filled.Loop, contentDescription = null, tint = accents.reasoning, modifier = Modifier.size(18.dp))
                    Text("Auto Micro-AI Loop (N≤3)", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                }
                Switch(
                    checked = loopState.autoEnabled,
                    onCheckedChange = { loopState = loopState.copy(autoEnabled = it, running = it) },
                    modifier = Modifier.testTag("auto_loop_switch")
                )
            }
            Text(
                "P(N=3)=${"%.0f".format(math.successProbabilityWithinN * 100)}% · E[cycles]=${"%.2f".format(math.expectedCycles)} · Δ=+${"%.2f".format(math.loopDelta)} · Ledger ${loopState.failureLedger.size}/2",
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(loopState.lastPredicateReason, style = MaterialTheme.typography.labelSmall, color = accents.reasoning)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                FilledTonalButton(
                    onClick = {
                        loopState = StasisWakeAndMatrixEngine.stepAutonomousLoop(
                            state = loopState,
                            observationSummary = "Setup=${setupState.completedCount}/3, AirGap=$isGapped, Nodes=${wakeNodes.size}",
                            hadError = false
                        )
                    },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("loop_step_clean_button")
                ) { Text("Run Reflection", style = MaterialTheme.typography.labelSmall) }
                OutlinedButton(
                    onClick = { loopState = AutonomousLoopState(autoEnabled = loopState.autoEnabled) },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("loop_reset_button")
                ) { Text("Reset", style = MaterialTheme.typography.labelSmall) }
            }

            HorizontalDivider()

            // 3. Stasis-Wake Watchdog (`NXWAKE1|`) & Matrix Language Translator (`NXMAT1|`)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Filled.Translate, contentDescription = null, tint = accents.custom, modifier = Modifier.size(18.dp))
                Text("Stasis-Wake & NXMAT1 Matrix Bridge", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
            }
            Button(
                onClick = runWakeSweep,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("wake_sweep_button")
            ) {
                Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                Text(" Sweep Dormant AI Nodes (NXWAKE1|)", style = MaterialTheme.typography.labelSmall)
            }
            Text(lastWakeNote, style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily), color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = matrixInput,
                    onValueChange = { matrixInput = it },
                    label = { Text("Text or NXMAT1| frame", style = MaterialTheme.typography.labelSmall) },
                    singleLine = true,
                    modifier = Modifier.weight(1f).testTag("matrix_input_field")
                )
                FilledTonalButton(
                    onClick = {
                        val trimmed = matrixInput.trim()
                        matrixOutput = if (trimmed.startsWith(StasisWakeAndMatrixEngine.MATRIX_PREFIX)) {
                            when (val dec = StasisWakeAndMatrixEngine.decodeMatrixFrame(trimmed)) {
                                is VerifyResult.Accepted -> "Decoded OK (CRC ${dec.value.crc32Hex}): ${dec.value.payloadText}"
                                is VerifyResult.Rejected -> "Rejected: ${dec.reason}"
                            }
                        } else {
                            val enc = StasisWakeAndMatrixEngine.encodeMatrixFrame(trimmed)
                            "CRC ${enc.crc32Hex}: ${enc.wireFrame}"
                        }
                    },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("matrix_convert_button")
                ) { Text("Codec", style = MaterialTheme.typography.labelSmall) }
            }
            if (matrixOutput.isNotBlank()) {
                Text(
                    matrixOutput,
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = accents.custom
                )
            }

            HorizontalDivider()

            // 4. Nexus Safe Sovereign Shell
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Filled.Terminal, contentDescription = null, tint = accents.main, modifier = Modifier.size(18.dp))
                Text("Nexus Sovereign Shell (Safe · Local)", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                NexusShellEngine.QUICK_COMMANDS.forEach { cmd ->
                    FilterChip(
                        selected = false,
                        onClick = { runShellCommand(cmd) },
                        label = { Text(cmd, style = MaterialTheme.typography.labelSmall) },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("shell_quick_$cmd")
                    )
                }
            }
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = shellLog.joinToString("\n"),
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(10.dp)
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth().imePadding(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = shellDraft,
                    onValueChange = { shellDraft = it },
                    label = { Text("Shell command (e.g. status, translate hi)", style = MaterialTheme.typography.labelSmall) },
                    singleLine = true,
                    modifier = Modifier.weight(1f).testTag("shell_command_input")
                )
                FilledTonalButton(
                    onClick = {
                        if (shellDraft.isNotBlank()) {
                            runShellCommand(shellDraft)
                            shellDraft = ""
                        }
                    },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("shell_run_button")
                ) { Text("Run", style = MaterialTheme.typography.labelSmall) }
            }
        }
    }
}
