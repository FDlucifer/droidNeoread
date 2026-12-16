package xyz.lucifer11.neoread.ui.reader

import android.content.Context
import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import xyz.lucifer11.neoread.data.model.AiChannel
import xyz.lucifer11.neoread.data.model.BookmarkItem
import xyz.lucifer11.neoread.data.model.ChatMessage
import xyz.lucifer11.neoread.data.model.ChatSession
import xyz.lucifer11.neoread.data.model.DocFormat
import xyz.lucifer11.neoread.data.model.DocumentItem
import xyz.lucifer11.neoread.data.model.HighlightColor
import xyz.lucifer11.neoread.data.model.HighlightNote
import xyz.lucifer11.neoread.data.model.ReadingViewMode
import xyz.lucifer11.neoread.data.model.TocEntry
import xyz.lucifer11.neoread.data.prefs.SettingsStore
import xyz.lucifer11.neoread.data.repository.AiRepository
import xyz.lucifer11.neoread.data.repository.LibraryRepository
import xyz.lucifer11.neoread.engine.BookEngine
import xyz.lucifer11.neoread.engine.ChapterContent
import xyz.lucifer11.neoread.engine.CommandAndCitationParser
import xyz.lucifer11.neoread.engine.EngineFactory
import xyz.lucifer11.neoread.engine.ExportedPdfResult
import xyz.lucifer11.neoread.engine.PdfBookEngine
import xyz.lucifer11.neoread.engine.PdfExportStyle
import xyz.lucifer11.neoread.engine.ReaderCommand
import xyz.lucifer11.neoread.engine.ResourcePayload
import xyz.lucifer11.neoread.engine.SearchHit
import xyz.lucifer11.neoread.engine.TranslatedPdfExporter
import xyz.lucifer11.neoread.network.AiStreamingClient
import xyz.lucifer11.neoread.network.FullTranslationProgress
import xyz.lucifer11.neoread.network.TranslationService
import java.util.UUID

data class ReaderUiState(
    val isLoading: Boolean = true,
    val error: String? = null,
    val document: DocumentItem? = null,
    val toc: List<TocEntry> = emptyList(),
    val unitCount: Int = 1,
    val currentUnit: Int = 0,
    val scrollFraction: Float = 0f,
    val chapter: ChapterContent? = null,
    val pdfBitmap: Bitmap? = null,
    val viewMode: ReadingViewMode = ReadingViewMode.ORIGINAL,
    val translations: Map<String, String> = emptyMap(),
    val cachedTranslatedUnitsCount: Int = 0,
    val isTranslatingChapter: Boolean = false,
    val fullTranslateProgress: FullTranslationProgress? = null,
    val isExportingPdf: Boolean = false,
    val lastExportedPdf: ExportedPdfResult? = null,
    val bookmarks: List<BookmarkItem> = emptyList(),
    val highlights: List<HighlightNote> = emptyList(),
    val searchHits: List<SearchHit> = emptyList(),
    val isSearching: Boolean = false,
    val selectedText: String = "",
    val snippetTranslation: String? = null,
    val isTranslatingSnippet: Boolean = false,
    val flashParagraphIndex: Int? = null,
    val toastMessage: String = "",
    // Native 3-Channel AI Co-Pilot (ChatGPT / Gemini / DeepSeek — zero WebView!)
    val showAiSheet: Boolean = false,
    val showFullTranslateDialog: Boolean = false,
    val chatSession: ChatSession? = null,
    val chatMessages: List<ChatMessage> = emptyList(),
    val streamingReply: String = "",
    val isAiStreaming: Boolean = false
)

class ReaderViewModel(
    private val appContext: Context,
    private val libraryRepo: LibraryRepository,
    private val aiRepo: AiRepository,
    private val settingsStore: SettingsStore,
    private val translationService: TranslationService,
    private val aiClient: AiStreamingClient
) : ViewModel() {

    private val _ui = MutableStateFlow(ReaderUiState())
    val ui: StateFlow<ReaderUiState> = _ui.asStateFlow()

    private var engine: BookEngine? = null
    private var translateJob: Job? = null
    private var fullTranslateJob: Job? = null
    private var aiJob: Job? = null
    private var screenWidthPx: Int = 1080

    fun openDocument(documentId: String) {
        viewModelScope.launch {
            closeEngine()
            _ui.value = ReaderUiState(
                isLoading = true,
                viewMode = settingsStore.settings.value.defaultViewMode
            )

            val doc = libraryRepo.getDocumentById(documentId)
            if (doc == null) {
                _ui.value = _ui.value.copy(isLoading = false, error = "找不到文档 ID=$documentId")
                return@launch
            }

            val opened = withContext(Dispatchers.IO) {
                runCatching { EngineFactory.open(appContext, doc) }
            }

            opened.onFailure { err ->
                _ui.value = _ui.value.copy(isLoading = false, document = doc, error = "打开失败: ${err.message}")
            }.onSuccess { eng ->
                engine = eng
                val safeUnit = doc.currentUnit.coerceIn(0, (eng.unitCount - 1).coerceAtLeast(0))
                val bookmarks = libraryRepo.getBookmarks(doc.id)
                val highlights = libraryRepo.getHighlights(doc.id)
                val cachedUnits = translationService.getCachedUnitCount(doc.id)
                val sessions = aiRepo.getSessions(doc.id)
                val activeSession = sessions.firstOrNull() ?: aiRepo.createSession(doc.id, doc.title.take(36))
                val messages = aiRepo.getMessages(activeSession.id)

                libraryRepo.saveProgress(doc.id, safeUnit, doc.currentScrollFraction, eng.unitCount)

                _ui.value = _ui.value.copy(
                    isLoading = false,
                    document = doc.copy(totalUnits = eng.unitCount),
                    toc = eng.toc,
                    unitCount = eng.unitCount,
                    currentUnit = safeUnit,
                    scrollFraction = doc.currentScrollFraction,
                    cachedTranslatedUnitsCount = cachedUnits,
                    bookmarks = bookmarks,
                    highlights = highlights,
                    chatSession = activeSession,
                    chatMessages = messages
                )
                loadUnit(safeUnit, preserveScroll = doc.currentScrollFraction)
            }
        }
    }

    fun loadUnit(unitIndex: Int, preserveScroll: Float = 0f) {
        val eng = engine ?: return
        val doc = _ui.value.document ?: return
        val safe = unitIndex.coerceIn(0, (eng.unitCount - 1).coerceAtLeast(0))
        translateJob?.cancel()

        viewModelScope.launch {
            _ui.value = _ui.value.copy(
                currentUnit = safe,
                scrollFraction = preserveScroll,
                flashParagraphIndex = null,
                selectedText = "",
                snippetTranslation = null
            )

            val settings = settingsStore.settings.value
            if (eng is PdfBookEngine && _ui.value.viewMode == ReadingViewMode.ORIGINAL) {
                // 2.0x supersampled HD render (up to 2400px) + smart auto margin crop for crystal-clear reading!
                val hdWidth = (screenWidthPx * 2).coerceIn(1440, 2400)
                val bmp = eng.renderPage(safe, hdWidth, cropMargins = settings.pdfAutoCropMargins)
                _ui.value = _ui.value.copy(pdfBitmap = bmp)
                // Load structured text & permanent cached translations in background
                val ch = eng.loadChapterHtml(safe)
                val cached = translationService.getCachedTranslations(doc.id, safe)
                _ui.value = _ui.value.copy(chapter = ch, translations = cached)
            } else {
                val ch = eng.loadChapterHtml(safe)
                val cached = translationService.getCachedTranslations(doc.id, safe)
                _ui.value = _ui.value.copy(chapter = ch, translations = cached)
                if (eng is PdfBookEngine) {
                    val hdWidth = (screenWidthPx * 2).coerceIn(1440, 2200)
                    val bmp = eng.renderPage(safe, hdWidth, cropMargins = settings.pdfAutoCropMargins)
                    _ui.value = _ui.value.copy(pdfBitmap = bmp)
                }
                if (_ui.value.viewMode != ReadingViewMode.ORIGINAL && cached.isEmpty()) {
                    triggerChapterTranslation()
                }
            }
            libraryRepo.saveProgress(doc.id, safe, preserveScroll, eng.unitCount)
        }
    }

    fun rerenderPdfForSettingsChange() {
        if (engine is PdfBookEngine) {
            loadUnit(_ui.value.currentUnit, _ui.value.scrollFraction)
        }
    }

    fun updateRenderWidth(widthPx: Int) {
        if (widthPx > 200 && kotlin.math.abs(widthPx - screenWidthPx) > 120) {
            screenWidthPx = widthPx
            if (engine is PdfBookEngine) {
                loadUnit(_ui.value.currentUnit, _ui.value.scrollFraction)
            }
        }
    }

    fun nextUnit() {
        val next = _ui.value.currentUnit + 1
        if (next < _ui.value.unitCount) loadUnit(next)
    }

    fun prevUnit() {
        val prev = _ui.value.currentUnit - 1
        if (prev >= 0) loadUnit(prev)
    }

    fun updateScrollFraction(fraction: Float) {
        val doc = _ui.value.document ?: return
        val clamped = fraction.coerceIn(0f, 1f)
        _ui.value = _ui.value.copy(scrollFraction = clamped)
        viewModelScope.launch {
            libraryRepo.saveProgress(doc.id, _ui.value.currentUnit, clamped, _ui.value.unitCount)
        }
    }

    fun setViewMode(mode: ReadingViewMode) {
        _ui.value = _ui.value.copy(viewMode = mode)
        if (mode != ReadingViewMode.ORIGINAL) {
            if (_ui.value.translations.isEmpty()) {
                triggerChapterTranslation()
            }
        } else if (engine is PdfBookEngine && _ui.value.pdfBitmap == null) {
            loadUnit(_ui.value.currentUnit)
        }
    }

    fun triggerChapterTranslation(channelOverride: AiChannel? = null, forceRetranslate: Boolean = false) {
        val doc = _ui.value.document ?: return
        val ch = _ui.value.chapter ?: return
        translateJob?.cancel()
        translateJob = viewModelScope.launch {
            _ui.value = _ui.value.copy(isTranslatingChapter = true)
            val res = translationService.translateChapterParagraphs(
                documentId = doc.id,
                unitIndex = ch.unitIndex,
                paragraphs = ch.paragraphs,
                channelOverride = channelOverride,
                forceRetranslate = forceRetranslate,
                onProgress = { map ->
                    _ui.value = _ui.value.copy(translations = map)
                }
            )
            val cachedCount = translationService.getCachedUnitCount(doc.id)
            res.onFailure { err ->
                _ui.value = _ui.value.copy(toastMessage = "翻译错误: ${err.message}")
            }.onSuccess {
                _ui.value = _ui.value.copy(
                    cachedTranslatedUnitsCount = cachedCount,
                    toastMessage = "本节已精排翻译并永久缓存到本地 (已缓存 $cachedCount/${_ui.value.unitCount})"
                )
            }
            _ui.value = _ui.value.copy(isTranslatingChapter = false)
        }
    }

    // ==================== ONE-CLICK FULL-PAPER / FULL-BOOK TRANSLATION & PDF EXPORT ====================

    fun setShowFullTranslateDialog(show: Boolean) {
        _ui.value = _ui.value.copy(showFullTranslateDialog = show)
    }

    fun startFullDocumentTranslation(
        channel: AiChannel,
        startUnit1Based: Int,
        endUnit1Based: Int,
        forceRetranslate: Boolean
    ) {
        val eng = engine ?: return
        val doc = _ui.value.document ?: return
        fullTranslateJob?.cancel()
        fullTranslateJob = viewModelScope.launch {
            // Switch immediately to beautified translation view so user watches translated layout populate live!
            if (_ui.value.viewMode == ReadingViewMode.ORIGINAL) {
                _ui.value = _ui.value.copy(viewMode = ReadingViewMode.TRANSLATION)
            }
            val startIdx = (startUnit1Based - 1).coerceIn(0, (eng.unitCount - 1).coerceAtLeast(0))
            val endIdx = (endUnit1Based - 1).coerceIn(startIdx, (eng.unitCount - 1).coerceAtLeast(0))

            val res = translationService.translateDocumentRange(
                documentId = doc.id,
                engine = eng,
                startUnit = startIdx,
                endUnitInclusive = endIdx,
                channel = channel,
                forceRetranslate = forceRetranslate,
                onUnitProgress = { prog, currentMap ->
                    val updatedTranslations = if (currentMap != null && prog.currentUnit == _ui.value.currentUnit) {
                        currentMap
                    } else {
                        _ui.value.translations
                    }
                    _ui.value = _ui.value.copy(
                        fullTranslateProgress = prog,
                        translations = updatedTranslations
                    )
                }
            )
            val cachedUnits = translationService.getCachedUnitCount(doc.id)
            val activeUnitCached = translationService.getCachedTranslations(doc.id, _ui.value.currentUnit)
            res.onSuccess { count ->
                _ui.value = _ui.value.copy(
                    cachedTranslatedUnitsCount = cachedUnits,
                    translations = activeUnitCached,
                    fullTranslateProgress = _ui.value.fullTranslateProgress?.copy(isRunning = false),
                    toastMessage = "整篇翻译完成！已永久缓存 $cachedUnits/${eng.unitCount} 单元 ($count 段)，可一键导出精排 PDF"
                )
            }.onFailure { err ->
                _ui.value = _ui.value.copy(
                    cachedTranslatedUnitsCount = cachedUnits,
                    fullTranslateProgress = _ui.value.fullTranslateProgress?.copy(isRunning = false, error = err.message.orEmpty()),
                    toastMessage = "批量翻译中断（已完成部分已永久缓存）: ${err.message}"
                )
            }
        }
    }

    fun cancelFullDocumentTranslation() {
        fullTranslateJob?.cancel()
        _ui.value = _ui.value.copy(
            fullTranslateProgress = _ui.value.fullTranslateProgress?.copy(isRunning = false),
            toastMessage = "已暂停整篇翻译，已译段落均已永久保存在本地缓存"
        )
    }

    fun exportTranslatedPdf(style: PdfExportStyle, autoRegisterInVault: Boolean = true, onExported: (ExportedPdfResult) -> Unit = {}) {
        val eng = engine ?: return
        val doc = _ui.value.document ?: return
        viewModelScope.launch {
            _ui.value = _ui.value.copy(isExportingPdf = true, toastMessage = "正在按原版层级流式重排生成矢量化 ${style.label}...")
            val cachedUnits = translationService.getCachedUnitIndices(doc.id)
            val res = TranslatedPdfExporter.exportToPdfStreaming(
                context = appContext,
                doc = doc,
                engine = eng,
                cachedUnitIndices = cachedUnits,
                unitTranslationsProvider = { u -> translationService.getCachedTranslations(doc.id, u) },
                style = style
            )
            res.onSuccess { exported ->
                if (autoRegisterInVault) {
                    runCatching {
                        libraryRepo.registerVaultFile(
                            file = exported.file,
                            targetSpace = doc.librarySpace,
                            titleOverride = "${doc.title} [${if (style == PdfExportStyle.BILINGUAL) "双语译本" else "精排译本"}]"
                        )
                        libraryRepo.writeBackOutlineFile()
                    }
                }
                _ui.value = _ui.value.copy(
                    isExportingPdf = false,
                    lastExportedPdf = exported,
                    toastMessage = "PDF 导出成功 (${exported.pageCount} 页) -> ${exported.file.absolutePath}"
                )
                onExported(exported)
            }.onFailure { err ->
                _ui.value = _ui.value.copy(
                    isExportingPdf = false,
                    toastMessage = "PDF 导出失败: ${err.message}"
                )
            }
        }
    }

    fun clearCurrentDocumentTranslationCache() {
        val doc = _ui.value.document ?: return
        viewModelScope.launch {
            translationService.clearDocumentCache(doc.id)
            _ui.value = _ui.value.copy(
                translations = emptyMap(),
                cachedTranslatedUnitsCount = 0,
                toastMessage = "已清空《${doc.title.take(24)}》的本地译文缓存"
            )
        }
    }

    // ==================== SELECTION / BOOKMARKS / HIGHLIGHTS / SEARCH ====================

    fun onTextSelected(text: String) {
        _ui.value = _ui.value.copy(selectedText = text.trim(), snippetTranslation = null)
    }

    fun clearSelection() {
        _ui.value = _ui.value.copy(selectedText = "", snippetTranslation = null)
    }

    fun translateSelection(channelOverride: AiChannel? = null) {
        val text = _ui.value.selectedText.trim()
        if (text.isEmpty()) return
        viewModelScope.launch {
            _ui.value = _ui.value.copy(isTranslatingSnippet = true, snippetTranslation = null)
            val res = translationService.translateSnippet(text, channelOverride = channelOverride)
            _ui.value = _ui.value.copy(
                isTranslatingSnippet = false,
                snippetTranslation = res.getOrElse { "翻译失败: ${it.message}" }
            )
        }
    }

    fun addBookmark(customLabel: String = "") {
        val doc = _ui.value.document ?: return
        val unit = _ui.value.currentUnit
        val defaultLabel = if (doc.format == DocFormat.PDF) "P.${unit + 1}" else (_ui.value.chapter?.title?.take(40) ?: "CH.${unit + 1}")
        val excerpt = _ui.value.selectedText.ifBlank {
            _ui.value.chapter?.paragraphs?.firstOrNull()?.text?.take(120).orEmpty()
        }
        viewModelScope.launch {
            val bm = BookmarkItem(
                id = UUID.randomUUID().toString(),
                documentId = doc.id,
                unitIndex = unit,
                scrollFraction = _ui.value.scrollFraction,
                label = customLabel.ifBlank { defaultLabel },
                excerpt = excerpt
            )
            libraryRepo.addBookmark(bm)
            _ui.value = _ui.value.copy(bookmarks = libraryRepo.getBookmarks(doc.id), toastMessage = "已添加书签: ${bm.label}")
        }
    }

    fun deleteBookmark(id: String) {
        val doc = _ui.value.document ?: return
        viewModelScope.launch {
            libraryRepo.deleteBookmark(id)
            _ui.value = _ui.value.copy(bookmarks = libraryRepo.getBookmarks(doc.id))
        }
    }

    fun saveHighlightAndNote(anchorText: String, noteMarkdown: String, color: HighlightColor, existingId: String? = null) {
        val doc = _ui.value.document ?: return
        val cleanAnchor = anchorText.trim().ifEmpty { "Unit ${_ui.value.currentUnit + 1}" }
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            libraryRepo.saveHighlight(
                HighlightNote(
                    id = existingId ?: UUID.randomUUID().toString(),
                    documentId = doc.id,
                    unitIndex = _ui.value.currentUnit,
                    anchorText = cleanAnchor,
                    noteMarkdown = noteMarkdown.trim(),
                    color = color,
                    createdAt = now,
                    updatedAt = now
                )
            )
            _ui.value = _ui.value.copy(
                highlights = libraryRepo.getHighlights(doc.id),
                selectedText = "",
                toastMessage = "已保存批注与笔记"
            )
        }
    }

    fun deleteHighlight(id: String) {
        val doc = _ui.value.document ?: return
        viewModelScope.launch {
            libraryRepo.deleteHighlight(id)
            _ui.value = _ui.value.copy(highlights = libraryRepo.getHighlights(doc.id))
        }
    }

    fun searchInBook(query: String) {
        val eng = engine ?: return
        if (query.isBlank()) {
            _ui.value = _ui.value.copy(searchHits = emptyList())
            return
        }
        viewModelScope.launch {
            _ui.value = _ui.value.copy(isSearching = true)
            val hits = eng.search(query, maxHits = 60)
            _ui.value = _ui.value.copy(isSearching = false, searchHits = hits)
        }
    }

    fun openResourceStream(href: String): ResourcePayload? = engine?.openResourceStream(href)

    // ==================== NATIVE 3-CHANNEL AI CO-PILOT (CHATGPT / GEMINI / DEEPSEEK) ====================

    fun openAiSheet(channelOverride: AiChannel? = null) {
        if (channelOverride != null) {
            settingsStore.update { it.copy(activeAiChannel = channelOverride) }
        }
        _ui.value = _ui.value.copy(showAiSheet = true)
    }

    fun closeAiSheet() {
        _ui.value = _ui.value.copy(showAiSheet = false)
    }

    fun sendNativeAiMessage(userInput: String) {
        val prompt = userInput.trim()
        val session = _ui.value.chatSession ?: return
        val doc = _ui.value.document ?: return
        if (prompt.isEmpty() || _ui.value.isAiStreaming) return

        val settings = settingsStore.settings.value
        val channel = settings.activeAiChannel
        if (!settings.activeChannelConnected) {
            _ui.value = _ui.value.copy(toastMessage = "${channel.label} 尚未登录/配置 Key，请前往底部「0x03 AI」页原生登录或填入付费 API Key")
            return
        }

        aiJob?.cancel()
        aiJob = viewModelScope.launch {
            val savedUser = aiRepo.appendMessage(session.id, "user", prompt)
            val updatedHistory = _ui.value.chatMessages + savedUser
            _ui.value = _ui.value.copy(chatMessages = updatedHistory, isAiStreaming = true, streamingReply = "")

            val ch = _ui.value.chapter
            val groundedContext = buildString {
                if (_ui.value.selectedText.isNotBlank()) {
                    appendLine("【用户选中文本】:")
                    appendLine(_ui.value.selectedText)
                    appendLine()
                }
                if (ch != null) {
                    ch.paragraphs.take(45).forEach { p ->
                        appendLine("[§${p.index}] ${p.text}")
                    }
                }
            }

            val sysPrompt = AiStreamingClient.buildSourceGroundedSystemPrompt(
                bookTitle = doc.title,
                isPdf = doc.format == DocFormat.PDF,
                unitIndex = _ui.value.currentUnit,
                contextExcerpt = groundedContext
            )

            val acc = StringBuilder()
            runCatching {
                aiClient.streamChat(channel, sysPrompt, updatedHistory.dropLast(1), prompt).collect { chunk ->
                    acc.append(chunk)
                    _ui.value = _ui.value.copy(streamingReply = acc.toString())
                }
            }.onFailure { err ->
                acc.append("\n\n[ERROR] ${err.message}")
            }

            val finalText = acc.toString().ifBlank { "[EMPTY RESPONSE]" }
            aiRepo.appendMessage(session.id, "assistant", finalText, settingsStore.settings.value.activeModelLabel)
            _ui.value = _ui.value.copy(
                chatMessages = aiRepo.getMessages(session.id),
                streamingReply = "",
                isAiStreaming = false
            )
        }
    }

    fun jumpToCitation(isPage: Boolean, number: Int) {
        if (isPage) {
            val targetIdx = (number - 1).coerceIn(0, (_ui.value.unitCount - 1).coerceAtLeast(0))
            _ui.value = _ui.value.copy(showAiSheet = false)
            loadUnit(targetIdx)
        } else {
            _ui.value = _ui.value.copy(showAiSheet = false, flashParagraphIndex = number)
        }
    }

    fun executeCommand(rawCmd: String, onOpenToc: () -> Unit, onExportNotes: () -> Unit) {
        when (val cmd = CommandAndCitationParser.parseCommand(rawCmd)) {
            is ReaderCommand.GotoUnit -> loadUnit(cmd.unit1Based - 1)
            is ReaderCommand.Search -> {
                searchInBook(cmd.query)
                onOpenToc()
            }
            is ReaderCommand.AddBookmark -> addBookmark(cmd.label)
            is ReaderCommand.SwitchViewMode -> setViewMode(cmd.mode)
            is ReaderCommand.SwitchTheme -> {
                settingsStore.update { it.copy(themeId = cmd.theme) }
                _ui.value = _ui.value.copy(toastMessage = "主题已切换: ${cmd.theme.label}")
            }
            is ReaderCommand.AskAi -> {
                openAiSheet()
                if (cmd.prompt.isNotBlank()) sendNativeAiMessage(cmd.prompt)
            }
            is ReaderCommand.SwitchAiChannel -> {
                openAiSheet(channelOverride = cmd.channel)
            }
            ReaderCommand.TranslateFullDocument -> setShowFullTranslateDialog(true)
            ReaderCommand.ExportTranslatedPdf -> exportTranslatedPdf(PdfExportStyle.TRANSLATED_ONLY)
            ReaderCommand.ExportNotes -> onExportNotes()
            ReaderCommand.OpenToc -> onOpenToc()
            ReaderCommand.ShowHelp -> _ui.value = _ui.value.copy(
                toastMessage = "命令: :goto N | /词 | :trall(整篇翻译) | :pdf(导出译文PDF) | :tr | :trans | :orig | :bm | :chatgpt | :gemini | :deepseek"
            )
            is ReaderCommand.Unknown -> _ui.value = _ui.value.copy(toastMessage = "未知命令: ${cmd.raw}")
        }
    }

    suspend fun exportNotesMarkdown(): String {
        val doc = _ui.value.document ?: return ""
        return libraryRepo.exportNotesToMarkdown(doc.id)
    }

    fun clearToast() {
        _ui.value = _ui.value.copy(toastMessage = "")
    }

    private fun closeEngine() {
        translateJob?.cancel()
        fullTranslateJob?.cancel()
        aiJob?.cancel()
        runCatching { engine?.close() }
        engine = null
    }

    override fun onCleared() {
        super.onCleared()
        closeEngine()
    }
}
