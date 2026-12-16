package xyz.lucifer11.neoread.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import xyz.lucifer11.neoread.data.model.AiChannel
import xyz.lucifer11.neoread.data.model.ChatGptAccount
import xyz.lucifer11.neoread.data.model.ChatGptAuthMode
import xyz.lucifer11.neoread.data.model.ChatMessage
import xyz.lucifer11.neoread.data.model.DeepSeekAccount
import xyz.lucifer11.neoread.data.model.GeminiAccount
import xyz.lucifer11.neoread.data.prefs.SettingsStore
import java.io.BufferedReader
import java.io.InputStreamReader

data class SseDelta(
    val content: String = "",
    val reasoning: String = ""
)

/**
 * Pure Native Streaming AI Client exclusively for:
 *  - ChatGPT (Codex OAuth Subscription + OpenAI API Key)
 *  - Google Gemini (Gemini API Key + Google OAuth across GenLang / Cloud Code Assist / Vertex AI)
 *  - DeepSeek (Paid API Key with safe null-free reasoning_content separation)
 */
class AiStreamingClient(
    private val settingsStore: SettingsStore,
    private val authManager: NativeAiAuthManager
) {

    fun streamChat(
        channel: AiChannel,
        systemPrompt: String,
        history: List<ChatMessage>,
        userPrompt: String,
        includeReasoning: Boolean = true
    ): Flow<String> = flow {
        val settings = settingsStore.settings.value
        val client = HttpClients.buildStreamingClient(settings)

        val request = when (channel) {
            AiChannel.CHATGPT -> {
                var acc = authManager.ensureFreshChatGptAccount()
                if (!acc.isConnected) throw IllegalStateException("ChatGPT 尚未登录，请先在「AI」页完成 OAuth 登录或填写 API Key")
                if (acc.authMode == ChatGptAuthMode.OAUTH_SUBSCRIPTION && acc.selectedModel in ChatGptAccount.STALE_OAUTH_MODELS) {
                    acc = authManager.fetchChatGptModels().getOrDefault(acc)
                }
                buildChatGptRequest(acc, systemPrompt, history, userPrompt)
            }
            AiChannel.GEMINI -> {
                val acc = settings.gemini
                if (!acc.isConnected) throw IllegalStateException("Gemini 尚未配置 API Key，请先在「AI」页填入付费 Gemini API Key")
                buildGeminiRequest(acc, systemPrompt, history, userPrompt)
            }
            AiChannel.DEEPSEEK -> {
                val acc = settings.deepSeek
                if (!acc.isConnected) throw IllegalStateException("DeepSeek 尚未配置 API Key，请先在「AI」页填入付费 DeepSeek Key")
                buildDeepSeekRequest(acc, systemPrompt, history, userPrompt)
            }
        }

        val isChatGptOAuth = channel == AiChannel.CHATGPT &&
            settingsStore.settings.value.chatGpt.authMode == ChatGptAuthMode.OAUTH_SUBSCRIPTION

        client.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) {
                val errBody = resp.body?.string()?.take(500).orEmpty()
                throw IllegalStateException("${channel.label} HTTP ${resp.code}: $errBody")
            }
            val body = resp.body ?: throw IllegalStateException("Empty AI response body")
            var inReasoning = false
            BufferedReader(InputStreamReader(body.byteStream(), Charsets.UTF_8)).use { reader ->
                while (true) {
                    val line = reader.readLine() ?: break
                    val trimmed = line.trim()
                    if (!trimmed.startsWith("data:")) continue
                    val payload = trimmed.removePrefix("data:").trim()
                    if (payload.isEmpty() || payload == "[DONE]") continue

                    val delta = when {
                        channel == AiChannel.CHATGPT && isChatGptOAuth -> extractCodexDeltaDetail(payload)
                        channel == AiChannel.CHATGPT || channel == AiChannel.DEEPSEEK -> extractOpenAiDeltaDetail(payload)
                        else -> extractGeminiDeltaDetail(payload)
                    }

                    if (includeReasoning && delta.reasoning.isNotEmpty()) {
                        if (!inReasoning) {
                            emit("▸ [思考链]\n")
                            inReasoning = true
                        }
                        emit(delta.reasoning)
                    }
                    if (delta.content.isNotEmpty()) {
                        if (inReasoning) {
                            emit("\n\n─── 正文回答 ───\n")
                            inReasoning = false
                        }
                        emit(delta.content)
                    }
                }
            }
        }
    }.flowOn(Dispatchers.IO)

    /**
     * Single-shot completion used by TranslationService and connectivity checks.
     * Always sets includeReasoning = false so chain-of-thought never contaminates translations!
     */
    suspend fun completeOnce(
        channel: AiChannel,
        systemPrompt: String,
        userPrompt: String
    ): String = withContext(Dispatchers.IO) {
        val sb = StringBuilder()
        streamChat(
            channel = channel,
            systemPrompt = systemPrompt,
            history = emptyList(),
            userPrompt = userPrompt,
            includeReasoning = false
        ).collect { chunk ->
            sb.append(chunk)
        }
        sb.toString().trim()
    }

    suspend fun probeChannelOnce(channel: AiChannel): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val reply = completeOnce(
                channel = channel,
                systemPrompt = "你是一个技术助手，只回复极简的一句话确认连接正常。",
                userPrompt = "连通性自检：请回复 OK 和你当前使用的角色。"
            )
            if (reply.isBlank()) error("收到空响应")
            reply.take(120)
        }
    }

    private fun buildChatGptRequest(
        acc: ChatGptAccount,
        systemPrompt: String,
        history: List<ChatMessage>,
        userPrompt: String
    ): Request {
        val jsonMedia = "application/json; charset=utf-8".toMediaType()
        return if (acc.authMode == ChatGptAuthMode.OAUTH_SUBSCRIPTION) {
            // OpenAI Codex / ChatGPT Subscription Native Responses API
            val inputArr = JSONArray()
            history.takeLast(14).forEach { msg ->
                val contentType = if (msg.role == "assistant") "output_text" else "input_text"
                inputArr.put(
                    JSONObject()
                        .put("role", if (msg.role == "assistant") "assistant" else "user")
                        .put("content", JSONArray().put(JSONObject().put("type", contentType).put("text", msg.content)))
                )
            }
            inputArr.put(
                JSONObject()
                    .put("role", "user")
                    .put("content", JSONArray().put(JSONObject().put("type", "input_text").put("text", userPrompt)))
            )

            val body = JSONObject()
                .put("model", acc.selectedModel)
                .put("instructions", systemPrompt.ifBlank { "You are a helpful technical reading and translation assistant." })
                .put("input", inputArr)
                .put("store", false)
                .put("stream", true)

            val builder = Request.Builder()
                .url(CHATGPT_CODEX_RESPONSES_URL)
                .header("Authorization", "Bearer ${acc.accessToken.trim()}")
                .header("Content-Type", "application/json")
                .header("Accept", "text/event-stream")
                .header("originator", "codex_cli_rs")
                .header("version", NativeAiAuthManager.CODEX_CLIENT_VERSION)
                .header("User-Agent", "codex_cli_rs/${NativeAiAuthManager.CODEX_CLIENT_VERSION}")
                .post(body.toString().toRequestBody(jsonMedia))
            if (acc.accountId.isNotBlank()) {
                builder.header("chatgpt-account-id", acc.accountId.trim())
            }
            builder.build()
        } else {
            // Standard OpenAI Paid API Key (Chat Completions)
            val messages = JSONArray()
            if (systemPrompt.isNotBlank()) {
                messages.put(JSONObject().put("role", "system").put("content", systemPrompt))
            }
            history.takeLast(16).forEach { msg ->
                messages.put(JSONObject().put("role", msg.role).put("content", msg.content))
            }
            messages.put(JSONObject().put("role", "user").put("content", userPrompt))

            val body = JSONObject()
                .put("model", acc.selectedModel)
                .put("stream", true)
                .put("messages", messages)

            Request.Builder()
                .url("${acc.apiBaseUrl.trimEnd('/')}/chat/completions")
                .header("Authorization", "Bearer ${acc.apiKey.trim()}")
                .header("Content-Type", "application/json")
                .header("Accept", "text/event-stream")
                .post(body.toString().toRequestBody(jsonMedia))
                .build()
        }
    }

    private fun buildGeminiRequest(
        acc: GeminiAccount,
        systemPrompt: String,
        history: List<ChatMessage>,
        userPrompt: String
    ): Request {
        val jsonMedia = "application/json; charset=utf-8".toMediaType()
        val contents = JSONArray()
        history.takeLast(16).forEach { msg ->
            val role = if (msg.role == "assistant") "model" else "user"
            contents.put(
                JSONObject()
                    .put("role", role)
                    .put("parts", JSONArray().put(JSONObject().put("text", msg.content)))
            )
        }
        contents.put(
            JSONObject()
                .put("role", "user")
                .put("parts", JSONArray().put(JSONObject().put("text", userPrompt)))
        )

        val innerRequest = JSONObject()
            .put("contents", contents)
            .put("generationConfig", JSONObject().put("temperature", 0.25))

        if (systemPrompt.isNotBlank()) {
            innerRequest.put(
                "systemInstruction",
                JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemPrompt)))
            )
        }

        val base = acc.apiBaseUrl.trimEnd('/')
        val url = "$base/models/${acc.selectedModel}:streamGenerateContent?alt=sse&key=${acc.apiKey.trim()}"
        return Request.Builder()
            .url(url)
            .header("Content-Type", "application/json")
            .post(innerRequest.toString().toRequestBody(jsonMedia))
            .build()
    }

    private fun buildDeepSeekRequest(
        acc: DeepSeekAccount,
        systemPrompt: String,
        history: List<ChatMessage>,
        userPrompt: String
    ): Request {
        val jsonMedia = "application/json; charset=utf-8".toMediaType()
        val messages = JSONArray()
        if (systemPrompt.isNotBlank()) {
            messages.put(JSONObject().put("role", "system").put("content", systemPrompt))
        }
        history.takeLast(16).forEach { msg ->
            messages.put(JSONObject().put("role", msg.role).put("content", msg.content))
        }
        messages.put(JSONObject().put("role", "user").put("content", userPrompt))

        val body = JSONObject()
            .put("model", acc.selectedModel)
            .put("stream", true)
            .put("messages", messages)

        return Request.Builder()
            .url("${acc.apiBaseUrl.trimEnd('/')}/chat/completions")
            .header("Authorization", "Bearer ${acc.apiKey.trim()}")
            .header("Content-Type", "application/json")
            .header("Accept", "text/event-stream")
            .post(body.toString().toRequestBody(jsonMedia))
            .build()
    }

    companion object {
        const val CHATGPT_CODEX_RESPONSES_URL = "https://chatgpt.com/backend-api/codex/responses"

        /**
         * Critical Android org.json safety helper:
         * JSONObject.optString(key, "") returns literal "null" when key is JSON null!
         * Checking isNull(key) prevents DeepSeek/OpenAI reasoning chunks from emitting "nullnullnull...".
         */
        private fun JSONObject.optNonNullString(key: String): String =
            if (isNull(key)) "" else optString(key, "")

        fun buildSourceGroundedSystemPrompt(
            bookTitle: String,
            isPdf: Boolean,
            unitIndex: Int,
            contextExcerpt: String
        ): String {
            val markerHint = if (isPdf) {
                "引用 PDF 页码时使用 [P.${unitIndex + 1}] 格式"
            } else {
                "引用原文段落编号时使用 [§0]、[§1] 等格式"
            }
            return buildString {
                appendLine("你是 DroidNeoRead 内置的可溯源阅读与安全/科研助读终端。")
                appendLine("当前文档: 《$bookTitle》 | 当前位置: ${if (isPdf) "P.${unitIndex + 1}" else "CH.${unitIndex + 1}"}")
                appendLine("规则：回答必须严格基于下方提供的原文上下文；$markerHint，便于读者点击立即跳回原文定位。若原文未提及，请明确指出不要编造。默认使用简洁、准确的技术中文作答。")
                if (contextExcerpt.isNotBlank()) {
                    appendLine()
                    appendLine("=== CURRENT CONTEXT ===")
                    appendLine(contextExcerpt.take(10000))
                    appendLine("=== END CONTEXT ===")
                }
            }
        }

        fun extractCodexDeltaDetail(jsonPayload: String): SseDelta = runCatching {
            val root = JSONObject(jsonPayload)
            when (root.optNonNullString("type")) {
                "response.output_text.delta" -> SseDelta(content = root.optNonNullString("delta"))
                "response.reasoning_summary_text.delta", "response.reasoning_text.delta" ->
                    SseDelta(reasoning = root.optNonNullString("delta"))
                else -> extractOpenAiDeltaDetail(jsonPayload)
            }
        }.getOrDefault(SseDelta())

        fun extractCodexResponsesDelta(jsonPayload: String): String? =
            extractCodexDeltaDetail(jsonPayload).content.ifEmpty { null }

        fun extractOpenAiDeltaDetail(jsonPayload: String): SseDelta = runCatching {
            val root = JSONObject(jsonPayload)
            val choices = root.optJSONArray("choices") ?: return SseDelta()
            if (choices.length() == 0) return SseDelta()
            val delta = choices.getJSONObject(0).optJSONObject("delta") ?: return SseDelta()
            SseDelta(
                content = delta.optNonNullString("content"),
                reasoning = delta.optNonNullString("reasoning_content")
            )
        }.getOrDefault(SseDelta())

        fun extractOpenAiDelta(jsonPayload: String, includeReasoning: Boolean = false): String? {
            val d = extractOpenAiDeltaDetail(jsonPayload)
            return when {
                d.content.isNotEmpty() -> d.content
                includeReasoning && d.reasoning.isNotEmpty() -> d.reasoning
                else -> null
            }
        }

        fun extractGeminiDeltaDetail(jsonPayload: String): SseDelta = runCatching {
            val root = JSONObject(jsonPayload)
            // Supports both standard GenLang/Vertex {"candidates":[...]} and Cloud Code Assist {"response":{"candidates":[...]}}
            val container = root.optJSONObject("response") ?: root
            val candidates = container.optJSONArray("candidates") ?: return SseDelta()
            if (candidates.length() == 0) return SseDelta()
            val contentObj = candidates.getJSONObject(0).optJSONObject("content") ?: return SseDelta()
            val parts = contentObj.optJSONArray("parts") ?: return SseDelta()
            val textSb = StringBuilder()
            val thoughtSb = StringBuilder()
            for (i in 0 until parts.length()) {
                val part = parts.optJSONObject(i) ?: continue
                val txt = part.optNonNullString("text")
                if (txt.isEmpty()) continue
                if (part.optBoolean("thought", false)) {
                    thoughtSb.append(txt)
                } else {
                    textSb.append(txt)
                }
            }
            SseDelta(content = textSb.toString(), reasoning = thoughtSb.toString())
        }.getOrDefault(SseDelta())

        fun extractGeminiDelta(jsonPayload: String, includeReasoning: Boolean = false): String? {
            val d = extractGeminiDeltaDetail(jsonPayload)
            return when {
                d.content.isNotEmpty() -> d.content
                includeReasoning && d.reasoning.isNotEmpty() -> d.reasoning
                else -> null
            }
        }
    }
}
