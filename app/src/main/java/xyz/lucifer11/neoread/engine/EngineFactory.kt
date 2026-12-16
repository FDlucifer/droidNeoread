package xyz.lucifer11.neoread.engine

import android.content.Context
import android.net.Uri
import xyz.lucifer11.neoread.data.model.DocFormat
import xyz.lucifer11.neoread.data.model.DocumentItem
import xyz.lucifer11.neoread.data.model.StorageMode
import java.io.File

object EngineFactory {

    /**
     * Opens the appropriate streaming BookEngine for either a local Vault File
     * or a Zero-Copy SAF Content URI (unlimited file size).
     */
    fun open(context: Context, doc: DocumentItem): BookEngine {
        val file = doc.filePath.takeIf { it.isNotBlank() }?.let(::File)

        // Direct SAF zero-copy PDF opening via ParcelFileDescriptor (zero copying even for multi-GB PDFs)
        if (doc.storageMode == StorageMode.DIRECT_SAF_URI && doc.contentUri.isNotBlank()) {
            val uri = Uri.parse(doc.contentUri)
            if (doc.format == DocFormat.PDF) {
                val pfd = context.contentResolver.openFileDescriptor(uri, "r")
                    ?: throw IllegalStateException("无法打开 SAF 文件描述符，请重新授权导入: ${doc.title}")
                return PdfBookEngine.openDescriptor(pfd, backingFile = null, fallbackTitle = doc.title)
            }
            // For ZIP/MOBI/TXT direct SAF URIs that require RandomAccessFile seek, stream to a cached temp file on disk
            val cacheDir = File(context.cacheDir, "saf_stream_cache").apply { mkdirs() }
            val cached = File(cacheDir, "${doc.id}.${doc.format.extension}")
            if (!cached.exists() || cached.length() == 0L) {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    cached.outputStream().use { out ->
                        input.copyTo(out, bufferSize = 64 * 1024)
                    }
                } ?: throw IllegalStateException("无法读取 SAF 内容流: ${doc.title}")
            }
            return openLocalFile(cached, doc.format, doc.title)
        }

        if (file == null || !file.exists()) {
            throw IllegalStateException("文件不存在或已被移出库目录: ${doc.filePath}")
        }
        return openLocalFile(file, doc.format, doc.title)
    }

    fun openLocalFile(file: File, formatHint: DocFormat, fallbackTitle: String = file.nameWithoutExtension): BookEngine {
        val detected = if (formatHint == DocFormat.UNKNOWN) FormatDetector.detectFile(file) else formatHint
        return when (detected) {
            DocFormat.EPUB -> EpubBookEngine.open(file)
            DocFormat.MOBI -> MobiBookEngine.open(file)
            DocFormat.PDF -> PdfBookEngine.openFile(file, fallbackTitle)
            DocFormat.MARKDOWN -> TextBookEngine.open(file, DocFormat.MARKDOWN)
            DocFormat.TXT, DocFormat.UNKNOWN -> TextBookEngine.open(file, DocFormat.TXT)
        }
    }
}
