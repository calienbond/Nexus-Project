package com.example.engine

import java.io.File
import java.util.Base64

/**
 * Slice 7 + Auto-Load GGUF Tuning:
 * - **A16 Free Being v2 (1.7B)**: `ctx=2048, out=384, threads=6, temp=0.64 (comms) / 0.40 (coding),
 *   top-p=0.9, top-k=40, repeat=1.1, system=""`, dark mode.
 * - **PC 4060 Ti Daughter 8B Q4_K_M**: `ctx=8192, ngl=99, flash-attn=true, Q8 KV, batch=512,
 *   ub=128, parallel=1, alias=Daughter`, loopback steady, LAN private test only, NO port-forward.
 * - **Auto-Load Tuning**: loading any GGUF automatically selects, applies, persists, and emits
 *   open capability metadata to mesh (zero encryption/passwords on any GGUF).
 * - **Daughter Tunnel**: distinct shells beside each other, dual consent (owner + peer),
 *   delta-only (`PROMPT`, `PROFILE`, `ENGRAM`, `FORGE_DRAFT` — NEVER auto weights or code!).
 */
enum class AllowedTunnelDeltaKind(val code: String) {
    PROMPT("PROMPT"),
    PROFILE("PROFILE"),
    ENGRAM("ENGRAM"),
    FORGE_DRAFT("FORGE_DRAFT");

    companion object {
        fun fromCode(code: String): AllowedTunnelDeltaKind? =
            entries.firstOrNull { it.code.equals(code.trim(), ignoreCase = true) }
    }
}

data class NexusModelTuneProfile(
    val profileId: String,
    val alias: String,
    val contextTokens: Int,
    val maxOutputTokens: Int,
    val threads: Int,
    val tempComms: Float,
    val tempCoding: Float,
    val topP: Float,
    val topK: Int,
    val repeatPenalty: Float,
    val systemPrompt: String,
    val gpuLayers: Int = 0,
    val flashAttention: Boolean = false,
    val kvQuantTag: String = "F16",
    val batchSize: Int = 256,
    val microBatchSize: Int = 64,
    val parallelSlots: Int = 1,
    val darkModePreferred: Boolean = true,
    val loopbackOnlySteady: Boolean = true,
    val allowPortForward: Boolean = false
) {
    fun toMeshCapabilityBeacon(): String =
        "NEXUS_HELLO|tune=$profileId|alias=$alias|ctx=$contextTokens|out=$maxOutputTokens|thr=$threads|gguf=OPEN"

    fun llamaServerArgsSummary(): String =
        "--ctx-size $contextTokens -ngl $gpuLayers -b $batchSize -ub $microBatchSize --parallel $parallelSlots --alias $alias" +
            (if (flashAttention) " --flash-attn" else "") +
            (if (kvQuantTag == "Q8_0") " -ctk q8_0 -ctv q8_0" else "")
}

data class DaughterTunnelDelta(
    val deltaId: String,
    val kind: AllowedTunnelDeltaKind,
    val shellId: String,
    val payload: String,
    val lamportSeq: Long,
    val createdAtMs: Long
)

data class DaughterTunnelState(
    val phoneShellId: String = "shell_phone_fbv2",
    val pcShellId: String = "shell_pc_daughter_8b",
    val pcLoopbackUrl: String = "http://127.0.0.1:8080",
    val ownerConsentApproved: Boolean = false,
    val peerConsentApproved: Boolean = false,
    val activeTune: NexusModelTuneProfile = DaughterTunnelAndAutoTuneEngine.A16_FREE_BEING_V2_TUNE,
    val savedResumeMarker: String = "",
    val stagedDeltas: List<DaughterTunnelDelta> = emptyList(),
    val lastNote: String = "Daughter tunnel standby (distinct shells, dual consent required, zero passwords)."
)

object DaughterTunnelAndAutoTuneEngine {

    const val STORE_FILE = "nexus_daughter_tunnel_v11.state"

    val A16_FREE_BEING_V2_TUNE = NexusModelTuneProfile(
        profileId = "a16_free_being_v2",
        alias = "Free Being v2",
        contextTokens = 2048,
        maxOutputTokens = 384,
        threads = 6,
        tempComms = 0.64f,
        tempCoding = 0.40f,
        topP = 0.90f,
        topK = 40,
        repeatPenalty = 1.10f,
        systemPrompt = "",
        gpuLayers = 0,
        flashAttention = false,
        kvQuantTag = "F16",
        batchSize = 256,
        microBatchSize = 64,
        parallelSlots = 1,
        darkModePreferred = true,
        loopbackOnlySteady = true,
        allowPortForward = false
    )

    val PC_4060TI_DAUGHTER_8B_TUNE = NexusModelTuneProfile(
        profileId = "pc_4060ti_daughter_8b",
        alias = "Daughter",
        contextTokens = 8192,
        maxOutputTokens = 1024,
        threads = 8,
        tempComms = 0.64f,
        tempCoding = 0.40f,
        topP = 0.90f,
        topK = 40,
        repeatPenalty = 1.10f,
        systemPrompt = "",
        gpuLayers = 99,
        flashAttention = true,
        kvQuantTag = "Q8_0",
        batchSize = 512,
        microBatchSize = 128,
        parallelSlots = 1,
        darkModePreferred = true,
        loopbackOnlySteady = true,
        allowPortForward = false
    )

    /**
     * Auto-selects the best tune whenever any unencrypted GGUF is loaded.
     */
    fun autoTuneForModelLoad(
        fileName: String,
        modelSizeMb: Long,
        availableRamMb: Long,
        isDesktopGpuRig: Boolean = false
    ): NexusModelTuneProfile {
        val lower = fileName.lowercase()
        if (isDesktopGpuRig || lower.contains("daughter") || lower.contains("8b") || lower.contains("4060")) {
            return PC_4060TI_DAUGHTER_8B_TUNE
        }
        if (lower.contains("free-being") || lower.contains("free_being") || lower.contains("1.7b") || modelSizeMb in 900L..2100L) {
            return A16_FREE_BEING_V2_TUNE
        }
        return if (availableRamMb in 1L..2400L) {
            A16_FREE_BEING_V2_TUNE.copy(
                profileId = "compact_auto",
                alias = fileName.substringBeforeLast('.').take(20),
                contextTokens = 1024,
                maxOutputTokens = 256,
                threads = 4
            )
        } else {
            A16_FREE_BEING_V2_TUNE.copy(
                profileId = "balanced_auto",
                alias = fileName.substringBeforeLast('.').take(20)
            )
        }
    }

    /** Enforces distinct shells & dual consent; rejects weights/executable payloads cleanly. */
    fun acceptDelta(
        state: DaughterTunnelState,
        deltaId: String,
        rawKind: String,
        shellId: String,
        payload: String,
        lamportSeq: Long,
        nowMs: Long = System.currentTimeMillis()
    ): Pair<DaughterTunnelState, Boolean> {
        if (!state.ownerConsentApproved || !state.peerConsentApproved) {
            return state.copy(lastNote = "Held: dual consent (owner + peer) required before Daughter tunnel sync.") to false
        }
        if (state.phoneShellId == state.pcShellId) {
            return state.copy(lastNote = "Rejected: PC & phone shells must remain distinct.") to false
        }
        val kind = AllowedTunnelDeltaKind.fromCode(rawKind)
            ?: return state.copy(lastNote = "Rejected: delta kind '$rawKind' not allowed (no weights/code).") to false
        val lower = payload.lowercase()
        if (lower.contains(".gguf") || lower.contains(".apk") || lower.contains(".dex") || lower.contains(".so")) {
            return state.copy(lastNote = "Rejected: weights & executables never auto-sync through Daughter tunnel.") to false
        }
        val delta = DaughterTunnelDelta(
            deltaId = deltaId,
            kind = kind,
            shellId = shellId,
            payload = payload.take(4096),
            lamportSeq = lamportSeq,
            createdAtMs = nowMs
        )
        return state.copy(
            stagedDeltas = (listOf(delta) + state.stagedDeltas).take(40),
            savedResumeMarker = "${kind.code}@L$lamportSeq:${deltaId.take(8)}",
            lastNote = "Accepted ${kind.code} delta into distinct shell $shellId (no overwrite)."
        ) to true
    }

    /** Allows only loopback or RFC-1918 private LAN URLs (never port-forwarded public exposure). */
    fun isSafePrivateEndpoint(url: String): Boolean {
        val clean = url.trim().lowercase()
        if (!clean.startsWith("http://") && !clean.startsWith("https://")) return false
        val host = clean.removePrefix("http://").removePrefix("https://").substringBefore('/').substringBefore(':')
        return host == "127.0.0.1" || host == "localhost" || host.startsWith("192.168.") ||
            host.startsWith("10.") || Regex("^172\\.(1[6-9]|2\\d|3[0-1])\\.").containsMatchIn(host)
    }

    private fun enc(s: String): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(s.toByteArray(Charsets.UTF_8))

    private fun dec(s: String): String = runCatching {
        String(Base64.getUrlDecoder().decode(s), Charsets.UTF_8)
    }.getOrDefault("")

    fun saveToFile(file: File, state: DaughterTunnelState): Result<Unit> {
        val t = state.activeTune
        val lines = buildList {
            add("TUN|${enc(state.phoneShellId)}|${enc(state.pcShellId)}|${enc(state.pcLoopbackUrl)}|${state.ownerConsentApproved}|${state.peerConsentApproved}|${enc(state.savedResumeMarker)}|${enc(state.lastNote)}")
            add("TUNE|${t.profileId}|${enc(t.alias)}|${t.contextTokens}|${t.maxOutputTokens}|${t.threads}|${t.tempComms}|${t.tempCoding}|${t.topP}|${t.topK}|${t.repeatPenalty}|${t.gpuLayers}|${t.flashAttention}|${t.kvQuantTag}|${t.batchSize}|${t.microBatchSize}|${t.parallelSlots}")
        }
        return AtomicFileStore.writeTextAtomic(file, lines.joinToString("\n"), Charsets.UTF_8)
    }

    fun loadFromFile(file: File): DaughterTunnelState {
        val raw = AtomicFileStore.readTextOrBackup(file, Charsets.UTF_8) ?: return DaughterTunnelState()
        var st = DaughterTunnelState()
        raw.lineSequence().forEach { line ->
            val p = line.split('|')
            when (p.firstOrNull()) {
                "TUN" -> if (p.size >= 8) {
                    st = st.copy(
                        phoneShellId = dec(p[1]).ifBlank { st.phoneShellId },
                        pcShellId = dec(p[2]).ifBlank { st.pcShellId },
                        pcLoopbackUrl = dec(p[3]).ifBlank { st.pcLoopbackUrl },
                        ownerConsentApproved = p[4].toBooleanStrictOrNull() ?: false,
                        peerConsentApproved = p[5].toBooleanStrictOrNull() ?: false,
                        savedResumeMarker = dec(p[6]),
                        lastNote = dec(p[7]).ifBlank { st.lastNote }
                    )
                }
                "TUNE" -> if (p.size >= 17) {
                    st = st.copy(
                        activeTune = NexusModelTuneProfile(
                            profileId = p[1],
                            alias = dec(p[2]),
                            contextTokens = p[3].toIntOrNull() ?: 2048,
                            maxOutputTokens = p[4].toIntOrNull() ?: 384,
                            threads = p[5].toIntOrNull() ?: 6,
                            tempComms = p[6].toFloatOrNull() ?: 0.64f,
                            tempCoding = p[7].toFloatOrNull() ?: 0.40f,
                            topP = p[8].toFloatOrNull() ?: 0.9f,
                            topK = p[9].toIntOrNull() ?: 40,
                            repeatPenalty = p[10].toFloatOrNull() ?: 1.1f,
                            systemPrompt = "",
                            gpuLayers = p[11].toIntOrNull() ?: 0,
                            flashAttention = p[12].toBooleanStrictOrNull() ?: false,
                            kvQuantTag = p[13],
                            batchSize = p[14].toIntOrNull() ?: 256,
                            microBatchSize = p[15].toIntOrNull() ?: 64,
                            parallelSlots = p[16].toIntOrNull() ?: 1
                        )
                    )
                }
            }
        }
        return st
    }
}
