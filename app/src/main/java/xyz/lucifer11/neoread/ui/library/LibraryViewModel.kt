package xyz.lucifer11.neoread.ui.library

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import xyz.lucifer11.neoread.data.model.DocFormat
import xyz.lucifer11.neoread.data.model.DocumentItem
import xyz.lucifer11.neoread.data.model.LibrarySpace
import xyz.lucifer11.neoread.data.model.OutlineCategory
import xyz.lucifer11.neoread.data.model.StorageMode
import xyz.lucifer11.neoread.data.prefs.SettingsStore
import xyz.lucifer11.neoread.data.repository.ImportProgress
import xyz.lucifer11.neoread.data.repository.LibraryRepository

enum class LibraryTabMode {
    BOOKS,
    PAPERS,
    OUTLINE
}

data class LibraryUiState(
    val activeTab: LibraryTabMode = LibraryTabMode.BOOKS,
    val searchQuery: String = "",
    val selectedCategory: String? = null,
    val selectedFormat: DocFormat? = null,
    val showTrashDialog: Boolean = false,
    val showOutlineEditor: Boolean = false,
    val outlineEditorText: String = "",
    val statusBanner: String = "",
    val isSyncing: Boolean = false
)

class LibraryViewModel(
    private val libraryRepo: LibraryRepository,
    private val settingsStore: SettingsStore
) : ViewModel() {

    private val _ui = MutableStateFlow(LibraryUiState())
    val ui: StateFlow<LibraryUiState> = _ui.asStateFlow()

    val documents: StateFlow<List<DocumentItem>> = libraryRepo.documents
    val trash: StateFlow<List<DocumentItem>> = libraryRepo.trash
    val categories: StateFlow<List<OutlineCategory>> = libraryRepo.outlineCategories
    val importProgress: StateFlow<ImportProgress?> = libraryRepo.importProgress
    val syncStatus: StateFlow<String> = libraryRepo.outlineSyncStatus

    val filteredDocuments: StateFlow<List<DocumentItem>> = combine(
        libraryRepo.documents,
        _ui
    ) { docs, state ->
        val targetSpace = when (state.activeTab) {
            LibraryTabMode.BOOKS -> LibrarySpace.BOOKS
            LibraryTabMode.PAPERS -> LibrarySpace.PAPERS
            LibraryTabMode.OUTLINE -> null
        }
        val q = state.searchQuery.trim().lowercase()
        docs.filter { doc ->
            (targetSpace == null || doc.librarySpace == targetSpace) &&
                (state.selectedCategory == null || doc.category == state.selectedCategory) &&
                (state.selectedFormat == null || doc.format == state.selectedFormat) &&
                (q.isEmpty() ||
                    doc.title.lowercase().contains(q) ||
                    doc.author.lowercase().contains(q) ||
                    doc.category.lowercase().contains(q) ||
                    doc.arxivId.lowercase().contains(q) ||
                    doc.doi.lowercase().contains(q) ||
                    doc.tags.any { it.lowercase().contains(q) })
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    init {
        viewModelScope.launch {
            libraryRepo.refresh()
            syncVaultAndOutline(force = false)
        }
    }

    fun setTab(tab: LibraryTabMode) {
        _ui.value = _ui.value.copy(activeTab = tab, selectedCategory = null)
    }

    fun setSearch(query: String) {
        _ui.value = _ui.value.copy(searchQuery = query)
    }

    fun selectCategory(category: String?) {
        _ui.value = _ui.value.copy(selectedCategory = category)
    }

    fun selectFormat(format: DocFormat?) {
        _ui.value = _ui.value.copy(selectedFormat = if (_ui.value.selectedFormat == format) null else format)
    }

    fun toggleTrash(show: Boolean) {
        _ui.value = _ui.value.copy(showTrashDialog = show)
    }

    fun clearBanner() {
        _ui.value = _ui.value.copy(statusBanner = "")
    }

    fun syncVaultAndOutline(force: Boolean = true) {
        viewModelScope.launch {
            _ui.value = _ui.value.copy(isSyncing = true)
            runCatching {
                val report = libraryRepo.syncVaultAndOutline(forceFull = force)
                _ui.value = _ui.value.copy(
                    isSyncing = false,
                    statusBanner = "大纲同步完成: ${report.totalIndexed} 份文档 / ${report.categoriesCount} 个分类 (+${report.newlyAdded} 新增)"
                )
            }.onFailure { err ->
                _ui.value = _ui.value.copy(
                    isSyncing = false,
                    statusBanner = "同步失败: ${err.message}"
                )
            }
        }
    }

    fun importDocumentUri(uri: Uri, storageModeOverride: StorageMode? = null, onImported: (DocumentItem) -> Unit = {}) {
        viewModelScope.launch {
            val targetSpace = if (_ui.value.activeTab == LibraryTabMode.PAPERS) LibrarySpace.PAPERS else LibrarySpace.BOOKS
            val mode = storageModeOverride ?: settingsStore.settings.value.importStorageMode
            val res = libraryRepo.importFromUri(uri, targetSpace, mode)
            res.onSuccess { doc ->
                libraryRepo.writeBackOutlineFile()
                _ui.value = _ui.value.copy(statusBanner = "已导入 [${doc.format.label}] ${doc.title} (${doc.formattedSize})")
                onImported(doc)
            }.onFailure { err ->
                _ui.value = _ui.value.copy(statusBanner = "导入失败: ${err.message}")
            }
        }
    }

    fun importOutlineUri(uri: Uri) {
        viewModelScope.launch {
            _ui.value = _ui.value.copy(isSyncing = true)
            val res = libraryRepo.importOutlineFromUri(uri)
            res.onSuccess { report ->
                _ui.value = _ui.value.copy(
                    isSyncing = false,
                    statusBanner = "已解析新大纲: ${report.categoriesCount} 分类 · ${report.totalIndexed} 份文档"
                )
            }.onFailure { err ->
                _ui.value = _ui.value.copy(isSyncing = false, statusBanner = "大纲解析失败: ${err.message}")
            }
        }
    }

    fun openOutlineEditor() {
        viewModelScope.launch {
            val md = libraryRepo.readOutlineMarkdown()
            _ui.value = _ui.value.copy(showOutlineEditor = true, outlineEditorText = md)
        }
    }

    fun closeOutlineEditor() {
        _ui.value = _ui.value.copy(showOutlineEditor = false)
    }

    fun updateOutlineEditorText(text: String) {
        _ui.value = _ui.value.copy(outlineEditorText = text)
    }

    fun saveOutlineAndReparse() {
        viewModelScope.launch {
            val raw = _ui.value.outlineEditorText
            _ui.value = _ui.value.copy(isSyncing = true, showOutlineEditor = false)
            val report = libraryRepo.saveOutlineMarkdownAndResync(raw)
            _ui.value = _ui.value.copy(
                isSyncing = false,
                statusBanner = "大纲已更新并重解析: ${report.categoriesCount} 分类 / ${report.totalIndexed} 文档"
            )
        }
    }

    fun addCategory(name: String, description: String, space: LibrarySpace) {
        viewModelScope.launch {
            libraryRepo.addOrUpdateCategory(name, description, space)
            _ui.value = _ui.value.copy(statusBanner = "已添加分类大纲节点: $name")
        }
    }

    fun seedSamples() {
        viewModelScope.launch {
            val seeded = libraryRepo.seedBuiltInSamples()
            libraryRepo.writeBackOutlineFile()
            _ui.value = _ui.value.copy(statusBanner = "已生成 ${seeded.size} 份内置示例文档 (EPUB/MOBI/PDF)")
        }
    }

    fun updateMetadata(doc: DocumentItem) {
        viewModelScope.launch {
            libraryRepo.updateDocumentMetadata(doc)
            libraryRepo.writeBackOutlineFile()
            _ui.value = _ui.value.copy(statusBanner = "已更新元数据与分类大纲: ${doc.title}")
        }
    }

    fun moveSpace(docId: String, space: LibrarySpace) {
        viewModelScope.launch {
            libraryRepo.moveLibrarySpace(docId, space)
            libraryRepo.writeBackOutlineFile()
            _ui.value = _ui.value.copy(statusBanner = "已迁移至 ${space.label}")
        }
    }

    fun softDelete(docId: String) {
        viewModelScope.launch {
            libraryRepo.softDelete(docId)
            libraryRepo.writeBackOutlineFile()
            _ui.value = _ui.value.copy(statusBanner = "已移入回收站（可随时恢复）")
        }
    }

    fun restore(docId: String) {
        viewModelScope.launch {
            libraryRepo.restoreFromTrash(docId)
            libraryRepo.writeBackOutlineFile()
        }
    }

    fun purge(docId: String) {
        viewModelScope.launch {
            libraryRepo.purgeFromTrash(docId)
        }
    }
}
