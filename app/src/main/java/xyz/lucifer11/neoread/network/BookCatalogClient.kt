package xyz.lucifer11.neoread.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import xyz.lucifer11.neoread.data.model.DocFormat
import xyz.lucifer11.neoread.data.model.LibrarySpace
import xyz.lucifer11.neoread.data.model.RemoteBookItem
import xyz.lucifer11.neoread.data.model.RemoteBookSource
import xyz.lucifer11.neoread.data.prefs.SettingsStore
import java.net.URI
import java.net.URLEncoder
import java.util.Locale

data class OpdsNavLink(
    val title: String,
    val url: String
)

data class OpdsBrowseResult(
    val feedTitle: String,
    val books: List<RemoteBookItem>,
    val subsections: List<OpdsNavLink>,
    val nextPageUrl: String? = null
)

class BookCatalogClient(private val settingsStore: SettingsStore) {

    suspend fun searchArxiv(query: String, maxResults: Int = 25): Result<List<RemoteBookItem>> = withContext(Dispatchers.IO) {
        runCatching {
            val q = query.trim().ifEmpty { "cat:cs.CR OR binary exploitation OR llm security" }
            val encoded = URLEncoder.encode(q, "UTF-8")
            val url = "https://export.arxiv.org/api/query?search_query=all:$encoded&start=0&max_results=$maxResults&sortBy=relevance&sortOrder=descending"
            val client = HttpClients.buildStandardClient(settingsStore.settings.value)
            val req = Request.Builder().url(url).header("User-Agent", HttpClients.DEFAULT_USER_AGENT).build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("arXiv HTTP ${resp.code}")
                val xml = resp.body?.string().orEmpty()
                parseArxivAtom(xml)
            }
        }
    }

    suspend fun searchGutenberg(query: String): Result<List<RemoteBookItem>> = withContext(Dispatchers.IO) {
        runCatching {
            val q = query.trim()
            val url = if (q.isEmpty()) {
                "https://gutendex.com/books/?sort=popular"
            } else {
                "https://gutendex.com/books/?search=${URLEncoder.encode(q, "UTF-8")}"
            }
            val client = HttpClients.buildStandardClient(settingsStore.settings.value)
            val req = Request.Builder().url(url).header("User-Agent", HttpClients.DEFAULT_USER_AGENT).build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("Gutendex HTTP ${resp.code}")
                val json = resp.body?.string().orEmpty()
                parseGutendexJson(json)
            }
        }
    }

    suspend fun fetchOpdsFeed(feedUrl: String): Result<OpdsBrowseResult> = withContext(Dispatchers.IO) {
        runCatching {
            val client = HttpClients.buildStandardClient(settingsStore.settings.value)
            val req = Request.Builder()
                .url(feedUrl)
                .header("User-Agent", HttpClients.DEFAULT_USER_AGENT)
                .header("Accept", "application/atom+xml, application/xml, text/xml;q=0.9, */*;q=0.8")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("OPDS HTTP ${resp.code}")
                val xml = resp.body?.string().orEmpty()
                parseOpdsAtom(xml, feedUrl)
            }
        }
    }

    companion object {
        private val arxivIdRegex = Regex("""(?:arxiv:|arxiv\.org/(?:abs|pdf)/)?(\d{4}\.\d{4,5}(?:v\d+)?)""", RegexOption.IGNORE_CASE)

        fun resolveDirectTarget(rawInput: String): RemoteBookItem? {
            val input = rawInput.trim()
            if (input.isEmpty()) return null

            // Match arXiv ID or arXiv URL
            val arxivMatch = arxivIdRegex.find(input)
            if (arxivMatch != null && (input.contains("arxiv", ignoreCase = true) || input.matches(Regex("""^\d{4}\.\d{4,5}(v\d+)?$""")))) {
                val id = arxivMatch.groupValues[1]
                return RemoteBookItem(
                    id = "arxiv_$id",
                    title = "arXiv:$id",
                    authors = "",
                    format = DocFormat.PDF,
                    downloadUrl = "https://arxiv.org/pdf/$id.pdf",
                    source = RemoteBookSource.DIRECT_URL,
                    arxivId = id,
                    targetSpace = LibrarySpace.PAPERS
                )
            }

            if (!input.startsWith("http://", ignoreCase = true) && !input.startsWith("https://", ignoreCase = true)) {
                return null
            }

            val lower = input.lowercase(Locale.US)
            val fmt = when {
                lower.contains(".epub") -> DocFormat.EPUB
                lower.contains(".mobi") || lower.contains(".azw") || lower.contains(".prc") -> DocFormat.MOBI
                lower.contains(".pdf") -> DocFormat.PDF
                lower.contains(".md") -> DocFormat.MARKDOWN
                lower.contains(".txt") -> DocFormat.TXT
                else -> DocFormat.UNKNOWN
            }
            val fileName = input.substringBefore('?').substringAfterLast('/').ifBlank { "download_${System.currentTimeMillis()}" }
            return RemoteBookItem(
                id = "url_${input.hashCode()}",
                title = fileName,
                authors = "",
                format = fmt,
                downloadUrl = input,
                source = RemoteBookSource.DIRECT_URL,
                targetSpace = if (fmt == DocFormat.PDF) LibrarySpace.PAPERS else LibrarySpace.BOOKS
            )
        }

        fun parseArxivAtom(xml: String): List<RemoteBookItem> {
            val doc = Jsoup.parse(xml, "", Parser.xmlParser())
            return doc.select("entry").mapNotNull { entry ->
                val rawId = entry.selectFirst("id")?.text()?.trim().orEmpty()
                val arxivId = rawId.substringAfterLast("/abs/").substringAfterLast("/").trim()
                val title = entry.selectFirst("title")?.text()?.replace(Regex("\\s+"), " ")?.trim().orEmpty()
                if (title.isBlank()) return@mapNotNull null

                val authors = entry.select("author > name").map { it.text().trim() }.filter { it.isNotEmpty() }.joinToString(", ")
                val summary = entry.selectFirst("summary")?.text()?.replace(Regex("\\s+"), " ")?.trim().orEmpty()
                val published = entry.selectFirst("published")?.text()?.take(4).orEmpty()
                val category = entry.selectFirst("arxiv|primary_category, category")?.attr("term").orEmpty()
                val doi = entry.selectFirst("arxiv|doi")?.text()?.trim().orEmpty()

                val pdfLink = entry.select("link")
                    .firstOrNull { it.attr("title").equals("pdf", true) || it.attr("type").equals("application/pdf", true) }
                    ?.attr("href")
                    ?.let { if (it.startsWith("http://")) "https://${it.removePrefix("http://")}" else it }
                    ?: if (arxivId.isNotBlank()) "https://arxiv.org/pdf/$arxivId.pdf" else ""

                if (pdfLink.isBlank()) return@mapNotNull null

                RemoteBookItem(
                    id = "arxiv_$arxivId",
                    title = title,
                    authors = authors,
                    summary = summary,
                    format = DocFormat.PDF,
                    downloadUrl = pdfLink,
                    source = RemoteBookSource.ARXIV,
                    publishedYear = published,
                    arxivId = arxivId,
                    doi = doi,
                    category = category,
                    targetSpace = LibrarySpace.PAPERS
                )
            }
        }

        fun parseGutendexJson(rawJson: String): List<RemoteBookItem> {
            val root = JSONObject(rawJson)
            val results = root.optJSONArray("results") ?: return emptyList()
            val out = mutableListOf<RemoteBookItem>()
            for (i in 0 until results.length()) {
                val obj = results.optJSONObject(i) ?: continue
                val id = obj.optInt("id", i).toString()
                val title = obj.optString("title", "").trim()
                if (title.isBlank()) continue

                val authorsArr = obj.optJSONArray("authors")
                val authors = buildList {
                    if (authorsArr != null) {
                        for (j in 0 until authorsArr.length()) {
                            authorsArr.optJSONObject(j)?.optString("name")?.takeIf { it.isNotBlank() }?.let(::add)
                        }
                    }
                }.joinToString(", ")

                val subjectsArr = obj.optJSONArray("subjects")
                val cat = subjectsArr?.optString(0).orEmpty().take(36)

                val formats = obj.optJSONObject("formats") ?: continue
                val epubUrl = formats.optString("application/epub+zip")
                val mobiUrl = formats.optString("application/x-mobipocket-ebook")
                val txtUrl = formats.optString("text/plain; charset=utf-8")
                    .ifBlank { formats.optString("text/plain; charset=us-ascii") }

                val (dlUrl, fmt) = when {
                    epubUrl.isNotBlank() -> epubUrl to DocFormat.EPUB
                    mobiUrl.isNotBlank() -> mobiUrl to DocFormat.MOBI
                    txtUrl.isNotBlank() -> txtUrl to DocFormat.TXT
                    else -> continue
                }

                out.add(
                    RemoteBookItem(
                        id = "gutenberg_$id",
                        title = title,
                        authors = authors,
                        summary = "Project Gutenberg #$id — Downloads: ${obj.optInt("download_count", 0)}",
                        format = fmt,
                        downloadUrl = dlUrl,
                        source = RemoteBookSource.GUTENBERG,
                        category = cat,
                        targetSpace = LibrarySpace.BOOKS
                    )
                )
            }
            return out
        }

        fun parseOpdsAtom(xml: String, baseUrl: String): OpdsBrowseResult {
            val doc = Jsoup.parse(xml, "", Parser.xmlParser())
            val feedTitle = doc.selectFirst("feed > title")?.text()?.trim().orEmpty().ifBlank { "OPDS Catalog" }
            val books = mutableListOf<RemoteBookItem>()
            val subsections = mutableListOf<OpdsNavLink>()

            val nextUrl = doc.select("feed > link[rel=next]").firstOrNull()?.attr("href")
                ?.let { resolveUrl(baseUrl, it) }

            for (entry in doc.select("entry")) {
                val title = entry.selectFirst("title")?.text()?.trim().orEmpty()
                if (title.isBlank()) continue
                val authors = entry.select("author > name").map { it.text().trim() }.filter { it.isNotEmpty() }.joinToString(", ")
                val summary = entry.selectFirst("summary, content")?.text()?.let { Jsoup.parse(it).text().trim() }.orEmpty()
                val links = entry.select("link")

                // Look for acquisition download links (prefer EPUB > PDF > MOBI)
                var chosenUrl = ""
                var chosenFmt = DocFormat.UNKNOWN
                for (link in links) {
                    val rel = link.attr("rel").lowercase(Locale.US)
                    val type = link.attr("type").lowercase(Locale.US)
                    val href = link.attr("href").trim()
                    if (href.isBlank()) continue
                    if (rel.contains("acquisition") || type.contains("epub") || type.contains("pdf") || type.contains("mobi")) {
                        val fmt = when {
                            type.contains("epub") || href.endsWith(".epub", true) -> DocFormat.EPUB
                            type.contains("pdf") || href.endsWith(".pdf", true) -> DocFormat.PDF
                            type.contains("mobi") || type.contains("kindle") || href.endsWith(".mobi", true) -> DocFormat.MOBI
                            else -> continue
                        }
                        val abs = resolveUrl(baseUrl, href)
                        if (chosenUrl.isBlank() || fmt == DocFormat.EPUB) {
                            chosenUrl = abs
                            chosenFmt = fmt
                        }
                    }
                }

                if (chosenUrl.isNotBlank()) {
                    books.add(
                        RemoteBookItem(
                            id = "opds_${entry.selectFirst("id")?.text()?.hashCode() ?: title.hashCode()}",
                            title = title,
                            authors = authors,
                            summary = summary.take(300),
                            format = chosenFmt,
                            downloadUrl = chosenUrl,
                            source = RemoteBookSource.OPDS,
                            targetSpace = if (chosenFmt == DocFormat.PDF) LibrarySpace.PAPERS else LibrarySpace.BOOKS
                        )
                    )
                } else {
                    // Navigation subsection entry
                    val navLink = links.firstOrNull {
                        val t = it.attr("type").lowercase(Locale.US)
                        t.contains("atom+xml") || t.contains("opds-catalog")
                    } ?: links.firstOrNull()
                    val href = navLink?.attr("href")?.trim().orEmpty()
                    if (href.isNotBlank()) {
                        subsections.add(OpdsNavLink(title = title, url = resolveUrl(baseUrl, href)))
                    }
                }
            }

            return OpdsBrowseResult(
                feedTitle = feedTitle,
                books = books,
                subsections = subsections,
                nextPageUrl = nextUrl
            )
        }

        private fun resolveUrl(base: String, relative: String): String {
            if (relative.startsWith("http://", true) || relative.startsWith("https://", true)) return relative
            return runCatching { URI(base).resolve(relative).toString() }.getOrDefault(relative)
        }
    }
}
