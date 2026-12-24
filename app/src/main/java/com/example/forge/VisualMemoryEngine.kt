package com.example.forge

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.UUID
import kotlin.math.abs
import kotlin.math.roundToInt

enum class VisualCategory(val key: String, val label: String) {
    PLANT("PLANT", "Plant / Flora"),
    HARDWARE("HARDWARE", "Wiring / Hardware"),
    LANDSCAPE("LANDSCAPE", "Terrain / Sky"),
    OBJECT("OBJECT", "Tool / Object"),
    DOCUMENT("DOCUMENT", "Page / Diagram"),
    OTHER("OTHER", "Other")
}

data class VisualSignature(
    val dHash: Long,
    val avgR: Int,
    val avgG: Int,
    val avgB: Int,
    val excessGreenIndex: Float, // (2G - R - B) / (255) botanical cue
    val edgeDensity: Float,      // 0..100 texture indicator
    val brightness: Float        // 0..255
) {
    val dominantHex: String
        get() = String.format("#%02X%02X%02X", avgR.coerceIn(0, 255), avgG.coerceIn(0, 255), avgB.coerceIn(0, 255))

    val botanicalHint: String
        get() = when {
            excessGreenIndex > 0.20f && edgeDensity > 14f -> "Strong foliage/leaf signature (high green index + fine veins/texture)"
            excessGreenIndex > 0.10f -> "Moderate green / organic tones (possible plant, moss, or stem)"
            avgR > avgG + 35 && avgR > avgB + 30 -> "Warm floral, soil, copper, or bark tones"
            avgB > avgR + 25 && avgB > avgG + 15 -> "Cool sky, water, or metallic/electronic tones"
            else -> "Neutral / mixed-tone subject"
        }
}

data class VisualSpecimen(
    val id: String,
    val label: String,
    val category: VisualCategory,
    val notes: String,
    val thumbnailPath: String,
    val signature: VisualSignature,
    val createdAtMs: Long = System.currentTimeMillis()
)

data class VisualMatch(
    val specimen: VisualSpecimen,
    val similarityPercent: Int,
    val hashDistance: Int
)

/**
 * 100% offline Visual Knowledge Library ("Teach him from your pics & identify similar ones").
 * Uses pure-Kotlin 64-bit perceptual difference hash (dHash) + RGB color distance +
 * Excess-Green botanical index (ExG) + edge density — zero cloud APIs, zero extra SDKs.
 */
object VisualMemoryEngine {

    private fun rootDir(context: Context): File =
        File(context.filesDir, "visual_library").apply { mkdirs() }

    private fun indexFile(context: Context): File =
        File(rootDir(context), "index.json")

    fun computeSignature(imagePath: String): VisualSignature? {
        val bmp = runCatching { BitmapFactory.decodeFile(imagePath) }.getOrNull() ?: return null
        return try {
            computeSignature(bmp)
        } finally {
            bmp.recycle()
        }
    }

    fun computeSignature(bitmap: Bitmap): VisualSignature {
        // 1. 9x8 grayscale grid for 64-bit dHash
        val scaled = Bitmap.createScaledBitmap(bitmap, 9, 8, true)
        var hash = 0L
        var bit = 0
        for (y in 0 until 8) {
            for (x in 0 until 8) {
                val p1 = scaled.getPixel(x, y)
                val p2 = scaled.getPixel(x + 1, y)
                val l1 = 0.299f * ((p1 shr 16) and 0xFF) + 0.587f * ((p1 shr 8) and 0xFF) + 0.114f * (p1 and 0xFF)
                val l2 = 0.299f * ((p2 shr 16) and 0xFF) + 0.587f * ((p2 shr 8) and 0xFF) + 0.114f * (p2 and 0xFF)
                if (l1 > l2) hash = hash or (1L shl bit)
                bit++
            }
        }
        scaled.recycle()

        // 2. Color, Excess-Green botanical index (ExG), and edge-density sampling
        val sx = (bitmap.width / 24).coerceAtLeast(1)
        val sy = (bitmap.height / 24).coerceAtLeast(1)
        var rSum = 0L; var gSum = 0L; var bSum = 0L
        var edgeSum = 0.0; var edgeCount = 0L; var count = 0L
        var y = 0
        while (y < bitmap.height) {
            var prevL = -1f
            var x = 0
            while (x < bitmap.width) {
                val p = bitmap.getPixel(x, y)
                val r = (p shr 16) and 0xFF
                val g = (p shr 8) and 0xFF
                val b = p and 0xFF
                rSum += r; gSum += g; bSum += b
                val l = 0.299f * r + 0.587f * g + 0.114f * b
                if (prevL >= 0f) {
                    edgeSum += abs(l - prevL)
                    edgeCount++
                }
                prevL = l
                count++
                x += sx
            }
            y += sy
        }
        val avgR = if (count > 0) (rSum / count).toInt() else 128
        val avgG = if (count > 0) (gSum / count).toInt() else 128
        val avgB = if (count > 0) (bSum / count).toInt() else 128
        val exg = ((2 * avgG) - avgR - avgB).toFloat() / 255f
        val brightness = 0.299f * avgR + 0.587f * avgG + 0.114f * avgB
        val edge = if (edgeCount > 0) (edgeSum / edgeCount).toFloat() else 0f

        return VisualSignature(hash, avgR, avgG, avgB, exg, edge, brightness)
    }

    fun findMatches(
        query: VisualSignature,
        library: List<VisualSpecimen>,
        maxResults: Int = 3
    ): List<VisualMatch> {
        return library.map { specimen ->
            val s = specimen.signature
            val dist = java.lang.Long.bitCount(query.dHash xor s.dHash)
            val hashSim = (1f - (dist / 64f)).coerceIn(0f, 1f)
            val colorDist = (abs(query.avgR - s.avgR) + abs(query.avgG - s.avgG) + abs(query.avgB - s.avgB)) / 765f
            val colorSim = (1f - colorDist).coerceIn(0f, 1f)
            val exgSim = (1f - abs(query.excessGreenIndex - s.excessGreenIndex).coerceIn(0f, 1f))
            val texSim = (1f - (abs(query.edgeDensity - s.edgeDensity) / 60f).coerceIn(0f, 1f))
            val score = (0.40f * hashSim + 0.30f * colorSim + 0.20f * exgSim + 0.10f * texSim)
            VisualMatch(
                specimen = specimen,
                similarityPercent = (score * 100f).roundToInt().coerceIn(0, 100),
                hashDistance = dist
            )
        }.sortedByDescending { it.similarityPercent }
            .take(maxResults)
    }

    suspend fun loadSpecimens(context: Context): List<VisualSpecimen> = withContext(Dispatchers.IO) {
        val f = indexFile(context)
        if (!f.exists()) return@withContext emptyList()
        runCatching {
            val arr = JSONArray(f.readText(Charsets.UTF_8))
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val sig = o.optJSONObject("signature") ?: continue
                    add(
                        VisualSpecimen(
                            id = o.optString("id"),
                            label = o.optString("label"),
                            category = VisualCategory.entries.firstOrNull { it.key == o.optString("category") } ?: VisualCategory.OTHER,
                            notes = o.optString("notes"),
                            thumbnailPath = o.optString("thumbnailPath"),
                            signature = VisualSignature(
                                dHash = sig.optLong("dHash", 0L),
                                avgR = sig.optInt("avgR", 128),
                                avgG = sig.optInt("avgG", 128),
                                avgB = sig.optInt("avgB", 128),
                                excessGreenIndex = sig.optDouble("excessGreenIndex", 0.0).toFloat(),
                                edgeDensity = sig.optDouble("edgeDensity", 0.0).toFloat(),
                                brightness = sig.optDouble("brightness", 128.0).toFloat()
                            ),
                            createdAtMs = o.optLong("createdAtMs", 0L)
                        )
                    )
                }
            }.sortedByDescending { it.createdAtMs }
        }.getOrDefault(emptyList())
    }

    suspend fun saveSpecimen(
        context: Context,
        sourceImagePath: String,
        label: String,
        category: VisualCategory,
        notes: String
    ): Result<VisualSpecimen> = withContext(Dispatchers.IO) {
        runCatching {
            val sig = computeSignature(sourceImagePath) ?: error("Could not compute visual signature")
            val id = UUID.randomUUID().toString()
            val dir = rootDir(context)
            val thumbFile = File(dir, "$id.jpg")
            val srcFile = File(sourceImagePath)
            if (srcFile.exists()) {
                val bmp = BitmapFactory.decodeFile(sourceImagePath)
                if (bmp != null) {
                    FileOutputStream(thumbFile).use { bmp.compress(Bitmap.CompressFormat.JPEG, 82, it) }
                    bmp.recycle()
                }
            }
            val specimen = VisualSpecimen(
                id = id,
                label = label.trim(),
                category = category,
                notes = notes.trim(),
                thumbnailPath = thumbFile.absolutePath,
                signature = sig
            )
            val all = loadSpecimens(context).toMutableList().apply { add(0, specimen) }
            persist(context, all)
            specimen
        }
    }

    suspend fun deleteSpecimen(context: Context, id: String) = withContext(Dispatchers.IO) {
        val current = loadSpecimens(context)
        val removed = current.firstOrNull { it.id == id }
        removed?.let { runCatching { File(it.thumbnailPath).delete() } }
        persist(context, current.filterNot { it.id == id })
    }

    private fun persist(context: Context, items: List<VisualSpecimen>) {
        val arr = JSONArray()
        items.forEach { sp ->
            val s = sp.signature
            arr.put(JSONObject().apply {
                put("id", sp.id)
                put("label", sp.label)
                put("category", sp.category.key)
                put("notes", sp.notes)
                put("thumbnailPath", sp.thumbnailPath)
                put("createdAtMs", sp.createdAtMs)
                put("signature", JSONObject().apply {
                    put("dHash", s.dHash)
                    put("avgR", s.avgR)
                    put("avgG", s.avgG)
                    put("avgB", s.avgB)
                    put("excessGreenIndex", s.excessGreenIndex.toDouble())
                    put("edgeDensity", s.edgeDensity.toDouble())
                    put("brightness", s.brightness.toDouble())
                })
            })
        }
        indexFile(context).writeText(arr.toString(2), Charsets.UTF_8)
    }

    fun formatMatchReport(queryName: String, sig: VisualSignature, matches: List<VisualMatch>): String = buildString {
        appendLine("Offline Field Analysis · $queryName")
        appendLine("Signature: ${sig.dominantHex} · ExG ${String.format(Locale.US, "%+.2f", sig.excessGreenIndex)} · Detail ${sig.edgeDensity.roundToInt()}")
        appendLine("Cue: ${sig.botanicalHint}")
        if (matches.isNotEmpty()) {
            appendLine("Closest Taught Matches:")
            matches.forEach { m ->
                appendLine("- ${m.specimen.label} (${m.specimen.category.label}): ${m.similarityPercent}% visual match — ${m.specimen.notes.ifBlank { "no notes" }}")
            }
        } else {
            append("No taught specimens yet — teach this photo below so LocalForge remembers it offline.")
        }
    }
}
