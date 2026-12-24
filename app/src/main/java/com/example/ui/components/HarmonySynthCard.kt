package com.example.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.engine.HarmonyPreset
import com.example.engine.HarmonySynthState
import com.example.ui.theme.LocalRoleAccents
import java.util.Locale
import kotlin.math.PI
import kotlin.math.sin

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HarmonySynthCard(
    synthState: HarmonySynthState,
    onTogglePlay: () -> Unit,
    onSelectPreset: (HarmonyPreset) -> Unit,
    onSetVelocityC: (Float) -> Unit,
    onSetVolume: (Float) -> Unit,
    onSetCoupleNcm: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val accents = LocalRoleAccents.current
    val infinite = rememberInfiniteTransition(label = "harmony_wave")
    val wavePhase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = if (synthState.isPlaying) {
                    (2200 * synthState.lorentzGamma.coerceAtMost(4f)).toInt()
                } else 5200,
                easing = LinearEasing
            ),
            repeatMode = RepeatMode.Restart
        ),
        label = "wave_phase"
    )

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(
            1.dp,
            if (synthState.isPlaying) accents.custom else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Filled.GraphicEq,
                        contentDescription = null,
                        tint = if (synthState.isPlaying) accents.custom else accents.coder,
                        modifier = Modifier.size(22.dp)
                    )
                    Column {
                        Text("Harmony State Freq Generator", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = String.format(
                                Locale.US,
                                "%.1f Hz L / %.1f Hz R · Δ %.2f Hz · γ=%.2f",
                                synthState.effectiveCarrierHz,
                                synthState.effectiveCarrierHz + synthState.effectiveBeatHz,
                                synthState.effectiveBeatHz,
                                synthState.lorentzGamma
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (synthState.isPlaying) accents.custom else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Button(
                    onClick = onTogglePlay,
                    modifier = Modifier.testTag("harmony_play_button"),
                    colors = if (synthState.isPlaying) {
                        ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                    } else {
                        ButtonDefaults.buttonColors(
                            containerColor = accents.custom,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        )
                    }
                ) {
                    Icon(
                        imageVector = if (synthState.isPlaying) Icons.Filled.Stop else Icons.Filled.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(if (synthState.isPlaying) "Stop" else "Tone")
                }
            }

            // Live stereo binaural + harmonic fifth interference waveform
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp)
            ) {
                val w = size.width
                val h = size.height
                val midY = h / 2f
                val amp = if (synthState.isPlaying) h * 0.34f else h * 0.16f

                // Center baseline
                drawLine(
                    color = accents.codeBorder,
                    start = Offset(0f, midY),
                    end = Offset(w, midY),
                    strokeWidth = 1f
                )

                val leftPath = Path()
                val rightPath = Path()
                val steps = 80
                val carrierCycles = (synthState.effectiveCarrierHz / 90f).coerceIn(2f, 9f)
                val beatCycles = (synthState.effectiveBeatHz / 12f).coerceIn(0.3f, 4f)

                for (i in 0..steps) {
                    val t = i.toFloat() / steps.toFloat()
                    val x = t * w
                    val yL = midY + sin(t * carrierCycles * 2f * PI.toFloat() + wavePhase) * amp
                    val yR = midY + sin(t * (carrierCycles + beatCycles) * 2f * PI.toFloat() + wavePhase * 1.15f) *
                        (amp * (0.72f + synthState.ncmCoherenceR * 0.28f))
                    if (i == 0) {
                        leftPath.moveTo(x, yL)
                        rightPath.moveTo(x, yR)
                    } else {
                        leftPath.lineTo(x, yL)
                        rightPath.lineTo(x, yR)
                    }
                }

                drawPath(
                    path = leftPath,
                    color = accents.coder,
                    style = Stroke(width = 2.5f, cap = StrokeCap.Round)
                )
                drawPath(
                    path = rightPath,
                    color = accents.reasoning.copy(alpha = 0.85f),
                    style = Stroke(width = 2.5f, cap = StrokeCap.Round)
                )
            }

            // Harmony preset chips
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                HarmonyPreset.entries.forEach { preset ->
                    FilterChip(
                        selected = synthState.preset == preset,
                        onClick = { onSelectPreset(preset) },
                        label = { Text(preset.label, style = MaterialTheme.typography.labelSmall) },
                        modifier = Modifier.testTag("harmony_preset_${preset.key}")
                    )
                }
            }

            // Relativistic Lorentz Time-Warp slider (hear time dilation slow pitch & beat)
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = String.format(Locale.US, "Time-Machine Warp: v = %.2fc", synthState.velocityFractionC),
                        style = MaterialTheme.typography.labelMedium,
                        color = accents.main
                    )
                    Text(
                        text = String.format(Locale.US, "γ = %.2f (clock %.0f%%)", synthState.lorentzGamma, 100f / synthState.lorentzGamma),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Slider(
                    value = synthState.velocityFractionC,
                    onValueChange = onSetVelocityC,
                    valueRange = 0f..0.99f,
                    modifier = Modifier.testTag("harmony_timewarp_slider")
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Volume: ${(synthState.volume * 100).toInt()}%",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Slider(
                        value = synthState.volume,
                        onValueChange = onSetVolume,
                        valueRange = 0.05f..0.9f
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(horizontalAlignment = Alignment.End) {
                    Text("NCM R-Link", style = MaterialTheme.typography.labelSmall)
                    Switch(
                        checked = synthState.coupleNcmCoherence,
                        onCheckedChange = onSetCoupleNcm,
                        modifier = Modifier.testTag("harmony_ncm_couple_switch")
                    )
                }
            }
        }
    }
}
