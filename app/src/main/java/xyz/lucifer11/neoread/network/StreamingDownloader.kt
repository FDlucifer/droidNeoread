package xyz.lucifer11.neoread.network

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.Request
import xyz.lucifer11.neoread.data.model.DownloadStatus
import xyz.lucifer11.neoread.data.model.DownloadTask
import xyz.lucifer11.neoread.data.model.RemoteBookItem
import xyz.lucifer11.neoread.data.prefs.SettingsStore
import xyz.lucifer11.neoread.data.repository.LibraryRepository
import xyz.lucifer11.neoread.engine.FormatDetector
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Streaming unlimited-size downloader for EPUB / PDF / MOBI / TXT files from arXiv, Gutenberg, OPDS, or Direct URLs.
 * Writes straight to vault disk using a 64KB buffer (zero full-file RAM buffering) and auto-registers
 * into the right library space (Books or Papers).
 */
class StreamingDownloader(
    private val settingsStore: SettingsStore,
    private val libraryRepository: LibraryRepository
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeJobs = ConcurrentHashMap<String, Job>()

    private val _tasks = MutableStateFlow<List<DownloadTask>>(emptyList())
    val tasks: StateFlow<List<DownloadTask>> = _tasks.asStateFlow()

    fun enqueue(item: RemoteBookItem): String {
        val taskId = UUID.randomUUID().toString()
        val task = DownloadTask(
            id = taskId,
            title = item.title,
            url = item.downloadUrl,
            targetSpace = item.targetSpace,
            status = DownloadStatus.QUEUED,
            metadataHint = item
        )
        _tasks.value = listOf(task) + _tasks.value

        val job = scope.launch {
            runDownload(taskId, item)
        }
        activeJobs[taskId] = job
        return taskId
    }

    fun cancel(taskId: String) {
        activeJobs.remove(taskId)?.cancel()
        updateTask(taskId) { it.copy(status = DownloadStatus.CANCELLED, speedBytesPerSec = 0L) }
    }

    fun clearFinished() {
        _tasks.value = _tasks.value.filter {
            it.status == DownloadStatus.QUEUED || it.status == DownloadStatus.DOWNLOADING || it.status == DownloadStatus.IMPORTING
        }
    }

    private suspend fun runDownload(taskId: String, item: RemoteBookItem) {
        val tempFile = File(libraryRepository.vaultDir(), "dl_${taskId}.part")
        try {
            updateTask(taskId) { it.copy(status = DownloadStatus.DOWNLOADING, errorMessage = "") }
            val client = HttpClients.buildStreamingClient(settingsStore.settings.value)
            val req = Request.Builder()
                .url(item.downloadUrl)
                .header("User-Agent", HttpClients.DEFAULT_USER_AGENT)
                .build()

            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw IllegalStateException("HTTP ${resp.code} ${resp.message}")
                }
                val body = resp.body ?: throw IllegalStateException("Empty HTTP body")
                val contentLength = body.contentLength()
                val disposition = resp.header("Content-Disposition").orEmpty()
                val headerFilename = Regex("""filename\*?=(?:UTF-8''|")?([^";\r\n]+)""", RegexOption.IGNORE_CASE)
                    .find(disposition)?.groupValues?.get(1)?.trim('"').orEmpty()

                val buf = ByteArray(64 * 1024)
                var downloaded = 0L
                var windowBytes = 0L
                var lastTick = System.currentTimeMillis()

                body.byteStream().use { input ->
                    FileOutputStream(tempFile).use { output ->
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            output.write(buf, 0, n)
                            downloaded += n
                            windowBytes += n
                            val now = System.currentTimeMillis()
                            val dt = now - lastTick
                            if (dt >= 250L) {
                                val speed = (windowBytes * 1000L) / dt.coerceAtLeast(1L)
                                updateTask(taskId) {
                                    it.copy(
                                        bytesDownloaded = downloaded,
                                        totalBytes = contentLength,
                                        speedBytesPerSec = speed
                                    )
                                }
                                windowBytes = 0L
                                lastTick = now
                            }
                        }
                        output.flush()
                    }
                }

                updateTask(taskId) {
                    it.copy(
                        bytesDownloaded = downloaded,
                        totalBytes = if (contentLength > 0) contentLength else downloaded,
                        speedBytesPerSec = 0L,
                        status = DownloadStatus.IMPORTING
                    )
                }

                val nameHint = headerFilename.ifBlank { item.downloadUrl.substringBefore('?').substringAfterLast('/') }
                val detected = FormatDetector.detectFile(tempFile, nameHint)
                val finalFile = File(libraryRepository.vaultDir(), "${taskId}.${detected.extension}")
                if (!tempFile.renameTo(finalFile)) {
                    tempFile.copyTo(finalFile, overwrite = true)
                    tempFile.delete()
                }

                val registered = libraryRepository.registerVaultFile(
                    file = finalFile,
                    targetSpace = item.targetSpace,
                    titleOverride = item.title,
                    metadataHint = item
                )
                updateTask(taskId) {
                    it.copy(
                        status = DownloadStatus.COMPLETED,
                        resultingDocumentId = registered.id
                    )
                }
            }
        } catch (ce: CancellationException) {
            tempFile.delete()
            updateTask(taskId) { it.copy(status = DownloadStatus.CANCELLED, speedBytesPerSec = 0L) }
        } catch (t: Throwable) {
            tempFile.delete()
            updateTask(taskId) {
                it.copy(
                    status = DownloadStatus.FAILED,
                    speedBytesPerSec = 0L,
                    errorMessage = t.message ?: t.javaClass.simpleName
                )
            }
        } finally {
            activeJobs.remove(taskId)
        }
    }

    private fun updateTask(taskId: String, transform: (DownloadTask) -> DownloadTask) {
        _tasks.value = _tasks.value.map { if (it.id == taskId) transform(it) else it }
    }
}
