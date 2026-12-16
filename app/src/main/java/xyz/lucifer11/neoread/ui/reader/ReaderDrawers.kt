package xyz.lucifer11.neoread.ui.reader

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import xyz.lucifer11.neoread.data.model.BookmarkItem
import xyz.lucifer11.neoread.data.model.HighlightColor
import xyz.lucifer11.neoread.data.model.HighlightNote
import xyz.lucifer11.neoread.data.model.TocEntry
import xyz.lucifer11.neoread.engine.SearchHit
import xyz.lucifer11.neoread.ui.theme.CyberButton
import xyz.lucifer11.neoread.ui.theme.CyberColors
import xyz.lucifer11.neoread.ui.theme.CyberTextInput
import xyz.lucifer11.neoread.ui.theme.HexTagBadge
import xyz.lucifer11.neoread.ui.theme.LocalReaderPalette

@Composable
fun TocAndSearchDrawer(
    toc: List<TocEntry>,
    currentUnit: Int,
    searchHits: List<SearchHit>,
    isSearching: Boolean,
    onJumpToUnit: (Int) -> Unit,
    onSearch: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalReaderPalette.current
    var tab by remember { mutableIntStateOf(0) }
    var tocFilter by remember { mutableStateOf("") }
    var searchQuery by remember { mutableStateOf("") }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier.fillMaxWidth().fillMaxHeight(0.86f),
            color = palette.panel,
            border = BorderStroke(1.dp, palette.accent)
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "0xFD // NAVIGATION",
                        color = palette.accentSoft,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "关闭", tint = palette.muted)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    CyberButton("目录 TOC (${toc.size})", active = tab == 0, compact = true, onClick = { tab = 0 }, modifier = Modifier.weight(1f))
                    CyberButton("全文检索 GREP", active = tab == 1, compact = true, onClick = { tab = 1 }, modifier = Modifier.weight(1f))
                }
                Spacer(Modifier.height(8.dp))

                if (tab == 0) {
                    CyberTextInput(tocFilter, { tocFilter = it }, "过滤目录关键词...")
                    Spacer(Modifier.height(8.dp))
                    val filtered = remember(toc, tocFilter) {
                        val q = tocFilter.trim().lowercase()
                        if (q.isEmpty()) toc else toc.filter { it.title.lowercase().contains(q) }
                    }
                    LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        items(filtered, key = { it.id }) { entry ->
                            val isCurrent = entry.unitIndex == currentUnit
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(if (isCurrent) CyberColors.MenuActiveBg else Color.Transparent)
                                    .clickable {
                                        onJumpToUnit(entry.unitIndex)
                                        onDismiss()
                                    }
                                    .padding(
                                        start = (8 + entry.depth.coerceAtMost(4) * 14).dp,
                                        end = 8.dp,
                                        top = 8.dp,
                                        bottom = 8.dp
                                    ),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = entry.title,
                                    color = if (isCurrent) palette.accentSoft else palette.text,
                                    fontFamily = if (entry.depth == 0) FontFamily.Monospace else FontFamily.SansSerif,
                                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                                    fontSize = 12.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = "#${entry.unitIndex + 1}",
                                    color = palette.muted,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 10.sp
                                )
                            }
                            HorizontalDivider(color = palette.border.copy(alpha = 0.4f))
                        }
                    }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        CyberTextInput(searchQuery, { searchQuery = it }, "输入全文检索关键词...", modifier = Modifier.weight(1f))
                        CyberButton("GREP", active = true, compact = true, onClick = { onSearch(searchQuery) })
                    }
                    Spacer(Modifier.height(8.dp))
                    if (isSearching) {
                        Text(">> SCANNING STREAMING CHAPTERS...", color = palette.accentSoft, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                    } else if (searchHits.isEmpty()) {
                        Text("输入关键词点击 GREP 在全书中流式检索。", color = palette.muted, fontSize = 12.sp)
                    } else {
                        LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(searchHits) { hit ->
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(palette.card)
                                        .border(1.dp, palette.border)
                                        .clickable {
                                            onJumpToUnit(hit.unitIndex)
                                            onDismiss()
                                        }
                                        .padding(8.dp)
                                ) {
                                    Text(
                                        text = "${hit.unitTitle} (#${hit.unitIndex + 1})",
                                        color = palette.accentSoft,
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 11.sp
                                    )
                                    Text(
                                        text = "...${hit.snippet}...",
                                        color = palette.text,
                                        fontSize = 12.sp,
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun BookmarksAndNotesDrawer(
    bookmarks: List<BookmarkItem>,
    highlights: List<HighlightNote>,
    onJumpToUnit: (Int, Float) -> Unit,
    onAddCurrentBookmark: () -> Unit,
    onDeleteBookmark: (String) -> Unit,
    onAddManualNote: () -> Unit,
    onDeleteHighlight: (String) -> Unit,
    onExportMarkdown: () -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalReaderPalette.current
    var tab by remember { mutableIntStateOf(0) }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier.fillMaxWidth().fillMaxHeight(0.86f),
            color = palette.panel,
            border = BorderStroke(1.dp, palette.accent)
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "BOOKMARKS & NOTES",
                        color = palette.accentSoft,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        modifier = Modifier.weight(1f)
                    )
                    CyberButton("导出 MD", compact = true, onClick = onExportMarkdown)
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "关闭", tint = palette.muted)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    CyberButton("书签 (${bookmarks.size})", active = tab == 0, compact = true, onClick = { tab = 0 }, modifier = Modifier.weight(1f))
                    CyberButton("批注与笔记 (${highlights.size})", active = tab == 1, compact = true, onClick = { tab = 1 }, modifier = Modifier.weight(1f))
                }
                Spacer(Modifier.height(8.dp))

                if (tab == 0) {
                    CyberButton("+ 收藏当前位置为书签", active = true, onClick = onAddCurrentBookmark, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(8.dp))
                    LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(bookmarks, key = { it.id }) { bm ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(palette.card)
                                    .border(1.dp, palette.border)
                                    .clickable {
                                        onJumpToUnit(bm.unitIndex, bm.scrollFraction)
                                        onDismiss()
                                    }
                                    .padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(bm.label, color = palette.accentSoft, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                                    if (bm.excerpt.isNotBlank()) {
                                        Text(bm.excerpt, color = palette.muted, fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                                IconButton(onClick = { onDeleteBookmark(bm.id) }) {
                                    Icon(Icons.Default.Delete, contentDescription = "删除", tint = palette.muted, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                } else {
                    CyberButton("+ 新建当前页/章 Markdown 笔记", active = true, onClick = onAddManualNote, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(8.dp))
                    LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(highlights, key = { it.id }) { hl ->
                            val badgeColor = Color(android.graphics.Color.parseColor(hl.color.hex))
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(palette.card)
                                    .border(1.dp, palette.border)
                                    .clickable {
                                        onJumpToUnit(hl.unitIndex, 0f)
                                        onDismiss()
                                    }
                                    .padding(10.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    HexTagBadge(text = "UNIT #${hl.unitIndex + 1} · ${hl.color.label}", accent = badgeColor)
                                    Spacer(Modifier.weight(1f))
                                    Icon(
                                        Icons.Default.Delete,
                                        contentDescription = "删除",
                                        tint = palette.muted,
                                        modifier = Modifier.size(16.dp).clickable { onDeleteHighlight(hl.id) }
                                    )
                                }
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = "> ${hl.anchorText}",
                                    color = palette.muted,
                                    fontSize = 11.sp,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (hl.noteMarkdown.isNotBlank()) {
                                    Spacer(Modifier.height(4.dp))
                                    Text(text = hl.noteMarkdown, color = palette.text, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun NoteEditorDialog(
    initialQuote: String,
    onDismiss: () -> Unit,
    onSave: (String, String, HighlightColor) -> Unit
) {
    val palette = LocalReaderPalette.current
    var quote by remember { mutableStateOf(initialQuote) }
    var note by remember { mutableStateOf("") }
    var color by remember { mutableStateOf(HighlightColor.CRIMSON) }

    Dialog(onDismissRequest = onDismiss) {
        Surface(color = palette.panel, border = BorderStroke(1.dp, palette.accent)) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("HIGHLIGHT & MARKDOWN NOTE", color = palette.accentSoft, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    HighlightColor.entries.forEach { hc ->
                        val c = Color(android.graphics.Color.parseColor(hc.hex))
                        Box(
                            modifier = Modifier
                                .size(26.dp)
                                .background(c)
                                .border(if (color == hc) 2.dp else 1.dp, if (color == hc) Color.White else palette.border)
                                .clickable { color = hc }
                        )
                    }
                }
                CyberTextInput(quote, { quote = it }, "摘录原文片段...", singleLine = false, minHeight = 72.dp)
                CyberTextInput(note, { note = it }, "写下你的 Markdown 批注 / 推导 / 漏洞笔记...", singleLine = false, minHeight = 110.dp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CyberButton("保存批注", active = true, onClick = { onSave(quote, note, color) }, modifier = Modifier.weight(1f))
                    CyberButton("取消", onClick = onDismiss)
                }
            }
        }
    }
}
