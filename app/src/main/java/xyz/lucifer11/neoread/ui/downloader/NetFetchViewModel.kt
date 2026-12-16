package xyz.lucifer11.neoread.ui.downloader

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import xyz.lucifer11.neoread.data.db.NeoReadDatabase
import xyz.lucifer11.neoread.data.model.DownloadTask
import xyz.lucifer11.neoread.data.model.OpdsFeedSource
import xyz.lucifer11.neoread.data.model.RemoteBookItem
import xyz.lucifer11.neoread.network.BookCatalogClient
import xyz.lucifer11.neoread.network.OpdsBrowseResult
import xyz.lucifer11.neoread.network.StreamingDownloader
import java.util.UUID

enum class NetFetchTab(val label: String) {
    ARXIV("arXiv 论文"),
    GUTENBERG("Gutenberg 书库"),
    OPDS("OPDS 书源"),
    DIRECT("直链 / arXiv ID")
}

data class NetFetchUiState(
    val activeTab: NetFetchTab = NetFetchTab.ARXIV,
    val query: String = "",
    val isLoading: Boolean = false,
    val error: String = "",
    val results: List<RemoteBookItem> = emptyList(),
    val opdsSources: List<OpdsFeedSource> = emptyList(),
    val opdsBrowse: OpdsBrowseResult? = null,
    val opdsStack: List<String> = emptyList(),
    val directInput: String = "",
    val infoBanner: String = ""
)

class NetFetchViewModel(
    private val db: NeoReadDatabase,
    private val catalogClient: BookCatalogClient,
    private val downloader: StreamingDownloader
) : ViewModel() {

    private val _ui = MutableStateFlow(NetFetchUiState())
    val ui: StateFlow<NetFetchUiState> = _ui.asStateFlow()

    val downloads: StateFlow<List<DownloadTask>> = downloader.tasks

    init {
        loadOpdsSources()
    }

    fun setTab(tab: NetFetchTab) {
        _ui.value = _ui.value.copy(activeTab = tab, error = "", infoBanner = "")
        if (tab == NetFetchTab.OPDS) {
            loadOpdsSources()
        }
    }

    fun setQuery(q: String) {
        _ui.value = _ui.value.copy(query = q)
    }

    fun setDirectInput(input: String) {
        _ui.value = _ui.value.copy(directInput = input)
    }

    fun executeSearch() {
        when (_ui.value.activeTab) {
            NetFetchTab.ARXIV -> searchArxiv()
            NetFetchTab.GUTENBERG -> searchGutenberg()
            else -> Unit
        }
    }

    fun searchArxiv() {
        viewModelScope.launch {
            _ui.value = _ui.value.copy(isLoading = true, error = "")
            val res = catalogClient.searchArxiv(_ui.value.query)
            res.onSuccess { list ->
                _ui.value = _ui.value.copy(isLoading = false, results = list)
            }.onFailure { err ->
                _ui.value = _ui.value.copy(isLoading = false, error = "arXiv 查询失败: ${err.message}")
            }
        }
    }

    fun searchGutenberg() {
        viewModelScope.launch {
            _ui.value = _ui.value.copy(isLoading = true, error = "")
            val res = catalogClient.searchGutenberg(_ui.value.query)
            res.onSuccess { list ->
                _ui.value = _ui.value.copy(isLoading = false, results = list)
            }.onFailure { err ->
                _ui.value = _ui.value.copy(isLoading = false, error = "Gutenberg 查询失败: ${err.message}")
            }
        }
    }

    fun loadOpdsSources() {
        viewModelScope.launch {
            val sources = withContext(Dispatchers.IO) { db.getOpdsSources() }
            _ui.value = _ui.value.copy(opdsSources = sources)
        }
    }

    fun openOpdsUrl(url: String, pushToStack: Boolean = true) {
        viewModelScope.launch {
            _ui.value = _ui.value.copy(isLoading = true, error = "")
            val res = catalogClient.fetchOpdsFeed(url)
            res.onSuccess { browse ->
                val nextStack = if (pushToStack) _ui.value.opdsStack + url else _ui.value.opdsStack
                _ui.value = _ui.value.copy(isLoading = false, opdsBrowse = browse, opdsStack = nextStack)
            }.onFailure { err ->
                _ui.value = _ui.value.copy(isLoading = false, error = "OPDS 拉取失败: ${err.message}")
            }
        }
    }

    fun opdsGoBack() {
        val stack = _ui.value.opdsStack
        if (stack.size <= 1) {
            _ui.value = _ui.value.copy(opdsBrowse = null, opdsStack = emptyList())
        } else {
            val popped = stack.dropLast(1)
            _ui.value = _ui.value.copy(opdsStack = popped)
            openOpdsUrl(popped.last(), pushToStack = false)
        }
    }

    fun addOpdsSource(name: String, url: String, description: String) {
        val cleanUrl = url.trim()
        if (!cleanUrl.startsWith("http")) return
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                db.upsertOpdsSource(
                    OpdsFeedSource(
                        id = UUID.randomUUID().toString(),
                        name = name.trim().ifEmpty { cleanUrl },
                        url = cleanUrl,
                        description = description.trim(),
                        builtIn = false
                    )
                )
            }
            loadOpdsSources()
        }
    }

    fun deleteOpdsSource(id: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { db.deleteOpdsSource(id) }
            loadOpdsSources()
        }
    }

    fun downloadDirectInput() {
        val target = BookCatalogClient.resolveDirectTarget(_ui.value.directInput)
        if (target == null) {
            _ui.value = _ui.value.copy(error = "请输入有效的 http(s):// 链接 或 arXiv ID (如 2401.12345 / arxiv:2303.08774)")
            return
        }
        downloader.enqueue(target)
        _ui.value = _ui.value.copy(error = "", infoBanner = "已加入流式下载队列: ${target.title}", directInput = "")
    }

    fun enqueueDownload(item: RemoteBookItem) {
        downloader.enqueue(item)
        _ui.value = _ui.value.copy(infoBanner = "正在流式下载: ${item.title}")
    }

    fun cancelDownload(taskId: String) = downloader.cancel(taskId)
    fun clearFinishedDownloads() = downloader.clearFinished()
}
