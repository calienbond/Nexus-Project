package com.example.engine

/**
 * Real event-driven emergent speech policy engine.
 * Monitors actual sensor spikes, Phase Swarm lock transitions, thermal warnings, and relay arrivals
 * and produces concise spoken lines when the user enables Emergent Speak.
 */
data class EmergentSpeakConfig(
    val enabled: Boolean = false,
    val speakOnSensorSpike: Boolean = true,
    val speakOnSwarmLock: Boolean = true,
    val speakOnRelayArrival: Boolean = true,
    val speakOnThermalShift: Boolean = true,
    val speakOnHarnessEvents: Boolean = true,
    val speakOnCommsEvents: Boolean = true,
    val pushNotificationsEnabled: Boolean = true,
    val lastSpokenLine: String = "Standby — toggle Emergent Speak to voice real state transitions.",
    val lastSpokenAtMs: Long = 0L
)

object EmergentSpeechDirector {
    private const val MIN_COOLDOWN_MS = 10_000L

    fun maybeTrigger(
        config: EmergentSpeakConfig,
        eventKind: String,
        message: String,
        nowMs: Long = System.currentTimeMillis()
    ): String? {
        if (!config.enabled) return null
        if (nowMs - config.lastSpokenAtMs < MIN_COOLDOWN_MS) return null
        val allowed = when (eventKind) {
            "sensor" -> config.speakOnSensorSpike
            "swarm" -> config.speakOnSwarmLock
            "relay" -> config.speakOnRelayArrival
            "thermal" -> config.speakOnThermalShift
            "harness" -> config.speakOnHarnessEvents
            "comms" -> config.speakOnCommsEvents
            else -> true
        }
        return if (allowed) message.trim().take(220) else null
    }
}

enum class SpeechSource(val label: String) {
    AI_REPLY("AI Reply"),
    OVERSEER_EMERGENT("Overseer"),
    LOCAL_GGUF_EMERGENT("Local GGUF"),
    SYSTEM_UPDATE("Update")
}

data class QueuedSpeechItem(
    val id: String,
    val source: SpeechSource,
    val text: String,
    val createdAtMs: Long,
    val isEmergentUpdate: Boolean = false
)

/**
 * Non-destructive Speech & Emergent Update Queue.
 * Guarantees emergent Overseer / local-GGUF spoken updates interleave beside queued AI replies
 * via FIFO QUEUE_ADD semantics — never canceling or flushing pending replies.
 */
class EmergentSpeechAndUpdateQueue(private val maxDepth: Int = 64) {
    private val queue = ArrayDeque<QueuedSpeechItem>()
    private var seq = 0L

    @Synchronized
    fun enqueue(
        source: SpeechSource,
        text: String,
        nowMs: Long = System.currentTimeMillis(),
        isEmergentUpdate: Boolean = (source == SpeechSource.OVERSEER_EMERGENT || source == SpeechSource.LOCAL_GGUF_EMERGENT)
    ): QueuedSpeechItem? {
        val clean = text.trim()
        if (clean.isEmpty()) return null
        val item = QueuedSpeechItem(
            id = "spk_${++seq}",
            source = source,
            text = clean,
            createdAtMs = nowMs,
            isEmergentUpdate = isEmergentUpdate
        )
        // Only trim oldest non-AI-reply if extreme backlog; NEVER drop queued AI replies!
        if (queue.size >= maxDepth) {
            val dropIdx = queue.indexOfFirst { it.source != SpeechSource.AI_REPLY }
            if (dropIdx >= 0) queue.removeAt(dropIdx)
        }
        queue.addLast(item)
        return item
    }

    @Synchronized
    fun pollNext(): QueuedSpeechItem? = if (queue.isEmpty()) null else queue.removeFirst()

    @Synchronized
    fun snapshot(): List<QueuedSpeechItem> = queue.toList()

    @Synchronized
    fun size(): Int = queue.size

    @Synchronized
    fun clearAll() {
        queue.clear()
    }
}

