package xyz.lucifer11.neoread.data.prefs

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import xyz.lucifer11.neoread.data.model.AiChannel
import xyz.lucifer11.neoread.data.model.ChatGptAccount
import xyz.lucifer11.neoread.data.model.ChatGptAuthMode
import xyz.lucifer11.neoread.data.model.DeepSeekAccount
import xyz.lucifer11.neoread.data.model.GeminiAccount
import xyz.lucifer11.neoread.data.model.ReadingViewMode
import xyz.lucifer11.neoread.data.model.StorageMode

enum class ReaderThemeId(val label: String, val isDark: Boolean) {
    CYBER_DARK("0xFD 赛博暗红", true),
    OLED_VOID("OLED 极夜纯黑", true),
    AMBER_TERMINAL("琥珀护眼终端", true),
    SEPIA_PAPER("羊皮纸护眼", false),
    DAYLIGHT("日间高对比", false);

    companion object {
        fun fromString(value: String?): ReaderThemeId =
            entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: CYBER_DARK
    }
}

enum class ReaderFontFamily(val label: String) {
    SANS("清晰无衬线"),
    SERIF("出版级衬线"),
    MONO("极客等宽");

    companion object {
        fun fromString(value: String?): ReaderFontFamily =
            entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: SANS
    }
}

enum class TranslationEngineMode(val label: String) {
    AI_PROVIDER("付费 AI 精翻 (ChatGPT/Gemini/DeepSeek)"),
    FREE_WEB("免费直连翻译 (免登录备用)");

    companion object {
        fun fromString(value: String?): TranslationEngineMode =
            entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: AI_PROVIDER
    }
}

data class ReaderSettings(
    val themeId: ReaderThemeId = ReaderThemeId.CYBER_DARK,
    val fontSizeSp: Int = 18,
    val fontWeight: Int = 450,
    val lineHeightMultiplier: Float = 1.8f,
    val letterSpacingEm: Float = 0.02f,
    val marginHorizontalDp: Int = 18,
    val fontFamily: ReaderFontFamily = ReaderFontFamily.SANS,
    val pdfNightFilter: Boolean = true,
    val pdfAutoCropMargins: Boolean = true,
    val volumeKeyPaging: Boolean = true,
    val gargantuaAmbientEnabled: Boolean = true,
    val crtEffectEnabled: Boolean = true,
    val defaultViewMode: ReadingViewMode = ReadingViewMode.ORIGINAL,
    val translationTargetLang: String = "zh-CN",
    val translationEngine: TranslationEngineMode = TranslationEngineMode.AI_PROVIDER,
    val importStorageMode: StorageMode = StorageMode.VAULT_COPY,
    // Native 3-Channel AI Integration: ChatGPT, Gemini, DeepSeek
    val activeAiChannel: AiChannel = AiChannel.CHATGPT,
    val chatGpt: ChatGptAccount = ChatGptAccount(),
    val gemini: GeminiAccount = GeminiAccount(),
    val deepSeek: DeepSeekAccount = DeepSeekAccount(),
    val httpProxyHost: String = "",
    val httpProxyPort: Int = 0
) {
    val activeChannelConnected: Boolean
        get() = when (activeAiChannel) {
            AiChannel.CHATGPT -> chatGpt.isConnected
            AiChannel.GEMINI -> gemini.isConnected
            AiChannel.DEEPSEEK -> deepSeek.isConnected
        }

    val activeModelLabel: String
        get() = when (activeAiChannel) {
            AiChannel.CHATGPT -> "ChatGPT/${chatGpt.selectedModel}"
            AiChannel.GEMINI -> "Gemini/${gemini.selectedModel}"
            AiChannel.DEEPSEEK -> "DeepSeek/${deepSeek.selectedModel}"
        }
}

class SettingsStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("neoread_0xfd_prefs", Context.MODE_PRIVATE)
    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<ReaderSettings> = _settings.asStateFlow()

    fun update(transform: (ReaderSettings) -> ReaderSettings) {
        val next = transform(_settings.value)
        _settings.value = next
        save(next)
    }

    fun toggleNightMode() {
        update { cur ->
            val nextTheme = when (cur.themeId) {
                ReaderThemeId.CYBER_DARK -> ReaderThemeId.OLED_VOID
                ReaderThemeId.OLED_VOID -> ReaderThemeId.DAYLIGHT
                ReaderThemeId.DAYLIGHT -> ReaderThemeId.SEPIA_PAPER
                ReaderThemeId.SEPIA_PAPER -> ReaderThemeId.AMBER_TERMINAL
                ReaderThemeId.AMBER_TERMINAL -> ReaderThemeId.CYBER_DARK
            }
            cur.copy(themeId = nextTheme)
        }
    }

    private fun load(): ReaderSettings {
        val gptJson = prefs.getString("chatgpt_account", null)
        val gemJson = prefs.getString("gemini_account", null)
        val dskJson = prefs.getString("deepseek_account", null)
        return ReaderSettings(
            themeId = ReaderThemeId.fromString(prefs.getString("theme_id", ReaderThemeId.CYBER_DARK.name)),
            fontSizeSp = prefs.getInt("font_size_sp", 18).coerceIn(13, 32),
            fontWeight = prefs.getInt("font_weight", 450).coerceIn(300, 700),
            lineHeightMultiplier = prefs.getFloat("line_height", 1.8f).coerceIn(1.3f, 2.5f),
            letterSpacingEm = prefs.getFloat("letter_spacing", 0.02f).coerceIn(0f, 0.1f),
            marginHorizontalDp = prefs.getInt("margin_h_dp", 18).coerceIn(6, 48),
            fontFamily = ReaderFontFamily.fromString(prefs.getString("font_family", ReaderFontFamily.SANS.name)),
            pdfNightFilter = prefs.getBoolean("pdf_night_filter", true),
            pdfAutoCropMargins = prefs.getBoolean("pdf_auto_crop", true),
            volumeKeyPaging = prefs.getBoolean("volume_key_paging", true),
            gargantuaAmbientEnabled = prefs.getBoolean("gargantua_ambient", true),
            crtEffectEnabled = prefs.getBoolean("crt_effect_enabled", true),
            defaultViewMode = ReadingViewMode.fromString(prefs.getString("default_view_mode", ReadingViewMode.ORIGINAL.name)),
            translationTargetLang = prefs.getString("tr_target_lang", "zh-CN") ?: "zh-CN",
            translationEngine = TranslationEngineMode.fromString(prefs.getString("tr_engine", TranslationEngineMode.AI_PROVIDER.name)),
            importStorageMode = StorageMode.fromString(prefs.getString("import_storage_mode", StorageMode.VAULT_COPY.name)),
            activeAiChannel = AiChannel.fromString(prefs.getString("active_ai_channel", AiChannel.CHATGPT.name)),
            chatGpt = parseChatGpt(gptJson),
            gemini = parseGemini(gemJson),
            deepSeek = parseDeepSeek(dskJson),
            httpProxyHost = prefs.getString("proxy_host", "") ?: "",
            httpProxyPort = prefs.getInt("proxy_port", 0)
        )
    }

    private fun save(s: ReaderSettings) {
        prefs.edit()
            .putString("theme_id", s.themeId.name)
            .putInt("font_size_sp", s.fontSizeSp)
            .putInt("font_weight", s.fontWeight)
            .putFloat("line_height", s.lineHeightMultiplier)
            .putFloat("letter_spacing", s.letterSpacingEm)
            .putInt("margin_h_dp", s.marginHorizontalDp)
            .putString("font_family", s.fontFamily.name)
            .putBoolean("pdf_night_filter", s.pdfNightFilter)
            .putBoolean("pdf_auto_crop", s.pdfAutoCropMargins)
            .putBoolean("volume_key_paging", s.volumeKeyPaging)
            .putBoolean("gargantua_ambient", s.gargantuaAmbientEnabled)
            .putBoolean("crt_effect_enabled", s.crtEffectEnabled)
            .putString("default_view_mode", s.defaultViewMode.name)
            .putString("tr_target_lang", s.translationTargetLang)
            .putString("tr_engine", s.translationEngine.name)
            .putString("import_storage_mode", s.importStorageMode.name)
            .putString("active_ai_channel", s.activeAiChannel.name)
            .putString("chatgpt_account", serializeChatGpt(s.chatGpt))
            .putString("gemini_account", serializeGemini(s.gemini))
            .putString("deepseek_account", serializeDeepSeek(s.deepSeek))
            .putString("proxy_host", s.httpProxyHost)
            .putInt("proxy_port", s.httpProxyPort)
            .apply()
    }

    companion object {
        private fun serializeChatGpt(a: ChatGptAccount): String = JSONObject().apply {
            put("authMode", a.authMode.name)
            put("email", a.email)
            put("accountId", a.accountId)
            put("accessToken", a.accessToken)
            put("refreshToken", a.refreshToken)
            put("expiresAtMs", a.expiresAtMs)
            put("apiKey", a.apiKey)
            put("apiBaseUrl", a.apiBaseUrl)
            put("selectedModel", a.selectedModel)
            put("availableModels", JSONArray(a.availableModels))
        }.toString()

        private fun parseChatGpt(raw: String?): ChatGptAccount {
            if (raw.isNullOrBlank()) return ChatGptAccount()
            return runCatching {
                val o = JSONObject(raw)
                val authMode = ChatGptAuthMode.fromString(o.optString("authMode"))
                val arr = o.optJSONArray("availableModels")
                val savedModels = buildList {
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            arr.optString(i).takeIf { it.isNotBlank() }?.let(::add)
                        }
                    }
                }
                val models = when {
                    savedModels.isNotEmpty() -> savedModels
                    authMode == ChatGptAuthMode.OAUTH_SUBSCRIPTION -> ChatGptAccount.OAUTH_MODELS
                    else -> ChatGptAccount.API_MODELS
                }
                val rawSelected = o.optString("selectedModel", ChatGptAccount.DEFAULT_OAUTH_MODEL)
                // Auto-migrate retired Codex OAuth models (e.g. gpt-5.2 -> gpt-6.1-terra) so existing logins work immediately
                val selected = if (authMode == ChatGptAuthMode.OAUTH_SUBSCRIPTION && rawSelected in ChatGptAccount.STALE_OAUTH_MODELS && rawSelected !in savedModels) {
                    models.firstOrNull() ?: ChatGptAccount.DEFAULT_OAUTH_MODEL
                } else {
                    rawSelected.ifBlank { models.firstOrNull() ?: ChatGptAccount.DEFAULT_OAUTH_MODEL }
                }
                ChatGptAccount(
                    authMode = authMode,
                    email = o.optString("email", ""),
                    accountId = o.optString("accountId", ""),
                    accessToken = o.optString("accessToken", ""),
                    refreshToken = o.optString("refreshToken", ""),
                    expiresAtMs = o.optLong("expiresAtMs", 0L),
                    apiKey = o.optString("apiKey", ""),
                    apiBaseUrl = o.optString("apiBaseUrl", "https://api.openai.com/v1"),
                    selectedModel = selected,
                    availableModels = models
                )
            }.getOrDefault(ChatGptAccount())
        }

        private fun serializeGemini(a: GeminiAccount): String = JSONObject().apply {
            put("apiKey", a.apiKey)
            put("apiBaseUrl", a.apiBaseUrl)
            put("selectedModel", a.selectedModel)
            put("availableModels", JSONArray(a.availableModels))
        }.toString()

        private fun parseGemini(raw: String?): GeminiAccount {
            if (raw.isNullOrBlank()) return GeminiAccount()
            return runCatching {
                val o = JSONObject(raw)
                val modelsArr = o.optJSONArray("availableModels")
                val savedModels = buildList {
                    if (modelsArr != null) {
                        for (i in 0 until modelsArr.length()) {
                            modelsArr.optString(i).takeIf { it.isNotBlank() }?.let(::add)
                        }
                    }
                }
                val isLegacyFallbackOnly = savedModels.isEmpty() || savedModels.all { it in GeminiAccount.LEGACY_DEFAULTS }
                val models = if (isLegacyFallbackOnly) GeminiAccount.DEFAULT_MODELS else savedModels
                val rawSelected = o.optString("selectedModel", GeminiAccount.DEFAULT_MODEL)
                val selected = if (isLegacyFallbackOnly && rawSelected in GeminiAccount.LEGACY_DEFAULTS) {
                    GeminiAccount.DEFAULT_MODEL
                } else {
                    rawSelected.ifBlank { models.firstOrNull() ?: GeminiAccount.DEFAULT_MODEL }
                }
                GeminiAccount(
                    apiKey = o.optString("apiKey", ""),
                    apiBaseUrl = o.optString("apiBaseUrl", "https://generativelanguage.googleapis.com/v1beta"),
                    selectedModel = selected,
                    availableModels = models
                )
            }.getOrDefault(GeminiAccount())
        }

        private fun serializeDeepSeek(a: DeepSeekAccount): String = JSONObject().apply {
            put("apiKey", a.apiKey)
            put("apiBaseUrl", a.apiBaseUrl)
            put("selectedModel", a.selectedModel)
            put("availableModels", JSONArray(a.availableModels))
        }.toString()

        private fun parseDeepSeek(raw: String?): DeepSeekAccount {
            if (raw.isNullOrBlank()) return DeepSeekAccount()
            return runCatching {
                val o = JSONObject(raw)
                val arr = o.optJSONArray("availableModels")
                val models = buildList {
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            arr.optString(i).takeIf { it.isNotBlank() }?.let(::add)
                        }
                    }
                }.ifEmpty { DeepSeekAccount.DEFAULT_MODELS }
                DeepSeekAccount(
                    apiKey = o.optString("apiKey", ""),
                    apiBaseUrl = o.optString("apiBaseUrl", "https://api.deepseek.com/v1"),
                    selectedModel = o.optString("selectedModel", "deepseek-chat"),
                    availableModels = models
                )
            }.getOrDefault(DeepSeekAccount())
        }
    }
}
