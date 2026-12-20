package com.spotnote.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.spotnote.core.data.preferences.ThemeMode
import com.spotnote.core.domain.model.DocumentRecord
import com.spotnote.core.domain.model.LibraryFilter
import com.spotnote.core.domain.model.LibrarySort
import com.spotnote.core.domain.model.LibraryViewPrefs
import com.spotnote.core.domain.model.PageTemplate
import com.spotnote.ui.components.FlexIcons
import kotlinx.coroutines.launch
import java.io.File

private val WIDE_LAYOUT_MIN_WIDTH = 840.dp

/** Flexcil-style library: a left rail (a drawer on narrow screens) beside the Documents or Folders page. */
@Composable
fun LibraryScreen(
    documents: List<DocumentRecord>,
    prefs: LibraryViewPrefs,
    onSortChange: (LibrarySort) -> Unit,
    onFilterChange: (LibraryFilter) -> Unit,
    onListModeChange: (Boolean) -> Unit,
    coverFile: (documentId: String) -> File,
    onOpenDocument: (documentId: String) -> Unit,
    onToggleFavorite: (documentId: String) -> Unit,
    onSetFavorite: (documentIds: List<String>, isFavorite: Boolean) -> Unit,
    onImportPdf: () -> Unit,
    onBackup: () -> Unit,
    onRestore: () -> Unit,
    isBackupBusy: Boolean,
    onCreateNotebook: (title: String, template: PageTemplate) -> Unit,
    onRename: (documentId: String, name: String) -> Unit,
    onMoveToFolder: (documentId: String, folder: String) -> Unit,
    onDelete: (documentId: String) -> Unit,
    themeMode: ThemeMode,
    onThemeModeChange: (ThemeMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var page by rememberSaveable { mutableStateOf(LibraryPage.DOCUMENTS) }
    var selectedFolder by rememberSaveable { mutableStateOf("") }
    var isSelecting by rememberSaveable { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf(emptySet<String>()) }
    var dialog by remember { mutableStateOf<LibraryDialog?>(null) }

    val folders = remember(documents) { folderSummaries(documents) }
    val folderNames = remember(folders) { folders.map { it.name } }
    // Falls back to every folder when the last document leaves the selected one.
    val activeFolder = selectedFolder.takeIf { it in folderNames }.orEmpty()
    val visible = remember(documents, query, prefs, activeFolder) {
        selectDocuments(documents, query, prefs.filter, prefs.sort, activeFolder)
    }
    val selectedDocuments = remember(documents, selectedIds) { documents.filter { it.documentId in selectedIds } }
    fun endSelection() {
        isSelecting = false
        selectedIds = emptySet()
    }

    val actions = DocumentActions(
        coverFile = coverFile,
        onOpen = { onOpenDocument(it.documentId) },
        onToggleFavorite = { onToggleFavorite(it.documentId) },
        onRename = { dialog = LibraryDialog.Rename(it) },
        onMove = { dialog = LibraryDialog.Move(listOf(it)) },
        onRemove = { dialog = LibraryDialog.Remove(listOf(it)) },
    )
    val selection = SelectionState(
        isActive = isSelecting,
        selectedIds = selectedIds,
        onToggle = { id -> selectedIds = if (id in selectedIds) selectedIds - id else selectedIds + id },
        onStart = { id ->
            isSelecting = true
            selectedIds = setOf(id)
        },
    )

    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()

    @Composable
    fun Rail(closeDrawerOnNavigate: Boolean) {
        val close: () -> Unit = { if (closeDrawerOnNavigate) scope.launch { drawerState.close() } }
        LibraryRail(
            query = query,
            onQueryChange = {
                query = it
                if (it.isNotEmpty()) page = LibraryPage.DOCUMENTS
            },
            page = page,
            onPageChange = {
                page = it
                if (it == LibraryPage.FOLDERS) selectedFolder = ""
                endSelection()
                close()
            },
            documents = documents,
            coverFile = coverFile,
            onOpenDocument = onOpenDocument,
            onBackup = onBackup,
            onRestore = onRestore,
            isBackupBusy = isBackupBusy,
            themeMode = themeMode,
            onThemeModeChange = onThemeModeChange,
        )
    }

    @Composable
    fun Content(showMenuButton: Boolean) {
        Box(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize()) {
                LibraryTopBar(
                    page = page,
                    activeFolder = activeFolder,
                    prefs = prefs,
                    showMenuButton = showMenuButton,
                    onMenu = { scope.launch { drawerState.open() } },
                    onBackToFolders = {
                        selectedFolder = ""
                        page = LibraryPage.FOLDERS
                        endSelection()
                    },
                    onSortChange = onSortChange,
                    onFilterChange = onFilterChange,
                    onListModeChange = onListModeChange,
                    isSelecting = isSelecting,
                    selectedCount = selectedIds.size,
                    onStartSelecting = { isSelecting = true },
                    onSelectAll = { selectedIds = visible.map { it.documentId }.toSet() },
                    onEndSelecting = ::endSelection,
                )
                when {
                    documents.isEmpty() -> EmptyMessage(
                        title = "Your library is empty",
                        body = "Tap + to import a PDF to read and annotate, or create a notebook to write on blank, lined or grid pages.",
                    )
                    page == LibraryPage.FOLDERS && query.isBlank() ->
                        if (folders.isEmpty()) {
                            EmptyMessage("No folders yet", "Use “Move to folder” on a document to create one.")
                        } else {
                            FolderGrid(
                                folders = folders,
                                documents = documents,
                                coverFile = coverFile,
                                onOpenFolder = {
                                    selectedFolder = it
                                    page = LibraryPage.DOCUMENTS
                                },
                            )
                        }
                    visible.isEmpty() -> EmptyMessage(
                        title = "No matches",
                        body = if (query.isBlank()) "No documents match this filter." else "No document name contains “${query.trim()}”.",
                    )
                    prefs.isList -> DocumentList(visible, actions, selection)
                    else -> DocumentGrid(visible, actions, selection)
                }
            }
            if (isSelecting) {
                SelectionBar(
                    selected = selectedDocuments,
                    onFavourite = {
                        onSetFavorite(selectedDocuments.map { it.documentId }, !allFavourite(selectedDocuments))
                        endSelection()
                    },
                    onMove = { dialog = LibraryDialog.Move(selectedDocuments) },
                    onRemove = { dialog = LibraryDialog.Remove(selectedDocuments) },
                    onCancel = ::endSelection,
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            } else {
                AddFab(onImportPdf, onNewNotebook = { dialog = LibraryDialog.NewNotebook }, Modifier.align(Alignment.BottomEnd))
            }
        }
    }

    BoxWithConstraints(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        if (maxWidth >= WIDE_LAYOUT_MIN_WIDTH) {
            Row(Modifier.fillMaxSize()) {
                Surface(color = MaterialTheme.colorScheme.surface) { Rail(closeDrawerOnNavigate = false) }
                VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Box(Modifier.weight(1f).fillMaxHeight()) { Content(showMenuButton = false) }
            }
        } else {
            ModalNavigationDrawer(
                drawerState = drawerState,
                drawerContent = { ModalDrawerSheet(Modifier.width(RAIL_WIDTH)) { Rail(closeDrawerOnNavigate = true) } },
            ) { Content(showMenuButton = true) }
        }
    }

    val dismiss = { dialog = null }
    when (val current = dialog) {
        null -> Unit
        LibraryDialog.NewNotebook -> NewNotebookDialog(
            onCreate = { title, template ->
                dismiss()
                onCreateNotebook(title, template)
            },
            onDismiss = dismiss,
        )
        is LibraryDialog.Rename -> RenameDialog(
            document = current.document,
            onConfirm = {
                dismiss()
                onRename(current.document.documentId, it)
            },
            onDismiss = dismiss,
        )
        is LibraryDialog.Move -> MoveDialog(
            documents = current.documents,
            folders = folderNames,
            onConfirm = { folder ->
                dismiss()
                current.documents.forEach { onMoveToFolder(it.documentId, folder) }
                endSelection()
            },
            onDismiss = dismiss,
        )
        is LibraryDialog.Remove -> RemoveDialog(
            documents = current.documents,
            onConfirm = {
                dismiss()
                current.documents.forEach { onDelete(it.documentId) }
                endSelection()
            },
            onDismiss = dismiss,
        )
    }
}

private fun LibraryFilter.label() = when (this) {
    LibraryFilter.ALL -> "All"
    LibraryFilter.PDFS -> "PDFs"
    LibraryFilter.NOTEBOOKS -> "Notebooks"
    LibraryFilter.FAVORITES -> "Favourites"
}

private fun LibrarySort.label() = when (this) {
    LibrarySort.RECENT -> "Recent"
    LibrarySort.NAME -> "Name A–Z"
    LibrarySort.SIZE -> "Size"
}

@Composable
private fun LibraryTopBar(
    page: LibraryPage,
    activeFolder: String,
    prefs: LibraryViewPrefs,
    showMenuButton: Boolean,
    onMenu: () -> Unit,
    onBackToFolders: () -> Unit,
    onSortChange: (LibrarySort) -> Unit,
    onFilterChange: (LibraryFilter) -> Unit,
    onListModeChange: (Boolean) -> Unit,
    isSelecting: Boolean,
    selectedCount: Int,
    onStartSelecting: () -> Unit,
    onSelectAll: () -> Unit,
    onEndSelecting: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().height(60.dp).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (showMenuButton) BarIcon(FlexIcons.Menu, "Open menu", onMenu)
        if (isSelecting) {
            Text(
                text = if (selectedCount == 0) "Select items" else "$selectedCount selected",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(start = 8.dp).weight(1f),
            )
            TextButton(onClick = onSelectAll) { Text("Select all") }
            TextButton(onClick = onEndSelecting) { Text("Done") }
            return@Row
        }
        if (page == LibraryPage.DOCUMENTS && activeFolder.isNotEmpty()) {
            AssistChip(
                onClick = onBackToFolders,
                label = { Text("Folders") },
                leadingIcon = { Icon(FlexIcons.Back, contentDescription = null, Modifier.size(18.dp)) },
                modifier = Modifier.padding(start = 4.dp),
            )
        }
        Text(
            text = when {
                page == LibraryPage.FOLDERS -> "Folders"
                activeFolder.isNotEmpty() -> activeFolder
                else -> "Documents"
            },
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 8.dp).weight(1f),
        )
        if (page != LibraryPage.DOCUMENTS) return@Row
        var isFilterOpen by remember { mutableStateOf(false) }
        Box {
            AssistChip(
                onClick = { isFilterOpen = true },
                label = { Text(prefs.filter.label()) },
                trailingIcon = { Icon(FlexIcons.Chevron, contentDescription = null, Modifier.size(18.dp)) },
                modifier = Modifier.semantics { contentDescription = "Filter: ${prefs.filter.label()}" },
            )
            DropdownMenu(expanded = isFilterOpen, onDismissRequest = { isFilterOpen = false }) {
                LibraryFilter.entries.forEach { filter ->
                    CheckedItem(filter.label(), filter == prefs.filter) {
                        isFilterOpen = false
                        onFilterChange(filter)
                    }
                }
            }
        }
        var isSortOpen by remember { mutableStateOf(false) }
        Box {
            BarIcon(FlexIcons.Sort, "Sort: ${prefs.sort.label()}") { isSortOpen = true }
            DropdownMenu(expanded = isSortOpen, onDismissRequest = { isSortOpen = false }) {
                LibrarySort.entries.forEach { sort ->
                    CheckedItem(sort.label(), sort == prefs.sort) {
                        isSortOpen = false
                        onSortChange(sort)
                    }
                }
            }
        }
        BarIcon(
            icon = if (prefs.isList) FlexIcons.GridView else FlexIcons.ListView,
            description = if (prefs.isList) "Show as grid" else "Show as list",
            onClick = { onListModeChange(!prefs.isList) },
        )
        BarIcon(FlexIcons.SelectMode, "Select documents", onStartSelecting)
    }
}

@Composable
private fun CheckedItem(label: String, checked: Boolean, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(label) },
        trailingIcon = if (checked) {
            { Icon(FlexIcons.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp)) }
        } else {
            null
        },
        onClick = onClick,
    )
}

@Composable
private fun BarIcon(icon: ImageVector, description: String, onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(icon, contentDescription = description, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
private fun AddFab(onImportPdf: () -> Unit, onNewNotebook: () -> Unit, modifier: Modifier = Modifier) {
    var isOpen by remember { mutableStateOf(false) }
    Box(modifier.padding(24.dp)) {
        FloatingActionButton(onClick = { isOpen = true }) {
            Icon(FlexIcons.Add, contentDescription = "Add document", Modifier.size(26.dp))
        }
        DropdownMenu(expanded = isOpen, onDismissRequest = { isOpen = false }) {
            DropdownMenuItem(
                text = { Text("Import PDF") },
                leadingIcon = { Icon(FlexIcons.Pdf, contentDescription = null, Modifier.size(20.dp)) },
                onClick = {
                    isOpen = false
                    onImportPdf()
                },
            )
            DropdownMenuItem(
                text = { Text("New notebook") },
                leadingIcon = { Icon(FlexIcons.Notebook, contentDescription = null, Modifier.size(20.dp)) },
                onClick = {
                    isOpen = false
                    onNewNotebook()
                },
            )
        }
    }
}

@Composable
private fun SelectionBar(
    selected: List<DocumentRecord>,
    onFavourite: () -> Unit,
    onMove: () -> Unit,
    onRemove: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val enabled = selected.isNotEmpty()
    Surface(
        modifier = modifier.padding(16.dp),
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 3.dp,
        shadowElevation = 6.dp,
    ) {
        Row(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            val allFavourite = allFavourite(selected)
            BarAction(if (allFavourite) FlexIcons.Star else FlexIcons.StarFilled, if (allFavourite) "Unfavourite" else "Favourite", enabled, onFavourite)
            BarAction(FlexIcons.FolderMove, "Move", enabled, onMove)
            BarAction(FlexIcons.Delete, "Remove", enabled, onRemove, tint = MaterialTheme.colorScheme.error)
            BarAction(FlexIcons.Close, "Cancel", true, onCancel)
        }
    }
}

@Composable
private fun BarAction(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    tint: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurface,
) {
    TextButton(onClick = onClick, enabled = enabled) {
        Icon(icon, contentDescription = null, Modifier.size(20.dp), tint = if (enabled) tint else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f))
        Text(label, Modifier.padding(start = 6.dp), color = if (enabled) tint else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f))
    }
}
