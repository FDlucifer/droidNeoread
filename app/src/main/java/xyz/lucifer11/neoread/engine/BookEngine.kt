package xyz.lucifer11.neoread.engine

import xyz.lucifer11.neoread.data.model.DocFormat
import xyz.lucifer11.neoread.data.model.TocEntry
import java.io.InputStream
import java.security.MessageDigest

enum class BlockType {
    H1,
    H2,
    H3,
    QUOTE,
    CODE,
    LIST_ITEM,
    CAPTION,
    BODY;

    companion object {
        fun fromString(v: String?): BlockType =
            entries.firstOrNull { it.name.equals(v, ignoreCase = true) } ?: BODY
    }
}

data class ChapterParagraph(
    val index: Int,
    val hash: String,
    val text: String,
    val blockType: BlockType = BlockType.BODY
)

data class ChapterContent(
    val unitIndex: Int,
    val title: String,
    val htmlBody: String,
    val paragraphs: List<ChapterParagraph>,
    val basePath: String = ""
)

data class ResourcePayload(
    val mimeType: String,
    val stream: InputStream
)

data class SearchHit(
    val unitIndex: Int,
    val unitTitle: String,
    val snippet: String
)

interface BookEngine : AutoCloseable {
    val format: DocFormat
    val title: String
    val author: String
    val unitCount: Int
    val toc: List<TocEntry>

    suspend fun loadChapterHtml(unitIndex: Int): ChapterContent
    suspend fun loadPlainText(unitIndex: Int): String
    fun openResourceStream(href: String): ResourcePayload? = null
    suspend fun search(query: String, maxHits: Int = 60): List<SearchHit>
}

object ParagraphHasher {
    fun hash(text: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(text.trim().toByteArray(Charsets.UTF_8))
        return digest.take(8).joinToString("") { "%02x".format(it) }
    }
}

object HtmlParagraphAnnotator {
    private val blockTags = setOf("p", "h1", "h2", "h3", "h4", "h5", "h6", "blockquote", "li", "pre")

    /**
     * Annotates leaf block elements with data-pidx, data-phash, and semantic BlockType so
     * layout-preserving bilingual rendering, PDF export, and AI citations ([§N]) preserve
     * headings, quotes, lists, captions, and verbatim code blocks.
     */
    fun annotateHtmlBody(rawHtml: String, unitIndex: Int, chapterTitle: String, basePath: String = ""): ChapterContent {
        val doc = org.jsoup.Jsoup.parseBodyFragment(rawHtml)
        doc.select("script, iframe, object, embed").remove()

        val paragraphs = mutableListOf<ChapterParagraph>()
        var idx = 0

        val candidates = doc.body().select("p, h1, h2, h3, h4, h5, h6, blockquote, li, pre")
        for (el in candidates) {
            val hasNestedBlock = el.children().any { child -> child.tagName().lowercase() in blockTags }
            if (hasNestedBlock) continue
            val text = el.text().trim()
            if (text.length < 2) continue
            val btype = when (el.tagName().lowercase()) {
                "h1" -> BlockType.H1
                "h2" -> BlockType.H2
                "h3", "h4", "h5", "h6" -> BlockType.H3
                "blockquote" -> BlockType.QUOTE
                "pre" -> BlockType.CODE
                "li" -> BlockType.LIST_ITEM
                else -> if (el.hasClass("nr-caption")) BlockType.CAPTION else BlockType.BODY
            }
            val hash = ParagraphHasher.hash(text)
            el.attr("data-pidx", idx.toString())
            el.attr("data-phash", hash)
            el.attr("data-btype", btype.name)
            paragraphs.add(ChapterParagraph(index = idx, hash = hash, text = text, blockType = btype))
            idx++
        }

        if (paragraphs.isEmpty()) {
            val plain = doc.body().text().trim()
            if (plain.isNotEmpty()) {
                val chunks = plain.split(Regex("\\n{2,}")).map { it.trim() }.filter { it.isNotEmpty() }
                val sb = StringBuilder()
                chunks.forEachIndexed { i, chunk ->
                    val h = ParagraphHasher.hash(chunk)
                    paragraphs.add(ChapterParagraph(i, h, chunk, BlockType.BODY))
                    sb.append("<p data-pidx=\"$i\" data-phash=\"$h\" data-btype=\"BODY\">")
                        .append(escapeHtml(chunk))
                        .append("</p>\n")
                }
                return ChapterContent(unitIndex, chapterTitle, sb.toString(), paragraphs, basePath)
            }
        }

        return ChapterContent(
            unitIndex = unitIndex,
            title = chapterTitle,
            htmlBody = doc.body().html(),
            paragraphs = paragraphs,
            basePath = basePath
        )
    }

    /**
     * Reconstructs semantic HTML structure from raw extracted PDF page text:
     * fixes hyphenated line breaks, detects numbered/academic headings (Abstract, 1. Introduction,
     * 2.1 Background), captions (Figure/Table), bullet lists, and code snippets.
     */
    fun structurePdfPageToHtml(rawPageText: String, pageIndex: Int): String {
        val trimmed = rawPageText.trim()
        if (trimmed.isEmpty()) {
            return "<p>[P.${pageIndex + 1} — 扫描版图像页或无可提取文本层，请切换到「原文」视图阅读原版 PDF]</p>"
        }

        val lines = trimmed.lines()
        val blocks = mutableListOf<Pair<BlockType, String>>()
        val curBuf = StringBuilder()
        var curType = BlockType.BODY

        fun flush() {
            val content = curBuf.toString().trim()
            if (content.isNotEmpty()) {
                blocks.add(curType to content)
            }
            curBuf.clear()
            curType = BlockType.BODY
        }

        val headingRegex = Regex("""^(\d+(?:\.\d+)*\.?\s+[A-Z][\w\s:\-/()]{2,85}|[IVX]+\.\s+[A-Z][\w\s:\-]{2,80}|ABSTRACT|INTRODUCTION|BACKGROUND|METHODOLOGY|EVALUATION|DISCUSSION|RELATED WORK|CONCLUSION|REFERENCES|ACKNOWLEDGMENTS?)$""")
        val captionRegex = Regex("""^(?:Fig\.|Figure|Table|Algorithm|Listing)\s+\d+[:.\s].*""", RegexOption.IGNORE_CASE)
        val listRegex = Regex("""^(?:[•●▪\-*]\s+|\(\d+\)\s+|\[\d+]\s+).+""")
        val codeHintRegex = Regex("""(?:^\s*(?:struct|typedef|void|int|uint\d+_t|return|mov|lea|jmp|call|push|pop|def |class |import |#include|0x[0-9a-fA-F]{4,})|[{};]\s*$)""")

        for (i in lines.indices) {
            val line = lines[i].trimEnd()
            val stripped = line.trim()
            if (stripped.isEmpty()) {
                flush()
                continue
            }

            // Skip lone page numbers at top/bottom
            if (stripped.matches(Regex("""^\d{1,4}$""")) && (i < 2 || i >= lines.lastIndex - 1)) {
                continue
            }

            val isFirstTitle = pageIndex == 0 && blocks.isEmpty() && curBuf.isEmpty() && stripped.length in 10..120 && !stripped.endsWith(".")
            val isHeading = headingRegex.matches(stripped) || (stripped.length in 4..72 && stripped == stripped.uppercase() && stripped.any(Char::isLetter) && !stripped.endsWith("."))
            val isCaption = captionRegex.matches(stripped)
            val isList = listRegex.matches(stripped)
            val isCode = codeHintRegex.containsMatchIn(stripped) && stripped.length < 110

            when {
                isFirstTitle -> {
                    flush()
                    blocks.add(BlockType.H1 to stripped)
                }
                isHeading -> {
                    flush()
                    val level = if (stripped.matches(Regex("""^\d+\.\d+.*"""))) BlockType.H3 else BlockType.H2
                    blocks.add(level to stripped)
                }
                isCaption -> {
                    flush()
                    curType = BlockType.CAPTION
                    curBuf.append(stripped)
                }
                isCode -> {
                    if (curType != BlockType.CODE) flush()
                    curType = BlockType.CODE
                    if (curBuf.isNotEmpty()) curBuf.append('\n')
                    curBuf.append(line)
                }
                isList -> {
                    flush()
                    curType = BlockType.LIST_ITEM
                    curBuf.append(stripped.replaceFirst(Regex("""^[•●▪\-*]\s+"""), ""))
                }
                else -> {
                    if (curType == BlockType.CODE) flush()
                    if (curBuf.isNotEmpty()) {
                        // De-hyphenate wrapped English academic lines ("allo-\ncator" -> "allocator")
                        val prev = curBuf.toString()
                        if (prev.endsWith("-") && prev.length >= 2 && prev[prev.length - 2].isLetter() && stripped[0].isLowerCase()) {
                            curBuf.setLength(curBuf.length - 1)
                        } else {
                            curBuf.append(' ')
                        }
                    }
                    curBuf.append(stripped)
                    // Break paragraph cleanly if sentence finishes on a notably short line
                    val endsSentence = stripped.endsWith(".") || stripped.endsWith("。") || stripped.endsWith("?") || stripped.endsWith("!")
                    if (endsSentence && stripped.length < 52 && curBuf.length > 140) {
                        flush()
                    }
                }
            }
        }
        flush()

        return buildString {
            for ((btype, text) in blocks) {
                val esc = escapeHtml(text)
                when (btype) {
                    BlockType.H1 -> append("<h1>").append(esc).append("</h1>\n")
                    BlockType.H2 -> append("<h2>").append(esc).append("</h2>\n")
                    BlockType.H3 -> append("<h3>").append(esc).append("</h3>\n")
                    BlockType.QUOTE -> append("<blockquote>").append(esc).append("</blockquote>\n")
                    BlockType.CODE -> append("<pre><code>").append(esc).append("</code></pre>\n")
                    BlockType.LIST_ITEM -> append("<li>").append(esc).append("</li>\n")
                    BlockType.CAPTION -> append("<p class=\"nr-caption\">").append(esc).append("</p>\n")
                    BlockType.BODY -> append("<p>").append(esc).append("</p>\n")
                }
            }
        }
    }

    fun escapeHtml(text: String): String =
        text.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
}
