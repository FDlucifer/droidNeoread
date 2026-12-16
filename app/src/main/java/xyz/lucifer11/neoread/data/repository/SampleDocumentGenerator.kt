package xyz.lucifer11.neoread.data.repository

import xyz.lucifer11.neoread.data.model.DocFormat
import xyz.lucifer11.neoread.data.model.LibrarySpace
import xyz.lucifer11.neoread.data.model.RemoteBookItem
import xyz.lucifer11.neoread.data.model.RemoteBookSource
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class GeneratedSample(
    val file: File,
    val space: LibrarySpace,
    val title: String,
    val metaHint: RemoteBookItem
)

/**
 * Generates real, valid local sample documents (EPUB3 + MOBI + PDF) so users can test
 * every format, TOC, night mode, bilingual translation, highlights, notes, and AI citations
 * immediately offline without needing external files first (just like NeoRead's sample docs).
 */
object SampleDocumentGenerator {

    fun generateSamples(vaultDir: File): List<GeneratedSample> {
        val epubFile = File(vaultDir, "sample_0xfd_binary_handbook.epub")
        writeSampleEpub(epubFile)

        val mobiFile = File(vaultDir, "sample_0xfd_cyberdeck_notes.mobi")
        writeSampleMobi(mobiFile)

        val pdfFile = File(vaultDir, "sample_0xfd_paper_memory_safety.pdf")
        writeSamplePdf(pdfFile)

        return listOf(
            GeneratedSample(
                file = epubFile,
                space = LibrarySpace.BOOKS,
                title = "0xFD Field Manual: Systems & Binary Exploitation",
                metaHint = RemoteBookItem(
                    id = "sample_epub",
                    title = "0xFD Field Manual: Systems & Binary Exploitation",
                    authors = "0xfd // lucifer11.xyz",
                    summary = "内置 EPUB3 示例手册：涵盖 ELF 加载、堆栈利用原语、双语对照翻译与可溯源 AI 提问演练。",
                    format = DocFormat.EPUB,
                    downloadUrl = "local://sample/epub",
                    source = RemoteBookSource.DIRECT_URL,
                    publishedYear = "2026",
                    category = "Binary Security",
                    targetSpace = LibrarySpace.BOOKS
                )
            ),
            GeneratedSample(
                file = mobiFile,
                space = LibrarySpace.BOOKS,
                title = "Cyberdeck Protocol Field Notes (MOBI)",
                metaHint = RemoteBookItem(
                    id = "sample_mobi",
                    title = "Cyberdeck Protocol Field Notes (MOBI)",
                    authors = "0xfd // NeoRead Lab",
                    summary = "内置 PalmDOC/MOBI 实测样本，验证流式记录分片解压、EXTH 元数据与夜间阅读排版。",
                    format = DocFormat.MOBI,
                    downloadUrl = "local://sample/mobi",
                    source = RemoteBookSource.DIRECT_URL,
                    publishedYear = "2026",
                    category = "Reverse Engineering",
                    targetSpace = LibrarySpace.BOOKS
                )
            ),
            GeneratedSample(
                file = pdfFile,
                space = LibrarySpace.PAPERS,
                title = "Zero-Copy Memory Safety in Modern Systems (Sample Paper)",
                metaHint = RemoteBookItem(
                    id = "sample_pdf",
                    title = "Zero-Copy Memory Safety in Modern Systems (Sample Paper)",
                    authors = "A. Researcher, 0xfd",
                    summary = "内置学术 PDF 论文示例，验证原生 PdfRenderer 渲染、夜间智能反相滤镜、文本提取与论文题录管理。",
                    format = DocFormat.PDF,
                    downloadUrl = "local://sample/pdf",
                    source = RemoteBookSource.ARXIV,
                    publishedYear = "2026",
                    arxivId = "2601.00253",
                    doi = "10.48550/arXiv.2601.00253",
                    category = "cs.CR",
                    targetSpace = LibrarySpace.PAPERS
                )
            )
        )
    }

    fun writeSampleEpub(dest: File) {
        ZipOutputStream(FileOutputStream(dest)).use { zos ->
            // mimetype MUST be first entry, stored uncompressed
            val mimeBytes = "application/epub+zip".toByteArray(Charsets.US_ASCII)
            val mimeEntry = ZipEntry("mimetype").apply {
                method = ZipEntry.STORED
                size = mimeBytes.size.toLong()
                compressedSize = mimeBytes.size.toLong()
                crc = CRC32().apply { update(mimeBytes) }.value
            }
            zos.putNextEntry(mimeEntry)
            zos.write(mimeBytes)
            zos.closeEntry()

            fun addEntry(path: String, content: String) {
                zos.putNextEntry(ZipEntry(path))
                zos.write(content.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }

            addEntry(
                "META-INF/container.xml",
                """
                <?xml version="1.0" encoding="UTF-8"?>
                <container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
                  <rootfiles>
                    <rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/>
                  </rootfiles>
                </container>
                """.trimIndent()
            )

            addEntry(
                "OEBPS/content.opf",
                """
                <?xml version="1.0" encoding="UTF-8"?>
                <package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="uid">
                  <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
                    <dc:identifier id="uid">urn:uuid:0xfd-neoread-sample-01</dc:identifier>
                    <dc:title>0xFD Field Manual: Systems &amp; Binary Exploitation</dc:title>
                    <dc:creator>0xfd // lucifer11.xyz</dc:creator>
                    <dc:language>en</dc:language>
                  </metadata>
                  <manifest>
                    <item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>
                    <item id="ch1" href="ch01.xhtml" media-type="application/xhtml+xml"/>
                    <item id="ch2" href="ch02.xhtml" media-type="application/xhtml+xml"/>
                    <item id="ch3" href="ch03.xhtml" media-type="application/xhtml+xml"/>
                  </manifest>
                  <spine>
                    <itemref idref="ch1"/>
                    <itemref idref="ch2"/>
                    <itemref idref="ch3"/>
                  </spine>
                </package>
                """.trimIndent()
            )

            addEntry(
                "OEBPS/nav.xhtml",
                """
                <?xml version="1.0" encoding="UTF-8"?>
                <html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops">
                <head><title>TOC</title></head>
                <body>
                  <nav epub:type="toc">
                    <ol>
                      <li><a href="ch01.xhtml">0x01 // Local-First Reading Architecture</a></li>
                      <li><a href="ch02.xhtml">0x02 // ELF Internals &amp; Memory Primitives</a></li>
                      <li><a href="ch03.xhtml">0x03 // Source-Grounded AI &amp; Bilingual Research</a></li>
                    </ol>
                  </nav>
                </body>
                </html>
                """.trimIndent()
            )

            addEntry(
                "OEBPS/ch01.xhtml",
                """
                <?xml version="1.0" encoding="UTF-8"?>
                <html xmlns="http://www.w3.org/1999/xhtml">
                <head><title>0x01 // Local-First Reading Architecture</title></head>
                <body>
                  <h1>0x01 // Local-First Reading Architecture</h1>
                  <p>Modern reading software increasingly treats books and research papers as disposable inputs to opaque cloud summarizers. Yet genuine comprehension of complex systems—whether a 900-page architecture manual or a dense exploitation paper—depends on fast navigation, crisp typography, and personal annotations that remain under your control.</p>
                  <p>DroidNeoRead adopts a strict local-first philosophy inspired by NeoRead and NeoVim. Every imported EPUB, PDF, and MOBI archive is parsed through random-access streams so that file size imposes no artificial upper bound on memory consumption.</p>
                  <blockquote>Reading is a private dialogue between minds. Tools should sharpen attention, preserve provenance, and never lock your library inside a proprietary cloud.</blockquote>
                  <p>Try tapping the bilingual toggle in the top bar to translate this chapter paragraph by paragraph, or press the terminal prompt icon (:) to invoke hacker commands like :goto 2, :bm, :theme oled, or :ai.</p>
                </body>
                </html>
                """.trimIndent()
            )

            addEntry(
                "OEBPS/ch02.xhtml",
                """
                <?xml version="1.0" encoding="UTF-8"?>
                <html xmlns="http://www.w3.org/1999/xhtml">
                <head><title>0x02 // ELF Internals &amp; Memory Primitives</title></head>
                <body>
                  <h1>0x02 // ELF Internals &amp; Memory Primitives</h1>
                  <p>When the Linux kernel maps an ELF binary into virtual memory, it parses the Program Header Table rather than the Section Header Table. Each PT_LOAD segment specifies virtual alignment, file offset, and page protection flags such as PF_R, PF_W, and PF_X.</p>
                  <pre><code>typedef struct {
    uint32_t p_type;   // PT_LOAD = 1, PT_DYNAMIC = 2
    uint32_t p_flags;  // PF_X=1, PF_W=2, PF_R=4
    uint64_t p_offset; // Segment file offset
    uint64_t p_vaddr;  // Segment virtual address
} Elf64_Phdr;</code></pre>
                  <p>Relocation Read-Only (RELRO) hardening mitigates Global Offset Table overwrites by resolving dynamic symbols during startup and calling mprotect to revoke write permissions before transferring control to main.</p>
                  <p>Select any paragraph above to highlight it in crimson, attach a Markdown note, translate technical terms inline, or send the exact quote straight into your logged-in ChatGPT or Gemini terminal.</p>
                </body>
                </html>
                """.trimIndent()
            )

            addEntry(
                "OEBPS/ch03.xhtml",
                """
                <?xml version="1.0" encoding="UTF-8"?>
                <html xmlns="http://www.w3.org/1999/xhtml">
                <head><title>0x03 // Source-Grounded AI &amp; Bilingual Research</title></head>
                <body>
                  <h1>0x03 // Source-Grounded AI &amp; Bilingual Research</h1>
                  <p>When querying a language model about dense academic prose, hallucinated claims waste precious research hours. Source-grounded prompting instructs the assistant to attach explicit paragraph markers such as [§0] or [§1] to every factual deduction.</p>
                  <p>In DroidNeoRead, you can switch seamlessly between two AI backends: a persistent WebView terminal logged directly into your own ChatGPT or Gemini web session, or a native streaming API client supporting OpenAI, Gemini, Anthropic, DeepSeek, and local Ollama endpoints.</p>
                  <p>Use the NetFetch tab to query arXiv papers, browse Project Gutenberg, or subscribe to any self-hosted Calibre-Web OPDS feed over encrypted streams.</p>
                </body>
                </html>
                """.trimIndent()
            )
        }
    }

    /**
     * Builds a valid binary PalmDB + MOBI6 + EXTH file (uncompressed UTF-8 HTML records)
     * that opens identically in Kindle/Calibre and our MobiBookEngine.
     */
    fun writeSampleMobi(dest: File) {
        val textContent = """
            <html><body>
            <h1>0x01 // Cyberdeck Protocol Field Notes</h1>
            <p>This sample MOBI binary was assembled cleanly using the PalmDB container format with a compliant MOBI header, UTF-8 encoding (codepage 65001), and EXTH metadata blocks for title and author.</p>
            <p>Because DroidNeoRead reads PalmDB record offset tables through RandomAccessFile, even massive MOBI archives with thousands of compressed PalmDOC LZ77 or HUFF/CDIC records load one window at a time without spiking heap usage.</p>
            <h2>0x02 // Reverse Engineering Mindset</h2>
            <p>Always verify invariants directly against raw bytes: magic signatures, header lengths, trailing multibyte flags, and boundary offsets. Never trust filename extensions when the binary header tells the ground truth.</p>
            </body></html>
        """.trimIndent().toByteArray(Charsets.UTF_8)

        val titleBytes = "Cyberdeck Protocol Field Notes (MOBI)".toByteArray(Charsets.UTF_8)
        val authorBytes = "0xfd // NeoRead Lab".toByteArray(Charsets.UTF_8)

        // Build EXTH header
        val exthOut = ByteArrayOutputStream()
        exthOut.write("EXTH".toByteArray(Charsets.US_ASCII))
        val exthRec1Len = 8 + authorBytes.size
        val exthRec2Len = 8 + titleBytes.size
        val exthTotalUnpadded = 12 + exthRec1Len + exthRec2Len
        val exthPad = (4 - (exthTotalUnpadded % 4)) % 4
        val exthTotalLen = exthTotalUnpadded + exthPad
        exthOut.write(u32BE(exthTotalLen))
        exthOut.write(u32BE(2)) // 2 EXTH records
        exthOut.write(u32BE(100)) // Author
        exthOut.write(u32BE(exthRec1Len))
        exthOut.write(authorBytes)
        exthOut.write(u32BE(503)) // Updated Title
        exthOut.write(u32BE(exthRec2Len))
        exthOut.write(titleBytes)
        repeat(exthPad) { exthOut.write(0) }
        val exthBytes = exthOut.toByteArray()

        // Split text into 4096-byte records
        val textRecords = mutableListOf<ByteArray>()
        var off = 0
        while (off < textContent.size) {
            val end = minOf(off + 4096, textContent.size)
            textRecords.add(textContent.copyOfRange(off, end))
            off = end
        }

        // Build Record 0 (16-byte PalmDOC + 232-byte MOBI + EXTH + FullName)
        val mobiHeaderLen = 232
        val fullNameOffset = 16 + mobiHeaderLen + exthBytes.size
        val rec0 = ByteArray(fullNameOffset + titleBytes.size + 4)
        val bb = ByteBuffer.wrap(rec0).order(ByteOrder.BIG_ENDIAN)
        // PalmDOC header
        bb.putShort(0, 1) // compression = 1 (None)
        bb.putInt(4, textContent.size)
        bb.putShort(8, textRecords.size.toShort())
        bb.putShort(10, 4096)
        bb.putShort(12, 0) // encryption = 0
        // MOBI header at offset 16
        System.arraycopy("MOBI".toByteArray(Charsets.US_ASCII), 0, rec0, 16, 4)
        bb.putInt(20, mobiHeaderLen)
        bb.putInt(24, 2) // MOBI book
        bb.putInt(28, 65001) // UTF-8
        bb.putInt(36, 6) // format version
        bb.putInt(84, fullNameOffset)
        bb.putInt(88, titleBytes.size)
        bb.putInt(108, -1) // no images
        bb.putInt(128, 0x40) // has EXTH
        // Copy EXTH and Full Name
        System.arraycopy(exthBytes, 0, rec0, 16 + mobiHeaderLen, exthBytes.size)
        System.arraycopy(titleBytes, 0, rec0, fullNameOffset, titleBytes.size)

        val allRecords = listOf(rec0) + textRecords
        val numRecords = allRecords.size
        val headerSize = 78 + numRecords * 8 + 2

        FileOutputStream(dest).use { fos ->
            val pdb = ByteArray(78)
            val nameAscii = "0xfd_Cyberdeck_Notes".toByteArray(Charsets.US_ASCII)
            System.arraycopy(nameAscii, 0, pdb, 0, minOf(31, nameAscii.size))
            System.arraycopy("BOOKMOBI".toByteArray(Charsets.US_ASCII), 0, pdb, 60, 8)
            pdb[76] = ((numRecords shr 8) and 0xFF).toByte()
            pdb[77] = (numRecords and 0xFF).toByte()
            fos.write(pdb)

            var curOffset = headerSize
            allRecords.forEachIndexed { idx, rec ->
                fos.write(u32BE(curOffset))
                fos.write(byteArrayOf(0, 0, 0, idx.toByte()))
                curOffset += rec.size
            }
            fos.write(byteArrayOf(0, 0))
            allRecords.forEach { fos.write(it) }
        }
    }

    /**
     * Generates a clean, valid 2-page PDF 1.4 research paper with real Helvetica text streams
     * and an exact xref table so both Android PdfRenderer AND PdfBox-Android render and extract text cleanly!
     */
    fun writeSamplePdf(dest: File) {
        val page1Stream = """
            BT
            /F1 18 Tf 50 760 Td (Zero-Copy Memory Safety in Modern Systems) Tj
            /F1 11 Tf 0 -24 Td (Authors: A. Researcher, 0xfd // arXiv:2601.00253 [cs.CR]) Tj
            /F1 13 Tf 0 -36 Td (1. Abstract) Tj
            /F1 11 Tf 0 -20 Td (Modern mobile document readers frequently suffer out-of-memory faults when) Tj
            0 -16 Td (loading high-resolution textbooks or large scanned papers into Java heap.) Tj
            0 -16 Td (This paper details a dual-layer streaming architecture pairing native OS) Tj
            0 -16 Td (page renderers with disk-backed scratch extraction for unbounded file sizes.) Tj
            /F1 13 Tf 0 -34 Td (2. Key Contributions) Tj
            /F1 11 Tf 0 -20 Td (- Streaming magic-byte format detection across PDF, EPUB, and MOBI containers.) Tj
            0 -16 Td (- Bounded 4-page LRU bitmap cache with adaptive dark-mode ColorMatrix filter.) Tj
            0 -16 Td (- Source-grounded AI assistance with clickable [P.1] and [P.2] jump citations.) Tj
            ET
        """.trimIndent()

        val page2Stream = """
            BT
            /F1 14 Tf 50 760 Td (3. Evaluation & Bilingual Research Workflow) Tj
            /F1 11 Tf 0 -24 Td (In our evaluation on real Android hardware, switching between original PDF) Tj
            0 -16 Td (rendering and bilingual translated view keeps memory usage flat regardless) Tj
            0 -16 Td (of total archive size. Cached paragraph translations persist in local SQLite) Tj
            0 -16 Td (with WAL journaling enabled.) Tj
            /F1 14 Tf 0 -34 Td (4. Conclusion) Tj
            /F1 11 Tf 0 -22 Td (By combining local-first storage, Vim-inspired command palettes, and dual) Tj
            0 -16 Td (ChatGPT/Gemini Web + API integration, researchers retain full sovereignty) Tj
            0 -16 Td (over both their personal library and reading annotations.) Tj
            ET
        """.trimIndent()

        val objects = listOf(
            "1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n",
            "2 0 obj\n<< /Type /Pages /Kids [3 0 R 4 0 R] /Count 2 >>\nendobj\n",
            "3 0 obj\n<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] /Resources << /Font << /F1 5 0 R >> >> /Contents 6 0 R >>\nendobj\n",
            "4 0 obj\n<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] /Resources << /Font << /F1 5 0 R >> >> /Contents 7 0 R >>\nendobj\n",
            "5 0 obj\n<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>\nendobj\n",
            "6 0 obj\n<< /Length ${page1Stream.toByteArray(Charsets.US_ASCII).size} >>\nstream\n$page1Stream\nendstream\nendobj\n",
            "7 0 obj\n<< /Length ${page2Stream.toByteArray(Charsets.US_ASCII).size} >>\nstream\n$page2Stream\nendstream\nendobj\n"
        )

        val baos = ByteArrayOutputStream()
        fun writeAscii(s: String) = baos.write(s.toByteArray(Charsets.US_ASCII))

        writeAscii("%PDF-1.4\n")
        val offsets = mutableListOf<Int>()
        for (obj in objects) {
            offsets.add(baos.size())
            writeAscii(obj)
        }
        val xrefPos = baos.size()
        writeAscii("xref\n0 ${objects.size + 1}\n")
        writeAscii("0000000000 65535 f \n")
        for (off in offsets) {
            writeAscii(String.format(java.util.Locale.US, "%010d 00000 n \n", off))
        }
        writeAscii("trailer\n<< /Size ${objects.size + 1} /Root 1 0 R >>\nstartxref\n$xrefPos\n%%EOF\n")
        dest.writeBytes(baos.toByteArray())
    }

    private fun u32BE(v: Int): ByteArray = byteArrayOf(
        ((v shr 24) and 0xFF).toByte(),
        ((v shr 16) and 0xFF).toByte(),
        ((v shr 8) and 0xFF).toByte(),
        (v and 0xFF).toByte()
    )
}
