package xyz.lucifer11.neoread.engine

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import xyz.lucifer11.neoread.data.model.DocFormat
import xyz.lucifer11.neoread.data.model.TocEntry
import java.io.File
import java.io.RandomAccessFile

/**
 * Random-access byte-offset chunked TXT / Markdown engine.
 * Streams through arbitrarily large files (even hundreds of MBs) to build a lightweight
 * byte-offset chapter index, reading only the active 32KB-64KB chunk into RAM on demand.
 */
class TextBookEngine private constructor(
    private val raf: RandomAccessFile,
    override val format: DocFormat,
    override val title: String,
    private val chunks: List<TextChunk>,
    override val toc: List<TocEntry>
) : BookEngine {

    private data class TextChunk(
        val startOffset: Long,
        val endOffset: Long,
        val title: String
    )

    override val author: String = ""
    override val unitCount: Int get() = chunks.size.coerceAtLeast(1)

    override suspend fun loadPlainText(unitIndex: Int): String = withContext(Dispatchers.IO) {
        val safeIdx = unitIndex.coerceIn(0, chunks.lastIndex)
        val chunk = chunks[safeIdx]
        val size = (chunk.endOffset - chunk.startOffset).coerceIn(0L, 512 * 1024L).toInt()
        if (size <= 0) return@withContext ""
        val buf = ByteArray(size)
        synchronized(raf) {
            raf.seek(chunk.startOffset)
            raf.readFully(buf)
        }
        String(buf, Charsets.UTF_8)
    }

    override suspend fun loadChapterHtml(unitIndex: Int): ChapterContent = withContext(Dispatchers.IO) {
        val safeIdx = unitIndex.coerceIn(0, chunks.lastIndex)
        val text = loadPlainText(safeIdx)
        val html = if (format == DocFormat.MARKDOWN) {
            renderLightweightMarkdown(text)
        } else {
            text.split(Regex("\\r?\\n\\r?\\n+"))
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .joinToString("\n") { para ->
                    "<p>${HtmlParagraphAnnotator.escapeHtml(para).replace("\n", "<br/>")}</p>"
                }
        }
        HtmlParagraphAnnotator.annotateHtmlBody(html, safeIdx, chunks[safeIdx].title)
    }

    override suspend fun search(query: String, maxHits: Int): List<SearchHit> = withContext(Dispatchers.IO) {
        val q = query.trim()
        if (q.isEmpty()) return@withContext emptyList()
        val hits = mutableListOf<SearchHit>()
        for (i in chunks.indices) {
            if (hits.size >= maxHits) break
            val content = loadPlainText(i)
            var start = 0
            while (hits.size < maxHits) {
                val found = content.indexOf(q, start, ignoreCase = true)
                if (found < 0) break
                val s = (found - 45).coerceAtLeast(0)
                val e = (found + q.length + 75).coerceAtMost(content.length)
                hits.add(SearchHit(i, chunks[i].title, content.substring(s, e).replace('\n', ' ')))
                start = found + q.length
            }
        }
        hits
    }

    override fun close() {
        runCatching { raf.close() }
    }

    companion object {
        private const val TARGET_CHUNK_BYTES = 36 * 1024L
        private val chapterRegex = Regex(
            "^(#{1,3}\\s+.+|第[零一二三四五六七八九十百千万0-9]+[章节回卷部篇].*|Chapter\\s+[0-9IVXLC]+.*|CHAPTER\\s+[0-9IVXLC]+.*|PART\\s+[0-9IVXLC]+.*)\$"
        )

        fun open(file: File, format: DocFormat): TextBookEngine {
            val raf = RandomAccessFile(file, "r")
            try {
                val len = raf.length()
                val chunks = mutableListOf<TextChunk>()
                if (len == 0L) {
                    chunks.add(TextChunk(0L, 0L, file.nameWithoutExtension))
                } else {
                    var chunkStart = 0L
                    var currentTitle = file.nameWithoutExtension
                    var offset = 0L
                    val buf = ByteArray(64 * 1024)
                    val lineCarry = StringBuilder()
                    var lineStartOffset = 0L

                    while (offset < len) {
                        val toRead = minOf(buf.size.toLong(), len - offset).toInt()
                        raf.seek(offset)
                        val read = raf.read(buf, 0, toRead)
                        if (read <= 0) break

                        var segStart = 0
                        for (i in 0 until read) {
                            if (buf[i] == '\n'.code.toByte()) {
                                val lineBytes = buf.copyOfRange(segStart, i)
                                lineCarry.append(String(lineBytes, Charsets.UTF_8).trimEnd('\r'))
                                val line = lineCarry.toString().trim()
                                val lineEndOffset = offset + i + 1

                                val isHeading = line.length in 2..90 && chapterRegex.matches(line)
                                val chunkTooBig = (lineEndOffset - chunkStart) >= TARGET_CHUNK_BYTES

                                if (isHeading && lineStartOffset > chunkStart + 256) {
                                    chunks.add(TextChunk(chunkStart, lineStartOffset, currentTitle))
                                    chunkStart = lineStartOffset
                                    currentTitle = line.trimStart('#', ' ')
                                } else if (isHeading && chunkStart == lineStartOffset) {
                                    currentTitle = line.trimStart('#', ' ')
                                } else if (chunkTooBig) {
                                    chunks.add(TextChunk(chunkStart, lineEndOffset, currentTitle))
                                    chunkStart = lineEndOffset
                                    currentTitle = "BLK.%03d".format(chunks.size + 1)
                                }

                                lineCarry.clear()
                                segStart = i + 1
                                lineStartOffset = lineEndOffset
                            }
                        }
                        if (segStart < read) {
                            lineCarry.append(String(buf, segStart, read - segStart, Charsets.UTF_8))
                        }
                        offset += read
                    }

                    if (chunkStart < len) {
                        chunks.add(TextChunk(chunkStart, len, currentTitle))
                    }
                }

                val toc = chunks.mapIndexed { idx, c ->
                    TocEntry("txt_$idx", c.title, idx, depth = 0)
                }
                return TextBookEngine(raf, format, file.nameWithoutExtension, chunks, toc)
            } catch (t: Throwable) {
                runCatching { raf.close() }
                throw t
            }
        }

        fun renderLightweightMarkdown(md: String): String {
            val out = StringBuilder()
            val lines = md.lines()
            var inCode = false
            var codeLang = ""
            val codeBuf = StringBuilder()
            val paraBuf = StringBuilder()

            fun flushPara() {
                val p = paraBuf.toString().trim()
                if (p.isNotEmpty()) {
                    out.append("<p>").append(formatInlineMd(p)).append("</p>\n")
                }
                paraBuf.clear()
            }

            for (raw in lines) {
                val trimmed = raw.trimEnd()
                if (trimmed.startsWith("```")) {
                    flushPara()
                    if (!inCode) {
                        inCode = true
                        codeLang = trimmed.removePrefix("```").trim().ifEmpty { "code" }
                        codeBuf.clear()
                    } else {
                        inCode = false
                        out.append("<div class=\"code-frame\"><div class=\"code-tools\"><span class=\"code-language\">")
                            .append(HtmlParagraphAnnotator.escapeHtml(codeLang))
                            .append("</span></div><pre><code>")
                            .append(HtmlParagraphAnnotator.escapeHtml(codeBuf.toString()))
                            .append("</code></pre></div>\n")
                    }
                    continue
                }
                if (inCode) {
                    codeBuf.append(raw).append('\n')
                    continue
                }
                when {
                    trimmed.isBlank() -> flushPara()
                    trimmed.startsWith("### ") -> {
                        flushPara()
                        out.append("<h3>").append(formatInlineMd(trimmed.removePrefix("### "))).append("</h3>\n")
                    }
                    trimmed.startsWith("## ") -> {
                        flushPara()
                        out.append("<h2>").append(formatInlineMd(trimmed.removePrefix("## "))).append("</h2>\n")
                    }
                    trimmed.startsWith("# ") -> {
                        flushPara()
                        out.append("<h1>").append(formatInlineMd(trimmed.removePrefix("# "))).append("</h1>\n")
                    }
                    trimmed.startsWith("> ") -> {
                        flushPara()
                        out.append("<blockquote>").append(formatInlineMd(trimmed.removePrefix("> "))).append("</blockquote>\n")
                    }
                    trimmed.startsWith("- ") || trimmed.startsWith("* ") -> {
                        flushPara()
                        out.append("<li>").append(formatInlineMd(trimmed.substring(2))).append("</li>\n")
                    }
                    else -> {
                        if (paraBuf.isNotEmpty()) paraBuf.append(' ')
                        paraBuf.append(trimmed)
                    }
                }
            }
            if (inCode) {
                out.append("<pre><code>").append(HtmlParagraphAnnotator.escapeHtml(codeBuf.toString())).append("</code></pre>\n")
            }
            flushPara()
            return out.toString()
        }

        private fun formatInlineMd(text: String): String {
            var s = HtmlParagraphAnnotator.escapeHtml(text)
            s = s.replace(Regex("`([^`]+)`"), "<code>$1</code>")
            s = s.replace(Regex("\\*\\*([^*]+)\\*\\*"), "<strong>$1</strong>")
            s = s.replace(Regex("\\*([^*]+)\\*"), "<em>$1</em>")
            return s
        }
    }
}
