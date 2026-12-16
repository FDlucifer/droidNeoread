package xyz.lucifer11.neoread.network

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.Request
import org.json.JSONObject
import xyz.lucifer11.neoread.data.model.ChatGptAccount
import xyz.lucifer11.neoread.data.model.ChatGptAuthMode
import xyz.lucifer11.neoread.data.model.DeepSeekAccount
import xyz.lucifer11.neoread.data.model.GeminiAccount
import xyz.lucifer11.neoread.data.prefs.SettingsStore
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Native Credential & Live Model Discovery Manager for the 3 integrated paid AI channels:
 *  - ChatGPT (Codex OAuth PKCE / auth.json + OpenAI Paid API Key)
 *  - Google Gemini (Paid Gemini API Key)
 *  - DeepSeek (Paid DeepSeek API Key)
 *
 * All AI chats, Q&A, and full-book/paper translations execute 100% natively inside DroidNeoRead.
 */
class NativeAiAuthManager(private val settingsStore: SettingsStore) {

    data class PkceSession(
        val verifier: String,
        val state: String,
        val authorizeUrl: String,
        val redirectUri: String
    )

    @Volatile
    private var activeChatGptPkce: PkceSession? = null

    @Volatile
    private var activeCallbackServer: ServerSocket? = null

    // ==================== 1. CHATGPT NATIVE AUTH (OAUTH PKCE / CODEX AUTH.JSON / API KEY) ====================

    fun createChatGptPkceSession(): PkceSession {
        val verifier = generateCodeVerifier()
        val challenge = computeS256Challenge(verifier)
        val state = generateRandomHex(16)
        val redirectUri = "http://localhost:$CHATGPT_CALLBACK_PORT/auth/callback"
        val url = buildString {
            append(OPENAI_AUTHORIZE_URL)
            append("?response_type=code")
            append("&client_id=").append(enc(OPENAI_CODEX_CLIENT_ID))
            append("&redirect_uri=").append(enc(redirectUri))
            append("&scope=").append(enc("openid profile email offline_access"))
            append("&code_challenge=").append(enc(challenge))
            append("&code_challenge_method=S256")
            append("&state=").append(enc(state))
            append("&id_token_add_organizations=true")
            append("&codex_cli_simplified_flow=true")
        }
        val session = PkceSession(verifier, state, url, redirectUri)
        activeChatGptPkce = session
        return session
    }

    suspend fun runChatGptOAuthFlow(
        context: Context,
        onAuthorizeUrlReady: (String) -> Unit
    ): Result<ChatGptAccount> = withContext(Dispatchers.IO) {
        runCatching {
            cancelPendingOAuth()
            val session = createChatGptPkceSession()
            val server = ServerSocket(CHATGPT_CALLBACK_PORT, 2, InetAddress.getByName("127.0.0.1")).apply {
                reuseAddress = true
                soTimeout = 180_000
            }
            activeCallbackServer = server

            onAuthorizeUrlReady(session.authorizeUrl)
            withContext(Dispatchers.Main) {
                launchConsentTab(context, session.authorizeUrl)
            }

            val callbackPath = try {
                acceptLoopbackCallback(server)
            } finally {
                runCatching { server.close() }
                activeCallbackServer = null
            }

            val acc = exchangeChatGptCallbackUrl(callbackPath, session).getOrThrow()
            fetchChatGptModels().getOrDefault(acc)
        }
    }

    suspend fun completeChatGptCallbackManually(callbackUrl: String): Result<ChatGptAccount> = withContext(Dispatchers.IO) {
        val session = activeChatGptPkce ?: return@withContext Result.failure(IllegalStateException("请先点击「ChatGPT OAuth 登录」生成授权会话"))
        exchangeChatGptCallbackUrl(callbackUrl, session).mapCatching { acc ->
            fetchChatGptModels().getOrDefault(acc)
        }
    }

    private suspend fun exchangeChatGptCallbackUrl(callbackUrl: String, session: PkceSession): Result<ChatGptAccount> = withContext(Dispatchers.IO) {
        runCatching {
            val uri = Uri.parse(if (callbackUrl.startsWith("/")) "http://localhost$callbackUrl" else callbackUrl)
            val err = uri.getQueryParameter("error")
            if (!err.isNullOrBlank()) {
                error("OpenAI 授权拒绝: $err (${uri.getQueryParameter("error_description").orEmpty()})")
            }
            val code = uri.getQueryParameter("code")?.takeIf { it.isNotBlank() }
                ?: error("回调链接中缺少 authorization code")
            val state = uri.getQueryParameter("state")
            if (!state.isNullOrBlank() && state != session.state) {
                error("OAuth state 校验不匹配，请重试")
            }

            val form = FormBody.Builder()
                .add("grant_type", "authorization_code")
                .add("code", code)
                .add("redirect_uri", session.redirectUri)
                .add("client_id", OPENAI_CODEX_CLIENT_ID)
                .add("code_verifier", session.verifier)
                .build()

            val client = HttpClients.buildStandardClient(settingsStore.settings.value)
            val req = Request.Builder()
                .url(OPENAI_TOKEN_URL)
                .header("Content-Type", "application/x-www-form-urlencoded")
                .post(form)
                .build()

            client.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) error("Token 交换失败 HTTP ${resp.code}: ${raw.take(260)}")
                val json = JSONObject(raw)
                val accessToken = json.optNonNull("access_token")
                val refreshToken = json.optNonNull("refresh_token")
                val idToken = json.optNonNull("id_token")
                val expiresIn = json.optLong("expires_in", 3600L)
                if (accessToken.isBlank()) error("返回中缺少 access_token")

                val claims = decodeJwtClaims(idToken.ifBlank { accessToken })
                val email = claims.optNonNull("email")
                val accountId = extractChatGptAccountId(accessToken, idToken)

                val updated = settingsStore.settings.value.chatGpt.copy(
                    authMode = ChatGptAuthMode.OAUTH_SUBSCRIPTION,
                    email = email,
                    accountId = accountId,
                    accessToken = accessToken,
                    refreshToken = refreshToken,
                    expiresAtMs = System.currentTimeMillis() + expiresIn * 1000L
                )
                settingsStore.update { it.copy(chatGpt = updated) }
                updated
            }
        }
    }

    fun importCodexAuthJson(rawJson: String): Result<ChatGptAccount> = runCatching {
        val root = JSONObject(rawJson.trim())
        val tokens = root.optJSONObject("tokens") ?: root
        val access = tokens.optNonNull("access_token").ifBlank { root.optNonNull("OPENAI_API_KEY") }
        val refresh = tokens.optNonNull("refresh_token")
        val idToken = tokens.optNonNull("id_token")
        val accountId = tokens.optNonNull("account_id").ifBlank { extractChatGptAccountId(access, idToken) }
        val apiKey = root.optNonNull("OPENAI_API_KEY")

        val updated = if (access.isNotBlank() && !access.startsWith("sk-")) {
            val claims = decodeJwtClaims(idToken.ifBlank { access })
            val email = claims.optNonNull("email")
            val expSec = decodeJwtClaims(access).optLong("exp", 0L)
            val expMs = if (expSec > 0L) expSec * 1000L else System.currentTimeMillis() + 3600_000L
            settingsStore.settings.value.chatGpt.copy(
                authMode = ChatGptAuthMode.OAUTH_SUBSCRIPTION,
                email = email,
                accountId = accountId,
                accessToken = access,
                refreshToken = refresh,
                expiresAtMs = expMs
            )
        } else if (apiKey.isNotBlank() || access.startsWith("sk-")) {
            val key = apiKey.ifBlank { access }
            settingsStore.settings.value.chatGpt.copy(
                authMode = ChatGptAuthMode.API_KEY,
                apiKey = key
            )
        } else {
            error("未识别的 auth.json 格式：需要 tokens.access_token 或 OPENAI_API_KEY")
        }
        settingsStore.update { it.copy(chatGpt = updated) }
        updated
    }

    suspend fun ensureFreshChatGptAccount(forceRefresh: Boolean = false): ChatGptAccount = withContext(Dispatchers.IO) {
        val cur = settingsStore.settings.value.chatGpt
        if (cur.authMode != ChatGptAuthMode.OAUTH_SUBSCRIPTION) return@withContext cur
        if (cur.refreshToken.isBlank()) return@withContext cur
        if (!forceRefresh && cur.expiresAtMs > System.currentTimeMillis() + 5 * 60 * 1000L && cur.accessToken.isNotBlank()) {
            return@withContext cur
        }
        runCatching {
            val form = FormBody.Builder()
                .add("grant_type", "refresh_token")
                .add("refresh_token", cur.refreshToken)
                .add("client_id", OPENAI_CODEX_CLIENT_ID)
                .build()
            val client = HttpClients.buildStandardClient(settingsStore.settings.value)
            val req = Request.Builder().url(OPENAI_TOKEN_URL).post(form).build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext cur
                val json = JSONObject(resp.body?.string().orEmpty())
                val newAccess = json.optNonNull("access_token").ifBlank { cur.accessToken }
                val newRefresh = json.optNonNull("refresh_token").ifBlank { cur.refreshToken }
                val newId = json.optNonNull("id_token")
                val exp = json.optLong("expires_in", 3600L)
                val acct = extractChatGptAccountId(newAccess, newId).ifBlank { cur.accountId }
                val email = decodeJwtClaims(newId.ifBlank { newAccess }).optNonNull("email").ifBlank { cur.email }
                val refreshed = cur.copy(
                    email = email,
                    accessToken = newAccess,
                    refreshToken = newRefresh,
                    accountId = acct,
                    expiresAtMs = System.currentTimeMillis() + exp * 1000L
                )
                settingsStore.update { it.copy(chatGpt = refreshed) }
                refreshed
            }
        }.getOrDefault(cur)
    }

    suspend fun fetchChatGptModels(forceRefreshToken: Boolean = false): Result<ChatGptAccount> = withContext(Dispatchers.IO) {
        runCatching {
            val acc = ensureFreshChatGptAccount(forceRefreshToken)
            if (!acc.isConnected) error("ChatGPT 尚未登录")
            val client = HttpClients.buildStandardClient(settingsStore.settings.value)

            val discovered: List<String> = if (acc.authMode == ChatGptAuthMode.OAUTH_SUBSCRIPTION) {
                val builder = Request.Builder()
                    .url(OPENAI_CODEX_MODELS_URL)
                    .header("Authorization", "Bearer ${acc.accessToken.trim()}")
                    .header("originator", "codex_cli_rs")
                    .header("version", CODEX_CLIENT_VERSION)
                    .header("User-Agent", "codex_cli_rs/$CODEX_CLIENT_VERSION")
                    .header("Accept", "application/json")
                if (acc.accountId.isNotBlank()) {
                    builder.header("chatgpt-account-id", acc.accountId.trim())
                }
                client.newCall(builder.build()).execute().use { resp ->
                    val raw = resp.body?.string().orEmpty()
                    if (resp.code == 401 && !forceRefreshToken && acc.refreshToken.isNotBlank()) {
                        return@withContext fetchChatGptModels(forceRefreshToken = true)
                    }
                    if (!resp.isSuccessful) error("Codex 模型目录获取失败 HTTP ${resp.code}: ${raw.take(220)}")
                    parseCodexModelsJson(raw)
                }
            } else {
                val req = Request.Builder()
                    .url("${acc.apiBaseUrl.trimEnd('/')}/models")
                    .header("Authorization", "Bearer ${acc.apiKey.trim()}")
                    .header("Accept", "application/json")
                    .build()
                client.newCall(req).execute().use { resp ->
                    val raw = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) error("OpenAI /models 请求失败 HTTP ${resp.code}: ${raw.take(220)}")
                    parseOpenAiApiModelsJson(raw)
                }
            }

            if (discovered.isEmpty()) error("接口返回成功但未解析到可用模型")
            val chosen = if (acc.selectedModel in discovered) acc.selectedModel else discovered.first()
            val updated = acc.copy(
                selectedModel = chosen,
                availableModels = discovered
            )
            settingsStore.update { it.copy(chatGpt = updated) }
            updated
        }
    }

    suspend fun verifyChatGptConnection(): Result<String> = withContext(Dispatchers.IO) {
        fetchChatGptModels().map { acc ->
            val modeTag = if (acc.authMode == ChatGptAuthMode.OAUTH_SUBSCRIPTION) "Codex OAuth" else "API Key"
            "ChatGPT $modeTag 验证通过 · 已同步 ${acc.availableModels.size} 个官方最新模型 (当前 ${acc.selectedModel})"
        }
    }

    // ==================== 2. GEMINI NATIVE AUTH (PAID API KEY ONLY + LIVE MODEL DISCOVERY) ====================

    suspend fun verifyAndSaveGeminiApiKey(
        apiKey: String,
        baseUrl: String,
        preferredModel: String
    ): Result<GeminiAccount> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanKey = apiKey.trim()
            val cleanBase = baseUrl.trim().trimEnd('/').ifEmpty { "https://generativelanguage.googleapis.com/v1beta" }
            if (cleanKey.isEmpty()) error("请输入 Gemini API Key")

            val client = HttpClients.buildStandardClient(settingsStore.settings.value)
            val req = Request.Builder()
                .url("$cleanBase/models?key=$cleanKey")
                .build()
            val discovered = mutableListOf<String>()
            client.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) error("Gemini 验证失败 HTTP ${resp.code}: ${extractGoogleErrorMessage(raw)}")
                discovered.addAll(parseGeminiGenLangModelsJson(raw))
            }

            val prioritized = sortLatestGeminiModels(discovered).ifEmpty { GeminiAccount.DEFAULT_MODELS }
            val chosenModel = if (preferredModel in prioritized && preferredModel !in GeminiAccount.LEGACY_DEFAULTS) {
                preferredModel
            } else {
                prioritized.first()
            }
            val updated = settingsStore.settings.value.gemini.copy(
                apiKey = cleanKey,
                apiBaseUrl = cleanBase,
                selectedModel = chosenModel,
                availableModels = prioritized
            )
            settingsStore.update { it.copy(gemini = updated) }
            updated
        }
    }

    suspend fun refreshGeminiModels(): Result<GeminiAccount> {
        val cur = settingsStore.settings.value.gemini
        if (!cur.isConnected) return Result.failure(IllegalStateException("Gemini 尚未配置 API Key"))
        return verifyAndSaveGeminiApiKey(cur.apiKey, cur.apiBaseUrl, cur.selectedModel)
    }

    // ==================== 3. DEEPSEEK NATIVE AUTH (PAID API KEY + LIVE MODEL DISCOVERY) ====================

    suspend fun verifyAndSaveDeepSeekApiKey(
        apiKey: String,
        baseUrl: String,
        preferredModel: String
    ): Result<DeepSeekAccount> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanKey = apiKey.trim()
            val cleanBase = baseUrl.trim().trimEnd('/').ifEmpty { "https://api.deepseek.com/v1" }
            if (cleanKey.isEmpty()) error("请输入 DeepSeek API Key")

            val client = HttpClients.buildStandardClient(settingsStore.settings.value)
            val req = Request.Builder()
                .url("$cleanBase/models")
                .header("Authorization", "Bearer $cleanKey")
                .build()

            val discovered = mutableListOf<String>()
            client.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) error("DeepSeek 验证失败 HTTP ${resp.code}: ${raw.take(220)}")
                val arr = JSONObject(raw).optJSONArray("data")
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        arr.optJSONObject(i)?.optNonNull("id")?.takeIf { it.isNotBlank() }?.let(discovered::add)
                    }
                }
            }

            val models = discovered
                .sortedWith(compareByDescending<String> { it.contains("v4") || it.contains("pro") }.thenBy { it })
                .distinct()
                .ifEmpty { DeepSeekAccount.DEFAULT_MODELS }
            val chosen = if (preferredModel in models) preferredModel else models.first()
            val updated = settingsStore.settings.value.deepSeek.copy(
                apiKey = cleanKey,
                apiBaseUrl = cleanBase,
                selectedModel = chosen,
                availableModels = models
            )
            settingsStore.update { it.copy(deepSeek = updated) }
            updated
        }
    }

    suspend fun refreshDeepSeekModels(): Result<DeepSeekAccount> {
        val cur = settingsStore.settings.value.deepSeek
        if (!cur.isConnected) return Result.failure(IllegalStateException("DeepSeek 尚未配置 API Key"))
        return verifyAndSaveDeepSeekApiKey(cur.apiKey, cur.apiBaseUrl, cur.selectedModel)
    }

    fun cancelPendingOAuth() {
        runCatching { activeCallbackServer?.close() }
        activeCallbackServer = null
    }

    // ==================== HELPERS ====================

    private fun acceptLoopbackCallback(server: ServerSocket): String {
        try {
            server.accept().use { socket ->
                val reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.UTF_8))
                val requestLine = reader.readLine().orEmpty()
                val path = requestLine.split(" ").getOrNull(1).orEmpty()
                val html = """
                    <!DOCTYPE html>
                    <html><head><meta charset="utf-8"><title>0xFD // AUTH OK</title></head>
                    <body style="background:#0a080b;color:#efe3e7;font-family:monospace;padding:32px;text-align:center;">
                      <h2 style="color:#ff5267;">0xFD // NEOREAD OAUTH RECEIVED</h2>
                      <p>授权凭证已写入 DroidNeoRead 本机存储，正在自动拉取官方最新模型目录，请切回 App。</p>
                    </body></html>
                """.trimIndent()
                val bodyBytes = html.toByteArray(Charsets.UTF_8)
                val response = "HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${bodyBytes.size}\r\nConnection: close\r\n\r\n"
                socket.getOutputStream().write(response.toByteArray(Charsets.US_ASCII))
                socket.getOutputStream().write(bodyBytes)
                socket.getOutputStream().flush()
                return path
            }
        } catch (e: SocketTimeoutException) {
            throw IllegalStateException("等待 OAuth 回调超时（180 秒），请重试或粘贴回调 URL")
        }
    }

    private fun launchConsentTab(context: Context, url: String) {
        val uri = Uri.parse(url)
        runCatching {
            CustomTabsIntent.Builder().build().launchUrl(context, uri)
        }.onFailure {
            val intent = Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }
    }

    companion object {
        const val OPENAI_CODEX_CLIENT_ID = "app_EMoamEEZ73f0CkXaXp7hrann"
        const val OPENAI_AUTHORIZE_URL = "https://auth.openai.com/oauth/authorize"
        const val OPENAI_TOKEN_URL = "https://auth.openai.com/oauth/token"
        const val CODEX_CLIENT_VERSION = "0.159.0"
        const val OPENAI_CODEX_MODELS_URL = "https://chatgpt.com/backend-api/codex/models?client_version=$CODEX_CLIENT_VERSION"
        const val CHATGPT_CALLBACK_PORT = 1455

        private fun JSONObject.optNonNull(key: String): String =
            if (isNull(key)) "" else optString(key, "")

        fun parseCodexModelsJson(rawJson: String): List<String> = runCatching {
            val root = JSONObject(rawJson)
            val arr = root.optJSONArray("models") ?: return@runCatching emptyList()
            buildList {
                for (i in 0 until arr.length()) {
                    val m = arr.optJSONObject(i) ?: continue
                    val slug = m.optNonNull("slug")
                    val supported = m.optBoolean("supported_in_api", true)
                    if (slug.isNotBlank() && supported && !slug.contains("auto-review")) {
                        add(slug)
                    }
                }
            }.distinct()
        }.getOrDefault(emptyList())

        fun parseOpenAiApiModelsJson(rawJson: String): List<String> = runCatching {
            val arr = JSONObject(rawJson).optJSONArray("data") ?: return@runCatching emptyList()
            val all = buildList {
                for (i in 0 until arr.length()) {
                    val id = arr.optJSONObject(i)?.optNonNull("id").orEmpty()
                    if (id.isNotBlank() && (id.startsWith("gpt-") || id.startsWith("o3") || id.startsWith("o4")) &&
                        !id.contains("realtime") && !id.contains("audio") && !id.contains("transcribe") && !id.contains("tts") && !id.contains("image")
                    ) {
                        add(id)
                    }
                }
            }.distinct()
            all.sortedWith(compareByDescending<String> { openAiModelRank(it) }.thenBy { it }).take(16)
        }.getOrDefault(emptyList())

        private fun openAiModelRank(id: String): Int = when {
            id.startsWith("gpt-6") -> 600
            id.startsWith("gpt-5.6") -> 560
            id.startsWith("gpt-5.4") -> 540
            id.startsWith("gpt-5") -> 500
            id.startsWith("o4") -> 450
            id.startsWith("o3") -> 430
            id.startsWith("gpt-4.1") -> 410
            id.startsWith("gpt-4o") -> 400
            else -> 100
        }

        fun parseGeminiGenLangModelsJson(rawJson: String): List<String> = runCatching {
            val arr = JSONObject(rawJson).optJSONArray("models") ?: return@runCatching emptyList()
            buildList {
                for (i in 0 until arr.length()) {
                    val m = arr.optJSONObject(i) ?: continue
                    val name = m.optNonNull("name").removePrefix("models/")
                    val methods = m.optJSONArray("supportedGenerationMethods")?.toString().orEmpty()
                    if (name.startsWith("gemini-") &&
                        methods.contains("generateContent") &&
                        !name.contains("embedding") &&
                        !name.contains("image") &&
                        !name.contains("tts") &&
                        !name.contains("live")
                    ) {
                        add(name)
                    }
                }
            }.distinct()
        }.getOrDefault(emptyList())

        fun sortLatestGeminiModels(models: List<String>): List<String> =
            models.distinct()
                .sortedWith(compareByDescending<String> { geminiModelRank(it) }.thenBy { it })
                .take(14)

        private fun geminiModelRank(id: String): Int {
            val lower = id.lowercase()
            val genScore = when {
                lower.startsWith("gemini-4") -> 4000
                lower.startsWith("gemini-3.8") -> 3800
                lower.startsWith("gemini-3.5") -> 3500
                lower.startsWith("gemini-3.1") -> 3100
                lower.startsWith("gemini-3") -> 3000
                lower.startsWith("gemini-2.5") -> 2500
                lower.startsWith("gemini-2.0") -> 2000
                else -> 1000
            }
            val tierBoost = when {
                lower.contains("carbon") || lower.contains("pro") -> 80
                lower.contains("neon") || lower.contains("flash") && !lower.contains("lite") -> 60
                lower.contains("hydrogen") || lower.contains("lite") -> 40
                else -> 10
            }
            val expPenalty = if (lower.contains("exp") || lower.contains("001")) -25 else 0
            return genScore + tierBoost + expPenalty
        }

        private fun extractGoogleErrorMessage(raw: String): String = runCatching {
            val err = JSONObject(raw).optJSONObject("error")
            err?.optNonNull("message")?.take(180).orEmpty()
        }.getOrDefault(raw.take(160))

        fun generateCodeVerifier(): String {
            val bytes = ByteArray(48)
            SecureRandom().nextBytes(bytes)
            return base64UrlNoPad(bytes)
        }

        fun computeS256Challenge(verifier: String): String {
            val hash = MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII))
            return base64UrlNoPad(hash)
        }

        private fun generateRandomHex(bytes: Int): String {
            val b = ByteArray(bytes)
            SecureRandom().nextBytes(b)
            return b.joinToString("") { "%02x".format(it) }
        }

        private fun base64UrlNoPad(bytes: ByteArray): String =
            java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

        private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

        fun decodeJwtClaims(jwt: String): JSONObject {
            val parts = jwt.split('.')
            if (parts.size < 2) return JSONObject()
            return runCatching {
                val decoded = java.util.Base64.getUrlDecoder().decode(parts[1])
                JSONObject(String(decoded, Charsets.UTF_8))
            }.getOrDefault(JSONObject())
        }

        fun extractChatGptAccountId(accessToken: String, idToken: String): String {
            for (tok in listOf(accessToken, idToken)) {
                if (tok.isBlank()) continue
                val claims = decodeJwtClaims(tok)
                val authObj = claims.optJSONObject("https://api.openai.com/auth")
                val id = authObj?.optNonNull("chatgpt_account_id").orEmpty()
                if (id.isNotBlank()) return id
            }
            return ""
        }
    }
}
