package com.example.engine

import java.io.File

/**
 * Safe 12-hour signed update manifest check scheduler.
 *
 * Anti-Cage Contract (Row 5):
 * - Fetches/validates ONLY signed **data** manifests (`PRESET`, `PROFILE`, `FEED_CATALOG`,
 *   `NOTICE`, `PROMPT`).
 * - Strictly **rejects** executable payloads (`.apk`, `.dex`, `.jar`, `.so`, `CODE`, `SCRIPT`).
 * - Never auto-overwrites user state or kills older versions — every valid manifest stages
 *   as a reversible [SafeDeltaProposal] for owner approval.
 */
data class UpdateManifestRecord(
    val manifestId: String,
    val versionTag: String,
    val entryKind: String,
    val title: String,
    val summary: String,
    val dataBody: String,
    val publishedAtMs: Long,
    val signatureB64: String,
    val signerPubKeyB64: String
) {
    fun canonical(): String =
        "NXUPD1|$manifestId|$versionTag|$entryKind|$title|$publishedAtMs|${OverseerCheckpointEngine.sha256Short(dataBody)}"
}

sealed class ManifestCheckResult {
    data class Staged(val proposal: SafeDeltaProposal, val record: UpdateManifestRecord) : ManifestCheckResult()
    data class Rejected(val reason: String) : ManifestCheckResult()
}

object UpdateManifestScheduler {

    const val CHECK_INTERVAL_MS = 12L * 60L * 60L * 1000L // 12 hours
    const val STATE_FILE = "nexus_update_manifest_clock_v11.txt"

    private val ALLOWED_KINDS = setOf("PRESET", "PROFILE", "FEED_CATALOG", "NOTICE", "PROMPT", "ENGRAM")
    private val FORBIDDEN_EXEC_MARKERS = listOf(".apk", ".dex", ".jar", ".so", "base64:dex", "runtime.exec", "dexclassloader")

    fun isCheckDue(lastCheckMs: Long, nowMs: Long = System.currentTimeMillis()): Boolean =
        lastCheckMs <= 0L || (nowMs - lastCheckMs) >= CHECK_INTERVAL_MS

    fun recordCheckTimestamp(file: File, nowMs: Long = System.currentTimeMillis()): Result<Unit> =
        AtomicFileStore.writeTextAtomic(file, nowMs.toString(), Charsets.UTF_8)

    fun readLastCheckTimestamp(file: File): Long =
        AtomicFileStore.readTextOrBackup(file, Charsets.UTF_8)?.trim()?.toLongOrNull() ?: 0L

    /**
     * Verifies signature, rejects executable code/binaries, and stages a safe reversible diff.
     */
    fun validateAndStage(
        record: UpdateManifestRecord,
        trustedPublicKeys: Set<String> = emptySet(),
        nowMs: Long = System.currentTimeMillis()
    ): ManifestCheckResult {
        val kind = record.entryKind.trim().uppercase()
        if (kind !in ALLOWED_KINDS) {
            return ManifestCheckResult.Rejected(
                "Manifest kind '$kind' blocked — only non-executable data manifests are allowed."
            )
        }
        val combined = "${record.title} ${record.summary} ${record.dataBody}".lowercase()
        if (FORBIDDEN_EXEC_MARKERS.any { combined.contains(it) }) {
            return ManifestCheckResult.Rejected(
                "Executable binary or dynamic-code marker detected — manifest rejected."
            )
        }
        if (trustedPublicKeys.isNotEmpty() && record.signerPubKeyB64 !in trustedPublicKeys) {
            return ManifestCheckResult.Rejected("Manifest signer is not in trusted keys list.")
        }
        if (!MeshIdentityEngine.verifySignature(record.canonical(), record.signatureB64, record.signerPubKeyB64)) {
            return ManifestCheckResult.Rejected("Invalid manifest signature.")
        }
        val proposal = OverseerCheckpointEngine.stageDeltaProposal(
            kind = if (kind == "PRESET" || kind == "FEED_CATALOG" || kind == "NOTICE") "PROMPT" else kind,
            title = record.title,
            summary = "[12h Manifest ${record.versionTag}] ${record.summary}",
            proposedContent = record.dataBody,
            nowMs = nowMs
        )
        return ManifestCheckResult.Staged(proposal, record)
    }
}
