package xyz.lucifer11.neoread.data.model

enum class RemoteBookSource(val label: String) {
    ARXIV("arXiv 论文库"),
    GUTENBERG("Gutenberg 公版书库"),
    OPDS("OPDS 书源"),
    DIRECT_URL("直链 / DOI / arXiv ID")
}

data class RemoteBookItem(
    val id: String,
    val title: String,
    val authors: String,
    val summary: String = "",
    val format: DocFormat = DocFormat.PDF,
    val downloadUrl: String,
    val source: RemoteBookSource,
    val publishedYear: String = "",
    val arxivId: String = "",
    val doi: String = "",
    val category: String = "",
    val targetSpace: LibrarySpace = LibrarySpace.BOOKS
)

data class OpdsFeedSource(
    val id: String,
    val name: String,
    val url: String,
    val description: String = "",
    val builtIn: Boolean = false
)

enum class DownloadStatus {
    QUEUED,
    DOWNLOADING,
    IMPORTING,
    COMPLETED,
    FAILED,
    CANCELLED
}

data class DownloadTask(
    val id: String,
    val title: String,
    val url: String,
    val targetSpace: LibrarySpace,
    val bytesDownloaded: Long = 0L,
    val totalBytes: Long = -1L,
    val speedBytesPerSec: Long = 0L,
    val status: DownloadStatus = DownloadStatus.QUEUED,
    val errorMessage: String = "",
    val resultingDocumentId: String? = null,
    val metadataHint: RemoteBookItem? = null
) {
    val progressFraction: Float?
        get() = if (totalBytes > 0L) (bytesDownloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else null
}
