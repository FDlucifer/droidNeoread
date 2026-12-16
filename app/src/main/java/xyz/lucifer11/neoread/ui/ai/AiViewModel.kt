package xyz.lucifer11.neoread.ui.ai

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import xyz.lucifer11.neoread.data.model.AiChannel
import xyz.lucifer11.neoread.data.model.ChatGptAccount
import xyz.lucifer11.neoread.data.model.ChatGptAuthMode
import xyz.lucifer11.neoread.data.model.ChatMessage
import xyz.lucifer11.neoread.data.model.ChatSession
import xyz.lucifer11.neoread.data.prefs.SettingsStore
import xyz.lucifer11.neoread.data.repository.AiRepository
import xyz.lucifer11.neoread.network.AiStreamingClient
import xyz.lucifer11.neoread.network.NativeAiAuthManager

data class AiHubUiState(
    val showAccountPanel: Boolean = false,
    val sessions: List<ChatSession> = emptyList(),
    val activeSession: ChatSession? = null,
    val messages: List<ChatMessage> = emptyList(),
    val streamingReply: String = "",
    val isStreaming: Boolean = false,
    val authBusy: Boolean = false,
    val pendingOAuthUrl: String = "",
    val statusMessage: String = "",
    val error: String = ""
)

class AiViewModel(
    private val aiRepo: AiRepository,
    private val settingsStore: SettingsStore,
    private val authManager: NativeAiAuthManager,
    private val aiClient: AiStreamingClient
) : ViewModel() {

    private val _ui = MutableStateFlow(AiHubUiState())
    val ui: StateFlow<AiHubUiState> = _ui.asStateFlow()

    private var streamJob: Job? = null
    private var oauthJob: Job? = null

    init {
        loadSessions()
        if (!settingsStore.settings.value.activeChannelConnected) {
            _ui.value = _ui.value.copy(showAccountPanel = true)
        }
        // Silently sync live official models on launch if credentials are already imported
        viewModelScope.launch {
            val s = settingsStore.settings.value
            if (s.chatGpt.isConnected && (s.chatGpt.selectedModel in ChatGptAccount.STALE_OAUTH_MODELS || s.chatGpt.availableModels.isEmpty())) {
                authManager.fetchChatGptModels()
            }
            if (s.deepSeek.isConnected && s.deepSeek.availableModels.none { it.contains("v4") || it.contains("flash") }) {
                authManager.refreshDeepSeekModels()
            }
        }
    }

    fun selectChannel(channel: AiChannel) {
        settingsStore.update { it.copy(activeAiChannel = channel) }
        val connected = settingsStore.settings.value.activeChannelConnected
        _ui.value = _ui.value.copy(
            showAccountPanel = !connected,
            error = "",
            statusMessage = ""
        )
    }

    fun toggleAccountPanel() {
        _ui.value = _ui.value.copy(showAccountPanel = !_ui.value.showAccountPanel)
    }

    fun testChannelConnectivity(channel: AiChannel) {
        viewModelScope.launch {
            _ui.value = _ui.value.copy(authBusy = true, error = "", statusMessage = "正在实测 ${channel.label} 原生流式连通性...")
            val res = aiClient.probeChannelOnce(channel)
            res.onSuccess { reply ->
                _ui.value = _ui.value.copy(
                    authBusy = false,
                    statusMessage = "${channel.label} 实测连通 [200 OK]: $reply"
                )
            }.onFailure { err ->
                _ui.value = _ui.value.copy(
                    authBusy = false,
                    error = "${channel.label} 连通性测试失败: ${err.message}"
                )
            }
        }
    }

    // ==================== CHATGPT NATIVE AUTH ====================

    fun setChatGptAuthMode(mode: ChatGptAuthMode) {
        settingsStore.update {
            val fallbackModels = if (mode == ChatGptAuthMode.OAUTH_SUBSCRIPTION) ChatGptAccount.OAUTH_MODELS else ChatGptAccount.API_MODELS
            val cur = it.chatGpt
            it.copy(
                chatGpt = cur.copy(
                    authMode = mode,
                    availableModels = fallbackModels,
                    selectedModel = if (cur.selectedModel in fallbackModels) cur.selectedModel else fallbackModels.first()
                )
            )
        }
    }

    fun selectChatGptModel(model: String) {
        settingsStore.update { it.copy(chatGpt = it.chatGpt.copy(selectedModel = model.trim())) }
    }

    fun refreshChatGptModels() {
        viewModelScope.launch {
            _ui.value = _ui.value.copy(authBusy = true, error = "", statusMessage = "正在从 OpenAI 拉取当前账号最新可用模型...")
            val res = authManager.fetchChatGptModels()
            res.onSuccess { acc ->
                _ui.value = _ui.value.copy(
                    authBusy = false,
                    statusMessage = "ChatGPT 最新模型已同步 (${acc.availableModels.size} 个 · 当前 ${acc.selectedModel})"
                )
            }.onFailure { err ->
                _ui.value = _ui.value.copy(
                    authBusy = false,
                    error = "拉取 ChatGPT 最新模型失败: ${err.message}"
                )
            }
        }
    }

    fun startChatGptOAuth(context: Context) {
        oauthJob?.cancel()
        oauthJob = viewModelScope.launch {
            _ui.value = _ui.value.copy(authBusy = true, error = "", statusMessage = "正在启动本机 127.0.0.1:1455 回调并拉起 OpenAI OAuth 授权...")
            val res = authManager.runChatGptOAuthFlow(context) { url ->
                _ui.value = _ui.value.copy(pendingOAuthUrl = url)
            }
            res.onSuccess { acc ->
                _ui.value = _ui.value.copy(
                    authBusy = false,
                    pendingOAuthUrl = "",
                    showAccountPanel = false,
                    statusMessage = "ChatGPT 订阅账号原生接入成功 (${acc.availableModels.size} 个最新模型 · ${acc.selectedModel})"
                )
            }.onFailure { err ->
                _ui.value = _ui.value.copy(
                    authBusy = false,
                    error = "ChatGPT OAuth 未完成: ${err.message}"
                )
            }
        }
    }

    fun completeChatGptOAuthManually(callbackUrl: String) {
        viewModelScope.launch {
            _ui.value = _ui.value.copy(authBusy = true, error = "")
            val res = authManager.completeChatGptCallbackManually(callbackUrl)
            res.onSuccess { acc ->
                _ui.value = _ui.value.copy(
                    authBusy = false,
                    pendingOAuthUrl = "",
                    showAccountPanel = false,
                    statusMessage = "ChatGPT OAuth 回调解析并同步最新模型成功: ${acc.statusLabel}"
                )
            }.onFailure { err ->
                _ui.value = _ui.value.copy(authBusy = false, error = "回调解析失败: ${err.message}")
            }
        }
    }

    fun importCodexAuthJson(rawJson: String) {
        viewModelScope.launch {
            _ui.value = _ui.value.copy(authBusy = true, error = "", statusMessage = "正在导入 Codex OAuth 并拉取最新模型...")
            val imported = authManager.importCodexAuthJson(rawJson)
            imported.onSuccess { acc ->
                val fetched = authManager.fetchChatGptModels()
                fetched.onSuccess { live ->
                    _ui.value = _ui.value.copy(
                        authBusy = false,
                        error = "",
                        showAccountPanel = false,
                        statusMessage = "已导入 Codex 凭证并拉取 ${live.availableModels.size} 个最新模型: ${live.selectedModel}"
                    )
                }.onFailure { err ->
                    _ui.value = _ui.value.copy(
                        authBusy = false,
                        statusMessage = "凭证已导入 (${acc.email})，拉取目录提示: ${err.message}"
                    )
                }
            }.onFailure { err ->
                _ui.value = _ui.value.copy(authBusy = false, error = "导入失败: ${err.message}")
            }
        }
    }

    fun saveChatGptApiKey(apiKey: String, baseUrl: String, model: String) {
        viewModelScope.launch {
            _ui.value = _ui.value.copy(authBusy = true, error = "", statusMessage = "正在校验 OpenAI API Key 并拉取最新模型...")
            val cleanBase = baseUrl.trim().trimEnd('/').ifEmpty { "https://api.openai.com/v1" }
            settingsStore.update {
                it.copy(
                    chatGpt = it.chatGpt.copy(
                        authMode = ChatGptAuthMode.API_KEY,
                        apiKey = apiKey.trim(),
                        apiBaseUrl = cleanBase,
                        selectedModel = model.trim().ifEmpty { ChatGptAccount.API_MODELS.first() }
                    )
                )
            }
            val verify = authManager.verifyChatGptConnection()
            verify.onSuccess { msg ->
                _ui.value = _ui.value.copy(authBusy = false, showAccountPanel = false, statusMessage = msg)
            }.onFailure { err ->
                _ui.value = _ui.value.copy(authBusy = false, error = "已保存 Key，但连通性测试提示: ${err.message}")
            }
        }
    }

    fun logoutChatGpt() {
        settingsStore.update {
            it.copy(chatGpt = it.chatGpt.copy(email = "", accountId = "", accessToken = "", refreshToken = "", apiKey = "", expiresAtMs = 0L))
        }
        _ui.value = _ui.value.copy(statusMessage = "已清除 ChatGPT 本地凭证")
    }

    // ==================== GEMINI NATIVE AUTH (PAID API KEY ONLY) ====================

    fun selectGeminiModel(model: String) {
        settingsStore.update { it.copy(gemini = it.gemini.copy(selectedModel = model.trim())) }
    }

    fun refreshGeminiModels() {
        viewModelScope.launch {
            _ui.value = _ui.value.copy(authBusy = true, error = "", statusMessage = "正在从 Google AI 拉取最新 Gemini 模型...")
            val res = authManager.refreshGeminiModels()
            res.onSuccess { acc ->
                _ui.value = _ui.value.copy(
                    authBusy = false,
                    statusMessage = "Gemini 最新模型已同步 (${acc.availableModels.size} 个 · 当前 ${acc.selectedModel})"
                )
            }.onFailure { err ->
                _ui.value = _ui.value.copy(authBusy = false, error = err.message ?: "Gemini 拉取模型失败")
            }
        }
    }

    fun verifyAndSaveGeminiKey(apiKey: String, baseUrl: String, preferredModel: String) {
        viewModelScope.launch {
            _ui.value = _ui.value.copy(authBusy = true, error = "", statusMessage = "正在校验 Gemini API Key 并拉取最新模型列表...")
            val res = authManager.verifyAndSaveGeminiApiKey(apiKey, baseUrl, preferredModel)
            res.onSuccess { acc ->
                _ui.value = _ui.value.copy(
                    authBusy = false,
                    showAccountPanel = false,
                    statusMessage = "Gemini 原生接入成功 (${acc.availableModels.size} 个最新模型 · 当前 ${acc.selectedModel})"
                )
            }.onFailure { err ->
                if (apiKey.isNotBlank()) {
                    settingsStore.update {
                        it.copy(
                            gemini = it.gemini.copy(
                                apiKey = apiKey.trim(),
                                apiBaseUrl = baseUrl.trim().trimEnd('/').ifEmpty { "https://generativelanguage.googleapis.com/v1beta" },
                                selectedModel = preferredModel.trim().ifEmpty { "gemini-3.8-flash" }
                            )
                        )
                    }
                }
                _ui.value = _ui.value.copy(authBusy = false, error = "已保存 Key，在线验证提示: ${err.message}")
            }
        }
    }

    fun logoutGemini() {
        settingsStore.update {
            it.copy(gemini = it.gemini.copy(apiKey = ""))
        }
        _ui.value = _ui.value.copy(statusMessage = "已清除 Gemini API Key")
    }

    // ==================== DEEPSEEK NATIVE AUTH ====================

    fun selectDeepSeekModel(model: String) {
        settingsStore.update { it.copy(deepSeek = it.deepSeek.copy(selectedModel = model.trim())) }
    }

    fun refreshDeepSeekModels() {
        viewModelScope.launch {
            _ui.value = _ui.value.copy(authBusy = true, error = "", statusMessage = "正在从 DeepSeek 拉取最新模型列表...")
            val res = authManager.refreshDeepSeekModels()
            res.onSuccess { acc ->
                _ui.value = _ui.value.copy(
                    authBusy = false,
                    statusMessage = "DeepSeek 最新模型已同步 (${acc.availableModels.joinToString(", ")})"
                )
            }.onFailure { err ->
                _ui.value = _ui.value.copy(authBusy = false, error = "拉取 DeepSeek 模型失败: ${err.message}")
            }
        }
    }

    fun verifyAndSaveDeepSeekKey(apiKey: String, baseUrl: String, preferredModel: String) {
        viewModelScope.launch {
            _ui.value = _ui.value.copy(authBusy = true, error = "", statusMessage = "正在校验 DeepSeek API Key 并拉取最新模型列表...")
            val res = authManager.verifyAndSaveDeepSeekApiKey(apiKey, baseUrl, preferredModel)
            res.onSuccess { acc ->
                _ui.value = _ui.value.copy(
                    authBusy = false,
                    showAccountPanel = false,
                    statusMessage = "DeepSeek 原生接入成功 (${acc.availableModels.joinToString(", ")} · 当前 ${acc.selectedModel})"
                )
            }.onFailure { err ->
                if (apiKey.isNotBlank()) {
                    settingsStore.update {
                        it.copy(
                            deepSeek = it.deepSeek.copy(
                                apiKey = apiKey.trim(),
                                apiBaseUrl = baseUrl.trim().trimEnd('/').ifEmpty { "https://api.deepseek.com/v1" },
                                selectedModel = preferredModel.trim().ifEmpty { "deepseek-v4-pro" }
                            )
                        )
                    }
                }
                _ui.value = _ui.value.copy(authBusy = false, error = "已保存 Key，在线验证提示: ${err.message}")
            }
        }
    }

    fun logoutDeepSeek() {
        settingsStore.update { it.copy(deepSeek = it.deepSeek.copy(apiKey = "")) }
        _ui.value = _ui.value.copy(statusMessage = "已清除 DeepSeek API Key")
    }

    // ==================== NATIVE STREAMING CHAT ====================

    fun loadSessions() {
        viewModelScope.launch {
            val all = aiRepo.getSessions(documentId = null)
            val active = _ui.value.activeSession ?: all.firstOrNull() ?: aiRepo.createSession(null, "0xFD AI Terminal")
            val msgs = aiRepo.getMessages(active.id)
            _ui.value = _ui.value.copy(
                sessions = aiRepo.getSessions(null),
                activeSession = active,
                messages = msgs
            )
        }
    }

    fun createNewSession(customTitle: String = "") {
        viewModelScope.launch {
            val clean = customTitle.trim().take(48)
            val title = clean.ifEmpty { "Session #${_ui.value.sessions.size + 1}" }
            val created = aiRepo.createSession(null, title)
            _ui.value = _ui.value.copy(
                sessions = aiRepo.getSessions(null),
                activeSession = created,
                messages = emptyList(),
                error = "",
                statusMessage = "已新建会话: ${created.title}"
            )
        }
    }

    fun renameSession(sessionId: String, newTitle: String) {
        val clean = newTitle.trim().take(48)
        if (clean.isEmpty()) return
        viewModelScope.launch {
            aiRepo.renameSession(sessionId, clean)
            val updatedList = aiRepo.getSessions(null)
            val nextActive = if (_ui.value.activeSession?.id == sessionId) {
                updatedList.firstOrNull { it.id == sessionId } ?: _ui.value.activeSession?.copy(title = clean)
            } else {
                _ui.value.activeSession
            }
            _ui.value = _ui.value.copy(
                sessions = updatedList,
                activeSession = nextActive,
                statusMessage = "会话已重命名为: $clean"
            )
        }
    }

    fun deleteSession(sessionId: String) {
        viewModelScope.launch {
            val deletingActive = _ui.value.activeSession?.id == sessionId
            val oldTitle = _ui.value.sessions.firstOrNull { it.id == sessionId }?.title.orEmpty()
            if (deletingActive) {
                streamJob?.cancel()
            }
            aiRepo.deleteSession(sessionId)
            val remaining = aiRepo.getSessions(null)
            if (remaining.isEmpty()) {
                val fresh = aiRepo.createSession(null, "0xFD AI Terminal")
                _ui.value = _ui.value.copy(
                    sessions = aiRepo.getSessions(null),
                    activeSession = fresh,
                    messages = emptyList(),
                    streamingReply = "",
                    isStreaming = false,
                    statusMessage = "已删除会话「$oldTitle」，已为你准备空白终端"
                )
            } else {
                val nextActive = if (deletingActive) remaining.first() else _ui.value.activeSession ?: remaining.first()
                _ui.value = _ui.value.copy(
                    sessions = remaining,
                    activeSession = nextActive,
                    messages = aiRepo.getMessages(nextActive.id),
                    streamingReply = if (deletingActive) "" else _ui.value.streamingReply,
                    isStreaming = if (deletingActive) false else _ui.value.isStreaming,
                    statusMessage = "已删除会话: $oldTitle"
                )
            }
        }
    }

    fun selectSession(session: ChatSession) {
        viewModelScope.launch {
            _ui.value = _ui.value.copy(
                activeSession = session,
                messages = aiRepo.getMessages(session.id),
                error = ""
            )
        }
    }

    fun sendMessage(rawPrompt: String) {
        val prompt = rawPrompt.trim()
        val session = _ui.value.activeSession ?: return
        if (prompt.isEmpty() || _ui.value.isStreaming) return

        val settings = settingsStore.settings.value
        val channel = settings.activeAiChannel
        if (!settings.activeChannelConnected) {
            _ui.value = _ui.value.copy(
                showAccountPanel = true,
                error = "${channel.label} 尚未登录/配置 Key，请先在上方完成原生接入。"
            )
            return
        }

        streamJob?.cancel()
        streamJob = viewModelScope.launch {
            val userMsg = aiRepo.appendMessage(session.id, "user", prompt)
            val history = _ui.value.messages + userMsg
            _ui.value = _ui.value.copy(messages = history, isStreaming = true, streamingReply = "", error = "")

            val sysPrompt = "你是 0xFD // DroidNeoRead 的资深黑客阅读、学术翻译与二进制安全研究助手。回答应技术精准、结构清晰、无废话，默认使用中文并保留英文关键术语。"
            val acc = StringBuilder()
            runCatching {
                aiClient.streamChat(channel, sysPrompt, history.dropLast(1), prompt, includeReasoning = true).collect { chunk ->
                    acc.append(chunk)
                    _ui.value = _ui.value.copy(streamingReply = acc.toString())
                }
            }.onFailure { err ->
                acc.append("\n\n[ERR] ${err.message}")
            }

            val latestModelLabel = settingsStore.settings.value.activeModelLabel
            aiRepo.appendMessage(session.id, "assistant", acc.toString().ifBlank { "[EMPTY]" }, latestModelLabel)
            _ui.value = _ui.value.copy(
                messages = aiRepo.getMessages(session.id),
                streamingReply = "",
                isStreaming = false
            )
        }
    }
}
