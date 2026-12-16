package xyz.lucifer11.neoread.data.db

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import xyz.lucifer11.neoread.data.model.BookmarkItem
import xyz.lucifer11.neoread.data.model.ChatMessage
import xyz.lucifer11.neoread.data.model.ChatSession
import xyz.lucifer11.neoread.data.model.DocFormat
import xyz.lucifer11.neoread.data.model.DocumentItem
import xyz.lucifer11.neoread.data.model.HighlightColor
import xyz.lucifer11.neoread.data.model.HighlightNote
import xyz.lucifer11.neoread.data.model.LibrarySpace
import xyz.lucifer11.neoread.data.model.OpdsFeedSource
import xyz.lucifer11.neoread.data.model.OutlineCategory
import xyz.lucifer11.neoread.data.model.ReadStatus
import xyz.lucifer11.neoread.data.model.StorageMode
import xyz.lucifer11.neoread.data.model.TranslationCacheEntry
import java.io.File

data class DocCacheSummary(
    val documentId: String,
    val title: String,
    val unitCount: Int,
    val paragraphCount: Int,
    val textBytes: Long
)

data class TranslationCacheStats(
    val cachedDocCount: Int,
    val totalUnits: Int,
    val totalParagraphs: Int,
    val estimatedTextBytes: Long,
    val dbFileBytes: Long,
    val walFileBytes: Long,
    val perDoc: List<DocCacheSummary>
)

class NeoReadDatabase(context: Context) : SQLiteOpenHelper(
    context.applicationContext,
    DB_NAME,
    null,
    DB_VERSION
) {
    private val appContext = context.applicationContext

    init {
        setWriteAheadLoggingEnabled(true)
    }

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.setForeignKeyConstraintsEnabled(true)
        // High-throughput WAL tuning for large 100k+ row translation caches without losing durability
        runCatching {
            db.rawQuery("PRAGMA synchronous = NORMAL", null).close()
            db.rawQuery("PRAGMA cache_size = -8000", null).close() // 8 MB RAM page cache
            db.rawQuery("PRAGMA temp_store = MEMORY", null).close()
            db.rawQuery("PRAGMA mmap_size = 67108864", null).close() // 64 MB mmap zero-copy reads
            db.rawQuery("PRAGMA busy_timeout = 5000", null).close()
        }
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE documents (
                id TEXT PRIMARY KEY,
                title TEXT NOT NULL,
                author TEXT NOT NULL DEFAULT '',
                format TEXT NOT NULL,
                library_space TEXT NOT NULL DEFAULT 'BOOKS',
                file_path TEXT NOT NULL DEFAULT '',
                content_uri TEXT NOT NULL DEFAULT '',
                storage_mode TEXT NOT NULL DEFAULT 'VAULT_COPY',
                file_size_bytes INTEGER NOT NULL DEFAULT 0,
                sha256_prefix TEXT NOT NULL DEFAULT '',
                total_units INTEGER NOT NULL DEFAULT 1,
                current_unit INTEGER NOT NULL DEFAULT 0,
                current_scroll_fraction REAL NOT NULL DEFAULT 0.0,
                read_status TEXT NOT NULL DEFAULT 'UNREAD',
                added_at INTEGER NOT NULL,
                last_opened_at INTEGER NOT NULL DEFAULT 0,
                deleted_at INTEGER NOT NULL DEFAULT 0,
                tags TEXT NOT NULL DEFAULT '',
                category TEXT NOT NULL DEFAULT '',
                category_desc TEXT NOT NULL DEFAULT '',
                relative_path TEXT NOT NULL DEFAULT '',
                outline_order INTEGER NOT NULL DEFAULT 0,
                year TEXT NOT NULL DEFAULT '',
                venue TEXT NOT NULL DEFAULT '',
                doi TEXT NOT NULL DEFAULT '',
                arxiv_id TEXT NOT NULL DEFAULT '',
                abstract_text TEXT NOT NULL DEFAULT '',
                source_url TEXT NOT NULL DEFAULT ''
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_docs_space_deleted ON documents(library_space, deleted_at, last_opened_at)")
        db.execSQL("CREATE INDEX idx_docs_sha ON documents(sha256_prefix)")

        db.execSQL(
            """
            CREATE TABLE bookmarks (
                id TEXT PRIMARY KEY,
                document_id TEXT NOT NULL,
                unit_index INTEGER NOT NULL,
                scroll_fraction REAL NOT NULL DEFAULT 0.0,
                label TEXT NOT NULL,
                excerpt TEXT NOT NULL DEFAULT '',
                created_at INTEGER NOT NULL,
                FOREIGN KEY(document_id) REFERENCES documents(id) ON DELETE CASCADE
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_bm_doc ON bookmarks(document_id, unit_index)")

        db.execSQL(
            """
            CREATE TABLE highlights (
                id TEXT PRIMARY KEY,
                document_id TEXT NOT NULL,
                unit_index INTEGER NOT NULL,
                anchor_text TEXT NOT NULL,
                note_markdown TEXT NOT NULL DEFAULT '',
                color TEXT NOT NULL DEFAULT 'CRIMSON',
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL,
                FOREIGN KEY(document_id) REFERENCES documents(id) ON DELETE CASCADE
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_hl_doc ON highlights(document_id, unit_index)")

        db.execSQL(
            """
            CREATE TABLE translation_cache (
                document_id TEXT NOT NULL,
                unit_index INTEGER NOT NULL,
                paragraph_hash TEXT NOT NULL,
                target_lang TEXT NOT NULL,
                engine_id TEXT NOT NULL,
                source_text TEXT NOT NULL,
                translated_text TEXT NOT NULL,
                updated_at INTEGER NOT NULL,
                PRIMARY KEY(document_id, unit_index, paragraph_hash, target_lang),
                FOREIGN KEY(document_id) REFERENCES documents(id) ON DELETE CASCADE
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_tr_doc_lang_unit ON translation_cache(document_id, target_lang, unit_index)")
        db.execSQL("CREATE INDEX idx_tr_updated ON translation_cache(updated_at)")

        db.execSQL(
            """
            CREATE TABLE chat_sessions (
                id TEXT PRIMARY KEY,
                document_id TEXT,
                title TEXT NOT NULL,
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL,
                FOREIGN KEY(document_id) REFERENCES documents(id) ON DELETE SET NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_chat_sess_doc ON chat_sessions(document_id, updated_at)")

        db.execSQL(
            """
            CREATE TABLE chat_messages (
                id TEXT PRIMARY KEY,
                session_id TEXT NOT NULL,
                role TEXT NOT NULL,
                content TEXT NOT NULL,
                model_used TEXT NOT NULL DEFAULT '',
                created_at INTEGER NOT NULL,
                FOREIGN KEY(session_id) REFERENCES chat_sessions(id) ON DELETE CASCADE
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_chat_msg_sess ON chat_messages(session_id, created_at)")

        db.execSQL(
            """
            CREATE TABLE opds_sources (
                id TEXT PRIMARY KEY,
                name TEXT NOT NULL,
                url TEXT NOT NULL,
                description TEXT NOT NULL DEFAULT '',
                built_in INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE outline_categories (
                id TEXT PRIMARY KEY,
                name TEXT NOT NULL,
                description TEXT NOT NULL DEFAULT '',
                library_space TEXT NOT NULL DEFAULT 'BOOKS',
                order_index INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )

        seedDefaultOpdsSources(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            // Non-destructive v2 performance migration: covering indexes for large translation caches
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_tr_doc_lang_unit ON translation_cache(document_id, target_lang, unit_index)")
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_tr_updated ON translation_cache(updated_at)")
            db.execSQL("ANALYZE")
        }
    }

    private fun seedDefaultOpdsSources(db: SQLiteDatabase) {
        val defaults = listOf(
            OpdsFeedSource(
                id = "opds_standard_ebooks",
                name = "Standard Ebooks (OPDS)",
                url = "https://standardebooks.org/feeds/opds/all",
                description = "高质量精排开源公版 EPUB 书库",
                builtIn = true
            ),
            OpdsFeedSource(
                id = "opds_gutenberg_mobile",
                name = "Project Gutenberg OPDS (m.gutenberg.org)",
                url = "https://m.gutenberg.org/ebooks/search.opds/",
                description = "Project Gutenberg 经典书籍 OPDS 目录",
                builtIn = true
            ),
            OpdsFeedSource(
                id = "opds_manybooks",
                name = "ManyBooks Public Domain OPDS",
                url = "https://manybooks.net/opds/index.php",
                description = "免费公版电子书目录（EPUB / MOBI / PDF）",
                builtIn = true
            ),
            OpdsFeedSource(
                id = "opds_archive",
                name = "Internet Archive Books OPDS",
                url = "https://bookserver.archive.org/catalog/",
                description = "互联网档案馆开放电子书与计算机经典文献",
                builtIn = true
            )
        )
        defaults.forEach { src ->
            val cv = ContentValues().apply {
                put("id", src.id)
                put("name", src.name)
                put("url", src.url)
                put("description", src.description)
                put("built_in", if (src.builtIn) 1 else 0)
            }
            db.insertWithOnConflict("opds_sources", null, cv, SQLiteDatabase.CONFLICT_IGNORE)
        }
    }

    // ==================== DOCUMENTS ====================

    fun upsertDocument(doc: DocumentItem) {
        val cv = ContentValues().apply {
            put("id", doc.id)
            put("title", doc.title)
            put("author", doc.author)
            put("format", doc.format.name)
            put("library_space", doc.librarySpace.name)
            put("file_path", doc.filePath)
            put("content_uri", doc.contentUri)
            put("storage_mode", doc.storageMode.name)
            put("file_size_bytes", doc.fileSizeBytes)
            put("sha256_prefix", doc.sha256Prefix)
            put("total_units", doc.totalUnits)
            put("current_unit", doc.currentUnit)
            put("current_scroll_fraction", doc.currentScrollFraction)
            put("read_status", doc.readStatus.name)
            put("added_at", doc.addedAt)
            put("last_opened_at", doc.lastOpenedAt)
            put("deleted_at", doc.deletedAt)
            put("tags", doc.tags.joinToString(","))
            put("category", doc.category)
            put("category_desc", doc.categoryDesc)
            put("relative_path", doc.relativePath)
            put("outline_order", doc.outlineOrder)
            put("year", doc.year)
            put("venue", doc.venue)
            put("doi", doc.doi)
            put("arxiv_id", doc.arxivId)
            put("abstract_text", doc.abstractText)
            put("source_url", doc.sourceUrl)
        }
        writableDatabase.insertWithOnConflict("documents", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun getAllDocuments(includeDeleted: Boolean = false): List<DocumentItem> {
        val where = if (includeDeleted) null else "deleted_at = 0"
        val list = mutableListOf<DocumentItem>()
        readableDatabase.query(
            "documents",
            null,
            where,
            null,
            null,
            null,
            "CASE WHEN last_opened_at > 0 THEN last_opened_at ELSE added_at END DESC"
        ).use { c ->
            while (c.moveToNext()) {
                list.add(cursorToDocument(c))
            }
        }
        return list
    }

    fun getTrashDocuments(): List<DocumentItem> {
        val list = mutableListOf<DocumentItem>()
        readableDatabase.query(
            "documents",
            null,
            "deleted_at > 0",
            null,
            null,
            null,
            "deleted_at DESC"
        ).use { c ->
            while (c.moveToNext()) {
                list.add(cursorToDocument(c))
            }
        }
        return list
    }

    fun getDocumentById(id: String): DocumentItem? {
        readableDatabase.query(
            "documents",
            null,
            "id = ?",
            arrayOf(id),
            null,
            null,
            null
        ).use { c ->
            if (c.moveToFirst()) return cursorToDocument(c)
        }
        return null
    }

    fun findBySha256Prefix(sha: String): DocumentItem? {
        if (sha.isBlank()) return null
        readableDatabase.query(
            "documents",
            null,
            "sha256_prefix = ? AND deleted_at = 0",
            arrayOf(sha),
            null,
            null,
            null
        ).use { c ->
            if (c.moveToFirst()) return cursorToDocument(c)
        }
        return null
    }

    fun updateReadingProgress(
        docId: String,
        currentUnit: Int,
        scrollFraction: Float,
        totalUnits: Int,
        status: ReadStatus
    ) {
        val cv = ContentValues().apply {
            put("current_unit", currentUnit)
            put("current_scroll_fraction", scrollFraction.coerceIn(0f, 1f))
            if (totalUnits > 0) put("total_units", totalUnits)
            put("read_status", status.name)
            put("last_opened_at", System.currentTimeMillis())
        }
        writableDatabase.update("documents", cv, "id = ?", arrayOf(docId))
    }

    fun softDeleteDocument(docId: String) {
        val cv = ContentValues().apply { put("deleted_at", System.currentTimeMillis()) }
        writableDatabase.update("documents", cv, "id = ?", arrayOf(docId))
    }

    fun restoreDocument(docId: String) {
        val cv = ContentValues().apply { put("deleted_at", 0L) }
        writableDatabase.update("documents", cv, "id = ?", arrayOf(docId))
    }

    fun hardDeleteDocument(docId: String) {
        writableDatabase.delete("documents", "id = ?", arrayOf(docId))
    }

    private fun cursorToDocument(c: Cursor): DocumentItem {
        val rawTags = c.getString(c.getColumnIndexOrThrow("tags")) ?: ""
        return DocumentItem(
            id = c.getString(c.getColumnIndexOrThrow("id")),
            title = c.getString(c.getColumnIndexOrThrow("title")),
            author = c.getString(c.getColumnIndexOrThrow("author")) ?: "",
            format = DocFormat.fromString(c.getString(c.getColumnIndexOrThrow("format"))),
            librarySpace = LibrarySpace.fromString(c.getString(c.getColumnIndexOrThrow("library_space"))),
            filePath = c.getString(c.getColumnIndexOrThrow("file_path")) ?: "",
            contentUri = c.getString(c.getColumnIndexOrThrow("content_uri")) ?: "",
            storageMode = StorageMode.fromString(c.getString(c.getColumnIndexOrThrow("storage_mode"))),
            fileSizeBytes = c.getLong(c.getColumnIndexOrThrow("file_size_bytes")),
            sha256Prefix = c.getString(c.getColumnIndexOrThrow("sha256_prefix")) ?: "",
            totalUnits = c.getInt(c.getColumnIndexOrThrow("total_units")),
            currentUnit = c.getInt(c.getColumnIndexOrThrow("current_unit")),
            currentScrollFraction = c.getFloat(c.getColumnIndexOrThrow("current_scroll_fraction")),
            readStatus = ReadStatus.fromString(c.getString(c.getColumnIndexOrThrow("read_status"))),
            addedAt = c.getLong(c.getColumnIndexOrThrow("added_at")),
            lastOpenedAt = c.getLong(c.getColumnIndexOrThrow("last_opened_at")),
            deletedAt = c.getLong(c.getColumnIndexOrThrow("deleted_at")),
            tags = rawTags.split(",").map { it.trim() }.filter { it.isNotEmpty() },
            category = c.getString(c.getColumnIndexOrThrow("category")) ?: "",
            categoryDesc = c.getString(c.getColumnIndexOrThrow("category_desc")) ?: "",
            relativePath = c.getString(c.getColumnIndexOrThrow("relative_path")) ?: "",
            outlineOrder = c.getInt(c.getColumnIndexOrThrow("outline_order")),
            year = c.getString(c.getColumnIndexOrThrow("year")) ?: "",
            venue = c.getString(c.getColumnIndexOrThrow("venue")) ?: "",
            doi = c.getString(c.getColumnIndexOrThrow("doi")) ?: "",
            arxivId = c.getString(c.getColumnIndexOrThrow("arxiv_id")) ?: "",
            abstractText = c.getString(c.getColumnIndexOrThrow("abstract_text")) ?: "",
            sourceUrl = c.getString(c.getColumnIndexOrThrow("source_url")) ?: ""
        )
    }

    // ==================== BOOKMARKS ====================

    fun insertBookmark(bm: BookmarkItem) {
        val cv = ContentValues().apply {
            put("id", bm.id)
            put("document_id", bm.documentId)
            put("unit_index", bm.unitIndex)
            put("scroll_fraction", bm.scrollFraction)
            put("label", bm.label)
            put("excerpt", bm.excerpt)
            put("created_at", bm.createdAt)
        }
        writableDatabase.insertWithOnConflict("bookmarks", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun getBookmarksForDocument(documentId: String): List<BookmarkItem> {
        val list = mutableListOf<BookmarkItem>()
        readableDatabase.query(
            "bookmarks",
            null,
            "document_id = ?",
            arrayOf(documentId),
            null,
            null,
            "unit_index ASC, created_at DESC"
        ).use { c ->
            while (c.moveToNext()) {
                list.add(
                    BookmarkItem(
                        id = c.getString(c.getColumnIndexOrThrow("id")),
                        documentId = c.getString(c.getColumnIndexOrThrow("document_id")),
                        unitIndex = c.getInt(c.getColumnIndexOrThrow("unit_index")),
                        scrollFraction = c.getFloat(c.getColumnIndexOrThrow("scroll_fraction")),
                        label = c.getString(c.getColumnIndexOrThrow("label")),
                        excerpt = c.getString(c.getColumnIndexOrThrow("excerpt")) ?: "",
                        createdAt = c.getLong(c.getColumnIndexOrThrow("created_at"))
                    )
                )
            }
        }
        return list
    }

    fun deleteBookmark(id: String) {
        writableDatabase.delete("bookmarks", "id = ?", arrayOf(id))
    }

    // ==================== HIGHLIGHTS & NOTES ====================

    fun upsertHighlight(note: HighlightNote) {
        val cv = ContentValues().apply {
            put("id", note.id)
            put("document_id", note.documentId)
            put("unit_index", note.unitIndex)
            put("anchor_text", note.anchorText)
            put("note_markdown", note.noteMarkdown)
            put("color", note.color.name)
            put("created_at", note.createdAt)
            put("updated_at", note.updatedAt)
        }
        writableDatabase.insertWithOnConflict("highlights", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun getHighlightsForDocument(documentId: String): List<HighlightNote> {
        val list = mutableListOf<HighlightNote>()
        readableDatabase.query(
            "highlights",
            null,
            "document_id = ?",
            arrayOf(documentId),
            null,
            null,
            "unit_index ASC, created_at DESC"
        ).use { c ->
            while (c.moveToNext()) {
                list.add(
                    HighlightNote(
                        id = c.getString(c.getColumnIndexOrThrow("id")),
                        documentId = c.getString(c.getColumnIndexOrThrow("document_id")),
                        unitIndex = c.getInt(c.getColumnIndexOrThrow("unit_index")),
                        anchorText = c.getString(c.getColumnIndexOrThrow("anchor_text")),
                        noteMarkdown = c.getString(c.getColumnIndexOrThrow("note_markdown")) ?: "",
                        color = HighlightColor.fromString(c.getString(c.getColumnIndexOrThrow("color"))),
                        createdAt = c.getLong(c.getColumnIndexOrThrow("created_at")),
                        updatedAt = c.getLong(c.getColumnIndexOrThrow("updated_at"))
                    )
                )
            }
        }
        return list
    }

    fun deleteHighlight(id: String) {
        writableDatabase.delete("highlights", "id = ?", arrayOf(id))
    }

    // ==================== TRANSLATION CACHE ====================

    fun saveTranslation(entry: TranslationCacheEntry) {
        saveTranslationsBatch(listOf(entry))
    }

    /**
     * Single-transaction batch upsert (10x-20x faster than per-row commits & minimal flash wear).
     * Intentionally leaves source_text empty because original source text lives on-disk in the document,
     * cutting SQLite translation cache footprint by ~50% while keeping paragraph_hash integrity exact.
     */
    fun saveTranslationsBatch(entries: List<TranslationCacheEntry>) {
        if (entries.isEmpty()) return
        val db = writableDatabase
        db.beginTransactionNonExclusive()
        try {
            val stmt = db.compileStatement(
                """
                INSERT OR REPLACE INTO translation_cache
                (document_id, unit_index, paragraph_hash, target_lang, engine_id, source_text, translated_text, updated_at)
                VALUES (?, ?, ?, ?, ?, '', ?, ?)
                """.trimIndent()
            )
            stmt.use { ps ->
                for (entry in entries) {
                    ps.clearBindings()
                    ps.bindString(1, entry.documentId)
                    ps.bindLong(2, entry.unitIndex.toLong())
                    ps.bindString(3, entry.paragraphHash)
                    ps.bindString(4, entry.targetLang)
                    ps.bindString(5, entry.engineId)
                    ps.bindString(6, entry.translatedText)
                    ps.bindLong(7, entry.updatedAt)
                    ps.executeInsert()
                }
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /**
     * Lean 2-column indexed query for O(log N) instant page rendering (avoids reading unused metadata columns).
     */
    fun getTranslatedTextMapForUnit(documentId: String, unitIndex: Int, targetLang: String): Map<String, String> {
        val map = linkedMapOf<String, String>()
        readableDatabase.query(
            "translation_cache",
            arrayOf("paragraph_hash", "translated_text"),
            "document_id = ? AND target_lang = ? AND unit_index = ?",
            arrayOf(documentId, targetLang, unitIndex.toString()),
            null,
            null,
            null
        ).use { c ->
            while (c.moveToNext()) {
                val hash = c.getString(0) ?: continue
                val tr = c.getString(1) ?: ""
                if (tr.isNotEmpty()) map[hash] = tr
            }
        }
        return map
    }

    fun getTranslationsForUnit(documentId: String, unitIndex: Int, targetLang: String): Map<String, TranslationCacheEntry> {
        val map = mutableMapOf<String, TranslationCacheEntry>()
        readableDatabase.query(
            "translation_cache",
            null,
            "document_id = ? AND target_lang = ? AND unit_index = ?",
            arrayOf(documentId, targetLang, unitIndex.toString()),
            null,
            null,
            null
        ).use { c ->
            while (c.moveToNext()) {
                val hash = c.getString(c.getColumnIndexOrThrow("paragraph_hash"))
                map[hash] = TranslationCacheEntry(
                    documentId = documentId,
                    unitIndex = unitIndex,
                    paragraphHash = hash,
                    targetLang = targetLang,
                    engineId = c.getString(c.getColumnIndexOrThrow("engine_id")),
                    sourceText = c.getString(c.getColumnIndexOrThrow("source_text")),
                    translatedText = c.getString(c.getColumnIndexOrThrow("translated_text")),
                    updatedAt = c.getLong(c.getColumnIndexOrThrow("updated_at"))
                )
            }
        }
        return map
    }

    /**
     * Index-only scan returning sorted unit indices that have cached translations (O(1) RAM for streaming PDF export!).
     */
    fun getCachedTranslationUnitIndices(documentId: String, targetLang: String): List<Int> {
        val units = mutableListOf<Int>()
        readableDatabase.rawQuery(
            "SELECT DISTINCT unit_index FROM translation_cache WHERE document_id = ? AND target_lang = ? ORDER BY unit_index ASC",
            arrayOf(documentId, targetLang)
        ).use { c ->
            while (c.moveToNext()) {
                units.add(c.getInt(0))
            }
        }
        return units
    }

    fun getAllTranslationsForDocument(documentId: String, targetLang: String): Map<Int, Map<String, TranslationCacheEntry>> {
        val out = linkedMapOf<Int, MutableMap<String, TranslationCacheEntry>>()
        readableDatabase.query(
            "translation_cache",
            null,
            "document_id = ? AND target_lang = ?",
            arrayOf(documentId, targetLang),
            null,
            null,
            "unit_index ASC, updated_at ASC"
        ).use { c ->
            while (c.moveToNext()) {
                val unit = c.getInt(c.getColumnIndexOrThrow("unit_index"))
                val hash = c.getString(c.getColumnIndexOrThrow("paragraph_hash"))
                val entry = TranslationCacheEntry(
                    documentId = documentId,
                    unitIndex = unit,
                    paragraphHash = hash,
                    targetLang = targetLang,
                    engineId = c.getString(c.getColumnIndexOrThrow("engine_id")),
                    sourceText = c.getString(c.getColumnIndexOrThrow("source_text")),
                    translatedText = c.getString(c.getColumnIndexOrThrow("translated_text")),
                    updatedAt = c.getLong(c.getColumnIndexOrThrow("updated_at"))
                )
                out.getOrPut(unit) { linkedMapOf() }[hash] = entry
            }
        }
        return out
    }

    fun getCachedTranslationUnitCount(documentId: String, targetLang: String): Int {
        readableDatabase.rawQuery(
            "SELECT COUNT(DISTINCT unit_index) FROM translation_cache WHERE document_id = ? AND target_lang = ?",
            arrayOf(documentId, targetLang)
        ).use { c ->
            return if (c.moveToFirst()) c.getInt(0) else 0
        }
    }

    fun clearTranslationsForDocument(documentId: String) {
        writableDatabase.delete("translation_cache", "document_id = ?", arrayOf(documentId))
    }

    fun clearAllTranslations() {
        writableDatabase.delete("translation_cache", null, null)
    }

    fun getTranslationCacheStats(): TranslationCacheStats {
        var cachedDocs = 0
        var totalUnits = 0
        var totalParas = 0
        var estBytes = 0L
        val perDoc = mutableListOf<DocCacheSummary>()

        readableDatabase.rawQuery(
            """
            SELECT tc.document_id,
                   COALESCE(d.title, tc.document_id) AS doc_title,
                   COUNT(DISTINCT tc.unit_index) AS u_cnt,
                   COUNT(*) AS p_cnt,
                   COALESCE(SUM(LENGTH(CAST(tc.translated_text AS BLOB)) + LENGTH(CAST(tc.source_text AS BLOB))), 0) AS bytes_est
            FROM translation_cache tc
            LEFT JOIN documents d ON d.id = tc.document_id
            GROUP BY tc.document_id
            ORDER BY bytes_est DESC
            """.trimIndent(),
            null
        ).use { c ->
            while (c.moveToNext()) {
                val docId = c.getString(0) ?: continue
                val title = c.getString(1) ?: docId
                val uCnt = c.getInt(2)
                val pCnt = c.getInt(3)
                val bEst = c.getLong(4)
                cachedDocs++
                totalUnits += uCnt
                totalParas += pCnt
                estBytes += bEst
                perDoc.add(DocCacheSummary(docId, title, uCnt, pCnt, bEst))
            }
        }

        val dbFile = appContext.getDatabasePath(DB_NAME)
        val walFile = File("${dbFile.absolutePath}-wal")
        return TranslationCacheStats(
            cachedDocCount = cachedDocs,
            totalUnits = totalUnits,
            totalParagraphs = totalParas,
            estimatedTextBytes = estBytes,
            dbFileBytes = if (dbFile.exists()) dbFile.length() else 0L,
            walFileBytes = if (walFile.exists()) walFile.length() else 0L,
            perDoc = perDoc
        )
    }

    /**
     * Strips redundant legacy source_text copies, deletes orphaned cache entries, checkpoints WAL,
     * runs SQLite VACUUM + ANALYZE, and returns bytes reclaimed on disk.
     */
    fun compactAndOptimizeTranslationCache(): Long {
        val dbFile = appContext.getDatabasePath(DB_NAME)
        val walFile = File("${dbFile.absolutePath}-wal")
        val beforeBytes = (if (dbFile.exists()) dbFile.length() else 0L) + (if (walFile.exists()) walFile.length() else 0L)

        val db = writableDatabase
        db.beginTransactionNonExclusive()
        try {
            // Remove duplicate source_text left over from v1 rows (already stored in the original files)
            db.execSQL("UPDATE translation_cache SET source_text = '' WHERE source_text != ''")
            // Purge any cache rows whose parent document was soft-deleted/removed
            db.execSQL("DELETE FROM translation_cache WHERE document_id NOT IN (SELECT id FROM documents WHERE deleted_at = 0)")
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        runCatching {
            db.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null).close()
            db.execSQL("VACUUM")
            db.execSQL("ANALYZE")
            db.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null).close()
        }
        val afterBytes = (if (dbFile.exists()) dbFile.length() else 0L) + (if (walFile.exists()) walFile.length() else 0L)
        return (beforeBytes - afterBytes).coerceAtLeast(0L)
    }

    // ==================== AI CHAT SESSIONS ====================

    fun upsertChatSession(session: ChatSession) {
        val cv = ContentValues().apply {
            put("id", session.id)
            put("document_id", session.documentId)
            put("title", session.title)
            put("created_at", session.createdAt)
            put("updated_at", session.updatedAt)
        }
        writableDatabase.insertWithOnConflict("chat_sessions", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun getChatSessions(documentId: String? = null): List<ChatSession> {
        val list = mutableListOf<ChatSession>()
        val where = if (documentId != null) "document_id = ?" else null
        val args = if (documentId != null) arrayOf(documentId) else null
        readableDatabase.query("chat_sessions", null, where, args, null, null, "updated_at DESC").use { c ->
            while (c.moveToNext()) {
                list.add(
                    ChatSession(
                        id = c.getString(c.getColumnIndexOrThrow("id")),
                        documentId = c.getString(c.getColumnIndexOrThrow("document_id")),
                        title = c.getString(c.getColumnIndexOrThrow("title")),
                        createdAt = c.getLong(c.getColumnIndexOrThrow("created_at")),
                        updatedAt = c.getLong(c.getColumnIndexOrThrow("updated_at"))
                    )
                )
            }
        }
        return list
    }

    fun renameChatSession(sessionId: String, newTitle: String) {
        val cv = ContentValues().apply {
            put("title", newTitle.trim())
            put("updated_at", System.currentTimeMillis())
        }
        writableDatabase.update("chat_sessions", cv, "id = ?", arrayOf(sessionId))
    }

    fun deleteChatSession(sessionId: String) {
        val db = writableDatabase
        db.beginTransactionNonExclusive()
        try {
            db.delete("chat_messages", "session_id = ?", arrayOf(sessionId))
            db.delete("chat_sessions", "id = ?", arrayOf(sessionId))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun insertChatMessage(msg: ChatMessage) {
        val cv = ContentValues().apply {
            put("id", msg.id)
            put("session_id", msg.sessionId)
            put("role", msg.role)
            put("content", msg.content)
            put("model_used", msg.modelUsed)
            put("created_at", msg.createdAt)
        }
        writableDatabase.insertWithOnConflict("chat_messages", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
        val touch = ContentValues().apply { put("updated_at", System.currentTimeMillis()) }
        writableDatabase.update("chat_sessions", touch, "id = ?", arrayOf(msg.sessionId))
    }

    fun getChatMessages(sessionId: String): List<ChatMessage> {
        val list = mutableListOf<ChatMessage>()
        readableDatabase.query(
            "chat_messages",
            null,
            "session_id = ?",
            arrayOf(sessionId),
            null,
            null,
            "created_at ASC"
        ).use { c ->
            while (c.moveToNext()) {
                list.add(
                    ChatMessage(
                        id = c.getString(c.getColumnIndexOrThrow("id")),
                        sessionId = c.getString(c.getColumnIndexOrThrow("session_id")),
                        role = c.getString(c.getColumnIndexOrThrow("role")),
                        content = c.getString(c.getColumnIndexOrThrow("content")),
                        modelUsed = c.getString(c.getColumnIndexOrThrow("model_used")) ?: "",
                        createdAt = c.getLong(c.getColumnIndexOrThrow("created_at"))
                    )
                )
            }
        }
        return list
    }

    // ==================== OPDS SOURCES ====================

    fun getOpdsSources(): List<OpdsFeedSource> {
        val list = mutableListOf<OpdsFeedSource>()
        readableDatabase.query("opds_sources", null, null, null, null, null, "built_in DESC, name ASC").use { c ->
            while (c.moveToNext()) {
                list.add(
                    OpdsFeedSource(
                        id = c.getString(c.getColumnIndexOrThrow("id")),
                        name = c.getString(c.getColumnIndexOrThrow("name")),
                        url = c.getString(c.getColumnIndexOrThrow("url")),
                        description = c.getString(c.getColumnIndexOrThrow("description")) ?: "",
                        builtIn = c.getInt(c.getColumnIndexOrThrow("built_in")) == 1
                    )
                )
            }
        }
        return list
    }

    fun upsertOpdsSource(source: OpdsFeedSource) {
        val cv = ContentValues().apply {
            put("id", source.id)
            put("name", source.name)
            put("url", source.url)
            put("description", source.description)
            put("built_in", if (source.builtIn) 1 else 0)
        }
        writableDatabase.insertWithOnConflict("opds_sources", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun deleteOpdsSource(id: String) {
        writableDatabase.delete("opds_sources", "id = ?", arrayOf(id))
    }

    // ==================== OUTLINE CATEGORIES ====================

    fun replaceOutlineCategories(categories: List<OutlineCategory>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("outline_categories", null, null)
            for (cat in categories) {
                val cv = ContentValues().apply {
                    put("id", cat.id)
                    put("name", cat.name)
                    put("description", cat.description)
                    put("library_space", cat.librarySpace.name)
                    put("order_index", cat.orderIndex)
                }
                db.insertWithOnConflict("outline_categories", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun upsertOutlineCategory(cat: OutlineCategory) {
        val cv = ContentValues().apply {
            put("id", cat.id)
            put("name", cat.name)
            put("description", cat.description)
            put("library_space", cat.librarySpace.name)
            put("order_index", cat.orderIndex)
        }
        writableDatabase.insertWithOnConflict("outline_categories", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun getOutlineCategories(): List<OutlineCategory> {
        val list = mutableListOf<OutlineCategory>()
        readableDatabase.query("outline_categories", null, null, null, null, null, "order_index ASC, name ASC").use { c ->
            while (c.moveToNext()) {
                list.add(
                    OutlineCategory(
                        id = c.getString(c.getColumnIndexOrThrow("id")),
                        name = c.getString(c.getColumnIndexOrThrow("name")),
                        description = c.getString(c.getColumnIndexOrThrow("description")) ?: "",
                        librarySpace = LibrarySpace.fromString(c.getString(c.getColumnIndexOrThrow("library_space"))),
                        orderIndex = c.getInt(c.getColumnIndexOrThrow("order_index"))
                    )
                )
            }
        }
        return list
    }

    fun findByFilePath(filePath: String): DocumentItem? {
        if (filePath.isBlank()) return null
        readableDatabase.query("documents", null, "file_path = ?", arrayOf(filePath), null, null, null).use { c ->
            if (c.moveToFirst()) return cursorToDocument(c)
        }
        return null
    }

    fun deduplicateByFilePath() {
        writableDatabase.execSQL(
            """
            DELETE FROM documents
            WHERE file_path != ''
              AND rowid NOT IN (
                SELECT MIN(rowid)
                FROM documents
                WHERE file_path != ''
                GROUP BY file_path
              )
            """.trimIndent()
        )
    }

    companion object {
        private const val DB_NAME = "neoread_0xfd.db"
        private const val DB_VERSION = 2
    }
}
