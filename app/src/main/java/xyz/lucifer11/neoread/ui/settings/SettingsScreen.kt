package xyz.lucifer11.neoread.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.launch
import xyz.lucifer11.neoread.data.db.TranslationCacheStats
import xyz.lucifer11.neoread.data.model.AiChannel
import xyz.lucifer11.neoread.data.model.StorageMode
import xyz.lucifer11.neoread.data.prefs.ReaderFontFamily
import xyz.lucifer11.neoread.data.prefs.ReaderThemeId
import xyz.lucifer11.neoread.data.prefs.SettingsStore
import xyz.lucifer11.neoread.data.prefs.TranslationEngineMode
import xyz.lucifer11.neoread.network.TranslationService
import xyz.lucifer11.neoread.ui.theme.CyberBrandTitle
import xyz.lucifer11.neoread.ui.theme.CyberButton
import xyz.lucifer11.neoread.ui.theme.CyberColors
import xyz.lucifer11.neoread.ui.theme.CyberPanelCard
import xyz.lucifer11.neoread.ui.theme.CyberTextInput
import xyz.lucifer11.neoread.ui.theme.HexTagBadge
import xyz.lucifer11.neoread.ui.theme.LocalReaderPalette
import java.util.Locale

@Composable
fun SettingsScreen(
    settingsStore: SettingsStore,
    translationService: TranslationService,
    vaultPath: String,
    onJumpToAiTab: () -> Unit = {}
) {
    val settings by settingsStore.settings.collectAsState()
    val palette = LocalReaderPalette.current
    val scope = rememberCoroutineScope()
    var proxyHost by remember(settings.httpProxyHost) { mutableStateOf(settings.httpProxyHost) }
    var proxyPort by remember(settings.httpProxyPort) { mutableStateOf(if (settings.httpProxyPort > 0) settings.httpProxyPort.toString() else "") }
    var cacheStats by remember { mutableStateOf<TranslationCacheStats?>(null) }
    var cacheBusy by remember { mutableStateOf(false) }
    var cacheMessage by remember { mutableStateOf("") }
    var showClearAllConfirm by remember { mutableStateOf(false) }

    fun reloadCacheStats() {
        scope.launch {
            cacheStats = translationService.getCacheStats()
        }
    }

    LaunchedEffect(Unit) {
        reloadCacheStats()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.panel.copy(alpha = 0.92f))
                .border(1.dp, palette.border)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CyberBrandTitle(
                title = "SYS_CFG // 0xFD",
                subtitle = "THEMES · HD TYPOGRAPHY · CACHE DB · AI · VAULT",
                modifier = Modifier.weight(1f)
            )
        }

        // Theme & Reading Clarity
        CyberPanelCard(modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp)) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("0x01 // VISUAL THEME & HD CLARITY", color = palette.accentSoft, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                ReaderThemeId.entries.chunked(2).forEach { pair ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        pair.forEach { tid ->
                            CyberButton(
                                text = tid.label,
                                active = settings.themeId == tid,
                                compact = true,
                                onClick = { settingsStore.update { it.copy(themeId = tid) } },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ReaderFontFamily.entries.forEach { ff ->
                        CyberButton(
                            text = ff.label,
                            active = settings.fontFamily == ff,
                            compact = true,
                            onClick = { settingsStore.update { it.copy(fontFamily = ff) } },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    CyberButton(
                        text = "PDF自动切白边: ${if (settings.pdfAutoCropMargins) "ON" else "OFF"}",
                        active = settings.pdfAutoCropMargins,
                        compact = true,
                        onClick = { settingsStore.update { it.copy(pdfAutoCropMargins = !it.pdfAutoCropMargins) } },
                        modifier = Modifier.weight(1f)
                    )
                    CyberButton(
                        text = "音量键翻页: ${if (settings.volumeKeyPaging) "ON" else "OFF"}",
                        active = settings.volumeKeyPaging,
                        compact = true,
                        onClick = { settingsStore.update { it.copy(volumeKeyPaging = !it.volumeKeyPaging) } },
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    CyberButton(
                        text = "Gargantua 黑洞氛围: ${if (settings.gargantuaAmbientEnabled) "ON" else "OFF"}",
                        active = settings.gargantuaAmbientEnabled,
                        compact = true,
                        onClick = { settingsStore.update { it.copy(gargantuaAmbientEnabled = !it.gargantuaAmbientEnabled) } },
                        modifier = Modifier.weight(1f)
                    )
                    CyberButton(
                        text = "复古CRT噪点+扫描线: ${if (settings.crtEffectEnabled) "ON" else "OFF"}",
                        active = settings.crtEffectEnabled,
                        compact = true,
                        onClick = { settingsStore.update { it.copy(crtEffectEnabled = !it.crtEffectEnabled) } },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // Translation Engine & High-Performance Cache Telemetry / Optimizer
        CyberPanelCard(modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp)) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("0x02 // TRANSLATION ENGINE & CACHE OPTIMIZER", color = palette.accentSoft, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                TranslationEngineMode.entries.forEach { mode ->
                    CyberButton(
                        text = mode.label,
                        active = settings.translationEngine == mode,
                        compact = true,
                        onClick = { settingsStore.update { it.copy(translationEngine = mode) } },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Text("目标语言 Target Language", color = palette.muted, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("zh-CN" to "简体中文", "en" to "English", "ja" to "日本語", "ru" to "Русский").forEach { (code, name) ->
                        CyberButton(
                            text = name,
                            active = settings.translationTargetLang == code,
                            compact = true,
                            onClick = { settingsStore.update { it.copy(translationTargetLang = code) } },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                HorizontalDivider(color = palette.border)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "SQLITE 永久译文缓存监控 (v2 索引 + 64MB MMAP + 24页 LRU)",
                        color = palette.accentSoft,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        modifier = Modifier.weight(1f)
                    )
                    CyberButton("刷新", compact = true, onClick = ::reloadCacheStats)
                }

                val st = cacheStats
                Column(
                    modifier = Modifier.fillMaxWidth().background(palette.codeBg).border(1.dp, palette.border).padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (st == null) {
                        Text("正在统计缓存...", color = palette.muted, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                    } else {
                        Text(
                            text = "已缓存: ${st.cachedDocCount} 份文档 · ${st.totalUnits} 页/章 · ${st.totalParagraphs} 译段",
                            color = CyberColors.Brand,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp
                        )
                        Text(
                            text = "译文净重: ${formatBytes(st.estimatedTextBytes)} · DB文件: ${formatBytes(st.dbFileBytes)} · WAL: ${formatBytes(st.walFileBytes)}",
                            color = palette.muted,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp
                        )
                    }
                    if (cacheMessage.isNotBlank()) {
                        Text(">> $cacheMessage", color = CyberColors.Success, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    CyberButton(
                        text = if (cacheBusy) "压缩优化中..." else "一键深度瘦身 + VACUUM",
                        active = true,
                        enabled = !cacheBusy,
                        compact = true,
                        onClick = {
                            scope.launch {
                                cacheBusy = true
                                val freed = translationService.compactAndOptimizeCache()
                                cacheStats = translationService.getCacheStats()
                                cacheMessage = "深度瘦身 + VACUUM + ANALYZE 完成，回收 ${formatBytes(freed)}"
                                cacheBusy = false
                            }
                        },
                        modifier = Modifier.weight(1.4f)
                    )
                    CyberButton(
                        text = "清空全部缓存",
                        enabled = !cacheBusy && (st?.totalParagraphs ?: 0) > 0,
                        compact = true,
                        onClick = { showClearAllConfirm = true },
                        modifier = Modifier.weight(1f)
                    )
                }

                if (st != null && st.perDoc.isNotEmpty()) {
                    Text("按文档清理缓存 (${st.perDoc.size}):", color = palette.muted, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
                    st.perDoc.take(10).forEach { item ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(palette.card)
                                .border(1.dp, palette.border)
                                .padding(horizontal = 8.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.title,
                                    color = palette.text,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${item.unitCount} 单元 · ${item.paragraphCount} 段 · ${formatBytes(item.textBytes)}",
                                    color = palette.muted,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 9.sp
                                )
                            }
                            CyberButton(
                                text = "清理",
                                compact = true,
                                enabled = !cacheBusy,
                                onClick = {
                                    scope.launch {
                                        cacheBusy = true
                                        translationService.clearDocumentCache(item.documentId)
                                        cacheStats = translationService.getCacheStats()
                                        cacheMessage = "已清理《${item.title.take(20)}》缓存（原文与书签不受影响）"
                                        cacheBusy = false
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }

        // Native 3-Channel AI Summary
        CyberPanelCard(modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp)) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "0x03 // NATIVE AI CHANNELS (3)",
                        color = palette.accentSoft,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp,
                        modifier = Modifier.weight(1f)
                    )
                    CyberButton("管理登录/Key ▶", active = true, compact = true, onClick = onJumpToAiTab)
                }
                listOf(
                    Triple(AiChannel.CHATGPT, settings.chatGpt.isConnected, settings.chatGpt.statusLabel),
                    Triple(AiChannel.GEMINI, settings.gemini.isConnected, settings.gemini.statusLabel),
                    Triple(AiChannel.DEEPSEEK, settings.deepSeek.isConnected, settings.deepSeek.statusLabel)
                ).forEach { (ch, ready, desc) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(if (settings.activeAiChannel == ch) CyberColors.MenuActiveBg else palette.card)
                            .border(1.dp, if (settings.activeAiChannel == ch) palette.accent else palette.border)
                            .padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        HexTagBadge(
                            text = if (ready) "ON" else "OFF",
                            accent = if (ready) CyberColors.Success else CyberColors.Muted
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(ch.label, color = CyberColors.Brand, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            Text(desc, color = palette.muted, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
                        }
                        CyberButton(
                            text = if (settings.activeAiChannel == ch) "默认" else "设为默认",
                            active = settings.activeAiChannel == ch,
                            compact = true,
                            onClick = { settingsStore.update { it.copy(activeAiChannel = ch) } }
                        )
                    }
                }
            }
        }

        // Proxy & Storage Vault Diagnostics
        CyberPanelCard(modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp)) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("0x04 // NETWORK PROXY & LOCAL VAULT", color = palette.accentSoft, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    CyberTextInput(proxyHost, { proxyHost = it }, "HTTP代理Host (如 127.0.0.1)", modifier = Modifier.weight(1.4f))
                    CyberTextInput(proxyPort, { proxyPort = it.filter(Char::isDigit) }, "端口(7890)", modifier = Modifier.weight(0.8f))
                    CyberButton(
                        text = "保存",
                        active = true,
                        compact = true,
                        onClick = {
                            settingsStore.update {
                                it.copy(
                                    httpProxyHost = proxyHost.trim(),
                                    httpProxyPort = proxyPort.toIntOrNull() ?: 0
                                )
                            }
                        }
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    CyberButton(
                        text = "默认导入: 流式写入 Vault",
                        active = settings.importStorageMode == StorageMode.VAULT_COPY,
                        compact = true,
                        onClick = { settingsStore.update { it.copy(importStorageMode = StorageMode.VAULT_COPY) } },
                        modifier = Modifier.weight(1f)
                    )
                    CyberButton(
                        text = "默认导入: 零拷贝 SAF 直连",
                        active = settings.importStorageMode == StorageMode.DIRECT_SAF_URI,
                        compact = true,
                        onClick = { settingsStore.update { it.copy(importStorageMode = StorageMode.DIRECT_SAF_URI) } },
                        modifier = Modifier.weight(1f)
                    )
                }
                HorizontalDivider(color = palette.border)
                Text("LOCAL VAULT PATH:", color = palette.muted, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
                Text(vaultPath, color = palette.accentSoft, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    HexTagBadge("DroidNeoRead v1.2-0xfd")
                    HexTagBadge("SQLite v2 MMAP")
                    HexTagBadge("KernelSU Ready")
                }
            }
        }
    }

    if (showClearAllConfirm) {
        Dialog(onDismissRequest = { showClearAllConfirm = false }) {
            Surface(color = palette.panel, border = BorderStroke(1.dp, CyberColors.Red)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("0xFD // 确认清空全部翻译缓存", color = CyberColors.Red, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    Text("仅清空本地译文缓存并执行 VACUUM，不会删除你的原始书籍、已导出 PDF、书签或笔记。", color = palette.text, fontSize = 12.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CyberButton(
                            text = "确认清空",
                            active = true,
                            onClick = {
                                showClearAllConfirm = false
                                scope.launch {
                                    cacheBusy = true
                                    translationService.clearAllCaches()
                                    val freed = translationService.compactAndOptimizeCache()
                                    cacheStats = translationService.getCacheStats()
                                    cacheMessage = "已清空全部译文缓存并回收 ${formatBytes(freed)}"
                                    cacheBusy = false
                                }
                            },
                            modifier = Modifier.weight(1f)
                        )
                        CyberButton("取消", onClick = { showClearAllConfirm = false }, modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

private fun formatBytes(bytes: Long): String = when {
    bytes >= 1024L * 1024L * 1024L -> String.format(Locale.US, "%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0))
    bytes >= 1024L * 1024L -> String.format(Locale.US, "%.2f MB", bytes / (1024.0 * 1024.0))
    bytes >= 1024L -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
    else -> "$bytes B"
}
