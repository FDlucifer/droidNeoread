package xyz.lucifer11.neoread.engine

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import xyz.lucifer11.neoread.data.model.DocFormat
import xyz.lucifer11.neoread.data.model.TocEntry
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.Charset
import java.util.Locale

/**
 * Genuine random-access PalmDB / MOBI / PRC / AZW book engine.
 *
 * Uses RandomAccessFile over the PalmDB record offset table and decodes ONLY the active
 * record window on demand (RECORDS_PER_UNIT records per virtual chapter, ~64KB decoded),
 * allowing arbitrarily large MOBI files to open and read without ever loading the whole
 * book into RAM.
 *
 * Supports:
 *  - Compression type 1 (Uncompressed)
 *  - Compression type 2 (PalmDOC LZ77)
 *  - Compression type 17480 (HUFF/CDIC Huffman)
 *  - MOBI trailing extra-data byte stripping (multibyte/varint flags)
 *  - EXTH metadata (title, author, cover offset)
 *  - Embedded image streaming (<img recindex="NNNNN">)
 */
class MobiBookEngine private constructor(
    private val raf: RandomAccessFile,
    private val fileLength: Long,
    override val title: String,
    override val author: String,
    private val compression: Int,
    private val encryptionType: Int,
    private val textRecordCount: Int,
    private val charset: Charset,
    private val extraDataFlags: Int,
    private val firstImageIndex: Int,
    private val recordOffsets: LongArray,
    private val huffDecoder: HuffCdicDecoder?,
    private val unitRanges: List<UnitRange>,
    override val toc: List<TocEntry>
) : BookEngine {

    private data class UnitRange(
        val startRecord: Int,
        val endRecordExclusive: Int,
        val title: String
    )

    override val format: DocFormat = DocFormat.MOBI
    override val unitCount: Int get() = unitRanges.size.coerceAtLeast(1)

    override suspend fun loadChapterHtml(unitIndex: Int): ChapterContent = withContext(Dispatchers.IO) {
        if (encryptionType != 0) {
            val drmHtml = """
                <div style="border:1px solid #ff5267;padding:16px;background:#221016;">
                  <h3>[DRM ENCRYPTED MOBI DETECTED]</h3>
                  <p>Encryption Type = 0x${encryptionType.toString(16)}. 当前文件包含 Kindle DRM 加密保护，NeoRead 仅支持无 DRM 加密的 MOBI/PRC/AZW 文档。</p>
                </div>
            """.trimIndent()
            return@withContext HtmlParagraphAnnotator.annotateHtmlBody(drmHtml, 0, title)
        }

        val safeIdx = unitIndex.coerceIn(0, unitRanges.lastIndex)
        val range = unitRanges[safeIdx]
        val rawText = decodeRecordRange(range.startRecord, range.endRecordExclusive)

        // Check if content looks like HTML markup or plain PalmDOC text
        val htmlPrepared = if (rawText.contains("<p", ignoreCase = true) ||
            rawText.contains("<div", ignoreCase = true) ||
            rawText.contains("<br", ignoreCase = true) ||
            rawText.contains("<h1", ignoreCase = true) ||
            rawText.contains("<h2", ignoreCase = true)
        ) {
            rewriteMobiHtml(rawText)
        } else {
            rawText.split(Regex("\\r?\\n\\r?\\n+"))
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .joinToString("\n") { "<p>${HtmlParagraphAnnotator.escapeHtml(it).replace("\n", "<br/>")}</p>" }
        }

        HtmlParagraphAnnotator.annotateHtmlBody(
            rawHtml = htmlPrepared,
            unitIndex = safeIdx,
            chapterTitle = range.title
        )
    }

    override suspend fun loadPlainText(unitIndex: Int): String = withContext(Dispatchers.IO) {
        val ch = loadChapterHtml(unitIndex)
        ch.paragraphs.joinToString("\n\n") { it.text }
    }

    override fun openResourceStream(href: String): ResourcePayload? {
        if (firstImageIndex < 0) return null
        val match = Regex("mobi-img/(\\d+)").find(href) ?: return null
        val recIndex1Based = match.groupValues[1].toIntOrNull() ?: return null
        if (recIndex1Based <= 0) return null
        val actualRecord = firstImageIndex + (recIndex1Based - 1)
        if (actualRecord !in recordOffsets.indices) return null
        val bytes = synchronized(raf) { readRawRecord(actualRecord) }
        if (bytes.isEmpty()) return null
        val mime = detectImageMime(bytes)
        return ResourcePayload(mimeType = mime, stream = ByteArrayInputStream(bytes))
    }

    override suspend fun search(query: String, maxHits: Int): List<SearchHit> = withContext(Dispatchers.IO) {
        val q = query.trim()
        if (q.isEmpty() || encryptionType != 0) return@withContext emptyList()
        val hits = mutableListOf<SearchHit>()
        for (i in unitRanges.indices) {
            if (hits.size >= maxHits) break
            val range = unitRanges[i]
            val plain = Jsoup.parse(decodeRecordRange(range.startRecord, range.endRecordExclusive)).text()
            var start = 0
            while (hits.size < maxHits) {
                val found = plain.indexOf(q, start, ignoreCase = true)
                if (found < 0) break
                val s = (found - 45).coerceAtLeast(0)
                val e = (found + q.length + 75).coerceAtMost(plain.length)
                hits.add(SearchHit(i, range.title, plain.substring(s, e).replace('\n', ' ')))
                start = found + q.length
            }
        }
        hits
    }

    private fun decodeRecordRange(startRec: Int, endRecExclusive: Int): String {
        val baos = ByteArrayOutputStream()
        synchronized(raf) {
            for (r in startRec until endRecExclusive) {
                if (r <= 0 || r >= recordOffsets.size) continue
                val raw = readRawRecord(r)
                val trimmed = trimTrailingData(raw, extraDataFlags)
                val decoded = when (compression) {
                    1 -> trimmed
                    2 -> decompressPalmDoc(trimmed)
                    17480 -> huffDecoder?.decompress(trimmed) ?: trimmed
                    else -> trimmed
                }
                baos.write(decoded)
            }
        }
        return String(baos.toByteArray(), charset)
    }

    private fun readRawRecord(recordIndex: Int): ByteArray {
        val start = recordOffsets[recordIndex]
        val end = if (recordIndex + 1 < recordOffsets.size) recordOffsets[recordIndex + 1] else fileLength
        val size = (end - start).coerceAtLeast(0L).toInt()
        if (size <= 0 || start < 0 || start >= fileLength) return ByteArray(0)
        val buf = ByteArray(size)
        raf.seek(start)
        raf.readFully(buf)
        return buf
    }

    private fun rewriteMobiHtml(raw: String): String {
        // Replace <mbp:pagebreak/> and map MOBI recindex image references to our virtual resource URL
        val cleaned = raw
            .replace(Regex("<mbp:pagebreak\\s*/?>", RegexOption.IGNORE_CASE), "<hr class=\"nr-break\"/>")
            .replace(Regex("filepos=[\"']?\\d+[\"']?", RegexOption.IGNORE_CASE), "")
        val doc = Jsoup.parseBodyFragment(cleaned)
        doc.select("img[recindex]").forEach { img ->
            val recIdx = img.attr("recindex").trim().trimStart('0').ifEmpty { "0" }
            img.attr("src", "https://neoread.local/res/mobi-img/$recIdx")
        }
        doc.select("img[mediarecindex]").forEach { img ->
            val recIdx = img.attr("mediarecindex").trim().trimStart('0').ifEmpty { "0" }
            img.attr("src", "https://neoread.local/res/mobi-img/$recIdx")
        }
        return doc.body().html()
    }

    override fun close() {
        runCatching { raf.close() }
    }

    companion object {
        private const val RECORDS_PER_UNIT = 16

        fun open(file: File): MobiBookEngine {
            val raf = RandomAccessFile(file, "r")
            try {
                val fileLen = raf.length()
                if (fileLen < 78) {
                    throw IllegalArgumentException("File too small to be a valid PalmDB/MOBI file ($fileLen bytes)")
                }

                // 1. PalmDB header (78 bytes)
                val pdbHeader = ByteArray(78)
                raf.seek(0)
                raf.readFully(pdbHeader)
                val pdbName = String(pdbHeader, 0, 32, Charsets.US_ASCII).trim('\u0000', ' ')
                val numRecords = readU16BE(pdbHeader, 76)
                if (numRecords <= 0 || 78L + numRecords * 8L > fileLen) {
                    throw IllegalArgumentException("Invalid PalmDB record count: $numRecords")
                }

                // 2. Record offset table
                val offsets = LongArray(numRecords)
                val tableBuf = ByteArray(numRecords * 8)
                raf.readFully(tableBuf)
                for (i in 0 until numRecords) {
                    offsets[i] = readU32BE(tableBuf, i * 8)
                }

                // 3. Record 0: PalmDOC + MOBI + EXTH headers
                val rec0End = if (numRecords > 1) offsets[1] else fileLen
                val rec0Len = (rec0End - offsets[0]).coerceIn(0L, 4 * 1024 * 1024L).toInt()
                val rec0 = ByteArray(rec0Len)
                raf.seek(offsets[0])
                raf.readFully(rec0)

                if (rec0.size < 16) {
                    throw IllegalArgumentException("Record 0 too small (${rec0.size} bytes)")
                }
                val compression = readU16BE(rec0, 0)
                val textRecordCount = readU16BE(rec0, 8).coerceAtMost(numRecords - 1)
                val encryptionType = readU16BE(rec0, 12)

                var parsedTitle = pdbName.ifBlank { file.nameWithoutExtension }
                var parsedAuthor = ""
                var charset: Charset = Charset.forName("windows-1252")
                var extraDataFlags = 0
                var firstImageIndex = -1
                var huffOffset = 0
                var huffCount = 0

                // Check for MOBI header starting at offset 16
                if (rec0.size >= 132 && String(rec0, 16, 4, Charsets.US_ASCII) == "MOBI") {
                    val mobiHeaderLen = readU32BE(rec0, 20).toInt()
                    val encodingCode = readU32BE(rec0, 28).toInt()
                    if (encodingCode == 65001) {
                        charset = Charsets.UTF_8
                    }
                    val fullNameOffset = readU32BE(rec0, 84).toInt()
                    val fullNameLength = readU32BE(rec0, 88).toInt()
                    if (fullNameOffset > 0 && fullNameLength > 0 && fullNameOffset + fullNameLength <= rec0.size) {
                        val fn = String(rec0, fullNameOffset, fullNameLength, charset).trim('\u0000', ' ')
                        if (fn.isNotBlank()) parsedTitle = fn
                    }
                    if (rec0.size >= 112) {
                        val imgIdx = readU32BE(rec0, 108).toInt()
                        if (imgIdx in 1 until numRecords) {
                            firstImageIndex = imgIdx
                        }
                    }
                    if (rec0.size >= 120) {
                        huffOffset = readU32BE(rec0, 112).toInt()
                        huffCount = readU32BE(rec0, 116).toInt()
                    }
                    val exthFlags = if (rec0.size >= 132) readU32BE(rec0, 128).toInt() else 0
                    if (mobiHeaderLen >= 228 && rec0.size >= 244) {
                        extraDataFlags = readU16BE(rec0, 242)
                    }

                    // Parse EXTH header if flag bit 0x40 is set
                    val exthStart = 16 + mobiHeaderLen
                    if ((exthFlags and 0x40) != 0 && exthStart + 12 <= rec0.size &&
                        String(rec0, exthStart, 4, Charsets.US_ASCII) == "EXTH"
                    ) {
                        val exthCount = readU32BE(rec0, exthStart + 8).toInt()
                        var cursor = exthStart + 12
                        val authors = mutableListOf<String>()
                        for (i in 0 until exthCount) {
                            if (cursor + 8 > rec0.size) break
                            val type = readU32BE(rec0, cursor).toInt()
                            val len = readU32BE(rec0, cursor + 4).toInt()
                            if (len < 8 || cursor + len > rec0.size) break
                            val valueLen = len - 8
                            when (type) {
                                100 -> {
                                    val a = String(rec0, cursor + 8, valueLen, charset).trim('\u0000', ' ')
                                    if (a.isNotBlank()) authors.add(a)
                                }
                                503 -> {
                                    val t = String(rec0, cursor + 8, valueLen, charset).trim('\u0000', ' ')
                                    if (t.isNotBlank()) parsedTitle = t
                                }
                            }
                            cursor += len
                        }
                        if (authors.isNotEmpty()) parsedAuthor = authors.joinToString(", ")
                    }
                }

                // Initialize HUFF/CDIC decoder if compression == 17480
                val huffDecoder = if (compression == 17480 && huffOffset > 0 && huffCount >= 2 && huffOffset + huffCount <= numRecords) {
                    runCatching {
                        val huffRecs = (0 until huffCount).map { idx ->
                            val rIdx = huffOffset + idx
                            val s = offsets[rIdx]
                            val e = if (rIdx + 1 < offsets.size) offsets[rIdx + 1] else fileLen
                            val b = ByteArray((e - s).coerceAtLeast(0).toInt())
                            raf.seek(s)
                            raf.readFully(b)
                            b
                        }
                        HuffCdicDecoder.build(huffRecs)
                    }.getOrNull()
                } else null

                // Build streaming virtual chapter windows over text records 1..textRecordCount
                val unitRanges = mutableListOf<UnitRange>()
                val tocEntries = mutableListOf<TocEntry>()
                if (encryptionType != 0 || textRecordCount <= 0) {
                    unitRanges.add(UnitRange(1, 1, parsedTitle))
                    tocEntries.add(TocEntry("mobi_0", parsedTitle, 0, depth = 0))
                } else {
                    var start = 1
                    var sectionNum = 1
                    val lastExclusive = textRecordCount + 1
                    while (start < lastExclusive) {
                        val end = (start + RECORDS_PER_UNIT).coerceAtMost(lastExclusive)
                        val label = "SEC.%02d (Rec $start-${end - 1})".format(sectionNum)
                        unitRanges.add(UnitRange(start, end, label))
                        tocEntries.add(TocEntry("mobi_${sectionNum - 1}", label, sectionNum - 1, depth = 0))
                        start = end
                        sectionNum++
                    }
                }

                val engine = MobiBookEngine(
                    raf = raf,
                    fileLength = fileLen,
                    title = parsedTitle,
                    author = parsedAuthor,
                    compression = compression,
                    encryptionType = encryptionType,
                    textRecordCount = textRecordCount,
                    charset = charset,
                    extraDataFlags = extraDataFlags,
                    firstImageIndex = firstImageIndex,
                    recordOffsets = offsets,
                    huffDecoder = huffDecoder,
                    unitRanges = unitRanges,
                    toc = tocEntries
                )

                // Best-effort lightweight scan of first record of each window to replace generic SEC.XX labels with real HTML headings
                if (encryptionType == 0 && unitRanges.size <= 250) {
                    val improvedRanges = mutableListOf<UnitRange>()
                    val improvedToc = mutableListOf<TocEntry>()
                    unitRanges.forEachIndexed { idx, range ->
                        val headSample = runCatching {
                            engine.decodeRecordRange(range.startRecord, (range.startRecord + 1).coerceAtMost(range.endRecordExclusive))
                        }.getOrDefault("")
                        val heading = Regex("<h[1-3][^>]*>(.*?)</h[1-3]>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
                            .find(headSample)?.groupValues?.get(1)
                            ?.let { Jsoup.parse(it).text().trim() }
                            ?.take(64)
                            ?.takeIf { it.isNotBlank() }
                        val finalLabel = heading ?: range.title
                        improvedRanges.add(range.copy(title = finalLabel))
                        improvedToc.add(TocEntry("mobi_$idx", finalLabel, idx, depth = 0))
                    }
                    return MobiBookEngine(
                        raf = raf,
                        fileLength = fileLen,
                        title = parsedTitle,
                        author = parsedAuthor,
                        compression = compression,
                        encryptionType = encryptionType,
                        textRecordCount = textRecordCount,
                        charset = charset,
                        extraDataFlags = extraDataFlags,
                        firstImageIndex = firstImageIndex,
                        recordOffsets = offsets,
                        huffDecoder = huffDecoder,
                        unitRanges = improvedRanges,
                        toc = improvedToc
                    )
                }

                return engine
            } catch (t: Throwable) {
                runCatching { raf.close() }
                throw t
            }
        }

        /**
         * Standard PalmDOC LZ77 decompression algorithm (compression == 2).
         */
        fun decompressPalmDoc(input: ByteArray): ByteArray {
            val out = ByteArrayOutputStream(input.size * 2)
            var i = 0
            while (i < input.size) {
                val c = input[i++].toInt() and 0xFF
                when {
                    c == 0 -> out.write(0)
                    c in 1..8 -> {
                        val count = c.coerceAtMost(input.size - i)
                        out.write(input, i, count)
                        i += count
                    }
                    c in 0x09..0x7F -> out.write(c)
                    c in 0x80..0xBF -> {
                        if (i >= input.size) break
                        val next = input[i++].toInt() and 0xFF
                        val pair = ((c shl 8) or next) and 0x3FFF
                        val distance = pair shr 3
                        val length = (pair and 0x07) + 3
                        val curBytes = out.toByteArray()
                        if (distance in 1..curBytes.size) {
                            var srcPos = curBytes.size - distance
                            val temp = ByteArray(length)
                            for (k in 0 until length) {
                                val b = if (srcPos < curBytes.size) curBytes[srcPos] else temp[srcPos - curBytes.size]
                                temp[k] = b
                                srcPos++
                            }
                            out.write(temp)
                        }
                    }
                    else -> {
                        // 0xC0..0xFF: space followed by (c XOR 0x80)
                        out.write(0x20)
                        out.write(c xor 0x80)
                    }
                }
            }
            return out.toByteArray()
        }

        /**
         * Strips MOBI trailing extra data entries (bits 1..15) and multibyte overlap (bit 0)
         * from the end of a text record prior to decompression.
         */
        fun trimTrailingData(data: ByteArray, flags: Int): ByteArray {
            if (flags == 0 || data.isEmpty()) return data
            var end = data.size
            // Process higher bits 1..15 first (backward varint length)
            var f = flags shr 1
            while (f != 0 && end > 0) {
                if ((f and 1) != 0) {
                    val size = readBackwardVarint(data, end)
                    if (size in 1..end) {
                        end -= size
                    }
                }
                f = f shr 1
            }
            // Bit 0: multibyte character overlap indicator
            if ((flags and 1) != 0 && end > 0) {
                val overlap = (data[end - 1].toInt() and 0x03) + 1
                if (overlap in 1..end) {
                    end -= overlap
                }
            }
            return if (end == data.size) data else data.copyOf(end)
        }

        private fun readBackwardVarint(data: ByteArray, endExclusive: Int): Int {
            var value = 0
            var shift = 0
            var pos = endExclusive - 1
            var count = 0
            while (pos >= 0 && count < 4) {
                val b = data[pos].toInt() and 0xFF
                value = value or ((b and 0x7F) shl shift)
                shift += 7
                pos--
                count++
                if ((b and 0x80) != 0) break
            }
            return value
        }

        private fun readU16BE(buf: ByteArray, offset: Int): Int =
            ((buf[offset].toInt() and 0xFF) shl 8) or (buf[offset + 1].toInt() and 0xFF)

        private fun readU32BE(buf: ByteArray, offset: Int): Long =
            (((buf[offset].toLong() and 0xFF) shl 24) or
                ((buf[offset + 1].toLong() and 0xFF) shl 16) or
                ((buf[offset + 2].toLong() and 0xFF) shl 8) or
                (buf[offset + 3].toLong() and 0xFF))

        private fun detectImageMime(bytes: ByteArray): String = when {
            bytes.size >= 4 && bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() -> "image/png"
            bytes.size >= 3 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() -> "image/jpeg"
            bytes.size >= 4 && String(bytes, 0, 4, Charsets.US_ASCII) == "GIF8" -> "image/gif"
            bytes.size >= 12 && String(bytes, 8, 4, Charsets.US_ASCII) == "WEBP" -> "image/webp"
            else -> "image/jpeg"
        }
    }
}

/**
 * Standard MOBI HUFF/CDIC Huffman decompressor (compression == 17480).
 */
internal class HuffCdicDecoder private constructor(
    private val dict1: IntArray,
    private val minCode: LongArray,
    private val maxCode: LongArray,
    private val dictionary: List<Pair<ByteArray, Boolean>>
) {
    fun decompress(data: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(data.size * 2)
        unpack(data, out, 0)
        return out.toByteArray()
    }

    private fun unpack(src: ByteArray, out: ByteArrayOutputStream, depth: Int) {
        if (depth > 32) return
        var bitsLeft = src.size * 8
        var pos = 0
        var x = readU64BE(src, 0)
        var n = 32

        while (true) {
            if (n <= 0) {
                pos += 4
                x = readU64BE(src, pos)
                n += 32
            }
            val code = ((x ushr n) and 0xFFFFFFFFL)
            val d1 = dict1[(code ushr 24).toInt() and 0xFF]
            var codelen = d1 and 0x1F
            val term = (d1 and 0x80) != 0
            var maxcode = (d1 ushr 8).toLong() and 0xFFFFFFL

            if (!term) {
                while (codelen < 32 && code < minCode[codelen]) {
                    codelen++
                }
                if (codelen >= 33) break
                maxcode = maxCode[codelen]
            } else {
                maxcode = ((maxcode + 1L) shl (32 - codelen)) - 1L
            }

            if (codelen <= 0) break
            n -= codelen
            bitsLeft -= codelen
            if (bitsLeft < 0) break

            val r = ((maxcode - code) ushr (32 - codelen)).toInt()
            if (r !in dictionary.indices) break
            val (slice, isTerminal) = dictionary[r]
            if (isTerminal) {
                out.write(slice)
            } else {
                unpack(slice, out, depth + 1)
            }
        }
    }

    companion object {
        fun build(records: List<ByteArray>): HuffCdicDecoder {
            val huff = records[0]
            require(huff.size >= 24 && String(huff, 0, 4, Charsets.US_ASCII) == "HUFF") { "Invalid HUFF record" }
            val bb = ByteBuffer.wrap(huff).order(ByteOrder.BIG_ENDIAN)
            val off1 = bb.getInt(16)
            val off2 = bb.getInt(20)

            val dict1 = IntArray(256) { i -> bb.getInt(off1 + i * 4) }
            val minCode = LongArray(33)
            val maxCode = LongArray(33)
            for (i in 1..32) {
                val base = off2 + (i - 1) * 8
                val c1 = bb.getInt(base).toLong() and 0xFFFFFFFFL
                val c2 = bb.getInt(base + 4).toLong() and 0xFFFFFFFFL
                minCode[i] = c1 shl (32 - i)
                maxCode[i] = ((c2 + 1L) shl (32 - i)) - 1L
            }

            val dictionary = mutableListOf<Pair<ByteArray, Boolean>>()
            for (rIdx in 1 until records.size) {
                val cdic = records[rIdx]
                if (cdic.size < 16 || String(cdic, 0, 4, Charsets.US_ASCII) != "CDIC") continue
                val cbb = ByteBuffer.wrap(cdic).order(ByteOrder.BIG_ENDIAN)
                val phrases = cbb.getInt(8)
                val bits = cbb.getInt(12)
                val n = minOf(1 shl bits, phrases - dictionary.size)
                for (i in 0 until n) {
                    val off = cbb.getShort(16 + i * 2).toInt() and 0xFFFF
                    val start = 16 + off
                    if (start + 2 > cdic.size) break
                    val blen = cbb.getShort(start).toInt() and 0xFFFF
                    val sliceLen = blen and 0x7FFF
                    val flag = (blen and 0x8000) != 0
                    val end = (start + 2 + sliceLen).coerceAtMost(cdic.size)
                    dictionary.add(cdic.copyOfRange(start + 2, end) to flag)
                }
            }
            return HuffCdicDecoder(dict1, minCode, maxCode, dictionary)
        }

        private fun readU64BE(buf: ByteArray, offset: Int): Long {
            var res = 0L
            for (i in 0 until 8) {
                val b = if (offset + i < buf.size) (buf[offset + i].toLong() and 0xFFL) else 0L
                res = (res shl 8) or b
            }
            return res
        }
    }
}
