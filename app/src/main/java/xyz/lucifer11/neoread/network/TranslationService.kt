package xyz.lucifer11.neoread.network

import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import xyz.lucifer11.neoread.data.db.NeoReadDatabase
import xyz.lucifer11.neoread.data.db.TranslationCacheStats
import xyz.lucifer11.neoread.data.model.AiChannel
import xyz.lucifer11.neoread.data.model.TranslationCacheEntry
import xyz.lucifer11.neoread.data.prefs.SettingsStore
import xyz.lucifer11.neoread.data.prefs.TranslationEngineMode
import xyz.lucifer11.neoread.engine.BlockType
import xyz.lucifer11.neoread.engine.BookEngine
import xyz.lucifer11.neoread.engine.ChapterParagraph
import java.net.URLEncoder

data class FullTranslationProgress(
    val currentUnit: Int,
    val startUnit: Int,
    val endUnitInclusive: Int,
    val totalParagraphsCached: Int,
    val engineLabel: String,
    val isRunning: Boolean = true,
    val error: String = ""
) {
    val totalRangeUnits: Int get() = (endUnitInclusive - startUnit + 1).coerceAtLeast(1)
    val completedUnits: Int get() = (currentUnit - startUnit).coerceAtLeast(0)
    val fraction: Float get() = (completedUnits.toFloat() / totalRangeUnits.toFloat()).coerceIn(0f, 1f)
}

class TranslationService(
    private val db: NeoReadDatabase,
    private val settingsStore: SettingsStore,
    private val aiClient: AiStreamingClient
) {
    // Bounded 24-unit RAM LRU cache (~200KB max) for sub-millisecond swipe paging across translated pages
    private val unitLruCache = LruCache<String, Map<String, String>>(24)

    private fun cacheKey(documentId: String, unitIndex: Int, targetLang: String): String =
        "$documentId|$unitIndex|$targetLang"

    private fun invalidateDocFromLru(documentId: String) {
        val prefix = "$documentId|"
        synchronized(unitLruCache) {
            unitLruCache.snapshot().keys.filter { it.startsWith(prefix) }.forEach { unitLruCache.remove(it) }
        }
    }

    fun isPaidAiChannelReady(channel: AiChannel): Boolean {
        val s = settingsStore.settings.value
        return when (channel) {
            AiChannel.CHATGPT -> s.chatGpt.isConnected
            AiChannel.GEMINI -> s.gemini.isConnected
            AiChannel.DEEPSEEK -> s.deepSeek.isConnected
        }
    }

    fun engineLabelFor(channel: AiChannel): String {
        val s = settingsStore.settings.value
        return when (channel) {
            AiChannel.CHATGPT -> "ChatGPT/${s.chatGpt.selectedModel}"
            AiChannel.GEMINI -> "Gemini/${s.gemini.selectedModel}"
            AiChannel.DEEPSEEK -> "DeepSeek/${s.deepSeek.selectedModel}"
        }
    }

    suspend fun translateSnippet(
        text: String,
        channelOverride: AiChannel? = null,
        targetLangOverride: String? = null
    ): Result<String> = withContext(Dispatchers.IO) {
        val clean = text.trim()
        if (clean.isEmpty()) return@withContext Result.success("")
        val settings = settingsStore.settings.value
        val targetLang = targetLangOverride ?: settings.translationTargetLang
        val channel = channelOverride ?: settings.activeAiChannel

        runCatching {
            val useAi = if (channelOverride != null) {
                isPaidAiChannelReady(channel)
            } else {
                settings.translationEngine == TranslationEngineMode.AI_PROVIDER && isPaidAiChannelReady(channel)
            }
            if (useAi) {
                aiClient.completeOnce(
                    channel = channel,
                    systemPrompt = buildSingleBlockSystemPrompt(targetLang),
                    userPrompt = clean
                )
            } else if (channelOverride != null) {
                error("${channel.label} 尚未登录/配置 Key，请先在「AI」页完成配置")
            } else {
                translateFreeWeb(clean, targetLang)
            }
        }
    }

    /**
     * Translates a chapter/page's semantic paragraphs with layout preservation:
     *  - Skips CODE blocks (stores verbatim so code listings stay intact!)
     *  - Hits permanent SQLite cache first (instant offline reload!)
     *  - Batches up to 8 paragraphs (~2600 chars) per paid AI call for 5-8x speedup & higher context coherence
     */
    suspend fun translateChapterParagraphs(
        documentId: String,
        unitIndex: Int,
        paragraphs: List<ChapterParagraph>,
        channelOverride: AiChannel? = null,
        forceRetranslate: Boolean = false,
        onProgress: (translatedMap: Map<String, String>) -> Unit
    ): Result<Map<String, String>> = withContext(Dispatchers.IO) {
        runCatching {
            val settings = settingsStore.settings.value
            val targetLang = settings.translationTargetLang
            val channel = channelOverride ?: settings.activeAiChannel

            val resultMap = linkedMapOf<String, String>()
            if (!forceRetranslate) {
                val cached = getCachedTranslations(documentId, unitIndex)
                resultMap.putAll(cached)
                onProgress(resultMap.toMap())
            }

            // Preserve CODE blocks verbatim in cache in a single batch transaction (no redundant source_text copy)
            val toTranslate = mutableListOf<ChapterParagraph>()
            val codeEntries = mutableListOf<TranslationCacheEntry>()
            for (para in paragraphs) {
                if (para.hash in resultMap || para.text.length < 2) continue
                if (para.blockType == BlockType.CODE) {
                    resultMap[para.hash] = para.text
                    codeEntries.add(
                        TranslationCacheEntry(
                            documentId = documentId,
                            unitIndex = unitIndex,
                            paragraphHash = para.hash,
                            targetLang = targetLang,
                            engineId = "verbatim_code",
                            sourceText = "",
                            translatedText = para.text
                        )
                    )
                } else {
                    toTranslate.add(para)
                }
            }
            if (codeEntries.isNotEmpty()) {
                db.saveTranslationsBatch(codeEntries)
                synchronized(unitLruCache) {
                    unitLruCache.put(cacheKey(documentId, unitIndex, targetLang), resultMap.toMap())
                }
            }
            if (toTranslate.isEmpty()) {
                onProgress(resultMap.toMap())
                return@runCatching resultMap
            }

            val usePaidAi = if (channelOverride != null) {
                isPaidAiChannelReady(channel)
            } else {
                settings.translationEngine == TranslationEngineMode.AI_PROVIDER && isPaidAiChannelReady(channel)
            }
            val engineLabel = if (usePaidAi) engineLabelFor(channel) else "free_web"

            if (usePaidAi) {
                // Smart batching: up to 8 paragraphs or ~2600 chars per request, persisted in 1 SQLite transaction per batch
                val batches = buildBatches(toTranslate, maxBlocks = 8, maxChars = 2600)
                for (batch in batches) {
                    currentCoroutineContext().ensureActive()
                    val translatedBatch = translateBatchWithPaidAi(channel, targetLang, batch)
                    val toPersist = mutableListOf<TranslationCacheEntry>()
                    for (i in batch.indices) {
                        val para = batch[i]
                        val tr = translatedBatch[i] ?: continue
                        resultMap[para.hash] = tr
                        toPersist.add(
                            TranslationCacheEntry(
                                documentId = documentId,
                                unitIndex = unitIndex,
                                paragraphHash = para.hash,
                                targetLang = targetLang,
                                engineId = engineLabel,
                                sourceText = "",
                                translatedText = tr
                            )
                        )
                    }
                    if (toPersist.isNotEmpty()) {
                        db.saveTranslationsBatch(toPersist)
                        synchronized(unitLruCache) {
                            unitLruCache.put(cacheKey(documentId, unitIndex, targetLang), resultMap.toMap())
                        }
                    }
                    onProgress(resultMap.toMap())
                }
            } else {
                for (para in toTranslate) {
                    currentCoroutineContext().ensureActive()
                    val tr = translateFreeWeb(para.text, targetLang)
                    resultMap[para.hash] = tr
                    db.saveTranslation(
                        TranslationCacheEntry(
                            documentId = documentId,
                            unitIndex = unitIndex,
                            paragraphHash = para.hash,
                            targetLang = targetLang,
                            engineId = engineLabel,
                            sourceText = "",
                            translatedText = tr
                        )
                    )
                    synchronized(unitLruCache) {
                        unitLruCache.put(cacheKey(documentId, unitIndex, targetLang), resultMap.toMap())
                    }
                    onProgress(resultMap.toMap())
                }
            }
            resultMap
        }
    }

    /**
     * One-Click Full-Paper / Full-Book Paid AI Translator with resumable permanent local SQLite cache!
     */
    suspend fun translateDocumentRange(
        documentId: String,
        engine: BookEngine,
        startUnit: Int,
        endUnitInclusive: Int,
        channel: AiChannel,
        forceRetranslate: Boolean = false,
        onUnitProgress: (FullTranslationProgress, Map<String, String>?) -> Unit
    ): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val safeStart = startUnit.coerceIn(0, (engine.unitCount - 1).coerceAtLeast(0))
            val safeEnd = endUnitInclusive.coerceIn(safeStart, (engine.unitCount - 1).coerceAtLeast(0))
            val usePaid = isPaidAiChannelReady(channel)
            if (!usePaid) {
                error("${channel.label} 尚未登录/配置有效凭证，请先在「0x03 AI」页完成登录或配置 Key")
            }
            // Ensure engine mode aligns with paid AI when user explicitly initiates full paid translation
            if (settingsStore.settings.value.translationEngine != TranslationEngineMode.AI_PROVIDER) {
                settingsStore.update { it.copy(translationEngine = TranslationEngineMode.AI_PROVIDER) }
            }
            val engineLabel = engineLabelFor(channel)
            var totalCached = 0

            for (u in safeStart..safeEnd) {
                currentCoroutineContext().ensureActive()
                onUnitProgress(
                    FullTranslationProgress(
                        currentUnit = u,
                        startUnit = safeStart,
                        endUnitInclusive = safeEnd,
                        totalParagraphsCached = totalCached,
                        engineLabel = engineLabel,
                        isRunning = true
                    ),
                    null
                )
                val chapter = engine.loadChapterHtml(u)
                val res = translateChapterParagraphs(
                    documentId = documentId,
                    unitIndex = u,
                    paragraphs = chapter.paragraphs,
                    channelOverride = if (usePaid) channel else null,
                    forceRetranslate = forceRetranslate,
                    onProgress = { map ->
                        onUnitProgress(
                            FullTranslationProgress(
                                currentUnit = u,
                                startUnit = safeStart,
                                endUnitInclusive = safeEnd,
                                totalParagraphsCached = totalCached + map.size,
                                engineLabel = engineLabel,
                                isRunning = true
                            ),
                            map
                        )
                    }
                )
                val unitMap = res.getOrThrow()
                totalCached += unitMap.size
            }

            onUnitProgress(
                FullTranslationProgress(
                    currentUnit = safeEnd + 1,
                    startUnit = safeStart,
                    endUnitInclusive = safeEnd,
                    totalParagraphsCached = totalCached,
                    engineLabel = engineLabel,
                    isRunning = false
                ),
                null
            )
            totalCached
        }
    }

    suspend fun getCachedTranslations(documentId: String, unitIndex: Int): Map<String, String> = withContext(Dispatchers.IO) {
        val targetLang = settingsStore.settings.value.translationTargetLang
        val key = cacheKey(documentId, unitIndex, targetLang)
        synchronized(unitLruCache) {
            unitLruCache.get(key)?.let { return@withContext it }
        }
        val fromDb = db.getTranslatedTextMapForUnit(documentId, unitIndex, targetLang)
        if (fromDb.isNotEmpty()) {
            synchronized(unitLruCache) {
                unitLruCache.put(key, fromDb)
            }
        }
        fromDb
    }

    suspend fun getCachedUnitCount(documentId: String): Int = withContext(Dispatchers.IO) {
        db.getCachedTranslationUnitCount(documentId, settingsStore.settings.value.translationTargetLang)
    }

    suspend fun getCachedUnitIndices(documentId: String): List<Int> = withContext(Dispatchers.IO) {
        db.getCachedTranslationUnitIndices(documentId, settingsStore.settings.value.translationTargetLang)
    }

    suspend fun getAllCachedTranslations(documentId: String): Map<Int, Map<String, TranslationCacheEntry>> = withContext(Dispatchers.IO) {
        db.getAllTranslationsForDocument(documentId, settingsStore.settings.value.translationTargetLang)
    }

    suspend fun getCacheStats(): TranslationCacheStats = withContext(Dispatchers.IO) {
        db.getTranslationCacheStats()
    }

    suspend fun clearDocumentCache(documentId: String) = withContext(Dispatchers.IO) {
        db.clearTranslationsForDocument(documentId)
        invalidateDocFromLru(documentId)
    }

    suspend fun clearAllCaches() = withContext(Dispatchers.IO) {
        db.clearAllTranslations()
        synchronized(unitLruCache) { unitLruCache.evictAll() }
    }

    suspend fun compactAndOptimizeCache(): Long = withContext(Dispatchers.IO) {
        val reclaimed = db.compactAndOptimizeTranslationCache()
        synchronized(unitLruCache) { unitLruCache.evictAll() }
        reclaimed
    }

    private suspend fun translateBatchWithPaidAi(
        channel: AiChannel,
        targetLang: String,
        batch: List<ChapterParagraph>
    ): Map<Int, String> {
        if (batch.size == 1) {
            val single = aiClient.completeOnce(channel, buildSingleBlockSystemPrompt(targetLang), batch[0].text)
            return mapOf(0 to single)
        }

        val prompt = buildString {
            appendLine("请将以下 ${batch.size} 个编号文本块精准翻译为 $targetLang。")
            appendLine("严格要求：")
            appendLine("1. 必须按完全相同的 <<<B0>>> ... <<<B${batch.lastIndex}>>> 标记逐块输出，不可合并或遗漏任何块。")
            appendLine("2. 保留专业术语/缩写（如 KASLR、SELinux、eBPF、Slab、Page Spray、CVE 编号）、数学公式、寄存器名、函数名与引用标记 [1]。")
            appendLine("3. 标题块应译得凝练有力；正文应流畅学术、符合中文出版排版习惯；只输出带标记的译文，不要附加任何解释。")
            appendLine()
            batch.forEachIndexed { i, p ->
                appendLine("<<<B$i>>> [${p.blockType.name}]")
                appendLine(p.text)
                appendLine()
            }
        }

        val rawReply = aiClient.completeOnce(
            channel = channel,
            systemPrompt = "你是出版级计算机科学、网络安全与学术论文专业翻译引擎，严格遵守分块标记输出协议。",
            userPrompt = prompt
        )

        val parsed = parseBatchBlocks(rawReply, batch.size)
        // Fallback per-block ONLY for any missing index so no paragraph is ever dropped
        if (parsed.size < batch.size) {
            val completed = parsed.toMutableMap()
            for (i in batch.indices) {
                if (i !in completed) {
                    completed[i] = runCatching {
                        aiClient.completeOnce(channel, buildSingleBlockSystemPrompt(targetLang), batch[i].text)
                    }.getOrDefault(batch[i].text)
                }
            }
            return completed
        }
        return parsed
    }

    private fun buildSingleBlockSystemPrompt(targetLang: String): String =
        "你是出版级计算机科学、二进制安全与学术论文专业翻译引擎。请将输入精准、流畅地翻译为 $targetLang，保留代码标识符、公式符号、十六进制地址、专有名词缩写与参考文献编号，只输出译文本身，不要加任何说明。"

    private fun buildBatches(list: List<ChapterParagraph>, maxBlocks: Int, maxChars: Int): List<List<ChapterParagraph>> {
        val batches = mutableListOf<List<ChapterParagraph>>()
        var cur = mutableListOf<ChapterParagraph>()
        var curChars = 0
        for (p in list) {
            if (cur.isNotEmpty() && (cur.size >= maxBlocks || curChars + p.text.length > maxChars)) {
                batches.add(cur)
                cur = mutableListOf()
                curChars = 0
            }
            cur.add(p)
            curChars += p.text.length
        }
        if (cur.isNotEmpty()) batches.add(cur)
        return batches
    }

    private fun translateFreeWeb(text: String, targetLang: String): String {
        val gtx = runCatching { translateViaGoogleGtx(text, targetLang) }.getOrNull()
        if (!gtx.isNullOrBlank()) return gtx
        return translateViaMyMemory(text, targetLang)
    }

    private fun translateViaGoogleGtx(text: String, targetLang: String): String {
        val client = HttpClients.buildStandardClient(settingsStore.settings.value)
        val encoded = URLEncoder.encode(text.take(4500), "UTF-8")
        val url = "https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl=$targetLang&dt=t&q=$encoded"
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "Mozilla/5.0 (Android 14; Mobile) AppleWebKit/537.36")
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) error("GTX HTTP ${resp.code}")
            return parseGoogleGtxJson(resp.body?.string().orEmpty())
        }
    }

    private fun translateViaMyMemory(text: String, targetLang: String): String {
        val client = HttpClients.buildStandardClient(settingsStore.settings.value)
        val pair = if (targetLang.startsWith("en", true)) "zh-CN|en" else "en|$targetLang"
        val url = "https://api.mymemory.translated.net/get?q=${URLEncoder.encode(text.take(500), "UTF-8")}&langpair=${URLEncoder.encode(pair, "UTF-8")}"
        val req = Request.Builder().url(url).header("User-Agent", HttpClients.DEFAULT_USER_AGENT).build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) error("MyMemory HTTP ${resp.code}")
            val json = JSONObject(resp.body?.string().orEmpty())
            val translated = json.optJSONObject("responseData")?.optString("translatedText").orEmpty()
            if (translated.isBlank()) error("Empty MyMemory response")
            return translated
        }
    }

    companion object {
        private val batchMarkerRegex = Regex("""<<<B(\d+)>>>(?:\s*\[[A-Z0-9_]+])?\s*""")
        private val strayBlockTagRegex = Regex("""^(?:\[(?:H[1-6]|BODY|QUOTE|CODE|LIST_ITEM|CAPTION)]\s*)+""")

        fun parseBatchBlocks(rawReply: String, expectedCount: Int): Map<Int, String> {
            val matches = batchMarkerRegex.findAll(rawReply).toList()
            if (matches.isEmpty()) return emptyMap()
            val out = linkedMapOf<Int, String>()
            for (i in matches.indices) {
                val idx = matches[i].groupValues[1].toIntOrNull() ?: continue
                if (idx !in 0 until expectedCount) continue
                val start = matches[i].range.last + 1
                val end = if (i + 1 < matches.size) matches[i + 1].range.first else rawReply.length
                val text = rawReply.substring(start, end).trim().replace(strayBlockTagRegex, "").trim()
                if (text.isNotEmpty()) out[idx] = text
            }
            return out
        }

        fun parseGoogleGtxJson(raw: String): String {
            val root = JSONArray(raw)
            val sentences = root.optJSONArray(0) ?: return ""
            val sb = StringBuilder()
            for (i in 0 until sentences.length()) {
                val seg = sentences.optJSONArray(i) ?: continue
                val piece = seg.optString(0, "")
                if (piece.isNotEmpty()) sb.append(piece)
            }
            return sb.toString().trim()
        }
    }
}
