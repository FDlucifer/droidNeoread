package xyz.lucifer11.neoread.ui.library

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import xyz.lucifer11.neoread.data.model.DocFormat
import xyz.lucifer11.neoread.data.model.DocumentItem
import xyz.lucifer11.neoread.data.model.LibrarySpace
import xyz.lucifer11.neoread.data.model.OutlineCategory
import xyz.lucifer11.neoread.data.model.ReadStatus
import xyz.lucifer11.neoread.data.model.StorageMode
import xyz.lucifer11.neoread.data.model.formatByteSize
import xyz.lucifer11.neoread.ui.theme.CyberBrandTitle
import xyz.lucifer11.neoread.ui.theme.CyberButton
import xyz.lucifer11.neoread.ui.theme.CyberColors
import xyz.lucifer11.neoread.ui.theme.CyberPanelCard
import xyz.lucifer11.neoread.ui.theme.CyberTextInput
import xyz.lucifer11.neoread.ui.theme.HexTagBadge
import xyz.lucifer11.neoread.ui.theme.LocalReaderPalette

@Composable
fun LibraryScreen(
    viewModel: LibraryViewModel,
    onOpenDocument: (String) -> Unit,
    onToggleNightMode: () -> Unit
) {
    val ui by viewModel.ui.collectAsState()
    val allDocs by viewModel.documents.collectAsState()
    val filteredDocs by viewModel.filteredDocuments.collectAsState()
    val categories by viewModel.categories.collectAsState()
    val trashDocs by viewModel.trash.collectAsState()
    val importProgress by viewModel.importProgress.collectAsState()
    val palette = LocalReaderPalette.current

    var showImportDialog by remember { mutableStateOf(false) }
    var editingDoc by remember { mutableStateOf<DocumentItem?>(null) }
    var showAddCategoryDialog by remember { mutableStateOf(false) }
    var pendingImportMode by remember { mutableStateOf(StorageMode.VAULT_COPY) }

    val openFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris: List<Uri> ->
        uris.forEach { uri ->
            viewModel.importDocumentUri(uri, pendingImportMode)
        }
    }

    val openOutlineLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) viewModel.importOutlineUri(uri)
    }

    val booksCount = remember(allDocs) { allDocs.count { it.librarySpace == LibrarySpace.BOOKS } }
    val papersCount = remember(allDocs) { allDocs.count { it.librarySpace == LibrarySpace.PAPERS } }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.panel.copy(alpha = 0.92f))
                    .border(1.dp, palette.border)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CyberBrandTitle(
                    title = "0xFD // NEOREAD",
                    subtitle = "B:$booksCount · P:$papersCount · CAT:${categories.size}",
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = { viewModel.syncVaultAndOutline(force = true) }, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Default.Refresh, contentDescription = "同步大纲", tint = palette.accentSoft, modifier = Modifier.size(20.dp))
                }
                IconButton(onClick = onToggleNightMode, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Default.DarkMode, contentDescription = "夜间模式", tint = palette.accentSoft, modifier = Modifier.size(20.dp))
                }
                IconButton(onClick = { viewModel.toggleTrash(true) }, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Default.DeleteOutline, contentDescription = "回收站", tint = palette.muted, modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.width(4.dp))
                CyberButton(
                    text = "+导入",
                    active = true,
                    compact = true,
                    onClick = { showImportDialog = true }
                )
            }

            // Dual-Library + Dynamic Outline Tab Switcher
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.panel)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                CyberButton(
                    text = "书库 ($booksCount)",
                    active = ui.activeTab == LibraryTabMode.BOOKS,
                    compact = true,
                    onClick = { viewModel.setTab(LibraryTabMode.BOOKS) },
                    modifier = Modifier.weight(1f)
                )
                CyberButton(
                    text = "文库 ($papersCount)",
                    active = ui.activeTab == LibraryTabMode.PAPERS,
                    compact = true,
                    onClick = { viewModel.setTab(LibraryTabMode.PAPERS) },
                    modifier = Modifier.weight(1f)
                )
                CyberButton(
                    text = "分类大纲 (${categories.size})",
                    active = ui.activeTab == LibraryTabMode.OUTLINE,
                    compact = true,
                    onClick = { viewModel.setTab(LibraryTabMode.OUTLINE) },
                    modifier = Modifier.weight(1f)
                )
            }

            // Streaming Import Progress Telemetry Bar
            importProgress?.let { prog ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(CyberColors.MenuActiveBg)
                        .border(1.dp, palette.accent)
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "${prog.phase}: ${prog.fileName}",
                            color = palette.accentSoft,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = if (prog.totalBytes > 0) {
                                "${formatByteSize(prog.bytesCopied)} / ${formatByteSize(prog.totalBytes)}"
                            } else {
                                formatByteSize(prog.bytesCopied)
                            },
                            color = palette.text,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    if (prog.totalBytes > 0) {
                        LinearProgressIndicator(
                            progress = { (prog.bytesCopied.toFloat() / prog.totalBytes.toFloat()).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth().height(3.dp),
                            color = palette.accent,
                            trackColor = palette.border
                        )
                    } else {
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth().height(3.dp),
                            color = palette.accent,
                            trackColor = palette.border
                        )
                    }
                }
            }

            // Status / Sync Banner
            if (ui.statusBanner.isNotBlank() || ui.isSyncing) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.card)
                        .border(1.dp, palette.border)
                        .clickable { viewModel.clearBanner() }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (ui.isSyncing) ">> SCANNING VAULT & PARSING README.md OUTLINE..." else ">> ${ui.statusBanner}",
                        color = palette.accentSoft,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // Search Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(Icons.Default.Search, contentDescription = null, tint = palette.muted, modifier = Modifier.size(18.dp))
                CyberTextInput(
                    value = ui.searchQuery,
                    onValueChange = viewModel::setSearch,
                    placeholder = "grep 标题 / 作者 / 分类 / arXiv / DOI ...",
                    modifier = Modifier.weight(1f)
                )
                if (ui.searchQuery.isNotEmpty()) {
                    CyberButton(text = "CLR", compact = true, onClick = { viewModel.setSearch("") })
                }
            }

            if (ui.activeTab == LibraryTabMode.OUTLINE) {
                OutlineTreeContent(
                    allDocs = allDocs,
                    categories = categories,
                    searchQuery = ui.searchQuery,
                    onOpenDocument = onOpenDocument,
                    onResync = { viewModel.syncVaultAndOutline(force = true) },
                    onEditRawOutline = { viewModel.openOutlineEditor() },
                    onImportOutline = { openOutlineLauncher.launch(arrayOf("text/markdown", "text/plain", "*/*")) },
                    onAddCategory = { showAddCategoryDialog = true }
                )
            } else {
                // Category & Format Filter Strip
                val space = if (ui.activeTab == LibraryTabMode.BOOKS) LibrarySpace.BOOKS else LibrarySpace.PAPERS
                val spaceCats = remember(categories, allDocs, space) {
                    val fromTable = categories.filter { it.librarySpace == space }.map { it.name }
                    val fromDocs = allDocs.filter { it.librarySpace == space }.mapNotNull { it.category.takeIf(String::isNotBlank) }
                    (fromTable + fromDocs).distinct()
                }

                if (spaceCats.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 10.dp, vertical = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        CyberButton(
                            text = "ALL",
                            active = ui.selectedCategory == null,
                            compact = true,
                            onClick = { viewModel.selectCategory(null) }
                        )
                        spaceCats.forEach { cat ->
                            CyberButton(
                                text = cat,
                                active = ui.selectedCategory == cat,
                                compact = true,
                                onClick = { viewModel.selectCategory(if (ui.selectedCategory == cat) null else cat) }
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(DocFormat.EPUB, DocFormat.PDF, DocFormat.MOBI, DocFormat.MARKDOWN, DocFormat.TXT).forEach { fmt ->
                        CyberButton(
                            text = fmt.label,
                            active = ui.selectedFormat == fmt,
                            compact = true,
                            onClick = { viewModel.selectFormat(fmt) }
                        )
                    }
                }

                if (filteredDocs.isEmpty()) {
                    EmptyVaultState(
                        onImportClick = { showImportDialog = true },
                        onSeedSamples = { viewModel.seedSamples() },
                        onRescanVault = { viewModel.syncVaultAndOutline(force = true) }
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 10.dp, end = 10.dp, top = 4.dp, bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(filteredDocs, key = { it.id }) { doc ->
                            DocumentCard(
                                doc = doc,
                                onOpen = { onOpenDocument(doc.id) },
                                onEdit = { editingDoc = doc },
                                onMoveSpace = {
                                    val next = if (doc.librarySpace == LibrarySpace.BOOKS) LibrarySpace.PAPERS else LibrarySpace.BOOKS
                                    viewModel.moveSpace(doc.id, next)
                                },
                                onDelete = { viewModel.softDelete(doc.id) }
                            )
                        }
                    }
                }
            }
        }
    }

    // Import Modal Dialog (Unlimited file size: Stream Copy vs Zero-Copy SAF + Sample docs)
    if (showImportDialog) {
        ImportModalDialog(
            onDismiss = { showImportDialog = false },
            onPickCopyToVault = {
                pendingImportMode = StorageMode.VAULT_COPY
                showImportDialog = false
                openFileLauncher.launch(arrayOf("*/*"))
            },
            onPickZeroCopySaf = {
                pendingImportMode = StorageMode.DIRECT_SAF_URI
                showImportDialog = false
                openFileLauncher.launch(arrayOf("*/*"))
            },
            onPickOutlineMd = {
                showImportDialog = false
                openOutlineLauncher.launch(arrayOf("text/markdown", "text/plain", "*/*"))
            },
            onRescanVault = {
                showImportDialog = false
                viewModel.syncVaultAndOutline(force = true)
            },
            onSeedSamples = {
                showImportDialog = false
                viewModel.seedSamples()
            }
        )
    }

    // Metadata & Category Editor Dialog
    editingDoc?.let { target ->
        DocumentMetadataDialog(
            doc = target,
            categories = categories,
            onDismiss = { editingDoc = null },
            onSave = { updated ->
                viewModel.updateMetadata(updated)
                editingDoc = null
            }
        )
    }

    // Dynamic Raw Markdown Outline Editor Dialog
    if (ui.showOutlineEditor) {
        OutlineRawEditorDialog(
            content = ui.outlineEditorText,
            onValueChange = viewModel::updateOutlineEditorText,
            onDismiss = viewModel::closeOutlineEditor,
            onSaveAndParse = viewModel::saveOutlineAndReparse
        )
    }

    // Add Category Node Dialog
    if (showAddCategoryDialog) {
        AddCategoryDialog(
            onDismiss = { showAddCategoryDialog = false },
            onCreate = { name, desc, space ->
                viewModel.addCategory(name, desc, space)
                showAddCategoryDialog = false
            }
        )
    }

    // Recycle Bin Dialog
    if (ui.showTrashDialog) {
        TrashBinDialog(
            trashDocs = trashDocs,
            onDismiss = { viewModel.toggleTrash(false) },
            onRestore = viewModel::restore,
            onPurge = viewModel::purge
        )
    }
}

@Composable
private fun OutlineTreeContent(
    allDocs: List<DocumentItem>,
    categories: List<OutlineCategory>,
    searchQuery: String,
    onOpenDocument: (String) -> Unit,
    onResync: () -> Unit,
    onEditRawOutline: () -> Unit,
    onImportOutline: () -> Unit,
    onAddCategory: () -> Unit
) {
    val palette = LocalReaderPalette.current
    val expanded = remember { mutableStateMapOf<String, Boolean>() }
    val q = searchQuery.trim().lowercase()

    Column(modifier = Modifier.fillMaxSize()) {
        // Dynamic Outline Toolbar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 10.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            CyberButton(text = "解析刷新大纲", active = true, compact = true, onClick = onResync)
            CyberButton(text = "编辑 README.md", compact = true, onClick = onEditRawOutline)
            CyberButton(text = "导入外部大纲", compact = true, onClick = onImportOutline)
            CyberButton(text = "+新建分类", compact = true, onClick = onAddCategory)
        }

        val spaces = listOf(LibrarySpace.BOOKS, LibrarySpace.PAPERS)
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 10.dp, end = 10.dp, top = 4.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            spaces.forEach { space ->
                val spaceDocs = allDocs.filter { it.librarySpace == space }.filter { doc ->
                    q.isEmpty() || doc.title.lowercase().contains(q) || doc.category.lowercase().contains(q)
                }
                val catOrderMap = categories.filter { it.librarySpace == space }.associate { it.name to it }
                val grouped = spaceDocs.groupBy { it.category.ifBlank { "未分类" } }
                val orderedCatNames = (categories.filter { it.librarySpace == space }.map { it.name } + grouped.keys)
                    .distinct()
                    .filter { name -> q.isEmpty() || grouped[name].orEmpty().isNotEmpty() || name.lowercase().contains(q) }

                item(key = "header_${space.name}") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(CyberColors.MenuActiveBg)
                            .border(1.dp, palette.accent)
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "## ${space.label}",
                            color = CyberColors.Brand,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            modifier = Modifier.weight(1f)
                        )
                        HexTagBadge(text = "${spaceDocs.size} DOCS")
                    }
                }

                items(orderedCatNames, key = { "${space.name}::$it" }) { catName ->
                    val catKey = "${space.name}::$catName"
                    val docsInCat = grouped[catName].orEmpty().sortedBy { it.outlineOrder }
                    val desc = catOrderMap[catName]?.description.orEmpty()
                        .ifBlank { docsInCat.firstOrNull { it.categoryDesc.isNotBlank() }?.categoryDesc.orEmpty() }
                    val isOpen = expanded[catKey] ?: (q.isNotEmpty() || docsInCat.size <= 6)

                    CyberPanelCard(
                        modifier = Modifier.fillMaxWidth(),
                        showPixelNotch = false
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { expanded[catKey] = !isOpen }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "### $catName",
                                        color = palette.accentSoft,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.sp
                                    )
                                    if (desc.isNotBlank()) {
                                        Text(
                                            text = desc,
                                            color = palette.muted,
                                            fontSize = 11.sp,
                                            maxLines = 2
                                        )
                                    }
                                }
                                HexTagBadge(text = "${docsInCat.size}")
                                Spacer(Modifier.width(6.dp))
                                Icon(
                                    imageVector = if (isOpen) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                    contentDescription = null,
                                    tint = palette.muted
                                )
                            }

                            if (isOpen && docsInCat.isNotEmpty()) {
                                HorizontalDivider(color = palette.border)
                                docsInCat.forEachIndexed { idx, doc ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { onOpenDocument(doc.id) }
                                            .padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = String.format(java.util.Locale.US, "0x%02X", idx + 1),
                                            color = palette.muted,
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 10.sp,
                                            modifier = Modifier.width(34.dp)
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = doc.title,
                                                color = palette.text,
                                                fontSize = 13.sp,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = "${doc.format.label} · ${doc.formattedSize}${if (doc.progressPercent > 0) " · ${doc.progressPercent}%" else ""}",
                                                color = palette.muted,
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = 10.sp
                                            )
                                        }
                                        HexTagBadge(
                                            text = doc.format.label,
                                            accent = formatBadgeColor(doc.format)
                                        )
                                    }
                                    if (idx < docsInCat.lastIndex) {
                                        HorizontalDivider(color = palette.border.copy(alpha = 0.45f))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DocumentCard(
    doc: DocumentItem,
    onOpen: () -> Unit,
    onEdit: () -> Unit,
    onMoveSpace: () -> Unit,
    onDelete: () -> Unit
) {
    val palette = LocalReaderPalette.current
    CyberPanelCard(
        modifier = Modifier.fillMaxWidth(),
        highlightTopEdge = doc.readStatus == ReadStatus.READING,
        showPixelNotch = true,
        onClick = onOpen
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        HexTagBadge(
                            text = doc.format.label,
                            accent = formatBadgeColor(doc.format)
                        )
                        HexTagBadge(text = doc.formattedSize, accent = palette.muted)
                        if (doc.category.isNotBlank()) {
                            HexTagBadge(text = doc.category.take(22), accent = palette.accentSoft)
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = doc.title,
                        color = if (palette.isDark) CyberColors.Brand else palette.text,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    val metaLine = buildList {
                        if (doc.author.isNotBlank()) add(doc.author)
                        if (doc.year.isNotBlank()) add(doc.year)
                        if (doc.venue.isNotBlank()) add(doc.venue)
                        if (doc.arxivId.isNotBlank()) add("arXiv:${doc.arxivId}")
                        if (doc.sha256Prefix.isNotBlank()) add("sha:${doc.sha256Prefix.take(8)}")
                    }.joinToString(" · ")
                    if (metaLine.isNotBlank()) {
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = metaLine,
                            color = palette.muted,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                LinearProgressIndicator(
                    progress = { (doc.progressPercent / 100f).coerceIn(0f, 1f) },
                    modifier = Modifier.weight(1f).height(3.dp),
                    color = palette.accent,
                    trackColor = palette.border
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "${doc.progressPercent}%",
                    color = palette.accentSoft,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp
                )
                Spacer(Modifier.width(8.dp))
                Icon(
                    Icons.Default.Edit,
                    contentDescription = "编辑元数据",
                    tint = palette.muted,
                    modifier = Modifier.size(18.dp).clickable(onClick = onEdit)
                )
                Spacer(Modifier.width(10.dp))
                Icon(
                    Icons.Default.SwapHoriz,
                    contentDescription = "切换书库/文库",
                    tint = palette.muted,
                    modifier = Modifier.size(18.dp).clickable(onClick = onMoveSpace)
                )
                Spacer(Modifier.width(10.dp))
                Icon(
                    Icons.Default.Delete,
                    contentDescription = "移入回收站",
                    tint = palette.muted,
                    modifier = Modifier.size(18.dp).clickable(onClick = onDelete)
                )
            }
        }
    }
}

private fun formatBadgeColor(format: DocFormat) = when (format) {
    DocFormat.PDF -> CyberColors.Red
    DocFormat.EPUB -> CyberColors.Info
    DocFormat.MOBI -> CyberColors.Warning
    DocFormat.MARKDOWN -> CyberColors.NumberLiteral
    DocFormat.TXT -> CyberColors.Success
    DocFormat.UNKNOWN -> CyberColors.Muted
}

@Composable
private fun EmptyVaultState(
    onImportClick: () -> Unit,
    onSeedSamples: () -> Unit,
    onRescanVault: () -> Unit
) {
    val palette = LocalReaderPalette.current
    Box(modifier = Modifier.fillMaxSize().padding(20.dp), contentAlignment = Alignment.Center) {
        CyberPanelCard(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "[ VAULT EMPTY // 0x00 ]",
                    color = palette.accentSoft,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "支持不限大小的 EPUB / PDF / MOBI / AZW3 / MD / TXT 本地导入、README.md 动态大纲解析与流式零内存溢出阅读。",
                    color = palette.muted,
                    fontSize = 12.sp
                )
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CyberButton(text = "+ 导入本地文档", active = true, onClick = onImportClick)
                    CyberButton(text = "加载示例文档", onClick = onSeedSamples)
                }
                Spacer(Modifier.height(8.dp))
                CyberButton(text = "扫描 Vault 目录与大纲", onClick = onRescanVault)
            }
        }
    }
}

@Composable
private fun ImportModalDialog(
    onDismiss: () -> Unit,
    onPickCopyToVault: () -> Unit,
    onPickZeroCopySaf: () -> Unit,
    onPickOutlineMd: () -> Unit,
    onRescanVault: () -> Unit,
    onSeedSamples: () -> Unit
) {
    val palette = LocalReaderPalette.current
    Dialog(onDismissRequest = onDismiss) {
        Surface(color = palette.panel, border = BorderStroke(1.dp, palette.accent)) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "0xFD // IMPORT STREAM (UNLIMITED SIZE)",
                    color = palette.accentSoft,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp
                )
                Text(
                    text = "采用 64KB 分块流式读取与魔数格式探测，文件大小无上限（支持数百 MB ~ 数 GB PDF/EPUB/MOBI）。",
                    color = palette.muted,
                    fontSize = 11.sp
                )
                CyberButton(
                    text = "1. 流式导入到本地 Vault (支持多选)",
                    active = true,
                    onClick = onPickCopyToVault,
                    modifier = Modifier.fillMaxWidth()
                )
                CyberButton(
                    text = "2. 零拷贝 SAF 直连导入 (超大 PDF 瞬开)",
                    onClick = onPickZeroCopySaf,
                    modifier = Modifier.fillMaxWidth()
                )
                HorizontalDivider(color = palette.border)
                CyberButton(
                    text = "3. 导入/更新分类大纲 (README.md / outline.md)",
                    onClick = onPickOutlineMd,
                    modifier = Modifier.fillMaxWidth()
                )
                CyberButton(
                    text = "4. 重新扫描 Vault 文件夹 & 解析大纲",
                    onClick = onRescanVault,
                    modifier = Modifier.fillMaxWidth()
                )
                CyberButton(
                    text = "5. 生成内置示例文档 (EPUB + MOBI + PDF)",
                    onClick = onSeedSamples,
                    modifier = Modifier.fillMaxWidth()
                )
                CyberButton(text = "取消", onClick = onDismiss, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun DocumentMetadataDialog(
    doc: DocumentItem,
    categories: List<OutlineCategory>,
    onDismiss: () -> Unit,
    onSave: (DocumentItem) -> Unit
) {
    val palette = LocalReaderPalette.current
    var title by remember { mutableStateOf(doc.title) }
    var author by remember { mutableStateOf(doc.author) }
    var category by remember { mutableStateOf(doc.category) }
    var space by remember { mutableStateOf(doc.librarySpace) }
    var year by remember { mutableStateOf(doc.year) }
    var venue by remember { mutableStateOf(doc.venue) }
    var arxivId by remember { mutableStateOf(doc.arxivId) }
    var doi by remember { mutableStateOf(doc.doi) }
    var tags by remember { mutableStateOf(doc.tags.joinToString(", ")) }

    Dialog(onDismissRequest = onDismiss) {
        Surface(color = palette.panel, border = BorderStroke(1.dp, palette.accent)) {
            Column(
                modifier = Modifier.padding(16.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "EDIT METADATA & OUTLINE NODE",
                    color = palette.accentSoft,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CyberButton(
                        text = "书库 BOOKS",
                        active = space == LibrarySpace.BOOKS,
                        compact = true,
                        onClick = { space = LibrarySpace.BOOKS },
                        modifier = Modifier.weight(1f)
                    )
                    CyberButton(
                        text = "文库 PAPERS",
                        active = space == LibrarySpace.PAPERS,
                        compact = true,
                        onClick = { space = LibrarySpace.PAPERS },
                        modifier = Modifier.weight(1f)
                    )
                }
                CyberTextInput(title, { title = it }, "标题 Title")
                CyberTextInput(author, { author = it }, "作者 Author")
                CyberTextInput(category, { category = it }, "大纲分类 Category (如: Linux 内核利用与加固)")
                if (categories.isNotEmpty()) {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        categories.filter { it.librarySpace == space }.take(10).forEach { c ->
                            CyberButton(text = c.name, compact = true, onClick = { category = c.name })
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    CyberTextInput(year, { year = it }, "年份 Year", modifier = Modifier.weight(1f))
                    CyberTextInput(venue, { venue = it }, "会议/期刊 Venue", modifier = Modifier.weight(1f))
                }
                CyberTextInput(arxivId, { arxivId = it }, "arXiv ID (如 2401.12345)")
                CyberTextInput(doi, { doi = it }, "DOI")
                CyberTextInput(tags, { tags = it }, "标签 Tags (逗号分隔)")

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CyberButton(
                        text = "保存并更新大纲",
                        active = true,
                        onClick = {
                            onSave(
                                doc.copy(
                                    title = title.trim().ifEmpty { doc.title },
                                    author = author.trim(),
                                    category = category.trim(),
                                    librarySpace = space,
                                    year = year.trim(),
                                    venue = venue.trim(),
                                    arxivId = arxivId.trim(),
                                    doi = doi.trim(),
                                    tags = tags.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                                )
                            )
                        },
                        modifier = Modifier.weight(1f)
                    )
                    CyberButton(text = "取消", onClick = onDismiss)
                }
            }
        }
    }
}

@Composable
private fun OutlineRawEditorDialog(
    content: String,
    onValueChange: (String) -> Unit,
    onDismiss: () -> Unit,
    onSaveAndParse: () -> Unit
) {
    val palette = LocalReaderPalette.current
    Dialog(onDismissRequest = onDismiss) {
        Surface(color = palette.panel, border = BorderStroke(1.dp, palette.accent)) {
            Column(modifier = Modifier.padding(14.dp)) {
                Text(
                    text = "DYNAMIC OUTLINE EDITOR // vault/README.md",
                    color = palette.accentSoft,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "语法：## 电子书 / ## 论文 · ### 分类名 · *说明* · - [标题](相对路径)",
                    color = palette.muted,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp
                )
                Spacer(Modifier.height(8.dp))
                CyberTextInput(
                    value = content,
                    onValueChange = onValueChange,
                    placeholder = "# 文档库入口大纲...",
                    singleLine = false,
                    minHeight = 320.dp,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CyberButton(
                        text = "保存并动态重解析",
                        active = true,
                        onClick = onSaveAndParse,
                        modifier = Modifier.weight(1f)
                    )
                    CyberButton(text = "关闭", onClick = onDismiss)
                }
            }
        }
    }
}

@Composable
private fun AddCategoryDialog(
    onDismiss: () -> Unit,
    onCreate: (String, String, LibrarySpace) -> Unit
) {
    val palette = LocalReaderPalette.current
    var name by remember { mutableStateOf("") }
    var desc by remember { mutableStateOf("") }
    var space by remember { mutableStateOf(LibrarySpace.BOOKS) }
    Dialog(onDismissRequest = onDismiss) {
        Surface(color = palette.panel, border = BorderStroke(1.dp, palette.accent)) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("NEW OUTLINE CATEGORY", color = palette.accentSoft, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    CyberButton("BOOKS", active = space == LibrarySpace.BOOKS, compact = true, onClick = { space = LibrarySpace.BOOKS }, modifier = Modifier.weight(1f))
                    CyberButton("PAPERS", active = space == LibrarySpace.PAPERS, compact = true, onClick = { space = LibrarySpace.PAPERS }, modifier = Modifier.weight(1f))
                }
                CyberTextInput(name, { name = it }, "分类名称 (如: 逆向与漏洞挖掘)")
                CyberTextInput(desc, { desc = it }, "分类说明 (可选)")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CyberButton("创建", active = true, onClick = { if (name.isNotBlank()) onCreate(name, desc, space) }, modifier = Modifier.weight(1f))
                    CyberButton("取消", onClick = onDismiss)
                }
            }
        }
    }
}

@Composable
private fun TrashBinDialog(
    trashDocs: List<DocumentItem>,
    onDismiss: () -> Unit,
    onRestore: (String) -> Unit,
    onPurge: (String) -> Unit
) {
    val palette = LocalReaderPalette.current
    Dialog(onDismissRequest = onDismiss) {
        Surface(color = palette.panel, border = BorderStroke(1.dp, palette.accent)) {
            Column(modifier = Modifier.padding(14.dp)) {
                Text("RECYCLE BIN (${trashDocs.size})", color = palette.accentSoft, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                Spacer(Modifier.height(8.dp))
                if (trashDocs.isEmpty()) {
                    Text("回收站为空。", color = palette.muted, fontSize = 12.sp)
                } else {
                    Column(
                        modifier = Modifier.height(260.dp).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        trashDocs.forEach { doc ->
                            Row(
                                modifier = Modifier.fillMaxWidth().background(palette.card).border(1.dp, palette.border).padding(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(doc.title, color = palette.text, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                IconButton(onClick = { onRestore(doc.id) }) {
                                    Icon(Icons.Default.Restore, contentDescription = "恢复", tint = CyberColors.Success)
                                }
                                IconButton(onClick = { onPurge(doc.id) }) {
                                    Icon(Icons.Default.Delete, contentDescription = "彻底删除", tint = CyberColors.Red)
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                CyberButton("关闭", onClick = onDismiss, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}
