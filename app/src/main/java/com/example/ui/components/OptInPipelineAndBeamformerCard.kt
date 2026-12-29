package com.example.ui.components

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.StopCircle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.engine.BeamformerArrayMode
import com.example.engine.BeamformerState
import com.example.engine.ComputeShareState
import com.example.engine.OptInInputSwitches
import com.example.engine.OptInPipelineStage
import com.example.engine.OptInPipelineState
import com.example.engine.StageStatus
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalRoleAccents
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Compact, auditable card for:
 *  - The 6-stage Opt-in Pipeline (Inputs -> Signal DSP -> Pre-Recursion Checks ->
 *    Bounded Specialist Inference -> Post-Turn Eval & Memory -> User-Approved Mesh Sharing)
 *  - Live Microphone Array Beamforming (Stereo delay-and-sum + honest mono fallback)
 */
@Composable
fun OptInPipelineAndBeamformerCard(
    pipelineState: OptInPipelineState,
    beamformerState: BeamformerState,
    computeShareState: ComputeShareState = ComputeShareState(),
    onUpdateInputs: (OptInInputSwitches) -> Unit,
    onRunPreCheck: () -> Unit,
    onApproveShare: () -> Unit,
    onDeclineShare: () -> Unit,
    onStartBeamformer: () -> Unit,
    onHardStopBeamformer: () -> Unit,
    onSetSteeringAngle: (Float) -> Unit,
    onSetMicSpacingCm: (Float) -> Unit,
    onPermissionDenied: () -> Unit,
    onToggleMeshComputeShare: (Boolean) -> Unit = {},
    onDispatchSampleComputeJob: () -> Unit = {},
    onClearComputeCache: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val accents = LocalRoleAccents.current
    val context = LocalContext.current
    var expanded by remember { mutableStateOf(false) }

    val micPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) onStartBeamformer() else onPermissionDenied()
    }

    NexusCard(
        accent = accents.coder,
        testTag = "opt_in_pipeline_beamformer_card",
        modifier = modifier
    ) {
        NexusSectionHeader(
            icon = Icons.Filled.GraphicEq,
            eyebrow = "OPT-IN PIPELINE · ARRAY DSP",
            title = "6-Stage Flow & Mic Beamformer",
            accent = accents.coder,
            statusLabel = if (beamformerState.isRunning) beamformerState.arrayMode.label else "${pipelineState.inputs.activeCount}/4 IN",
            statusActive = beamformerState.isRunning || pipelineState.inputs.activeCount > 0
        )

        // Single-row horizontally scrollable 6-stage pipeline chain
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .testTag("pipeline_stage_strip"),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OptInPipelineStage.entries.forEachIndexed { idx, stage ->
                val st = pipelineState.stageStatuses[stage] ?: StageStatus.OFF
                val chipColor = when (st) {
                    StageStatus.PASSED, StageStatus.SHARED -> accents.custom
                    StageStatus.ACTIVE, StageStatus.READY -> accents.coder
                    StageStatus.BLOCKED -> MaterialTheme.colorScheme.error
                    StageStatus.AWAITING_APPROVAL -> accents.reasoning
                    StageStatus.OFF -> MaterialTheme.colorScheme.onSurfaceVariant
                }
                NexusStatusChip(
                    text = "${stage.stepNumber}.${stage.title.substringBefore(' ')}·${st.label}",
                    accent = chipColor,
                    showDot = st == StageStatus.ACTIVE || st == StageStatus.PASSED
                )
                if (idx < OptInPipelineStage.entries.lastIndex) {
                    Text(
                        "→",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Concise live status + Expand toggle
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = pipelineState.lastAuditNote,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            TextButton(
                onClick = { expanded = !expanded },
                modifier = Modifier.heightIn(min = 48.dp).testTag("pipeline_expand_toggle")
            ) {
                Icon(
                    if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    contentDescription = if (expanded) "Collapse pipeline controls" else "Expand pipeline controls",
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(4.dp))
                Text(if (expanded) "Hide" else "Controls", style = MaterialTheme.typography.labelSmall)
            }
        }

        // Pending user-approved mesh share gate (always visible when awaiting approval)
        val pending = pipelineState.pendingShare
        if (pending != null && pending.approvalStatus == StageStatus.AWAITING_APPROVAL) {
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, accents.reasoning.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "Stage 6 · User-Approved Mesh Share",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = accents.reasoning
                    )
                    Text(
                        pending.summaryPayload,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = onApproveShare,
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("pipeline_approve_share_button")
                        ) {
                            Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Approve & Share", maxLines = 1, style = MaterialTheme.typography.labelSmall)
                        }
                        OutlinedButton(
                            onClick = onDeclineShare,
                            modifier = Modifier.heightIn(min = 48.dp).testTag("pipeline_decline_share_button")
                        ) {
                            Text("Keep Local", maxLines = 1, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }

        AnimatedVisibility(visible = expanded) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Stage 1: Independent OFF-by-default input switches
                Text(
                    "1. Opt-in Inputs (independent, OFF by default)",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = pipelineState.inputs.micArrayEnabled,
                        onClick = {
                            onUpdateInputs(pipelineState.inputs.copy(micArrayEnabled = !pipelineState.inputs.micArrayEnabled))
                        },
                        label = { Text("Mic Array", maxLines = 1) },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("pipeline_input_mic_chip")
                    )
                    FilterChip(
                        selected = pipelineState.inputs.sensorSignalEnabled,
                        onClick = {
                            onUpdateInputs(pipelineState.inputs.copy(sensorSignalEnabled = !pipelineState.inputs.sensorSignalEnabled))
                        },
                        label = { Text("Sensors", maxLines = 1) },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("pipeline_input_sensor_chip")
                    )
                    FilterChip(
                        selected = pipelineState.inputs.folderContextEnabled,
                        onClick = {
                            onUpdateInputs(pipelineState.inputs.copy(folderContextEnabled = !pipelineState.inputs.folderContextEnabled))
                        },
                        label = { Text("Folder", maxLines = 1) },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("pipeline_input_folder_chip")
                    )
                    FilterChip(
                        selected = pipelineState.inputs.meshContextEnabled,
                        onClick = {
                            onUpdateInputs(pipelineState.inputs.copy(meshContextEnabled = !pipelineState.inputs.meshContextEnabled))
                        },
                        label = { Text("Mesh", maxLines = 1) },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("pipeline_input_mesh_chip")
                    )
                }

                // Stage 3 trigger + report
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    val rr = pipelineState.lastResourceReport
                    Text(
                        text = if (rr != null) {
                            "3. Check: ${rr.thermalLevel} · ${rr.availableRamMb}MB · cap ${pipelineState.lastOutputTokenCap} tok"
                        } else {
                            "3. Pre-recursion check not run yet."
                        },
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedButton(
                        onClick = onRunPreCheck,
                        modifier = Modifier.heightIn(min = 48.dp).testTag("pipeline_run_precheck_button")
                    ) {
                        Text("Check", style = MaterialTheme.typography.labelSmall)
                    }
                }

                // Stage 2: Microphone Array Beamformer
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, accents.coder.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "2. Mic Array Beamformer",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = accents.coder
                            )
                            Text(
                                beamformerState.arrayMode.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (beamformerState.arrayMode == BeamformerArrayMode.STEREO_ARRAY) {
                                    accents.custom
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }

                        // Plain-English Mic Array Explainer
                        Text(
                            "Delay-and-sum listens louder in the direction you aim (steering angle) using the gap between two mics (mic spacing). If your phone only exposes one mic, it runs honest mono mode with no fake direction estimate.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.testTag("beamformer_explainer_text")
                        )

                        // Polar gain arc Canvas (-90°..+90°)
                        BeamformerPolarArcCanvas(
                            polarResponse = beamformerState.polarResponse,
                            steeringAngleDeg = beamformerState.steeringAngleDeg,
                            estimatedDoaDeg = beamformerState.estimatedDoaDeg,
                            isStereo = beamformerState.arrayMode != BeamformerArrayMode.SINGLE_MIC_FALLBACK,
                            beamColor = accents.coder,
                            doaColor = accents.custom,
                            gridColor = MaterialTheme.colorScheme.outlineVariant,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(110.dp)
                        )

                        Text(
                            text = buildString {
                                append("RMS ").append(String.format(Locale.US, "%.3f", beamformerState.beamRms))
                                append(" · SNR ").append(beamformerState.snrEstimateDb.toInt()).append("dB")
                                if (beamformerState.arrayMode == BeamformerArrayMode.STEREO_ARRAY) {
                                    append(" · Gain ").append(String.format(Locale.US, "%+.1f", beamformerState.spatialGainDb)).append("dB")
                                    append(" · DOA ").append(beamformerState.estimatedDoaDeg?.let { "${it.toInt()}°" } ?: "—")
                                } else if (beamformerState.arrayMode == BeamformerArrayMode.SINGLE_MIC_FALLBACK) {
                                    append(" · Mono only (no fake DOA)")
                                }
                            },
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = MaterialTheme.colorScheme.onSurface
                        )

                        Text(
                            "Steering angle: ${beamformerState.steeringAngleDeg.toInt()}°",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Slider(
                            value = beamformerState.steeringAngleDeg,
                            onValueChange = onSetSteeringAngle,
                            valueRange = -90f..90f,
                            modifier = Modifier.fillMaxWidth().testTag("beamformer_angle_slider")
                        )

                        Text(
                            "Mic spacing: ${String.format(Locale.US, "%.1f", beamformerState.micSpacingCm)} cm",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Slider(
                            value = beamformerState.micSpacingCm,
                            onValueChange = onSetMicSpacingCm,
                            valueRange = 4f..20f,
                            modifier = Modifier.fillMaxWidth().testTag("beamformer_spacing_slider")
                        )

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    val granted = ContextCompat.checkSelfPermission(
                                        context,
                                        Manifest.permission.RECORD_AUDIO
                                    ) == PackageManager.PERMISSION_GRANTED
                                    if (granted) onStartBeamformer()
                                    else micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                },
                                enabled = !beamformerState.isRunning,
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("beamformer_start_button")
                            ) {
                                Icon(
                                    if (beamformerState.isRunning) Icons.Filled.Mic else Icons.Filled.MicOff,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(if (beamformerState.isRunning) "Running" else "Start Array", maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = onHardStopBeamformer,
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                                modifier = Modifier.heightIn(min = 48.dp).testTag("beamformer_stop_button")
                            ) {
                                Icon(Icons.Filled.StopCircle, contentDescription = "Stop mic array", modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Stop", maxLines = 1)
                            }
                        }

                        Text(
                            beamformerState.lastNote,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // Persistent State Contextualization & Cross-Mesh Compute Sharing (FBCMP1|)
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, accents.custom.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth().testTag("persistent_context_compute_panel")
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val ctx = pipelineState.persistentContext
                        Text(
                            "Persistent Context · Cross-Mesh Compute",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = accents.custom
                        )
                        Text(
                            text = "Turns: ${ctx.turnCount} · Lineage: ${ctx.parentStateHash.take(8).ifBlank { "root" }} → ${ctx.lastStateHash.take(8).ifBlank { "none" }}",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "Share whole-job compute (OFF default)",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    "FBCMP1 · signed & encrypted · cool/charged gate",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = computeShareState.shareComputeEnabled,
                                onCheckedChange = onToggleMeshComputeShare,
                                modifier = Modifier.testTag("mesh_compute_share_switch")
                            )
                        }
                        Text(
                            text = "Accepted ${computeShareState.acceptedCount} · Refused ${computeShareState.declinedCount} · Cache hits ${computeShareState.cacheHitCount} (${computeShareState.cacheByJobHash.size} cached)",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = computeShareState.lastStatusNote,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = onDispatchSampleComputeJob,
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("mesh_compute_dispatch_button")
                            ) {
                                Text("Dispatch Job", maxLines = 1, style = MaterialTheme.typography.labelSmall)
                            }
                            OutlinedButton(
                                onClick = onClearComputeCache,
                                modifier = Modifier.heightIn(min = 48.dp).testTag("mesh_compute_clear_cache_button")
                            ) {
                                Text("Clear Cache", maxLines = 1, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BeamformerPolarArcCanvas(
    polarResponse: List<Float>,
    steeringAngleDeg: Float,
    estimatedDoaDeg: Float?,
    isStereo: Boolean,
    beamColor: Color,
    doaColor: Color,
    gridColor: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val cx = size.width / 2f
        val cy = size.height - 10f
        val radius = minOf(size.width * 0.44f, size.height - 18f).coerceAtLeast(24f)

        // Semicircle grid rings
        for (frac in listOf(0.35f, 0.7f, 1.0f)) {
            drawArc(
                color = gridColor.copy(alpha = 0.35f),
                startAngle = 180f,
                sweepAngle = 180f,
                useCenter = false,
                topLeft = Offset(cx - radius * frac, cy - radius * frac),
                size = androidx.compose.ui.geometry.Size(radius * frac * 2f, radius * frac * 2f),
                style = Stroke(width = 1.5f)
            )
        }

        // Polar gain lobe
        if (polarResponse.size >= 2) {
            val path = Path()
            polarResponse.forEachIndexed { idx, gain ->
                val deg = -90.0 + (idx.toDouble() / (polarResponse.size - 1)) * 180.0
                val rad = deg * PI / 180.0
                val r = radius * gain.coerceIn(0.05f, 1f)
                val x = cx + (sin(rad) * r).toFloat()
                val y = cy - (cos(rad) * r).toFloat()
                if (idx == 0) path.moveTo(cx, cy)
                path.lineTo(x, y)
            }
            path.lineTo(cx, cy)
            path.close()
            drawPath(path, color = beamColor.copy(alpha = 0.22f))
            drawPath(path, color = beamColor, style = Stroke(width = 2.5f))
        }

        // Steering vector line
        val steerRad = steeringAngleDeg.coerceIn(-90f, 90f) * PI / 180.0
        drawLine(
            color = beamColor,
            start = Offset(cx, cy),
            end = Offset(cx + (sin(steerRad) * radius).toFloat(), cy - (cos(steerRad) * radius).toFloat()),
            strokeWidth = 3f
        )

        // Real DOA marker dot (only when stereo array detects an active source)
        if (isStereo && estimatedDoaDeg != null) {
            val doaRad = estimatedDoaDeg.coerceIn(-90f, 90f) * PI / 180.0
            drawCircle(
                color = doaColor,
                radius = 7f,
                center = Offset(cx + (sin(doaRad) * radius * 0.92f).toFloat(), cy - (cos(doaRad) * radius * 0.92f).toFloat())
            )
        }
    }
}
