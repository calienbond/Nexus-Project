package com.example.engine

import android.content.Context
import org.json.JSONObject
import java.io.File

/**
 * Tiny shared snapshot written to `filesDir/vessel_state.json` so the live Android home-screen
 * wallpaper ([com.example.wallpaper.LocalForgeWallpaperService]) mirrors LocalForge's exact
 * real NCM phases, Phase Swarm order R, voice pitch, sensor energy, and thermal profile.
 */
data class VesselWallpaperState(
    val resonance: Float = 0.68f,
    val coherence: Float = 0.72f,
    val swarmOrderR: Float = 0.52f,
    val phaseMain: Float = 0.4f,
    val phaseReasoning: Float = 1.9f,
    val voicePitch: Float = 1.0f,
    val sensorEnergy: Float = 0f,
    val cymaticsEnabled: Boolean = true,
    val thermalLevel: String = ThermalLevel.NORMAL.name,
    val updatedAtMs: Long = System.currentTimeMillis()
)

object VesselStateBridge {
    private const val FILE_NAME = "vessel_state.json"

    fun write(context: Context, state: VesselWallpaperState) {
        runCatching {
            val json = JSONObject().apply {
                put("resonance", state.resonance.toDouble())
                put("coherence", state.coherence.toDouble())
                put("swarmOrderR", state.swarmOrderR.toDouble())
                put("phaseMain", state.phaseMain.toDouble())
                put("phaseReasoning", state.phaseReasoning.toDouble())
                put("voicePitch", state.voicePitch.toDouble())
                put("sensorEnergy", state.sensorEnergy.toDouble())
                put("cymaticsEnabled", state.cymaticsEnabled)
                put("thermalLevel", state.thermalLevel)
                put("updatedAtMs", state.updatedAtMs)
            }.toString()
            File(context.filesDir, FILE_NAME).writeText(json, Charsets.UTF_8)
        }
    }

    fun read(context: Context): VesselWallpaperState = runCatching {
        val f = File(context.filesDir, FILE_NAME)
        if (!f.exists()) return VesselWallpaperState()
        val o = JSONObject(f.readText(Charsets.UTF_8))
        VesselWallpaperState(
            resonance = o.optDouble("resonance", 0.68).toFloat().coerceIn(0.1f, 1f),
            coherence = o.optDouble("coherence", 0.72).toFloat().coerceIn(0.1f, 1f),
            swarmOrderR = o.optDouble("swarmOrderR", 0.52).toFloat().coerceIn(0f, 1f),
            phaseMain = o.optDouble("phaseMain", 0.4).toFloat(),
            phaseReasoning = o.optDouble("phaseReasoning", 1.9).toFloat(),
            voicePitch = o.optDouble("voicePitch", 1.0).toFloat().coerceIn(0.55f, 1.65f),
            sensorEnergy = o.optDouble("sensorEnergy", 0.0).toFloat().coerceIn(0f, 1f),
            cymaticsEnabled = o.optBoolean("cymaticsEnabled", true),
            thermalLevel = o.optString("thermalLevel", ThermalLevel.NORMAL.name),
            updatedAtMs = o.optLong("updatedAtMs", 0L)
        )
    }.getOrDefault(VesselWallpaperState())
}
