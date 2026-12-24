package com.example.engine

/**
 * Pure-Kotlin codec & transcript builder for live in-call captions relayed
 * over the existing WebRTC DataChannel (`nexus-mesh-data`).
 * Uses a lightweight `[CAP]:<speaker>|<text>` prefix so older plain-text
 * peers still display captions readably without breaking compatibility.
 */
data class CallCaptionLine(
    val id: String,
    val speaker: String,
    val text: String,
    val fromLocal: Boolean,
    val timestampMs: Long
)

object CallCaptionRelay {
    const val CAPTION_PREFIX = "[CAP]:"

    fun encode(speaker: String, rawText: String): String {
        val cleanSpeaker = speaker.trim().replace("|", "/").take(28).ifBlank { "Node" }
        val cleanText = rawText.trim().replace("\n", " ").take(240)
        return "$CAPTION_PREFIX$cleanSpeaker|$cleanText"
    }

    fun isCaptionFrame(body: String): Boolean = body.startsWith(CAPTION_PREFIX)

    fun decode(msg: RtcDataMessage): CallCaptionLine? {
        if (!isCaptionFrame(msg.body)) return null
        val payload = msg.body.removePrefix(CAPTION_PREFIX)
        val sep = payload.indexOf('|')
        val (speaker, text) = if (sep > 0) {
            payload.substring(0, sep).trim() to payload.substring(sep + 1).trim()
        } else {
            msg.senderLabel to payload.trim()
        }
        if (text.isBlank()) return null
        return CallCaptionLine(
            id = msg.id,
            speaker = speaker.ifBlank { msg.senderLabel },
            text = text,
            fromLocal = msg.fromLocal,
            timestampMs = msg.timestampMs
        )
    }

    fun extractCaptions(messages: List<RtcDataMessage>, maxLines: Int = 40): List<CallCaptionLine> =
        messages.mapNotNull(::decode).takeLast(maxLines)

    fun formatTranscriptForAi(captions: List<CallCaptionLine>): String = buildString {
        appendLine("Live P2P Call Caption Transcript (${captions.size} lines):")
        captions.forEach { c ->
            val tag = if (c.fromLocal) "You" else c.speaker
            appendLine("- $tag: ${c.text}")
        }
    }.trim()
}
