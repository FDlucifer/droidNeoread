package xyz.lucifer11.neoread.data.model

enum class AiChannel(val label: String, val shortCode: String) {
    CHATGPT("ChatGPT", "GPT"),
    GEMINI("Gemini", "GEM"),
    DEEPSEEK("DeepSeek", "DSK");

    companion object {
        fun fromString(value: String?): AiChannel =
            entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: CHATGPT
    }
}

enum class ChatGptAuthMode(val label: String) {
    OAUTH_SUBSCRIPTION("ChatGPT 订阅账号 (OAuth)"),
    API_KEY("OpenAI API Key");

    companion object {
        fun fromString(value: String?): ChatGptAuthMode =
            entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: OAUTH_SUBSCRIPTION
    }
}

data class ChatGptAccount(
    val authMode: ChatGptAuthMode = ChatGptAuthMode.OAUTH_SUBSCRIPTION,
    val email: String = "",
    val accountId: String = "",
    val accessToken: String = "",
    val refreshToken: String = "",
    val expiresAtMs: Long = 0L,
    val apiKey: String = "",
    val apiBaseUrl: String = "https://api.openai.com/v1",
    val selectedModel: String = DEFAULT_OAUTH_MODEL,
    val availableModels: List<String> = OAUTH_MODELS
) {
    val isConnected: Boolean
        get() = when (authMode) {
            ChatGptAuthMode.OAUTH_SUBSCRIPTION -> accessToken.isNotBlank() || refreshToken.isNotBlank()
            ChatGptAuthMode.API_KEY -> apiKey.isNotBlank()
        }

    val effectiveModels: List<String>
        get() = when {
            availableModels.isNotEmpty() -> availableModels
            authMode == ChatGptAuthMode.OAUTH_SUBSCRIPTION -> OAUTH_MODELS
            else -> API_MODELS
        }

    val statusLabel: String
        get() = when {
            !isConnected -> "未登录"
            authMode == ChatGptAuthMode.OAUTH_SUBSCRIPTION ->
                email.ifBlank { "ChatGPT OAuth 已连接" } + " · $selectedModel"
            else -> "API Key (***${apiKey.takeLast(4)}) · $selectedModel"
        }

    companion object {
        const val DEFAULT_OAUTH_MODEL = "gpt-6.1-terra"

        // Verified against live chatgpt.com/backend-api/codex/models?client_version=0.159.0 (2026-12)
        val OAUTH_MODELS = listOf(
            "gpt-6.1-terra",
            "gpt-6.1-sol",
            "gpt-6-astra",
            "gpt-6-sol",
            "gpt-6-luna",
            "gpt-5.6-sol",
            "gpt-5.6-terra",
            "gpt-5.6-luna",
            "gpt-reserve"
        )

        val API_MODELS = listOf(
            "gpt-5.4",
            "gpt-5.2",
            "gpt-5",
            "gpt-4.1",
            "gpt-4o",
            "o4-mini"
        )

        // Retired Codex OAuth models that return HTTP 400 model_not_found
        val STALE_OAUTH_MODELS = setOf("gpt-5.2", "gpt-5.1-codex", "gpt-5.1", "gpt-5", "gpt-4.1", "gpt-4o")
    }
}

data class GeminiAccount(
    val apiKey: String = "",
    val apiBaseUrl: String = "https://generativelanguage.googleapis.com/v1beta",
    val selectedModel: String = DEFAULT_MODEL,
    val availableModels: List<String> = DEFAULT_MODELS
) {
    val isConnected: Boolean
        get() = apiKey.isNotBlank()

    val statusLabel: String
        get() = if (!isConnected) "未配置 Key" else "Gemini Key (***${apiKey.takeLast(4)}) · $selectedModel"

    companion object {
        const val DEFAULT_MODEL = "gemini-3.8-flash"

        // Current official Gemini 4 / 3.8 / 3.1 / 3 / 2.5 model line (2026-12); refreshed live via API Key
        val DEFAULT_MODELS = listOf(
            "gemini-4-carbon",
            "gemini-4-neon",
            "gemini-4-hydrogen",
            "gemini-3.8-flash",
            "gemini-3.1-flash-lite",
            "gemini-3-pro-preview",
            "gemini-2.5-pro",
            "gemini-2.5-flash"
        )

        val LEGACY_DEFAULTS = setOf("gemini-2.5-pro", "gemini-2.5-flash", "gemini-2.5-flash-lite", "gemini-2.0-flash")
    }
}

data class DeepSeekAccount(
    val apiKey: String = "",
    val apiBaseUrl: String = "https://api.deepseek.com/v1",
    val selectedModel: String = DEFAULT_MODEL,
    val availableModels: List<String> = DEFAULT_MODELS
) {
    val isConnected: Boolean
        get() = apiKey.isNotBlank()

    val statusLabel: String
        get() = if (!isConnected) "未配置 Key" else "DeepSeek Key (***${apiKey.takeLast(4)}) · $selectedModel"

    companion object {
        const val DEFAULT_MODEL = "deepseek-v4-pro"

        // Verified against live api.deepseek.com/v1/models (2026-12): deepseek-flash, deepseek-v4-pro
        val DEFAULT_MODELS = listOf("deepseek-v4-pro", "deepseek-flash", "deepseek-chat", "deepseek-reasoner")
    }
}

data class ChatSession(
    val id: String,
    val documentId: String? = null,
    val title: String,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

data class ChatMessage(
    val id: String,
    val sessionId: String,
    val role: String, // "user", "assistant", "system"
    val content: String,
    val modelUsed: String = "",
    val createdAt: Long = System.currentTimeMillis()
)
