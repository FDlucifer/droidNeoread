package xyz.lucifer11.neoread

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import xyz.lucifer11.neoread.data.model.DocFormat
import xyz.lucifer11.neoread.data.repository.SampleDocumentGenerator
import xyz.lucifer11.neoread.engine.EpubBookEngine
import xyz.lucifer11.neoread.engine.FormatDetector
import xyz.lucifer11.neoread.engine.MobiBookEngine
import xyz.lucifer11.neoread.engine.PdfBookEngine
import xyz.lucifer11.neoread.engine.PdfTextSpan
import xyz.lucifer11.neoread.engine.TextBookEngine
import java.io.File

class BookEnginesTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun epubEngineParsesSampleMetadataTocChaptersAndSearch() = runTest {
        val epubFile = tmp.newFile("sample.epub")
        SampleDocumentGenerator.writeSampleEpub(epubFile)
        assertEquals(DocFormat.EPUB, FormatDetector.detectFile(epubFile))

        EpubBookEngine.open(epubFile).use { engine ->
            assertEquals("0xFD Field Manual: Systems & Binary Exploitation", engine.title)
            assertEquals("0xfd // lucifer11.xyz", engine.author)
            assertEquals(3, engine.unitCount)
            assertEquals(3, engine.toc.size)

            val ch1 = engine.loadChapterHtml(0)
            assertTrue(ch1.paragraphs.isNotEmpty())
            assertTrue(ch1.htmlBody.contains("data-pidx=\"0\""))
            assertTrue(ch1.htmlBody.contains("data-phash="))

            val hits = engine.search("RELRO")
            assertEquals(1, hits.size)
            assertEquals(1, hits[0].unitIndex)
        }
    }

    @Test
    fun mobiEngineParsesSampleAndPalmDocLz77Decompression() = runTest {
        val mobiFile = tmp.newFile("sample.mobi")
        SampleDocumentGenerator.writeSampleMobi(mobiFile)
        assertEquals(DocFormat.MOBI, FormatDetector.detectFile(mobiFile))

        MobiBookEngine.open(mobiFile).use { engine ->
            assertEquals("Cyberdeck Protocol Field Notes (MOBI)", engine.title)
            assertEquals("0xfd // NeoRead Lab", engine.author)
            assertTrue(engine.unitCount >= 1)

            val ch = engine.loadChapterHtml(0)
            assertTrue(ch.paragraphs.any { it.text.contains("PalmDB") })
            val hits = engine.search("Reverse Engineering")
            assertTrue(hits.isNotEmpty())
        }

        // Verify PalmDOC LZ77 back-reference & space+char (0xC0..0xFF) decompression directly
        // "hello" + (0xC0 | 'w') -> "hello w", then back-ref distance 7, len 5 -> "hello"
        val literal = "hello".toByteArray(Charsets.US_ASCII)
        val spaceW = byteArrayOf((0x80 or 'w'.code).toByte()) // 0xF7 -> ' ' + 'w'
        val backRefDist7Len3 = ((7 shl 3) or 0) or 0x8000 // distance=7, length=3 ("hel")
        val lz77 = literal + spaceW + byteArrayOf(
            ((backRefDist7Len3 shr 8) and 0xFF).toByte(),
            (backRefDist7Len3 and 0xFF).toByte()
        )
        val decoded = String(MobiBookEngine.decompressPalmDoc(lz77), Charsets.US_ASCII)
        assertEquals("hello whel", decoded)
    }

    @Test
    fun textBookEngineChunksAndRendersMarkdownCodeFrames() = runTest {
        val mdFile = tmp.newFile("audit.md")
        mdFile.writeText(
            """
            # Chapter 1: Heap Layout
            This paragraph explains chunk consolidation.

            ```c
            void *p = malloc(0x80);
            ```

            # Chapter 2: Kernel Spray
            Cross-cache attack analysis.
            """.trimIndent()
        )
        TextBookEngine.open(mdFile, DocFormat.MARKDOWN).use { engine ->
            assertTrue(engine.unitCount >= 1)
            val ch = engine.loadChapterHtml(0)
            assertTrue(ch.htmlBody.contains("code-frame"))
            assertTrue(ch.htmlBody.contains("malloc(0x80)"))
            val hits = engine.search("Cross-cache")
            assertTrue(hits.isNotEmpty())
        }
    }

    @Test
    fun opensRealEpubFromUserLibraryIfPresent() = runTest {
        val realDir = File("D:\\1books\\ebooks\\binary-vuln-research")
        val realEpub = realDir.listFiles()?.firstOrNull { it.extension.equals("epub", true) }
        if (realEpub != null && realEpub.exists()) {
            EpubBookEngine.open(realEpub).use { engine ->
                assertTrue("Real EPUB should have chapters", engine.unitCount > 0)
                assertTrue("Real EPUB should have TOC", engine.toc.isNotEmpty())
                val first = engine.loadChapterHtml(0)
                assertTrue(first.htmlBody.isNotBlank())
            }
        }
    }

    @Test
    fun assemblesTwoColumnAcademicPdfInReadingOrder() {
        // Simulate an IEEE 612pt two-column page: full-width title, then interleaved left/right column lines
        val spans = listOf(
            PdfTextSpan("New Exploit Methods against Ptmalloc of GLIBC", 120f, 490f, 90f, 16f),
            PdfTextSpan("Abstract—GNU Libc is standard.", 50f, 290f, 160f, 9.5f),
            PdfTextSpan("Currently most Linux distros use GLIBC.", 320f, 560f, 160f, 9.5f),
            PdfTextSpan("Left line 2 continues abstract.", 50f, 290f, 172f, 9.5f),
            PdfTextSpan("Right line 2 explains malloc.", 320f, 560f, 172f, 9.5f),
            PdfTextSpan("1. Introduction", 50f, 160f, 195f, 11f),
            PdfTextSpan("Right line 3 explains free.", 320f, 560f, 184f, 9.5f),
            PdfTextSpan("Left intro line 1.", 50f, 290f, 210f, 9.5f),
            PdfTextSpan("Right line 4 continues.", 320f, 560f, 196f, 9.5f),
            PdfTextSpan("Left intro line 2.", 50f, 290f, 222f, 9.5f),
            PdfTextSpan("Right line 5 finishes.", 320f, 560f, 208f, 9.5f),
            PdfTextSpan("Left intro line 3.", 50f, 290f, 234f, 9.5f),
            PdfTextSpan("Right line 6 end.", 320f, 560f, 220f, 9.5f)
        )
        val ordered = PdfBookEngine.assembleGeometricPageText(spans, pageWidth = 612f)
        val idxTitle = ordered.indexOf("New Exploit Methods")
        val idxLeftEnd = ordered.indexOf("Left intro line 3.")
        val idxRightStart = ordered.indexOf("Currently most Linux")
        assertTrue("Header should appear before left column", idxTitle in 0 until idxLeftEnd)
        assertTrue("Complete left column must finish before right column begins", idxLeftEnd in 0 until idxRightStart)
    }
}
