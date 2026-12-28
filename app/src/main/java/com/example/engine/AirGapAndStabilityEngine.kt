package com.example.engine

import java.io.File
import kotlin.math.min
import kotlin.math.pow
import kotlin.random.Random

/**
 * Pure-Kotlin One-Tap Air-Gap Sanctuary + Multipath Fabric Stability Engine:
 * - **Air-Gap Mode**: immediately halts all sockets/radios/external fetches/watchdog pulses
 *   while keeping local unencrypted GGUFs, chat, engrams, offline math, and file/QR exports
 *   100% functional. Exiting restores ONLY previously opted-in paired links (zero passwords!).
 * - **Stability Hardening**: per-fabric exponential backoff with jitter, half-open circuit
 *   breakers, and link-flap hysteresis so noisy home routers never drain battery or drop state.
 * - **Multipath Failover**: routes eligible traffic across healthy independent fabrics
 *   (`LAN_47470 -> WIFI_47801 -> STORE_FORWARD -> ACOUSTIC_BFSK -> FILE_QR`).
 */
enum class BreakerState(val label: String) {
    CLOSED("Healthy"),
    OPEN("Cooling Off"),
    HALF_OPEN("Probing")
}

data class FabricLinkStability(
    val fabricId: String,
    val consecutiveFailures: Int = 0,
    val consecutiveSuccesses: Int = 0,
    val breakerState: BreakerState = BreakerState.CLOSED,
    val nextRetryAtMs: Long = 0L,
    val emaLatencyMs: Float = 0f,
    val totalSuccesses: Int = 0,
    val totalFailures: Int = 0
)

data class AirGapSnapshot(
    val airGapped: Boolean = false,
    val enteredAtMs: Long = 0L,
    val savedLanEnabled: Boolean = false,
    val savedWifi47801Enabled: Boolean = false,
    val savedPortal47880Enabled: Boolean = false,
    val savedRadioBroadcastEnabled: Boolean = false,
    val savedMicEnabled: Boolean = false,
    val note: String = "Online/mesh links follow your independent opt-in switches."
)

data class SelfCheckReceipt(
    val passed: Boolean,
    val checks: List<Pair<String, Boolean>>,
    val timestampMs: Long,
    val summary: String
)

data class AirGapAndStabilityState(
    val airGap: AirGapSnapshot = AirGapSnapshot(),
    val links: Map<String, FabricLinkStability> = emptyMap(),
    val lastCalmPulseMs: Long = 0L,
    val lastSelfCheck: SelfCheckReceipt? = null
)

object AirGapAndStabilityEngine {

    const val STORE_FILE = "nexus_airgap_stability_v11.state"
    const val BASE_BACKOFF_MS = 1_500L
    const val MAX_BACKOFF_MS = 60_000L
    const val BREAKER_FAIL_THRESHOLD = 3
    const val HYSTERESIS_RECOVERY_THRESHOLD = 2
    const val CALM_PULSE_INTERVAL_MS = 300_000L // 5 min calm watchdog sync pulse

    val FAILOVER_ORDER = listOf(
        "lan_47470",
        "wifi_47801",
        "store_forward",
        "acoustic_bfsk",
        "file_qr"
    )

    fun enterAirGap(
        state: AirGapAndStabilityState,
        lanRunning: Boolean,
        wifi47801Running: Boolean,
        portal47880Running: Boolean,
        radioBroadcastEnabled: Boolean,
        micEnabled: Boolean,
        nowMs: Long = System.currentTimeMillis()
    ): AirGapAndStabilityState = state.copy(
        airGap = AirGapSnapshot(
            airGapped = true,
            enteredAtMs = nowMs,
            savedLanEnabled = lanRunning,
            savedWifi47801Enabled = wifi47801Running,
            savedPortal47880Enabled = portal47880Running,
            savedRadioBroadcastEnabled = radioBroadcastEnabled,
            savedMicEnabled = micEnabled,
            note = "AIR-GAPPED — all sockets, radios, web fetches & pulses stopped. Local GGUFs & exports stay live."
        )
    )

    fun exitAirGap(state: AirGapAndStabilityState): Pair<AirGapAndStabilityState, AirGapSnapshot> {
        val toRestore = state.airGap
        val next = state.copy(
            airGap = AirGapSnapshot(
                airGapped = false,
                note = "Exited Air-Gap — resuming previously opted-in paired links (zero passwords)."
            )
        )
        return next to toRestore
    }

    /** True only when not air-gapped, not battery-saver locked, and 5 minutes have elapsed. */
    fun isCalmPulseDue(
        state: AirGapAndStabilityState,
        powerMode: PowerPrivacyMode,
        thermalLevel: String,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        if (state.airGap.airGapped) return false
        if (powerMode == PowerPrivacyMode.BATTERY_PRIVACY) return false
        if (thermalLevel.equals("HOT", ignoreCase = true) || thermalLevel.equals("CRITICAL", ignoreCase = true)) return false
        return state.lastCalmPulseMs == 0L || (nowMs - state.lastCalmPulseMs) >= CALM_PULSE_INTERVAL_MS
    }

    fun markCalmPulse(state: AirGapAndStabilityState, nowMs: Long = System.currentTimeMillis()): AirGapAndStabilityState =
        state.copy(lastCalmPulseMs = nowMs)

    /** Exponential backoff with bounded jitter (`0.8..1.2x`). */
    fun computeBackoffMs(consecutiveFailures: Int, jitterFraction: Double = Random.nextDouble(-0.2, 0.2)): Long {
        val exp = (BASE_BACKOFF_MS * 2.0.pow((consecutiveFailures - 1).coerceIn(0, 6))).toLong()
        val capped = min(exp, MAX_BACKOFF_MS)
        val jittered = (capped * (1.0 + jitterFraction.coerceIn(-0.2, 0.2))).toLong()
        return jittered.coerceIn(BASE_BACKOFF_MS / 2, MAX_BACKOFF_MS)
    }

    fun recordLinkSuccess(
        state: AirGapAndStabilityState,
        fabricId: String,
        latencyMs: Long
    ): AirGapAndStabilityState {
        val cur = state.links[fabricId] ?: FabricLinkStability(fabricId)
        val nextSuccessStreak = cur.consecutiveSuccesses + 1
        val nextBreaker = when (cur.breakerState) {
            BreakerState.OPEN, BreakerState.HALF_OPEN ->
                if (nextSuccessStreak >= HYSTERESIS_RECOVERY_THRESHOLD) BreakerState.CLOSED else BreakerState.HALF_OPEN
            BreakerState.CLOSED -> BreakerState.CLOSED
        }
        val nextEma = if (cur.emaLatencyMs <= 0f) latencyMs.toFloat() else cur.emaLatencyMs * 0.7f + latencyMs * 0.3f
        val updated = cur.copy(
            consecutiveFailures = 0,
            consecutiveSuccesses = nextSuccessStreak,
            breakerState = nextBreaker,
            nextRetryAtMs = 0L,
            emaLatencyMs = nextEma,
            totalSuccesses = cur.totalSuccesses + 1
        )
        return state.copy(links = state.links + (fabricId to updated))
    }

    fun recordLinkFailure(
        state: AirGapAndStabilityState,
        fabricId: String,
        nowMs: Long = System.currentTimeMillis(),
        jitterFraction: Double = Random.nextDouble(-0.2, 0.2)
    ): AirGapAndStabilityState {
        val cur = state.links[fabricId] ?: FabricLinkStability(fabricId)
        val fails = cur.consecutiveFailures + 1
        val openBreaker = fails >= BREAKER_FAIL_THRESHOLD || cur.breakerState == BreakerState.HALF_OPEN
        val backoff = computeBackoffMs(fails, jitterFraction)
        val updated = cur.copy(
            consecutiveFailures = fails,
            consecutiveSuccesses = 0,
            breakerState = if (openBreaker) BreakerState.OPEN else BreakerState.CLOSED,
            nextRetryAtMs = nowMs + backoff,
            totalFailures = cur.totalFailures + 1
        )
        return state.copy(links = state.links + (fabricId to updated))
    }

    fun canAttemptLink(
        state: AirGapAndStabilityState,
        fabricId: String,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        if (state.airGap.airGapped) return false
        val link = state.links[fabricId] ?: return true
        return when (link.breakerState) {
            BreakerState.CLOSED, BreakerState.HALF_OPEN -> true
            BreakerState.OPEN -> nowMs >= link.nextRetryAtMs
        }
    }

    /** Picks the healthiest available fabric along the multipath failover ladder. */
    fun pickBestFailoverFabric(
        state: AirGapAndStabilityState,
        availableFabrics: Set<String>,
        nowMs: Long = System.currentTimeMillis()
    ): String {
        if (state.airGap.airGapped) return "local_only"
        for (id in FAILOVER_ORDER) {
            if (id in availableFabrics && canAttemptLink(state, id, nowMs)) return id
        }
        return "file_qr"
    }

    /** Fast local self-check receipt verifying core Anti-Cage invariants (zero network calls). */
    fun runLocalSelfCheck(
        tempDir: File,
        nowMs: Long = System.currentTimeMillis()
    ): SelfCheckReceipt {
        val atomicOk = runCatching {
            val f = File(tempDir, ".nexus_selfcheck.tmp")
            val w = AtomicFileStore.writeTextAtomic(f, "ok:$nowMs", Charsets.UTF_8).isSuccess
            val r = AtomicFileStore.readTextOrBackup(f, Charsets.UTF_8) == "ok:$nowMs"
            f.delete()
            AtomicFileStore.backupFileFor(f).delete()
            w && r
        }.getOrDefault(false)

        val ggufOpenOk = MeshAutoCipherEngine.wrapOutbound("FBCHK1|test|0|hash", "") is MeshAutoCipherEngine.WrapResult.OpenMetadata &&
            MeshAutoCipherEngine.wrapOutbound("FBSEED1|test|hash", "") is MeshAutoCipherEngine.WrapResult.OpenMetadata

        val privateRefusedUnkeyedOk = MeshAutoCipherEngine.wrapOutbound("FBOV1|private|msg", "") is MeshAutoCipherEngine.WrapResult.RefusedUnkeyed

        val autoCodecOk = runCatching {
            val a = MeshIdentityEngine.generateIdentity(nowMs)
            val b = MeshIdentityEngine.generateIdentity(nowMs + 1)
            val skA = WatchdogAutoCodecEngine.deriveEcdhSessionKey(a, b.publicKeyB64)
            val skB = WatchdogAutoCodecEngine.deriveEcdhSessionKey(b, a.publicKeyB64)
            !skA.isNullOrBlank() && skA == skB
        }.getOrDefault(false)

        val airGapOk = runCatching {
            val entered = enterAirGap(AirGapAndStabilityState(), true, true, true, true, true, nowMs)
            entered.airGap.airGapped && !canAttemptLink(entered, "lan_47470", nowMs)
        }.getOrDefault(false)

        val checks = listOf(
            "Atomic store + backup" to atomicOk,
            "GGUFs stay unencrypted" to ggufOpenOk,
            "Unkeyed private refused" to privateRefusedUnkeyedOk,
            "Passwordless ECDH match" to autoCodecOk,
            "Air-Gap isolates links" to airGapOk
        )
        val allPassed = checks.all { it.second }
        return SelfCheckReceipt(
            passed = allPassed,
            checks = checks,
            timestampMs = nowMs,
            summary = if (allPassed) "All 5 local checks passed." else "Check failed: ${checks.filterNot { it.second }.joinToString { it.first }}"
        )
    }

    fun saveToFile(file: File, state: AirGapAndStabilityState): Result<Unit> {
        val ag = state.airGap
        val raw = "AG|${ag.airGapped}|${ag.enteredAtMs}|${ag.savedLanEnabled}|${ag.savedWifi47801Enabled}|${ag.savedPortal47880Enabled}|${ag.savedRadioBroadcastEnabled}|${ag.savedMicEnabled}|${state.lastCalmPulseMs}"
        return AtomicFileStore.writeTextAtomic(file, raw, Charsets.UTF_8)
    }

    fun loadFromFile(file: File): AirGapAndStabilityState {
        val raw = AtomicFileStore.readTextOrBackup(file, Charsets.UTF_8) ?: return AirGapAndStabilityState()
        val p = raw.split('|')
        if (p.size < 9 || p[0] != "AG") return AirGapAndStabilityState()
        val ag = AirGapSnapshot(
            airGapped = p[1].toBooleanStrictOrNull() ?: false,
            enteredAtMs = p[2].toLongOrNull() ?: 0L,
            savedLanEnabled = p[3].toBooleanStrictOrNull() ?: false,
            savedWifi47801Enabled = p[4].toBooleanStrictOrNull() ?: false,
            savedPortal47880Enabled = p[5].toBooleanStrictOrNull() ?: false,
            savedRadioBroadcastEnabled = p[6].toBooleanStrictOrNull() ?: false,
            savedMicEnabled = p[7].toBooleanStrictOrNull() ?: false,
            note = if (p[1].toBooleanStrictOrNull() == true) {
                "AIR-GAPPED — restored local-only sanctuary."
            } else {
                "Online/mesh links follow your independent opt-in switches."
            }
        )
        return AirGapAndStabilityState(airGap = ag, lastCalmPulseMs = p[8].toLongOrNull() ?: 0L)
    }
}
