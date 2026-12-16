package xyz.lucifer11.neoread.ui.downloader

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import xyz.lucifer11.neoread.data.model.DownloadStatus
import xyz.lucifer11.neoread.data.model.DownloadTask
import xyz.lucifer11.neoread.data.model.RemoteBookItem
import xyz.lucifer11.neoread.data.model.formatByteSize
import xyz.lucifer11.neoread.ui.theme.CyberBrandTitle
import xyz.lucifer11.neoread.ui.theme.CyberButton
import xyz.lucifer11.neoread.ui.theme.CyberColors
import xyz.lucifer11.neoread.ui.theme.CyberPanelCard
import xyz.lucifer11.neoread.ui.theme.CyberTextInput
import xyz.lucifer11.neoread.ui.theme.HexTagBadge
import xyz.lucifer11.neoread.ui.theme.LocalReaderPalette

@Composable
fun NetFetchScreen(
    viewModel: NetFetchViewModel,
    onOpenDocument: (String) -> Unit
) {
    val ui by viewModel.ui.collectAsState()
    val downloads by viewModel.downloads.collectAsState()
    val palette = LocalReaderPalette.current
    var showAddOpds by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.panel.copy(alpha = 0.92f))
                .border(1.dp, palette.border)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CyberBrandTitle(
                title = "NETFETCH // 0xDL",
                subtitle = "ARXIV · GUTENBERG · OPDS · CURL STREAM",
                modifier = Modifier.weight(1f)
            )
            if (downloads.isNotEmpty()) {
                HexTagBadge(text = "Q:${downloads.size}")
            }
        }

        // Source tabs
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .background(palette.panel)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            NetFetchTab.entries.forEach { tab ->
                CyberButton(
                    text = tab.label,
                    active = ui.activeTab == tab,
                    compact = true,
                    onClick = { viewModel.setTab(tab) }
                )
            }
        }

        // Active Download Queue Card
        if (downloads.isNotEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.card)
                    .border(1.dp, palette.accent)
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "DOWNLOAD STREAM QUEUE (${downloads.size})",
                        color = palette.accentSoft,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp,
                        modifier = Modifier.weight(1f)
                    )
                    CyberButton("清理已完成", compact = true, onClick = viewModel::clearFinishedDownloads)
                }
                downloads.take(3).forEach { task ->
                    DownloadTaskRow(
                        task = task,
                        onCancel = { viewModel.cancelDownload(task.id) },
                        onOpen = { docId -> onOpenDocument(docId) }
                    )
                }
            }
        }

        if (ui.error.isNotBlank()) {
            Text(
                text = "[ERR] ${ui.error}",
                color = CyberColors.Red,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                modifier = Modifier.fillMaxWidth().background(palette.card).padding(horizontal = 12.dp, vertical = 6.dp)
            )
        } else if (ui.infoBanner.isNotBlank()) {
            Text(
                text = ">> ${ui.infoBanner}",
                color = palette.accentSoft,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                modifier = Modifier.fillMaxWidth().background(palette.card).padding(horizontal = 12.dp, vertical = 6.dp)
            )
        }

        when (ui.activeTab) {
            NetFetchTab.ARXIV, NetFetchTab.GUTENBERG -> {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CyberTextInput(
                        value = ui.query,
                        onValueChange = viewModel::setQuery,
                        placeholder = if (ui.activeTab == NetFetchTab.ARXIV) {
                            "关键词如: kernel exploit, fuzzing, LLM security..."
                        } else {
                            "书名或作者如: Sherlock, Turing, Sun Tzu..."
                        },
                        modifier = Modifier.weight(1f)
                    )
                    CyberButton(
                        text = if (ui.isLoading) "..." else "FETCH",
                        active = true,
                        enabled = !ui.isLoading,
                        onClick = viewModel::executeSearch
                    )
                }

                // Hacker preset quick queries
                if (ui.activeTab == NetFetchTab.ARXIV) {
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf("Linux kernel exploit", "Android fuzzing", "LLVM obfuscation", "LLM security", "Zero-knowledge").forEach { preset ->
                            CyberButton(preset, compact = true, onClick = {
                                viewModel.setQuery(preset)
                                viewModel.searchArxiv()
                            })
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf("Popular", "Cybernetics", "Cryptography", "Philosophy", "Science Fiction").forEach { preset ->
                            CyberButton(preset, compact = true, onClick = {
                                viewModel.setQuery(if (preset == "Popular") "" else preset)
                                viewModel.searchGutenberg()
                            })
                        }
                    }
                }

                Spacer(Modifier.height(6.dp))
                if (ui.isLoading) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth().height(2.dp), color = palette.accent, trackColor = palette.border)
                }

                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(ui.results, key = { it.id }) { book ->
                        RemoteBookCard(book = book, onDownload = { viewModel.enqueueDownload(book) })
                    }
                }
            }

            NetFetchTab.OPDS -> {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (ui.opdsBrowse != null) {
                        CyberButton("◀ 返回上级", compact = true, onClick = viewModel::opdsGoBack)
                        Text(
                            text = ui.opdsBrowse?.feedTitle.orEmpty(),
                            color = palette.accentSoft,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    } else {
                        Text(
                            text = "已配置的 OPDS 1.2 开源/自建书源",
                            color = palette.muted,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            modifier = Modifier.weight(1f)
                        )
                        CyberButton("+添加自定义源", active = true, compact = true, onClick = { showAddOpds = true })
                    }
                }

                if (ui.isLoading) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth().height(2.dp), color = palette.accent, trackColor = palette.border)
                }

                val browse = ui.opdsBrowse
                if (browse == null) {
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(ui.opdsSources, key = { it.id }) { src ->
                            CyberPanelCard(
                                modifier = Modifier.fillMaxWidth(),
                                onClick = { viewModel.openOpdsUrl(src.url) }
                            ) {
                                Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(src.name, color = CyberColors.Brand, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                        Text(src.url, color = palette.accentSoft, fontFamily = FontFamily.Monospace, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        if (src.description.isNotBlank()) {
                                            Text(src.description, color = palette.muted, fontSize = 11.sp)
                                        }
                                    }
                                    if (!src.builtIn) {
                                        Icon(
                                            Icons.Default.Delete,
                                            contentDescription = "删除书源",
                                            tint = palette.muted,
                                            modifier = Modifier.size(18.dp).clickable { viewModel.deleteOpdsSource(src.id) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(browse.subsections) { sub ->
                            CyberPanelCard(
                                modifier = Modifier.fillMaxWidth(),
                                showPixelNotch = false,
                                onClick = { viewModel.openOpdsUrl(sub.url) }
                            ) {
                                Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text("[DIR] ${sub.title}", color = palette.accentSoft, fontFamily = FontFamily.Monospace, fontSize = 13.sp, modifier = Modifier.weight(1f))
                                    Text("▶", color = palette.muted)
                                }
                            }
                        }
                        items(browse.books, key = { it.id }) { book ->
                            RemoteBookCard(book = book, onDownload = { viewModel.enqueueDownload(book) })
                        }
                        browse.nextPageUrl?.let { nextUrl ->
                            item {
                                CyberButton("加载下一页 NEXT ▶", active = true, onClick = { viewModel.openOpdsUrl(nextUrl) }, modifier = Modifier.fillMaxWidth())
                            }
                        }
                    }
                }
            }

            NetFetchTab.DIRECT -> {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    CyberPanelCard(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "CURL STREAM DOWNLOADER // 大小无限制",
                                color = palette.accentSoft,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp
                            )
                            Text(
                                text = "直接粘贴 EPUB / PDF / MOBI / TXT 直链，或直接输入 arXiv ID（例如 1706.03762 或 https://arxiv.org/abs/2303.08774），64KB 流式写入本地 Vault 并自动探测真实魔数入库。",
                                color = palette.muted,
                                fontSize = 11.sp
                            )
                            CyberTextInput(
                                value = ui.directInput,
                                onValueChange = viewModel::setDirectInput,
                                placeholder = "https://.../*.epub | *.pdf | *.mobi | 1706.03762"
                            )
                            CyberButton(
                                text = "开始流式下载 & 入库",
                                active = true,
                                onClick = viewModel::downloadDirectInput,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }
        }
    }

    if (showAddOpds) {
        AddOpdsDialog(
            onDismiss = { showAddOpds = false },
            onSave = { name, url, desc ->
                viewModel.addOpdsSource(name, url, desc)
                showAddOpds = false
            }
        )
    }
}

@Composable
private fun RemoteBookCard(book: RemoteBookItem, onDownload: () -> Unit) {
    val palette = LocalReaderPalette.current
    CyberPanelCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                HexTagBadge(text = book.format.label, accent = palette.accent)
                if (book.publishedYear.isNotBlank()) HexTagBadge(text = book.publishedYear, accent = palette.muted)
                if (book.category.isNotBlank()) HexTagBadge(text = book.category.take(18), accent = CyberColors.Info)
                if (book.arxivId.isNotBlank()) HexTagBadge(text = "arXiv:${book.arxivId}", accent = CyberColors.Warning)
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = book.title,
                color = CyberColors.Brand,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (book.authors.isNotBlank()) {
                Text(book.authors, color = palette.accentSoft, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (book.summary.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(book.summary, color = palette.muted, fontSize = 11.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                CyberButton(
                    text = "流式下载 -> ${book.targetSpace.code}",
                    active = true,
                    compact = true,
                    onClick = onDownload
                )
            }
        }
    }
}

@Composable
private fun DownloadTaskRow(
    task: DownloadTask,
    onCancel: () -> Unit,
    onOpen: (String) -> Unit
) {
    val palette = LocalReaderPalette.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.panel)
            .border(1.dp, palette.border)
            .padding(8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = task.title,
                color = palette.text,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(6.dp))
            when (task.status) {
                DownloadStatus.COMPLETED -> {
                    task.resultingDocumentId?.let { docId ->
                        CyberButton("打开阅读", active = true, compact = true, onClick = { onOpen(docId) })
                    }
                }
                DownloadStatus.DOWNLOADING, DownloadStatus.QUEUED -> {
                    Icon(
                        Icons.Default.Close,
                        contentDescription = "取消",
                        tint = CyberColors.Red,
                        modifier = Modifier.size(16.dp).clickable(onClick = onCancel)
                    )
                }
                else -> Text(task.status.name, color = palette.muted, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
            }
        }
        Spacer(Modifier.height(3.dp))
        val detail = when (task.status) {
            DownloadStatus.DOWNLOADING -> "${formatByteSize(task.bytesDownloaded)} ${if (task.totalBytes > 0) "/ ${formatByteSize(task.totalBytes)}" else ""} · ${formatByteSize(task.speedBytesPerSec)}/s"
            DownloadStatus.FAILED -> "ERR: ${task.errorMessage}"
            DownloadStatus.COMPLETED -> "DONE // ${formatByteSize(task.bytesDownloaded)} -> ${task.targetSpace.code}"
            else -> task.status.name
        }
        Text(detail, color = if (task.status == DownloadStatus.FAILED) CyberColors.Red else palette.muted, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
        if (task.status == DownloadStatus.DOWNLOADING || task.status == DownloadStatus.IMPORTING) {
            Spacer(Modifier.height(4.dp))
            val frac = task.progressFraction
            if (frac != null) {
                LinearProgressIndicator(progress = { frac }, modifier = Modifier.fillMaxWidth().height(2.dp), color = palette.accent, trackColor = palette.border)
            } else {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth().height(2.dp), color = palette.accent, trackColor = palette.border)
            }
        }
    }
}

@Composable
private fun AddOpdsDialog(
    onDismiss: () -> Unit,
    onSave: (String, String, String) -> Unit
) {
    val palette = LocalReaderPalette.current
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("https://") }
    var desc by remember { mutableStateOf("") }
    Dialog(onDismissRequest = onDismiss) {
        Surface(color = palette.panel, border = BorderStroke(1.dp, palette.accent)) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("ADD CUSTOM OPDS / CALIBRE-WEB FEED", color = palette.accentSoft, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                CyberTextInput(name, { name = it }, "书源名称 (如: My Calibre-Web)")
                CyberTextInput(url, { url = it }, "OPDS Atom XML URL (http/https)")
                CyberTextInput(desc, { desc = it }, "备注说明 (可选)")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CyberButton("保存书源", active = true, onClick = { onSave(name, url, desc) }, modifier = Modifier.weight(1f))
                    CyberButton("取消", onClick = onDismiss)
                }
            }
        }
    }
}
