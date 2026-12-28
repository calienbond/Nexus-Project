package com.example.engine

import java.io.File
import java.io.FileOutputStream
import java.nio.charset.Charset
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.ConcurrentHashMap

/**
 * Shared crash-safe atomic file persistence helper (pure JVM, zero Android deps).
 *
 * Guarantees:
 * - Writes go to a sibling `.tmp` file with flush + `fd.sync()` before replacing the target.
 * - Preserves the previous non-empty target as `.bak` before replacing (`source != copy`).
 * - Readers automatically fall back to `.bak` if the primary file is missing, empty, or fails
 *   an optional integrity validator (e.g. truncated JSON after a hard kill).
 * - Per-path locking avoids racing threads corrupting the same `.tmp` file.
 */
object AtomicFileStore {

    private const val TMP_SUFFIX = ".tmp"
    private const val BAK_SUFFIX = ".bak"
    private const val JOURNAL_SUFFIX = ".journal"
    private val pathLocks = ConcurrentHashMap<String, Any>()

    data class ReadResult(
        val content: String?,
        val recoveredFromBackup: Boolean = false
    )

    fun tmpFileFor(target: File): File = File(target.parentFile ?: File("."), "${target.name}$TMP_SUFFIX")

    fun backupFileFor(target: File): File = File(target.parentFile ?: File("."), "${target.name}$BAK_SUFFIX")

    fun journalFileFor(target: File): File = File(target.parentFile ?: File("."), "${target.name}$JOURNAL_SUFFIX")

    private fun lockFor(target: File): Any {
        val key = runCatching { target.canonicalPath }.getOrDefault(target.absolutePath)
        return pathLocks.computeIfAbsent(key) { Any() }
    }

    /**
     * Atomically writes [content] to [target], keeping the prior non-empty version in `.bak`.
     */
    fun writeTextAtomic(
        target: File,
        content: String,
        charset: Charset = Charsets.UTF_8
    ): Result<Unit> = runCatching {
        synchronized(lockFor(target)) {
            target.parentFile?.mkdirs()
            val tmp = tmpFileFor(target)
            val bak = backupFileFor(target)

            FileOutputStream(tmp, false).use { fos ->
                fos.write(content.toByteArray(charset))
                fos.flush()
                runCatching { fos.fd.sync() }
            }

            if (target.exists() && target.length() > 0L) {
                val bakTmp = File(target.parentFile ?: File("."), "${target.name}$BAK_SUFFIX$TMP_SUFFIX")
                runCatching {
                    target.inputStream().use { input ->
                        FileOutputStream(bakTmp, false).use { output ->
                            input.copyTo(output)
                            output.flush()
                            runCatching { output.fd.sync() }
                        }
                    }
                    moveReplacing(bakTmp, bak)
                }.onFailure {
                    runCatching { bakTmp.delete() }
                }
            }

            moveReplacing(tmp, target)
        }
    }

    /**
     * Reads [target] if present and non-blank; otherwise falls back to `.bak`.
     */
    fun readTextOrBackup(
        target: File,
        charset: Charset = Charsets.UTF_8
    ): String? = readTextValidated(target, charset) { it.isNotBlank() }.content

    /**
     * Reads [target] and checks [validator]. If [target] is missing, unreadable, or fails
     * [validator], tries `.bak` and reports `recoveredFromBackup = true` on success.
     */
    fun readTextValidated(
        target: File,
        charset: Charset = Charsets.UTF_8,
        validator: (String) -> Boolean = { it.isNotBlank() }
    ): ReadResult = synchronized(lockFor(target)) {
        val primary = runCatching {
            if (target.exists() && target.length() > 0L) target.readText(charset) else null
        }.getOrNull()
        if (primary != null && validator(primary)) {
            return@synchronized ReadResult(content = primary, recoveredFromBackup = false)
        }

        val bak = backupFileFor(target)
        val backup = runCatching {
            if (bak.exists() && bak.length() > 0L) bak.readText(charset) else null
        }.getOrNull()
        if (backup != null && validator(backup)) {
            return@synchronized ReadResult(content = backup, recoveredFromBackup = true)
        }

        ReadResult(content = null, recoveredFromBackup = false)
    }

    /**
     * Restores `.bak` into [target] atomically without deleting `.bak`.
     */
    fun restoreFromBackup(
        target: File,
        charset: Charset = Charsets.UTF_8
    ): Boolean {
        val bak = backupFileFor(target)
        if (!bak.exists() || bak.length() == 0L) return false
        val backupText = runCatching { bak.readText(charset) }.getOrNull() ?: return false
        return writeTextAtomic(target, backupText, charset).isSuccess
    }

    /**
     * Quick structural check for JSON objects/arrays stored on disk.
     */
    fun looksLikeCompleteJson(raw: String): Boolean {
        val t = raw.trim()
        if (t.length < 2) return false
        return (t.startsWith("{") && t.endsWith("}")) ||
            (t.startsWith("[") && t.endsWith("]"))
    }

    /**
     * Writes raw bytes safely to [target] via `.tmp` + `.bak` + atomic rename.
     */
    fun writeBytesAtomic(target: File, bytes: ByteArray): Result<Unit> = runCatching {
        synchronized(lockFor(target)) {
            target.parentFile?.mkdirs()
            val tmp = tmpFileFor(target)
            val bak = backupFileFor(target)

            FileOutputStream(tmp, false).use { fos ->
                fos.write(bytes)
                fos.flush()
                runCatching { fos.fd.sync() }
            }
            if (target.exists() && target.length() > 0L) {
                runCatching {
                    target.copyTo(bak, overwrite = true)
                }
            }
            moveReplacing(tmp, target)
        }
    }

    /**
     * Appends one durable line to the sibling `.journal` log with flush + `fd.sync()`.
     * Preserves lineage without erasing previous records (`source != copy`).
     */
    fun appendJournalEntry(
        target: File,
        entryLine: String,
        charset: Charset = Charsets.UTF_8,
        maxJournalBytes: Long = 512 * 1024L
    ): Result<Unit> = runCatching {
        synchronized(lockFor(target)) {
            target.parentFile?.mkdirs()
            val journal = journalFileFor(target)
            if (journal.exists() && journal.length() > maxJournalBytes) {
                val archive = File(target.parentFile ?: File("."), "${target.name}.journal.bak")
                runCatching { journal.copyTo(archive, overwrite = true) }
                val lines = runCatching { journal.readLines(charset) }.getOrDefault(emptyList())
                val tail = lines.takeLast((lines.size / 2).coerceAtLeast(1)).joinToString("\n") + "\n"
                writeTextAtomic(journal, tail, charset)
            }
            val sanitized = entryLine.replace('\n', ' ').replace('\r', ' ') + "\n"
            FileOutputStream(journal, true).use { fos ->
                fos.write(sanitized.toByteArray(charset))
                fos.flush()
                runCatching { fos.fd.sync() }
            }
        }
    }

    fun readJournalEntries(
        target: File,
        charset: Charset = Charsets.UTF_8
    ): List<String> = synchronized(lockFor(target)) {
        val journal = journalFileFor(target)
        if (!journal.exists()) return@synchronized emptyList()
        runCatching { journal.readLines(charset).filter { it.isNotBlank() } }.getOrDefault(emptyList())
    }

    private fun moveReplacing(source: File, destination: File) {
        try {
            Files.move(
                source.toPath(),
                destination.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE
            )
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(
                source.toPath(),
                destination.toPath(),
                StandardCopyOption.REPLACE_EXISTING
            )
        } catch (_: Throwable) {
            if (destination.exists()) {
                destination.delete()
            }
            check(source.renameTo(destination)) {
                "Failed to atomically move ${source.name} -> ${destination.name}"
            }
        }
    }
}
