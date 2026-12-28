package com.example.engine

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

// -----------------------------------------------------------------------------
// 1. Coupled Phase Swarm (Harmonious Multilarity across 4 persona oscillators)
// -----------------------------------------------------------------------------

data class PersonaSwarmState(
    val phaseMain: Float = 0.25f,
    val phaseCoder: Float = 1.15f,
    val phaseReasoning: Float = 2.35f,
    val phaseMirror: Float = 4.10f,
    val couplingK: Float = 0.90f,
    val orderR: Float = 0.52f,
    val stepCount: Int = 0,
    val regime: String = "Creative Friction"
) {
    fun phases(): FloatArray = floatArrayOf(phaseMain, phaseCoder, phaseReasoning, phaseMirror)
}

// -----------------------------------------------------------------------------
// 2. Paired Engram State-Sync (Simulated nonlocal correlation across workspaces)
// -----------------------------------------------------------------------------

data class PairedNodeSync(
    val id: String = UUID.randomUUID().toString(),
    val labelA: String,
    val labelB: String,
    val curiosity: Float = 0.55f,
    val lorentzGamma: Float = 1.25f,
    val seedNote: String = "harmonic seed",
    val perturbationCount: Int = 0,
    val updatedAtMs: Long = System.currentTimeMillis()
)

// -----------------------------------------------------------------------------
// 3. Relativistic Light-Speed Delay Simulator
// -----------------------------------------------------------------------------

enum class RelayDistancePreset(
    val label: String,
    val lightDelayMs: Long,    // real-time scaled simulation delay in UI ms
    val physicalDelayLabel: String,
    val timeDilationGamma: Float
) {
    EARTH_MOON("Earth ↔ Moon", 1280L, "1.28 s one-way", 1.000f),
    EARTH_MARS("Earth ↔ Mars", 4500L, "~3–22 min (scaled 4.5s)", 1.000f),
    DEEP_PROBE("Voyager Belt", 7000L, "~22 hr (scaled 7.0s)", 1.015f),
    EVENT_HORIZON("Horizon Rim", 8500L, "Extreme redshift (γ=2.4x)", 2.400f)
}

data class DelayedRelayMessage(
    val id: String = UUID.randomUUID().toString(),
    val fromAgent: String,
    val toAgent: String,
    val payload: String,
    val sentAtMs: Long,
    val deliverAtMs: Long,
    val distanceLabel: String
) {
    fun isDelivered(nowMs: Long): Boolean = nowMs >= deliverAtMs
    fun remainingSec(nowMs: Long): Float = ((deliverAtMs - nowMs).coerceAtLeast(0L) / 1000f)
}

data class DistanceLabState(
    val swarm: PersonaSwarmState = PersonaSwarmState(),
    val pairs: List<PairedNodeSync> = emptyList(),
    val relayPreset: RelayDistancePreset = RelayDistancePreset.EARTH_MOON,
    val relayQueue: List<DelayedRelayMessage> = emptyList(),
    val cymaticsEnabled: Boolean = true,
    val sensorSweepEnabled: Boolean = false
)

/**
 * Pure float-math engine for Harmonious Multilarity & "Experiments at a Distance".
 * Note: paired state sync is an offline deterministic simulation for exploring correlated parameters,
 * not physical quantum entanglement.
 */
object DistanceResonanceLab {

    private const val TWO_PI = (2.0 * PI).toFloat()
    private const val PAIRS_FILE = "paired_engrams.json"

    private val OMEGAS = floatArrayOf(0.24f, 0.19f, 0.29f, 0.22f)

    fun stepSwarm(current: PersonaSwarmState, dt: Float = 0.35f): PersonaSwarmState {
        val phases = current.phases()
        val k = current.couplingK.coerceIn(0f, 2.5f)
        val next = FloatArray(4)
        for (i in 0 until 4) {
            var sum = 0.0
            for (j in 0 until 4) {
                sum += sin((phases[j] - phases[i]).toDouble())
            }
            next[i] = wrapAngle(phases[i] + (OMEGAS[i] + (k / 4f) * sum.toFloat()) * dt)
        }
        val r = computeOrderParameter(next)
        val regime = classifyRegime(r)
        return current.copy(
            phaseMain = next[0],
            phaseCoder = next[1],
            phaseReasoning = next[2],
            phaseMirror = next[3],
            orderR = r,
            stepCount = current.stepCount + 1,
            regime = regime
        )
    }

    fun divergeSwarm(current: PersonaSwarmState): PersonaSwarmState {
        val next = floatArrayOf(0f, PI.toFloat() * 0.5f, PI.toFloat(), PI.toFloat() * 1.5f)
        val r = computeOrderParameter(next)
        return current.copy(
            phaseMain = next[0],
            phaseCoder = next[1],
            phaseReasoning = next[2],
            phaseMirror = next[3],
            orderR = r,
            regime = classifyRegime(r)
        )
    }

    fun computeOrderParameter(phases: FloatArray): Float {
        if (phases.isEmpty()) return 0f
        var sc = 0.0
        var ss = 0.0
        for (theta in phases) {
            sc += cos(theta.toDouble())
            ss += sin(theta.toDouble())
        }
        val mc = sc / phases.size
        val ms = ss / phases.size
        return sqrt(mc * mc + ms * ms).toFloat().coerceIn(0f, 1f)
    }

    fun classifyRegime(r: Float): String = when {
        r >= 0.82f -> "Constructive Lock"
        r >= 0.52f -> "Harmonic Drift"
        else -> "Creative Friction"
    }

    fun enqueueDelayedMessage(
        queue: List<DelayedRelayMessage>,
        preset: RelayDistancePreset,
        fromAgent: String,
        toAgent: String,
        payload: String,
        nowMs: Long = System.currentTimeMillis()
    ): List<DelayedRelayMessage> {
        val clean = payload.trim()
        if (clean.isEmpty()) return queue
        val msg = DelayedRelayMessage(
            fromAgent = fromAgent,
            toAgent = toAgent,
            payload = clean.take(180),
            sentAtMs = nowMs,
            deliverAtMs = nowMs + preset.lightDelayMs,
            distanceLabel = preset.label
        )
        return (queue + msg).takeLast(12)
    }

    fun perturbPair(
        pairs: List<PairedNodeSync>,
        pairId: String,
        curiosityDelta: Float = 0f,
        gammaDelta: Float = 0f,
        newSeed: String? = null
    ): List<PairedNodeSync> = pairs.map { p ->
        if (p.id != pairId) p else p.copy(
            curiosity = (p.curiosity + curiosityDelta).coerceIn(0.05f, 1.0f),
            lorentzGamma = (p.lorentzGamma + gammaDelta).coerceIn(1.0f, 5.0f),
            seedNote = newSeed?.trim()?.takeIf { it.isNotEmpty() } ?: p.seedNote,
            perturbationCount = p.perturbationCount + 1,
            updatedAtMs = System.currentTimeMillis()
        )
    }

    fun loadPairs(context: Context): List<PairedNodeSync> {
        val f = File(context.filesDir, PAIRS_FILE)
        val loaded = if (f.exists()) runCatching { parsePairsJson(f.readText(Charsets.UTF_8)) }.getOrDefault(emptyList()) else emptyList()
        if (loaded.isNotEmpty()) return loaded
        val defaults = listOf(
            PairedNodeSync(
                id = "pair_mirror_forge",
                labelA = "Mirror Companion",
                labelB = "App Forge Workspace",
                curiosity = 0.62f,
                lorentzGamma = 1.15f,
                seedNote = "self-editing clarity"
            )
        )
        savePairs(context, defaults)
        return defaults
    }

    fun savePairs(context: Context, pairs: List<PairedNodeSync>) {
        runCatching {
            AtomicFileStore.writeTextAtomic(File(context.filesDir, PAIRS_FILE), pairsToJson(pairs), Charsets.UTF_8)
        }
    }

    fun pairsToJson(pairs: List<PairedNodeSync>): String {
        val arr = JSONArray()
        pairs.forEach { p ->
            arr.put(
                JSONObject().apply {
                    put("id", p.id)
                    put("labelA", p.labelA)
                    put("labelB", p.labelB)
                    put("curiosity", p.curiosity.toDouble())
                    put("lorentzGamma", p.lorentzGamma.toDouble())
                    put("seedNote", p.seedNote)
                    put("perturbationCount", p.perturbationCount)
                    put("updatedAtMs", p.updatedAtMs)
                }
            )
        }
        return arr.toString()
    }

    fun parsePairsJson(json: String): List<PairedNodeSync> {
        val arr = JSONArray(json)
        val out = ArrayList<PairedNodeSync>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            out += PairedNodeSync(
                id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                labelA = o.optString("labelA", "Node A"),
                labelB = o.optString("labelB", "Node B"),
                curiosity = o.optDouble("curiosity", 0.55).toFloat().coerceIn(0.05f, 1f),
                lorentzGamma = o.optDouble("lorentzGamma", 1.25).toFloat().coerceIn(1f, 5f),
                seedNote = o.optString("seedNote", "harmonic seed"),
                perturbationCount = o.optInt("perturbationCount", 0),
                updatedAtMs = o.optLong("updatedAtMs", 0L)
            )
        }
        return out
    }

    private fun wrapAngle(a: Float): Float {
        var x = a % TWO_PI
        if (x < 0f) x += TWO_PI
        return x
    }
}
