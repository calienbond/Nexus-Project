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

    /** ~380–430 chars (~90 tokens) — safe even inside n_ctx=512 on tight 4 GB phones running 4B GGUFs. */
    fun compactMap(role: String): String = buildString {
        appendLine(MARKER)
        appendLine("App(100% offline): Router(chat), Forge(app files), Engrams(memory), Vault(GGUFs), Deck(Hub/Globe/Resonance/PhotoLab/Math/Voice).")
        appendLine("Math: @math solve|diff|integrate|lorentz|ohm|convert|stats|base. Substrate: F=(A·C·N·H)^¼, W=e^(-Δt/τ). Trust pre-solved values; never guess math.")
        appendLine("Reason: 1)Goal 2)Verified facts/math 3)Steps/code 4)Concise grounded reply. Never emit empty text or invent sensors/peers.")
        append(roleHint(role))
    }

    /** ~820–880 chars (~195 tokens) — rich map when RAM and n_ctx have healthy headroom. */
    fun fullMap(role: String): String = buildString {
        appendLine(MARKER)
        appendLine("App Map (100% offline Android + iOS kit):")
        appendLine("- Router: GGUF chat, Pre/During/Post checks, inline math pre-solver.")
        appendLine("- Forge: local files, builds, rollback. Engrams: overlap-gated memory.")
        appendLine("- Vault: mmap GGUFs (DeviceAutoTuner adapts threads/ctx/batch to each phone).")
        appendLine("- Deck: Hub(tune), Globe(telemetry, geohash, Freedom, HMAC, KV evict), Resonance(Swarm R, LAN:47470, BFSK, .nexus.json, SAF folder, Nexus), PhotoLab, Math, Voice.")
        appendLine("Math: @math solve|diff|integrate|lorentz|ohm|convert|stats|base. F=(A·C·N·H)^¼; W=e^(-Δt/τ).")
        appendLine("Reason: 1)Goal 2)Verified facts/math 3)Plan/code 4)Concise grounded reply. Never invent sensors/peers or emit empty text.")
        append(roleHint(role))
    }

    /** Ensures a prompt starts with the Atlas without duplicating it if already present. */
    fun ensureAttached(systemPrompt: String, role: String, compact: Boolean): String {
        if (systemPrompt.contains(MARKER)) return systemPrompt
        val atlas = selectMap(role, compact)
        return if (systemPrompt.isBlank()) atlas else "$atlas\n\n$systemPrompt"
    }
}
