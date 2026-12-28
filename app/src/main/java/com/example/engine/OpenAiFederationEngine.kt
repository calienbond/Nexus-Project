package com.example.engine

import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL

/**
 * Open AI federation node registry — lets users connect ANY free, open-weights,
 * or self-hosted AI node (local llama.cpp, Ollama, Meta Llama/Qwen/Mistral/Gemma/
 * DeepSeek server, LibreTranslate, or custom local mesh AI bridge).
 *
 * Strictly zero paid vendor lock-in, zero hardcoded API keys, and strictly honest
 * reachability state (STANDBY / REACHABLE / UNREACHABLE — never fakes "online").
 */
enum class OpenAiNodeProtocol(val label: String, val probePath: String) {
    OPENAI_COMPAT("OpenAI-compat /v1", "/v1/models"),
    OLLAMA("Ollama", "/api/tags"),
    LLAMA_CPP("llama.cpp server", "/health"),
    LIBRE_TRANSLATE("LibreTranslate", "/languages"),
    MESH_BRIDGE("Mesh AI Bridge", "/health")
}

enum class OpenAiNodeStatus(val label: String) {
    STANDBY("Standby"),
    REACHABLE("Reachable"),
    UNREACHABLE("Offline / Unreachable")
}

data class OpenAiFederationNode(
    val id: String,
    val label: String,
    val modelFamily: String, // e.g. "Llama / Open", "Gemma / Open", "Qwen", "Mistral", "Custom"
    val protocol: OpenAiNodeProtocol,
    val baseUrl: String,
    val modelId: String = "",
    val supportsTranslation: Boolean = true,
    val supportsGibberLink: Boolean = true,
    val status: OpenAiNodeStatus = OpenAiNodeStatus.STANDBY,
    val lastCheckedMs: Long = 0L,
    val lastNote: String = "Not checked yet — tap Ping to verify."
)

data class OpenAiFederationState(
    val nodes: List<OpenAiFederationNode> = emptyList(),
    val lastGibberFrame: String = "",
    val lastGibberNote: String = "GibberLink standby — ready for BFSK AI-to-AI handshake.",
    val lastTranslation: TranslationResult? = null,
    val isTranslating: Boolean = false
)

object OpenAiFederationStore {
    const val FILE_NAME = "open_ai_federation_nodes.txt"

    /** Pre-built un-connected templates users can add with one tap (never faked as connected). */
    val STARTER_TEMPLATES: List<OpenAiFederationNode> = listOf(
        OpenAiFederationNode(
            id = "tpl_llamacpp_local",
            label = "Local llama.cpp Node",
            modelFamily = "Any GGUF (Llama / Gemma / Qwen)",
            protocol = OpenAiNodeProtocol.LLAMA_CPP,
            baseUrl = "http://127.0.0.1:8080",
            modelId = "local-gguf"
        ),
        OpenAiFederationNode(
            id = "tpl_ollama_local",
            label = "Local Ollama / Open-Weights",
            modelFamily = "Meta Llama / Mistral / DeepSeek",
            protocol = OpenAiNodeProtocol.OLLAMA,
            baseUrl = "http://127.0.0.1:11434",
            modelId = "llama3"
        ),
        OpenAiFederationNode(
            id = "tpl_dongle_ai_bridge",
            label = "LAN / Dongle AI Bridge",
            modelFamily = "Open Mesh AI Node",
            protocol = OpenAiNodeProtocol.OPENAI_COMPAT,
            baseUrl = "http://192.168.1.100:8080",
            modelId = "mesh-model"
        ),
        OpenAiFederationNode(
            id = "tpl_libretranslate",
            label = "Self-Hosted LibreTranslate",
            modelFamily = "Open Multi-Language Translator",
            protocol = OpenAiNodeProtocol.LIBRE_TRANSLATE,
            baseUrl = "http://127.0.0.1:5000",
            supportsGibberLink = false
        )
    )

    /** Strict URL validation: only http/https with non-blank host allowed. */
    fun normalizeAndValidateBaseUrl(rawUrl: String): String? {
        val clean = rawUrl.trim().trimEnd('/')
        if (clean.isEmpty()) return null
        val uri = runCatching { URI(clean) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase() ?: return null
        if (scheme != "http" && scheme != "https") return null
        if (uri.host.isNullOrBlank()) return null
        return clean
    }

    /** Real HTTP health/discovery probe (3s timeout, never throws, zero paid keys). */
    fun pingNode(node: OpenAiFederationNode, timeoutMs: Int = 3_000): Pair<OpenAiNodeStatus, String> {
        val base = normalizeAndValidateBaseUrl(node.baseUrl)
            ?: return OpenAiNodeStatus.UNREACHABLE to "Invalid URL (use http:// or https://)."
        val target = "$base${node.protocol.probePath}"
        return runCatching {
            val conn = (URL(target).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = timeoutMs
                readTimeout = timeoutMs
                instanceFollowRedirects = false
                setRequestProperty("Accept", "application/json")
            }
            try {
                val code = conn.responseCode
                if (code in 200..299) {
                    OpenAiNodeStatus.REACHABLE to "HTTP $code from ${node.protocol.probePath}"
                } else {
                    OpenAiNodeStatus.UNREACHABLE to "HTTP $code at ${node.protocol.probePath}"
                }
            } finally {
                conn.disconnect()
            }
        }.getOrElse { err ->
            OpenAiNodeStatus.UNREACHABLE to (err.javaClass.simpleName + ": " + (err.message?.take(48) ?: "no response"))
        }
    }

    fun saveToFile(file: File, nodes: List<OpenAiFederationNode>) {
        file.parentFile?.mkdirs()
        val content = nodes.joinToString("\n") { n ->
            listOf(
                esc(n.id),
                esc(n.label),
                esc(n.modelFamily),
                n.protocol.name,
                esc(n.baseUrl),
                esc(n.modelId),
                if (n.supportsTranslation) "1" else "0",
                if (n.supportsGibberLink) "1" else "0"
            ).joinToString("|")
        }
        AtomicFileStore.writeTextAtomic(file, content, Charsets.UTF_8).getOrThrow()
    }

    fun loadFromFile(file: File): List<OpenAiFederationNode> {
        val raw = AtomicFileStore.readTextOrBackup(file, Charsets.UTF_8) ?: return emptyList()
        return runCatching {
            raw.lines().mapNotNull { line ->
                if (line.isBlank()) return@mapNotNull null
                val p = line.split('|', limit = 8)
                if (p.size < 8) return@mapNotNull null
                val proto = OpenAiNodeProtocol.entries.firstOrNull { it.name == p[3] } ?: OpenAiNodeProtocol.OPENAI_COMPAT
                val url = normalizeAndValidateBaseUrl(unesc(p[4])) ?: return@mapNotNull null
                OpenAiFederationNode(
                    id = unesc(p[0]),
                    label = unesc(p[1]),
                    modelFamily = unesc(p[2]),
                    protocol = proto,
                    baseUrl = url,
                    modelId = unesc(p[5]),
                    supportsTranslation = p[6] == "1",
                    supportsGibberLink = p[7] == "1"
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun esc(s: String): String = s
        .replace("\\", "\\\\")
        .replace("|", "\\p")
        .replace("\r", " ")
        .replace("\n", "\\n")

    private fun unesc(s: String): String {
        val sb = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length) {
                when (s[i + 1]) {
                    '\\' -> sb.append('\\')
                    'p' -> sb.append('|')
                    'n' -> sb.append('\n')
                    else -> sb.append(s[i + 1])
                }
                i += 2
            } else {
                sb.append(c)
                i += 1
            }
        }
        return sb.toString()
    }
}
