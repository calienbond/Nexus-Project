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
}
