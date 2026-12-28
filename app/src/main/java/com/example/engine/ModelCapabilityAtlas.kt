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

    /** ~380–420 chars — safe inside n_ctx=512–1024 on tight mobile RAM. */
    fun compactMap(role: String): String = buildString {
        appendLine(MARKER)
        appendLine("App: Router,Forge,Engrams,Vault(Profiles/Feed/FBCHK1),Mirror,Deck(Hub/Ring/Comms/Globe/Resonance/Lab/Math/Voice).")
        appendLine("Comms: LAN:47470,Dongle,Gibber,Pirate Radio,Overseer(Relay Svc,FBCP1,Wallpaper).")
        appendLine("Math: @math; F=(A·C·N·H); e^(-Δt/τ); r=R/T→1; state+Δ.")
        appendLine("Reason: Goal→Facts→Steps/code→Grounded reply.")
        append(roleHint(role))
    }

    /** Rich control & workflow map (<1050 chars) when RAM and n_ctx have healthy headroom. */
    fun fullMap(role: String): String = buildString {
        appendLine(MARKER)
        appendLine("Nexus App (offline-first, zero paid APIs):")
        appendLine("- Router: GGUF chat, @math, Pre/During/Post, Mirror(+Overseer link).")
        appendLine("- Forge: files, diffs, rollback backups. Engrams: evolving memory.")
        appendLine("- Vault: mmap GGUFs, DeviceAutoTuner, Profiles, HF Feed, FBSEED1/FBCHK1 chunks.")
        appendLine("- Deck: Hub, RingMesh(RTC/tether), Comms(Nearby/Chat/Video/Overseer/Pirate Radio/Plan), Globe(F=(A·C·N·H),e^(-Δt/τ),HMAC,KV), Resonance(Swarm R/wallpaper), PhotoLab, Math, Voice.")
        appendLine("- Overseer: Calien maths (r=R/T→1,dN/dt≥0,b>1,K/ω,2x-D,src≠copy,κ unmetered); opt-in Foreground Relay Service; FBCP1 checkpoints; wallpaper bridge.")
        appendLine("Reason: Goal→Facts/math→Code/diff→Grounded reply. Respect privacy & Mic Hard Stop.")
        append(roleHint(role))
    }

    /** Ensures a prompt starts with the Atlas without duplicating it if already present. */
    fun ensureAttached(systemPrompt: String, role: String, compact: Boolean): String {
        if (systemPrompt.contains(MARKER)) return systemPrompt
        val atlas = selectMap(role, compact)
        return if (systemPrompt.isBlank()) atlas else "$atlas\n\n$systemPrompt"
    }
}
