package xyz.lucifer11.neoread.data.model

enum class DocFormat(val extension: String, val label: String) {
    EPUB("epub", "EPUB"),
    PDF("pdf", "PDF"),
    MOBI("mobi", "MOBI"),
    TXT("txt", "TXT"),
    MARKDOWN("md", "MD"),
    UNKNOWN("bin", "RAW");

    companion object {
        fun fromString(value: String?): DocFormat =
            entries.firstOrNull { it.name.equals(value, ignoreCase = true) || it.extension.equals(value, ignoreCase = true) }
                ?: UNKNOWN
    }
}

enum class LibrarySpace(val label: String, val code: String) {
    BOOKS("书库 // BOOKS", "BOOKS"),
    PAPERS("文库 // PAPERS", "PAPERS");

    companion object {
        fun fromString(value: String?): LibrarySpace =
            entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: BOOKS
    }
}

enum class ReadStatus(val label: String) {
    UNREAD("UNREAD"),
    READING("ACTIVE"),
    FINISHED("DONE");

    companion object {
        fun fromString(value: String?): ReadStatus =
            entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: UNREAD
    }
}

enum class StorageMode {
    VAULT_COPY,
    DIRECT_SAF_URI;

    companion object {
        fun fromString(value: String?): StorageMode =
            entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: VAULT_COPY
    }
}

enum class ReadingViewMode(val label: String) {
    ORIGINAL("原文"),
    BILINGUAL("双语"),
    TRANSLATION("译文");

    companion object {
        fun fromString(value: String?): ReadingViewMode =
            entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: ORIGINAL
    }
}

data class OutlineCategory(
    val id: String,
    val name: String,
    val description: String = "",
    val librarySpace: LibrarySpace = LibrarySpace.BOOKS,
    val orderIndex: Int = 0
)

data class DocumentItem(
    val id: String,
    val title: String,
    val author: String = "",
    val format: DocFormat,
    val librarySpace: LibrarySpace = LibrarySpace.BOOKS,
    val filePath: String = "",
    val contentUri: String = "",
    val storageMode: StorageMode = StorageMode.VAULT_COPY,
    val fileSizeBytes: Long = 0L,
    val sha256Prefix: String = "",
    val totalUnits: Int = 1,
    val currentUnit: Int = 0,
    val currentScrollFraction: Float = 0f,
    val readStatus: ReadStatus = ReadStatus.UNREAD,
    val addedAt: Long = System.currentTimeMillis(),
    val lastOpenedAt: Long = 0L,
    val deletedAt: Long = 0L,
    val tags: List<String> = emptyList(),
    // Dynamic Category Outline fields
    val category: String = "",
    val categoryDesc: String = "",
    val relativePath: String = "",
    val outlineOrder: Int = 0,
    // Academic paper & research metadata (NeoRead paper-library parity)
    val year: String = "",
    val venue: String = "",
    val doi: String = "",
    val arxivId: String = "",
    val abstractText: String = "",
    val sourceUrl: String = ""
) {
    val progressPercent: Int
        get() {
            if (totalUnits <= 0) return 0
            val raw = ((currentUnit + currentScrollFraction.coerceIn(0f, 1f)) / totalUnits.toFloat()) * 100f
            return raw.toInt().coerceIn(0, 100)
        }

    val formattedSize: String
        get() = formatByteSize(fileSizeBytes)

    val isInTrash: Boolean
        get() = deletedAt > 0L
}

data class TocEntry(
    val id: String,
    val title: String,
    val unitIndex: Int,
    val anchorId: String = "",
    val depth: Int = 0
)

fun formatByteSize(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val kb = 1024.0
    val mb = kb * 1024.0
    val gb = mb * 1024.0
    return when {
        bytes >= gb -> String.format(java.util.Locale.US, "%.2f GB", bytes / gb)
        bytes >= mb -> String.format(java.util.Locale.US, "%.2f MB", bytes / mb)
        bytes >= kb -> String.format(java.util.Locale.US, "%.1f KB", bytes / kb)
        else -> "$bytes B"
    }
}
