package com.example.wallpaper

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.os.Handler
import android.os.Looper
import android.service.wallpaper.WallpaperService
import android.view.MotionEvent
import android.view.SurfaceHolder
import com.example.engine.FieldSensorBridge
import com.example.engine.ThermalLevel
import com.example.engine.VesselStateBridge
import com.example.engine.VesselWallpaperState
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Real interactive Android Live Wallpaper sharing LocalForge's 5-fold aperiodic quasicrystal,
 * Inverse Cymatics standing-wave interference, reactive water-pool touch ripples, and live
 * zero-permission hardware sensor telemetry via [FieldSensorBridge] & [VesselStateBridge].
 */
class LocalForgeWallpaperService : WallpaperService() {

    override fun onCreateEngine(): Engine = CortexWallpaperEngine()

    private inner class CortexWallpaperEngine : Engine() {
        private val handler = Handler(Looper.getMainLooper())
        private val sensorBridge = FieldSensorBridge(applicationContext)
        private var visible = false
        private var phase = 0f
        private var lastFrameMs = System.currentTimeMillis()
        private var lastStateReadMs = 0L
        private var vesselState = VesselWallpaperState()

        private val bgPaint = Paint().apply { color = Color.rgb(9, 13, 21) }
        private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val nodePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

        // Pre-allocated zero-GC arrays for cortex nodes & water-pool touch ripples
        private val nodeCount = 20
        private val nodeU = FloatArray(nodeCount)
        private val nodeV = FloatArray(nodeCount)
        private val posX = FloatArray(nodeCount)
        private val posY = FloatArray(nodeCount)

        private val maxRipples = 6
        private val rippleX = FloatArray(maxRipples)
        private val rippleY = FloatArray(maxRipples)
        private val rippleBornMs = LongArray(maxRipples)
        private val rippleStrength = FloatArray(maxRipples)
        private var rippleHead = 0

        private val drawTask = Runnable { drawFrame() }

        init {
            val goldenAngle = 2.39996323f
            for (i in 0 until nodeCount) {
                val t = (i + 0.5f) / nodeCount.toFloat()
                val r = 0.42f * sqrt(t)
                val theta = i * goldenAngle
                nodeU[i] = (0.5f + r * cos(theta)).coerceIn(0.08f, 0.92f)
                nodeV[i] = (0.5f + r * sin(theta)).coerceIn(0.08f, 0.92f)
            }
            setTouchEventsEnabled(true)
        }

        override fun onVisibilityChanged(isVisible: Boolean) {
            visible = isVisible
            if (visible) {
                sensorBridge.start()
                lastFrameMs = System.currentTimeMillis()
                drawFrame()
            } else {
                handler.removeCallbacks(drawTask)
                sensorBridge.stop()
            }
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            visible = false
            handler.removeCallbacks(drawTask)
            sensorBridge.stop()
            super.onSurfaceDestroyed(holder)
        }

        override fun onTouchEvent(event: MotionEvent) {
            if (event.actionMasked == MotionEvent.ACTION_DOWN || event.actionMasked == MotionEvent.ACTION_MOVE) {
                val idx = rippleHead % maxRipples
                rippleX[idx] = event.x
                rippleY[idx] = event.y
                rippleBornMs[idx] = System.currentTimeMillis()
                rippleStrength[idx] = if (event.actionMasked == MotionEvent.ACTION_DOWN) 1.0f else 0.55f
                rippleHead++
            }
            super.onTouchEvent(event)
        }

        private fun drawFrame() {
            if (!visible) return
            val now = System.currentTimeMillis()
            val dtSec = ((now - lastFrameMs).coerceIn(16L, 120L)) / 1000f
            lastFrameMs = now

            if (now - lastStateReadMs > 1200L) {
                vesselState = VesselStateBridge.read(applicationContext)
                lastStateReadMs = now
            }

            val hwEnergy = sensorBridge.snapshot.value.normalizedEnergy
            val energy = maxOf(hwEnergy, vesselState.sensorEnergy)
            val tempo = 0.55f + vesselState.resonance * 0.55f + energy * 0.5f
            phase = (phase + dtSec * tempo) % (2.0 * PI).toFloat()

            val holder = surfaceHolder
            var canvas: Canvas? = null
            try {
                canvas = holder.lockCanvas()
                if (canvas != null) {
                    renderScene(canvas, now, energy)
                }
            } finally {
                if (canvas != null) {
                    runCatching { holder.unlockCanvasAndPost(canvas) }
                }
            }

            val delayMs = when (vesselState.thermalLevel) {
                ThermalLevel.CRITICAL.name -> 100L
                ThermalLevel.THROTTLED.name -> 66L
                ThermalLevel.WARM.name -> 42L
                else -> 33L
            }
            handler.removeCallbacks(drawTask)
            if (visible) handler.postDelayed(drawTask, delayMs)
        }

        private fun renderScene(canvas: Canvas, nowMs: Long, energy: Float) {
            val w = canvas.width.toFloat()
            val h = canvas.height.toFloat()
            val minDim = minOf(w, h)
            val cx = w * 0.5f
            val cy = h * 0.5f
            val breathe = 0.5f + 0.5f * sin(phase * 2f)

            canvas.drawRect(0f, 0f, w, h, bgPaint)

            // Ambient bioluminescent pool glow
            val glowRadius = minDim * (0.65f + 0.10f * breathe + 0.08f * energy)
            glowPaint.shader = RadialGradient(
                cx, cy, glowRadius,
                intArrayOf(
                    Color.argb((28 + 26 * breathe * vesselState.resonance + 22 * energy).toInt().coerceIn(0, 90), 255, 179, 71),
                    Color.argb((14 + 18 * vesselState.coherence).toInt().coerceIn(0, 60), 167, 139, 250),
                    Color.TRANSPARENT
                ),
                floatArrayOf(0f, 0.45f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(cx, cy, glowRadius, glowPaint)

            // 5-fold aperiodic quasicrystal grid
            val step = (2.0 * PI / 5.0).toFloat()
            val diag = hypot(w, h)
            val spacing = (minDim / 7.2f).coerceIn(60f, 160f)
            val halfLines = if (vesselState.thermalLevel == ThermalLevel.CRITICAL.name) 2 else 3
            linePaint.strokeWidth = 1.6f
            for (m in 0 until 5) {
                val angle = m * step + sin(phase * 0.45f) * 0.04f
                val nx = cos(angle)
                val ny = sin(angle)
                val tx = -ny
                val ty = nx
                val familySpacing = if (m % 2 == 0) spacing else spacing * 1.17f
                val shift = (phase / (2f * PI.toFloat())) * familySpacing * (if (m % 2 == 0) 1f else -0.618f) +
                    (if (m == 0) vesselState.phaseMain else vesselState.phaseReasoning) * 14f
                linePaint.color = if (m % 2 == 0) {
                    Color.argb((14 + 12 * breathe).toInt(), 255, 180, 74)
                } else {
                    Color.argb((14 + 12 * breathe).toInt(), 56, 189, 248)
                }
                for (k in -halfLines..halfLines) {
                    val off = (k * familySpacing + (shift % familySpacing)) - familySpacing * 0.5f
                    val ox = cx + nx * off
                    val oy = cy + ny * off
                    canvas.drawLine(ox - tx * diag, oy - ty * diag, ox + tx * diag, oy + ty * diag, linePaint)
                }
            }

            // Inverse Cymatics standing-wave interference
            if (vesselState.cymaticsEnabled) {
                val n = (3f + vesselState.voicePitch * 3.5f).coerceIn(3f, 9f)
                val m = (2f + vesselState.swarmOrderR * 4.5f).coerceIn(2f, 7f)
                val steps = 36
                linePaint.strokeWidth = 2.0f
                for (ring in 1..2) {
                    val baseR = minDim * (0.20f + ring * 0.12f)
                    val amp = (12f + 18f * energy + 12f * (1f - vesselState.swarmOrderR * 0.3f)) * ring
                    linePaint.color = if (ring == 1) Color.argb(38, 167, 139, 250) else Color.argb(30, 52, 211, 153)
                    var px = 0f
                    var py = 0f
                    for (i in 0..steps) {
                        val theta = (i.toFloat() / steps) * (2.0 * PI).toFloat()
                        val mod = cos(n * theta + phase) * sin(m * theta - phase * 0.7f)
                        val r = baseR + amp * mod
                        val x = cx + cos(theta) * r
                        val y = cy + sin(theta) * r
                        if (i > 0) canvas.drawLine(px, py, x, y, linePaint)
                        px = x
                        py = y
                    }
                }
            }

            // Reactive water-pool touch ripples
            for (rIdx in 0 until maxRipples) {
                val born = rippleBornMs[rIdx]
                if (born == 0L) continue
                val age = (nowMs - born).toFloat()
                if (age !in 0f..2600f) continue
                val prog = age / 2600f
                val fade = (1f - prog) * (1f - prog) * rippleStrength[rIdx]
                val baseR = prog * minDim * 0.72f
                for (ring in 0..2) {
                    val rad = baseR - ring * 26f
                    if (rad > 8f) {
                        linePaint.strokeWidth = (4f - ring).coerceAtLeast(1.2f)
                        linePaint.color = if (ring % 2 == 0) {
                            Color.argb((110 * fade).toInt().coerceIn(0, 140), 56, 189, 248)
                        } else {
                            Color.argb((95 * fade).toInt().coerceIn(0, 120), 255, 180, 74)
                        }
                        canvas.drawCircle(rippleX[rIdx], rippleY[rIdx], rad, linePaint)
                    }
                }
            }

            // Cortex soma nodes pushed by ripples
            for (i in 0 until nodeCount) {
                var x = nodeU[i] * w + sin(phase + i * 0.73f) * 8f * (1f + energy)
                var y = nodeV[i] * h + cos(phase * 0.8f + i * 0.73f) * 8f * (1f + energy)
                var excite = energy * 0.25f
                for (rIdx in 0 until maxRipples) {
                    val born = rippleBornMs[rIdx]
                    if (born == 0L) continue
                    val age = (nowMs - born).toFloat()
                    if (age !in 0f..2600f) continue
                    val waveR = (age / 2600f) * minDim * 0.72f
                    val dx = x - rippleX[rIdx]
                    val dy = y - rippleY[rIdx]
                    val dist = hypot(dx, dy).coerceAtLeast(1f)
                    val band = abs(dist - waveR)
                    if (band < 90f) {
                        val push = (1f - band / 90f) * (1f - age / 2600f) * rippleStrength[rIdx]
                        x += (dx / dist) * push * 18f
                        y += (dy / dist) * push * 18f
                        if (push > excite) excite = push
                    }
                }
                posX[i] = x
                posY[i] = y
                val p = 0.5f + 0.5f * sin(phase * 2.5f + i * 0.85f)
                val rad = 4.5f + 3f * p + 6f * excite
                nodePaint.color = when (i % 4) {
                    0 -> Color.argb((120 + 110 * excite).toInt().coerceIn(0, 255), 255, 180, 74)
                    1 -> Color.argb((120 + 110 * excite).toInt().coerceIn(0, 255), 56, 189, 248)
                    2 -> Color.argb((120 + 110 * excite).toInt().coerceIn(0, 255), 167, 139, 250)
                    else -> Color.argb((120 + 110 * excite).toInt().coerceIn(0, 255), 52, 211, 153)
                }
                canvas.drawCircle(posX[i], posY[i], rad, nodePaint)
            }

            // Additive live Overseer telemetry ring (mirrors real local state, zero extra allocations)
            if (vesselState.wallpaperMirrorEnabled) {
                val baseRingR = minDim * (0.14f + 0.03f * vesselState.ratioR)
                val pulseBoost = if (vesselState.isInferring || vesselState.radioOnAir) 0.035f * breathe else 0.01f * breathe
                linePaint.strokeWidth = if (vesselState.isInferring || vesselState.radioOnAir) 3.0f else 1.8f
                linePaint.color = when {
                    vesselState.radioOnAir -> Color.argb((120 + 70 * breathe).toInt().coerceIn(0, 220), 255, 179, 71)
                    vesselState.isInferring -> Color.argb((110 + 70 * breathe).toInt().coerceIn(0, 220), 56, 189, 248)
                    vesselState.relayActive -> Color.argb((80 + 40 * breathe).toInt().coerceIn(0, 180), 52, 211, 153)
                    else -> Color.argb(55, 167, 139, 250)
                }
                canvas.drawCircle(cx, cy, baseRingR + minDim * pulseBoost, linePaint)

                // Draw small distinct-ω peer orbit markers capped at 12 for smooth mobile FPS
                val orbitCount = maxOf(vesselState.distinctOmegaCount, vesselState.peerCount).coerceIn(1, 12)
                val orbitR = baseRingR + minDim * 0.055f
                for (pIdx in 0 until orbitCount) {
                    val omegaSpeed = 0.55f + (pIdx % 5) * 0.21f
                    val theta = phase * omegaSpeed + pIdx * ((2.0 * PI / orbitCount).toFloat())
                    val px = cx + cos(theta) * orbitR
                    val py = cy + sin(theta) * orbitR
                    nodePaint.color = if (pIdx < vesselState.peerCount) {
                        Color.argb(210, 52, 211, 153)
                    } else {
                        Color.argb(120, 56, 189, 248)
                    }
                    canvas.drawCircle(px, py, if (pIdx < vesselState.peerCount) 5.5f else 3.5f, nodePaint)
                }
            }
        }
    }
}
