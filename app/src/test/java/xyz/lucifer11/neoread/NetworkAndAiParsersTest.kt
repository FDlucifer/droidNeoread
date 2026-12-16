package xyz.lucifer11.neoread

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import xyz.lucifer11.neoread.data.model.AiChannel
import xyz.lucifer11.neoread.data.model.DocFormat
import xyz.lucifer11.neoread.data.model.LibrarySpace
import xyz.lucifer11.neoread.data.model.ReadingViewMode
import xyz.lucifer11.neoread.data.prefs.ReaderThemeId
import xyz.lucifer11.neoread.engine.CommandAndCitationParser
import xyz.lucifer11.neoread.engine.HtmlParagraphAnnotator
import xyz.lucifer11.neoread.engine.ReaderCommand
import xyz.lucifer11.neoread.network.AiStreamingClient
import xyz.lucifer11.neoread.network.BookCatalogClient
import xyz.lucifer11.neoread.network.NativeAiAuthManager
import xyz.lucifer11.neoread.network.TranslationService

class NetworkAndAiParsersTest {

    @Test
    fun parsesArxivAtomXml() {
        val xml = """
            <feed xmlns="http://www.w3.org/2005/Atom" xmlns:arxiv="http://arxiv.org/schemas/atom">
              <entry>
                <id>http://arxiv.org/abs/2401.12345v1</id>
                <published>2024-01-22T18:00:00Z</published>
                <title>Kernel Page Spray Analysis</title>
                <summary>Detailed study of page allocator exploits.</summary>
                <author><name>Alice Sec</name></author>
                <author><name>Bob Pwn</name></author>
                <arxiv:primary_category term="cs.CR"/>
                <link title="pdf" href="http://arxiv.org/pdf/2401.12345v1" type="application/pdf"/>
              </entry>
            </feed>
        """.trimIndent()
        val list = BookCatalogClient.parseArxivAtom(xml)
        assertEquals(1, list.size)
        assertEquals("2401.12345v1", list[0].arxivId)
        assertEquals("https://arxiv.org/pdf/2401.12345v1", list[0].downloadUrl)
        assertEquals(LibrarySpace.PAPERS, list[0].targetSpace)
    }

    @Test
    fun parsesGutendexAndOpdsAndDirectArxiv() {
        val gutJson = """
            {"results":[{"id":1342,"title":"Pride and Prejudice","download_count":50000,
              "authors":[{"name":"Austen, Jane"}],
              "subjects":["Fiction"],
              "formats":{"application/epub+zip":"https://gutenberg.org/ebooks/1342.epub.images"}}]}
        """.trimIndent()
        val gBooks = BookCatalogClient.parseGutendexJson(gutJson)
        assertEquals(1, gBooks.size)
        assertEquals(DocFormat.EPUB, gBooks[0].format)

        val opdsXml = """
            <feed xmlns="http://www.w3.org/2005/Atom">
              <title>Calibre Vault</title>
              <entry>
                <id>urn:book:1</id>
                <title>ELF Internals</title>
                <author><name>0xfd</name></author>
                <link rel="http://opds-spec.org/acquisition" type="application/epub+zip" href="/books/elf.epub"/>
              </entry>
            </feed>
        """.trimIndent()
        val opds = BookCatalogClient.parseOpdsAtom(opdsXml, "https://books.local/opds")
        assertEquals(1, opds.books.size)
        assertEquals("https://books.local/books/elf.epub", opds.books[0].downloadUrl)

        val direct = BookCatalogClient.resolveDirectTarget("arxiv:1706.03762")
        assertNotNull(direct)
        assertEquals("https://arxiv.org/pdf/1706.03762.pdf", direct!!.downloadUrl)
    }

    @Test
    fun parsesSseDeltasForChatGptCodexGeminiDeepSeekAndBatchTranslate() {
        assertEquals(
            "codex",
            AiStreamingClient.extractCodexResponsesDelta("""{"type":"response.output_text.delta","delta":"codex"}""")
        )
        assertEquals(
            "hello",
            AiStreamingClient.extractOpenAiDelta("""{"choices":[{"delta":{"content":"hello"}}]}""")
        )
        assertEquals(
            "think",
            AiStreamingClient.extractOpenAiDelta("""{"choices":[{"delta":{"reasoning_content":"think"}}]}""", includeReasoning = true)
        )
        // Regression test for DeepSeek JSON null content on reasoning chunks (must NEVER emit literal "null"!)
        val dsDetail = AiStreamingClient.extractOpenAiDeltaDetail("""{"choices":[{"delta":{"content":null,"reasoning_content":"step1"}}]}""")
        assertEquals("", dsDetail.content)
        assertEquals("step1", dsDetail.reasoning)
        assertNull(AiStreamingClient.extractOpenAiDelta("""{"choices":[{"delta":{"content":null,"reasoning_content":"step1"}}]}""", includeReasoning = false))

        assertEquals(
            "world",
            AiStreamingClient.extractGeminiDelta("""{"candidates":[{"content":{"parts":[{"text":"world"}]}}]}""")
        )
        // Gemini Cloud Code Assist v1internal wrapped SSE + thought filtering
        val gemDetail = AiStreamingClient.extractGeminiDeltaDetail(
            """{"response":{"candidates":[{"content":{"parts":[{"text":"内部推理","thought":true},{"text":"最终译文"}]}}]}}"""
        )
        assertEquals("最终译文", gemDetail.content)
        assertEquals("内部推理", gemDetail.reasoning)
        assertEquals(
            "最终译文",
            AiStreamingClient.extractGeminiDelta(
                """{"response":{"candidates":[{"content":{"parts":[{"text":"内部推理","thought":true},{"text":"最终译文"}]}}]}}""",
                includeReasoning = false
            )
        )
        assertEquals(
            "你好世界",
            TranslationService.parseGoogleGtxJson("""[[["你好","hello",null,null,10],["世界","world",null,null,10]]]""")
        )

        val batchReply = """
            <<<B0>>> [H1]
            内核堆风水与跨缓存攻击
            <<<B1>>>
            [H2]
            1. 引言
            <<<B2>>> [BODY]
            本文提出一种稳定的物理页喷射原语。
        """.trimIndent()
        val parsed = TranslationService.parseBatchBlocks(batchReply, 3)
        assertEquals(3, parsed.size)
        assertEquals("内核堆风水与跨缓存攻击", parsed[0])
        assertEquals("1. 引言", parsed[1])
        assertEquals("本文提出一种稳定的物理页喷射原语。", parsed[2])
    }

    @Test
    fun structuresPdfPageHierarchyAndDehyphenatesLines() {
        val rawPdf = """
            Cross-Cache Attacks in Linux Kernel
            1. Introduction
            Modern Linux kernel allo-
            cators isolate slab caches.
            struct cred *new_cred = prepare_creds();
            Figure 1: Overview of page spray.
        """.trimIndent()
        val html = HtmlParagraphAnnotator.structurePdfPageToHtml(rawPdf, pageIndex = 0)
        assertTrue(html.contains("<h1>Cross-Cache Attacks in Linux Kernel</h1>"))
        assertTrue(html.contains("<h2>1. Introduction</h2>"))
        assertTrue(html.contains("allocators isolate slab caches."))
        assertTrue(html.contains("<pre><code>struct cred *new_cred = prepare_creds();</code></pre>"))
        assertTrue(html.contains("nr-caption"))
    }

    @Test
    fun parsesVimCommandsAndClickableCitations() {
        assertEquals(ReaderCommand.GotoUnit(42), CommandAndCitationParser.parseCommand(":goto 42"))
        assertEquals(ReaderCommand.Search("KASLR"), CommandAndCitationParser.parseCommand("/KASLR"))
        assertEquals(ReaderCommand.SwitchViewMode(ReadingViewMode.BILINGUAL), CommandAndCitationParser.parseCommand(":tr"))
        assertEquals(ReaderCommand.TranslateFullDocument, CommandAndCitationParser.parseCommand(":trall"))
        assertEquals(ReaderCommand.ExportTranslatedPdf, CommandAndCitationParser.parseCommand(":pdf"))
        assertEquals(ReaderCommand.SwitchTheme(ReaderThemeId.OLED_VOID), CommandAndCitationParser.parseCommand(":theme oled"))
        assertEquals(ReaderCommand.SwitchAiChannel(AiChannel.CHATGPT), CommandAndCitationParser.parseCommand(":chatgpt"))
        assertEquals(ReaderCommand.SwitchAiChannel(AiChannel.GEMINI), CommandAndCitationParser.parseCommand(":gemini"))
        assertEquals(ReaderCommand.SwitchAiChannel(AiChannel.DEEPSEEK), CommandAndCitationParser.parseCommand(":deepseek"))

        val cites = CommandAndCitationParser.extractCitations("见原文 [P.12] 与段落 [§3] 以及 [P.12] 重复引用。")
        assertEquals(2, cites.size)
        assertTrue(cites[0].isPage && cites[0].number == 12)
        assertTrue(!cites[1].isPage && cites[1].number == 3)
    }

    @Test
    fun discoversLatestModelsForCodexAndGemini() {
        val codexJson = """
            {"models":[
              {"slug":"gpt-6.1-terra","supported_in_api":true},
              {"slug":"gpt-6-sol","supported_in_api":true},
              {"slug":"codex-auto-review","supported_in_api":true},
              {"slug":"hidden-legacy","supported_in_api":false}
            ]}
        """.trimIndent()
        val codexModels = NativeAiAuthManager.parseCodexModelsJson(codexJson)
        assertEquals(listOf("gpt-6.1-terra", "gpt-6-sol"), codexModels)

        val sortedGemini = NativeAiAuthManager.sortLatestGeminiModels(
            listOf("gemini-2.0-flash", "gemini-2.5-pro", "gemini-3.8-flash", "gemini-4-carbon", "gemini-3.1-flash-lite")
        )
        assertEquals("gemini-4-carbon", sortedGemini[0])
        assertEquals("gemini-3.8-flash", sortedGemini[1])
        assertEquals("gemini-3.1-flash-lite", sortedGemini[2])

        // Verify RFC 8252 PKCE S256 parameters are well-formed for standard Google OAuth 2.0
        val verifier = NativeAiAuthManager.generateCodeVerifier()
        val challenge = NativeAiAuthManager.computeS256Challenge(verifier)
        assertTrue(verifier.length >= 43)
        assertTrue(challenge.isNotBlank() && !challenge.contains("="))
    }
}
