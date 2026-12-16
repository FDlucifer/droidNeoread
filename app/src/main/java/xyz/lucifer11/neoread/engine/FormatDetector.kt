package xyz.lucifer11.neoread.engine

import xyz.lucifer11.neoread.data.model.DocFormat
import java.io.File
import java.io.InputStream
import java.util.Locale

object FormatDetector {

    /**
     * Detects format from header magic bytes first (streaming-safe, reads at most 1024 bytes),
     * falling back to filename extension when ambiguous.
     */
    fun detect(headerBytes: ByteArray, fileNameHint: String = ""): DocFormat {
        val ext = fileNameHint.substringAfterLast('.', "").lowercase(Locale.US)

        // 1. PDF: "%PDF-" anywhere in first 1024 bytes (per PDF 1.7 spec)
        if (containsAscii(headerBytes, "%PDF-")) {
            return DocFormat.PDF
        }

        // 2. PalmDB / MOBI / AZW / PRC: bytes 60..67 are Type(4) + Creator(4)
        if (headerBytes.size >= 68) {
            val typeCreator = String(headerBytes, 60, 8, Charsets.US_ASCII)
            if (typeCreator == "BOOKMOBI" || typeCreator == "TEXtREAd" || typeCreator.startsWith("BOOK")) {
                return DocFormat.MOBI
            }
        }

        // 3. ZIP container (EPUB starts with PK\x03\x04)
        if (headerBytes.size >= 4 &&
            headerBytes[0] == 0x50.toByte() &&
            headerBytes[1] == 0x4B.toByte() &&
            headerBytes[2] == 0x03.toByte() &&
            headerBytes[3] == 0x04.toByte()
        ) {
            if (ext == "epub" || containsAscii(headerBytes, "application/epub+zip") || containsAscii(headerBytes, "mimetype")) {
                return DocFormat.EPUB
            }
            if (ext.isEmpty()) return DocFormat.EPUB
        }

        // 4. Extension hints
        return when (ext) {
            "pdf" -> DocFormat.PDF
            "epub" -> DocFormat.EPUB
            "mobi", "prc", "azw", "azw3" -> DocFormat.MOBI
            "md", "markdown" -> DocFormat.MARKDOWN
            "txt", "log", "c", "h", "cpp", "rs", "py", "kt", "java", "json", "xml", "rfc" -> DocFormat.TXT
            else -> if (looksLikeText(headerBytes)) DocFormat.TXT else DocFormat.UNKNOWN
        }
    }

    fun detectFile(file: File, fileNameHint: String = file.name): DocFormat {
        if (!file.exists() || !file.canRead()) return DocFormat.UNKNOWN
        val buf = ByteArray(1024)
        val read = runCatching {
            file.inputStream().use { it.read(buf) }
        }.getOrDefault(0)
        val slice = if (read > 0) buf.copyOf(read) else ByteArray(0)
        return detect(slice, fileNameHint)
    }

    fun detectStream(input: InputStream, fileNameHint: String = ""): DocFormat {
        val buf = ByteArray(1024)
        var total = 0
        while (total < buf.size) {
            val n = input.read(buf, total, buf.size - total)
            if (n <= 0) break
            total += n
        }
        return detect(buf.copyOf(total), fileNameHint)
    }

    private fun containsAscii(haystack: ByteArray, needle: String): Boolean {
        val target = needle.toByteArray(Charsets.US_ASCII)
        if (target.isEmpty() || haystack.size < target.size) return false
        outer@ for (i in 0..(haystack.size - target.size)) {
            for (j in target.indices) {
                if (haystack[i + j] != target[j]) continue@outer
            }
            return true
        }
        return false
    }

    private fun looksLikeText(bytes: ByteArray): Boolean {
        if (bytes.isEmpty()) return false
        var nonPrintable = 0
        for (b in bytes) {
            val v = b.toInt() and 0xFF
            if (v == 0) return false // NUL byte -> binary
            if (v < 0x09 || (v in 0x0E..0x1F && v != 0x1B)) {
                nonPrintable++
            }
        }
        return nonPrintable.toFloat() / bytes.size.toFloat() < 0.08f
    }
}
