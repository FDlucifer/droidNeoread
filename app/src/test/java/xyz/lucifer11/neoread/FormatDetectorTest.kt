package xyz.lucifer11.neoread

import org.junit.Assert.assertEquals
import org.junit.Test
import xyz.lucifer11.neoread.data.model.DocFormat
import xyz.lucifer11.neoread.engine.FormatDetector

class FormatDetectorTest {

    @Test
    fun detectsPdfByMagicBytesIgnoringExtension() {
        val header = "%PDF-1.7\n%\u00E2\u00E3\u00CF\u00D3".toByteArray(Charsets.ISO_8859_1)
        assertEquals(DocFormat.PDF, FormatDetector.detect(header, "paper.unknown"))
    }

    @Test
    fun detectsEpubByZipMagicAndMimetype() {
        val header = byteArrayOf(0x50, 0x4B, 0x03, 0x04) + "mimetypeapplication/epub+zip".toByteArray(Charsets.US_ASCII)
        assertEquals(DocFormat.EPUB, FormatDetector.detect(header, "book.bin"))
    }

    @Test
    fun detectsMobiByPalmDbHeaderOffset60() {
        val header = ByteArray(78)
        System.arraycopy("BOOKMOBI".toByteArray(Charsets.US_ASCII), 0, header, 60, 8)
        assertEquals(DocFormat.MOBI, FormatDetector.detect(header, "archive.dat"))
    }

    @Test
    fun detectsMarkdownAndPlainText() {
        val md = "# Heading\n\nSome text here.".toByteArray(Charsets.UTF_8)
        assertEquals(DocFormat.MARKDOWN, FormatDetector.detect(md, "notes.md"))
        assertEquals(DocFormat.TXT, FormatDetector.detect(md, "readme.txt"))
    }
}
