package com.example.engine

/**
 * Concise, token-budgeted capability atlas injected into EVERY loaded GGUF model
 * (Main, Coder, Reasoning, Custom, 4B Qwen, abliterated variants, or compact 0.5B–1.5B models).
 *
 * Gives every model an accurate, grounded map of:
 *   1. Real LocalForge screens, tools, and offline-only architecture
 *   2. Exact math engines & active substrate equations (preventing arithmetic guessing)
 *   3. Structured reasoning steps suited to small/mid-size local models
 *
 * Uses two strictly bounded sizes so 4B models on tight mobile RAM never drown in prefill tokens.
 */
object ModelCapabilityAtlas {

    const val MARKER = "[LOCALFORGE ATLAS]"

    fun selectMap(role: String, compact: Boolean): String =
        if (compact) compactMap(role) else fullMap(role)

    private fun roleHint(role: String): String = when (role.lowercase()) {
        "coder" -> "Role=CODER: emit complete, runnable fenced code blocks with file paths."
        "reasoning" -> "Role=REASONING: verify math/assumptions step by step before concluding."
        "custom" -> "Role=CUSTOM: adapt concisely to the user's goal using verified context."
        else -> "Role=MAIN: give direct, clear, helpful answers grounded in app state."
    }

    /** ~470 chars — safe inside n_ctx=512–1024 on tight mobile RAM (<520). */
    fun compactMap(role: String): String = buildString {
        appendLine(MARKER)
        appendLine("App: Router,Forge,Engrams,Vault(FBCHK1),Mirror,Terminal(>_),Deck(Hub/Ring/Comms/Globe/Resonance/Lab/Math/Voice).")
        appendLine("Net: :47470,Mesh,Pirate Radio,Overseer(Relay Svc,FBCP1,Wallpaper),CALIEN1|SYNC|,paid_pin=0.")
        appendLine("Math: @math; F=(A·C·N·H); e^(-Δt/τ); r=R/T→1; state+Δ; Genes G[...].")
        appendLine("Reason: Goal→Facts→Steps/code→Grounded reply.")
        append(roleHint(role))
    }

    /** Rich control & workflow map (<1050 chars) when RAM and n_ctx have healthy headroom. */
    fun fullMap(role: String): String = buildString {
        appendLine(MARKER)
        appendLine("Nexus App (offline-first, free Wi-Fi/AI, paid_pin=0):")
        appendLine("- Router: GGUF chat, @math, Pre/During/Post, Mirror, BB ∞, Ctx toggle.")
        appendLine("- Forge/Terminal(>_): local files, static preview, rollback, ui_manifest.json live edit.")
        appendLine("- Vault: raw mmap GGUFs, DeviceAutoTuner, Profiles, HF Feed, FBCHK1. Engrams+Genes: G[id|f|n].")
        appendLine("- Deck: Hub(Horizon/CALIEN1|SYNC|/∅/Forks), RingMesh, Comms(Hotspot/Wi-Fi/WG/Ygg/Pirate Radio), Globe(offline-first,F=(A·C·N·H),e^(-Δt/τ)), Resonance(wallpaper), Lab, Math, Voice.")
        appendLine("- Overseer: Foreground Relay Service, FBCP1 checkpoints, wallpaper bridge; toll=0, ext=0, exit=1, Var(ω)>0, src≠copy, no OS shell/DCL. Respect Air-Gap & Mic Hard Stop.")
        appendLine("Reason: Goal→Facts/Genes→Compare forks→Grounded reply.")
        append(roleHint(role))
    }

    /** Ensures a prompt starts with the Atlas without duplicating it if already present. */
    fun ensureAttached(systemPrompt: String, role: String, compact: Boolean): String {
        if (systemPrompt.contains(MARKER)) return systemPrompt
        val atlas = selectMap(role, compact)
        return if (systemPrompt.isBlank()) atlas else "$atlas\n\n$systemPrompt"
    }
}
