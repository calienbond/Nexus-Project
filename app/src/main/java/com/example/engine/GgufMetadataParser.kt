package com.example.engine

import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

data class GgufInspectionResult(
    val isValidGguf: Boolean,
    val version: Int = 0,
    val tensorCount: Long = 0,
    val kvCount: Long = 0,
    val architecture: String = "unknown",
    val modelName: String? = null,
    val quantization: String = "Unknown",
    val nativeContextLength: Int? = null,
    val blockCount: Int? = null,
    val embeddingLength: Int? = null,
    val headCount: Int? = null,
    val headCountKv: Int? = null,
    val ropeFreqBase: Float? = null,
    val vocabSize: Int? = null,
    val hasChatTemplate: Boolean = false,
    val tensorTypeHistogram: Map<String, Int> = emptyMap(),
    val estimatedKvCacheMbPer1k: Float? = null,
    val topCapPrecisionNote: String? = null,
    val errorMessage: String? = null
)

/**
 * Pure Kotlin binary GGUF v2/v3 header & tensor-table reader.
 * Validates the real GGUF magic bytes ("GGUF"), parses KV metadata, and optionally walks
 * the binary Tensor Info Table (without loading any weights into RAM) to report GQA ratio,
 * exact KV-cache memory cost per 1K tokens, and mixed-quantization layer profiles.
 */
object GgufMetadataParser {

    private const val GGUF_MAGIC = 0x46554747 // "GGUF" little-endian
    private const val MAX_KV_TO_SCAN = 2048
    private const val MAX_TENSORS_TO_SCAN = 4096
    private const val MAX_STRING_BYTES = 16 * 1024

    fun inspect(file: File): GgufInspectionResult = inspectInternal(file, readTensorTable = false)

    fun inspectDeep(file: File): GgufInspectionResult = inspectInternal(file, readTensorTable = true)

    private fun inspectInternal(file: File, readTensorTable: Boolean): GgufInspectionResult {
        if (!file.exists() || !file.isFile) {
            return GgufInspectionResult(false, errorMessage = "File not found")
        }
        if (file.length() < 24L) {
            return GgufInspectionResult(false, errorMessage = "File is too small to be a valid GGUF")
        }
        return try {
            DataInputStream(BufferedInputStream(FileInputStream(file), 64 * 1024)).use { input ->
                val magic = readUInt32LE(input).toInt()
                if (magic != GGUF_MAGIC) {
                    return GgufInspectionResult(
                        isValidGguf = false,
                        errorMessage = "Invalid GGUF header (missing 'GGUF' magic bytes)"
                    )
                }
                val version = readUInt32LE(input).toInt()
                if (version !in 1..4) {
                    return GgufInspectionResult(
                        isValidGguf = false,
                        version = version,
                        errorMessage = "Unsupported GGUF version $version"
                    )
                }
                val tensorCount = readUInt64LE(input)
                val rawKvCount = readUInt64LE(input)
                val kvScanLimit = if (readTensorTable) rawKvCount.coerceAtMost(MAX_KV_TO_SCAN.toLong()).toInt()
                else rawKvCount.coerceAtMost(256L).toInt()

                var arch = "llama"
                var name: String? = null
                var fileType: Int? = null
                var contextLength: Int? = null
                var blockCount: Int? = null
                var embeddingLength: Int? = null
                var headCount: Int? = null
                var headCountKv: Int? = null
                var ropeFreqBase: Float? = null
                var vocabSize: Int? = null
                var hasChatTemplate = false

                var completedAllKv = true
                for (i in 0 until kvScanLimit) {
                    val key = readGgufString(input) ?: run {
                        completedAllKv = false
                        break
                    }
                    val valueType = readUInt32LE(input).toInt()
                    if (key == "tokenizer.ggml.tokens" && valueType == 9) {
                        val elemType = readUInt32LE(input).toInt()
                        val count = readUInt64LE(input)
                        vocabSize = count.toInt()
                        skipArrayPayload(input, elemType, count)
                        continue
                    }
                    if (key == "tokenizer.chat_template") {
                        hasChatTemplate = true
                        readGgufValue(input, valueType, capture = false)
                        continue
                    }

                    val parsedValue = readGgufValue(input, valueType, capture = isInterestingKey(key))
                    when {
                        key == "general.architecture" && parsedValue is String -> arch = parsedValue
                        key == "general.name" && parsedValue is String -> name = parsedValue
                        key == "general.file_type" && parsedValue is Number -> fileType = parsedValue.toInt()
                        key.endsWith(".context_length") && parsedValue is Number -> contextLength = parsedValue.toInt()
                        key.endsWith(".block_count") && parsedValue is Number -> blockCount = parsedValue.toInt()
                        key.endsWith(".embedding_length") && parsedValue is Number -> embeddingLength = parsedValue.toInt()
                        key.endsWith(".attention.head_count") && parsedValue is Number -> headCount = parsedValue.toInt()
                        key.endsWith(".attention.head_count_kv") && parsedValue is Number -> headCountKv = parsedValue.toInt()
                        key.endsWith(".rope.freq_base") && parsedValue is Number -> ropeFreqBase = parsedValue.toFloat()
                    }
                }

                val histogram = linkedMapOf<String, Int>()
                var embdType: String? = null
                var outputType: String? = null
                var midBlockType: String? = null

                if (readTensorTable && completedAllKv && rawKvCount <= MAX_KV_TO_SCAN.toLong()) {
                    val tensorsToRead = tensorCount.coerceAtMost(MAX_TENSORS_TO_SCAN.toLong()).toInt()
                    for (t in 0 until tensorsToRead) {
                        val tensorName = readGgufString(input) ?: break
                        val nDims = readUInt32LE(input).toInt()
                        if (nDims < 0 || nDims > 16) break
                        // Skip nDims * uint64 dimensions
                        skipFully(input, nDims.toLong() * 8L)
                        val ggmlType = readUInt32LE(input).toInt()
                        // Skip uint64 data offset
                        readUInt64LE(input)

                        val typeLabel = mapGgmlTensorType(ggmlType)
                        histogram[typeLabel] = (histogram[typeLabel] ?: 0) + 1
                        when {
                            tensorName == "token_embd.weight" -> embdType = typeLabel
                            tensorName == "output.weight" -> outputType = typeLabel
                            midBlockType == null && tensorName.startsWith("blk.") && tensorName.endsWith(".weight") -> {
                                midBlockType = typeLabel
                            }
                        }
                    }
                }

                val kvCacheMbPer1k = computeKvCacheMbPer1k(
                    blockCount = blockCount,
                    embeddingLength = embeddingLength,
                    headCount = headCount,
                    headCountKv = headCountKv
                )

                val topCapNote = buildString {
                    if (embdType != null || outputType != null) {
                        append("Embd: ${embdType ?: "—"} · Head: ${outputType ?: "—"}")
                        if (midBlockType != null) append(" · Core: $midBlockType")
                    }
                }.ifBlank { null }

                val quant = fileType?.let { mapFileTypeToQuant(it) } ?: inferQuantFromFileName(file.name)
                GgufInspectionResult(
                    isValidGguf = true,
                    version = version,
                    tensorCount = tensorCount,
                    kvCount = rawKvCount,
                    architecture = arch,
                    modelName = name,
                    quantization = quant,
                    nativeContextLength = contextLength,
                    blockCount = blockCount,
                    embeddingLength = embeddingLength,
                    headCount = headCount,
                    headCountKv = headCountKv,
                    ropeFreqBase = ropeFreqBase,
                    vocabSize = vocabSize,
                    hasChatTemplate = hasChatTemplate,
                    tensorTypeHistogram = histogram,
                    estimatedKvCacheMbPer1k = kvCacheMbPer1k,
                    topCapPrecisionNote = topCapNote
                )
            }
        } catch (e: EOFException) {
            GgufInspectionResult(
                isValidGguf = true,
                quantization = inferQuantFromFileName(file.name),
                errorMessage = "Truncated metadata section"
            )
        } catch (e: Exception) {
            GgufInspectionResult(
                isValidGguf = false,
                errorMessage = e.message ?: "Failed to parse GGUF header"
            )
        }
    }

    private fun computeKvCacheMbPer1k(
        blockCount: Int?,
        embeddingLength: Int?,
        headCount: Int?,
        headCountKv: Int?
    ): Float? {
        if (blockCount == null || embeddingLength == null || headCount == null || headCount <= 0) return null
        val kvHeads = headCountKv ?: headCount
        val headDim = embeddingLength / headCount
        // FP16 KV cache: 2 (K + V) * layers * kvHeads * headDim * 2 bytes * 1024 tokens
        val bytesPer1k = 2.0 * blockCount * kvHeads * headDim * 2.0 * 1024.0
        return (bytesPer1k / (1024.0 * 1024.0)).toFloat()
    }

    private fun isInterestingKey(key: String): Boolean =
        key == "general.architecture" ||
            key == "general.name" ||
            key == "general.file_type" ||
            key.endsWith(".context_length") ||
            key.endsWith(".block_count") ||
            key.endsWith(".embedding_length") ||
            key.endsWith(".attention.head_count") ||
            key.endsWith(".attention.head_count_kv") ||
            key.endsWith(".rope.freq_base")

    private fun readGgufString(input: DataInputStream): String? {
        val len = readUInt64LE(input)
        if (len < 0 || len > 64L * 1024L * 1024L) return null
        if (len > MAX_STRING_BYTES) {
            skipFully(input, len)
            return ""
        }
        val bytes = ByteArray(len.toInt())
        input.readFully(bytes)
        return String(bytes, Charsets.UTF_8)
    }

    private fun readGgufValue(input: DataInputStream, type: Int, capture: Boolean): Any? {
        return when (type) {
            0 -> input.readUnsignedByte() // UINT8
            1 -> input.readByte().toInt() // INT8
            2 -> readUInt16LE(input) // UINT16
            3 -> readUInt16LE(input).toShort().toInt() // INT16
            4 -> readUInt32LE(input) // UINT32
            5 -> readUInt32LE(input).toInt() // INT32
            6 -> java.lang.Float.intBitsToFloat(readUInt32LE(input).toInt()) // FLOAT32
            7 -> input.readUnsignedByte() != 0 // BOOL
            8 -> {
                val len = readUInt64LE(input)
                if (len < 0 || len > 128L * 1024L * 1024L) return null
                if (!capture || len > MAX_STRING_BYTES) {
                    skipFully(input, len)
                    null
                } else {
                    val bytes = ByteArray(len.toInt())
                    input.readFully(bytes)
                    String(bytes, Charsets.UTF_8)
                }
            }
            9 -> { // ARRAY
                val elemType = readUInt32LE(input).toInt()
                val count = readUInt64LE(input)
                skipArrayPayload(input, elemType, count)
                null
            }
            10 -> readUInt64LE(input) // UINT64
            11 -> readUInt64LE(input) // INT64
            12 -> java.lang.Double.longBitsToDouble(readUInt64LE(input)) // FLOAT64
            else -> throw IllegalStateException("Unknown GGUF value type: $type")
        }
    }

    private fun skipArrayPayload(input: DataInputStream, elemType: Int, count: Long) {
        val fixedSize = fixedScalarByteSize(elemType)
        if (fixedSize > 0 && count >= 0) {
            skipFully(input, fixedSize.toLong() * count)
        } else {
            for (idx in 0L until count) {
                readGgufValue(input, elemType, capture = false)
            }
        }
    }

    private fun fixedScalarByteSize(type: Int): Int = when (type) {
        0, 1, 7 -> 1
        2, 3 -> 2
        4, 5, 6 -> 4
        10, 11, 12 -> 8
        else -> -1
    }

    private fun skipFully(input: DataInputStream, bytes: Long) {
        var remaining = bytes
        val scratch = ByteArray(4096)
        while (remaining > 0) {
            val skipped = input.skip(remaining)
            if (skipped > 0) {
                remaining -= skipped
            } else {
                val toRead = minOf(remaining, scratch.size.toLong()).toInt()
                input.readFully(scratch, 0, toRead)
                remaining -= toRead
            }
        }
    }

    private fun readUInt16LE(input: DataInputStream): Int {
        val b = ByteArray(2)
        input.readFully(b)
        return ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN).short.toInt() and 0xFFFF
    }

    private fun readUInt32LE(input: DataInputStream): Long {
        val b = ByteArray(4)
        input.readFully(b)
        return ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xFFFFFFFFL
    }

    private fun readUInt64LE(input: DataInputStream): Long {
        val b = ByteArray(8)
        input.readFully(b)
        return ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN).long
    }

    fun inferQuantFromFileName(name: String): String {
        val upper = name.uppercase()
        val known = listOf(
            "Q2_K", "Q3_K_S", "Q3_K_M", "Q3_K_L",
            "Q4_0", "Q4_1", "Q4_K_S", "Q4_K_M",
            "Q5_0", "Q5_1", "Q5_K_S", "Q5_K_M",
            "Q6_K", "Q8_0", "IQ4_XS", "IQ3_XXS", "F16", "BF16"
        )
        return known.firstOrNull { upper.contains(it) } ?: "GGUF"
    }

    private fun mapGgmlTensorType(type: Int): String = when (type) {
        0 -> "F32"
        1 -> "F16"
        2 -> "Q4_0"
        3 -> "Q4_1"
        6 -> "Q5_0"
        7 -> "Q5_1"
        8 -> "Q8_0"
        9 -> "Q8_1"
        10 -> "Q2_K"
        11 -> "Q3_K"
        12 -> "Q4_K"
        13 -> "Q5_K"
        14 -> "Q6_K"
        15 -> "Q8_K"
        16 -> "IQ2_XXS"
        17 -> "IQ2_XS"
        18 -> "IQ3_XXS"
        19 -> "IQ1_S"
        20 -> "IQ4_NL"
        21 -> "IQ3_S"
        22 -> "IQ2_S"
        23 -> "IQ4_XS"
        29 -> "IQ1_M"
        30 -> "BF16"
        else -> "GGML-$type"
    }

    private fun mapFileTypeToQuant(fileType: Int): String = when (fileType) {
        0 -> "F32"
        1 -> "F16"
        2 -> "Q4_0"
        3 -> "Q4_1"
        7 -> "Q8_0"
        8 -> "Q5_0"
        9 -> "Q5_1"
        10 -> "Q2_K"
        11 -> "Q3_K_S"
        12 -> "Q3_K_M"
        13 -> "Q3_K_L"
        14 -> "Q4_K_S"
        15 -> "Q4_K_M"
        16 -> "Q5_K_S"
        17 -> "Q5_K_M"
        18 -> "Q6_K"
        23 -> "IQ4_XS"
        32 -> "BF16"
        else -> "Type-$fileType"
    }
}
