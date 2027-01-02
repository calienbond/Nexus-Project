package com.example.engine

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale

data class OverseerDeviceSample(
    val timestampMs: Long = System.currentTimeMillis(),
    val availableRamMb: Int,
    val thermalLevel: String,
    val avgTokPerSec: Float,
    val geneWinRate: Float,
    val meshPeerCount: Int,
    val airGapped: Boolean
)

data class OverseerTuneProfile(
    val profileName: String = "Balanced Free-Substrate",
    val targetMaxTokens: Int = 512,
    val targetTempDelta: Float = 0.0f,
    val densityMode: String = "balanced",
    val fontScale: Float = 1.0f,
    val meshModeHint: String = "offline-first",
    val learnedRamSensitivity: Float = 1.0f,
    val sampleCount: Int = 0,
    val appliedCount: Int = 0,
    val avgObservedRamMb: Int = 1800,
    val avgObservedTokPerSec: Float = 0f,
    val lastLearnedNote: String = "Observing your device locally to adapt RAM, speed, mesh & UI density.",
    val recentSamples: List<OverseerDeviceSample> = emptyList(),
    val rollbackProfile: OverseerTuneRollback? = null,
    val autoSampleEnabled: Boolean = false,
    val autoSampleIntervalSec: Int = 30
)

data class OverseerTuneRollback(
    val profileName: String,
    val targetMaxTokens: Int,
    val targetTempDelta: Float,
    val densityMode: String,
    val fontScale: Float,
    val meshModeHint: String
)

data class OverseerTuneProposal(
    val recommendedName: String,
    val targetMaxTokens: Int,
    val targetTempDelta: Float,
    val densityMode: String,
    val fontScale: Float,
    val meshModeHint: String,
    val rationale: String,
    val differsFromCurrent: Boolean
)

/**
 * Learning, growing Device Auto-Tune Overseer Assistant (`filesDir/overseer_autotune_v1.json`).
 * Observes real local RAM, thermals, token speed, Gene outcomes, and mesh posture — then proposes
 * reversible, opt-in tuning deltas tailored to *this* phone without cloud APIs or silent overwrites.
 */
object DeviceOverseerAutoTuneEngine {

    const val STORE_FILE = "overseer_autotune_v1.json"
    private const val MAX_SAMPLES = 24

    fun storeFile(context: Context): File = File(context.filesDir, STORE_FILE)

    fun load(context: Context): OverseerTuneProfile {
        val raw = AtomicFileStore.readTextValidated(storeFile(context), Charsets.UTF_8) {
            AtomicFileStore.looksLikeCompleteJson(it)
        }.content ?: return OverseerTuneProfile()
        return parseJson(raw)
    }

    fun save(context: Context, profile: OverseerTuneProfile): Boolean = runCatching {
        AtomicFileStore.writeTextAtomic(storeFile(context), toPrettyJson(profile), Charsets.UTF_8)
        true
    }.getOrDefault(false)

    fun observe(
        current: OverseerTuneProfile,
        sample: OverseerDeviceSample
    ): OverseerTuneProfile {
        val nextSamples = (current.recentSamples + sample).takeLast(MAX_SAMPLES)
        val n = current.sampleCount + 1
        val avgRam = ((current.avgObservedRamMb * current.sampleCount) + sample.availableRamMb) / n
        val avgTps = if (sample.avgTokPerSec > 0f) {
            if (current.avgObservedTokPerSec <= 0f) sample.avgTokPerSec
            else (current.avgObservedTokPerSec * 0.75f) + (sample.avgTokPerSec * 0.25f)
        } else {
            current.avgObservedTokPerSec
        }
        // Learn RAM sensitivity monotonically from real pressure events
        val pressureDelta = when {
            sample.availableRamMb in 1..900 -> 0.08f
            sample.availableRamMb >= 2400 -> -0.03f
            else -> 0.0f
        }
        val sensitivity = (current.learnedRamSensitivity + pressureDelta).coerceIn(0.75f, 1.45f)
        val note = "Sample #$n: freeRAM=${sample.availableRamMb}MB · therm=${sample.thermalLevel} · " +
            "geneWin=${(sample.geneWinRate * 100).toInt()}% · sens=${String.format(Locale.US, "%.2f", sensitivity)}"
        return current.copy(
            sampleCount = n,
            avgObservedRamMb = avgRam.coerceAtLeast(0),
            avgObservedTokPerSec = avgTps,
            learnedRamSensitivity = sensitivity,
            recentSamples = nextSamples,
            lastLearnedNote = note
        )
    }

    fun recommend(
        profile: OverseerTuneProfile,
        availableRamMb: Int,
        thermalLevel: String,
        geneWinRate: Float,
        airGapped: Boolean,
        currentDensity: String,
        currentFontScale: Float
    ): OverseerTuneProposal {
        val thermHot = thermalLevel.uppercase(Locale.US) in setOf("MODERATE", "SEVERE", "CRITICAL", "HOT")
        val lowRam = availableRamMb in 1..1050 || profile.learnedRamSensitivity >= 1.25f
        val richRam = availableRamMb >= 2600 && !thermHot

        val proposal = when {
            thermHot || (lowRam && availableRamMb > 0) -> OverseerTuneProposal(
                recommendedName = "Cool Saver (Learned)",
                targetMaxTokens = 320,
                targetTempDelta = -0.08f,
                densityMode = "compact",
                fontScale = 0.95f.coerceAtLeast(currentFontScale.coerceAtMost(1.0f)),
                meshModeHint = if (airGapped) "air-gap" else "low-power-lan",
                rationale = "Low free RAM (${availableRamMb}MB) or warm thermals ($thermalLevel) — trim tokens & tighten UI slightly.",
                differsFromCurrent = false
            )
            richRam && geneWinRate >= 0.70f -> OverseerTuneProposal(
                recommendedName = "Open Horizon (Learned)",
                targetMaxTokens = 768,
                targetTempDelta = 0.04f,
                densityMode = "balanced",
                fontScale = currentFontScale,
                meshModeHint = if (airGapped) "air-gap" else "offline-first+sync-ready",
                rationale = "Healthy headroom (${availableRamMb}MB) & strong Gene win rate (${(geneWinRate * 100).toInt()}%) — expand output budget safely.",
                differsFromCurrent = false
            )
            else -> OverseerTuneProposal(
                recommendedName = "Balanced Free-Substrate",
                targetMaxTokens = 512,
                targetTempDelta = 0.0f,
                densityMode = "balanced",
                fontScale = 1.0f,
                meshModeHint = if (airGapped) "air-gap" else "offline-first",
                rationale = "Steady local posture (${availableRamMb}MB free, $thermalLevel thermals) — keep responsive defaults.",
                differsFromCurrent = false
            )
        }
        val differs = proposal.recommendedName != profile.profileName ||
            proposal.targetMaxTokens != profile.targetMaxTokens ||
            proposal.densityMode != currentDensity ||
            proposal.meshModeHint != profile.meshModeHint
        return proposal.copy(differsFromCurrent = differs)
    }

    fun applyProposal(
        current: OverseerTuneProfile,
        proposal: OverseerTuneProposal
    ): Pair<OverseerTuneProfile, String> {
        val rollback = OverseerTuneRollback(
            profileName = current.profileName,
            targetMaxTokens = current.targetMaxTokens,
            targetTempDelta = current.targetTempDelta,
            densityMode = current.densityMode,
            fontScale = current.fontScale,
            meshModeHint = current.meshModeHint
        )
        val updated = current.copy(
            profileName = proposal.recommendedName,
            targetMaxTokens = proposal.targetMaxTokens,
            targetTempDelta = proposal.targetTempDelta,
            densityMode = proposal.densityMode,
            fontScale = proposal.fontScale,
            meshModeHint = proposal.meshModeHint,
            appliedCount = current.appliedCount + 1,
            lastLearnedNote = "Applied '${proposal.recommendedName}' (maxTok=${proposal.targetMaxTokens}, density=${proposal.densityMode}, rollback ready).",
            rollbackProfile = rollback
        )
        return updated to updated.lastLearnedNote
    }

    fun revertLastApply(current: OverseerTuneProfile): Pair<OverseerTuneProfile, String> {
        val rb = current.rollbackProfile ?: return current to "No Auto-Tune rollback snapshot available."
        val restored = current.copy(
            profileName = rb.profileName,
            targetMaxTokens = rb.targetMaxTokens,
            targetTempDelta = rb.targetTempDelta,
            densityMode = rb.densityMode,
            fontScale = rb.fontScale,
            meshModeHint = rb.meshModeHint,
            lastLearnedNote = "Reverted Auto-Tune to '${rb.profileName}'.",
            rollbackProfile = null
        )
        return restored to restored.lastLearnedNote
    }

    fun toPromptLine(profile: OverseerTuneProfile): String =
        "Overseer Auto-Tune: profile=${profile.profileName}, maxTok=${profile.targetMaxTokens}, " +
            "tempΔ=${String.format(Locale.US, "%+.2f", profile.targetTempDelta)}, " +
            "samples=${profile.sampleCount}, avgRAM=${profile.avgObservedRamMb}MB, net=${profile.meshModeHint}."

    fun toPrettyJson(p: OverseerTuneProfile): String = JSONObject().apply {
        put("schema", "nexus.overseer_autotune.v1")
        put("profileName", p.profileName)
        put("targetMaxTokens", p.targetMaxTokens)
        put("targetTempDelta", p.targetTempDelta.toDouble())
        put("densityMode", p.densityMode)
        put("fontScale", p.fontScale.toDouble())
        put("meshModeHint", p.meshModeHint)
        put("learnedRamSensitivity", p.learnedRamSensitivity.toDouble())
        put("sampleCount", p.sampleCount)
        put("appliedCount", p.appliedCount)
        put("avgObservedRamMb", p.avgObservedRamMb)
        put("avgObservedTokPerSec", p.avgObservedTokPerSec.toDouble())
        put("lastLearnedNote", p.lastLearnedNote)
        put("autoSampleEnabled", p.autoSampleEnabled)
        put("autoSampleIntervalSec", p.autoSampleIntervalSec)
        put("recentSamples", JSONArray().apply {
            p.recentSamples.takeLast(MAX_SAMPLES).forEach { s ->
                put(JSONObject().apply {
                    put("ts", s.timestampMs)
                    put("ram", s.availableRamMb)
                    put("therm", s.thermalLevel)
                    put("tps", s.avgTokPerSec.toDouble())
                    put("win", s.geneWinRate.toDouble())
                    put("peers", s.meshPeerCount)
                    put("air", s.airGapped)
                })
            }
        })
        p.rollbackProfile?.let { rb ->
            put("rollback", JSONObject().apply {
                put("profileName", rb.profileName)
                put("targetMaxTokens", rb.targetMaxTokens)
                put("targetTempDelta", rb.targetTempDelta.toDouble())
                put("densityMode", rb.densityMode)
                put("fontScale", rb.fontScale.toDouble())
                put("meshModeHint", rb.meshModeHint)
            })
        }
    }.toString(2)

    fun parseJson(raw: String): OverseerTuneProfile = runCatching {
        val o = JSONObject(raw)
        val samples = o.optJSONArray("recentSamples")?.let { arr ->
            buildList {
                for (i in 0 until arr.length()) {
                    val s = arr.optJSONObject(i) ?: continue
                    add(
                        OverseerDeviceSample(
                            timestampMs = s.optLong("ts", 0L),
                            availableRamMb = s.optInt("ram", 1800),
                            thermalLevel = s.optString("therm", "NORMAL"),
                            avgTokPerSec = s.optDouble("tps", 0.0).toFloat(),
                            geneWinRate = s.optDouble("win", 0.67).toFloat(),
                            meshPeerCount = s.optInt("peers", 0),
                            airGapped = s.optBoolean("air", false)
                        )
                    )
                }
            }
        }.orEmpty()
        val rb = o.optJSONObject("rollback")?.let { r ->
            OverseerTuneRollback(
                profileName = r.optString("profileName", "Balanced Free-Substrate"),
                targetMaxTokens = r.optInt("targetMaxTokens", 512),
                targetTempDelta = r.optDouble("targetTempDelta", 0.0).toFloat(),
                densityMode = r.optString("densityMode", "balanced"),
                fontScale = r.optDouble("fontScale", 1.0).toFloat(),
                meshModeHint = r.optString("meshModeHint", "offline-first")
            )
        }
        OverseerTuneProfile(
            profileName = o.optString("profileName", "Balanced Free-Substrate"),
            targetMaxTokens = o.optInt("targetMaxTokens", 512).coerceIn(192, 1024),
            targetTempDelta = o.optDouble("targetTempDelta", 0.0).toFloat().coerceIn(-0.20f, 0.20f),
            densityMode = o.optString("densityMode", "balanced"),
            fontScale = o.optDouble("fontScale", 1.0).toFloat().coerceIn(0.85f, 1.25f),
            meshModeHint = o.optString("meshModeHint", "offline-first"),
            learnedRamSensitivity = o.optDouble("learnedRamSensitivity", 1.0).toFloat().coerceIn(0.75f, 1.45f),
            sampleCount = o.optInt("sampleCount", 0).coerceAtLeast(0),
            appliedCount = o.optInt("appliedCount", 0).coerceAtLeast(0),
            avgObservedRamMb = o.optInt("avgObservedRamMb", 1800).coerceAtLeast(0),
            avgObservedTokPerSec = o.optDouble("avgObservedTokPerSec", 0.0).toFloat().coerceAtLeast(0f),
            lastLearnedNote = o.optString("lastLearnedNote", "Observing your device locally."),
            recentSamples = samples,
            rollbackProfile = rb,
            autoSampleEnabled = o.optBoolean("autoSampleEnabled", false),
            autoSampleIntervalSec = o.optInt("autoSampleIntervalSec", 30).coerceIn(10, 300)
        )
    }.getOrDefault(OverseerTuneProfile())
}
