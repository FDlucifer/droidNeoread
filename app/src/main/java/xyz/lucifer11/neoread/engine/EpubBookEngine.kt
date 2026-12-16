package xyz.lucifer11.neoread.engine

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import xyz.lucifer11.neoread.data.model.DocFormat
import xyz.lucifer11.neoread.data.model.TocEntry
import java.io.File
import java.net.URI
import java.net.URLDecoder
import java.util.Locale
import java.util.zip.ZipFile

/**
 * Random-access EPUB2 / EPUB3 engine powered by java.util.zip.ZipFile.
 * Never extracts the full archive to disk or loads the entire book into RAM,
 * supporting arbitrarily large illustrated EPUB files without OOM.
 */
class EpubBookEngine private constructor(
    private val zipFile: ZipFile,
    override val title: String,
    override val author: String,
    private val spineItems: List<SpineItem>,
    private val manifestByHref: Map<String, ManifestItem>,
    override val toc: List<TocEntry>
) : BookEngine {

    private data class ManifestItem(
        val id: String,
        val fullHref: String,
        val mediaType: String,
        val properties: String
    )

    private data class SpineItem(
        val id: String,
        val fullHref: String,
        val title: String
    )

    override val format: DocFormat = DocFormat.EPUB
    override val unitCount: Int get() = spineItems.size.coerceAtLeast(1)

    override suspend fun loadChapterHtml(unitIndex: Int): ChapterContent = withContext(Dispatchers.IO) {
        if (spineItems.isEmpty()) {
            return@withContext ChapterContent(0, title, "<p>[EMPTY EPUB SPINE]</p>", emptyList())
        }
        val safeIdx = unitIndex.coerceIn(0, spineItems.lastIndex)
        val item = spineItems[safeIdx]
        val entry = findZipEntry(item.fullHref)
            ?: return@withContext ChapterContent(safeIdx, item.title, "<p>[MISSING CHAPTER: ${item.fullHref}]</p>", emptyList())

        val rawHtml = zipFile.getInputStream(entry).bufferedReader(Charsets.UTF_8).use { it.readText() }
        val baseDir = item.fullHref.substringBeforeLast('/', "")
        val parsed = Jsoup.parse(rawHtml)
        val detectedTitle = parsed.title().takeIf { it.isNotBlank() }
            ?: parsed.selectFirst("h1, h2, h3")?.text()?.trim()?.takeIf { it.isNotBlank() }
            ?: item.title

        // Rewrite relative img src & svg image hrefs to our virtual scheme intercepted by WebView
        parsed.select("img[src]").forEach { img ->
            val src = img.attr("src")
            if (src.isNotBlank() && !src.startsWith("http") && !src.startsWith("data:")) {
                val resolved = resolvePath(baseDir, src)
                img.attr("src", "https://neoread.local/res/$resolved")
            }
        }
        parsed.select("image").forEach { img ->
            val href = img.attr("xlink:href").ifBlank { img.attr("href") }
            if (href.isNotBlank() && !href.startsWith("http") && !href.startsWith("data:")) {
                val resolved = resolvePath(baseDir, href)
                img.attr("xlink:href", "https://neoread.local/res/$resolved")
                img.attr("href", "https://neoread.local/res/$resolved")
            }
        }

        HtmlParagraphAnnotator.annotateHtmlBody(
            rawHtml = parsed.body().html(),
            unitIndex = safeIdx,
            chapterTitle = detectedTitle,
            basePath = baseDir
        )
    }

    override suspend fun loadPlainText(unitIndex: Int): String = withContext(Dispatchers.IO) {
        val ch = loadChapterHtml(unitIndex)
        ch.paragraphs.joinToString("\n\n") { it.text }
    }

    override fun openResourceStream(href: String): ResourcePayload? {
        val clean = normalizeZipPath(href)
        val entry = findZipEntry(clean) ?: return null
        val mime = manifestByHref[clean]?.mediaType
            ?: guessMimeType(clean)
        return runCatching {
            ResourcePayload(mimeType = mime, stream = zipFile.getInputStream(entry))
        }.getOrNull()
    }

    override suspend fun search(query: String, maxHits: Int): List<SearchHit> = withContext(Dispatchers.IO) {
        val q = query.trim()
        if (q.isEmpty()) return@withContext emptyList()
        val hits = mutableListOf<SearchHit>()
        for (i in spineItems.indices) {
            if (hits.size >= maxHits) break
            val entry = findZipEntry(spineItems[i].fullHref) ?: continue
            val text = runCatching {
                val html = zipFile.getInputStream(entry).bufferedReader(Charsets.UTF_8).use { it.readText() }
                Jsoup.parse(html).text()
            }.getOrDefault("")
            var start = 0
            while (hits.size < maxHits) {
                val found = text.indexOf(q, start, ignoreCase = true)
                if (found < 0) break
                val s = (found - 45).coerceAtLeast(0)
                val e = (found + q.length + 75).coerceAtMost(text.length)
                hits.add(
                    SearchHit(
                        unitIndex = i,
                        unitTitle = spineItems[i].title,
                        snippet = text.substring(s, e).replace('\n', ' ')
                    )
                )
                start = found + q.length
            }
        }
        hits
    }

    private fun findZipEntry(path: String) =
        zipFile.getEntry(path)
            ?: zipFile.getEntry(decodePath(path))
            ?: zipFile.entries().asSequence().firstOrNull { it.name.equals(path, ignoreCase = true) }

    override fun close() {
        runCatching { zipFile.close() }
    }

    companion object {
        fun open(file: File): EpubBookEngine {
            val zip = ZipFile(file)
            try {
                val opfPath = findOpfPath(zip)
                val opfDir = opfPath?.substringBeforeLast('/', "") ?: ""

                var parsedTitle = file.nameWithoutExtension
                var parsedAuthor = ""
                val manifestById = linkedMapOf<String, ManifestItem>()
                val manifestByHref = linkedMapOf<String, ManifestItem>()
                val spineItems = mutableListOf<SpineItem>()
                var ncxHref: String? = null
                var navHref: String? = null

                if (opfPath != null) {
                    val opfEntry = zip.getEntry(opfPath)
                    if (opfEntry != null) {
                        val opfXml = zip.getInputStream(opfEntry).bufferedReader(Charsets.UTF_8).use { it.readText() }
                        val doc = Jsoup.parse(opfXml, "", Parser.xmlParser())

                        doc.selectFirst("dc|title, title")?.text()?.trim()?.takeIf { it.isNotBlank() }?.let {
                            parsedTitle = it
                        }
                        doc.select("dc|creator, creator").mapNotNull { it.text().trim().takeIf(String::isNotBlank) }
                            .takeIf { it.isNotEmpty() }?.let {
                                parsedAuthor = it.joinToString(", ")
                            }

                        doc.select("manifest > item").forEach { el ->
                            val id = el.attr("id")
                            val rawHref = el.attr("href")
                            val mediaType = el.attr("media-type")
                            val props = el.attr("properties")
                            val fullHref = resolvePath(opfDir, rawHref)
                            val mi = ManifestItem(id, fullHref, mediaType, props)
                            manifestById[id] = mi
                            manifestByHref[fullHref] = mi
                            if (props.split(" ").contains("nav")) {
                                navHref = fullHref
                            }
                            if (mediaType.equals("application/x-dtbncx+xml", ignoreCase = true) ||
                                fullHref.endsWith(".ncx", ignoreCase = true)
                            ) {
                                ncxHref = fullHref
                            }
                        }

                        val spineEl = doc.selectFirst("spine")
                        val tocId = spineEl?.attr("toc").orEmpty()
                        if (ncxHref == null && tocId.isNotBlank()) {
                            ncxHref = manifestById[tocId]?.fullHref
                        }

                        doc.select("spine > itemref").forEachIndexed { idx, ref ->
                            val idref = ref.attr("idref")
                            val item = manifestById[idref]
                            if (item != null) {
                                spineItems.add(
                                    SpineItem(
                                        id = idref,
                                        fullHref = item.fullHref,
                                        title = "CH.%02d".format(idx + 1)
                                    )
                                )
                            }
                        }
                    }
                }

                // Fallback if OPF missing or spine empty: discover HTML entries directly
                if (spineItems.isEmpty()) {
                    val htmlEntries = zip.entries().asSequence()
                        .filter { !it.isDirectory }
                        .filter {
                            val lower = it.name.lowercase(Locale.US)
                            lower.endsWith(".xhtml") || lower.endsWith(".html") || lower.endsWith(".htm")
                        }
                        .sortedBy { it.name }
                        .toList()
                    htmlEntries.forEachIndexed { idx, e ->
                        spineItems.add(SpineItem("auto_$idx", e.name, "CH.%02d".format(idx + 1)))
                    }
                }

                val spineHrefIndex = mutableMapOf<String, Int>()
                spineItems.forEachIndexed { idx, s ->
                    spineHrefIndex[s.fullHref] = idx
                    spineHrefIndex[decodePath(s.fullHref)] = idx
                }

                val tocList = mutableListOf<TocEntry>()
                if (navHref != null) {
                    parseEpub3Nav(zip, navHref!!, spineHrefIndex, tocList)
                }
                if (tocList.isEmpty() && ncxHref != null) {
                    parseEpub2Ncx(zip, ncxHref!!, spineHrefIndex, tocList)
                }

                // Enrich spine item titles from TOC
                val titleByUnit = tocList.groupBy { it.unitIndex }.mapValues { it.value.first().title }
                val finalSpine = spineItems.mapIndexed { idx, s ->
                    s.copy(title = titleByUnit[idx] ?: s.title)
                }

                val finalToc = if (tocList.isNotEmpty()) {
                    tocList
                } else {
                    finalSpine.mapIndexed { idx, s ->
                        TocEntry(id = "spine_$idx", title = s.title, unitIndex = idx, depth = 0)
                    }
                }

                return EpubBookEngine(
                    zipFile = zip,
                    title = parsedTitle,
                    author = parsedAuthor,
                    spineItems = finalSpine,
                    manifestByHref = manifestByHref,
                    toc = finalToc
                )
            } catch (t: Throwable) {
                runCatching { zip.close() }
                throw t
            }
        }

        private fun findOpfPath(zip: ZipFile): String? {
            val container = zip.getEntry("META-INF/container.xml")
            if (container != null) {
                val xml = zip.getInputStream(container).bufferedReader(Charsets.UTF_8).use { it.readText() }
                val doc = Jsoup.parse(xml, "", Parser.xmlParser())
                val path = doc.selectFirst("rootfile")?.attr("full-path")?.trim()
                if (!path.isNullOrBlank()) return normalizeZipPath(path)
            }
            return zip.entries().asSequence().firstOrNull { it.name.endsWith(".opf", ignoreCase = true) }?.name
        }

        private fun parseEpub3Nav(
            zip: ZipFile,
            navHref: String,
            spineIndex: Map<String, Int>,
            out: MutableList<TocEntry>
        ) {
            val entry = zip.getEntry(navHref) ?: return
            val navDir = navHref.substringBeforeLast('/', "")
            val html = zip.getInputStream(entry).bufferedReader(Charsets.UTF_8).use { it.readText() }
            val doc = Jsoup.parse(html)
            val navEl = doc.selectFirst("nav[epub|type=toc], nav[role=doc-toc], nav#toc, nav") ?: return
            val rootOl = navEl.selectFirst("ol") ?: return

            fun walkOl(ol: org.jsoup.nodes.Element, depth: Int) {
                for (li in ol.children().filter { it.tagName().equals("li", ignoreCase = true) }) {
                    val a = li.children().firstOrNull { it.tagName().equals("a", ignoreCase = true) }
                    if (a != null) {
                        val label = a.text().trim()
                        val rawHref = a.attr("href")
                        val filePart = rawHref.substringBefore('#')
                        val anchor = rawHref.substringAfter('#', "")
                        val resolved = resolvePath(navDir, filePart)
                        val unitIdx = spineIndex[resolved] ?: spineIndex[decodePath(resolved)] ?: 0
                        if (label.isNotBlank()) {
                            out.add(
                                TocEntry(
                                    id = "nav_${out.size}",
                                    title = label,
                                    unitIndex = unitIdx,
                                    anchorId = anchor,
                                    depth = depth
                                )
                            )
                        }
                    }
                    li.children().firstOrNull { it.tagName().equals("ol", ignoreCase = true) }?.let { childOl ->
                        walkOl(childOl, depth + 1)
                    }
                }
            }
            walkOl(rootOl, 0)
        }

        private fun parseEpub2Ncx(
            zip: ZipFile,
            ncxHref: String,
            spineIndex: Map<String, Int>,
            out: MutableList<TocEntry>
        ) {
            val entry = zip.getEntry(ncxHref) ?: return
            val ncxDir = ncxHref.substringBeforeLast('/', "")
            val xml = zip.getInputStream(entry).bufferedReader(Charsets.UTF_8).use { it.readText() }
            val doc = Jsoup.parse(xml, "", Parser.xmlParser())
            val navMap = doc.selectFirst("navMap") ?: return

            fun walkPoints(parent: org.jsoup.nodes.Element, depth: Int) {
                for (np in parent.children().filter { it.tagName().equals("navPoint", ignoreCase = true) }) {
                    val label = np.selectFirst("> navLabel > text")?.text()?.trim().orEmpty()
                    val src = np.selectFirst("> content")?.attr("src").orEmpty()
                    val filePart = src.substringBefore('#')
                    val anchor = src.substringAfter('#', "")
                    val resolved = resolvePath(ncxDir, filePart)
                    val unitIdx = spineIndex[resolved] ?: spineIndex[decodePath(resolved)] ?: 0
                    if (label.isNotBlank()) {
                        out.add(
                            TocEntry(
                                id = "ncx_${out.size}",
                                title = label,
                                unitIndex = unitIdx,
                                anchorId = anchor,
                                depth = depth
                            )
                        )
                    }
                    walkPoints(np, depth + 1)
                }
            }
            walkPoints(navMap, 0)
        }

        fun resolvePath(baseDir: String, relativeHref: String): String {
            val cleanRel = relativeHref.substringBefore('#').substringBefore('?')
            val combined = if (baseDir.isBlank()) cleanRel else "$baseDir/$cleanRel"
            return normalizeZipPath(combined)
        }

        fun normalizeZipPath(path: String): String {
            val replaced = path.replace('\\', '/').trimStart('/')
            val parts = mutableListOf<String>()
            for (seg in replaced.split('/')) {
                when {
                    seg.isEmpty() || seg == "." -> Unit
                    seg == ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.lastIndex)
                    else -> parts.add(seg)
                }
            }
            return parts.joinToString("/")
        }

        private fun decodePath(path: String): String =
            runCatching { URLDecoder.decode(path, "UTF-8") }.getOrDefault(path)

        private fun guessMimeType(path: String): String = when (path.substringAfterLast('.', "").lowercase(Locale.US)) {
            "png" -> "image/png"
            "jpg", "jpeg" -> "image/jpeg"
            "gif" -> "image/gif"
            "webp" -> "image/webp"
            "svg" -> "image/svg+xml"
            "css" -> "text/css"
            "ttf" -> "font/ttf"
            "otf" -> "font/otf"
            "woff" -> "font/woff"
            "woff2" -> "font/woff2"
            else -> "application/octet-stream"
        }
    }
}
