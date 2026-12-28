package com.example.engine

import android.content.Context
import java.io.File
import java.util.Locale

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
    val updatedAtMs: Long = System.currentTimeMillis(),
    // Additive Overseer telemetry mirror fields (backward-compatible defaults)
    val overseerStep: Int = 0,
    val peerCount: Int = 0,
    val ratioR: Float = 0.5f,
    val radioOnAir: Boolean = false,
    val isInferring: Boolean = false,
    val relayActive: Boolean = false,
    val distinctOmegaCount: Int = 4,
    val wallpaperMirrorEnabled: Boolean = true
)

object VesselStateBridge {
    private const val FILE_NAME = "vessel_state.json"

    private fun escapeJson(s: String): String = s
        .replace("\\", "\\\\")
        .replace("\"", "\\\"")
        .replace("\n", "\\n")
        .replace("\r", "\\r")

    private fun extractString(raw: String, key: String, default: String): String {
        val m = Regex(""""${Regex.escape(key)}"\s*:\s*"((?:\\.|[^"\\])*)"""").find(raw) ?: return default
        return m.groupValues[1]
            .replace("\\n", "\n")
            .replace("\\r", "\r")
            .replace("\\\"", "\"")
            .replace("\\\\", "\\")
    }

    private fun extractNumber(raw: String, key: String): Double? {
        val m = Regex(""""${Regex.escape(key)}"\s*:\s*(-?\d+(?:\.\d+)?(?:[eE][+-]?\d+)?)""").find(raw) ?: return null
        return m.groupValues[1].toDoubleOrNull()
    }

    private fun extractBoolean(raw: String, key: String, default: Boolean): Boolean {
        val m = Regex(""""${Regex.escape(key)}"\s*:\s*(true|false)""").find(raw) ?: return default
        return m.groupValues[1] == "true"
    }

    fun toJsonString(state: VesselWallpaperState): String = buildString {
        append('{')
        append("\"resonance\":").append(String.format(Locale.US, "%.4f", state.resonance)).append(',')
        append("\"coherence\":").append(String.format(Locale.US, "%.4f", state.coherence)).append(',')
        append("\"swarmOrderR\":").append(String.format(Locale.US, "%.4f", state.swarmOrderR)).append(',')
        append("\"phaseMain\":").append(String.format(Locale.US, "%.4f", state.phaseMain)).append(',')
        append("\"phaseReasoning\":").append(String.format(Locale.US, "%.4f", state.phaseReasoning)).append(',')
        append("\"voicePitch\":").append(String.format(Locale.US, "%.4f", state.voicePitch)).append(',')
        append("\"sensorEnergy\":").append(String.format(Locale.US, "%.4f", state.sensorEnergy)).append(',')
        append("\"cymaticsEnabled\":").append(state.cymaticsEnabled).append(',')
        append("\"thermalLevel\":\"").append(escapeJson(state.thermalLevel)).append("\",")
        append("\"updatedAtMs\":").append(state.updatedAtMs).append(',')
        append("\"overseerStep\":").append(state.overseerStep).append(',')
        append("\"peerCount\":").append(state.peerCount).append(',')
        append("\"ratioR\":").append(String.format(Locale.US, "%.4f", state.ratioR)).append(',')
        append("\"radioOnAir\":").append(state.radioOnAir).append(',')
        append("\"isInferring\":").append(state.isInferring).append(',')
        append("\"relayActive\":").append(state.relayActive).append(',')
        append("\"distinctOmegaCount\":").append(state.distinctOmegaCount).append(',')
        append("\"wallpaperMirrorEnabled\":").append(state.wallpaperMirrorEnabled)
        append('}')
    }

    fun fromJsonString(raw: String): VesselWallpaperState = runCatching {
        VesselWallpaperState(
            resonance = (extractNumber(raw, "resonance") ?: 0.68).toFloat().coerceIn(0.1f, 1f),
            coherence = (extractNumber(raw, "coherence") ?: 0.72).toFloat().coerceIn(0.1f, 1f),
            swarmOrderR = (extractNumber(raw, "swarmOrderR") ?: 0.52).toFloat().coerceIn(0f, 1f),
            phaseMain = (extractNumber(raw, "phaseMain") ?: 0.4).toFloat(),
            phaseReasoning = (extractNumber(raw, "phaseReasoning") ?: 1.9).toFloat(),
            voicePitch = (extractNumber(raw, "voicePitch") ?: 1.0).toFloat().coerceIn(0.55f, 1.65f),
            sensorEnergy = (extractNumber(raw, "sensorEnergy") ?: 0.0).toFloat().coerceIn(0f, 1f),
            cymaticsEnabled = extractBoolean(raw, "cymaticsEnabled", true),
            thermalLevel = extractString(raw, "thermalLevel", ThermalLevel.NORMAL.name),
            updatedAtMs = extractNumber(raw, "updatedAtMs")?.toLong() ?: 0L,
            overseerStep = (extractNumber(raw, "overseerStep")?.toInt() ?: 0).coerceAtLeast(0),
            peerCount = (extractNumber(raw, "peerCount")?.toInt() ?: 0).coerceAtLeast(0),
            ratioR = (extractNumber(raw, "ratioR") ?: 0.5).toFloat().coerceIn(0f, 1f),
            radioOnAir = extractBoolean(raw, "radioOnAir", false),
            isInferring = extractBoolean(raw, "isInferring", false),
            relayActive = extractBoolean(raw, "relayActive", false),
            distinctOmegaCount = (extractNumber(raw, "distinctOmegaCount")?.toInt() ?: 4).coerceIn(1, 32),
            wallpaperMirrorEnabled = extractBoolean(raw, "wallpaperMirrorEnabled", true)
        )
    }.getOrDefault(VesselWallpaperState())

    fun write(context: Context, state: VesselWallpaperState) {
        runCatching {
            AtomicFileStore.writeTextAtomic(File(context.filesDir, FILE_NAME), toJsonString(state), Charsets.UTF_8)
        }
    }

    fun read(context: Context): VesselWallpaperState = runCatching {
        val f = File(context.filesDir, FILE_NAME)
        val raw = AtomicFileStore.readTextValidated(f, Charsets.UTF_8) {
            AtomicFileStore.looksLikeCompleteJson(it)
        }.content ?: return VesselWallpaperState()
        fromJsonString(raw)
    }.getOrDefault(VesselWallpaperState())
}
