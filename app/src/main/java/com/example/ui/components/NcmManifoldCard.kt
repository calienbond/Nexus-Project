package com.example.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoMode
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.engine.NcmState
import com.example.ui.theme.LocalRoleAccents
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Interactive Neural Coupling Manifold (NCM) phase-space visualizer.
 * Renders the 4 coupled oscillators (Main, Coder, Reasoning, Engram Memory), their Kuramoto
 * synchronization order parameter R, and live recursive coupling controls.
 */
@Composable
fun NcmManifoldCard(
    ncmState: NcmState,
    onToggleAdaptive: (Boolean) -> Unit,
    onSetGain: (Float) -> Unit,
    onSetDepth: (Int) -> Unit,
    onHarmonize: () -> Unit,
    modifier: Modifier = Modifier
) {
    val accents = LocalRoleAccents.current
    val infiniteTransition = rememberInfiniteTransition(label = "ncm_orbit")
    val drift by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 16000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "ncm_drift"
    )

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, accents.coder.copy(alpha = 0.4f)),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.AutoMode,
                        contentDescription = null,
                        tint = accents.coder,
                        modifier = Modifier.size(22.dp)
                    )
                    Column {
                        Text(
                            text = "NCM Recursive Manifold",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = "Kuramoto Phase Coupling · Cycle #${ncmState.cycleCount}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                TextButton(
                    onClick = onHarmonize,
                    modifier = Modifier.testTag("ncm_harmonize_button")
                ) {
                    Icon(Icons.Filled.Sync, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Harmonize")
                }
            }

            // Live Phase-Space Canvas
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(176.dp),
                contentAlignment = Alignment.Center
            ) {
                val mainColor = accents.main
                val coderColor = accents.coder
                val reasonColor = accents.reasoning
                val engramColor = accents.custom
                val ringStroke = MaterialTheme.colorScheme.outline

                Canvas(modifier = Modifier.matchParentSize()) {
                    val center = Offset(size.width / 2f, size.height / 2f)
                    val radius = min(size.width, size.height) * 0.38f

                    // Subtle atmospheric radial glow proportional to resonance R
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                coderColor.copy(alpha = 0.10f + ncmState.resonance * 0.14f),
                                Color.Transparent
                            ),
                            center = center,
                            radius = radius * 1.45f
                        ),
                        radius = radius * 1.45f,
                        center = center
                    )

                    // Outer unit circle & inner coherence ring
                    drawCircle(
                        color = ringStroke.copy(alpha = 0.55f),
                        radius = radius,
                        center = center,
                        style = Stroke(width = 1.5.dp.toPx())
                    )
                    drawCircle(
                        color = reasonColor.copy(alpha = 0.25f),
                        radius = radius * ncmState.coherence.coerceIn(0.2f, 0.95f),
                        center = center,
                        style = Stroke(width = 1.dp.toPx())
                    )

                    val nodes = listOf(
                        Triple(ncmState.phaseMain + drift * 0.35f, mainColor, 1.0f),
                        Triple(ncmState.phaseCoder + drift * 0.35f, coderColor, 1.0f),
                        Triple(ncmState.phaseReasoning + drift * 0.35f, reasonColor, 1.0f),
                        Triple(ncmState.phaseEngram + drift * 0.35f, engramColor, 1.0f)
                    )

                    val positions = nodes.map { (angle, color, _) ->
                        Offset(
                            x = center.x + cos(angle.toDouble()).toFloat() * radius,
                            y = center.y + sin(angle.toDouble()).toFloat() * radius
                        ) to color
                    }

                    // Draw pairwise coupling edges (alpha scales with couplingGain & resonance)
                    val edgeAlpha = (0.15f + (ncmState.couplingGain / 1.5f) * 0.38f).coerceIn(0.12f, 0.6f)
                    for (i in positions.indices) {
                        for (j in i + 1 until positions.size) {
                            drawLine(
                                color = coderColor.copy(alpha = edgeAlpha),
                                start = positions[i].first,
                                end = positions[j].first,
                                strokeWidth = (1.2f + ncmState.resonance * 1.6f).dp.toPx()
                            )
                        }
                    }

                    // Draw resultant Kuramoto Order Parameter vector R from center
                    var meanX = 0f
                    var meanY = 0f
                    positions.forEach { (pos, _) ->
                        meanX += (pos.x - center.x) / positions.size
                        meanY += (pos.y - center.y) / positions.size
                    }
                    val orderTip = Offset(center.x + meanX, center.y + meanY)
                    drawLine(
                        color = Color.White.copy(alpha = 0.85f),
                        start = center,
                        end = orderTip,
                        strokeWidth = 2.dp.toPx()
                    )
                    drawCircle(
                        color = Color.White,
                        radius = 4.dp.toPx(),
                        center = orderTip
                    )

                    // Draw the 4 oscillator nodes (Main Amber, Coder Cyan, Reasoning Violet, Engram Emerald)
                    positions.forEach { (pos, color) ->
                        drawCircle(
                            color = color.copy(alpha = 0.25f),
                            radius = 12.dp.toPx(),
                            center = pos
                        )
                        drawCircle(
                            color = color,
                            radius = 6.dp.toPx(),
                            center = pos
                        )
                    }
                }
            }

            // Live coupled math vector pills
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                MetricPill(
                    text = String.format(Locale.US, "R=%.2f", ncmState.resonance),
                    accent = accents.coder,
                    modifier = Modifier.weight(1f)
                )
                MetricPill(
                    text = String.format(Locale.US, "c=%.2f", ncmState.coherence),
                    accent = accents.custom,
                    modifier = Modifier.weight(1f)
                )
                MetricPill(
                    text = String.format(Locale.US, "u=%.2f", ncmState.uncertainty),
                    accent = accents.reasoning,
                    modifier = Modifier.weight(1f)
                )
                MetricPill(
                    text = String.format(Locale.US, "e=%.2f", ncmState.curiosity),
                    accent = accents.main,
                    modifier = Modifier.weight(1f)
                )
            }

            // Plain-English NCM Loop Explainer
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, accents.coder.copy(alpha = 0.28f)),
                modifier = Modifier.fillMaxWidth().testTag("ncm_explainer_box")
            ) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        "How the NCM Loop works (plain English)",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = accents.coder
                    )
                    Text(
                        "Each turn checks memory match (c), novelty (u), curiosity (e), and how synced Main/Coder/Reasoning/Engram are (R). High K pulls voices together; low K keeps them independent. 1× answers fast, 2× adds a self-check, 3× converges—without modifying model weights.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Recursive Depth Selector
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "RECURSIVE COUPLING DEPTH (@ncm)",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        1 to "1× Direct",
                        2 to "2× Self-Audit",
                        3 to "3× Converge"
                    ).forEach { (depth, label) ->
                        FilterChip(
                            selected = ncmState.recursiveDepth == depth,
                            onClick = { onSetDepth(depth) },
                            modifier = Modifier.testTag("ncm_depth_$depth"),
                            label = { Text(label, style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }
            }

            // Coupling Gain K slider
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Coupling Gain (K)",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = String.format(Locale.US, "%.2f", ncmState.couplingGain),
                        style = MaterialTheme.typography.labelMedium,
                        color = accents.coder
                    )
                }
                Slider(
                    value = ncmState.couplingGain,
                    onValueChange = onSetGain,
                    valueRange = 0.1f..1.5f
                )
            }

            // Adaptive Sampler Coupling toggle
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Couple Math → GGUF Sampler",
                        style = MaterialTheme.typography.titleSmall
                    )
                    Text(
                        text = "Modulates temperature & top-p live from curiosity, entropy, and resonance.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = ncmState.adaptiveModulation,
                    onCheckedChange = onToggleAdaptive,
                    modifier = Modifier.testTag("ncm_adaptive_switch")
                )
            }
        }
    }
}
