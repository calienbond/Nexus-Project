package com.example.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import com.example.engine.CoupledScalars
import com.example.engine.NcmState
import com.example.engine.ThermalThrottleProfile
import com.example.ui.theme.LocalRoleAccents
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

private const val GOLDEN_ANGLE = 2.39996323f // pi * (3 - sqrt(5))
private const val FIVE_FOLD_STEP = (2.0 * PI / 5.0).toFloat()
private const val MAX_RIPPLES = 6
private const val RIPPLE_LIFE_MS = 2800f
private const val NODE_COUNT = 20

/**
 * Memory-light, zero-GC futuristic aperiodic quasicrystal cortex + Inverse Cymatics standing waves
 * + reactive water-pool backdrop.
 *
 * Uses fixed primitive FloatArrays (no per-frame heap allocations) and couples live to
 * [CoupledScalars], [NcmState], and [ThermalThrottleProfile]. Touch ripples are observed via
 * PointerEventPass.Initial without consuming events.
 */
@Composable
fun AperiodicCortexBackdrop(
    ncmState: NcmState,
    scalars: CoupledScalars,
    thermalProfile: ThermalThrottleProfile = ThermalThrottleProfile(),
    cymaticsEnabled: Boolean = true,
    voicePitch: Float = 1.0f,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val accents = LocalRoleAccents.current
    val baseBg = MaterialTheme.colorScheme.background
    val isDark = baseBg.red + baseBg.green + baseBg.blue < 1.5f

    // Single infinite phase oscillator scaled by Thermal Governor (Compose-test friendly)
    val cycleMs = (12000f * thermalProfile.animDurationScale).toInt().coerceIn(9000, 30000)
    val transition = rememberInfiniteTransition(label = "cortex_phase")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = cycleMs, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "cortex_cycle"
    )

    // Pre-allocated primitive arrays keep RAM flat on Galaxy A16 5G
    val nodeU = remember { FloatArray(NODE_COUNT) }
    val nodeV = remember { FloatArray(NODE_COUNT) }
    val nodeRole = remember { IntArray(NODE_COUNT) }
    val posX = remember { FloatArray(NODE_COUNT) }
    val posY = remember { FloatArray(NODE_COUNT) }
    val excite = remember { FloatArray(NODE_COUNT) }

    val edgePairs = remember {
        for (i in 0 until NODE_COUNT) {
            val t = (i + 0.5f) / NODE_COUNT.toFloat()
            val radius = 0.43f * sqrt(t)
            val theta = i * GOLDEN_ANGLE
            nodeU[i] = (0.5f + radius * cos(theta)).coerceIn(0.07f, 0.93f)
            nodeV[i] = (0.5f + radius * sin(theta)).coerceIn(0.07f, 0.93f)
            nodeRole[i] = i % 4
        }
        val tmp = ArrayList<Int>(64)
        for (i in 0 until NODE_COUNT) {
            for (j in i + 1 until NODE_COUNT) {
                val d = hypot(nodeU[i] - nodeU[j], nodeV[i] - nodeV[j])
                if (d in 0.10f..0.27f) {
                    tmp.add(i)
                    tmp.add(j)
                }
            }
        }
        tmp.toIntArray()
    }

    // Fixed ring buffer for reactive water-pool ripples
    val rippleX = remember { FloatArray(MAX_RIPPLES) }
    val rippleY = remember { FloatArray(MAX_RIPPLES) }
    val rippleBornMs = remember { LongArray(MAX_RIPPLES) }
    val rippleStrength = remember { FloatArray(MAX_RIPPLES) }
    var rippleHead by remember { mutableLongStateOf(0L) }
    var lastTouchMs by remember { mutableLongStateOf(0L) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val change = event.changes.firstOrNull() ?: continue
                        val now = System.currentTimeMillis()
                        val tap = change.pressed && !change.previousPressed
                        val drag = change.pressed && (now - lastTouchMs) > 160L
                        if (tap || drag) {
                            lastTouchMs = now
                            val idx = (rippleHead % MAX_RIPPLES).toInt()
                            rippleX[idx] = change.position.x
                            rippleY[idx] = change.position.y
                            rippleBornMs[idx] = now
                            rippleStrength[idx] = if (tap) 1.0f else 0.52f
                            rippleHead++
                        }
                    }
                }
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawRect(color = baseBg)

            val w = size.width
            val h = size.height
            val minDim = minOf(w, h)
            val center = Offset(w * 0.5f, h * 0.5f)
            val tPhase = phase * scalars.tempo
            val breathe = 0.5f + 0.5f * sin(tPhase * 2f)
            val masterAlpha = if (isDark) 1.0f else 0.42f
            val nowMs = System.currentTimeMillis()

            // 1. Breathing bioluminescent water-pool ambient glow (responds to live sensor energy & resonance)
            val energyBoost = 1f + scalars.sensorEnergy * 0.7f
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        accents.main.copy(alpha = ((0.07f + 0.06f * breathe * scalars.resonance) * energyBoost * masterAlpha).coerceIn(0f, 0.28f)),
                        accents.reasoning.copy(alpha = ((0.03f + 0.03f * scalars.coherence) * energyBoost * masterAlpha).coerceIn(0f, 0.18f)),
                        Color.Transparent
                    ),
                    center = center,
                    radius = minDim * (0.65f + 0.10f * breathe + 0.08f * scalars.sensorEnergy)
                ),
                radius = minDim * 0.85f,
                center = center
            )

            // 2. Never-repeating 5-fold Penrose/Ammann quasicrystal grid (governed by thermal profile)
            val gridLines = minOf(thermalProfile.gridHalfLines, if (scalars.ramPressure > 0.75f) 2 else 3)
            drawQuasicrystalField(
                w = w,
                h = h,
                phase = tPhase,
                breathe = breathe,
                lineHalfCount = gridLines,
                ncm = ncmState,
                colorA = accents.main,
                colorB = accents.coder,
                masterAlpha = masterAlpha
            )

            // 3. Inverse Cymatics standing-wave interference rings (coupled to voice pitch, swarm R & sensor energy)
            if (cymaticsEnabled && thermalProfile.cymaticsSteps >= 6) {
                drawInverseCymatics(
                    center = center,
                    minDim = minDim,
                    phase = tPhase,
                    voicePitch = voicePitch,
                    swarmR = scalars.swarmOrderR,
                    sensorEnergy = scalars.sensorEnergy,
                    steps = thermalProfile.cymaticsSteps,
                    colorA = accents.reasoning,
                    colorB = accents.custom,
                    masterAlpha = masterAlpha
                )
            }

            // 4. Reactive water-pool ripples
            for (rIdx in 0 until MAX_RIPPLES) {
                val born = rippleBornMs[rIdx]
                if (born == 0L) continue
                val ageMs = (nowMs - born).toFloat()
                if (ageMs !in 0f..RIPPLE_LIFE_MS) continue
                val progress = ageMs / RIPPLE_LIFE_MS
                val fade = (1f - progress) * (1f - progress) * rippleStrength[rIdx] * masterAlpha
                val baseR = progress * minDim * 0.72f
                val origin = Offset(rippleX[rIdx], rippleY[rIdx])
                for (ring in 0..2) {
                    val rad = baseR - ring * 20f
                    if (rad > 6f) {
                        val rc = if (ring % 2 == 0) accents.coder else accents.main
                        drawCircle(
                            color = rc.copy(alpha = (0.28f - ring * 0.07f) * fade),
                            radius = rad,
                            center = origin,
                            style = Stroke(width = (2.4f - ring * 0.55f).coerceAtLeast(1f))
                        )
                    }
                }
            }

            // 5. Update cortex nodes in-place (zero allocations)
            for (i in 0 until NODE_COUNT) {
                val sensorJiggle = 1f + scalars.sensorEnergy * 1.4f
                var px = nodeU[i] * w + sin(tPhase + i * 0.73f) * 5f * sensorJiggle
                var py = nodeV[i] * h + cos(tPhase * 0.8f + i * 0.73f) * 5f * sensorJiggle
                var ex = scalars.sensorEnergy * 0.22f
                for (rIdx in 0 until MAX_RIPPLES) {
                    val born = rippleBornMs[rIdx]
                    if (born == 0L) continue
                    val ageMs = (nowMs - born).toFloat()
                    if (ageMs !in 0f..RIPPLE_LIFE_MS) continue
                    val waveR = (ageMs / RIPPLE_LIFE_MS) * minDim * 0.72f
                    val dx = px - rippleX[rIdx]
                    val dy = py - rippleY[rIdx]
                    val dist = hypot(dx, dy).coerceAtLeast(1f)
                    val band = abs(dist - waveR)
                    if (band < 70f) {
                        val push = (1f - band / 70f) * (1f - ageMs / RIPPLE_LIFE_MS) * rippleStrength[rIdx]
                        px += (dx / dist) * push * 13f
                        py += (dy / dist) * push * 13f
                        if (push > ex) ex = push
                    }
                }
                posX[i] = px
                posY[i] = py
                excite[i] = ex
            }

            // Synaptic edges
            var e = 0
            while (e < edgePairs.size) {
                val i = edgePairs[e]
                val j = edgePairs[e + 1]
                val roleColor = when (nodeRole[i]) {
                    0 -> accents.main
                    1 -> accents.coder
                    2 -> accents.reasoning
                    else -> accents.custom
                }
                val ex = maxOf(excite[i], excite[j])
                val p = 0.5f + 0.5f * sin(tPhase * 2f + i * 0.5f + ncmState.phaseMain)
                val alpha = (0.05f + 0.08f * p * scalars.coherence + 0.30f * ex) * masterAlpha
                drawLine(
                    color = roleColor.copy(alpha = alpha.coerceIn(0f, 0.65f)),
                    start = Offset(posX[i], posY[i]),
                    end = Offset(posX[j], posY[j]),
                    strokeWidth = 1.0f + 1.6f * ex,
                    cap = StrokeCap.Round
                )
                e += 2
            }

            // Cortex soma nodes
            for (i in 0 until NODE_COUNT) {
                val roleColor = when (nodeRole[i]) {
                    0 -> accents.main
                    1 -> accents.coder
                    2 -> accents.reasoning
                    else -> accents.custom
                }
                val p = 0.5f + 0.5f * sin(tPhase * 2.5f + i * 0.85f + ncmState.phaseReasoning)
                val ex = excite[i]
                val rad = 2.5f + 2.0f * p + 4.5f * ex
                val centerPt = Offset(posX[i], posY[i])
                drawCircle(
                    color = roleColor.copy(alpha = ((0.10f + 0.14f * p * scalars.resonance + 0.42f * ex) * masterAlpha).coerceIn(0f, 0.65f)),
                    radius = rad * 2.9f,
                    center = centerPt
                )
                drawCircle(
                    color = roleColor.copy(alpha = ((0.28f + 0.34f * p + 0.52f * ex) * masterAlpha).coerceIn(0f, 0.95f)),
                    radius = rad,
                    center = centerPt
                )
            }
        }

        content()
    }
}

private fun DrawScope.drawInverseCymatics(
    center: Offset,
    minDim: Float,
    phase: Float,
    voicePitch: Float,
    swarmR: Float,
    sensorEnergy: Float,
    steps: Int,
    colorA: Color,
    colorB: Color,
    masterAlpha: Float
) {
    val n = (3f + voicePitch * 3.5f).coerceIn(3f, 9f)
    val m = (2f + swarmR * 4.5f).coerceIn(2f, 7f)
    val maxR = minDim * (0.44f + 0.06f * sensorEnergy)
    val ringCount = (steps / 7).coerceIn(1, 3)

    for (ring in 1..ringCount) {
        val baseR = maxR * (ring.toFloat() / ringCount.toFloat())
        val waveAmp = (8f + 16f * (1f - swarmR * 0.35f) + 12f * sensorEnergy) * (ring * 0.65f)
        val c = if (ring % 2 == 0) colorB else colorA
        val alpha = (0.045f + 0.055f * swarmR + 0.04f * sensorEnergy) * masterAlpha
        var prevX = 0f
        var prevY = 0f
        for (i in 0..steps) {
            val theta = (i.toFloat() / steps.toFloat()) * (2.0 * PI).toFloat()
            val mod = cos(n * theta + phase) * sin(m * theta - phase * 0.7f)
            val rad = baseR + waveAmp * mod
            val x = center.x + cos(theta) * rad
            val y = center.y + sin(theta) * rad
            if (i > 0) {
                drawLine(
                    color = c.copy(alpha = alpha.coerceIn(0f, 0.24f)),
                    start = Offset(prevX, prevY),
                    end = Offset(x, y),
                    strokeWidth = 1.25f,
                    cap = StrokeCap.Round
                )
            }
            prevX = x
            prevY = y
        }
    }
}

private fun DrawScope.drawQuasicrystalField(
    w: Float,
    h: Float,
    phase: Float,
    breathe: Float,
    lineHalfCount: Int,
    ncm: NcmState,
    colorA: Color,
    colorB: Color,
    masterAlpha: Float
) {
    val cx = w * 0.5f
    val cy = h * 0.5f
    val diag = hypot(w, h)
    val spacing = (minOf(w, h) / 7.5f).coerceIn(60f, 132f)
    val phiScale = 1.618034f

    for (m in 0 until 5) {
        val angle = m * FIVE_FOLD_STEP + sin(phase * 0.5f) * 0.035f
        val nx = cos(angle)
        val ny = sin(angle)
        val tx = -ny
        val ty = nx
        val familyColor = if (m % 2 == 0) colorA else colorB
        val familySpacing = if (m % 2 == 0) spacing else spacing * (phiScale / 1.38f)
        val shift = (phase / (2f * PI.toFloat())) * familySpacing * (if (m % 2 == 0) 1f else -0.618f) +
            (if (m == 0) ncm.phaseMain else ncm.phaseReasoning) * 14f

        for (k in -lineHalfCount..lineHalfCount) {
            val offset = (k * familySpacing + (shift % familySpacing)) - (familySpacing * 0.5f)
            val ox = cx + nx * offset
            val oy = cy + ny * offset
            val waveAlpha = (0.025f + 0.028f * breathe) * masterAlpha
            drawLine(
                color = familyColor.copy(alpha = waveAlpha),
                start = Offset(ox - tx * diag, oy - ty * diag),
                end = Offset(ox + tx * diag, oy + ty * diag),
                strokeWidth = 1f
            )
        }
    }
}
