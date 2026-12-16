package xyz.lucifer11.neoread.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.LruCache
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import xyz.lucifer11.neoread.data.model.DocFormat
import xyz.lucifer11.neoread.data.model.TocEntry
import java.io.File

/**
 * Dual-layer unlimited-size PDF engine:
 *  1) Rendering: Android native PdfRenderer over ParcelFileDescriptor (C++ PDFium mmap, zero full-file RAM load)
 *     with a strict Mutex and bounded 4-page LRU Bitmap cache.
 *  2) Text & Outline/TOC extraction: PdfBox-Android opened with MemoryUsageSetting.setupTempFileOnly()
 *     so scratch streams stay on disk rather than Java heap, supporting multi-hundred-MB textbooks & papers.
 */
class PdfBookEngine private constructor(
    private val pfd: ParcelFileDescriptor,
    private val renderer: PdfRenderer,
    private val pdfBoxDoc: PDDocument?,
    override val title: String,
    override val author: String,
    override val toc: List<TocEntry>
) : BookEngine {

    private val renderMutex = Mutex()
    private val textMutex = Mutex()

    // Bounded LRU cache (at most 4 rendered page bitmaps to keep memory tight even on high-DPI displays)
    private val bitmapCache = object : LruCache<String, Bitmap>(4) {
        override fun entryRemoved(evicted: Boolean, key: String?, oldValue: Bitmap?, newValue: Bitmap?) {
            // Do not recycle while Compose ImageBitmap might still draw the previous frame; GC handles native bitmap cleanly on Android 8+
        }
    }

    override val format: DocFormat = DocFormat.PDF
    override val unitCount: Int get() = renderer.pageCount.coerceAtLeast(1)

    suspend fun renderPage(pageIndex: Int, targetWidthPx: Int, cropMargins: Boolean = false): Bitmap? = withContext(Dispatchers.IO) {
        val safePage = pageIndex.coerceIn(0, (renderer.pageCount - 1).coerceAtLeast(0))
        val clampedWidth = targetWidthPx.coerceIn(480, 2400)
        val cacheKey = "${safePage}_${clampedWidth}_$cropMargins"
        bitmapCache.get(cacheKey)?.let { if (!it.isRecycled) return@withContext it }

        renderMutex.withLock {
            bitmapCache.get(cacheKey)?.let { if (!it.isRecycled) return@withContext it }
            runCatching {
                renderer.openPage(safePage).use { page ->
                    val aspect = page.height.toFloat() / page.width.coerceAtLeast(1).toFloat()
                    val bmpWidth = clampedWidth
                    val bmpHeight = (bmpWidth * aspect).toInt().coerceIn(200, 4400)
                    val raw = Bitmap.createBitmap(bmpWidth, bmpHeight, Bitmap.Config.ARGB_8888)
                    val canvas = Canvas(raw)
                    canvas.drawColor(Color.WHITE)
                    page.render(raw, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    val finalBmp = if (cropMargins) autoCropWhiteMargins(raw) else raw
                    if (finalBmp !== raw) raw.recycle()
                    bitmapCache.put(cacheKey, finalBmp)
                    finalBmp
                }
            }.getOrNull()
        }
    }

    /**
     * Fast border luminance scan (~1-2ms) that trims excessive white margins on academic PDFs
     * so two-column papers and textbooks render 25-35% larger and sharper on phone screens.
     */
    private fun autoCropWhiteMargins(src: Bitmap): Bitmap {
        val w = src.width
        val h = src.height
        if (w < 200 || h < 200) return src

        fun isBgPixel(px: Int): Boolean {
            val r = (px shr 16) and 0xFF
            val g = (px shr 8) and 0xFF
            val b = px and 0xFF
            return r > 242 && g > 242 && b > 242
        }

        val stepX = (w / 160).coerceAtLeast(3)
        val stepY = (h / 200).coerceAtLeast(3)
        val maxCropX = (w * 0.22f).toInt()
        val maxCropY = (h * 0.16f).toInt()

        var left = 0
        outerL@ while (left < maxCropX) {
            var y = stepY
            while (y < h) {
                if (!isBgPixel(src.getPixel(left, y))) break@outerL
                y += stepY
            }
            left += stepX
        }
        var right = w - 1
        outerR@ while (right > w - maxCropX) {
            var y = stepY
            while (y < h) {
                if (!isBgPixel(src.getPixel(right, y))) break@outerR
                y += stepY
            }
            right -= stepX
        }
        var top = 0
        outerT@ while (top < maxCropY) {
            var x = left
            while (x < right) {
                if (!isBgPixel(src.getPixel(x, top))) break@outerT
                x += stepX
            }
            top += stepY
        }
        var bottom = h - 1
        outerB@ while (bottom > h - maxCropY) {
            var x = left
            while (x < right) {
                if (!isBgPixel(src.getPixel(x, bottom))) break@outerB
                x += stepX
            }
            bottom -= stepY
        }

        val pad = (w * 0.018f).toInt().coerceAtLeast(12)
        val cl = (left - pad).coerceAtLeast(0)
        val ct = (top - pad).coerceAtLeast(0)
        val cr = (right + pad).coerceAtMost(w - 1)
        val cb = (bottom + pad).coerceAtMost(h - 1)
        val cw = cr - cl
        val ch = cb - ct
        // Only crop if meaningful margin was found and resulting frame stays valid
        if (cw < w * 0.55f || ch < h * 0.55f || (cl < 16 && w - cr < 16 && ct < 16 && h - cb < 16)) {
            return src
        }
        return Bitmap.createBitmap(src, cl, ct, cw, ch)
    }

    override suspend fun loadPlainText(unitIndex: Int): String = withContext(Dispatchers.IO) {
        val doc = pdfBoxDoc ?: return@withContext ""
        val page1Based = (unitIndex + 1).coerceIn(1, doc.numberOfPages.coerceAtLeast(1))
        textMutex.withLock {
            runCatching {
                val page = doc.getPage(page1Based - 1)
                val pageWidth = page.cropBox?.width?.takeIf { it > 100f } ?: page.mediaBox?.width ?: 612f
                val spans = mutableListOf<PdfTextSpan>()
                val collector = object : PDFTextStripper() {
                    init {
                        startPage = page1Based
                        endPage = page1Based
                        sortByPosition = false
                    }

                    override fun writeString(text: String?, textPositions: MutableList<TextPosition>?) {
                        if (textPositions.isNullOrEmpty()) return
                        // Split into horizontal segments whenever a large column gutter gap appears
                        val seg = mutableListOf<TextPosition>()
                        fun flushSeg() {
                            if (seg.isEmpty()) return
                            val sb = StringBuilder()
                            var prevRight = seg.first().xDirAdj
                            for (idx in seg.indices) {
                                val tp = seg[idx]
                                val u = tp.unicode ?: ""
                                if (u.isEmpty()) continue
                                if (idx > 0) {
                                    val gap = tp.xDirAdj - prevRight
                                    val spW = tp.widthOfSpace.takeIf { it > 0.5f } ?: (tp.fontSizeInPt * 0.28f).coerceAtLeast(1.8f)
                                    if (gap > spW * 0.45f && sb.isNotEmpty() && !sb.endsWith(" ") && !u.startsWith(" ")) {
                                        sb.append(' ')
                                    }
                                }
                                sb.append(u)
                                prevRight = tp.xDirAdj + tp.widthDirAdj
                            }
                            val s = sb.toString().trim()
                            if (s.isNotEmpty()) {
                                val minX = seg.minOf { it.xDirAdj }
                                val maxX = seg.maxOf { it.xDirAdj + it.widthDirAdj }
                                val avgY = seg.map { it.yDirAdj }.average().toFloat()
                                val avgH = seg.map { it.fontSizeInPt.coerceAtLeast(6f) }.average().toFloat()
                                spans.add(PdfTextSpan(s, minX, maxX, avgY, avgH))
                            }
                            seg.clear()
                        }

                        for (tp in textPositions) {
                            if (seg.isNotEmpty()) {
                                val prev = seg.last()
                                val prevEnd = prev.xDirAdj + prev.widthDirAdj
                                val dy = kotlin.math.abs(tp.yDirAdj - prev.yDirAdj)
                                val dx = tp.xDirAdj - prevEnd
                                val gutterGap = maxOf(14f, tp.fontSizeInPt * 1.6f)
                                if (dy > maxOf(3.5f, tp.fontSizeInPt * 0.45f) || dx > gutterGap || dx < -8f) {
                                    flushSeg()
                                }
                            }
                            seg.add(tp)
                        }
                        flushSeg()
                    }
                }
                collector.getText(doc)
                val geometric = assembleGeometricPageText(spans, pageWidth)
                if (geometric.isNotBlank()) {
                    geometric
                } else {
                    PDFTextStripper().apply {
                        startPage = page1Based
                        endPage = page1Based
                        sortByPosition = false
                    }.getText(doc).trim()
                }
            }.getOrDefault("")
        }
    }

    override suspend fun loadChapterHtml(unitIndex: Int): ChapterContent = withContext(Dispatchers.IO) {
        val plain = loadPlainText(unitIndex)
        val structuredHtml = HtmlParagraphAnnotator.structurePdfPageToHtml(plain, unitIndex)
        HtmlParagraphAnnotator.annotateHtmlBody(
            rawHtml = structuredHtml,
            unitIndex = unitIndex,
            chapterTitle = "P.%03d".format(unitIndex + 1)
        )
    }

    override suspend fun search(query: String, maxHits: Int): List<SearchHit> = withContext(Dispatchers.IO) {
        val q = query.trim()
        val doc = pdfBoxDoc
        if (q.isEmpty() || doc == null) return@withContext emptyList()
        val hits = mutableListOf<SearchHit>()
        val total = doc.numberOfPages.coerceAtMost(renderer.pageCount)
        for (p in 0 until total) {
            if (hits.size >= maxHits) break
            val pageText = loadPlainText(p)
            var start = 0
            while (hits.size < maxHits) {
                val found = pageText.indexOf(q, start, ignoreCase = true)
                if (found < 0) break
                val s = (found - 45).coerceAtLeast(0)
                val e = (found + q.length + 75).coerceAtMost(pageText.length)
                hits.add(
                    SearchHit(
                        unitIndex = p,
                        unitTitle = "P.%03d".format(p + 1),
                        snippet = pageText.substring(s, e).replace('\n', ' ')
                    )
                )
                start = found + q.length
            }
        }
        hits
    }

    override fun close() {
        bitmapCache.evictAll()
        runCatching { pdfBoxDoc?.close() }
        runCatching { renderer.close() }
        runCatching { pfd.close() }
    }

    companion object {
        fun openFile(file: File, fallbackTitle: String = file.nameWithoutExtension): PdfBookEngine {
            val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            return openDescriptor(pfd, file, fallbackTitle)
        }

        fun openDescriptor(
            pfd: ParcelFileDescriptor,
            backingFile: File? = null,
            fallbackTitle: String = "PDF Document"
        ): PdfBookEngine {
            val renderer = PdfRenderer(pfd)
            var title = fallbackTitle
            var author = ""
            val toc = mutableListOf<TocEntry>()

            // Load PdfBox with temp-file scratch storage so huge PDFs never OOM Java heap
            val pdfBoxDoc = if (backingFile != null && backingFile.exists()) {
                runCatching {
                    PDDocument.load(backingFile, MemoryUsageSetting.setupTempFileOnly())
                }.getOrNull()
            } else {
                null
            }

            if (pdfBoxDoc != null) {
                runCatching {
                    pdfBoxDoc.documentInformation?.let { info ->
                        info.title?.trim()?.takeIf { it.isNotBlank() }?.let { title = it }
                        info.author?.trim()?.takeIf { it.isNotBlank() }?.let { author = it }
                    }
                    extractOutline(pdfBoxDoc, pdfBoxDoc.documentCatalog.documentOutline?.firstChild, 0, toc)
                }
            }

            if (toc.isEmpty()) {
                val pageCount = renderer.pageCount
                val step = when {
                    pageCount > 400 -> 20
                    pageCount > 100 -> 10
                    pageCount > 30 -> 5
                    else -> 1
                }
                var p = 0
                while (p < pageCount) {
                    toc.add(TocEntry("pdf_p_$p", "PAGE %03d".format(p + 1), p, depth = 0))
                    p += step
                }
            }

            return PdfBookEngine(
                pfd = pfd,
                renderer = renderer,
                pdfBoxDoc = pdfBoxDoc,
                title = title,
                author = author,
                toc = toc
            )
        }

        private fun extractOutline(
            doc: PDDocument,
            firstNode: PDOutlineItem?,
            depth: Int,
            out: MutableList<TocEntry>
        ) {
            if (depth > 6 || out.size > 1000) return
            var node = firstNode
            while (node != null && out.size <= 1000) {
                val label = node.title?.trim().orEmpty()
                if (label.isNotBlank()) {
                    val pageIdx = runCatching {
                        val page = node.findDestinationPage(doc)
                        if (page != null) doc.pages.indexOf(page).coerceAtLeast(0) else 0
                    }.getOrDefault(0)
                    out.add(TocEntry("pdf_toc_${out.size}", label, pageIdx, depth = depth))
                }
                extractOutline(doc, node.firstChild, depth + 1, out)
                node = node.nextSibling
            }
        }

        /**
         * Geometric single-column & academic two-column (IEEE/ACM/USENIX/arXiv) line ordering engine.
         * Separates full-width headers/footers from left & right columns so two-column papers never
         * interleave left-column and right-column sentences, and inserts paragraph breaks cleanly.
         */
        fun assembleGeometricPageText(rawSpans: List<PdfTextSpan>, pageWidth: Float): String {
            if (rawSpans.isEmpty()) return ""
            val mid = pageWidth * 0.50f
            val leftBound = pageWidth * 0.45f
            val rightBound = pageWidth * 0.55f

            // Merge tiny fragments that sit on the exact same line & same column side
            fun mergeSameLine(items: List<PdfTextSpan>): List<PdfTextSpan> {
                if (items.isEmpty()) return emptyList()
                val sorted = items.sortedWith(compareBy<PdfTextSpan> { it.y }.thenBy { it.x0 })
                val lines = mutableListOf<MutableList<PdfTextSpan>>()
                for (sp in sorted) {
                    val lastLine = lines.lastOrNull()
                    if (lastLine != null && kotlin.math.abs(sp.y - lastLine[0].y) <= maxOf(3.2f, sp.fontSize * 0.42f)) {
                        lastLine.add(sp)
                    } else {
                        lines.add(mutableListOf(sp))
                    }
                }
                return lines.map { row ->
                    row.sortBy { it.x0 }
                    val sb = StringBuilder()
                    for (i in row.indices) {
                        if (i > 0) {
                            val gap = row[i].x0 - row[i - 1].x1
                            if (gap > 1.4f && !sb.endsWith(" ") && !row[i].text.startsWith(" ")) {
                                sb.append(' ')
                            }
                        }
                        sb.append(row[i].text)
                    }
                    PdfTextSpan(
                        text = sb.toString().trim(),
                        x0 = row.minOf { it.x0 },
                        x1 = row.maxOf { it.x1 },
                        y = row.map { it.y }.average().toFloat(),
                        fontSize = row.map { it.fontSize }.average().toFloat()
                    )
                }.filter { it.text.isNotEmpty() }
            }

            fun emitColumnLines(lines: List<PdfTextSpan>): String {
                if (lines.isEmpty()) return ""
                // Estimate typical left margin of this column (25th percentile x0) for paragraph indent detection
                val xs = lines.map { it.x0 }.sorted()
                val baseX = xs[(xs.size * 0.25f).toInt().coerceIn(0, xs.lastIndex)]
                val sb = StringBuilder()
                for (i in lines.indices) {
                    val cur = lines[i]
                    if (i > 0) {
                        val prev = lines[i - 1]
                        val dy = cur.y - prev.y
                        val avgH = ((cur.fontSize + prev.fontSize) * 0.5f).coerceAtLeast(8f)
                        val isVerticalParaGap = dy > avgH * 1.55f
                        val isFirstLineIndent = (cur.x0 - baseX) in 7f..36f &&
                            (prev.text.endsWith(".") || prev.text.endsWith(":") || prev.text.endsWith("?") || prev.text.endsWith("!") || prev.text.endsWith("。") || prev.text.length < 48)
                        val isFontSizeJump = kotlin.math.abs(cur.fontSize - prev.fontSize) > 1.8f
                        if (isVerticalParaGap || isFirstLineIndent || isFontSizeJump) {
                            sb.append("\n\n")
                        } else {
                            sb.append('\n')
                        }
                    }
                    sb.append(cur.text)
                }
                return sb.toString().trim()
            }

            // Detect whether this page has a clear two-column split around the center gutter
            val leftCandidates = mutableListOf<PdfTextSpan>()
            val rightCandidates = mutableListOf<PdfTextSpan>()
            val fullWidth = mutableListOf<PdfTextSpan>()

            for (sp in rawSpans) {
                when {
                    sp.x1 <= mid + 12f -> leftCandidates.add(sp)
                    sp.x0 >= mid - 12f -> rightCandidates.add(sp)
                    sp.x0 < leftBound && sp.x1 > rightBound -> fullWidth.add(sp)
                    (sp.x0 + sp.x1) * 0.5f < mid -> leftCandidates.add(sp)
                    else -> rightCandidates.add(sp)
                }
            }

            val leftLines = mergeSameLine(leftCandidates)
            val rightLines = mergeSameLine(rightCandidates)
            val fullLines = mergeSameLine(fullWidth)

            val isTwoColumn = leftLines.size >= 5 && rightLines.size >= 5 &&
                (leftLines.size + rightLines.size) > fullLines.size * 2

            if (!isTwoColumn) {
                return emitColumnLines(mergeSameLine(rawSpans))
            }

            // Split full-width lines into Header (above columns) and Footer (below columns)
            val colTopY = minOf(leftLines.first().y, rightLines.first().y) - 6f
            val colBotY = maxOf(leftLines.last().y, rightLines.last().y) + 6f
            val headerLines = fullLines.filter { it.y <= colTopY }
            val midFullLines = fullLines.filter { it.y > colTopY && it.y < colBotY }
            val footerLines = fullLines.filter { it.y >= colBotY }

            // Also move centered titles/authors sitting above the two columns into headerLines
            val topCutoff = if (headerLines.isNotEmpty()) {
                maxOf(headerLines.last().y + 18f, colTopY)
            } else {
                colTopY
            }
            val bodyLeft = mutableListOf<PdfTextSpan>()
            val bodyRight = mutableListOf<PdfTextSpan>()
            val extraHeader = mutableListOf<PdfTextSpan>()
            for (l in leftLines) {
                if (l.y < topCutoff - 12f && rightLines.none { kotlin.math.abs(it.y - l.y) < 12f }) {
                    extraHeader.add(l)
                } else {
                    bodyLeft.add(l)
                }
            }
            for (r in rightLines) {
                if (r.y < topCutoff - 12f && leftLines.none { kotlin.math.abs(it.y - r.y) < 12f }) {
                    extraHeader.add(r)
                } else {
                    bodyRight.add(r)
                }
            }

            val allHeaders = (headerLines + extraHeader).sortedBy { it.y }
            val sections = listOf(
                emitColumnLines(allHeaders),
                emitColumnLines(bodyLeft),
                emitColumnLines(bodyRight),
                emitColumnLines(midFullLines),
                emitColumnLines(footerLines)
            ).filter { it.isNotBlank() }

            return sections.joinToString("\n\n")
        }
    }
}

data class PdfTextSpan(
    val text: String,
    val x0: Float,
    val x1: Float,
    val y: Float,
    val fontSize: Float
)
