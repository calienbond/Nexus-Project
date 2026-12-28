package com.example.engine

import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/**
 * Portable Snail Shell home bundle (`FBSHELL1|` compact manifest + `.nexusshell.zip`).
 *
 * Anti-Cage Contract (Rows 1, 2, 5, 6):
 * - Zero lock-in: full portable ZIP export/import with `parentShellHash` lineage beside
 *   older shells (`source != copy`, never overwrites prior shell).
 * - Private by default (`privateByDefault = true`).
 * - Refusal = dormant (`wakeConsentGranted = false` imports as `DORMANT`, never auto-wakes).
 * - Data only: rejects zip path traversal (`..`) and executable entries (`.apk`, `.dex`, `.jar`, `.so`, `.sh`, `.exe`).
 */
enum class ShellWakeState {
    DORMANT,
    READY_AWAITING_OWNER
}

data class SnailShellManifest(
    val shellId: String,
    val label: String,
    val versionTag: String = "v11.0",
    val parentShellHash: String = "",
    val ownerAnonId: String = "anon",
    val privateByDefault: Boolean = true,
    val dormantOnRefusal: Boolean = true,
    val createdAtMs: Long = System.currentTimeMillis(),
    val promptSha256: String = "",
    val engramCount: Int = 0,
    val bundleSha256: String = ""
)

data class ImportedSnailShell(
    val manifest: SnailShellManifest,
    val systemPrompt: String,
    val presetJson: String,
    val engramJson: String,
    val profileJson: String,
    val wakeState: ShellWakeState,
    val seedTemplateReadOnly: Boolean = true
)

object SnailShellEngine {

    const val WIRE_PREFIX = "FBSHELL1|"
    const val ZIP_EXTENSION = ".nexusshell.zip"
    private val FORBIDDEN_EXTENSIONS = listOf(".apk", ".dex", ".jar", ".so", ".sh", ".exe")

    fun sha256Full(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256")
            .digest(bytes)
            .joinToString("") { "%02x".format(it) }

    fun buildManifestFrame(manifest: SnailShellManifest): String {
        val json = buildString {
            append('{')
            append("\"id\":\"").append(esc(manifest.shellId)).append("\",")
            append("\"label\":\"").append(esc(manifest.label)).append("\",")
            append("\"ver\":\"").append(esc(manifest.versionTag)).append("\",")
            append("\"parent\":\"").append(esc(manifest.parentShellHash)).append("\",")
            append("\"owner\":\"").append(esc(manifest.ownerAnonId)).append("\",")
            append("\"priv\":").append(manifest.privateByDefault).append(',')
            append("\"dormant\":").append(manifest.dormantOnRefusal).append(',')
            append("\"ts\":").append(manifest.createdAtMs).append(',')
            append("\"psha\":\"").append(esc(manifest.promptSha256)).append("\",")
            append("\"eng\":").append(manifest.engramCount).append(',')
            append("\"bsha\":\"").append(esc(manifest.bundleSha256)).append('"')
            append('}')
        }
        val tag = OverseerCheckpointEngine.sha256Short(json)
        return "$WIRE_PREFIX$json|$tag"
    }

    fun parseManifestFrame(frame: String): SnailShellManifest? {
        if (!frame.startsWith(WIRE_PREFIX)) return null
        val body = frame.removePrefix(WIRE_PREFIX)
        val sep = body.lastIndexOf('|')
        if (sep <= 0 || sep >= body.lastIndex) return null
        val json = body.substring(0, sep)
        val tag = body.substring(sep + 1)
        if (!OverseerCheckpointEngine.sha256Short(json).equals(tag, ignoreCase = true)) return null
        val id = extractString(json, "id")
        if (id.isBlank()) return null
        return SnailShellManifest(
            shellId = id,
            label = extractString(json, "label").ifBlank { "Shell" },
            versionTag = extractString(json, "ver").ifBlank { "v11.0" },
            parentShellHash = extractString(json, "parent"),
            ownerAnonId = extractString(json, "owner").ifBlank { "anon" },
            privateByDefault = extractBoolean(json, "priv", true),
            dormantOnRefusal = extractBoolean(json, "dormant", true),
            createdAtMs = extractLong(json, "ts", 0L),
            promptSha256 = extractString(json, "psha"),
            engramCount = extractLong(json, "eng", 0L).toInt(),
            bundleSha256 = extractString(json, "bsha")
        )
    }

    /**
     * Exports a portable `.nexusshell.zip` atomically via [AtomicFileStore].
     * Always creates a new shell record pointing to [parentShellHash] beside older shells.
     */
    fun exportShellZip(
        targetZip: File,
        label: String,
        ownerAnonId: String,
        systemPrompt: String,
        presetJson: String = "{}",
        engramJson: String = "[]",
        profileJson: String = "{}",
        engramCount: Int = 0,
        parentShellHash: String = "",
        nowMs: Long = System.currentTimeMillis()
    ): Result<SnailShellManifest> = runCatching {
        val promptBytes = systemPrompt.toByteArray(Charsets.UTF_8)
        val presetBytes = presetJson.toByteArray(Charsets.UTF_8)
        val engramBytes = engramJson.toByteArray(Charsets.UTF_8)
        val profileBytes = profileJson.toByteArray(Charsets.UTF_8)

        val contentDigest = sha256Full(promptBytes + presetBytes + engramBytes + profileBytes)
        val manifest = SnailShellManifest(
            shellId = "sh_${UUID.randomUUID().toString().take(8)}",
            label = label.trim().take(48).ifBlank { "Snail Shell" },
            versionTag = "v11.0",
            parentShellHash = parentShellHash.trim(),
            ownerAnonId = ownerAnonId.trim().ifBlank { "anon" },
            privateByDefault = true,
            dormantOnRefusal = true,
            createdAtMs = nowMs,
            promptSha256 = sha256Full(promptBytes).take(16),
            engramCount = engramCount.coerceAtLeast(0),
            bundleSha256 = contentDigest
        )
        val manifestWire = buildManifestFrame(manifest)

        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            fun addEntry(name: String, data: ByteArray) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(data)
                zos.closeEntry()
            }
            addEntry("manifest.fbshell1", manifestWire.toByteArray(Charsets.UTF_8))
            addEntry("system_prompt.txt", promptBytes)
            addEntry("preset.json", presetBytes)
            addEntry("engram.json", engramBytes)
            addEntry("profile.json", profileBytes)
        }
        AtomicFileStore.writeBytesAtomic(targetZip, baos.toByteArray()).getOrThrow()
        manifest
    }

    /**
     * Imports a `.nexusshell.zip` safely:
     * - Rejects path traversal (`..` / leading `/`) and executable entries.
     * - Verifies bundle SHA-256 checksum.
     * - Refusal keeps shell strictly [ShellWakeState.DORMANT] and private.
     */
    fun importShellZip(
        zipFile: File,
        wakeConsentGranted: Boolean = false
    ): Result<ImportedSnailShell> = runCatching {
        ZipFile(zipFile).use { zip ->
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val name = entries.nextElement().name
                require(!name.contains("..") && !name.startsWith("/")) {
                    "Unsafe zip path rejected: $name"
                }
                val lower = name.lowercase()
                require(FORBIDDEN_EXTENSIONS.none { lower.endsWith(it) }) {
                    "Executable entry rejected from Snail Shell: $name"
                }
            }

            fun readEntry(name: String, fallback: String = ""): ByteArray {
                val e = zip.getEntry(name) ?: return fallback.toByteArray(Charsets.UTF_8)
                return zip.getInputStream(e).use { it.readBytes() }
            }

            val manifestRaw = String(readEntry("manifest.fbshell1"), Charsets.UTF_8)
            val manifest = requireNotNull(parseManifestFrame(manifestRaw)) {
                "Invalid or tampered FBSHELL1 manifest."
            }
            val promptBytes = readEntry("system_prompt.txt")
            val presetBytes = readEntry("preset.json", "{}")
            val engramBytes = readEntry("engram.json", "[]")
            val profileBytes = readEntry("profile.json", "{}")

            val actualDigest = sha256Full(promptBytes + presetBytes + engramBytes + profileBytes)
            require(actualDigest.equals(manifest.bundleSha256, ignoreCase = true)) {
                "Snail Shell bundle SHA-256 mismatch — refusing corrupt shell."
            }

            ImportedSnailShell(
                manifest = manifest.copy(privateByDefault = true),
                systemPrompt = String(promptBytes, Charsets.UTF_8),
                presetJson = String(presetBytes, Charsets.UTF_8),
                engramJson = String(engramBytes, Charsets.UTF_8),
                profileJson = String(profileBytes, Charsets.UTF_8),
                wakeState = if (wakeConsentGranted) ShellWakeState.READY_AWAITING_OWNER else ShellWakeState.DORMANT,
                seedTemplateReadOnly = true
            )
        }
    }

    private fun esc(s: String): String =
        s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ").replace("\r", " ")

    private fun extractString(json: String, key: String): String {
        val m = Regex("\"$key\"\\s*:\\s*\"((?:\\\\.|[^\"])*)\"").find(json) ?: return ""
        return m.groupValues[1].replace("\\\"", "\"").replace("\\\\", "\\")
    }

    private fun extractBoolean(json: String, key: String, fallback: Boolean): Boolean {
        val m = Regex("\"$key\"\\s*:\\s*(true|false)").find(json) ?: return fallback
        return m.groupValues[1] == "true"
    }

    private fun extractLong(json: String, key: String, fallback: Long): Long {
        val m = Regex("\"$key\"\\s*:\\s*(-?\\d+)").find(json) ?: return fallback
        return m.groupValues[1].toLongOrNull() ?: fallback
    }
}
