package com.example.engine

data class GuidedSetupState(
    val dismissed: Boolean = false,
    val stepCommsLinked: Boolean = false,
    val stepAutoTuned: Boolean = false,
    val stepGgufChecked: Boolean = false
) {
    val completedCount: Int
        get() = listOf(stepCommsLinked, stepAutoTuned, stepGgufChecked).count { it }
    val allComplete: Boolean
        get() = stepCommsLinked && stepAutoTuned && stepGgufChecked
}

data class ShellCommandContext(
    val gatewayState: NexusConnectivityGatewayState,
    val loopState: AutonomousLoopState,
    val monitoredNodes: List<MonitoredAiNode>,
    val heldSector: HeldFootprintSectorState,
    val guidedSetup: GuidedSetupState,
    val airGapped: Boolean,
    val siteCount: Int,
    val blackboardCount: Int
)

data class ShellCommandResult(
    val command: String,
    val output: String,
    val ok: Boolean = true,
    val triggeredAction: String = ""
)

/**
 * Pure-Kotlin safe, declarative Nexus Sovereign Shell.
 * Zero Runtime.exec, zero silent DCL, zero OS command injection — purely inspects and
 * coordinates live Nexus state with instant receipts so humans and AI operators share
 * one transparent cockpit.
 */
object NexusShellEngine {

    val QUICK_COMMANDS: List<String> = listOf(
        "status",
        "gateway",
        "wake",
        "loop",
        "autotune",
        "blackboard",
        "sites",
        "help"
    )

    fun execute(rawInput: String, ctx: ShellCommandContext): ShellCommandResult {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) {
            return ShellCommandResult("", "Type 'help' for Nexus shell commands.", ok = true)
        }
        val parts = trimmed.split(Regex("\\s+"), limit = 2)
        val cmd = parts[0].lowercase()
        val arg = parts.getOrNull(1).orEmpty().trim()

        return when (cmd) {
            "help", "?" -> ShellCommandResult(
                command = trimmed,
                output = buildString {
                    appendLine("Nexus Safe Sovereign Shell (zero OS exec / zero paid APIs):")
                    appendLine("  status      — overall mesh, Air-Gap, setup & memory summary")
                    appendLine("  gateway     — Freewifi dongle & upstream decision report")
                    appendLine("  wake        — sweep dormant AI/peer nodes with NXWAKE1|")
                    appendLine("  translate X — encode X into CRC32-verified NXMAT1| matrix frame")
                    appendLine("  loop        — show Micro-AI loop math (N=3, last-2 failures)")
                    appendLine("  autotune    — run safe MTU/channel/thermal tune receipt")
                    appendLine("  blackboard  — count unlimited shared blackboard entries")
                    appendLine("  sites       — count published static .nexus.site builds")
                    appendLine("  held        — lossless tokenless Held AI Sector summary")
                    append("  clear       — clear shell transcript")
                }
            )
            "status" -> ShellCommandResult(
                command = trimmed,
                output = "Nexus v11.2.4 | AirGap=${ctx.airGapped} | Setup=${ctx.guidedSetup.completedCount}/3 | " +
                    "Peers=${ctx.gatewayState.participants.size} (${ctx.gatewayState.authorizedParticipantCount} auth) | " +
                    "BB=${ctx.blackboardCount} | Sites=${ctx.siteCount} | Held=${ctx.heldSector.entries.size} | " +
                    "Nodes=${ctx.monitoredNodes.size}"
            )
            "gateway" -> {
                val up = ctx.gatewayState.activeUpstream?.let { "${it.adapterType.label} (${if (it.hasValidatedInternet) "WAN OK" else "local only"})" } ?: "none"
                val prof = ctx.gatewayState.dongleProfile
                ShellCommandResult(
                    command = trimmed,
                    output = "Gateway=${ctx.gatewayState.gatewayIdentity} (${ctx.gatewayState.platform.label}) | " +
                        "Upstream=$up | Decision=${ctx.gatewayState.upstreamDecision.decision.label} (${ctx.gatewayState.upstreamDecision.confidenceScore}%) | " +
                        "AP=${prof.ssid} ${prof.gatewayIp}/${prof.subnetMask} ${prof.securityMode.label} | " +
                        "AdminPublic=BLOCKED PrivateDev=BLOCKED"
                )
            }
            "wake" -> ShellCommandResult(
                command = trimmed,
                output = if (ctx.airGapped) {
                    "Wake sweep blocked — Air-Gap active."
                } else {
                    "Ready to sweep ${ctx.monitoredNodes.size} node(s) with NXWAKE1| beacons."
                },
                triggeredAction = "WAKE_SWEEP"
            )
            "translate" -> {
                if (arg.isBlank()) {
                    ShellCommandResult(trimmed, "Usage: translate <text>", ok = false)
                } else {
                    val frame = StasisWakeAndMatrixEngine.encodeMatrixFrame(arg)
                    ShellCommandResult(
                        command = trimmed,
                        output = "NXMAT1 CRC=${frame.crc32Hex} tokens=${frame.semanticTokens.size}\n${frame.wireFrame}"
                    )
                }
            }
            "loop" -> {
                val m = MicroAiLoopHarnessEngine.computeMath(ctx.loopState.p1Estimate, ctx.loopState.p2Estimate, MicroAiLoopHarnessEngine.HARD_MAX_CYCLES)
                ShellCommandResult(
                    command = trimmed,
                    output = "Auto=${ctx.loopState.autoEnabled} Running=${ctx.loopState.running} Cycle=${ctx.loopState.currentCycle}/3 | " +
                        "P(pass)=${"%.0f".format(m.successProbabilityWithinN * 100)}% E[cycles]=${"%.2f".format(m.expectedCycles)} Δ=+${"%.2f".format(m.loopDelta)} | " +
                        "Ledger=${ctx.loopState.failureLedger.size}/2 | Journal=${ctx.loopState.journal.size}"
                )
            }
            "autotune" -> ShellCommandResult(
                command = trimmed,
                output = "Triggered safe dongle & thermal auto-tune sweep.",
                triggeredAction = "AUTOTUNE"
            )
            "blackboard" -> ShellCommandResult(
                command = trimmed,
                output = "Unlimited Shared Blackboard holding ${ctx.blackboardCount} active entry(s) with auto-pull."
            )
            "sites" -> ShellCommandResult(
                command = trimmed,
                output = "Published static .nexus.site builds: ${ctx.siteCount} (zero scripts, zero paywall)."
            )
            "held" -> ShellCommandResult(
                command = trimmed,
                output = "Held AI Sector: ${ctx.heldSector.entries.size} lossless item(s) · tokenless=${ctx.heldSector.tokenlessMode} · ${ctx.heldSector.lastWatchdogNote}"
            )
            "clear" -> ShellCommandResult(trimmed, "", triggeredAction = "CLEAR")
            else -> ShellCommandResult(
                command = trimmed,
                output = "Unknown command '$cmd'. Type 'help' for safe Nexus commands.",
                ok = false
            )
        }
    }
}
