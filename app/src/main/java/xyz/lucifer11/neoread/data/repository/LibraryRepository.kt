package xyz.lucifer11.neoread.data.repository

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import xyz.lucifer11.neoread.data.db.NeoReadDatabase
import xyz.lucifer11.neoread.data.model.BookmarkItem
import xyz.lucifer11.neoread.data.model.DocFormat
import xyz.lucifer11.neoread.data.model.DocumentItem
import xyz.lucifer11.neoread.data.model.HighlightNote
import xyz.lucifer11.neoread.data.model.LibrarySpace
import xyz.lucifer11.neoread.data.model.OutlineCategory
import xyz.lucifer11.neoread.data.model.ReadStatus
import xyz.lucifer11.neoread.data.model.RemoteBookItem
import xyz.lucifer11.neoread.data.model.StorageMode
import xyz.lucifer11.neoread.engine.EngineFactory
import xyz.lucifer11.neoread.engine.FormatDetector
import xyz.lucifer11.neoread.engine.OutlineParser
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

data class ImportProgress(
    val fileName: String,
    val bytesCopied: Long,
    val totalBytes: Long,
    val phase: String
)

data class SyncReport(
    val totalIndexed: Int,
    val newlyAdded: Int,
    val updatedFromOutline: Int,
    val categoriesCount: Int
)

class LibraryRepository(
    private val context: Context,
    private val db: NeoReadDatabase
) {
    private val _documents = MutableStateFlow<List<DocumentItem>>(emptyList())
    val documents: StateFlow<List<DocumentItem>> = _documents.asStateFlow()

    private val _trash = MutableStateFlow<List<DocumentItem>>(emptyList())
    val trash: StateFlow<List<DocumentItem>> = _trash.asStateFlow()

    private val _outlineCategories = MutableStateFlow<List<OutlineCategory>>(emptyList())
    val outlineCategories: StateFlow<List<OutlineCategory>> = _outlineCategories.asStateFlow()

    private val _outlineSyncStatus = MutableStateFlow("")
    val outlineSyncStatus: StateFlow<String> = _outlineSyncStatus.asStateFlow()

    private val _importProgress = MutableStateFlow<ImportProgress?>(null)
    val importProgress: StateFlow<ImportProgress?> = _importProgress.asStateFlow()

    @Volatile
    private var lastOutlineMtime: Long = -1L

    private val syncMutex = Mutex()

    fun vaultDir(): File {
        val base = context.getExternalFilesDir("vault") ?: File(context.filesDir, "vault")
        if (!base.exists()) base.mkdirs()
        return base
    }

    fun outlineFile(): File {
        val readme = File(vaultDir(), "README.md")
        val alt = File(vaultDir(), "outline.md")
        return when {
            readme.exists() -> readme
            alt.exists() -> alt
            else -> readme
        }
    }

    suspend fun refresh() = withContext(Dispatchers.IO) {
        _documents.value = db.getAllDocuments(includeDeleted = false)
        _trash.value = db.getTrashDocuments()
        _outlineCategories.value = db.getOutlineCategories()
    }

    /**
     * Dynamically scans the local Vault directory (ebooks/, papers/, root) and parses README.md / outline.md.
     * Supports 220+ real books/papers (multi-GB) in ~1-2 seconds without OOM via fast head+tail hashing.
     */
    suspend fun syncVaultAndOutline(forceFull: Boolean = false): SyncReport = syncMutex.withLock {
        withContext(Dispatchers.IO) {
            val vault = vaultDir()
            val mdFile = outlineFile()
            val currentMtime = if (mdFile.exists()) mdFile.lastModified() else 0L

            if (!forceFull && lastOutlineMtime == currentMtime && _documents.value.isNotEmpty()) {
                return@withContext SyncReport(
                    totalIndexed = _documents.value.size,
                    newlyAdded = 0,
                    updatedFromOutline = 0,
                    categoriesCount = _outlineCategories.value.size
                )
            }

            // Clean any duplicate rows sharing the same file_path before indexing
            db.deduplicateByFilePath()

            _outlineSyncStatus.value = "SCANNING VAULT & PARSING OUTLINE..."
            val parsedOutline = if (mdFile.exists() && mdFile.canRead()) {
                runCatching { OutlineParser.parseMarkdown(mdFile.readText(Charsets.UTF_8)) }.getOrNull()
            } else null

            val entryByRelPath = linkedMapOf<String, xyz.lucifer11.neoread.engine.OutlineDocEntry>()
            val entryByFileName = linkedMapOf<String, xyz.lucifer11.neoread.engine.OutlineDocEntry>()
            parsedOutline?.entries?.forEach { e ->
                val norm = e.relativePath.replace('\\', '/').trimStart('/').lowercase(Locale.US)
                entryByRelPath[norm] = e
                val fname = norm.substringAfterLast('/')
                if (fname !in entryByFileName) entryByFileName[fname] = e
            }

            val supportedExts = setOf("pdf", "epub", "mobi", "azw3", "prc", "txt", "md")
            val discoveredFiles = vault.walkTopDown()
                .filter { it.isFile }
                .filter { file ->
                    val name = file.name
                    val ext = file.extension.lowercase(Locale.US)
                    !name.startsWith(".") &&
                        !name.endsWith(".part", true) &&
                        !(file.parentFile?.absolutePath == vault.absolutePath &&
                            (name.equals("README.md", true) || name.equals("outline.md", true))) &&
                        ext in supportedExts
                }
                .toList()

            val existingAll = db.getAllDocuments(includeDeleted = true)
            val existingByPath = existingAll.associateBy { it.filePath }
            val existingByRel = existingAll.filter { it.relativePath.isNotBlank() }
                .associateBy { it.relativePath.replace('\\', '/').lowercase(Locale.US) }

            val dynamicCategories = linkedMapOf<String, OutlineCategory>()
            parsedOutline?.categories?.forEach { cat ->
                dynamicCategories["${cat.librarySpace.name}::${cat.name}"] = cat
            }

            var newlyAdded = 0
            var updatedCount = 0
            val vaultPrefix = vault.absolutePath.replace('\\', '/').trimEnd('/') + "/"

            discoveredFiles.forEachIndexed { idx, file ->
                val absPath = file.absolutePath
                val relPath = absPath.replace('\\', '/').removePrefix(vaultPrefix)
                val relKey = relPath.lowercase(Locale.US)
                val fileKey = file.name.lowercase(Locale.US)

                val outlineEntry = entryByRelPath[relKey] ?: entryByFileName[fileKey]
                val existing = existingByPath[absPath] ?: existingByRel[relKey]

                val inferredSpace = outlineEntry?.librarySpace
                    ?: when {
                        relKey.startsWith("papers/") -> LibrarySpace.PAPERS
                        relKey.startsWith("ebooks/") -> LibrarySpace.BOOKS
                        existing != null -> existing.librarySpace
                        file.extension.equals("pdf", true) && !relKey.startsWith("ebooks/") -> LibrarySpace.PAPERS
                        else -> LibrarySpace.BOOKS
                    }

                val inferredCategory = outlineEntry?.categoryName?.takeIf { it.isNotBlank() }
                    ?: existing?.category?.takeIf { it.isNotBlank() }
                    ?: OutlineParser.inferCategoryFromRelativePath(relPath)

                val inferredCatDesc = outlineEntry?.categoryDescription?.takeIf { it.isNotBlank() }
                    ?: existing?.categoryDesc.orEmpty()

                val catKey = "${inferredSpace.name}::$inferredCategory"
                if (catKey !in dynamicCategories) {
                    dynamicCategories[catKey] = OutlineCategory(
                        id = "cat_${catKey.hashCode().toUInt().toString(16)}",
                        name = inferredCategory,
                        description = inferredCatDesc,
                        librarySpace = inferredSpace,
                        orderIndex = dynamicCategories.size
                    )
                }

                if (existing != null) {
                    val updated = existing.copy(
                        title = outlineEntry?.displayTitle?.takeIf { it.isNotBlank() } ?: existing.title,
                        librarySpace = inferredSpace,
                        filePath = absPath,
                        relativePath = relPath,
                        category = inferredCategory,
                        categoryDesc = inferredCatDesc,
                        outlineOrder = outlineEntry?.orderIndex ?: existing.outlineOrder,
                        fileSizeBytes = file.length()
                    )
                    if (updated != existing) {
                        db.upsertDocument(updated)
                        updatedCount++
                    }
                } else {
                    val format = FormatDetector.detectFile(file, file.name)
                    val sha = computeFastHeadTailHash(file)
                    val cleanTitle = outlineEntry?.displayTitle?.takeIf { it.isNotBlank() }
                        ?: file.nameWithoutExtension
                    val doc = DocumentItem(
                        id = UUID.randomUUID().toString(),
                        title = cleanTitle,
                        format = format,
                        librarySpace = inferredSpace,
                        filePath = absPath,
                        storageMode = StorageMode.VAULT_COPY,
                        fileSizeBytes = file.length(),
                        sha256Prefix = sha,
                        totalUnits = 1,
                        addedAt = file.lastModified().takeIf { it > 0L } ?: System.currentTimeMillis(),
                        category = inferredCategory,
                        categoryDesc = inferredCatDesc,
                        relativePath = relPath,
                        outlineOrder = outlineEntry?.orderIndex ?: (10000 + idx)
                    )
                    db.upsertDocument(doc)
                    newlyAdded++
                }
            }

            val sortedCats = dynamicCategories.values.sortedBy { it.orderIndex }
            db.replaceOutlineCategories(sortedCats)
            lastOutlineMtime = currentMtime
            refresh()

            val report = SyncReport(
                totalIndexed = _documents.value.size,
                newlyAdded = newlyAdded,
                updatedFromOutline = updatedCount,
                categoriesCount = sortedCats.size
            )
            _outlineSyncStatus.value = "SYNC OK // ${report.totalIndexed} DOCS · ${report.categoriesCount} CATS (+${report.newlyAdded} NEW, ~${report.updatedFromOutline} UPD)"
            report
        }
    }

    suspend fun importOutlineFromUri(uri: Uri): Result<SyncReport> = withContext(Dispatchers.IO) {
        runCatching {
            val content = context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                ?: throw IllegalStateException("无法读取所选大纲文件")
            val dest = File(vaultDir(), "README.md")
            dest.writeText(content, Charsets.UTF_8)
            syncVaultAndOutline(forceFull = true)
        }
    }

    suspend fun readOutlineMarkdown(): String = withContext(Dispatchers.IO) {
        val f = outlineFile()
        if (f.exists() && f.canRead()) {
            f.readText(Charsets.UTF_8)
        } else {
            OutlineParser.generateMarkdown(_documents.value, _outlineCategories.value)
        }
    }

    suspend fun saveOutlineMarkdownAndResync(rawMarkdown: String): SyncReport = withContext(Dispatchers.IO) {
        val dest = File(vaultDir(), "README.md")
        dest.writeText(rawMarkdown, Charsets.UTF_8)
        syncVaultAndOutline(forceFull = true)
    }

    suspend fun writeBackOutlineFile() = withContext(Dispatchers.IO) {
        val docs = db.getAllDocuments(includeDeleted = false)
        val cats = db.getOutlineCategories()
        val md = OutlineParser.generateMarkdown(docs, cats)
        val dest = File(vaultDir(), "README.md")
        dest.writeText(md, Charsets.UTF_8)
        lastOutlineMtime = dest.lastModified()
    }

    suspend fun addOrUpdateCategory(name: String, description: String, space: LibrarySpace) = withContext(Dispatchers.IO) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return@withContext
        val existing = db.getOutlineCategories()
        val id = "cat_${("${space.name}::$trimmed").hashCode().toUInt().toString(16)}"
        val order = existing.firstOrNull { it.id == id }?.orderIndex ?: existing.size
        db.upsertOutlineCategory(OutlineCategory(id, trimmed, description.trim(), space, order))
        refresh()
        writeBackOutlineFile()
    }

    private fun computeFastHeadTailHash(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val len = file.length()
        runCatching {
            RandomAccessFile(file, "r").use { raf ->
                val chunk = ByteArray(64 * 1024)
                val headRead = raf.read(chunk, 0, minOf(chunk.size.toLong(), len).toInt())
                if (headRead > 0) digest.update(chunk, 0, headRead)
                if (len > chunk.size) {
                    val tailPos = (len - chunk.size).coerceAtLeast(0L)
                    raf.seek(tailPos)
                    val tailRead = raf.read(chunk)
                    if (tailRead > 0) digest.update(chunk, 0, tailRead)
                }
            }
        }
        digest.update(len.toString().toByteArray())
        return digest.digest().take(12).joinToString("") { "%02x".format(it) }
    }

    /**
     * Unlimited-size streaming import from Android SAF Uri.
     * Supports:
     *  - StorageMode.VAULT_COPY: streams in 64KB chunks straight to vault disk without RAM buffering.
     *  - StorageMode.DIRECT_SAF_URI: takes persistable URI permission with zero copying (instant even for 10GB files!).
     */
    suspend fun importFromUri(
        uri: Uri,
        targetSpace: LibrarySpace,
        storageMode: StorageMode
    ): Result<DocumentItem> = withContext(Dispatchers.IO) {
        runCatching {
            val (displayName, reportedSize) = queryUriMeta(uri)
            val safeName = displayName.ifBlank { "import_${System.currentTimeMillis()}" }

            // Try to persist SAF read permission so Direct Link mode survives reboot
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }

            // Detect real format via first 1024 header bytes
            _importProgress.value = ImportProgress(safeName, 0L, reportedSize, "PROBING MAGIC BYTES")
            val format = context.contentResolver.openInputStream(uri)?.use { stream ->
                FormatDetector.detectStream(stream, safeName)
            } ?: FormatDetector.detect(ByteArray(0), safeName)

            val docId = UUID.randomUUID().toString()
            val effectiveSpace = if (format == DocFormat.PDF && targetSpace == LibrarySpace.BOOKS &&
                safeName.contains("arxiv", ignoreCase = true)
            ) LibrarySpace.PAPERS else targetSpace

            var finalFilePath = ""
            var finalSize = reportedSize.coerceAtLeast(0L)
            var shaPrefix = ""

            if (storageMode == StorageMode.DIRECT_SAF_URI && format == DocFormat.PDF) {
                // Zero-copy direct SAF descriptor mode for unlimited-size PDFs
                shaPrefix = computeQuickUriFingerprint(uri, reportedSize)
                val existing = db.findBySha256Prefix(shaPrefix)
                if (existing != null) {
                    _importProgress.value = null
                    return@runCatching existing
                }
            } else {
                // Stream-copy with 64KB buffer (zero OOM for multi-GB files) while hashing first 1MB
                val ext = format.extension
                val destFile = File(vaultDir(), "${docId}.$ext")
                val digest = MessageDigest.getInstance("SHA-256")
                var hashedBytes = 0L
                var copiedBytes = 0L
                val buf = ByteArray(64 * 1024)

                context.contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(destFile).use { output ->
                        var lastUiEmit = 0L
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            output.write(buf, 0, n)
                            copiedBytes += n
                            if (hashedBytes < 1024 * 1024) {
                                val toHash = minOf(n.toLong(), 1024 * 1024 - hashedBytes).toInt()
                                digest.update(buf, 0, toHash)
                                hashedBytes += toHash
                            }
                            val now = System.currentTimeMillis()
                            if (now - lastUiEmit > 120L) {
                                _importProgress.value = ImportProgress(safeName, copiedBytes, reportedSize, "STREAMING TO VAULT")
                                lastUiEmit = now
                            }
                        }
                        output.flush()
                    }
                } ?: throw IllegalStateException("无法读取所选文件流")

                finalFilePath = destFile.absolutePath
                finalSize = copiedBytes
                digest.update(copiedBytes.toString().toByteArray())
                shaPrefix = digest.digest().take(12).joinToString("") { "%02x".format(it) }

                val existing = db.findBySha256Prefix(shaPrefix)
                if (existing != null) {
                    destFile.delete()
                    _importProgress.value = null
                    return@runCatching existing
                }
            }

            _importProgress.value = ImportProgress(safeName, finalSize, finalSize, "INDEXING METADATA")
            val initialDoc = DocumentItem(
                id = docId,
                title = safeName.substringBeforeLast('.').ifBlank { safeName },
                format = format,
                librarySpace = effectiveSpace,
                filePath = finalFilePath,
                contentUri = uri.toString(),
                storageMode = if (finalFilePath.isEmpty()) StorageMode.DIRECT_SAF_URI else StorageMode.VAULT_COPY,
                fileSizeBytes = finalSize,
                sha256Prefix = shaPrefix,
                addedAt = System.currentTimeMillis()
            )

            val enriched = enrichDocumentFromEngine(initialDoc)
            db.upsertDocument(enriched)
            refresh()
            _importProgress.value = null
            enriched
        }.onFailure {
            _importProgress.value = null
        }
    }

    /**
     * Imports a file already downloaded/created inside the local Vault directory.
     */
    suspend fun registerVaultFile(
        file: File,
        targetSpace: LibrarySpace,
        titleOverride: String? = null,
        metadataHint: RemoteBookItem? = null
    ): DocumentItem = withContext(Dispatchers.IO) {
        val format = FormatDetector.detectFile(file, file.name)
        val shaPrefix = computeQuickFileFingerprint(file)
        val existing = db.findBySha256Prefix(shaPrefix)
        if (existing != null) {
            if (file.absolutePath != existing.filePath) file.delete()
            return@withContext existing
        }

        val docId = UUID.randomUUID().toString()
        val finalFile = if (file.parentFile?.absolutePath == vaultDir().absolutePath) {
            file
        } else {
            val dest = File(vaultDir(), "${docId}.${format.extension}")
            file.copyTo(dest, overwrite = true)
            dest
        }

        val baseDoc = DocumentItem(
            id = docId,
            title = titleOverride?.takeIf { it.isNotBlank() }
                ?: metadataHint?.title?.takeIf { it.isNotBlank() }
                ?: finalFile.nameWithoutExtension,
            author = metadataHint?.authors.orEmpty(),
            format = format,
            librarySpace = targetSpace,
            filePath = finalFile.absolutePath,
            storageMode = StorageMode.VAULT_COPY,
            fileSizeBytes = finalFile.length(),
            sha256Prefix = shaPrefix,
            addedAt = System.currentTimeMillis(),
            tags = listOfNotNull(metadataHint?.category?.takeIf { it.isNotBlank() }),
            year = metadataHint?.publishedYear.orEmpty(),
            doi = metadataHint?.doi.orEmpty(),
            arxivId = metadataHint?.arxivId.orEmpty(),
            abstractText = metadataHint?.summary.orEmpty(),
            sourceUrl = metadataHint?.downloadUrl.orEmpty()
        )
        val enriched = enrichDocumentFromEngine(baseDoc)
        db.upsertDocument(enriched)
        refresh()
        enriched
    }

    private fun enrichDocumentFromEngine(doc: DocumentItem): DocumentItem {
        return runCatching {
            EngineFactory.open(context, doc).use { engine ->
                doc.copy(
                    title = if (doc.title.startsWith("import_") || doc.title == doc.id) {
                        engine.title.ifBlank { doc.title }
                    } else {
                        engine.title.takeIf { it.isNotBlank() && doc.arxivId.isBlank() } ?: doc.title
                    },
                    author = doc.author.ifBlank { engine.author },
                    totalUnits = engine.unitCount.coerceAtLeast(1)
                )
            }
        }.getOrDefault(doc)
    }

    suspend fun seedBuiltInSamples(): List<DocumentItem> = withContext(Dispatchers.IO) {
        val created = SampleDocumentGenerator.generateSamples(vaultDir())
        val docs = mutableListOf<DocumentItem>()
        for (sample in created) {
            val item = registerVaultFile(
                file = sample.file,
                targetSpace = sample.space,
                titleOverride = sample.title,
                metadataHint = sample.metaHint
            )
            docs.add(item)
        }
        refresh()
        docs
    }

    suspend fun updateDocumentMetadata(doc: DocumentItem) = withContext(Dispatchers.IO) {
        db.upsertDocument(doc)
        refresh()
    }

    suspend fun moveLibrarySpace(docId: String, newSpace: LibrarySpace) = withContext(Dispatchers.IO) {
        val cur = db.getDocumentById(docId) ?: return@withContext
        db.upsertDocument(cur.copy(librarySpace = newSpace))
        refresh()
    }

    suspend fun saveProgress(
        docId: String,
        unitIndex: Int,
        scrollFraction: Float,
        totalUnits: Int
    ) = withContext(Dispatchers.IO) {
        val status = when {
            totalUnits > 0 && unitIndex >= totalUnits - 1 && scrollFraction > 0.85f -> ReadStatus.FINISHED
            unitIndex > 0 || scrollFraction > 0.02f -> ReadStatus.READING
            else -> ReadStatus.READING
        }
        db.updateReadingProgress(docId, unitIndex, scrollFraction, totalUnits, status)
        refresh()
    }

    suspend fun softDelete(docId: String) = withContext(Dispatchers.IO) {
        db.softDeleteDocument(docId)
        refresh()
    }

    suspend fun restoreFromTrash(docId: String) = withContext(Dispatchers.IO) {
        db.restoreDocument(docId)
        refresh()
    }

    suspend fun purgeFromTrash(docId: String) = withContext(Dispatchers.IO) {
        val doc = db.getDocumentById(docId)
        if (doc != null && doc.storageMode == StorageMode.VAULT_COPY && doc.filePath.isNotBlank()) {
            runCatching { File(doc.filePath).delete() }
        }
        db.hardDeleteDocument(docId)
        refresh()
    }

    suspend fun getDocumentById(id: String): DocumentItem? = withContext(Dispatchers.IO) {
        db.getDocumentById(id)
    }

    // Bookmarks & Highlights
    suspend fun getBookmarks(docId: String): List<BookmarkItem> = withContext(Dispatchers.IO) {
        db.getBookmarksForDocument(docId)
    }

    suspend fun addBookmark(bm: BookmarkItem) = withContext(Dispatchers.IO) {
        db.insertBookmark(bm)
    }

    suspend fun deleteBookmark(id: String) = withContext(Dispatchers.IO) {
        db.deleteBookmark(id)
    }

    suspend fun getHighlights(docId: String): List<HighlightNote> = withContext(Dispatchers.IO) {
        db.getHighlightsForDocument(docId)
    }

    suspend fun saveHighlight(note: HighlightNote) = withContext(Dispatchers.IO) {
        db.upsertHighlight(note)
    }

    suspend fun deleteHighlight(id: String) = withContext(Dispatchers.IO) {
        db.deleteHighlight(id)
    }

    /**
     * Exports all bookmarks and highlights/notes for a document into a clean Markdown document
     * (matching NeoRead's local-first Markdown export workflow).
     */
    suspend fun exportNotesToMarkdown(docId: String): String = withContext(Dispatchers.IO) {
        val doc = db.getDocumentById(docId) ?: return@withContext ""
        val bookmarks = db.getBookmarksForDocument(docId)
        val highlights = db.getHighlightsForDocument(docId)
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)

        buildString {
            appendLine("# ${doc.title}")
            appendLine()
            appendLine("- **Author**: ${doc.author.ifBlank { "Unknown" }}")
            appendLine("- **Format**: `${doc.format.label}` | **Size**: `${doc.formattedSize}` | **SHA256**: `${doc.sha256Prefix}`")
            if (doc.arxivId.isNotBlank()) appendLine("- **arXiv**: `${doc.arxivId}`")
            if (doc.doi.isNotBlank()) appendLine("- **DOI**: `${doc.doi}`")
            if (doc.venue.isNotBlank()) appendLine("- **Venue / Year**: ${doc.venue} (${doc.year})")
            appendLine("- **Exported**: ${fmt.format(Date())}")
            appendLine()

            if (bookmarks.isNotEmpty()) {
                appendLine("## Bookmarks (${bookmarks.size})")
                appendLine()
                bookmarks.forEach { bm ->
                    appendLine("- **[Unit ${bm.unitIndex + 1}] ${bm.label}** — _${fmt.format(Date(bm.createdAt))}_")
                    if (bm.excerpt.isNotBlank()) {
                        appendLine("  > ${bm.excerpt.replace("\n", " ")}")
                    }
                }
                appendLine()
            }

            if (highlights.isNotEmpty()) {
                appendLine("## Highlights & Notes (${highlights.size})")
                appendLine()
                highlights.forEach { hl ->
                    appendLine("### [${hl.color.label}] Unit ${hl.unitIndex + 1}")
                    appendLine("> ${hl.anchorText.replace("\n", "\n> ")}")
                    if (hl.noteMarkdown.isNotBlank()) {
                        appendLine()
                        appendLine(hl.noteMarkdown)
                    }
                    appendLine()
                }
            }
        }
    }

    private fun queryUriMeta(uri: Uri): Pair<String, Long> {
        var name = ""
        var size = -1L
        runCatching {
            context.contentResolver.query(uri, null, null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val nameIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = c.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0) name = c.getString(nameIdx) ?: ""
                    if (sizeIdx >= 0 && !c.isNull(sizeIdx)) size = c.getLong(sizeIdx)
                }
            }
        }
        if (name.isBlank()) {
            name = uri.lastPathSegment?.substringAfterLast('/')?.substringAfterLast(':') ?: "document"
        }
        return name to size
    }

    private fun computeQuickUriFingerprint(uri: Uri, size: Long): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(64 * 1024)
        var total = 0L
        runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                while (total < 1024 * 1024) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    digest.update(buf, 0, n)
                    total += n
                }
            }
        }
        digest.update(size.toString().toByteArray())
        return digest.digest().take(12).joinToString("") { "%02x".format(it) }
    }

    private fun computeQuickFileFingerprint(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(64 * 1024)
        var total = 0L
        runCatching {
            file.inputStream().use { input ->
                while (total < 1024 * 1024) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    digest.update(buf, 0, n)
                    total += n
                }
            }
        }
        digest.update(file.length().toString().toByteArray())
        return digest.digest().take(12).joinToString("") { "%02x".format(it) }
    }
}
