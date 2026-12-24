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
