package com.example.engine

import java.io.File

/**
 * Result of running a structured command inside the Nexus App-Wide Command Terminal.
 */
data class TerminalOutput(
    val text: String,
    val clearHistory: Boolean = false
)

/**
 * Explicit runtime bridge passed to [NexusCommandTerminalEngine].
 * Strictly scoped to Android-safe app files, active Forge workspace, user-selected SAF folders,
 * app controls, Nexus mesh state, and the live `ui_manifest.json` — zero OS shell, zero DCL.
 */
interface TerminalHostBridge {
    fun appFilesDir(): File
    fun activeForgeDir(): File?
    fun grantedPhoneFolderSummary(): String
    fun statusSummary(): String
    fun modelsSummary(): String
    fun engramsSummary(): String
    fun blackboardSummary(): String
    fun meshSummary(): String
    fun peersSummary(): String
    fun calienSummary(): String
    fun forkCompareSummary(): String
    fun triggerSync(): String
    fun isAirGapped(): Boolean
    fun setAirGap(enabled: Boolean): String
    fun setPersonalContext(enabled: Boolean): String
    fun navigate(target: String): String
    fun persistNote(title: String, note: String): String
    fun requestUrl(url: String): String
    fun currentUiManifest(): UiManifest
    fun updateUiManifest(key: String, value: String): String
    fun resetUiManifest(): String
    fun currentGenes(): List<NexusGene> = emptyList()
    fun recordGeneTrial(geneId: String, outcome: GeneOutcome): String = "Gene store not attached."
    fun spliceGene(parentId: String, newId: String, trigger: String, surface: String, precondition: String, actionOp: String): String = "Gene store not attached."
    fun paidPinAuditSummary(): String = NexusGeneEngine.auditFreeSubstrate(currentGenes(), isAirGapped()).summary
    fun autoTuneSummary(): String = "Auto-Tuner bridge not attached."
    fun runAutoTuneAll(): String = "Auto-Tuner bridge not attached."
    fun runBenchmark(query: String = ""): String = "Benchmark bridge not attached."
    fun setOverseerAutoSample(enabled: Boolean): String = "Overseer auto-sample bridge not attached."
    fun setOverseerSampleInterval(seconds: Int): String = "Overseer auto-sample bridge not attached."
    fun meshFilesSummary(): String = "File mesh bridge not attached."
    fun triggerMeshFilesSync(): String = "File mesh bridge not attached."
    fun setMeshFilesAutoSync7s(enabled: Boolean): String = "File mesh bridge not attached."
    fun shardsSummary(): String = "Shard merger bridge not attached."
    fun mergeShardByBase(baseQuery: String): String = "Shard merger bridge not attached."
    fun inspectGgufSummary(query: String): String = modelsSummary()
    fun wifiApkShareStatus(): String = "Wi-Fi APK share bridge not attached."
    fun setPortalServerRunning(running: Boolean): String = "Portal bridge not attached."
    // Direct SAF Phone Folder access (zero broad storage permissions)
    fun phoneListSummary(query: String = ""): String = grantedPhoneFolderSummary()
    fun phoneReadText(nameQuery: String): String = "Phone folder bridge not attached."
    fun phoneWriteText(fileName: String, content: String): String = "Phone folder bridge not attached."
    fun triggerPhoneFolderPicker(): String = "Open Command Deck → Hub to grant a phone folder."
    // Direct GGUF lifecycle access
    fun loadGgufByQuery(query: String): String = "GGUF load bridge not attached."
    fun unloadGgufEngine(): String = "GGUF unload bridge not attached."
    fun assignGgufRole(query: String, roleName: String): String = "GGUF role bridge not attached."
    // Direct Overseer control
    fun overseerStatusSummary(): String = autoTuneSummary()
    fun sampleOverseerNow(): String = "Overseer sample bridge not attached."
    fun applyOverseerNow(): String = "Overseer apply bridge not attached."
    fun rollbackOverseerNow(): String = "Overseer rollback bridge not attached."
    // Direct Freewifi Auto-Hone, Auto-Connect & Setup
    fun wifiAutoHoneStatus(): String = wifiApkShareStatus()
    fun runWifiAutoHoneNow(): String = "Freewifi auto-hone bridge not attached."
    fun setWifiAutoHone(enabled: Boolean): String = "Freewifi auto-hone bridge not attached."
    fun setWifiAutoConnect(enabled: Boolean): String = "Freewifi auto-connect bridge not attached."
    fun setWifiBroadcast(enabled: Boolean): String = "Freewifi broadcast bridge not attached."
    fun setupFreeWifiNow(): String = "Freewifi setup bridge not attached."
}

/**
 * Pure-Kotlin safe command terminal covering:
 * - Scoped file browsing/editing across `filesDir` and the active Forge workspace (`ls`, `cat`, `write`, `rm`, `tree`, `find`)
 * - App controls (`status`, `models`, `engrams`, `bb`, `persist`, `nav`, `ctx`, `airgap`, `calien`, `sync`, `fork-compare`)
 * - Nexus network diagnostics & Air-Gap-guarded link requests (`mesh`, `peers`, `net`, `url`)
 * - Live UI appearance manifest (`ui show`, `ui json`, `ui set <key> <value>`, `ui reset`)
 */
object NexusCommandTerminalEngine {

    private val blockedExtensions = setOf(".dex", ".jar", ".so", ".apk", ".aab", ".sh", ".bin", ".exe")

    fun resolveScopedFile(root: File, rawPath: String): File? {
        val clean = rawPath.trim().replace('\\', '/').removePrefix("./")
        if (clean.isEmpty() || clean.startsWith("/") || clean.contains("..") || clean.contains('\u0000')) {
            return null
        }
        val rootCanonical = runCatching { root.canonicalFile }.getOrElse { root.absoluteFile }
        val targetCanonical = runCatching { File(rootCanonical, clean).canonicalFile }.getOrNull() ?: return null
        val rootPrefix = rootCanonical.path.let { if (it.endsWith(File.separator)) it else it + File.separator }
        if (targetCanonical.path != rootCanonical.path && !targetCanonical.path.startsWith(rootPrefix)) {
            return null
        }
        return targetCanonical
    }

    fun isWriteAllowed(file: File): Boolean {
        val lower = file.name.lowercase()
        return blockedExtensions.none { lower.endsWith(it) }
    }

    fun execute(rawLine: String, host: TerminalHostBridge): TerminalOutput {
        val line = rawLine.trim()
        if (line.isEmpty()) return TerminalOutput("")
        val cmd = line.substringBefore(' ').lowercase()
        val args = line.substringAfter(' ', "").trim()

        return when (cmd) {
            "help", "?" -> TerminalOutput(
                buildString {
                    appendLine("NEXUS COMMAND TERMINAL (app-scoped · zero OS shell · offline-first)")
                    appendLine("Files:   pwd | ls [dir] | tree | cat <file> | write <file> <text> | rm <file> | find <q> | folder-status")
                    appendLine("         Prefix path with forge/ to target active Forge workspace.")
                    appendLine("UI Live: ui show | ui json | ui set <theme|accent|corners|fontScale|density|banner> <val> | ui reset")
                    appendLine("Genes:   gene list | gene show <id> | gene win|fail|revert <id> | gene splice <parent> <id> <trig> | <surf> | <pre> | <op> | gene export <id>")
                    appendLine("Phone:   phone status | ls | find <q> | cat <name> | write <name> <text> | pick")
                    appendLine("GGUF:    gguf list | inspect <name> | bench [name] | load <name> | unload | role <name> <MAIN|CODER|REASONING> | tune")
                    appendLine("Overseer:overseer status | sample | auto on|off | interval <sec> | apply | rollback | run <cmd>")
                    appendLine("Freewifi:wifi status | hone | autohone on|off | autoconnect on|off | broadcast on|off | setup")
                    appendLine("AutoTune:autotune show | all | bench [model] | auto on|off | interval <sec>")
                    appendLine("FileMesh:meshfiles list | sync | autosync on|off | shards | merge <base>")
                    appendLine("WiFi APK:share status | start | stop   (alias: wifiapk)")
                    appendLine("Pipeline:run <cmd1>; <cmd2>; <cmd3>   (alias: pipe)")
                    appendLine("Audit:   paid-audit")
                    appendLine("App:     status | models | engrams | bb | persist <title> | <note> | nav <tab> | ctx on|off | airgap on|off")
                    appendLine("Horizon: calien | sync | fork-compare")
                    appendLine("Network: mesh | peers | net | url <https://...>")
                    append("Utility: clear | help")
                }
            )
            "clear", "cls" -> TerminalOutput("Cleared.", clearHistory = true)
            "pwd" -> TerminalOutput(
                "app: ${host.appFilesDir().name}/  |  forge: ${host.activeForgeDir()?.name ?: "(none open)"}  |  phone SAF: ${host.grantedPhoneFolderSummary()}"
            )
            "folder-status" -> TerminalOutput(host.grantedPhoneFolderSummary())
            "ls", "dir" -> listDir(args, host)
            "tree" -> buildTree(host)
            "cat", "read" -> readFile(args, host)
            "write" -> writeFile(args, host)
            "rm", "del" -> deleteFile(args, host)
            "find" -> findFiles(args, host)
            "status" -> TerminalOutput(host.statusSummary())
            "models" -> TerminalOutput(host.modelsSummary())
            "engrams" -> TerminalOutput(host.engramsSummary())
            "bb" -> TerminalOutput(host.blackboardSummary())
            "mesh" -> TerminalOutput(host.meshSummary())
            "peers" -> TerminalOutput(host.peersSummary())
            "net" -> TerminalOutput("Air-Gap=${if (host.isAirGapped()) "ON (external URLs blocked)" else "OFF (offline-first, explicit URLs allowed)"}\n${host.meshSummary()}")
            "calien" -> TerminalOutput(host.calienSummary())
            "sync" -> TerminalOutput(host.triggerSync())
            "fork-compare", "forks" -> TerminalOutput(host.forkCompareSummary())
            "ctx" -> when (args.lowercase()) {
                "on", "true", "1" -> TerminalOutput(host.setPersonalContext(true))
                "off", "false", "0" -> TerminalOutput(host.setPersonalContext(false))
                else -> TerminalOutput("Usage: ctx on | ctx off")
            }
            "airgap" -> when (args.lowercase()) {
                "on", "true", "1" -> TerminalOutput(host.setAirGap(true))
                "off", "false", "0" -> TerminalOutput(host.setAirGap(false))
                else -> TerminalOutput("Air-Gap is currently ${if (host.isAirGapped()) "ON" else "OFF"}. Usage: airgap on | off")
            }
            "nav", "open", "go" -> {
                if (args.isBlank()) TerminalOutput("Usage: nav router|forge|engrams|vault|hub|comms|globe|resonance|photo|math|voice|ring")
                else TerminalOutput(host.navigate(args.lowercase()))
            }
            "persist" -> {
                val parts = args.split('|', limit = 2).map { it.trim() }
                if (parts.size < 2 || parts[0].isBlank() || parts[1].isBlank()) {
                    TerminalOutput("Usage: persist <title> | <note>")
                } else {
                    TerminalOutput(host.persistNote(parts[0], parts[1]))
                }
            }
            "url" -> {
                if (args.isBlank()) TerminalOutput("Usage: url https://example.org")
                else TerminalOutput(host.requestUrl(args))
            }
            "ui" -> handleUiCommand(args, host)
            "gene", "genes" -> handleGeneCommand(args, host)
            "autotune", "tune" -> handleAutoTuneCommand(args, host)
            "meshfiles", "filemesh" -> handleMeshFilesCommand(args, host)
            "phone" -> handlePhoneCommand(args, host)
            "overseer" -> handleOverseerCommand(args, host)
            "wifi", "freewifi" -> handleWifiCommand(args, host)
            "gguf" -> handleGgufCommand(args, host)
            "share", "wifiapk" -> handleShareCommand(args, host)
            "run", "pipe" -> handlePipelineCommand(args, host)
            "paid-audit", "free-audit" -> TerminalOutput(host.paidPinAuditSummary())
            else -> TerminalOutput("Unknown command '$cmd'. Type 'help' for available commands.")
        }
    }

    private fun resolveTarget(rawPath: String, host: TerminalHostBridge): Pair<File?, String> {
        val clean = rawPath.trim().replace('\\', '/')
        return if (clean.startsWith("forge/")) {
            val forgeDir = host.activeForgeDir() ?: return null to "No active Forge project open."
            val rel = clean.removePrefix("forge/")
            val file = if (rel.isBlank()) forgeDir else resolveScopedFile(forgeDir, rel)
            file to (if (file == null) "Blocked unsafe Forge path '$rawPath'." else "")
        } else if (clean == "forge") {
            val forgeDir = host.activeForgeDir() ?: return null to "No active Forge project open."
            forgeDir to ""
        } else {
            val base = host.appFilesDir()
            val file = if (clean.isBlank() || clean == ".") base else resolveScopedFile(base, clean)
            file to (if (file == null) "Blocked unsafe path '$rawPath' (app-scoped only)." else "")
        }
    }

    private fun listDir(args: String, host: TerminalHostBridge): TerminalOutput {
        val (dir, err) = resolveTarget(args, host)
        if (dir == null) return TerminalOutput(err)
        if (!dir.exists()) return TerminalOutput("Not found: ${args.ifBlank { "." }}")
        val children = dir.listFiles()?.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() })) ?: emptyList()
        if (children.isEmpty()) return TerminalOutput("(empty directory)")
        val lines = children.take(60).map { f ->
            if (f.isDirectory) "📁 ${f.name}/" else "📄 ${f.name} (${f.length()} B)"
        }
        val extra = if (children.size > 60) "\n… +${children.size - 60} more" else ""
        return TerminalOutput(lines.joinToString("\n") + extra)
    }

    private fun buildTree(host: TerminalHostBridge): TerminalOutput {
        val sb = StringBuilder()
        fun walk(dir: File, prefix: String, depth: Int, budget: IntArray) {
            if (depth > 3 || budget[0] <= 0) return
            val kids = dir.listFiles()?.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() })) ?: return
            for (k in kids) {
                if (budget[0]-- <= 0) break
                sb.appendLine("$prefix${if (k.isDirectory) "📁 " else "📄 "}${k.name}")
                if (k.isDirectory) walk(k, "$prefix  ", depth + 1, budget)
            }
        }
        val budget = intArrayOf(40)
        sb.appendLine("app/")
        walk(host.appFilesDir(), "  ", 1, budget)
        host.activeForgeDir()?.let { fd ->
            sb.appendLine("forge/ (${fd.name})")
            walk(fd, "  ", 1, budget)
        }
        return TerminalOutput(sb.toString().trimEnd())
    }

    private fun readFile(args: String, host: TerminalHostBridge): TerminalOutput {
        if (args.isBlank()) return TerminalOutput("Usage: cat <path> (or cat ui_manifest.json / cat forge/index.html)")
        val (file, err) = resolveTarget(args, host)
        if (file == null) return TerminalOutput(err)
        if (!file.exists() || !file.isFile) return TerminalOutput("File not found: $args")
        val content = runCatching { file.readText(Charsets.UTF_8) }.getOrElse {
            return TerminalOutput("Could not read '$args': ${it.message}")
        }
        return TerminalOutput(if (content.length > 2400) content.take(2400) + "\n… (truncated at 2400 chars)" else content)
    }

    private fun writeFile(args: String, host: TerminalHostBridge): TerminalOutput {
        val path = args.substringBefore(' ').trim()
        val body = args.substringAfter(' ', "").trim()
        if (path.isBlank() || body.isBlank()) return TerminalOutput("Usage: write <path> <text>")
        val (file, err) = resolveTarget(path, host)
        if (file == null) return TerminalOutput(err)
        if (!isWriteAllowed(file)) return TerminalOutput("Blocked executable extension for safety (no .dex/.jar/.so/.apk/.sh).")
        return runCatching {
            file.parentFile?.mkdirs()
            AtomicFileStore.writeTextAtomic(file, body, Charsets.UTF_8)
            TerminalOutput("Wrote ${body.length} chars to $path.")
        }.getOrElse {
            TerminalOutput("Write failed: ${it.message}")
        }
    }

    private fun deleteFile(args: String, host: TerminalHostBridge): TerminalOutput {
        if (args.isBlank()) return TerminalOutput("Usage: rm <path>")
        val (file, err) = resolveTarget(args, host)
        if (file == null) return TerminalOutput(err)
        if (file.canonicalPath == host.appFilesDir().canonicalPath || file.canonicalPath == host.activeForgeDir()?.canonicalPath) {
            return TerminalOutput("Refused to delete root directory.")
        }
        if (!file.exists()) return TerminalOutput("Not found: $args")
        return if (file.deleteRecursively()) TerminalOutput("Deleted $args.") else TerminalOutput("Failed to delete $args.")
    }

    private fun findFiles(query: String, host: TerminalHostBridge): TerminalOutput {
        val q = query.trim().lowercase()
        if (q.isBlank()) return TerminalOutput("Usage: find <substring>")
        val hits = mutableListOf<String>()
        listOf("app" to host.appFilesDir(), "forge" to host.activeForgeDir()).forEach { (label, dir) ->
            if (dir != null && dir.exists()) {
                dir.walkTopDown().maxDepth(4).filter { it.isFile && it.name.lowercase().contains(q) }.take(25).forEach { f ->
                    hits += "$label/${f.relativeTo(dir).path.replace('\\', '/')}"
                }
            }
        }
        return TerminalOutput(if (hits.isEmpty()) "No files matching '$query'." else hits.joinToString("\n"))
    }

    private fun handleUiCommand(args: String, host: TerminalHostBridge): TerminalOutput {
        val sub = args.substringBefore(' ').lowercase()
        val rest = args.substringAfter(' ', "").trim()
        return when (sub) {
            "", "show" -> TerminalOutput(UiSelfManifestEngine.toPromptSummary(host.currentUiManifest()))
            "json" -> TerminalOutput(UiSelfManifestEngine.toPrettyJson(host.currentUiManifest()))
            "reset" -> TerminalOutput(host.resetUiManifest())
            "set" -> {
                val key = rest.substringBefore(' ').trim()
                val value = rest.substringAfter(' ', "").trim()
                if (key.isBlank() || value.isBlank()) {
                    TerminalOutput("Usage: ui set <theme|accent|corners|fontScale|density|banner> <value>")
                } else {
                    TerminalOutput(host.updateUiManifest(key, value))
                }
            }
            else -> TerminalOutput("Usage: ui show | ui json | ui set <key> <value> | ui reset")
        }
    }

    private fun handleGeneCommand(args: String, host: TerminalHostBridge): TerminalOutput {
        val sub = args.substringBefore(' ').lowercase()
        val rest = args.substringAfter(' ', "").trim()
        val genes = host.currentGenes()
        return when (sub) {
            "", "list" -> {
                if (genes.isEmpty()) TerminalOutput("No genes loaded.")
                else TerminalOutput(NexusGeneEngine.toCompactPromptBlock(genes.take(12), host.isAirGapped(), maxChars = 2200))
            }
            "show" -> {
                val g = genes.firstOrNull { it.id.equals(rest, ignoreCase = true) }
                    ?: return TerminalOutput("Gene not found: '$rest'. Try 'gene list'.")
                TerminalOutput(
                    "${g.id} (parent=${g.parentId}, origin=${g.origin})\n" +
                        "  trigger: ${g.trigger}\n  surface: ${g.surface}\n  pre: ${g.precondition}\n" +
                        "  op: ${g.actionOp}\n  invariants: ${g.invariantMask}\n" +
                        "  fitness=${"%.2f".format(g.fitness)} (W=${g.wins}/F=${g.fails}/R=${g.reverts}) · ${if (g.unnamedOpen) "∅ open" else "labeled"}"
                )
            }
            "win" -> TerminalOutput(host.recordGeneTrial(rest, GeneOutcome.WIN))
            "fail" -> TerminalOutput(host.recordGeneTrial(rest, GeneOutcome.FAIL))
            "revert" -> TerminalOutput(host.recordGeneTrial(rest, GeneOutcome.REVERT))
            "export" -> {
                val g = genes.firstOrNull { it.id.equals(rest, ignoreCase = true) }
                    ?: return TerminalOutput("Gene not found: '$rest'.")
                TerminalOutput(NexusGeneEngine.encodeMeshFrame(g))
            }
            "splice" -> {
                // Syntax: gene splice <parent> <newId> <trigger> | <surface> | <pre> | <op>
                val pipeParts = rest.split('|').map { it.trim() }
                val headTokens = pipeParts.getOrNull(0).orEmpty().split(Regex("\\s+"), limit = 3)
                if (headTokens.size < 3 || pipeParts.size < 4) {
                    return TerminalOutput("Usage: gene splice <parent> <newId> <trigger> | <surface> | <pre> | <op>")
                }
                TerminalOutput(
                    host.spliceGene(
                        parentId = headTokens[0],
                        newId = headTokens[1],
                        trigger = headTokens[2],
                        surface = pipeParts[1],
                        precondition = pipeParts[2],
                        actionOp = pipeParts[3]
                    )
                )
            }
            else -> TerminalOutput("Usage: gene list | show <id> | win|fail|revert <id> | splice ... | export <id>")
        }
    }

    private fun handleAutoTuneCommand(args: String, host: TerminalHostBridge): TerminalOutput {
        val sub = args.substringBefore(' ').lowercase()
        val rest = args.substringAfter(' ', "").trim()
        return when (sub) {
            "", "show", "status" -> TerminalOutput(host.autoTuneSummary())
            "all" -> TerminalOutput(host.runAutoTuneAll())
            "bench", "benchmark" -> TerminalOutput(host.runBenchmark(rest))
            "auto" -> when (rest.lowercase()) {
                "on", "true", "1" -> TerminalOutput(host.setOverseerAutoSample(true))
                "off", "false", "0" -> TerminalOutput(host.setOverseerAutoSample(false))
                else -> TerminalOutput("Usage: autotune auto on | off")
            }
            "interval" -> {
                val sec = rest.toIntOrNull()
                if (sec == null) TerminalOutput("Usage: autotune interval <seconds 10-300>")
                else TerminalOutput(host.setOverseerSampleInterval(sec))
            }
            else -> TerminalOutput("Usage: autotune show | all | bench [name] | auto on|off | interval <sec>")
        }
    }

    private fun handleMeshFilesCommand(args: String, host: TerminalHostBridge): TerminalOutput {
        val sub = args.substringBefore(' ').lowercase()
        val rest = args.substringAfter(' ', "").trim()
        return when (sub) {
            "", "list", "status" -> TerminalOutput(host.meshFilesSummary())
            "sync", "syncnow" -> TerminalOutput(host.triggerMeshFilesSync())
            "autosync" -> when (rest.lowercase()) {
                "on", "true", "1" -> TerminalOutput(host.setMeshFilesAutoSync7s(true))
                "off", "false", "0" -> TerminalOutput(host.setMeshFilesAutoSync7s(false))
                else -> TerminalOutput("Usage: meshfiles autosync on | off")
            }
            "shards" -> TerminalOutput(host.shardsSummary())
            "merge" -> {
                if (rest.isBlank()) TerminalOutput("Usage: meshfiles merge <shard-base-name>")
                else TerminalOutput(host.mergeShardByBase(rest))
            }
            else -> TerminalOutput("Usage: meshfiles list | sync | autosync on|off | shards | merge <base>")
        }
    }

    private fun handleGgufCommand(args: String, host: TerminalHostBridge): TerminalOutput {
        val sub = args.substringBefore(' ').lowercase()
        val rest = args.substringAfter(' ', "").trim()
        return when (sub) {
            "", "list" -> TerminalOutput(host.modelsSummary())
            "inspect" -> {
                if (rest.isBlank()) TerminalOutput("Usage: gguf inspect <model-name>")
                else TerminalOutput(host.inspectGgufSummary(rest))
            }
            "bench", "benchmark" -> TerminalOutput(host.runBenchmark(rest))
            "load" -> {
                if (rest.isBlank()) TerminalOutput("Usage: gguf load <model-name>")
                else TerminalOutput(host.loadGgufByQuery(rest))
            }
            "unload" -> TerminalOutput(host.unloadGgufEngine())
            "role" -> {
                val parts = rest.split(' ').filter { it.isNotBlank() }
                if (parts.size < 2) TerminalOutput("Usage: gguf role <model-name> <MAIN|CODER|REASONING>")
                else {
                    val role = parts.last()
                    val query = parts.dropLast(1).joinToString(" ")
                    TerminalOutput(host.assignGgufRole(query, role))
                }
            }
            "tune", "autotune" -> TerminalOutput(host.runAutoTuneAll())
            else -> TerminalOutput("Usage: gguf list | inspect <name> | bench [name] | load <name> | unload | role <name> <ROLE> | tune")
        }
    }

    private fun handlePhoneCommand(args: String, host: TerminalHostBridge): TerminalOutput {
        val sub = args.substringBefore(' ').lowercase()
        val rest = args.substringAfter(' ', "").trim()
        return when (sub) {
            "", "status" -> TerminalOutput(host.grantedPhoneFolderSummary())
            "ls", "dir" -> TerminalOutput(host.phoneListSummary(rest))
            "find" -> TerminalOutput(host.phoneListSummary(rest))
            "cat", "read" -> {
                if (rest.isBlank()) TerminalOutput("Usage: phone cat <filename>")
                else TerminalOutput(host.phoneReadText(rest))
            }
            "write" -> {
                val fileName = rest.substringBefore(' ').trim()
                val content = rest.substringAfter(' ', "")
                if (fileName.isBlank() || content.isEmpty()) TerminalOutput("Usage: phone write <filename> <text>")
                else TerminalOutput(host.phoneWriteText(fileName, content))
            }
            "pick", "grant" -> TerminalOutput(host.triggerPhoneFolderPicker())
            else -> TerminalOutput("Usage: phone status | ls | find <q> | cat <name> | write <name> <text> | pick")
        }
    }

    private fun handleOverseerCommand(args: String, host: TerminalHostBridge): TerminalOutput {
        val sub = args.substringBefore(' ').lowercase()
        val rest = args.substringAfter(' ', "").trim()
        return when (sub) {
            "", "status", "show" -> TerminalOutput(host.overseerStatusSummary())
            "sample", "observe" -> TerminalOutput(host.sampleOverseerNow())
            "auto" -> when (rest.lowercase()) {
                "on", "true", "1" -> TerminalOutput(host.setOverseerAutoSample(true))
                "off", "false", "0" -> TerminalOutput(host.setOverseerAutoSample(false))
                else -> TerminalOutput("Usage: overseer auto on | off")
            }
            "interval" -> {
                val sec = rest.toIntOrNull()
                if (sec == null) TerminalOutput("Usage: overseer interval <10..300>")
                else TerminalOutput(host.setOverseerSampleInterval(sec))
            }
            "apply" -> TerminalOutput(host.applyOverseerNow())
            "rollback", "revert" -> TerminalOutput(host.rollbackOverseerNow())
            "run", "exec" -> {
                if (rest.isBlank()) TerminalOutput("Usage: overseer run <command>")
                else execute(rest, host)
            }
            else -> TerminalOutput("Usage: overseer status | sample | auto on|off | interval <sec> | apply | rollback | run <cmd>")
        }
    }

    private fun handleWifiCommand(args: String, host: TerminalHostBridge): TerminalOutput {
        val sub = args.substringBefore(' ').lowercase()
        val rest = args.substringAfter(' ', "").trim()
        return when (sub) {
            "", "status", "show" -> TerminalOutput(host.wifiAutoHoneStatus())
            "hone", "scan" -> TerminalOutput(host.runWifiAutoHoneNow())
            "autohone" -> when (rest.lowercase()) {
                "on", "true", "1" -> TerminalOutput(host.setWifiAutoHone(true))
                "off", "false", "0" -> TerminalOutput(host.setWifiAutoHone(false))
                else -> TerminalOutput("Usage: wifi autohone on | off")
            }
            "autoconnect" -> when (rest.lowercase()) {
                "on", "true", "1" -> TerminalOutput(host.setWifiAutoConnect(true))
                "off", "false", "0" -> TerminalOutput(host.setWifiAutoConnect(false))
                else -> TerminalOutput("Usage: wifi autoconnect on | off")
            }
            "broadcast" -> when (rest.lowercase()) {
                "on", "true", "1" -> TerminalOutput(host.setWifiBroadcast(true))
                "off", "false", "0" -> TerminalOutput(host.setWifiBroadcast(false))
                else -> TerminalOutput("Usage: wifi broadcast on | off")
            }
            "setup", "init" -> TerminalOutput(host.setupFreeWifiNow())
            else -> TerminalOutput("Usage: wifi status | hone | autohone on|off | autoconnect on|off | broadcast on|off | setup")
        }
    }

    private fun handleShareCommand(args: String, host: TerminalHostBridge): TerminalOutput {
        return when (args.lowercase()) {
            "", "status" -> TerminalOutput(host.wifiApkShareStatus())
            "start", "on" -> TerminalOutput(host.setPortalServerRunning(true))
            "stop", "off" -> TerminalOutput(host.setPortalServerRunning(false))
            else -> TerminalOutput("Usage: share status | start | stop")
        }
    }

    private fun handlePipelineCommand(args: String, host: TerminalHostBridge): TerminalOutput {
        val steps = args.split(';').map { it.trim() }.filter { it.isNotEmpty() }.take(8)
        if (steps.isEmpty()) {
            return TerminalOutput("Usage: run <cmd1>; <cmd2>; ... (max 8 steps)")
        }
        val sb = StringBuilder()
        var cleared = false
        steps.forEachIndexed { idx, step ->
            val firstWord = step.substringBefore(' ').lowercase()
            if (firstWord == "run" || firstWord == "pipe") {
                sb.appendLine("[${idx + 1}/${steps.size}] Skipped nested pipeline '$step'.")
                return@forEachIndexed
            }
            val out = execute(step, host)
            if (out.clearHistory) cleared = true
            sb.appendLine("[${idx + 1}/${steps.size}] > $step")
            if (out.text.isNotBlank()) sb.appendLine(out.text)
        }
        return TerminalOutput(sb.toString().trimEnd(), clearHistory = cleared)
    }
}
