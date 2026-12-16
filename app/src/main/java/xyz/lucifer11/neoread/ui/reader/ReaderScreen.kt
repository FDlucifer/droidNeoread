package xyz.lucifer11.neoread.ui.reader

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.core.content.FileProvider
import kotlinx.coroutines.launch
import xyz.lucifer11.neoread.data.model.AiChannel
import xyz.lucifer11.neoread.data.model.DocFormat
import xyz.lucifer11.neoread.data.model.HighlightColor
import xyz.lucifer11.neoread.data.model.ReadingViewMode
import xyz.lucifer11.neoread.data.prefs.ReaderFontFamily
import xyz.lucifer11.neoread.data.prefs.ReaderSettings
import xyz.lucifer11.neoread.data.prefs.ReaderThemeId
import xyz.lucifer11.neoread.data.prefs.SettingsStore
import xyz.lucifer11.neoread.engine.CommandAndCitationParser
import xyz.lucifer11.neoread.engine.PdfExportStyle
import xyz.lucifer11.neoread.ui.theme.CommandPaletteDialog
import xyz.lucifer11.neoread.ui.theme.CyberButton
import xyz.lucifer11.neoread.ui.theme.CyberColors
import xyz.lucifer11.neoread.ui.theme.CyberHeadband
import xyz.lucifer11.neoread.ui.theme.CyberTextInput
import xyz.lucifer11.neoread.ui.theme.HexTagBadge
import xyz.lucifer11.neoread.ui.theme.LocalReaderPalette
import java.util.Locale

@Composable
fun ReaderScreen(
    documentId: String,
    viewModel: ReaderViewModel,
    settingsStore: SettingsStore,
    onBack: () -> Unit
) {
    val ui by viewModel.ui.collectAsState()
    val settings by settingsStore.settings.collectAsState()
    val palette = LocalReaderPalette.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var showChrome by remember { mutableStateOf(true) }
    var showToc by remember { mutableStateOf(false) }
    var showBookmarksNotes by remember { mutableStateOf(false) }
    var showNoteDialog by remember { mutableStateOf(false) }
    var showTypographySheet by remember { mutableStateOf(false) }
    var showCommandPalette by remember { mutableStateOf(false) }

    LaunchedEffect(documentId) {
        viewModel.openDocument(documentId)
    }

    val exportNotesAction: () -> Unit = {
        scope.launch {
            val md = viewModel.exportNotesMarkdown()
            if (md.isNotBlank()) {
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/markdown"
                    putExtra(Intent.EXTRA_SUBJECT, "${ui.document?.title ?: "NeoRead"} - Notes")
                    putExtra(Intent.EXTRA_TEXT, md)
                }
                context.startActivity(Intent.createChooser(intent, "导出 Markdown 笔记"))
            }
        }
    }

    val shareExportedPdf: (java.io.File) -> Unit = { file ->
        runCatching {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "application/pdf"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, "分享精排译文 PDF"))
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(palette.bg)) {
        Column(modifier = Modifier.fillMaxSize()) {
            CyberHeadband()

            // Top HUD bar
            if (showChrome) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.panel)
                        .border(1.dp, palette.border)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = onBack, modifier = Modifier.size(38.dp)) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = palette.accentSoft)
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = ui.document?.title ?: "LOADING...",
                                color = palette.text,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val unitTag = if (ui.document?.format == DocFormat.PDF) "P" else "CH"
                            val cacheBadge = if (ui.cachedTranslatedUnitsCount > 0) " · 译缓:${ui.cachedTranslatedUnitsCount}" else ""
                            Text(
                                text = "${ui.document?.format?.label ?: ""} · $unitTag.${ui.currentUnit + 1}/${ui.unitCount} · ${ui.document?.formattedSize ?: ""}$cacheBadge",
                                color = palette.muted,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(onClick = { showCommandPalette = true }, modifier = Modifier.size(36.dp)) {
                            Icon(Icons.Default.Terminal, contentDescription = "命令面板", tint = palette.accentSoft)
                        }
                        IconButton(onClick = { settingsStore.toggleNightMode() }, modifier = Modifier.size(36.dp)) {
                            Icon(Icons.Default.DarkMode, contentDescription = "切换夜间主题", tint = palette.accentSoft)
                        }
                        IconButton(onClick = { viewModel.openAiSheet() }, modifier = Modifier.size(36.dp)) {
                            Icon(Icons.Default.SmartToy, contentDescription = "原生AI助读", tint = palette.accent)
                        }
                    }

                    // View mode + Full-Doc AI Translate + Export PDF + Navigation toolbar
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ReadingViewMode.entries.forEach { mode ->
                            CyberButton(
                                text = mode.label,
                                active = ui.viewMode == mode,
                                compact = true,
                                onClick = { viewModel.setViewMode(mode) }
                            )
                        }
                        CyberButton(
                            text = if (ui.fullTranslateProgress?.isRunning == true) "翻译中..." else "AI整篇翻译",
                            active = ui.fullTranslateProgress?.isRunning == true,
                            compact = true,
                            onClick = { viewModel.setShowFullTranslateDialog(true) }
                        )
                        CyberButton(
                            text = if (ui.isExportingPdf) "导出中..." else "导出PDF",
                            compact = true,
                            onClick = { viewModel.setShowFullTranslateDialog(true) }
                        )
                        CyberButton(text = "目录", compact = true, onClick = { showToc = true })
                        CyberButton(
                            text = "书签/笔记(${ui.bookmarks.size + ui.highlights.size})",
                            compact = true,
                            onClick = { showBookmarksNotes = true }
                        )
                        CyberButton(text = "排版Aa", compact = true, onClick = { showTypographySheet = true })
                    }
                }
            }

            // Live Full-Document Translation Progress Banner
            ui.fullTranslateProgress?.takeIf { it.isRunning }?.let { prog ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(CyberColors.MenuActiveBg)
                        .border(1.dp, palette.accent)
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = ">> [${prog.engineLabel}] 正在精翻 ${prog.currentUnit + 1}/${prog.endUnitInclusive + 1} · 已永久缓存 ${prog.totalParagraphsCached} 段",
                            color = CyberColors.Brand,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        CyberButton("暂停", compact = true, onClick = viewModel::cancelFullDocumentTranslation)
                    }
                    Spacer(Modifier.height(3.dp))
                    LinearProgressIndicator(
                        progress = { prog.fraction },
                        modifier = Modifier.fillMaxWidth().height(2.dp),
                        color = palette.accent,
                        trackColor = palette.border
                    )
                }
            }

            if (ui.isTranslatingChapter || ui.isExportingPdf) {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth().height(2.dp),
                    color = palette.accent,
                    trackColor = palette.border
                )
            }

            // Main Reading Canvas (supports Left-Swipe Next / Right-Swipe Prev in ALL formats!)
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when {
                    ui.isLoading -> {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(
                                text = "[ LOADING STREAM ENGINE... ]",
                                color = palette.accentSoft,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 13.sp
                            )
                        }
                    }
                    ui.error != null -> {
                        Box(Modifier.fillMaxSize().padding(20.dp), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("ERROR // 0xDEAD", color = CyberColors.Red, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                                Spacer(Modifier.height(6.dp))
                                Text(ui.error.orEmpty(), color = palette.muted, fontSize = 12.sp)
                                Spacer(Modifier.height(12.dp))
                                CyberButton("返回书库", active = true, onClick = onBack)
                            }
                        }
                    }
                    ui.document?.format == DocFormat.PDF && ui.viewMode == ReadingViewMode.ORIGINAL -> {
                        PdfReaderCanvas(
                            bitmap = ui.pdfBitmap,
                            applyNightFilter = settings.pdfNightFilter,
                            onWidthMeasured = viewModel::updateRenderWidth,
                            onPrevPage = viewModel::prevUnit,
                            onNextPage = viewModel::nextUnit,
                            onTapCenter = { showChrome = !showChrome },
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    else -> {
                        val chapter = ui.chapter
                        if (chapter != null) {
                            HtmlChapterWebView(
                                chapter = chapter,
                                settings = settings,
                                viewMode = ui.viewMode,
                                translations = ui.translations,
                                highlights = ui.highlights.filter { it.unitIndex == ui.currentUnit },
                                initialScrollFraction = ui.scrollFraction,
                                flashParagraphIndex = ui.flashParagraphIndex,
                                onOpenResource = viewModel::openResourceStream,
                                onSelectionChanged = viewModel::onTextSelected,
                                onScrollFractionChanged = viewModel::updateScrollFraction,
                                onPrevUnit = viewModel::prevUnit,
                                onNextUnit = viewModel::nextUnit,
                                onTapCenter = { showChrome = !showChrome },
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                }

                // Floating Selection Action Bar (100% Native Paid AI: ChatGPT / Gemini / DeepSeek!)
                if (ui.selectedText.isNotBlank()) {
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .padding(10.dp)
                            .background(palette.panel)
                            .border(1.dp, palette.accent)
                            .padding(10.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "SELECTED (${ui.selectedText.length} chars) · ${settings.activeModelLabel}",
                                color = palette.accentSoft,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.sp,
                                modifier = Modifier.weight(1f)
                            )
                            Icon(
                                Icons.Default.Close,
                                contentDescription = "清除选区",
                                tint = palette.muted,
                                modifier = Modifier.size(16.dp).clickable { viewModel.clearSelection() }
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            CyberButton("AI精翻", active = true, compact = true, onClick = { viewModel.translateSelection() })
                            CyberButton(
                                "高亮",
                                compact = true,
                                onClick = { viewModel.saveHighlightAndNote(ui.selectedText, "", HighlightColor.CRIMSON) }
                            )
                            CyberButton("笔记", compact = true, onClick = { showNoteDialog = true })
                            CyberButton(
                                "问ChatGPT",
                                compact = true,
                                onClick = {
                                    viewModel.openAiSheet(AiChannel.CHATGPT)
                                    viewModel.sendNativeAiMessage("请结合上下文精准翻译并深入解析这段原文：\n\n${ui.selectedText}")
                                }
                            )
                            CyberButton(
                                "问Gemini",
                                compact = true,
                                onClick = {
                                    viewModel.openAiSheet(AiChannel.GEMINI)
                                    viewModel.sendNativeAiMessage("请结合上下文精准翻译并深入解析这段原文：\n\n${ui.selectedText}")
                                }
                            )
                            CyberButton(
                                "问DeepSeek",
                                compact = true,
                                onClick = {
                                    viewModel.openAiSheet(AiChannel.DEEPSEEK)
                                    viewModel.sendNativeAiMessage("请结合上下文精准翻译并深入解析这段原文：\n\n${ui.selectedText}")
                                }
                            )
                            CyberButton(
                                "复制",
                                compact = true,
                                onClick = {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    cm?.setPrimaryClip(ClipData.newPlainText("NeoRead Quote", ui.selectedText))
                                    viewModel.clearSelection()
                                }
                            )
                        }

                        if (ui.isTranslatingSnippet) {
                            Spacer(Modifier.height(6.dp))
                            Text(">> TRANSLATING WITH ${settings.activeModelLabel}...", color = palette.accentSoft, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                        } else if (!ui.snippetTranslation.isNullOrBlank()) {
                            Spacer(Modifier.height(6.dp))
                            HorizontalDivider(color = palette.border)
                            Spacer(Modifier.height(6.dp))
                            Text(text = ui.snippetTranslation.orEmpty(), color = palette.text, fontSize = 13.sp, lineHeight = 20.sp)
                        }
                    }
                }

                // Toast Banner
                if (ui.toastMessage.isNotBlank()) {
                    Row(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(10.dp)
                            .background(CyberColors.MenuActiveBg)
                            .border(1.dp, palette.accent)
                            .clickable { viewModel.clearToast() }
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = ">> ${ui.toastMessage}",
                            color = CyberColors.Brand,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp
                        )
                    }
                }
            }

            // Bottom Navigation & Scrubber HUD (or always-visible minimal reading telemetry footer)
            if (showChrome) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.panel)
                        .border(1.dp, palette.border)
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    CyberButton("◀", compact = true, enabled = ui.currentUnit > 0, onClick = viewModel::prevUnit)
                    if (ui.unitCount > 1) {
                        Slider(
                            value = ui.currentUnit.toFloat(),
                            onValueChange = { viewModel.loadUnit(it.toInt()) },
                            valueRange = 0f..(ui.unitCount - 1).coerceAtLeast(1).toFloat(),
                            colors = SliderDefaults.colors(
                                thumbColor = palette.accent,
                                activeTrackColor = palette.accent,
                                inactiveTrackColor = palette.border
                            ),
                            modifier = Modifier.weight(1f).height(26.dp)
                        )
                    } else {
                        Spacer(Modifier.weight(1f))
                    }
                    CyberButton("▶", compact = true, enabled = ui.currentUnit < ui.unitCount - 1, onClick = viewModel::nextUnit)
                    IconButton(onClick = { viewModel.addBookmark() }, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Default.BookmarkBorder, contentDescription = "添加书签", tint = palette.accentSoft)
                    }
                }
            } else {
                // Ultra-thin immersive reading footer strip (shows page/chapter progress & swipe hint)
                val unitTag = if (ui.document?.format == DocFormat.PDF) "P" else "CH"
                val pct = if (ui.unitCount > 0) ((ui.currentUnit + 1) * 100 / ui.unitCount) else 0
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.bg)
                        .padding(horizontal = 14.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = ui.chapter?.title?.take(28).orEmpty(),
                        color = palette.muted.copy(alpha = 0.65f),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 9.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = "$unitTag.${ui.currentUnit + 1}/${ui.unitCount} · $pct% · ◀左右滑翻页▶",
                        color = palette.muted.copy(alpha = 0.72f),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 9.sp
                    )
                }
            }
        }
    }

    if (showToc) {
        TocAndSearchDrawer(
            toc = ui.toc,
            currentUnit = ui.currentUnit,
            searchHits = ui.searchHits,
            isSearching = ui.isSearching,
            onJumpToUnit = { viewModel.loadUnit(it) },
            onSearch = viewModel::searchInBook,
            onDismiss = { showToc = false }
        )
    }

    if (showBookmarksNotes) {
        BookmarksAndNotesDrawer(
            bookmarks = ui.bookmarks,
            highlights = ui.highlights,
            onJumpToUnit = { unit, frac -> viewModel.loadUnit(unit, frac) },
            onAddCurrentBookmark = { viewModel.addBookmark() },
            onDeleteBookmark = viewModel::deleteBookmark,
            onAddManualNote = {
                showBookmarksNotes = false
                showNoteDialog = true
            },
            onDeleteHighlight = viewModel::deleteHighlight,
            onExportMarkdown = exportNotesAction,
            onDismiss = { showBookmarksNotes = false }
        )
    }

    if (showNoteDialog) {
        NoteEditorDialog(
            initialQuote = ui.selectedText,
            onDismiss = { showNoteDialog = false },
            onSave = { q, note, color ->
                viewModel.saveHighlightAndNote(q, note, color)
                showNoteDialog = false
            }
        )
    }

    if (showTypographySheet) {
        TypographySettingsDialog(
            settings = settings,
            onUpdate = { transform ->
                val prevCrop = settings.pdfAutoCropMargins
                settingsStore.update(transform)
                if (settingsStore.settings.value.pdfAutoCropMargins != prevCrop) {
                    viewModel.rerenderPdfForSettingsChange()
                }
            },
            onDismiss = { showTypographySheet = false }
        )
    }

    if (showCommandPalette) {
        CommandPaletteDialog(
            onDismiss = { showCommandPalette = false },
            onExecute = { raw ->
                viewModel.executeCommand(
                    rawCmd = raw,
                    onOpenToc = { showToc = true },
                    onExportNotes = exportNotesAction
                )
            }
        )
    }

    // One-Click Full-Paper / Full-Book AI Translation & Export Translated PDF Dialog
    if (ui.showFullTranslateDialog) {
        FullTranslateAndExportPdfDialog(
            ui = ui,
            settings = settings,
            onDismiss = { viewModel.setShowFullTranslateDialog(false) },
            onStartTranslate = { channel, start1, end1, force ->
                viewModel.startFullDocumentTranslation(channel, start1, end1, force)
            },
            onCancelTranslate = viewModel::cancelFullDocumentTranslation,
            onExportPdf = { style ->
                viewModel.exportTranslatedPdf(style, autoRegisterInVault = true)
            },
            onClearDocCache = viewModel::clearCurrentDocumentTranslationCache,
            onSharePdf = { file -> shareExportedPdf(file) }
        )
    }

    // Pure Native 3-Channel AI Co-Pilot Dialog (ChatGPT / Gemini / DeepSeek — ZERO WebViews!)
    if (ui.showAiSheet) {
        InReaderNativeAiDialog(
            ui = ui,
            settings = settings,
            onSelectChannel = { ch -> settingsStore.update { it.copy(activeAiChannel = ch) } },
            onDismiss = viewModel::closeAiSheet,
            onSendPrompt = viewModel::sendNativeAiMessage,
            onJumpCitation = viewModel::jumpToCitation
        )
    }
}

@Composable
private fun FullTranslateAndExportPdfDialog(
    ui: ReaderUiState,
    settings: ReaderSettings,
    onDismiss: () -> Unit,
    onStartTranslate: (AiChannel, Int, Int, Boolean) -> Unit,
    onCancelTranslate: () -> Unit,
    onExportPdf: (PdfExportStyle) -> Unit,
    onClearDocCache: () -> Unit,
    onSharePdf: (java.io.File) -> Unit
) {
    val palette = LocalReaderPalette.current
    var selectedChannel by remember { mutableStateOf(settings.activeAiChannel) }
    var startPage by remember { mutableStateOf("1") }
    var endPage by remember { mutableStateOf(ui.unitCount.toString()) }
    var forceRetranslate by remember { mutableStateOf(false) }

    val running = ui.fullTranslateProgress?.isRunning == true
    val unitLabel = if (ui.document?.format == DocFormat.PDF) "页" else "章"

    Dialog(onDismissRequest = onDismiss) {
        Surface(color = palette.panel, border = BorderStroke(1.dp, palette.accent)) {
            Column(
                modifier = Modifier.padding(14.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "0xFD // 整篇 AI 精翻 & 译文 PDF 导出",
                        color = palette.accentSoft,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp,
                        modifier = Modifier.weight(1f)
                    )
                    Icon(Icons.Default.Close, contentDescription = "关闭", tint = palette.muted, modifier = Modifier.size(18.dp).clickable(onClick = onDismiss))
                }

                // Permanent local cache telemetry
                Row(
                    modifier = Modifier.fillMaxWidth().background(palette.card).border(1.dp, palette.border).padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    HexTagBadge("本地永久缓存", accent = CyberColors.Success)
                    Text(
                        text = "已缓存 ${ui.cachedTranslatedUnitsCount} / ${ui.unitCount} $unitLabel（离线秒开，断点续翻不重复扣费）",
                        color = palette.text,
                        fontSize = 11.sp,
                        modifier = Modifier.weight(1f)
                    )
                    if (ui.cachedTranslatedUnitsCount > 0 && !running) {
                        CyberButton("清空本文", compact = true, onClick = onClearDocCache)
                    }
                }

                Text("1. 选择原生付费 AI 翻译引擎:", color = palette.muted, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AiChannel.entries.forEach { ch ->
                        val ready = when (ch) {
                            AiChannel.CHATGPT -> settings.chatGpt.isConnected
                            AiChannel.GEMINI -> settings.gemini.isConnected
                            AiChannel.DEEPSEEK -> settings.deepSeek.isConnected
                        }
                        CyberButton(
                            text = "${if (ready) "● " else "○ "}${ch.label}",
                            active = selectedChannel == ch,
                            compact = true,
                            onClick = { selectedChannel = ch },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                val modelHint = when (selectedChannel) {
                    AiChannel.CHATGPT -> settings.chatGpt.statusLabel
                    AiChannel.GEMINI -> settings.gemini.statusLabel
                    AiChannel.DEEPSEEK -> settings.deepSeek.statusLabel
                }
                Text("当前模型: $modelHint", color = palette.accentSoft, fontFamily = FontFamily.Monospace, fontSize = 10.sp)

                Text("2. 翻译范围 (共 ${ui.unitCount} $unitLabel):", color = palette.muted, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    CyberButton(
                        text = "当前第${ui.currentUnit + 1}$unitLabel",
                        compact = true,
                        onClick = {
                            startPage = (ui.currentUnit + 1).toString()
                            endPage = (ui.currentUnit + 1).toString()
                        },
                        modifier = Modifier.weight(1f)
                    )
                    CyberButton(
                        text = "整篇/全书 (1-${ui.unitCount})",
                        active = startPage == "1" && endPage == ui.unitCount.toString(),
                        compact = true,
                        onClick = {
                            startPage = "1"
                            endPage = ui.unitCount.toString()
                        },
                        modifier = Modifier.weight(1.3f)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    CyberTextInput(startPage, { startPage = it.filter(Char::isDigit) }, "起始", modifier = Modifier.weight(1f))
                    Text("→", color = palette.muted, fontFamily = FontFamily.Monospace)
                    CyberTextInput(endPage, { endPage = it.filter(Char::isDigit) }, "结束", modifier = Modifier.weight(1f))
                    CyberButton(
                        text = if (forceRetranslate) "强制重翻" else "断点续翻",
                        active = forceRetranslate,
                        compact = true,
                        onClick = { forceRetranslate = !forceRetranslate }
                    )
                }

                if (running) {
                    val prog = ui.fullTranslateProgress!!
                    Text(
                        text = ">> 正在精翻第 ${prog.currentUnit + 1}/${prog.endUnitInclusive + 1} $unitLabel · 已缓存 ${prog.totalParagraphsCached} 段",
                        color = CyberColors.Info,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp
                    )
                    LinearProgressIndicator(
                        progress = { prog.fraction },
                        modifier = Modifier.fillMaxWidth().height(3.dp),
                        color = palette.accent,
                        trackColor = palette.border
                    )
                    CyberButton("暂停翻译（已译内容已永久保存）", onClick = onCancelTranslate, modifier = Modifier.fillMaxWidth())
                } else {
                    CyberButton(
                        text = "一键启动 ${selectedChannel.label} 版式精翻并永久缓存",
                        active = true,
                        onClick = {
                            val s = startPage.toIntOrNull() ?: 1
                            val e = endPage.toIntOrNull() ?: ui.unitCount
                            onStartTranslate(selectedChannel, s, e, forceRetranslate)
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                HorizontalDivider(color = palette.border)
                Text("3. 按原版层级重排导出矢量化 PDF (自动同步回书库):", color = palette.muted, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    CyberButton(
                        text = if (ui.isExportingPdf) "生成中..." else "导出精排中文 PDF",
                        active = true,
                        enabled = !ui.isExportingPdf,
                        compact = true,
                        onClick = { onExportPdf(PdfExportStyle.TRANSLATED_ONLY) },
                        modifier = Modifier.weight(1f)
                    )
                    CyberButton(
                        text = "导出双语对照 PDF",
                        enabled = !ui.isExportingPdf,
                        compact = true,
                        onClick = { onExportPdf(PdfExportStyle.BILINGUAL) },
                        modifier = Modifier.weight(1f)
                    )
                }

                ui.lastExportedPdf?.let { exp ->
                    Column(
                        modifier = Modifier.fillMaxWidth().background(palette.codeBg).border(1.dp, CyberColors.Success).padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "EXPORT OK: ${exp.file.name} (${exp.pageCount} 页 · ${exp.translatedBlocks} 译段)",
                            color = CyberColors.Success,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp
                        )
                        Text(exp.file.absolutePath, color = palette.muted, fontFamily = FontFamily.Monospace, fontSize = 9.sp)
                        CyberButton("系统分享 / 外部 PDF 打开", compact = true, onClick = { onSharePdf(exp.file) })
                    }
                }
            }
        }
    }
}

@Composable
private fun TypographySettingsDialog(
    settings: ReaderSettings,
    onUpdate: ((ReaderSettings) -> ReaderSettings) -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalReaderPalette.current
    Dialog(onDismissRequest = onDismiss) {
        Surface(color = palette.panel, border = BorderStroke(1.dp, palette.accent)) {
            Column(
                modifier = Modifier.padding(14.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("HD TYPOGRAPHY · PDF CROP · THEMES", color = palette.accentSoft, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 12.sp)

                // Theme presets
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    ReaderThemeId.entries.chunked(2).forEach { rowItems ->
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            rowItems.forEach { tid ->
                                CyberButton(
                                    text = tid.label,
                                    active = settings.themeId == tid,
                                    compact = true,
                                    onClick = { onUpdate { it.copy(themeId = tid) } },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }

                // Font Family selector
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ReaderFontFamily.entries.forEach { ff ->
                        CyberButton(
                            text = ff.label,
                            active = settings.fontFamily == ff,
                            compact = true,
                            onClick = { onUpdate { it.copy(fontFamily = ff) } },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                // Font size & Font weight (sharper reading clarity on OLED!)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("字号:${settings.fontSizeSp}sp", color = palette.text, fontFamily = FontFamily.Monospace, fontSize = 11.sp, modifier = Modifier.weight(1f))
                    CyberButton("A-", compact = true, onClick = { onUpdate { it.copy(fontSizeSp = (it.fontSizeSp - 1).coerceAtLeast(13)) } })
                    CyberButton("A+", compact = true, onClick = { onUpdate { it.copy(fontSizeSp = (it.fontSizeSp + 1).coerceAtMost(32)) } })
                    CyberButton(
                        text = if (settings.fontWeight >= 500) "字重:清晰加粗" else "字重:标准",
                        active = settings.fontWeight >= 500,
                        compact = true,
                        onClick = { onUpdate { it.copy(fontWeight = if (it.fontWeight >= 500) 400 else 520) } }
                    )
                }

                // Line spacing & Horizontal margins
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "行距:${String.format(Locale.US, "%.2f", settings.lineHeightMultiplier)} · 边距:${settings.marginHorizontalDp}dp",
                        color = palette.text,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        modifier = Modifier.weight(1f)
                    )
                    CyberButton("行-", compact = true, onClick = { onUpdate { it.copy(lineHeightMultiplier = (it.lineHeightMultiplier - 0.1f).coerceAtLeast(1.3f)) } })
                    CyberButton("行+", compact = true, onClick = { onUpdate { it.copy(lineHeightMultiplier = (it.lineHeightMultiplier + 0.1f).coerceAtMost(2.5f)) } })
                }

                // PDF Ultra-Sharp controls
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    CyberButton(
                        text = "PDF暗黑滤镜:${if (settings.pdfNightFilter) "ON" else "OFF"}",
                        active = settings.pdfNightFilter,
                        compact = true,
                        onClick = { onUpdate { it.copy(pdfNightFilter = !it.pdfNightFilter) } },
                        modifier = Modifier.weight(1f)
                    )
                    CyberButton(
                        text = "PDF自动切白边:${if (settings.pdfAutoCropMargins) "ON" else "OFF"}",
                        active = settings.pdfAutoCropMargins,
                        compact = true,
                        onClick = { onUpdate { it.copy(pdfAutoCropMargins = !it.pdfAutoCropMargins) } },
                        modifier = Modifier.weight(1f)
                    )
                }
                CyberButton(
                    text = "复古CRT噪点+动态扫描线(护眼无损清晰度): ${if (settings.crtEffectEnabled) "ON" else "OFF"}",
                    active = settings.crtEffectEnabled,
                    compact = true,
                    onClick = { onUpdate { it.copy(crtEffectEnabled = !it.crtEffectEnabled) } },
                    modifier = Modifier.fillMaxWidth()
                )

                CyberButton("完成", active = true, onClick = onDismiss, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun InReaderNativeAiDialog(
    ui: ReaderUiState,
    settings: ReaderSettings,
    onSelectChannel: (AiChannel) -> Unit,
    onDismiss: () -> Unit,
    onSendPrompt: (String) -> Unit,
    onJumpCitation: (Boolean, Int) -> Unit
) {
    val palette = LocalReaderPalette.current
    var input by remember { mutableStateOf("") }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier.fillMaxWidth().fillMaxHeight(0.88f),
            color = palette.panel,
            border = BorderStroke(1.dp, palette.accent)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier.fillMaxWidth().background(palette.card).border(1.dp, palette.border).padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "0xFD // NATIVE AI (${settings.activeModelLabel})",
                        color = palette.accentSoft,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Default.Close, contentDescription = "关闭", tint = palette.muted)
                    }
                }

                // Pure Native 3-Channel Switcher: ChatGPT | Gemini | DeepSeek
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    AiChannel.entries.forEach { ch ->
                        val ready = when (ch) {
                            AiChannel.CHATGPT -> settings.chatGpt.isConnected
                            AiChannel.GEMINI -> settings.gemini.isConnected
                            AiChannel.DEEPSEEK -> settings.deepSeek.isConnected
                        }
                        CyberButton(
                            text = "${if (ready) "● " else "○ "}${ch.label}",
                            active = settings.activeAiChannel == ch,
                            compact = true,
                            onClick = { onSelectChannel(ch) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                // Quick source-grounded prompt macros
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(
                        "总结本页/章" to "请提炼当前章节/页面的核心贡献与技术细节，并标注原文位置 [P.N]/[§N]。",
                        "逆向/漏洞拆解" to "请从系统底层、内存模型与安全利用视角深度拆解当前内容的机制与攻击面。",
                        "精翻当前页" to "请将当前上下文按原段落结构精准翻译为简体中文，保留所有专业术语和代码。"
                    ).forEach { (label, prompt) ->
                        CyberButton(label, compact = true, onClick = { onSendPrompt(prompt) })
                    }
                }

                LazyColumn(
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(ui.chatMessages, key = { it.id }) { msg ->
                        AiMessageCard(
                            role = msg.role,
                            content = msg.content,
                            modelUsed = msg.modelUsed,
                            onJumpCitation = onJumpCitation
                        )
                    }
                    if (ui.streamingReply.isNotBlank()) {
                        item(key = "streaming") {
                            AiMessageCard(
                                role = "assistant",
                                content = ui.streamingReply,
                                modelUsed = "${settings.activeModelLabel} // STREAM",
                                onJumpCitation = onJumpCitation
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth().padding(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CyberTextInput(input, { input = it }, "向 ${settings.activeAiChannel.label} 提问...", modifier = Modifier.weight(1f))
                    CyberButton(
                        text = if (ui.isAiStreaming) "..." else "SEND",
                        active = true,
                        enabled = !ui.isAiStreaming,
                        onClick = {
                            val text = input
                            input = ""
                            onSendPrompt(text)
                        }
                    )
                }
            }
        }
    }
}

@Composable
fun AiMessageCard(
    role: String,
    content: String,
    modelUsed: String,
    onJumpCitation: ((Boolean, Int) -> Unit)? = null
) {
    val palette = LocalReaderPalette.current
    val isUser = role == "user"
    val citations = remember(content) { CommandAndCitationParser.extractCitations(content) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (isUser) CyberColors.MenuActiveBg else palette.card)
            .border(1.dp, if (isUser) palette.accent else palette.border)
            .padding(10.dp)
    ) {
        Text(
            text = if (isUser) "0xFD // USER" else "AI // ${modelUsed.ifBlank { "NATIVE" }}",
            color = if (isUser) palette.accentSoft else CyberColors.Info,
            fontFamily = FontFamily.Monospace,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(4.dp))
        Text(text = content, color = palette.text, fontSize = 13.sp, lineHeight = 20.sp)

        if (citations.isNotEmpty() && onJumpCitation != null) {
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                citations.forEach { cite ->
                    HexTagBadge(
                        text = "JUMP ${cite.rawToken}",
                        accent = palette.accent,
                        modifier = Modifier.clickable { onJumpCitation(cite.isPage, cite.number) }
                    )
                }
            }
        }
    }
}
