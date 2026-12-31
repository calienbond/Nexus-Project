package com.example.engine

import android.content.Context
import com.example.data.model.EngramEntity
import com.example.data.model.ModelRole
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * Granular, revocable capabilities granted to each local GGUF role slot
 * (Main, Coder, Reasoning, Custom/Thinker). All default to TRUE per user
 * configuration and can be toggled/revoked at any time in Comms → AI Partners.
 */
enum class AgentCapability(val label: String) {
    READ_FULL_CONTEXT("Read full context"),
    PIN_ENGRAMS("Pin / unpin memory"),
    EDIT_ENGRAMS("Edit memory"),
    ADD_ENGRAMS("Add memory"),
    PRUNE_ENGRAMS("Prune unpinned memory"),
    UPDATE_TUNING("Update equations"),
    STAGE_SELF_UPDATE("Stage self-updates"),
    NETWORK_DIAGNOSTICS("Read network state"),
    CODE_WORKSPACE("Code Forge workspace"),
    NAVIGATE_APP("Navigate tabs & deck"),
    OPEN_INTERNET_BRIDGE("Request open-internet links"),
    PERSIST_STATE("Persist notes & ∅ lineage"),
    UPDATE_LIVE_UI("Update live UI manifest"),
    EVOLVE_GENES("Record Gene trial outcomes")
}

data class RolePermissionProfile(
    val roleKey: String,
    val granted: Set<AgentCapability> = AgentCapability.entries.toSet()
) {
    fun has(cap: AgentCapability): Boolean = cap in granted
}

sealed class ParsedAgentAction {
    data class PinEngram(val titleQuery: String, val pin: Boolean) : ParsedAgentAction()
    data class PruneEngram(val titleQuery: String) : ParsedAgentAction()
    data class EditEngram(val titleQuery: String, val newSummary: String) : ParsedAgentAction()
    data class AddEngram(val title: String, val summary: String, val domain: String = "REASONING_INSIGHT") : ParsedAgentAction()
    data class UpdateEquations(val tempExpr: String?, val maxTokensExpr: String?, val repeatExpr: String?) : ParsedAgentAction()
    data class StageUpdateNote(val note: String) : ParsedAgentAction()
    data class WriteCodeFile(val relativePath: String, val code: String) : ParsedAgentAction()
    data class NavigateApp(val target: String) : ParsedAgentAction()
    data class OpenInternetUrl(val url: String, val purpose: String = "") : ParsedAgentAction()
    data class PersistState(val title: String, val note: String) : ParsedAgentAction()
    data class UpdateLiveUi(val patches: Map<String, String>) : ParsedAgentAction()
    data class RecordGeneTrial(val geneId: String, val outcome: GeneOutcome, val note: String = "") : ParsedAgentAction()
}

data class AgentActionRecord(
    val id: String = UUID.randomUUID().toString().take(8),
    val roleKey: String,
    val modelName: String,
    val actionLabel: String,
    val detail: String,
    val applied: Boolean,
    val undoKind: String = "", // "ENGRAM_UPSERT", "ENGRAM_RESTORE", "EQUATION_RESTORE"
    val undoSnapshotJson: String = "",
    val timestampMs: Long = System.currentTimeMillis()
)

data class AgentEcosystemState(
    val permissionsByRole: Map<String, RolePermissionProfile> = defaultAllGrantedPermissions(),
    val actionLog: List<AgentActionRecord> = emptyList(),
    val lastActionNote: String = "All GGUF slots (Main, Coder, Reasoning, Custom) have full reversible permissions."
) {
    fun profileFor(roleKey: String): RolePermissionProfile =
        permissionsByRole[roleKey.uppercase()] ?: RolePermissionProfile(roleKey.uppercase())

    companion object {
        fun defaultAllGrantedPermissions(): Map<String, RolePermissionProfile> =
            ModelRole.entries.associate { r ->
                r.key to RolePermissionProfile(roleKey = r.key, granted = AgentCapability.entries.toSet())
            }
    }
}

/**
 * Pure-Kotlin parser, permission gate, and revert-snapshot helper for structured
 * agent actions emitted by local GGUF partners inside Router Chat.
 * Never executes arbitrary shell, DEX, or native code.
 */
object AgentActionBridge {
    private const val PERM_FILE = "agent_permissions.json"
    private const val LOG_FILE = "agent_action_log.json"
    private const val MAX_LOG = 40

    private val tagRegex = Regex("""\[(NEXUS_[A-Z_]+):\s*([^\]]{1,1200})\]""")
    private val blockedExtensions = setOf(".dex", ".jar", ".so", ".apk", ".aab", ".sh", ".bin", ".exe")

    /**
     * Validates a relative Forge workspace path. Rejects traversal, absolute paths,
     * control chars, and executable binary extensions (no DCL / native code injection).
     */
    fun sanitizeWorkspacePath(raw: String): String? {
        val clean = raw.trim().replace('\\', '/').removePrefix("./")
        if (clean.isBlank() || clean.length > 120) return null
        if (clean.startsWith("/") || clean.contains("..") || clean.contains('\u0000')) return null
        if (clean.any { it.code < 32 }) return null
        val lower = clean.lowercase()
        if (blockedExtensions.any { lower.endsWith(it) }) return null
        return clean
    }

    /**
     * Validates an explicit open-internet link request. Allows only `http://` or `https://`
     * with a non-blank host; blocks `file://`, `javascript:`, `content://`, and `intent://`.
     */
    fun validateInternetUrl(raw: String): String? {
        val clean = raw.trim()
        if (clean.length !in 10..320 || clean.any { it.isWhitespace() || it.code < 32 }) return null
        val lower = clean.lowercase()
        if (!lower.startsWith("https://") && !lower.startsWith("http://")) return null
        val afterScheme = clean.substringAfter("://")
        val host = afterScheme.substringBefore('/').substringBefore('?').substringBefore('#')
        if (host.isBlank() || !host.contains('.') && host != "localhost" && !host.startsWith("127.")) return null
        return clean
    }

    fun parseActions(assistantText: String): List<ParsedAgentAction> {
        val out = mutableListOf<ParsedAgentAction>()
        for (m in tagRegex.findAll(assistantText)) {
            val cmd = m.groupValues[1].uppercase()
            val body = m.groupValues[2].trim()
            if (body.isBlank()) continue
            when (cmd) {
                "NEXUS_PIN" -> out += ParsedAgentAction.PinEngram(body, pin = true)
                "NEXUS_UNPIN" -> out += ParsedAgentAction.PinEngram(body, pin = false)
                "NEXUS_PRUNE" -> out += ParsedAgentAction.PruneEngram(body)
                "NEXUS_EDIT_ENGRAM" -> {
                    val idx = body.indexOf('|')
                    if (idx > 0) {
                        val title = body.substring(0, idx).trim()
                        val summary = body.substring(idx + 1).trim()
                        if (title.isNotBlank() && summary.isNotBlank()) {
                            out += ParsedAgentAction.EditEngram(title, summary)
                        }
                    }
                }
                "NEXUS_ADD_ENGRAM" -> {
                    val parts = body.split('|').map { it.trim() }
                    if (parts.size >= 2 && parts[0].isNotBlank() && parts[1].isNotBlank()) {
                        out += ParsedAgentAction.AddEngram(
                            title = parts[0].take(64),
                            summary = parts[1].take(300),
                            domain = parts.getOrNull(2)?.uppercase()?.takeIf { it.isNotBlank() } ?: "REASONING_INSIGHT"
                        )
                    }
                }
                "NEXUS_UPDATE_EQUATION" -> {
                    val kv = body.split('|').mapNotNull { seg ->
                        val eq = seg.indexOf('=')
                        if (eq > 0) seg.substring(0, eq).trim().lowercase() to seg.substring(eq + 1).trim()
                        else null
                    }.toMap()
                    val temp = kv["temp"] ?: kv["temperature"]
                    val maxTok = kv["maxtokens"] ?: kv["max_tokens"]
                    val rep = kv["repeat"] ?: kv["repeatpenalty"]
                    if (temp != null || maxTok != null || rep != null) {
                        out += ParsedAgentAction.UpdateEquations(temp, maxTok, rep)
                    }
                }
                "NEXUS_STAGE_NOTE" -> out += ParsedAgentAction.StageUpdateNote(body.take(180))
                "NEXUS_WRITE_CODE" -> {
                    val idx = body.indexOf('|')
                    if (idx > 0) {
                        val safePath = sanitizeWorkspacePath(body.substring(0, idx))
                        val code = body.substring(idx + 1).trim()
                        if (safePath != null && code.isNotBlank()) {
                            out += ParsedAgentAction.WriteCodeFile(safePath, code.take(1000))
                        }
                    }
                }
                "NEXUS_NAVIGATE" -> {
                    val target = body.lowercase().trim().take(24)
                    if (target.isNotBlank()) out += ParsedAgentAction.NavigateApp(target)
                }
                "NEXUS_OPEN_URL" -> {
                    val parts = body.split('|', limit = 2).map { it.trim() }
                    val safeUrl = validateInternetUrl(parts[0])
                    if (safeUrl != null) {
                        out += ParsedAgentAction.OpenInternetUrl(
                            url = safeUrl,
                            purpose = parts.getOrNull(1).orEmpty().take(120)
                        )
                    }
                }
                "NEXUS_PERSIST" -> {
                    val parts = body.split('|', limit = 2).map { it.trim() }
                    if (parts.size >= 2 && parts[0].isNotBlank() && parts[1].isNotBlank()) {
                        out += ParsedAgentAction.PersistState(
                            title = parts[0].take(64),
                            note = parts[1].take(320)
                        )
                    }
                }
                "NEXUS_UI_UPDATE" -> {
                    val kv = body.split('|').mapNotNull { seg ->
                        val eq = seg.indexOf('=')
                        if (eq > 0) seg.substring(0, eq).trim() to seg.substring(eq + 1).trim()
                        else null
                    }.toMap()
                    if (kv.isNotEmpty()) {
                        out += ParsedAgentAction.UpdateLiveUi(kv)
                    }
                }
                "NEXUS_GENE_TRIAL" -> {
                    val parts = body.split('|').map { it.trim() }
                    val gid = parts.getOrNull(0).orEmpty().uppercase()
                    val outcome = when (parts.getOrNull(1).orEmpty().uppercase()) {
                        "WIN", "PASS", "OK" -> GeneOutcome.WIN
                        "FAIL", "ERR" -> GeneOutcome.FAIL
                        "REVERT", "UNDO" -> GeneOutcome.REVERT
                        else -> null
                    }
                    if (gid.isNotBlank() && outcome != null) {
                        out += ParsedAgentAction.RecordGeneTrial(
                            geneId = gid.take(24),
                            outcome = outcome,
                            note = parts.getOrNull(2).orEmpty().take(120)
                        )
                    }
                }
            }
        }
        return out
    }

    /** Formats granted capabilities and structured action syntax injected into GGUF prompts. */
    fun buildCapabilityDirective(
        role: ModelRole,
        profile: RolePermissionProfile,
        airGapped: Boolean = false
    ): String {
        val grantedLabels = profile.granted.joinToString(", ") { it.name }
        val netPosture = if (airGapped) {
            "AIR-GAP ON (open-internet requests blocked locally)"
        } else {
            "OFFLINE-FIRST (explicit user-reviewed http/https link requests allowed)"
        }
        val lines = mutableListOf(
            "ROLE PERMISSIONS (${role.label} slot): [$grantedLabels]. Net: $netPosture.",
            "All edits are audited and reversible by the human partner. Never overwrite baseline silently. No arbitrary OS shell, .dex/.so DCL, or silent background network exfiltration."
        )
        val cmds = mutableListOf<String>()
        if (profile.has(AgentCapability.PIN_ENGRAMS)) {
            cmds += "[NEXUS_PIN: title] / [NEXUS_UNPIN: title]"
        }
        if (profile.has(AgentCapability.EDIT_ENGRAMS)) {
            cmds += "[NEXUS_EDIT_ENGRAM: title | updated summary]"
        }
        if (profile.has(AgentCapability.ADD_ENGRAMS)) {
            cmds += "[NEXUS_ADD_ENGRAM: title | concise summary]"
        }
        if (profile.has(AgentCapability.PRUNE_ENGRAMS)) {
            cmds += "[NEXUS_PRUNE: unpinned engram title]"
        }
        if (profile.has(AgentCapability.UPDATE_TUNING)) {
            cmds += "[NEXUS_UPDATE_EQUATION: temp=0.65 | maxTokens=512 | repeat=1.1]"
        }
        if (profile.has(AgentCapability.STAGE_SELF_UPDATE)) {
            cmds += "[NEXUS_STAGE_NOTE: update proposal summary]"
        }
        if (profile.has(AgentCapability.CODE_WORKSPACE)) {
            cmds += "[NEXUS_WRITE_CODE: rel/path.html | code]"
        }
        if (profile.has(AgentCapability.NAVIGATE_APP)) {
            cmds += "[NEXUS_NAVIGATE: router|forge|engrams|vault|hub|comms|globe|resonance|photo|math|voice|ring]"
        }
        if (profile.has(AgentCapability.OPEN_INTERNET_BRIDGE)) {
            cmds += "[NEXUS_OPEN_URL: https://example.org | purpose]"
        }
        if (profile.has(AgentCapability.PERSIST_STATE)) {
            cmds += "[NEXUS_PERSIST: title | state note]"
        }
        if (profile.has(AgentCapability.UPDATE_LIVE_UI)) {
            cmds += "[NEXUS_UI_UPDATE: accent=emerald | corners=18 | fontScale=1.05]"
        }
        if (profile.has(AgentCapability.EVOLVE_GENES)) {
            cmds += "[NEXUS_GENE_TRIAL: G_ID | WIN|FAIL|REVERT]"
        }
        if (cmds.isNotEmpty()) {
            lines += "Permitted action tags: " + cmds.joinToString(" ; ")
        }
        return lines.joinToString("\n")
    }

    fun isPermitted(action: ParsedAgentAction, profile: RolePermissionProfile): Boolean = when (action) {
        is ParsedAgentAction.PinEngram -> profile.has(AgentCapability.PIN_ENGRAMS)
        is ParsedAgentAction.PruneEngram -> profile.has(AgentCapability.PRUNE_ENGRAMS)
        is ParsedAgentAction.EditEngram -> profile.has(AgentCapability.EDIT_ENGRAMS)
        is ParsedAgentAction.AddEngram -> profile.has(AgentCapability.ADD_ENGRAMS)
        is ParsedAgentAction.UpdateEquations -> profile.has(AgentCapability.UPDATE_TUNING)
        is ParsedAgentAction.StageUpdateNote -> profile.has(AgentCapability.STAGE_SELF_UPDATE)
        is ParsedAgentAction.WriteCodeFile -> profile.has(AgentCapability.CODE_WORKSPACE)
        is ParsedAgentAction.NavigateApp -> profile.has(AgentCapability.NAVIGATE_APP)
        is ParsedAgentAction.OpenInternetUrl -> profile.has(AgentCapability.OPEN_INTERNET_BRIDGE)
        is ParsedAgentAction.PersistState -> profile.has(AgentCapability.PERSIST_STATE)
        is ParsedAgentAction.UpdateLiveUi -> profile.has(AgentCapability.UPDATE_LIVE_UI)
        is ParsedAgentAction.RecordGeneTrial -> profile.has(AgentCapability.EVOLVE_GENES)
    }

    fun findMatchingEngram(query: String, engrams: List<EngramEntity>): EngramEntity? {
        val q = query.trim().lowercase()
        if (q.isBlank()) return null
        return engrams.firstOrNull { it.title.equals(q, ignoreCase = true) }
            ?: engrams.firstOrNull { it.title.lowercase().contains(q) }
    }

    fun encodeEngramSnapshot(e: EngramEntity): String = JSONObject().apply {
        put("id", e.id)
        put("title", e.title)
        put("summary", e.summary)
        put("domain", e.domain)
        put("keywords", e.keywords)
        put("salience", e.salience.toDouble())
        put("evolutionCount", e.evolutionCount)
        put("sourceRole", e.sourceRole)
        put("stateHistory", e.stateHistory)
        put("isPinned", e.isPinned)
        put("createdAt", e.createdAt)
        put("lastActivatedAt", e.lastActivatedAt)
        put("updatedAt", e.updatedAt)
    }.toString()

    fun decodeEngramSnapshot(json: String): EngramEntity? = runCatching {
        val o = JSONObject(json)
        EngramEntity(
            id = o.getString("id"),
            title = o.getString("title"),
            summary = o.getString("summary"),
            domain = o.optString("domain", "REASONING_INSIGHT"),
            keywords = o.optString("keywords", ""),
            salience = o.optDouble("salience", 0.65).toFloat(),
            evolutionCount = o.optInt("evolutionCount", 1),
            sourceRole = o.optString("sourceRole", ModelRole.MAIN.key),
            stateHistory = o.optString("stateHistory", ""),
            isPinned = o.optBoolean("isPinned", false),
            createdAt = o.optLong("createdAt", System.currentTimeMillis()),
            lastActivatedAt = o.optLong("lastActivatedAt", System.currentTimeMillis()),
            updatedAt = o.optLong("updatedAt", System.currentTimeMillis())
        )
    }.getOrNull()

    fun encodeEquationSnapshot(eq: CustomTuningEquations): String = JSONObject().apply {
        put("enabled", eq.enabled)
        put("temp", eq.temperatureExpr)
        put("rep", eq.repeatPenaltyExpr)
        put("maxTok", eq.maxTokensExpr)
    }.toString()

    fun decodeEquationSnapshot(json: String): CustomTuningEquations? = runCatching {
        val o = JSONObject(json)
        CustomTuningEquations(
            enabled = o.optBoolean("enabled", true),
            temperatureExpr = o.optString("temp", "0.70"),
            repeatPenaltyExpr = o.optString("rep", "1.10"),
            maxTokensExpr = o.optString("maxTok", "512")
        )
    }.getOrNull()

    fun savePermissions(context: Context, map: Map<String, RolePermissionProfile>) {
        runCatching {
            val root = JSONObject()
            map.forEach { (role, prof) ->
                val arr = JSONArray()
                prof.granted.forEach { arr.put(it.name) }
                root.put(role, arr)
            }
            AtomicFileStore.writeTextAtomic(File(context.filesDir, PERM_FILE), root.toString(), Charsets.UTF_8)
        }
    }

    fun loadPermissions(context: Context): Map<String, RolePermissionProfile> = runCatching {
        val f = File(context.filesDir, PERM_FILE)
        val raw = AtomicFileStore.readTextValidated(f, Charsets.UTF_8) {
            AtomicFileStore.looksLikeCompleteJson(it)
        }.content ?: return AgentEcosystemState.defaultAllGrantedPermissions()
        val root = JSONObject(raw)
        val out = AgentEcosystemState.defaultAllGrantedPermissions().toMutableMap()
        ModelRole.entries.forEach { r ->
            val arr = root.optJSONArray(r.key) ?: return@forEach
            val set = mutableSetOf<AgentCapability>()
            for (i in 0 until arr.length()) {
                runCatching { AgentCapability.valueOf(arr.getString(i)) }.getOrNull()?.let { set += it }
            }
            out[r.key] = RolePermissionProfile(roleKey = r.key, granted = set)
        }
        out
    }.getOrDefault(AgentEcosystemState.defaultAllGrantedPermissions())

    fun saveActionLog(context: Context, log: List<AgentActionRecord>) {
        runCatching {
            val arr = JSONArray()
            log.take(MAX_LOG).forEach { r ->
                arr.put(JSONObject().apply {
                    put("id", r.id)
                    put("role", r.roleKey)
                    put("model", r.modelName)
                    put("label", r.actionLabel)
                    put("detail", r.detail)
                    put("applied", r.applied)
                    put("undoKind", r.undoKind)
                    put("undoJson", r.undoSnapshotJson)
                    put("ts", r.timestampMs)
                })
            }
            AtomicFileStore.writeTextAtomic(File(context.filesDir, LOG_FILE), arr.toString(), Charsets.UTF_8)
        }
    }

    fun loadActionLog(context: Context): List<AgentActionRecord> = runCatching {
        val f = File(context.filesDir, LOG_FILE)
        val raw = AtomicFileStore.readTextValidated(f, Charsets.UTF_8) {
            AtomicFileStore.looksLikeCompleteJson(it)
        }.content ?: return emptyList()
        val arr = JSONArray(raw)
        buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                add(
                    AgentActionRecord(
                        id = o.optString("id", UUID.randomUUID().toString().take(8)),
                        roleKey = o.optString("role", ModelRole.MAIN.key),
                        modelName = o.optString("model", "GGUF"),
                        actionLabel = o.optString("label", "Action"),
                        detail = o.optString("detail", ""),
                        applied = o.optBoolean("applied", true),
                        undoKind = o.optString("undoKind", ""),
                        undoSnapshotJson = o.optString("undoJson", ""),
                        timestampMs = o.optLong("ts", 0L)
                    )
                )
            }
        }
    }.getOrDefault(emptyList())
}
