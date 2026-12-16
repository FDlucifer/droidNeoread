package xyz.lucifer11.neoread.ui.ai

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import xyz.lucifer11.neoread.data.model.AiChannel
import xyz.lucifer11.neoread.data.model.ChatGptAccount
import xyz.lucifer11.neoread.data.model.ChatGptAuthMode
import xyz.lucifer11.neoread.data.model.ChatSession
import xyz.lucifer11.neoread.data.model.DeepSeekAccount
import xyz.lucifer11.neoread.data.model.GeminiAccount
import xyz.lucifer11.neoread.data.prefs.SettingsStore
import xyz.lucifer11.neoread.ui.reader.AiMessageCard
import xyz.lucifer11.neoread.ui.theme.CyberBrandTitle
import xyz.lucifer11.neoread.ui.theme.CyberButton
import xyz.lucifer11.neoread.ui.theme.CyberColors
import xyz.lucifer11.neoread.ui.theme.CyberPanelCard
import xyz.lucifer11.neoread.ui.theme.CyberTextInput
import xyz.lucifer11.neoread.ui.theme.HexTagBadge
import xyz.lucifer11.neoread.ui.theme.LocalReaderPalette

/**
 * 100% Pure Native AI Terminal & Account Hub exclusively for ChatGPT, Gemini, and DeepSeek.
 * Zero embedded WebView browsers — authenticated paid models execute natively inside the app
 * for both real-time Q&A and one-click full-paper / full-book translation.
 */
@Composable
fun AiHubScreen(
    viewModel: AiViewModel,
    settingsStore: SettingsStore
) {
    val ui by viewModel.ui.collectAsState()
    val settings by settingsStore.settings.collectAsState()
    val palette = LocalReaderPalette.current
    val context = LocalContext.current
    var promptInput by remember { mutableStateOf("") }
    var showCreateSessionDialog by remember { mutableStateOf(false) }
    var sessionToRename by remember { mutableStateOf<ChatSession?>(null) }
    var sessionToDelete by remember { mutableStateOf<ChatSession?>(null) }

    val channel = settings.activeAiChannel

    Column(modifier = Modifier.fillMaxSize()) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.panel.copy(alpha = 0.92f))
                .border(1.dp, palette.border)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CyberBrandTitle(
                title = "AI_CORE // NATIVE",
                subtitle = "CHATGPT · GEMINI · DEEPSEEK 原生付费模型引擎",
                modifier = Modifier.weight(1f)
            )
            CyberButton(
                text = if (ui.showAccountPanel) "收起配置" else "账号/模型",
                active = ui.showAccountPanel || !settings.activeChannelConnected,
                compact = true,
                onClick = viewModel::toggleAccountPanel
            )
        }

        // 3 Native Channels Strip: ChatGPT | Gemini | DeepSeek
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.panel)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            AiChannel.entries.forEach { ch ->
                val connected = when (ch) {
                    AiChannel.CHATGPT -> settings.chatGpt.isConnected
                    AiChannel.GEMINI -> settings.gemini.isConnected
                    AiChannel.DEEPSEEK -> settings.deepSeek.isConnected
                }
                val dot = if (connected) "● " else "○ "
                CyberButton(
                    text = "$dot${ch.label}",
                    active = channel == ch,
                    compact = true,
                    onClick = { viewModel.selectChannel(ch) },
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Live active model status bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.card)
                .border(1.dp, palette.border)
                .padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            val connected = settings.activeChannelConnected
            HexTagBadge(
                text = if (connected) "ONLINE" else "OFFLINE",
                accent = if (connected) CyberColors.Success else CyberColors.Red
            )
            val statusStr = when (channel) {
                AiChannel.CHATGPT -> settings.chatGpt.statusLabel
                AiChannel.GEMINI -> settings.gemini.statusLabel
                AiChannel.DEEPSEEK -> settings.deepSeek.statusLabel
            }
            Text(
                text = statusStr,
                color = palette.text,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                modifier = Modifier.weight(1f)
            )
        }

        if (ui.authBusy) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth().height(2.dp), color = palette.accent, trackColor = palette.border)
        }
        if (ui.error.isNotBlank()) {
            Text(
                text = "[ERR] ${ui.error}",
                color = CyberColors.Red,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                modifier = Modifier.fillMaxWidth().background(palette.card).padding(horizontal = 10.dp, vertical = 5.dp)
            )
        } else if (ui.statusMessage.isNotBlank()) {
            Text(
                text = ">> ${ui.statusMessage}",
                color = CyberColors.Success,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                modifier = Modifier.fillMaxWidth().background(palette.card).padding(horizontal = 10.dp, vertical = 5.dp)
            )
        }

        // Native Channel Auth & Live Model Selector Panel
        if (ui.showAccountPanel) {
            CyberPanelCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(10.dp)
            ) {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    when (channel) {
                        AiChannel.CHATGPT -> ChatGptNativeAuthCard(
                            account = settings.chatGpt,
                            pendingOAuthUrl = ui.pendingOAuthUrl,
                            busy = ui.authBusy,
                            onSwitchMode = viewModel::setChatGptAuthMode,
                            onStartOAuth = { viewModel.startChatGptOAuth(context) },
                            onManualCallback = viewModel::completeChatGptOAuthManually,
                            onImportCodexJson = viewModel::importCodexAuthJson,
                            onSaveApiKey = viewModel::saveChatGptApiKey,
                            onRefreshModels = viewModel::refreshChatGptModels,
                            onTestConnection = { viewModel.testChannelConnectivity(AiChannel.CHATGPT) },
                            onSelectModel = viewModel::selectChatGptModel,
                            onLogout = viewModel::logoutChatGpt
                        )
                        AiChannel.GEMINI -> GeminiNativeAuthCard(
                            account = settings.gemini,
                            busy = ui.authBusy,
                            onVerifySaveKey = viewModel::verifyAndSaveGeminiKey,
                            onRefreshModels = viewModel::refreshGeminiModels,
                            onTestConnection = { viewModel.testChannelConnectivity(AiChannel.GEMINI) },
                            onSelectModel = viewModel::selectGeminiModel,
                            onLogout = viewModel::logoutGemini
                        )
                        AiChannel.DEEPSEEK -> DeepSeekNativeAuthCard(
                            account = settings.deepSeek,
                            busy = ui.authBusy,
                            onVerifySaveKey = viewModel::verifyAndSaveDeepSeekKey,
                            onRefreshModels = viewModel::refreshDeepSeekModels,
                            onTestConnection = { viewModel.testChannelConnectivity(AiChannel.DEEPSEEK) },
                            onSelectModel = viewModel::selectDeepSeekModel,
                            onLogout = viewModel::logoutDeepSeek
                        )
                    }
                }
            }
        }

        // Session bar with manual naming (+ 新会话), active rename (✎), and manual delete (×)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 10.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CyberButton("+ 新会话", active = true, compact = true, onClick = { showCreateSessionDialog = true })
            HexTagBadge("会话:${ui.sessions.size}", accent = palette.muted)
            ui.sessions.take(60).forEach { sess ->
                val isSelected = sess.id == ui.activeSession?.id
                Row(
                    modifier = Modifier
                        .background(if (isSelected) CyberColors.BtnHoverBg else CyberColors.BtnBg)
                        .border(1.dp, if (isSelected) palette.accent else CyberColors.BtnBorder)
                        .padding(start = 8.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = sess.title.take(18),
                        color = if (isSelected) CyberColors.Brand else CyberColors.BtnText,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .clickable { viewModel.selectSession(sess) }
                            .padding(end = 6.dp, top = 2.dp, bottom = 2.dp)
                    )
                    if (isSelected) {
                        Text(
                            text = "✎",
                            color = palette.accentSoft,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            modifier = Modifier
                                .background(palette.panel)
                                .border(1.dp, palette.border)
                                .clickable { sessionToRename = sess }
                                .padding(horizontal = 7.dp, vertical = 2.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(
                        text = "×",
                        color = CyberColors.Red,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp,
                        modifier = Modifier
                            .background(palette.panel)
                            .border(1.dp, CyberColors.Red.copy(alpha = 0.55f))
                            .clickable { sessionToDelete = sess }
                            .padding(horizontal = 7.dp, vertical = 2.dp)
                    )
                }
            }
        }

        // Native Streaming Conversation Feed
        LazyColumn(
            modifier = Modifier.weight(1f).padding(horizontal = 10.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(ui.messages, key = { it.id }) { msg ->
                AiMessageCard(role = msg.role, content = msg.content, modelUsed = msg.modelUsed)
            }
            if (ui.streamingReply.isNotBlank()) {
                item(key = "streaming") {
                    AiMessageCard(role = "assistant", content = ui.streamingReply, modelUsed = "${settings.activeModelLabel} // STREAM")
                }
            }
        }

        // Native Prompt Input Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.panel)
                .border(1.dp, palette.border)
                .padding(8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CyberTextInput(
                value = promptInput,
                onValueChange = { promptInput = it },
                placeholder = "向 ${settings.activeModelLabel} 提问 / 翻译 / 代码审计...",
                modifier = Modifier.weight(1f)
            )
            CyberButton(
                text = if (ui.isStreaming) "..." else "SEND",
                active = true,
                enabled = !ui.isStreaming,
                onClick = {
                    val p = promptInput
                    promptInput = ""
                    viewModel.sendMessage(p)
                }
            )
        }
    }

    // Create Session Dialog (Manual Naming)
    if (showCreateSessionDialog) {
        SessionNameDialog(
            dialogTitle = "0xFD // 新建 AI 会话",
            initialName = "",
            confirmLabel = "创建会话",
            onDismiss = { showCreateSessionDialog = false },
            onConfirm = { name ->
                viewModel.createNewSession(name)
                showCreateSessionDialog = false
            }
        )
    }

    // Rename Session Dialog
    sessionToRename?.let { sess ->
        SessionNameDialog(
            dialogTitle = "0xFD // 重命名会话",
            initialName = sess.title,
            confirmLabel = "保存名称",
            onDismiss = { sessionToRename = null },
            onConfirm = { name ->
                viewModel.renameSession(sess.id, name)
                sessionToRename = null
            }
        )
    }

    // Delete Session Confirmation Dialog
    sessionToDelete?.let { sess ->
        Dialog(onDismissRequest = { sessionToDelete = null }) {
            Surface(color = palette.panel, border = BorderStroke(1.dp, CyberColors.Red)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "0xFD // 确认删除会话",
                        color = CyberColors.Red,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp
                    )
                    Text(
                        text = "将永久删除会话「${sess.title}」及其全部聊天记录，是否继续？",
                        color = palette.text,
                        fontSize = 12.sp
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CyberButton(
                            text = "确认删除",
                            active = true,
                            onClick = {
                                viewModel.deleteSession(sess.id)
                                sessionToDelete = null
                            },
                            modifier = Modifier.weight(1f)
                        )
                        CyberButton(
                            text = "取消",
                            onClick = { sessionToDelete = null },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SessionNameDialog(
    dialogTitle: String,
    initialName: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    val palette = LocalReaderPalette.current
    var nameInput by remember(initialName) { mutableStateOf(initialName) }
    val presets = listOf("论文精读", "内核/漏洞分析", "逆向源码审计", "英文精翻润色")

    Dialog(onDismissRequest = onDismiss) {
        Surface(color = palette.panel, border = BorderStroke(1.dp, palette.accent)) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = dialogTitle,
                    color = palette.accentSoft,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp
                )
                CyberTextInput(
                    value = nameInput,
                    onValueChange = { nameInput = it },
                    placeholder = "输入自定义会话名称（留空自动编号）..."
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    presets.forEach { preset ->
                        CyberButton(
                            text = preset,
                            compact = true,
                            onClick = { nameInput = preset }
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CyberButton(
                        text = confirmLabel,
                        active = true,
                        onClick = { onConfirm(nameInput) },
                        modifier = Modifier.weight(1f)
                    )
                    CyberButton(
                        text = "取消",
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
private fun ChatGptNativeAuthCard(
    account: ChatGptAccount,
    pendingOAuthUrl: String,
    busy: Boolean,
    onSwitchMode: (ChatGptAuthMode) -> Unit,
    onStartOAuth: () -> Unit,
    onManualCallback: (String) -> Unit,
    onImportCodexJson: (String) -> Unit,
    onSaveApiKey: (String, String, String) -> Unit,
    onRefreshModels: () -> Unit,
    onTestConnection: () -> Unit,
    onSelectModel: (String) -> Unit,
    onLogout: () -> Unit
) {
    val palette = LocalReaderPalette.current
    var apiKey by remember(account.apiKey) { mutableStateOf(account.apiKey) }
    var baseUrl by remember(account.apiBaseUrl) { mutableStateOf(account.apiBaseUrl) }
    var modelInput by remember(account.selectedModel) { mutableStateOf(account.selectedModel) }
    var callbackInput by remember { mutableStateOf("") }
    var codexJsonInput by remember { mutableStateOf("") }
    var showImportJson by remember { mutableStateOf(false) }

    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("CHATGPT // 原生付费能力接入", color = palette.accentSoft, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 12.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ChatGptAuthMode.entries.forEach { m ->
                CyberButton(
                    text = m.label,
                    active = account.authMode == m,
                    compact = true,
                    onClick = { onSwitchMode(m) },
                    modifier = Modifier.weight(1f)
                )
            }
        }

        if (account.authMode == ChatGptAuthMode.OAUTH_SUBSCRIPTION) {
            Text(
                text = "使用官方 Codex OAuth PKCE 协议，自动拉取当前订阅账号最新可用模型目录（如 gpt-6.1-terra / gpt-6-sol），全程原生流式执行。",
                color = palette.muted,
                fontSize = 11.sp
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                CyberButton(
                    text = if (busy) "处理中..." else "一键 ChatGPT OAuth 登录",
                    active = true,
                    enabled = !busy,
                    onClick = onStartOAuth,
                    modifier = Modifier.weight(1f)
                )
                CyberButton(
                    text = if (showImportJson) "收起" else "导入auth.json",
                    compact = true,
                    onClick = { showImportJson = !showImportJson }
                )
            }
            if (pendingOAuthUrl.isNotBlank()) {
                CyberTextInput(callbackInput, { callbackInput = it }, "若未自动回跳，粘贴 http://localhost:1455/auth/callback?code=...")
                CyberButton("手动提交回调 URL", active = true, compact = true, onClick = { onManualCallback(callbackInput) })
            }
            if (showImportJson) {
                CyberTextInput(codexJsonInput, { codexJsonInput = it }, "粘贴电脑端 ~/.codex/auth.json 内容...", singleLine = false, minHeight = 76.dp)
                CyberButton("导入 Codex 凭证并拉取最新模型", active = true, compact = true, enabled = !busy, onClick = { onImportCodexJson(codexJsonInput) })
            }
        } else {
            CyberTextInput(apiKey, { apiKey = it }, "OpenAI Paid API Key (sk-...)")
            CyberTextInput(baseUrl, { baseUrl = it }, "Base URL (默认 https://api.openai.com/v1)")
            CyberButton(
                text = "验证 Key 并拉取官方最新模型",
                active = true,
                enabled = !busy,
                onClick = { onSaveApiKey(apiKey, baseUrl, modelInput) },
                modifier = Modifier.fillMaxWidth()
            )
        }

        HorizontalDivider(color = palette.border)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "实时可用模型 (${account.effectiveModels.size}):",
                color = palette.muted,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                modifier = Modifier.weight(1f)
            )
            if (account.isConnected) {
                CyberButton("刷新最新模型", compact = true, enabled = !busy, onClick = onRefreshModels)
                CyberButton("实测连通", active = true, compact = true, enabled = !busy, onClick = onTestConnection)
            }
        }
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            account.effectiveModels.forEach { m ->
                CyberButton(
                    text = m,
                    active = account.selectedModel == m,
                    compact = true,
                    onClick = {
                        modelInput = m
                        onSelectModel(m)
                    }
                )
            }
        }
        if (account.isConnected) {
            CyberButton("清除 ChatGPT 本地凭证", compact = true, onClick = onLogout)
        }
    }
}

@Composable
private fun GeminiNativeAuthCard(
    account: GeminiAccount,
    busy: Boolean,
    onVerifySaveKey: (String, String, String) -> Unit,
    onRefreshModels: () -> Unit,
    onTestConnection: () -> Unit,
    onSelectModel: (String) -> Unit,
    onLogout: () -> Unit
) {
    val palette = LocalReaderPalette.current
    var apiKey by remember(account.apiKey) { mutableStateOf(account.apiKey) }
    var baseUrl by remember(account.apiBaseUrl) { mutableStateOf(account.apiBaseUrl) }

    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("GOOGLE GEMINI // 原生付费 API 接入", color = palette.accentSoft, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 12.sp)
        Text(
            text = "输入 Google AI Studio 付费 Gemini API Key，自动拉取最新 Gemini 4 / 3.8 / 3.1 官方模型（支持抵扣 Google AI Pro 附带的月度 API 赠金）。",
            color = palette.muted,
            fontSize = 11.sp
        )
        CyberTextInput(apiKey, { apiKey = it }, "Gemini Paid API Key (AIza...)")
        CyberTextInput(baseUrl, { baseUrl = it }, "Base URL (默认 generativelanguage.googleapis.com/v1beta)")
        CyberButton(
            text = if (busy) "正在拉取最新模型..." else "验证 Key 并自动拉取最新付费模型",
            active = true,
            enabled = !busy,
            onClick = { onVerifySaveKey(apiKey, baseUrl, account.selectedModel) },
            modifier = Modifier.fillMaxWidth()
        )

        HorizontalDivider(color = palette.border)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "最新模型 (${account.availableModels.size}):",
                color = palette.muted,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                modifier = Modifier.weight(1f)
            )
            if (account.isConnected) {
                CyberButton("刷新最新模型", compact = true, enabled = !busy, onClick = onRefreshModels)
                CyberButton("实测连通", active = true, compact = true, enabled = !busy, onClick = onTestConnection)
            }
        }
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            account.availableModels.forEach { m ->
                CyberButton(text = m, active = account.selectedModel == m, compact = true, onClick = { onSelectModel(m) })
            }
        }
        if (account.isConnected) {
            CyberButton("清除 Gemini API Key", compact = true, onClick = onLogout)
        }
    }
}

@Composable
private fun DeepSeekNativeAuthCard(
    account: DeepSeekAccount,
    busy: Boolean,
    onVerifySaveKey: (String, String, String) -> Unit,
    onRefreshModels: () -> Unit,
    onTestConnection: () -> Unit,
    onSelectModel: (String) -> Unit,
    onLogout: () -> Unit
) {
    val palette = LocalReaderPalette.current
    var apiKey by remember(account.apiKey) { mutableStateOf(account.apiKey) }
    var baseUrl by remember(account.apiBaseUrl) { mutableStateOf(account.apiBaseUrl) }

    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("DEEPSEEK // 原生付费 API 接入", color = palette.accentSoft, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 12.sp)
        Text(
            text = "输入付费 DeepSeek API Key 自动同步最新官方模型（如 deepseek-v4-pro / deepseek-flash），已修复思考链 null 污染并隔离翻译正文输出。",
            color = palette.muted,
            fontSize = 11.sp
        )
        CyberTextInput(apiKey, { apiKey = it }, "DeepSeek Paid API Key (sk-...)")
        CyberTextInput(baseUrl, { baseUrl = it }, "Base URL (默认 https://api.deepseek.com/v1)")
        CyberButton(
            text = if (busy) "正在校验 Key..." else "验证 Key 并自动拉取最新 DeepSeek 模型",
            active = true,
            enabled = !busy,
            onClick = { onVerifySaveKey(apiKey, baseUrl, account.selectedModel) },
            modifier = Modifier.fillMaxWidth()
        )
        HorizontalDivider(color = palette.border)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "最新模型 (${account.availableModels.size}):",
                color = palette.muted,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                modifier = Modifier.weight(1f)
            )
            if (account.isConnected) {
                CyberButton("刷新最新模型", compact = true, enabled = !busy, onClick = onRefreshModels)
                CyberButton("实测连通", active = true, compact = true, enabled = !busy, onClick = onTestConnection)
            }
        }
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            account.availableModels.forEach { m ->
                CyberButton(text = m, active = account.selectedModel == m, compact = true, onClick = { onSelectModel(m) })
            }
        }
        if (account.isConnected) {
            CyberButton("清除 DeepSeek API Key", compact = true, onClick = onLogout)
        }
    }
}
