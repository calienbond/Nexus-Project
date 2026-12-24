package com.example.data.model

enum class ModelRole(
    val key: String,
    val label: String,
    val commandPrefix: String,
    val shortDescription: String,
    val defaultSystemPrompt: String
) {
    MAIN(
        key = "MAIN",
        label = "Main",
        commandPrefix = "@main",
        shortDescription = "General assistant, summaries, and orchestration",
        defaultSystemPrompt = "You are LocalForge Main, a concise, helpful on-device AI assistant running locally via GGUF. Give clear, direct answers."
    ),
    CODER(
        key = "CODER",
        label = "Coder",
        commandPrefix = "@coder",
        shortDescription = "App architecture, Kotlin/Compose, HTML/JS & debugging",
        defaultSystemPrompt = "You are LocalForge Coder, an expert software engineer running locally. Write clean, complete, production-ready code. When outputting project files, format each fenced code block with the target path on the fence line like ```kotlin:app/src/main/java/com/app/MainActivity.kt or ```html:index.html."
    ),
    REASONING(
        key = "REASONING",
        label = "Reasoning",
        commandPrefix = "@reason",
        shortDescription = "Step-by-step logic, planning, algorithms & review",
        defaultSystemPrompt = "You are LocalForge Reasoning, an analytical problem solver running locally. Think carefully step-by-step inside <think>...</think> tags before giving a structured, verified final answer or architectural plan."
    ),
    CUSTOM(
        key = "CUSTOM",
        label = "Custom",
        commandPrefix = "@custom",
        shortDescription = "Dedicated user-defined GGUF specialist slot",
        defaultSystemPrompt = "You are a specialized on-device GGUF assistant running inside LocalForge."
    );

    companion object {
        fun fromKey(key: String): ModelRole =
            entries.firstOrNull { it.key.equals(key, ignoreCase = true) } ?: CUSTOM
    }
}

enum class RoutingMode(val label: String, val badge: String) {
    AUTO("Auto Route", "AUTO"),
    NCM_LOOP("NCM Loop ↻", "NCM"),
    MAIN("Main GGUF", "MAIN"),
    CODER("Coder GGUF", "CODER"),
    REASONING("Reasoning GGUF", "REASON"),
    PIPELINE("Reason → Code", "CHAIN")
}

enum class ProjectTarget(val key: String, val label: String, val subtitle: String) {
    WEB_APP(
        key = "WEB_APP",
        label = "Live Web App",
        subtitle = "HTML + CSS + JS with instant in-app live preview & ZIP export"
    ),
    ANDROID_COMPOSE(
        key = "ANDROID_COMPOSE",
        label = "Android App (APK Project)",
        subtitle = "Kotlin + Jetpack Compose Gradle project + GitHub Actions APK workflow"
    );

    companion object {
        fun fromKey(key: String): ProjectTarget =
            entries.firstOrNull { it.key == key } ?: WEB_APP
    }
}
