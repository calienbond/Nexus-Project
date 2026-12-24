package com.example.forge

data class ExtractedFilePatch(
    val relativePath: String,
    val language: String,
    val code: String
)

/**
 * Extracts fenced code blocks (including path-annotated fences like ```kotlin:MainActivity.kt or ```html:index.html)
 * from Coder GGUF outputs so they can be applied straight into App Forge workspaces.
 */
object CodeBlockExtractor {

    private val fenceRegex = Regex("```([a-zA-Z0-9_+.-]*)(?::([^\\n`]+))?\\s*\\n([\\s\\S]*?)```")

    fun extract(markdown: String, fallbackPath: String = "index.html"): List<ExtractedFilePatch> {
        val patches = mutableListOf<ExtractedFilePatch>()
        fenceRegex.findAll(markdown).forEachIndexed { idx, match ->
            val lang = match.groupValues[1].trim().lowercase()
            val explicitPath = match.groupValues[2].trim()
            val rawCode = match.groupValues[3].trimEnd()
            if (rawCode.isBlank()) return@forEachIndexed

            val inferredFromFirstLine = inferPathFromComment(rawCode)
            val resolvedPath = sanitizeRelativePath(
                when {
                    explicitPath.isNotBlank() -> explicitPath
                    inferredFromFirstLine != null -> inferredFromFirstLine
                    lang == "html" -> "index.html"
                    lang == "css" -> "styles.css"
                    lang == "js" || lang == "javascript" -> "app.js"
                    lang == "kt" || lang == "kotlin" ->
                        if (fallbackPath.endsWith(".kt")) fallbackPath else "app/src/main/java/com/generated/app/MainActivity.kt"
                    lang == "xml" -> "app/src/main/AndroidManifest.xml"
                    idx == 0 -> fallbackPath
                    else -> "snippet_${idx + 1}.${lang.ifBlank { "txt" }}"
                }
            )
            patches += ExtractedFilePatch(
                relativePath = resolvedPath,
                language = lang.ifBlank { "text" },
                code = rawCode
            )
        }
        return patches
    }

    private fun inferPathFromComment(code: String): String? {
        val firstLine = code.lineSequence().firstOrNull()?.trim() ?: return null
        val match = Regex("^(?://|<!--|#) *(?:file:)? *([a-zA-Z0-9_./-]+\\.[a-zA-Z0-9]+)(?: *-->)?$").find(firstLine)
        return match?.groupValues?.getOrNull(1)
    }

    fun sanitizeRelativePath(raw: String): String {
        val normalized = raw
            .replace('\\', '/')
            .trim()
            .removePrefix("/")
            .split('/')
            .filter { it.isNotBlank() && it != "." && it != ".." }
            .joinToString("/")
        return normalized.ifBlank { "untitled.txt" }
    }
}
