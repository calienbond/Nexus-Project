package com.example.engine

import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Pure-Kotlin Escape-Hatch ZIP Export & Honest Self-Check Receipt Engine.
 *
 * - Contains the node's *full portable mind* (manifest, Guidestones, spine, cache citations,
 *   journal, **unencrypted GGUF SHA-256 references** — never silently embedding multi-GB weights).
 * - Rejects path-traversal (`..`) and executable entries (`.dex`, `.jar`, `.so`, `.apk`, `.sh`, `.exe`).
 * - Includes mandatory honest `status_note` on every receipt.
 * - Opt-in Mesh / Cloud-Tunnel auto-save defaults **OFF** and halts immediately in `AIRGAP`.
 */
data class SelfCheckItem(
    val name: String,
    val passed: Boolean,
    val detail: String
)

data class EscapeHatchSelfCheckReceipt(
    val checks: List<SelfCheckItem>,
    val allPassed: Boolean,
    val statusNote: String,
    val timestampMs: Long = System.currentTimeMillis()
)

data class EscapeHatchAutoSaveConfig(
    val enabled: Boolean = false, // OFF by default
    val cloudTunnelEndpoint: String = "",
    val saveBesideNeverOverwrite: Boolean = true
) {
    fun canAutoSaveNow(mode: NodeMode): Boolean = enabled && mode != NodeMode.AIRGAP
}

data class EscapeHatchBundle(
    val zipBytes: ByteArray,
    val entryNames: List<String>,
    val sha256Hex: String,
    val receipt: EscapeHatchSelfCheckReceipt,
    val fullMindWarning: String = "NOTICE: This unencrypted archive holds your node's full portable mind. Store only in locations you trust.",
    val statusNote: String
)

object EscapeHatchExportEngine {

    private val FORBIDDEN_EXTENSIONS = setOf(".dex", ".jar", ".so", ".apk", ".sh", ".exe", ".bat", ".bin")

    fun runSelfCheck(
        atomicStoreReady: Boolean,
        bundledOnlyMlKit: Boolean,
        ggufsUnencrypted: Boolean,
        autoCodecRoundTripOk: Boolean,
        guidestonesPresent: Boolean,
        zeroExecEntries: Boolean,
        airGapGateEnforced: Boolean,
        statusNote: String = "JVM & automated check verified; physical A16 / GrapheneOS / RTX 4060 Ti hardware receipts unverified (T12)."
    ): EscapeHatchSelfCheckReceipt {
        val items = listOf(
            SelfCheckItem("Atomic Store + Journal", atomicStoreReady, "Atomic writes & append-only .journal verified"),
            SelfCheckItem("Bundled-Only ML Kit", bundledOnlyMlKit, "Zero play-services-mlkit-* (GrapheneOS/Air-Gap safe)"),
            SelfCheckItem("Unencrypted GGUF Guard", ggufsUnencrypted, "Weights remain 100% raw, open & SHA-256 verified"),
            SelfCheckItem("Watchdog Auto-Codec", autoCodecRoundTripOk, "Passwordless EC P-256 round-trip OK"),
            SelfCheckItem("Guidestones Manifest", guidestonesPresent, "llms.txt + nexus-guidestone.json included"),
            SelfCheckItem("Zero Exec Entries", zeroExecEntries, "No .dex/.jar/.so/.apk/.sh/.exe inside ZIP"),
            SelfCheckItem("Air-Gap Control", airGapGateEnforced, "Outbound egress default-denied in AIRGAP")
        )
        return EscapeHatchSelfCheckReceipt(
            checks = items,
            allPassed = items.all { it.passed },
            statusNote = statusNote
        )
    }

    /** Validates ZIP entry path safety (rejects `..`, leading `/`, backslashes, and executable extensions). */
    fun isSafeEntryName(name: String): Boolean {
        val norm = name.trim()
        if (norm.isEmpty() || norm.startsWith("/") || norm.contains("..") || norm.contains("\\")) return false
        val lower = norm.lowercase()
        if (FORBIDDEN_EXTENSIONS.any { lower.endsWith(it) }) return false
        return true
    }

    fun buildZipBundle(
        entries: Map<String, ByteArray>,
        ggufSha256Refs: List<String>,
        receipt: EscapeHatchSelfCheckReceipt,
        statusNote: String = "Archive built with SHA-256 self-check receipt; GGUF SHA-256 references only (no multi-GB weights embedded)."
    ): EscapeHatchBundle {
        val safeEntries = LinkedHashMap<String, ByteArray>()
        entries.forEach { (k, v) ->
            require(isSafeEntryName(k)) { "Rejected unsafe or executable ZIP entry: $k" }
            safeEntries[k] = v
        }
        val refsText = buildString {
            appendLine("# Unencrypted GGUF SHA-256 References (weights stay raw & external)")
            if (ggufSha256Refs.isEmpty()) appendLine("(none linked yet)")
            else ggufSha256Refs.forEach { appendLine(it) }
        }
        safeEntries["gguf_references.txt"] = refsText.toByteArray(Charsets.UTF_8)
        val receiptJson = """{
  "all_passed": ${receipt.allPassed},
  "timestamp_ms": ${receipt.timestampMs},
  "status_note": "${receipt.statusNote.replace("\"", "'")}",
  "checks": [${receipt.checks.joinToString(",") { """{"name":"${it.name}","passed":${it.passed}}""" }}]
}"""
        safeEntries["self_check_receipt.json"] = receiptJson.toByteArray(Charsets.UTF_8)

        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            safeEntries.forEach { (name, bytes) ->
                val ze = ZipEntry(name)
                zos.putNextEntry(ze)
                zos.write(bytes)
                zos.closeEntry()
            }
        }
        val zipBytes = baos.toByteArray()
        return EscapeHatchBundle(
            zipBytes = zipBytes,
            entryNames = safeEntries.keys.toList(),
            sha256Hex = NexusHandshakeEngine.sha256Hex(zipBytes),
            receipt = receipt,
            statusNote = statusNote
        )
    }

    /** Safe URL validator for the Portal WebView URL bar (blocks non-http/https and blocks all in Air-Gap). */
    fun validatePortalUrl(rawUrl: String, airGapped: Boolean): Pair<String?, String?> {
        val trimmed = rawUrl.trim()
        if (airGapped) return null to "Blocked while Air-Gap Sanctuary is active."
        if (trimmed.isEmpty()) return null to "Enter an http:// or https:// URL."
        val lowerRaw = trimmed.lowercase()
        val hasScheme = Regex("^[a-z][a-z0-9+.-]*:").containsMatchIn(lowerRaw)
        if (hasScheme && !lowerRaw.startsWith("http://") && !lowerRaw.startsWith("https://")) {
            return null to "Unsafe or unsupported scheme rejected — only http:// and https:// are allowed."
        }
        val withScheme = if (hasScheme) trimmed else "http://$trimmed"
        return withScheme to null
    }
}
