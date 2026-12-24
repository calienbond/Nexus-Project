package com.example.data.model

data class CatalogGgufModel(
    val id: String,
    val name: String,
    val fileName: String,
    val recommendedRole: ModelRole,
    val sizeLabel: String,
    val quantization: String,
    val parameterCount: String,
    val description: String,
    val downloadUrl: String
)

object CuratedGgufCatalog {
    val models: List<CatalogGgufModel> = listOf(
        CatalogGgufModel(
            id = "qwen25-05b-main",
            name = "Qwen 2.5 0.5B Instruct",
            fileName = "qwen2.5-0.5b-instruct-q4_k_m.gguf",
            recommendedRole = ModelRole.MAIN,
            sizeLabel = "~398 MB",
            quantization = "Q4_K_M",
            parameterCount = "0.5B",
            description = "Fast, lightweight all-purpose Main GGUF ideal for phones and quick orchestration.",
            downloadUrl = "https://huggingface.co/Qwen/Qwen2.5-0.5B-Instruct-GGUF/resolve/main/qwen2.5-0.5b-instruct-q4_k_m.gguf"
        ),
        CatalogGgufModel(
            id = "qwen25-coder-05b",
            name = "Qwen 2.5 Coder 0.5B",
            fileName = "qwen2.5-coder-0.5b-instruct-q4_k_m.gguf",
            recommendedRole = ModelRole.CODER,
            sizeLabel = "~398 MB",
            quantization = "Q4_K_M",
            parameterCount = "0.5B",
            description = "Compact dedicated coding GGUF for Kotlin, HTML/CSS/JS, and rapid App Forge edits.",
            downloadUrl = "https://huggingface.co/Qwen/Qwen2.5-Coder-0.5B-Instruct-GGUF/resolve/main/qwen2.5-coder-0.5b-instruct-q4_k_m.gguf"
        ),
        CatalogGgufModel(
            id = "qwen25-coder-15b",
            name = "Qwen 2.5 Coder 1.5B",
            fileName = "qwen2.5-coder-1.5b-instruct-q4_k_m.gguf",
            recommendedRole = ModelRole.CODER,
            sizeLabel = "~1.12 GB",
            quantization = "Q4_K_M",
            parameterCount = "1.5B",
            description = "Higher-accuracy on-device Coder GGUF for multi-file Jetpack Compose and JS app synthesis.",
            downloadUrl = "https://huggingface.co/Qwen/Qwen2.5-Coder-1.5B-Instruct-GGUF/resolve/main/qwen2.5-coder-1.5b-instruct-q4_k_m.gguf"
        ),
        CatalogGgufModel(
            id = "deepseek-r1-15b",
            name = "DeepSeek-R1 Distill Qwen 1.5B",
            fileName = "DeepSeek-R1-Distill-Qwen-1.5B-Q4_K_M.gguf",
            recommendedRole = ModelRole.REASONING,
            sizeLabel = "~1.12 GB",
            quantization = "Q4_K_M",
            parameterCount = "1.5B",
            description = "Chain-of-thought Reasoning GGUF with native <think> traces for app planning and logic.",
            downloadUrl = "https://huggingface.co/bartowski/DeepSeek-R1-Distill-Qwen-1.5B-GGUF/resolve/main/DeepSeek-R1-Distill-Qwen-1.5B-Q4_K_M.gguf"
        ),
        CatalogGgufModel(
            id = "smollm2-360m",
            name = "SmolLM2 360M Instruct",
            fileName = "SmolLM2-360M-Instruct-Q4_K_M.gguf",
            recommendedRole = ModelRole.MAIN,
            sizeLabel = "~271 MB",
            quantization = "Q4_K_M",
            parameterCount = "360M",
            description = "Ultra-small handler GGUF for low-RAM devices and instant routing.",
            downloadUrl = "https://huggingface.co/bartowski/SmolLM2-360M-Instruct-GGUF/resolve/main/SmolLM2-360M-Instruct-Q4_K_M.gguf"
        ),
        CatalogGgufModel(
            id = "qwen25-3b-main",
            name = "Qwen 2.5 3B Instruct",
            fileName = "qwen2.5-3b-instruct-q4_k_m.gguf",
            recommendedRole = ModelRole.MAIN,
            sizeLabel = "~1.93 GB",
            quantization = "Q4_K_M",
            parameterCount = "3B",
            description = "Large on-device GGUF. Best on 6–12 GB RAM; on 4 GB phones DeviceAutoTuner caps ctx/threads to avoid slowdown.",
            downloadUrl = "https://huggingface.co/Qwen/Qwen2.5-3B-Instruct-GGUF/resolve/main/qwen2.5-3b-instruct-q4_k_m.gguf"
        )
    )
}
