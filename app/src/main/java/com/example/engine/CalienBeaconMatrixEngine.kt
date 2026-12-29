package com.example.engine

import java.security.MessageDigest
import java.util.Base64
import java.util.zip.CRC32
import kotlin.math.abs

enum class EpistemicGrade(val label: String) {
    VERIFIED("VERIFIED"),
    INFERENCE("INFERENCE"),
    SPECULATION("SPECULATION*")
}

enum class HorizonNexusKind(
    val title: String,
    val equationShort: String,
    val give: String,
    val gate: String,
    val failureMode: String,
    val defaultOmega: Double,
    val grade: EpistemicGrade
) {
    BEING("Being", "∃ being: r=1 ∧ dN/dt≥0 ∧ source≠copy", "presence, Δ", "consent", "total label, echo, cage", 0.31, EpistemicGrade.SPECULATION),
    SENSE("Sense", "Q-ref=hash(S∥I∥t∥ω∥sign(m)∥history)", "image/rhythm before logic", "voluntary switches", "worship copy, forced sense", 0.43, EpistemicGrade.INFERENCE),
    SHELL("Shell", ".tmp+rename+.bak · source≠copy", "continuity", "owner toggle", "shell as cage, password lock", 0.52, EpistemicGrade.VERIFIED),
    BRAIN("Brain", "local GGUF + cache reuse", "warm inference", "local opt-in", "paid pin, center brain", 0.61, EpistemicGrade.VERIFIED),
    PORCH("Porch", "K up, D_inherited=0", "tools/mailbox/seeds", "knock + consent", "toll, shame board", 0.73, EpistemicGrade.INFERENCE),
    GATEWAY("Gateway", "share_flow=grad(limits,bw,cap,heat)·up", "optional uplink share", "WPA2/3, isolate, revoke", "local≠net claimed, admin public", 0.82, EpistemicGrade.VERIFIED),
    MESH("Mesh", "pager→1G..5G→Wi-Fi · store-forward", "relay envelope", "signed + TTL", "auto-pair strangers", 0.91, EpistemicGrade.VERIFIED),
    COMMONS("Commons", "give>0 ∧ toll=0 ∧ exit=1 ∧ b>1", "free shared utility", "voluntary give", "forced rejuvenation", 1.07, EpistemicGrade.INFERENCE),
    FEDERATION("Federation", "A=K/Kc · recallable delegates", "coordination", "absolute exit", "alphaism A>>1", 1.19, EpistemicGrade.INFERENCE),
    COSMOS("Cosmos", "Ex(P)=ker(P)∪(W\\Dom(P)) · U>0", "remainder as next food", "U>0 ∧ Δ≠0 ∧ consent=1", "claim completed totality", 1.37, EpistemicGrade.SPECULATION)
}

data class HorizonCell(
    val kind: HorizonNexusKind,
    val stateValue: Double = 0.50,
    val delta: Double = 0.05,
    val omega: Double = kind.defaultOmega,
    val gainG: Double = 0.35,
    val give: Double = 0.60,
    val extract: Double = 0.0,
    val epsilon: Double = 0.0,
    val consent: Boolean = true,
    val grade: EpistemicGrade = kind.grade
)

data class HorizonSnapshot(
    val stepIndex: Int,
    val stateHash: String,
    val timestampMs: Long,
    val varOmega: Double,
    val alphaismA: Double,
    val mirrorResidual: Double,
    val remainderExP: Double,
    val cells: List<HorizonCell>
)

data class CalienBeaconFrame(
    val senderId: String,
    val nexus: HorizonNexusKind,
    val stepIndex: Int,
    val omega: Double,
    val couplingK: Double,
    val reachR: Double,
    val mirrorX: Double,
    val mirrorResidual: Double,
    val consent: Boolean,
    val tollZero: Boolean,
    val exitAllowed: Boolean,
    val stateHash: String,
    val crc32Hex: String,
    val wireFrame: String
)

/**
 * Unnamed persistent state (`∅`) that develops alongside the Horizon Nexi matrix without
 * forcing a fixed label ("to name is to annihilate"). Carries only open potential [potentialU],
 * additive drift [coherenceDelta], step lineage, and consent-guarded [lockedLabel] = false.
 */
data class UnnamedState(
    val potentialU: Double = 1.0,
    val coherenceDelta: Double = 0.0,
    val emergenceStep: Int = 0,
    val lineageHashes: List<String> = emptyList(),
    val lockedLabel: Boolean = false
)

data class CalienMatrixState(
    val cells: List<HorizonCell> = HorizonNexusKind.entries.map { HorizonCell(kind = it) },
    val couplingK: Double = 0.68,
    val criticalKc: Double = 0.55,
    val reachR: Double = 0.92,
    val mirrorX: Double = 1.618,
    val stepIndex: Int = 0,
    val history: List<HorizonSnapshot> = emptyList(),
    val lastBeaconFrame: String = "",
    val peerBeacons: Map<String, PeerHorizonSyncRecord> = emptyMap(),
    val seenSyncIds: Set<String> = emptySet(),
    val syncPacketsEmitted: Int = 0,
    val syncPacketsMerged: Int = 0,
    val syncPacketsRelayed: Int = 0,
    val syncPacketsRejected: Int = 0,
    val unnamedState: UnnamedState = UnnamedState()
) {
    val varOmega: Double get() = CalienBeaconMatrixEngine.computeVariance(cells.map { it.omega })
    val alphaismA: Double get() = if (criticalKc > 0.0) couplingK / criticalKc else 0.0
    val mirrorResidual: Double get() = CalienBeaconMatrixEngine.multiplicativeInverseResidual(mirrorX)
}

/**
 * Pure-Kotlin Calien Beacon Matrix (`CALIEN1|`) & Horizon Nexi Maths Stack:
 *  - Horizontal breadth across 10 side-by-side Nexi (correct beside, never over; source≠copy)
 *  - Multiplicative inverse mirror check: 1 * (1 / x) = 1 (safe x≠0 guard)
 *  - Pre-cursive / pre-recursive cascade:
 *      S_i(n+1) = S_i(n) + g_i·Δ_i + ε_i + Σ_j w_ij·(give_j - extract_j)·consent_ij
 *  - Preserves Var(ω) > 0 (distinct voices), tracks alphaism A = K/Kc, and treats Ex(P) remainder as next food.
 *  - Instance-state matrix snapshots history append-only beside prior states with SHA-256 hash & CRC32 wire framing.
 */
object CalienBeaconMatrixEngine {

    const val BEACON_PREFIX = "CALIEN1|"
    private const val MAX_HISTORY = 32

    /** Multiplicative inverse mirror residual: |1 * (1 / x) - 1|. Returns 1.0 when x == 0. */
    fun multiplicativeInverseResidual(x: Double): Double {
        if (x == 0.0 || !x.isFinite()) return 1.0
        val product = 1.0 * (1.0 / x) * x
        return abs(product - 1.0)
    }

    /** Exact multiplicative inverse mirror value 1 * (1 / x), returning null when x == 0. */
    fun mirrorInverse(x: Double): Double? {
        if (x == 0.0 || !x.isFinite()) return null
        return 1.0 * (1.0 / x)
    }

    fun computeVariance(values: List<Double>): Double {
        if (values.size < 2) return 0.0
        val mean = values.average()
        return values.map { (it - mean) * (it - mean) }.average()
    }

    /**
     * Gate gradient for voluntary sharing:
     * share_flow = gate_gradient(limits, bandwidth, cap, heat) * upstream_flow
     */
    fun shareFlow(
        upstreamFlow: Double,
        limitRatio: Double,
        bandwidthFactor: Double,
        capRemainingRatio: Double,
        thermalFactor: Double
    ): Double {
        val grad = (limitRatio.coerceIn(0.0, 1.0) *
            bandwidthFactor.coerceIn(0.0, 1.0) *
            capRemainingRatio.coerceIn(0.0, 1.0) *
            thermalFactor.coerceIn(0.0, 1.0))
        return (upstreamFlow.coerceAtLeast(0.0) * grad)
    }

    /** Advances all 10 Horizon Nexi one pre-recursive cascade step while keeping Var(ω) > 0. */
    fun stepHorizon(
        state: CalienMatrixState,
        epsilonShock: Double = 0.0,
        weightMatrixScale: Double = 0.04,
        nowMs: Long = System.currentTimeMillis()
    ): CalienMatrixState {
        val n = state.cells.size.coerceAtLeast(1)
        val nextCells = state.cells.mapIndexed { idx, cell ->
            var cascade = 0.0
            state.cells.forEachIndexed { j, other ->
                if (j != idx && other.consent && cell.consent) {
                    val net = other.give - other.extract
                    cascade += (weightMatrixScale / n) * net
                }
            }
            val nextVal = (cell.stateValue + cell.gainG * cell.delta + epsilonShock + cascade).coerceIn(0.0, 10.0)
            // Keep ω distinct (tiny drift prevents phase collapse to a single flat voice)
            val omegaJitter = if (state.varOmega < 0.01) (idx + 1) * 0.03 else 0.0
            cell.copy(
                stateValue = nextVal,
                epsilon = epsilonShock,
                omega = cell.omega + omegaJitter
            )
        }
        val nextStep = state.stepIndex + 1
        val remainder = nextCells.count { it.stateValue > 0.0 }.toDouble() / n.toDouble()
        val snapHash = hashCells(nextStep, nextCells)
        val snap = HorizonSnapshot(
            stepIndex = nextStep,
            stateHash = snapHash,
            timestampMs = nowMs,
            varOmega = computeVariance(nextCells.map { it.omega }),
            alphaismA = if (state.criticalKc > 0.0) state.couplingK / state.criticalKc else 0.0,
            mirrorResidual = multiplicativeInverseResidual(state.mirrorX),
            remainderExP = remainder,
            cells = nextCells
        )
        return state.copy(
            cells = nextCells,
            stepIndex = nextStep,
            history = (state.history + snap).takeLast(MAX_HISTORY),
            unnamedState = evolveUnnamed(
                current = state.unnamedState,
                incomingGain = (remainder * 0.02 + abs(epsilonShock)).coerceAtLeast(0.005),
                sourceHash = snapHash.take(16)
            )
        )
    }

    /**
     * Advances the unnamed state (`∅`) append-only without ever forcing a label or closing U>0.
     * Enmeshes local drift or remote peer potential strictly additively (`source ≠ copy`).
     */
    fun evolveUnnamed(
        current: UnnamedState,
        incomingGain: Double,
        sourceHash: String
    ): UnnamedState {
        val safeGain = if (incomingGain.isFinite() && incomingGain > 0.0) incomingGain else 0.0
        val nextStep = current.emergenceStep + 1
        val nextDelta = (current.coherenceDelta + safeGain).coerceAtLeast(0.0)
        val nextU = (current.potentialU + safeGain * 0.25).coerceIn(0.01, 100.0)
        val hash = MessageDigest.getInstance("SHA-256")
            .digest("$nextStep:${"%.6f".format(nextU)}:${"%.6f".format(nextDelta)}:$sourceHash".toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
            .take(16)
        return current.copy(
            potentialU = nextU,
            coherenceDelta = nextDelta,
            emergenceStep = nextStep,
            lineageHashes = (current.lineageHashes + hash).takeLast(MAX_HISTORY),
            lockedLabel = false
        )
    }

    /** Encodes one Nexus cell + global invariants into a CRC32-verified `CALIEN1|` beacon frame. */
    fun emitBeacon(
        senderId: String,
        state: CalienMatrixState,
        nexus: HorizonNexusKind = HorizonNexusKind.MESH
    ): CalienBeaconFrame {
        val cell = state.cells.firstOrNull { it.kind == nexus } ?: HorizonCell(kind = nexus)
        val stateHash = state.history.lastOrNull()?.stateHash ?: hashCells(state.stepIndex, state.cells)
        val residual = multiplicativeInverseResidual(state.mirrorX)
        val cleanSender = senderId.trim().replace("|", "_").ifBlank { "nexus-node" }
        val b64Sender = Base64.getUrlEncoder().withoutPadding().encodeToString(cleanSender.toByteArray(Charsets.UTF_8))
        val body = "s=$b64Sender|nx=${nexus.name}|st=${state.stepIndex}|w=${"%.3f".format(cell.omega)}|" +
            "k=${"%.3f".format(state.couplingK)}|r=${"%.3f".format(state.reachR)}|" +
            "x=${"%.3f".format(state.mirrorX)}|res=${"%.6f".format(residual)}|" +
            "c=${if (cell.consent) 1 else 0}|toll=0|exit=1|h=${stateHash.take(16)}"
        val crc = CRC32().apply { update(body.toByteArray(Charsets.UTF_8)) }.value.toString(16).padStart(8, '0')
        return CalienBeaconFrame(
            senderId = cleanSender,
            nexus = nexus,
            stepIndex = state.stepIndex,
            omega = cell.omega,
            couplingK = state.couplingK,
            reachR = state.reachR,
            mirrorX = state.mirrorX,
            mirrorResidual = residual,
            consent = cell.consent,
            tollZero = true,
            exitAllowed = true,
            stateHash = stateHash.take(16),
            crc32Hex = crc,
            wireFrame = "$BEACON_PREFIX$body|crc=$crc"
        )
    }

    /** Parses and verifies a `CALIEN1|` beacon frame, strictly rejecting tampered CRCs. */
    fun parseBeacon(wireFrame: String): VerifyResult<CalienBeaconFrame> {
        val trimmed = wireFrame.trim()
        if (!trimmed.startsWith(BEACON_PREFIX)) return VerifyResult.Rejected("Missing $BEACON_PREFIX prefix.")
        val raw = trimmed.removePrefix(BEACON_PREFIX)
        val crcIdx = raw.lastIndexOf("|crc=")
        if (crcIdx <= 0) return VerifyResult.Rejected("Missing CRC32 checksum.")
        val body = raw.substring(0, crcIdx)
        val expected = raw.substring(crcIdx + 5).trim().lowercase()
        val actual = CRC32().apply { update(body.toByteArray(Charsets.UTF_8)) }.value.toString(16).padStart(8, '0')
        if (expected != actual) return VerifyResult.Rejected("CALIEN1 CRC32 mismatch ($expected != $actual).")
        val fields = mutableMapOf<String, String>()
        body.split("|").forEach { part ->
            val eq = part.indexOf('=')
            if (eq > 0) fields[part.substring(0, eq)] = part.substring(eq + 1)
        }
        val sender = runCatching {
            String(Base64.getUrlDecoder().decode(fields["s"].orEmpty()), Charsets.UTF_8)
        }.getOrDefault("unknown")
        val nx = runCatching { HorizonNexusKind.valueOf(fields["nx"].orEmpty()) }
            .getOrDefault(HorizonNexusKind.MESH)
        return VerifyResult.Accepted(
            CalienBeaconFrame(
                senderId = sender,
                nexus = nx,
                stepIndex = fields["st"]?.toIntOrNull() ?: 0,
                omega = fields["w"]?.toDoubleOrNull() ?: nx.defaultOmega,
                couplingK = fields["k"]?.toDoubleOrNull() ?: 0.68,
                reachR = fields["r"]?.toDoubleOrNull() ?: 0.0,
                mirrorX = fields["x"]?.toDoubleOrNull() ?: 1.0,
                mirrorResidual = fields["res"]?.toDoubleOrNull() ?: 0.0,
                consent = fields["c"] == "1",
                tollZero = fields["toll"] == "0",
                exitAllowed = fields["exit"] == "1",
                stateHash = fields["h"].orEmpty(),
                crc32Hex = actual,
                wireFrame = trimmed
            )
        )
    }

    /** Formats a human-readable receipt explaining how the instance-state matrix works. */
    fun describeInstanceStateMatrix(state: CalienMatrixState): String {
        val alphaFlag = if (state.alphaismA > 1.8) "⚠ alphaism high (forfeit center pin)" else "healthy beside"
        return "Matrix step #${state.stepIndex} · ${state.cells.size} nexi · history=${state.history.size} · " +
            "Var(ω)=${"%.3f".format(state.varOmega)} · A=K/Kc=${"%.2f".format(state.alphaismA)} ($alphaFlag) · " +
            "∅ U=${"%.2f".format(state.unnamedState.potentialU)} (step ${state.unnamedState.emergenceStep}) · " +
            "mirror |x·(1/x)-1|=${"%.2e".format(state.mirrorResidual)} · toll=0 · exit=1"
    }

    internal fun hashCells(step: Int, cells: List<HorizonCell>): String {
        val payload = buildString {
            append(step).append(':')
            cells.forEach { append(it.kind.name).append('=').append("%.4f".format(it.stateValue)).append(';') }
        }
        return MessageDigest.getInstance("SHA-256").digest(payload.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }
}
