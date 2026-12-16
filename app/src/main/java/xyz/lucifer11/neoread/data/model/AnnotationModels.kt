package xyz.lucifer11.neoread.data.model

enum class HighlightColor(val hex: String, val label: String) {
    CRIMSON("#FF5267", "绯红 // CRIT"),
    AMBER("#F2A65A", "琥珀 // WARN"),
    CYAN("#56D4DD", "青蓝 // INFO"),
    VIOLET("#C48DF7", "紫罗兰 // NOTE"),
    EMERALD("#4CD98C", "翠绿 // PASS");

    companion object {
        fun fromString(value: String?): HighlightColor =
            entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: CRIMSON
    }
}

data class BookmarkItem(
    val id: String,
    val documentId: String,
    val unitIndex: Int,
    val scrollFraction: Float = 0f,
    val label: String,
    val excerpt: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

data class HighlightNote(
    val id: String,
    val documentId: String,
    val unitIndex: Int,
    val anchorText: String,
    val noteMarkdown: String = "",
    val color: HighlightColor = HighlightColor.CRIMSON,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

data class TranslationCacheEntry(
    val documentId: String,
    val unitIndex: Int,
    val paragraphHash: String,
    val targetLang: String,
    val engineId: String,
    val sourceText: String,
    val translatedText: String,
    val updatedAt: Long = System.currentTimeMillis()
)
