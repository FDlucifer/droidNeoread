package xyz.lucifer11.neoread.engine

import xyz.lucifer11.neoread.data.model.DocumentItem
import xyz.lucifer11.neoread.data.model.LibrarySpace
import xyz.lucifer11.neoread.data.model.OutlineCategory
import java.net.URLDecoder
import java.net.URLEncoder

data class OutlineDocEntry(
    val displayTitle: String,
    val relativePath: String,
    val categoryName: String,
    val categoryDescription: String,
    val librarySpace: LibrarySpace,
    val orderIndex: Int
)

data class ParsedOutline(
    val title: String,
    val categories: List<OutlineCategory>,
    val entries: List<OutlineDocEntry>
)

/**
 * Dynamic Markdown Outline Parser & Generator compatible with D:\1books\README.md (`文档库入口大纲`)
 * and user-editable vault outlines (`README.md` / `outline.md`).
 *
 * Parses:
 *   ## 电子书（Ebooks） / ## Books
 *   ## 论文与技术报告（Papers） / ## Papers
 *   ### Category Title
 *   *Optional italic category description*
 *   - [Display Title](relative/url-encoded/path.pdf)
 *
 * Ignores non-catalog trailing sections such as `## NeoRead 导入记录`.
 */
object OutlineParser {

    // Matches `- [Title](path)` where path may contain balanced parentheses like `(z-library.sk)`!
    private val bulletLinkRegex = Regex("""^\s*[-*]\s+\[(.+?)]\((.+)\)\s*$""")

    fun parseMarkdown(markdown: String): ParsedOutline {
        var outlineTitle = "文档库入口大纲"
        var currentSpace: LibrarySpace? = null
        var currentCategory = ""
        var currentDesc = ""
        var ignoreSection = false

        val categories = linkedMapOf<String, OutlineCategory>()
        val entries = mutableListOf<OutlineDocEntry>()
        var catOrder = 0
        var docOrder = 0

        for (rawLine in markdown.lines()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue

            // Top-level H1
            if (line.startsWith("# ") && !line.startsWith("## ")) {
                outlineTitle = line.removePrefix("# ").trim()
                continue
            }

            // Section H2 -> Switch between BOOKS, PAPERS, or ignore log sections
            if (line.startsWith("## ") && !line.startsWith("### ")) {
                val h2 = line.removePrefix("## ").trim()
                val lower = h2.lowercase()
                when {
                    lower.contains("导入记录") || lower.contains("import") || lower.contains("目录结构") || lower.contains("overview") -> {
                        ignoreSection = true
                        currentSpace = null
                        currentCategory = ""
                        currentDesc = ""
                    }
                    lower.contains("论文") || lower.contains("paper") || lower.contains("文献") || lower.contains("报告") -> {
                        ignoreSection = false
                        currentSpace = LibrarySpace.PAPERS
                        currentCategory = ""
                        currentDesc = ""
                    }
                    lower.contains("电子书") || lower.contains("ebook") || lower.contains("book") || lower.contains("书库") -> {
                        ignoreSection = false
                        currentSpace = LibrarySpace.BOOKS
                        currentCategory = ""
                        currentDesc = ""
                    }
                    else -> {
                        // Treat unknown H2 inside catalog as Books unless path says papers/
                        ignoreSection = false
                        if (currentSpace == null) currentSpace = LibrarySpace.BOOKS
                        currentCategory = h2
                        currentDesc = ""
                    }
                }
                continue
            }

            if (ignoreSection) continue

            // Category H3
            if (line.startsWith("### ")) {
                val catName = line.removePrefix("### ").trim()
                currentCategory = catName
                currentDesc = ""
                val space = currentSpace ?: LibrarySpace.BOOKS
                val catKey = "${space.name}::$catName"
                if (catKey !in categories) {
                    categories[catKey] = OutlineCategory(
                        id = "cat_${catKey.hashCode().toUInt().toString(16)}",
                        name = catName,
                        description = "",
                        librarySpace = space,
                        orderIndex = catOrder++
                    )
                }
                continue
            }

            // Optional italic category description: *description*
            if (line.startsWith("*") && line.endsWith("*") && !line.startsWith("**") && line.length > 2 && currentCategory.isNotEmpty()) {
                currentDesc = line.substring(1, line.length - 1).trim()
                val space = currentSpace ?: LibrarySpace.BOOKS
                val catKey = "${space.name}::$currentCategory"
                categories[catKey]?.let { existing ->
                    categories[catKey] = existing.copy(description = currentDesc)
                }
                continue
            }

            // Document link entry: - [Title](relative/path.ext)
            val m = bulletLinkRegex.matchEntire(line)
            if (m != null) {
                val rawTitle = m.groupValues[1].trim()
                val rawTarget = m.groupValues[2].trim()
                // Skip pure anchor links like (#电子书ebooks) or remote http links in TOC overview
                if (rawTarget.startsWith("#") || rawTarget.startsWith("http://") || rawTarget.startsWith("https://")) {
                    continue
                }
                val decodedPath = decodeRelativePath(rawTarget)
                val effectiveSpace = when {
                    currentSpace != null -> currentSpace
                    decodedPath.startsWith("papers/", ignoreCase = true) -> LibrarySpace.PAPERS
                    else -> LibrarySpace.BOOKS
                }
                val effectiveCat = currentCategory.ifBlank { inferCategoryFromRelativePath(decodedPath) }
                val catKey = "${effectiveSpace.name}::$effectiveCat"
                if (catKey !in categories) {
                    categories[catKey] = OutlineCategory(
                        id = "cat_${catKey.hashCode().toUInt().toString(16)}",
                        name = effectiveCat,
                        description = currentDesc,
                        librarySpace = effectiveSpace,
                        orderIndex = catOrder++
                    )
                }
                entries.add(
                    OutlineDocEntry(
                        displayTitle = rawTitle,
                        relativePath = decodedPath,
                        categoryName = effectiveCat,
                        categoryDescription = currentDesc,
                        librarySpace = effectiveSpace,
                        orderIndex = docOrder++
                    )
                )
            }
        }

        return ParsedOutline(
            title = outlineTitle,
            categories = categories.values.sortedBy { it.orderIndex },
            entries = entries
        )
    }

    /**
     * Generates a clean, dynamic README.md outline from the current library state so in-app edits
     * (new downloads, recategorizations, new categories) persist straight back into the outline file.
     */
    fun generateMarkdown(
        documents: List<DocumentItem>,
        categories: List<OutlineCategory>,
        outlineTitle: String = "文档库入口大纲"
    ): String {
        val activeDocs = documents.filter { !it.isInTrash }
        val books = activeDocs.filter { it.librarySpace == LibrarySpace.BOOKS }
        val papers = activeDocs.filter { it.librarySpace == LibrarySpace.PAPERS }
        val catDescMap = categories.associate { "${it.librarySpace.name}::${it.name}" to it.description }
        val catOrderMap = categories.associate { "${it.librarySpace.name}::${it.name}" to it.orderIndex }

        return buildString {
            appendLine("# $outlineTitle")
            appendLine()
            appendLine("> 统计：电子书 **${books.size}** 份 · 论文/报告等 **${papers.size}** 份 · 合计 **${activeDocs.size}** 份")
            appendLine()

            fun writeSpace(header: String, space: LibrarySpace, docs: List<DocumentItem>) {
                appendLine("## $header")
                appendLine()
                val grouped = docs.groupBy { it.category.ifBlank { "未分类" } }
                val sortedCatNames = grouped.keys.sortedWith(
                    compareBy<String> { catOrderMap["${space.name}::$it"] ?: Int.MAX_VALUE }.thenBy { it }
                )
                for (catName in sortedCatNames) {
                    appendLine("### $catName")
                    appendLine()
                    val desc = catDescMap["${space.name}::$catName"].orEmpty()
                        .ifBlank { grouped[catName]?.firstOrNull { it.categoryDesc.isNotBlank() }?.categoryDesc.orEmpty() }
                    if (desc.isNotBlank()) {
                        appendLine("*$desc*")
                        appendLine()
                    }
                    val items = grouped[catName].orEmpty().sortedWith(
                        compareBy<DocumentItem> { it.outlineOrder }.thenBy { it.title }
                    )
                    for (doc in items) {
                        val rel = doc.relativePath.ifBlank { doc.filePath.substringAfterLast('/') }
                        appendLine("- [${doc.title}](${encodeRelativePath(rel)})")
                    }
                    appendLine()
                }
            }

            writeSpace("电子书（Ebooks）", LibrarySpace.BOOKS, books)
            writeSpace("论文与技术报告（Papers）", LibrarySpace.PAPERS, papers)
        }
    }

    fun decodeRelativePath(raw: String): String {
        val clean = raw.trim().removeSurrounding("<", ">").replace('\\', '/').trimStart('/')
        // Decode percent-escapes without corrupting literal '+' signs in filenames!
        val protectedPlus = clean.replace("+", "%2B")
        return runCatching { URLDecoder.decode(protectedPlus, "UTF-8") }.getOrDefault(clean)
    }

    fun encodeRelativePath(relativePath: String): String {
        return relativePath.replace('\\', '/').split('/').joinToString("/") { seg ->
            URLEncoder.encode(seg, "UTF-8")
                .replace("+", "%20")
                .replace("%28", "(")
                .replace("%29", ")")
                .replace("%2C", ",")
                .replace("%5B", "[")
                .replace("%5D", "]")
        }
    }

    fun inferCategoryFromRelativePath(relativePath: String): String {
        val norm = relativePath.replace('\\', '/').trimStart('/')
        val parts = norm.split('/').filter { it.isNotEmpty() }
        if (parts.size <= 1) return "未分类"
        val folderParts = if (parts[0].equals("ebooks", true) || parts[0].equals("papers", true)) {
            parts.drop(1).dropLast(1)
        } else {
            parts.dropLast(1)
        }
        if (folderParts.isEmpty()) return "未分类"
        return folderParts.joinToString(" · ") { slug ->
            slug.replace('-', ' ').replace('_', ' ')
                .split(' ')
                .filter { it.isNotBlank() }
                .joinToString(" ") { w -> w.replaceFirstChar { it.uppercaseChar() } }
        }
    }
}
