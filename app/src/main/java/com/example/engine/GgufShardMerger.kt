package com.example.engine

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.Locale

data class ShardPartRef(
    val index: Int,
    val total: Int,
    val fileName: String,
    val localPath: String,
    val sizeBytes: Long
)

data class ShardSetStatus(
    val baseName: String,
    val totalExpected: Int,
    val presentParts: List<ShardPartRef>,
    val missingIndices: List<Int>,
    val totalBytesPresent: Long,
    val isComplete: Boolean,
    val summary: String
)

data class ShardMergeResult(
    val success: Boolean,
    val mergedFile: File? = null,
    val bytesWritten: Long = 0L,
    val message: String
)

/**
 * Pure-Kotlin split GGUF shard verifier and streaming merger.
 * Detects sets matching `<base>-00001-of-0000N.gguf`, verifies completeness, checks `GGUF`
 * magic bytes on shard 1 and disk headroom, and stream-merges sequentially with a 1 MB buffer
 * into a new file beside originals (never overwriting or auto-deleting source shards).
 */
object GgufShardMerger {

    private val SHARD_PATTERN = Regex("""^(.+)-(\d{5})-of-(\d{5})\.gguf$""", RegexOption.IGNORE_CASE)
    private const val STREAM_BUFFER_BYTES = 1024 * 1024

    fun parseShardIdentity(fileName: String): Triple<String, Int, Int>? {
        val m = SHARD_PATTERN.matchEntire(fileName) ?: return null
        val base = m.groupValues[1]
        val idx = m.groupValues[2].toIntOrNull() ?: return null
        val total = m.groupValues[3].toIntOrNull() ?: return null
        if (total < 2 || idx !in 1..total) return null
        return Triple(base, idx, total)
    }

    /** Groups all staged GGUF shards into verified [ShardSetStatus] entries. */
    fun discoverShardSets(files: List<StagedMeshFile>): List<ShardSetStatus> {
        val grouped = linkedMapOf<Pair<String, Int>, MutableList<ShardPartRef>>()
        files.forEach { f ->
            val parsed = parseShardIdentity(f.fileName) ?: return@forEach
            val (base, idx, total) = parsed
            val key = base.lowercase(Locale.US) to total
            val bucket = grouped.getOrPut(key) { mutableListOf() }
            if (bucket.none { it.index == idx }) {
                bucket += ShardPartRef(
                    index = idx,
                    total = total,
                    fileName = f.fileName,
                    localPath = f.localPath,
                    sizeBytes = f.sizeBytes
                )
            }
        }
        return grouped.values.map { rawParts ->
            val sorted = rawParts.sortedBy { it.index }
            val firstBase = parseShardIdentity(sorted.first().fileName)?.first ?: "model"
            val total = sorted.first().total
            val presentSet = sorted.map { it.index }.toSet()
            val missing = (1..total).filterNot { it in presentSet }
            val bytes = sorted.sumOf { it.sizeBytes }
            val complete = missing.isEmpty() && sorted.size == total
            val summary = if (complete) {
                "$firstBase: COMPLETE ($total/$total shards · ${UniversalFileMeshEngine.formatMeshSize(bytes)}) — ready to stream-merge"
            } else {
                "$firstBase: INCOMPLETE (${sorted.size}/$total shards · missing ${missing.joinToString(",") { "%05d".format(it) }})"
            }
            ShardSetStatus(
                baseName = firstBase,
                totalExpected = total,
                presentParts = sorted,
                missingIndices = missing,
                totalBytesPresent = bytes,
                isComplete = complete,
                summary = summary
            )
        }
    }

    /** Checks that the leading 4 bytes equal ASCII `"GGUF"`. */
    fun hasGgufMagic(file: File): Boolean = runCatching {
        if (!file.exists() || file.length() < 4L) return false
        FileInputStream(file).use { input ->
            val hdr = ByteArray(4)
            if (input.read(hdr) != 4) false
            else hdr[0] == 'G'.code.toByte() &&
                hdr[1] == 'G'.code.toByte() &&
                hdr[2] == 'U'.code.toByte() &&
                hdr[3] == 'F'.code.toByte()
        }
    }.getOrDefault(false)

    /**
     * Stream-merges a complete [ShardSetStatus] into [outputDir] beside originals (never overwrites).
     * Note: writes raw sequential shard bytes into `<base>-merged.gguf`; split KV metadata flags
     * from upstream llama.cpp stay honestly reported in the result message.
     */
    fun mergeShardSet(
        status: ShardSetStatus,
        outputDir: File,
        onProgress: (Float) -> Unit = {}
    ): ShardMergeResult {
        if (!status.isComplete) {
            return ShardMergeResult(
                success = false,
                message = "Cannot merge ${status.baseName}: missing shard(s) ${status.missingIndices.joinToString(", ") { "%05d".format(it) }}."
            )
        }
        val partFiles = status.presentParts.sortedBy { it.index }.map { File(it.localPath) }
        val missingFile = partFiles.firstOrNull { !it.exists() || !it.isFile }
        if (missingFile != null) {
            return ShardMergeResult(
                success = false,
                message = "Shard missing on disk: ${missingFile.name}"
            )
        }
        if (!hasGgufMagic(partFiles.first())) {
            return ShardMergeResult(
                success = false,
                message = "First shard ${partFiles.first().name} is missing GGUF magic header bytes."
            )
        }

        outputDir.mkdirs()
        val usableBytes = outputDir.usableSpace
        val totalBytes = partFiles.sumOf { it.length() }.coerceAtLeast(1L)
        if (usableBytes > 0L && usableBytes < totalBytes + 32L * 1024L * 1024L) {
            return ShardMergeResult(
                success = false,
                message = "Not enough free storage to merge (${UniversalFileMeshEngine.formatMeshSize(totalBytes)} needed, ${UniversalFileMeshEngine.formatMeshSize(usableBytes)} free)."
            )
        }

        val dest = UniversalFileMeshEngine.uniqueDestFile(outputDir, "${status.baseName}-merged.gguf")
        val tmp = File(outputDir, "${dest.name}.part")
        var written = 0L
        return try {
            val buf = ByteArray(STREAM_BUFFER_BYTES)
            BufferedOutputStream(FileOutputStream(tmp), STREAM_BUFFER_BYTES).use { out ->
                for (part in partFiles) {
                    BufferedInputStream(FileInputStream(part), STREAM_BUFFER_BYTES).use { input ->
                        while (true) {
                            val read = input.read(buf)
                            if (read <= 0) break
                            out.write(buf, 0, read)
                            written += read
                            onProgress((written.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f))
                        }
                    }
                }
                out.flush()
            }
            if (!tmp.renameTo(dest)) {
                tmp.copyTo(dest, overwrite = false)
                tmp.delete()
            }
            val validHeader = GgufMetadataParser.inspect(dest).isValidGguf
            ShardMergeResult(
                success = true,
                mergedFile = dest,
                bytesWritten = written,
                message = if (validHeader) {
                    "Merged ${status.totalExpected} shards → ${dest.name} (${UniversalFileMeshEngine.formatMeshSize(written)}). Source shards kept beside. Note: if llama.cpp flags split KV headers, re-pack with gguf-split on desktop."
                } else {
                    "Stream-merged to ${dest.name}, but GGUF header verification flagged warnings."
                }
            )
        } catch (t: Throwable) {
            runCatching { tmp.delete() }
            ShardMergeResult(
                success = false,
                message = "Merge failed: ${t.message ?: t.javaClass.simpleName}"
            )
        }
    }
}
