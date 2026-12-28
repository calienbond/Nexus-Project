package com.example.engine

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.UUID

/**
 * Deterministic staggered startup order to keep low-RAM devices (e.g., Galaxy A16) cool
 * and ensure Comms + unencrypted Vault are ready before optional extras spin up.
 */
enum class LoadOrderStage(val order: Int, val label: String) {
    COMMS(0, "Comms Ready"),
    VAULT_IMPORT(1, "Vault Import"),
    AUTO_TUNE(2, "Auto-Tune"),
    PRELOAD_ONE_MODEL(3, "Preload One Model"),
    ENGRAM_SHELL(4, "Engram Shell"),
    OVERSEER(5, "Overseer"),
    EXTRAS_ONE_AT_A_TIME(6, "Extras (1 at a time)")
}

/** Strictly allowlisted delta kinds that the Overseer may auto-apply. */
enum class SafeDeltaKind(val allowAutoApply: Boolean) {
    PROMPT(true),
    PROFILE(true),
    TUNE(true),
    CODE(false),
    WEIGHTS(false),
    CONSENT_FLIP(false)
}

enum class EvolutionVerdict(val label: String) {
    APPLIED("Applied"),
    SKIPPED_DISALLOWED("Blocked (Safety)"),
    SKIPPED_COOLDOWN("Cooldown"),
    SKIPPED_THERMAL("Thermal Hold"),
    SKIPPED_DUPLICATE_DIFF("Deduped Diff"),
    HOLD_MANUAL("Circuit Breaker"),
    AUTO_ROLLED_BACK("Auto-Rolled Back"),
    MANUAL_ROLLED_BACK("Rolled Back")
}

data class EvolutionPostCheck(
    val greetingOk: Boolean = true,
    val commsOk: Boolean = true,
    val thermalCool: Boolean = true
) {
    val passed: Boolean get() = greetingOk && commsOk && thermalCool
}

data class EvolutionSnapshot(
    val id: String = UUID.randomUUID().toString().take(8),
    val targetKey: String,
    val kind: SafeDeltaKind,
    val diffHash: String,
    val beforeSummary: String,
    val afterSummary: String,
    val previousValue: String,
    val newValue: String,
    val appliedAtMs: Long,
    val verdict: EvolutionVerdict,
    val note: String
)

data class LoadOrderAndEvolutionState(
    val currentStage: LoadOrderStage = LoadOrderStage.COMMS,
    val warmHoldActive: Boolean = false,
    val circuitBreakerOpen: Boolean = false,
    val circuitBreakerReason: String = "",
    val activeValues: Map<String, String> = emptyMap(),
    val lastAppliedByTargetMs: Map<String, Long> = emptyMap(),
    val revertedDiffHashes: Set<String> = emptySet(),
    val rollbackTimestampsMs: List<Long> = emptyList(),
    val snapshots: List<EvolutionSnapshot> = emptyList(),
    val statusNote: String = "Staggered load order ready · auto-apply safe PROMPT/PROFILE/TUNE only."
)

data class EvolutionApplyResult(
    val state: LoadOrderAndEvolutionState,
    val applied: Boolean,
    val snapshot: EvolutionSnapshot
)

/**
 * Pure-Kotlin Load-Order Guard & Overseer Safe Auto-Apply Engine.
 *
 * Guarantees:
 * - Only PROMPT / PROFILE / TUNE deltas can auto-apply (never code, GGUF weights, or consent flips).
 * - 10-minute cooldown per target key.
 * - Thermal hysteresis (warm enter > cool recover deadband).
 * - Diff-hash deduplication against previously reverted changes.
 * - 2-rollbacks-in-30-minutes circuit breaker halts auto-apply until the owner clears it.
 * - Hashed backup + one-tap instant rollback on every applied delta.
 */
object LoadOrderAndEvolutionEngine {

    const val COOLDOWN_MS = 600_000L          // 10 minutes
    const val ROLLBACK_WINDOW_MS = 1_800_000L // 30 minutes
    const val MAX_ROLLBACKS_IN_WINDOW = 2
    const val THERMAL_ENTER_WARM_C = 41.0f
    const val THERMAL_RECOVER_COOL_C = 37.5f
    const val MAX_SNAPSHOTS = 40

    private const val FILE_NAME = "evolution_snapshots_v1.json"

    fun advanceStage(state: LoadOrderAndEvolutionState, target: LoadOrderStage): LoadOrderAndEvolutionState {
        // Strictly monotonic step forward to avoid skipping required early stages.
        val next = if (target.order > state.currentStage.order) target else state.currentStage
        return state.copy(
            currentStage = next,
            statusNote = "Stage: ${next.label} (${next.order + 1}/${LoadOrderStage.entries.size})"
        )
    }

    fun updateThermalHysteresis(state: LoadOrderAndEvolutionState, tempC: Float): LoadOrderAndEvolutionState {
        val nextWarm = when {
            !state.warmHoldActive && tempC >= THERMAL_ENTER_WARM_C -> true
            state.warmHoldActive && tempC <= THERMAL_RECOVER_COOL_C -> false
            else -> state.warmHoldActive
        }
        return if (nextWarm == state.warmHoldActive) {
            state
        } else {
            state.copy(
                warmHoldActive = nextWarm,
                statusNote = if (nextWarm) {
                    "Thermal hold entered (${"%.1f".format(tempC)}°C >= $THERMAL_ENTER_WARM_C°C)"
                } else {
                    "Thermal hold cleared (${"%.1f".format(tempC)}°C <= $THERMAL_RECOVER_COOL_C°C)"
                }
            )
        }
    }

    fun computeDiffHash(targetKey: String, beforeValue: String, afterValue: String): String {
        val md = MessageDigest.getInstance("SHA-256")
        val raw = "$targetKey|$beforeValue|->$afterValue".toByteArray(Charsets.UTF_8)
        return md.digest(raw).joinToString("") { "%02x".format(it) }.take(16)
    }

    fun clearCircuitBreaker(state: LoadOrderAndEvolutionState): LoadOrderAndEvolutionState = state.copy(
        circuitBreakerOpen = false,
        circuitBreakerReason = "",
        rollbackTimestampsMs = emptyList(),
        statusNote = "Circuit breaker cleared by owner — safe auto-apply resumed."
    )

    fun evaluateAndApply(
        state: LoadOrderAndEvolutionState,
        targetKey: String,
        kind: SafeDeltaKind,
        proposedValue: String,
        tempC: Float,
        postCheck: EvolutionPostCheck = EvolutionPostCheck(),
        nowMs: Long = System.currentTimeMillis()
    ): EvolutionApplyResult {
        val thermalState = updateThermalHysteresis(state, tempC)
        val currentVal = thermalState.activeValues[targetKey].orEmpty()
        val diffHash = computeDiffHash(targetKey, currentVal, proposedValue)
        val beforeSummary = currentVal.ifBlank { "(default)" }.take(64)
        val afterSummary = proposedValue.take(64)

        fun recordSkip(verdict: EvolutionVerdict, reason: String): EvolutionApplyResult {
            val snap = EvolutionSnapshot(
                targetKey = targetKey,
                kind = kind,
                diffHash = diffHash,
                beforeSummary = beforeSummary,
                afterSummary = afterSummary,
                previousValue = currentVal,
                newValue = proposedValue,
                appliedAtMs = nowMs,
                verdict = verdict,
                note = reason
            )
            return EvolutionApplyResult(
                state = thermalState.copy(
                    snapshots = (thermalState.snapshots + snap).takeLast(MAX_SNAPSHOTS),
                    statusNote = reason
                ),
                applied = false,
                snapshot = snap
            )
        }

        if (!kind.allowAutoApply) {
            return recordSkip(
                EvolutionVerdict.SKIPPED_DISALLOWED,
                "Blocked ${kind.name}: only PROMPT/PROFILE/TUNE may auto-apply."
            )
        }
        if (thermalState.circuitBreakerOpen) {
            return recordSkip(
                EvolutionVerdict.HOLD_MANUAL,
                "Auto-apply paused (${thermalState.circuitBreakerReason}). Clear breaker to resume."
            )
        }
        if (thermalState.warmHoldActive) {
            return recordSkip(
                EvolutionVerdict.SKIPPED_THERMAL,
                "Thermal hold active — waiting to cool below $THERMAL_RECOVER_COOL_C°C."
            )
        }
        if (diffHash in thermalState.revertedDiffHashes) {
            return recordSkip(
                EvolutionVerdict.SKIPPED_DUPLICATE_DIFF,
                "Skipped previously reverted diff ($diffHash) for $targetKey."
            )
        }
        val lastApplied = thermalState.lastAppliedByTargetMs[targetKey]
        if (lastApplied != null && (nowMs - lastApplied) < COOLDOWN_MS) {
            val waitSec = ((COOLDOWN_MS - (nowMs - lastApplied)) / 1000L).coerceAtLeast(1L)
            return recordSkip(
                EvolutionVerdict.SKIPPED_COOLDOWN,
                "Cooldown active for $targetKey (${waitSec}s remaining)."
            )
        }

        // Apply, then run greeting/comms/heat post-check. Auto-rollback immediately on regression.
        if (!postCheck.passed) {
            val recentRollbacks = (thermalState.rollbackTimestampsMs + nowMs)
                .filter { (nowMs - it) <= ROLLBACK_WINDOW_MS }
            val tripBreaker = recentRollbacks.size >= MAX_ROLLBACKS_IN_WINDOW
            val reasons = buildList {
                if (!postCheck.greetingOk) add("greeting")
                if (!postCheck.commsOk) add("comms")
                if (!postCheck.thermalCool) add("heat")
            }.joinToString("/")
            val snap = EvolutionSnapshot(
                targetKey = targetKey,
                kind = kind,
                diffHash = diffHash,
                beforeSummary = beforeSummary,
                afterSummary = afterSummary,
                previousValue = currentVal,
                newValue = proposedValue,
                appliedAtMs = nowMs,
                verdict = EvolutionVerdict.AUTO_ROLLED_BACK,
                note = "Auto-rolled back ($reasons regression)${if (tripBreaker) " · circuit breaker tripped" else ""}"
            )
            return EvolutionApplyResult(
                state = thermalState.copy(
                    circuitBreakerOpen = tripBreaker,
                    circuitBreakerReason = if (tripBreaker) "$MAX_ROLLBACKS_IN_WINDOW rollbacks in 30m" else "",
                    revertedDiffHashes = thermalState.revertedDiffHashes + diffHash,
                    rollbackTimestampsMs = recentRollbacks,
                    snapshots = (thermalState.snapshots + snap).takeLast(MAX_SNAPSHOTS),
                    statusNote = snap.note
                ),
                applied = false,
                snapshot = snap
            )
        }

        val snap = EvolutionSnapshot(
            targetKey = targetKey,
            kind = kind,
            diffHash = diffHash,
            beforeSummary = beforeSummary,
            afterSummary = afterSummary,
            previousValue = currentVal,
            newValue = proposedValue,
            appliedAtMs = nowMs,
            verdict = EvolutionVerdict.APPLIED,
            note = "Auto-applied safe ${kind.name} delta ($diffHash) · post-check passed."
        )
        return EvolutionApplyResult(
            state = thermalState.copy(
                activeValues = thermalState.activeValues + (targetKey to proposedValue),
                lastAppliedByTargetMs = thermalState.lastAppliedByTargetMs + (targetKey to nowMs),
                snapshots = (thermalState.snapshots + snap).takeLast(MAX_SNAPSHOTS),
                statusNote = snap.note
            ),
            applied = true,
            snapshot = snap
        )
    }

    /** One-tap owner rollback restoring the exact previous value and blocking repeat of the bad diff. */
    fun rollbackSnapshot(
        state: LoadOrderAndEvolutionState,
        snapshotId: String,
        nowMs: Long = System.currentTimeMillis()
    ): LoadOrderAndEvolutionState {
        val target = state.snapshots.firstOrNull { it.id == snapshotId && it.verdict == EvolutionVerdict.APPLIED }
            ?: return state.copy(statusNote = "Snapshot $snapshotId is not rollback-eligible.")
        val restoredValues = if (target.previousValue.isEmpty()) {
            state.activeValues - target.targetKey
        } else {
            state.activeValues + (target.targetKey to target.previousValue)
        }
        val recentRollbacks = (state.rollbackTimestampsMs + nowMs)
            .filter { (nowMs - it) <= ROLLBACK_WINDOW_MS }
        val tripBreaker = recentRollbacks.size >= MAX_ROLLBACKS_IN_WINDOW
        val updatedSnaps = state.snapshots.map {
            if (it.id == snapshotId) {
                it.copy(
                    verdict = EvolutionVerdict.MANUAL_ROLLED_BACK,
                    note = "Rolled back by owner${if (tripBreaker) " · circuit breaker tripped" else ""}"
                )
            } else it
        }
        return state.copy(
            activeValues = restoredValues,
            revertedDiffHashes = state.revertedDiffHashes + target.diffHash,
            rollbackTimestampsMs = recentRollbacks,
            circuitBreakerOpen = tripBreaker,
            circuitBreakerReason = if (tripBreaker) "$MAX_ROLLBACKS_IN_WINDOW rollbacks in 30m" else state.circuitBreakerReason,
            snapshots = updatedSnaps,
            statusNote = "Rolled back ${target.targetKey} (${target.diffHash})."
        )
    }

    fun toJson(state: LoadOrderAndEvolutionState): String {
        val root = JSONObject()
        root.put("currentStage", state.currentStage.name)
        root.put("warmHoldActive", state.warmHoldActive)
        root.put("circuitBreakerOpen", state.circuitBreakerOpen)
        root.put("circuitBreakerReason", state.circuitBreakerReason)
        root.put("statusNote", state.statusNote)

        val activeObj = JSONObject()
        state.activeValues.forEach { (k, v) -> activeObj.put(k, v) }
        root.put("activeValues", activeObj)

        val cdObj = JSONObject()
        state.lastAppliedByTargetMs.forEach { (k, v) -> cdObj.put(k, v) }
        root.put("lastAppliedByTargetMs", cdObj)

        val revArr = JSONArray()
        state.revertedDiffHashes.forEach { revArr.put(it) }
        root.put("revertedDiffHashes", revArr)

        val rbArr = JSONArray()
        state.rollbackTimestampsMs.forEach { rbArr.put(it) }
        root.put("rollbackTimestampsMs", rbArr)

        val snapsArr = JSONArray()
        state.snapshots.forEach { s ->
            snapsArr.put(
                JSONObject()
                    .put("id", s.id)
                    .put("targetKey", s.targetKey)
                    .put("kind", s.kind.name)
                    .put("diffHash", s.diffHash)
                    .put("beforeSummary", s.beforeSummary)
                    .put("afterSummary", s.afterSummary)
                    .put("previousValue", s.previousValue)
                    .put("newValue", s.newValue)
                    .put("appliedAtMs", s.appliedAtMs)
                    .put("verdict", s.verdict.name)
                    .put("note", s.note)
            )
        }
        root.put("snapshots", snapsArr)
        return root.toString()
    }

    fun fromJson(json: String): LoadOrderAndEvolutionState = runCatching {
        val root = JSONObject(json)
        val stage = runCatching { LoadOrderStage.valueOf(root.optString("currentStage")) }
            .getOrDefault(LoadOrderStage.COMMS)
        val activeObj = root.optJSONObject("activeValues") ?: JSONObject()
        val active = buildMap {
            activeObj.keys().forEach { k -> put(k, activeObj.optString(k)) }
        }
        val cdObj = root.optJSONObject("lastAppliedByTargetMs") ?: JSONObject()
        val cds = buildMap {
            cdObj.keys().forEach { k -> put(k, cdObj.optLong(k)) }
        }
        val revArr = root.optJSONArray("revertedDiffHashes") ?: JSONArray()
        val revs = (0 until revArr.length()).map { revArr.optString(it) }.toSet()
        val rbArr = root.optJSONArray("rollbackTimestampsMs") ?: JSONArray()
        val rbs = (0 until rbArr.length()).map { rbArr.optLong(it) }
        val snapsArr = root.optJSONArray("snapshots") ?: JSONArray()
        val snaps = (0 until snapsArr.length()).mapNotNull { i ->
            val o = snapsArr.optJSONObject(i) ?: return@mapNotNull null
            EvolutionSnapshot(
                id = o.optString("id"),
                targetKey = o.optString("targetKey"),
                kind = runCatching { SafeDeltaKind.valueOf(o.optString("kind")) }.getOrDefault(SafeDeltaKind.TUNE),
                diffHash = o.optString("diffHash"),
                beforeSummary = o.optString("beforeSummary"),
                afterSummary = o.optString("afterSummary"),
                previousValue = o.optString("previousValue"),
                newValue = o.optString("newValue"),
                appliedAtMs = o.optLong("appliedAtMs"),
                verdict = runCatching { EvolutionVerdict.valueOf(o.optString("verdict")) }.getOrDefault(EvolutionVerdict.APPLIED),
                note = o.optString("note")
            )
        }
        LoadOrderAndEvolutionState(
            currentStage = stage,
            warmHoldActive = root.optBoolean("warmHoldActive", false),
            circuitBreakerOpen = root.optBoolean("circuitBreakerOpen", false),
            circuitBreakerReason = root.optString("circuitBreakerReason", ""),
            activeValues = active,
            lastAppliedByTargetMs = cds,
            revertedDiffHashes = revs,
            rollbackTimestampsMs = rbs,
            snapshots = snaps,
            statusNote = root.optString("statusNote", "Evolution state loaded.")
        )
    }.getOrDefault(LoadOrderAndEvolutionState())

    fun save(dir: File, state: LoadOrderAndEvolutionState): Boolean {
        val target = File(dir, FILE_NAME)
        val ok = AtomicFileStore.writeTextAtomic(target, toJson(state)).isSuccess
        if (ok) {
            val latest = state.snapshots.lastOrNull()
            if (latest != null) {
                AtomicFileStore.appendJournalEntry(
                    target,
                    "${latest.appliedAtMs}|${latest.verdict.name}|${latest.targetKey}|${latest.diffHash}"
                )
            }
        }
        return ok
    }

    fun load(dir: File): LoadOrderAndEvolutionState {
        val text = AtomicFileStore.readTextOrBackup(File(dir, FILE_NAME)) ?: return LoadOrderAndEvolutionState()
        return fromJson(text)
    }
}
