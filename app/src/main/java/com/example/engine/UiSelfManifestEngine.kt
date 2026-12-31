package com.example.engine

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Easily accessible, persistent description of how the Nexus app currently looks and feels.
 * Changes made via the Command Terminal (`ui set ...`) or permitted GGUF `[NEXUS_UI_UPDATE: ...]`
 * actions save atomically to `filesDir/ui_manifest.json` and update Compose theming LIVE.
 */
data class UiManifest(
    val themeMode: String = "dark",
    val accentPreset: String = "default",
    val cornerRadiusDp: Int = 14,
    val fontScale: Float = 1.0f,
    val densityMode: String = "balanced",
    val statusBanner: String = "",
    val updatedAtMs: Long = 0L,
    val updatedBy: String = "default",
    val screenInventory: List<String> = DEFAULT_SCREEN_INVENTORY
) {
    companion object {
        const val FILE_NAME = "ui_manifest.json"
        val VALID_THEMES = listOf("dark", "light")
        val VALID_ACCENTS = listOf("default", "emerald", "amber", "violet", "cyan", "rose")
        val VALID_DENSITIES = listOf("compact", "balanced", "spacious")
        val DEFAULT_SCREEN_INVENTORY = listOf(
            "TopBar: app title + engine pill + Command Terminal (>_) + Command Deck + Export + Mirror + Theme",
            "BottomNav/Rail: Router Chat | App Forge | Engrams | GGUF Vault + Comms pill",
            "Router Chat: Ctx/∞/BB∞ quick strip, voice strip, message stream, routing chips, 2-row composer",
            "Mirror Mode: calm 2-way voice/photo/video companion + Overseer link",
            "App Forge: local workspace files, static HTML preview, project export, AI Coder",
            "Engrams: memory timeline, NCM manifold, Harmony Frequency Synth",
            "GGUF Vault: local .gguf import, catalog download, RAM pin/unpin",
            "Command Deck (8 tabs): Hub (+ Horizon Nexi, Calien Sync, ∅ State, Possibility Forks) | Ring Mesh | Comms | Globe (offline-first map) | Resonance | Photo Lab | Math | Voice",
            "Command Terminal (>_): app-private/Forge/SAF-granted file access, app & network commands, live ui_manifest.json editor"
        )
    }
}

object UiSelfManifestEngine {

    fun manifestFile(context: Context): File = File(context.filesDir, UiManifest.FILE_NAME)

    fun load(context: Context): UiManifest {
        val file = manifestFile(context)
        val raw = AtomicFileStore.readTextValidated(file, Charsets.UTF_8) {
            AtomicFileStore.looksLikeCompleteJson(it)
        }.content ?: return UiManifest()
        return parseJson(raw) ?: UiManifest()
    }

    fun save(context: Context, manifest: UiManifest): Boolean {
        val ok = runCatching {
            AtomicFileStore.writeTextAtomic(
                manifestFile(context),
                toPrettyJson(manifest),
                Charsets.UTF_8
            )
            true
        }.getOrDefault(false)
        return ok
    }

    fun applyPatch(
        current: UiManifest,
        rawKey: String,
        rawValue: String,
        actor: String = "terminal"
    ): Pair<UiManifest, String> {
        val key = rawKey.trim().lowercase()
        val value = rawValue.trim()
        val now = System.currentTimeMillis()
        return when (key) {
            "theme", "thememode", "mode" -> {
                val lower = value.lowercase()
                if (lower !in UiManifest.VALID_THEMES) {
                    current to "Invalid theme '$value'. Use: ${UiManifest.VALID_THEMES.joinToString(", ")}."
                } else {
                    current.copy(themeMode = lower, updatedAtMs = now, updatedBy = actor) to "themeMode → $lower"
                }
            }
            "accent", "accentpreset", "color" -> {
                val lower = value.lowercase()
                if (lower !in UiManifest.VALID_ACCENTS) {
                    current to "Invalid accent '$value'. Use: ${UiManifest.VALID_ACCENTS.joinToString(", ")}."
                } else {
                    current.copy(accentPreset = lower, updatedAtMs = now, updatedBy = actor) to "accentPreset → $lower"
                }
            }
            "corners", "cornerradius", "cornerradiusdp", "radius" -> {
                val parsed = value.toIntOrNull()
                    ?: return current to "Invalid corner radius '$value' (use integer 8..28)."
                val clamped = parsed.coerceIn(8, 28)
                current.copy(cornerRadiusDp = clamped, updatedAtMs = now, updatedBy = actor) to "cornerRadiusDp → ${clamped}dp"
            }
            "fontscale", "font", "scale" -> {
                val parsed = value.toFloatOrNull()
                    ?: return current to "Invalid fontScale '$value' (use 0.85..1.25)."
                val clamped = parsed.coerceIn(0.85f, 1.25f)
                current.copy(fontScale = clamped, updatedAtMs = now, updatedBy = actor) to "fontScale → ${"%.2f".format(clamped)}"
            }
            "density", "densitymode" -> {
                val lower = value.lowercase()
                if (lower !in UiManifest.VALID_DENSITIES) {
                    current to "Invalid density '$value'. Use: ${UiManifest.VALID_DENSITIES.joinToString(", ")}."
                } else {
                    current.copy(densityMode = lower, updatedAtMs = now, updatedBy = actor) to "densityMode → $lower"
                }
            }
            "banner", "statusbanner" -> {
                val safe = if (value.equals("none", ignoreCase = true) || value.equals("clear", ignoreCase = true)) {
                    ""
                } else {
                    value.take(90)
                }
                current.copy(statusBanner = safe, updatedAtMs = now, updatedBy = actor) to
                    if (safe.isBlank()) "statusBanner cleared" else "statusBanner → \"$safe\""
            }
            else -> current to "Unknown UI key '$rawKey'. Keys: theme, accent, corners, fontScale, density, banner."
        }
    }

    fun applyPatchMap(
        current: UiManifest,
        patches: Map<String, String>,
        actor: String = "agent"
    ): Pair<UiManifest, List<String>> {
        var next = current
        val notes = mutableListOf<String>()
        for ((k, v) in patches) {
            val (updated, note) = applyPatch(next, k, v, actor)
            next = updated
            notes += note
        }
        return next to notes
    }

    fun toPrettyJson(m: UiManifest): String = JSONObject().apply {
        put("schema", "nexus.ui_manifest.v1")
        put("themeMode", m.themeMode)
        put("accentPreset", m.accentPreset)
        put("cornerRadiusDp", m.cornerRadiusDp)
        put("fontScale", m.fontScale.toDouble())
        put("densityMode", m.densityMode)
        put("statusBanner", m.statusBanner)
        put("updatedAtMs", m.updatedAtMs)
        put("updatedBy", m.updatedBy)
        put("screenInventory", JSONArray(m.screenInventory))
    }.toString(2)

    fun parseJson(raw: String): UiManifest? = runCatching {
        val o = JSONObject(raw)
        val invArr = o.optJSONArray("screenInventory")
        val inventory = if (invArr != null && invArr.length() > 0) {
            buildList {
                for (i in 0 until invArr.length()) {
                    val s = invArr.optString(i).trim()
                    if (s.isNotEmpty()) add(s)
                }
            }
        } else {
            UiManifest.DEFAULT_SCREEN_INVENTORY
        }
        UiManifest(
            themeMode = o.optString("themeMode", "dark").takeIf { it in UiManifest.VALID_THEMES } ?: "dark",
            accentPreset = o.optString("accentPreset", "default").takeIf { it in UiManifest.VALID_ACCENTS } ?: "default",
            cornerRadiusDp = o.optInt("cornerRadiusDp", 14).coerceIn(8, 28),
            fontScale = o.optDouble("fontScale", 1.0).toFloat().coerceIn(0.85f, 1.25f),
            densityMode = o.optString("densityMode", "balanced").takeIf { it in UiManifest.VALID_DENSITIES } ?: "balanced",
            statusBanner = o.optString("statusBanner", "").take(90),
            updatedAtMs = o.optLong("updatedAtMs", 0L),
            updatedBy = o.optString("updatedBy", "default"),
            screenInventory = inventory
        )
    }.getOrNull()

    fun toPromptSummary(m: UiManifest): String =
        "Live UI (filesDir/${UiManifest.FILE_NAME}): theme=${m.themeMode}, accent=${m.accentPreset}, " +
            "corners=${m.cornerRadiusDp}dp, fontScale=${"%.2f".format(m.fontScale)}, density=${m.densityMode}" +
            (if (m.statusBanner.isNotBlank()) ", banner=\"${m.statusBanner}\"" else "") +
            ". Surfaces: Router Chat, Mirror Mode, Forge, Engrams, Vault, Command Deck (8 tabs incl. Horizon Nexi & offline-first Globe), Command Terminal (>_) ."
}
