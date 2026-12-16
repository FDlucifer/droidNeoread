package xyz.lucifer11.neoread

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import xyz.lucifer11.neoread.data.model.DocFormat
import xyz.lucifer11.neoread.data.model.DocumentItem
import xyz.lucifer11.neoread.data.model.LibrarySpace
import xyz.lucifer11.neoread.engine.OutlineParser
import java.io.File

class OutlineParserTest {

    @Test
    fun parsesSyntheticMarkdownOutlineAndRoundTrips() {
        val md = """
            # 文档库入口大纲

            ## 目录结构总览
            - [电子书](#电子书)

            ## 电子书（Ebooks）
            ### 二进制分析与漏洞研究
            *逆向、调试器与内核利用*
            - [Building a Debugger (Sy Brand)](ebooks/binary-vuln-research/Building%20a%20Debugger%20(Sy%20Brand).epub)
            - [Heap-Exploitation-glibc](ebooks/binary-vuln-research/Heap-Exploitation-glibc.pdf)

            ## 论文与技术报告（Papers）
            ### Linux 内核利用与加固
            *内核漏洞与 Page Spray*
            - [DirtyCred-Escalating-Privilege](papers/linux-kernel-exploit/DirtyCred-Escalating-Privilege.pdf)

            ## NeoRead 导入记录
            - [ShouldBeIgnored](ebooks/ignored.pdf)
        """.trimIndent()

        val parsed = OutlineParser.parseMarkdown(md)
        assertEquals("文档库入口大纲", parsed.title)
        assertEquals(2, parsed.categories.size)
        assertEquals(3, parsed.entries.size)

        val first = parsed.entries[0]
        assertEquals(LibrarySpace.BOOKS, first.librarySpace)
        assertEquals("二进制分析与漏洞研究", first.categoryName)
        assertEquals("逆向、调试器与内核利用", first.categoryDescription)
        assertEquals("ebooks/binary-vuln-research/Building a Debugger (Sy Brand).epub", first.relativePath)

        val paper = parsed.entries[2]
        assertEquals(LibrarySpace.PAPERS, paper.librarySpace)
        assertEquals("Linux 内核利用与加固", paper.categoryName)

        // Round-trip write-back test
        val docs = parsed.entries.mapIndexed { i, e ->
            DocumentItem(
                id = "doc_$i",
                title = e.displayTitle,
                format = DocFormat.PDF,
                librarySpace = e.librarySpace,
                category = e.categoryName,
                categoryDesc = e.categoryDescription,
                relativePath = e.relativePath,
                outlineOrder = e.orderIndex
            )
        }
        val regenerated = OutlineParser.generateMarkdown(docs, parsed.categories)
        val reparsed = OutlineParser.parseMarkdown(regenerated)
        assertEquals(3, reparsed.entries.size)
        assertEquals(first.relativePath, reparsed.entries[0].relativePath)
    }

    @Test
    fun parsesRealUserOutlineReadmeFromD1BooksIfPresent() {
        val realReadme = File("D:\\1books\\README.md")
        if (realReadme.exists()) {
            val content = realReadme.readText(Charsets.UTF_8)
            // Only validate legacy bullet-list outline format (`- [Title](ebooks/...)`)
            val isLegacyBulletOutline = content.lineSequence().any {
                val t = it.trimStart()
                t.startsWith("- [") && (t.contains("(ebooks/") || t.contains("(papers/"))
            }
            if (!isLegacyBulletOutline) return

            val parsed = OutlineParser.parseMarkdown(content)
            val books = parsed.entries.filter { it.librarySpace == LibrarySpace.BOOKS }
            val papers = parsed.entries.filter { it.librarySpace == LibrarySpace.PAPERS }
            assertTrue("Expected ebooks in D:\\1books\\README.md", books.size >= 74)
            assertTrue("Expected papers in D:\\1books\\README.md", papers.size >= 146)
            assertTrue("Should have >20 categories", parsed.categories.size >= 20)
            // Verify every single parsed relative path actually exists on disk!
            val missing = parsed.entries.filter { e -> !File("D:\\1books", e.relativePath).exists() }
            assertTrue("Missing files from outline: ${missing.take(5).map { it.relativePath }}", missing.isEmpty())
        }
    }
}
