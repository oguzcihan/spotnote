package com.flexnote.ui.state

import com.flexnote.core.data.preferences.ThemeMode
import android.app.Application
import android.net.Uri
import android.view.KeyEvent
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import android.content.Intent
import android.os.Process
import com.flexnote.FlexNoteApplication
import com.flexnote.MainActivity
import com.flexnote.core.data.backup.RestoreApplier
import com.flexnote.core.domain.backup.BackupRejectedException
import com.flexnote.core.data.preferences.ToolPreferences
import com.flexnote.core.data.preferences.ToolPreferencesRepository
import com.flexnote.core.domain.model.LibraryFilter
import com.flexnote.core.domain.model.LibrarySort
import com.flexnote.core.domain.model.PageLayout
import com.flexnote.core.domain.model.PageTint
import com.flexnote.core.domain.model.ScrollAxis
import com.flexnote.core.domain.model.ToolbarLayout
import com.flexnote.core.data.repository.NotebookRepository
import com.flexnote.core.domain.input.FountainPenSettings
import com.flexnote.core.domain.input.PenPreset
import com.flexnote.core.domain.input.PenType
import com.flexnote.core.domain.input.PointerPacket
import com.flexnote.core.domain.input.PremiumPenSettings
import com.flexnote.core.domain.input.RecentColors
import com.flexnote.core.domain.input.ShortcutEffect
import com.flexnote.core.domain.input.StylusShortcutConfig
import com.flexnote.core.domain.input.StylusShortcutResolver
import com.flexnote.core.domain.input.StylusTelemetrySnapshot
import com.flexnote.core.domain.layout.FloatingWindowFractions
import com.flexnote.core.domain.layout.NotesPresentation
import com.flexnote.core.domain.layout.SplitSide
import com.flexnote.core.domain.model.DocumentRecord
import com.flexnote.core.domain.model.DrawingTool
import com.flexnote.core.domain.model.ExcerptBacklink
import com.flexnote.core.domain.model.NoteBlock
import com.flexnote.core.domain.model.PageTemplate
import com.flexnote.core.domain.model.PdfPoint
import com.flexnote.core.domain.model.PdfRect
import com.flexnote.core.domain.model.StickyNote
import com.flexnote.core.domain.sticky.StickyTitle
import com.flexnote.core.pdf.SamplePdfGenerator
import com.flexnote.core.pdf.StickySheet
import com.flexnote.ui.ink.AnnotationPainter
import com.flexnote.ui.reader.worksOnPaper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.util.UUID
import kotlin.system.exitProcess

/**
 * Coordinates the document library and tabs, the two document panes, the shared toolbar, study
 * cards, export and stylus shortcuts. Work on a single document lives in [DocumentSession].
 */
class WorkspaceViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as FlexNoteApplication
    private val shortcutResolver = StylusShortcutResolver(
        configProvider = { _uiState.value.shortcutConfig },
    )

    private val _uiState = MutableStateFlow(WorkspaceUiState(themeMode = app.appearancePreferences.themeMode))
    val uiState: StateFlow<WorkspaceUiState> = _uiState.asStateFlow()

    /** Kept out of [uiState]: it changes with every pen packet and must not recompose the reader. */
    private val _telemetry = MutableStateFlow(StylusTelemetrySnapshot())
    val telemetry: StateFlow<StylusTelemetrySnapshot> = _telemetry.asStateFlow()

    private var lastNonEraserTool: DrawingTool = DrawingTool.PEN
    private var lastDistinctTool: DrawingTool = DrawingTool.HIGHLIGHTER

    /** Serializes database writes in edit order (the mutex is fair). */
    private val writeMutex = Mutex()
    private val openMutex = Mutex()
    private var savePreferencesJob: Job? = null

    private val sessionHost = object : SessionHost {
        override val app get() = this@WorkspaceViewModel.app
        override val scope get() = viewModelScope
        override val tools get() = _uiState.value
        override fun persist(write: suspend () -> Unit) = this@WorkspaceViewModel.persist(write = write)
        override suspend fun awaitWrites() = writeMutex.withLock { }
        override fun showStatus(message: String) = this@WorkspaceViewModel.showStatus(message)
    }

    /** The document being read. */
    val main = DocumentSession(
        sessionHost, app.pdfRendererEngine, app.pdfTextIndex,
        state = { _uiState.value.main },
        update = { change -> _uiState.update { it.copy(main = change(it.main)) } },
    )

    /** The note document beside it. Never holds the same document as [main]. */
    val notes = DocumentSession(
        sessionHost, app.notesRendererEngine, app.notesTextIndex,
        state = { _uiState.value.notes },
        update = { change -> _uiState.update { it.copy(notes = change(it.notes)) } },
    )

    /** The sticky note open on the document being read. */
    val stickies = StickyNoteSession(sessionHost, state = { _uiState.value }, update = { change -> _uiState.update(change) })

    private var openStickyJob: Job? = null

    fun session(pane: PaneId): DocumentSession = if (pane == PaneId.NOTES) notes else main

    private val focusedSession: DocumentSession get() = session(_uiState.value.focusedPane)

    init {
        viewModelScope.launch {
            app.toolPreferencesRepository.viewSettings.collect { v -> _uiState.update { it.copy(viewSettings = v) } }
        }
        viewModelScope.launch {
            app.toolPreferencesRepository.libraryViewPrefs.collect { p -> _uiState.update { it.copy(libraryPrefs = p) } }
        }
        // Rows imported before sizes were tracked: metadata queries only, so cheap on every start.
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { app.documentRepository.backfillMissingFileSizes(app.safDocumentManager) }
        }
        viewModelScope.launch {
            app.toolPreferencesRepository.toolbarLayout.collect { l -> _uiState.update { it.copy(toolbarLayout = l) } }
        }
        viewModelScope.launch {
            app.stylusPreferencesRepository.config.collect { config ->
                _uiState.update { it.copy(shortcutConfig = config) }
            }
        }
        viewModelScope.launch {
            val notebook = app.notebookRepository.getOrCreateDefaultNotebook(
                notebookId = NotebookRepository.DEFAULT_NOTEBOOK_ID,
                title = "Study Notes",
            )
            _uiState.update { it.copy(activeNotebookId = notebook.notebookId, notebookTitle = notebook.title) }
            app.notebookRepository.observeBlocks(notebook.notebookId).collect { blocks ->
                _uiState.update { it.copy(noteBlocks = blocks) }
            }
        }
        viewModelScope.launch { observeStickyNotes() }
        viewModelScope.launch {
            restoreSession()
            RestoreApplier.consumeResult(app)?.let(::showStatus)
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun observeStickyNotes() {
        _uiState.map { it.main.document?.documentId }.distinctUntilChanged()
            .flatMapLatest { id ->
                // Empty first: the notes of the previous document must not show on this one.
                if (id == null) flowOf(emptyList()) else app.stickyNoteRepository.observe(id).onStart { emit(emptyList()) }
            }
            .collect { list -> _uiState.update { it.copy(stickyNotes = list) } }
    }

    private suspend fun restoreSession() {
        _uiState.update { it.copy(isLoadingDocument = true) }
        val prefs = runCatching { app.toolPreferencesRepository.load() }.getOrDefault(ToolPreferences())
        val documents = app.documentRepository.observeDocuments().first()
        val tabs = prefs.openTabIds.filter { id -> documents.any { it.documentId == id } }
        _uiState.update {
            it.copy(
                documents = documents,
                openTabIds = tabs,
                pens = prefs.pens,
                activePenId = prefs.activePenId,
                shapeColorArgb = prefs.shapeColorArgb,
                shapeSizePt = prefs.shapeSizePt,
                highlighterColorArgb = prefs.highlighterColorArgb,
                highlighterSizePt = prefs.highlighterSizePt,
                recentColors = prefs.recentColors,
                eraserRadiusPt = prefs.eraserRadiusPt,
                isPartialEraser = prefs.isPartialEraser,
                isSplitViewEnabled = prefs.isSplitViewEnabled,
                splitSide = prefs.splitSide,
                notesPresentation = prefs.notesPresentation,
                floatingWindow = prefs.floatingWindow,
                stickyWidthDp = prefs.stickyWidthDp,
                stickyHeightDp = prefs.stickyHeightDp,
                notesMode = if (prefs.isNoteDocumentShown) NotesMode.DOCUMENT else NotesMode.CARDS,
            )
        }
        viewModelScope.launch {
            app.documentRepository.observeDocuments().collect { list ->
                fun DocumentPaneState.refreshed() =
                    copy(document = document?.let { open -> list.firstOrNull { it.documentId == open.documentId } ?: open })
                _uiState.update { it.copy(documents = list, main = it.main.refreshed(), notes = it.notes.refreshed()) }
            }
        }
        val lastRead = documents.firstOrNull { it.documentId == prefs.activeDocumentId && it.documentId in tabs }
            ?: documents.firstOrNull { it.documentId in tabs }
        when {
            lastRead != null -> openDocument(lastRead.documentId)
            documents.isEmpty() && !SamplePdfGenerator.exists(app) -> openDocumentAsync("Could not open the sample") {
                val sample = SamplePdfGenerator.ensureSamplePdf(app)
                openInMainPane(Uri.fromFile(sample), "FlexNote Study Guide.pdf")
            }
            else -> _uiState.update { it.copy(isLibraryOpen = true, isLoadingDocument = false) }
        }
    }

    // --- Library & tabs ---

    fun openSafDocument(uri: Uri) = openDocumentAsync("Could not open PDF") {
        app.safDocumentManager.takePersistableReadPermission(uri)
        val name = withContext(Dispatchers.IO) { app.safDocumentManager.resolveDisplayName(uri) }
        openInMainPane(uri, name)
    }

    fun openDocument(documentId: String) {
        if (_uiState.value.activeDocument?.documentId == documentId) {
            _uiState.update { it.copy(isLibraryOpen = false) }
            return
        }
        openDocumentAsync("Could not open document") {
            val record = requireNotNull(app.documentRepository.getDocument(documentId)) { "it is no longer in the library" }
            openInMainPane(Uri.parse(record.uriString), record.displayName)
        }
    }

    fun createNotebook(title: String, template: PageTemplate) = openDocumentAsync("Could not create notebook") {
        openInMainPane(createNotebookFile(template), notebookTitle(title), isNotebook = true)
    }

    private suspend fun createNotebookFile(template: PageTemplate): Uri {
        val file = File(app.filesDir, "$NOTEBOOK_DIR/${UUID.randomUUID()}.pdf")
        app.notebookPdfGenerator.create(file, template, pageCount = NEW_NOTEBOOK_PAGES)
        return Uri.fromFile(file)
    }

    private fun notebookTitle(title: String) = title.trim().ifEmpty { "Untitled notebook" }

    fun addNotebookPage(pane: PaneId) = openDocumentAsync("Could not add page") { session(pane).addNotebookPage() }

    fun openLibrary() {
        closeSticky()
        main.onPaneHidden()
        notes.onPaneHidden()
        _uiState.update { it.copy(isLibraryOpen = true, isFullscreen = false, isChoosingNoteDocument = false) }
    }

    fun closeTab(documentId: String) {
        val state = _uiState.value
        val index = state.openTabIds.indexOf(documentId)
        val remaining = state.openTabIds - documentId
        _uiState.update { it.copy(openTabIds = remaining) }
        savePreferences()
        if (state.activeDocument?.documentId != documentId) return
        closeSticky()
        val next = remaining.getOrNull(index.coerceAtMost(remaining.lastIndex))
        if (next != null) {
            openDocument(next)
        } else {
            main.close()
            notes.close()
            _uiState.update { it.copy(isLibraryOpen = true, isChoosingNoteDocument = false) }
        }
    }

    fun renameDocument(documentId: String, name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch { app.documentRepository.rename(documentId, trimmed) }
    }

    fun toggleFavorite(documentId: String) {
        val current = _uiState.value.documents.firstOrNull { it.documentId == documentId } ?: return
        setFavorites(listOf(documentId), !current.isFavorite)
    }

    fun setFavorites(documentIds: List<String>, isFavorite: Boolean) {
        viewModelScope.launch { documentIds.forEach { app.documentRepository.setFavorite(it, isFavorite) } }
    }

    fun setLibrarySort(v: LibrarySort) = persistToolPref { setLibrarySort(v) }
    fun setLibraryFilter(v: LibraryFilter) = persistToolPref { setLibraryFilter(v) }
    fun setLibraryListMode(v: Boolean) = persistToolPref { setLibraryListMode(v) }

    fun moveDocumentToFolder(documentId: String, folder: String) {
        viewModelScope.launch { app.documentRepository.moveToFolder(documentId, folder.trim()) }
    }

    /** Removes the entry and its annotations. Only files created by the app are deleted from disk. */
    fun deleteDocument(documentId: String) {
        val record = _uiState.value.documents.firstOrNull { it.documentId == documentId } ?: return
        val wasInLibrary = _uiState.value.isLibraryOpen
        stickies.onDocumentDeleted(documentId)
        closeTab(documentId)
        if (notes.document?.documentId == documentId) notes.close()
        if (wasInLibrary) _uiState.update { it.copy(isLibraryOpen = true) }
        // Not while another document is being opened: that would write back the links just read.
        persist(lock = openMutex) {
            if (notes.document?.documentId == documentId) notes.close()
            app.documentRepository.deleteDocument(documentId)
            withContext(Dispatchers.IO) {
                coverFile(documentId).delete()
                if (record.isNotebook) Uri.parse(record.uriString).path?.let { File(it).delete() }
            }
        }
    }

    fun coverFile(documentId: String): File = app.coverFile(documentId)

    private fun openDocumentAsync(errorPrefix: String, block: suspend () -> Unit): Job = viewModelScope.launch {
        openMutex.withLock {
            _uiState.update { it.copy(isLoadingDocument = true, statusMessage = null) }
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isLibraryOpen = it.isLibraryOpen || it.activeDocument == null,
                        statusMessage = "$errorPrefix: ${e.message}",
                    )
                }
            } finally {
                _uiState.update { it.copy(isLoadingDocument = false) }
            }
        }
    }

    private suspend fun openInMainPane(uri: Uri, displayName: String, isNotebook: Boolean = false) {
        closeSticky()
        val docId = app.resolveDocumentId(uri)
        if (notes.document?.documentId == docId) notes.close()
        try {
            main.open(uri, displayName, isNotebook)
            // A note of the previous document may have been opened while this one was loading.
            if (_uiState.value.openSticky?.note?.documentId != docId) closeSticky()
            _uiState.update {
                it.copy(
                    isLibraryOpen = false,
                    openTabIds = if (docId in it.openTabIds) it.openTabIds else (it.openTabIds + docId).takeLast(MAX_TABS),
                    lastTouchedPane = PaneId.MAIN,
                    isChoosingNoteDocument = false,
                )
            }
            savePreferences()
            viewModelScope.launch(Dispatchers.IO) {
                runCatching { app.documentRepository.refreshFileSize(docId, uri, app.safDocumentManager) }
            }
        } finally {
            syncNoteDocument()
        }
    }

    // --- Note document beside the main one ---

    /** Opens the note document remembered by the main document, or closes the one of another. */
    private fun syncNoteDocument() {
        val state = _uiState.value
        val wanted = state.activeDocument?.linkedNoteId
        val isOpen = notes.document?.documentId == wanted
        if (!isOpen) notes.close()
        if (isOpen || wanted == null || !state.isSplitViewEnabled || state.notesMode != NotesMode.DOCUMENT) return
        openDocumentAsync("Could not open the note document") {
            // Anything may have changed while waiting for the document lock.
            val owner = main.document?.takeIf { it.linkedNoteId == wanted } ?: return@openDocumentAsync
            if (notes.document?.documentId == wanted) return@openDocumentAsync
            val record = app.documentRepository.getDocument(wanted)
            if (record == null) linkNoteDocument(owner.documentId, null) else notes.open(Uri.parse(record.uriString), record.displayName)
        }
    }

    /** A document can not be its own note: it must never be open in both panes. */
    private val DocumentRecord.linkedNoteId: String? get() = noteDocumentId?.takeIf { it != documentId }

    fun createNoteDocument(title: String, template: PageTemplate) = openDocumentAsync("Could not create the note document") {
        val owner = main.document ?: return@openDocumentAsync
        notes.open(createNotebookFile(template), notebookTitle(title), isNotebook = true, folderName = owner.folderName)
        linkNoteDocument(owner.documentId, notes.document?.documentId)
        focusPane(PaneId.NOTES)
    }

    fun attachNoteDocument(noteDocumentId: String) = openDocumentAsync("Could not open the note document") {
        val owner = main.document?.takeIf { it.documentId != noteDocumentId } ?: return@openDocumentAsync
        if (notes.document?.documentId != noteDocumentId) {
            val record = requireNotNull(app.documentRepository.getDocument(noteDocumentId)) { "it is no longer in the library" }
            notes.open(Uri.parse(record.uriString), record.displayName)
        }
        linkNoteDocument(owner.documentId, noteDocumentId)
        focusPane(PaneId.NOTES)
    }

    /** Forgets the note document of the main document. The notebook stays in the library. */
    fun detachNoteDocument() = openDocumentAsync("Could not detach the note document") {
        val owner = main.document ?: return@openDocumentAsync
        notes.close()
        linkNoteDocument(owner.documentId, null)
    }

    private suspend fun linkNoteDocument(ownerId: String, noteDocumentId: String?) {
        app.documentRepository.setNoteDocument(ownerId, noteDocumentId)
        _uiState.update { state ->
            val document = state.main.document?.let { if (it.documentId == ownerId) it.copy(noteDocumentId = noteDocumentId) else it }
            state.copy(main = state.main.copy(document = document), isChoosingNoteDocument = false)
        }
    }

    fun setChoosingNoteDocument(choosing: Boolean) {
        _uiState.update { it.copy(isChoosingNoteDocument = choosing) }
        onNotesPaneVisibilityChanged()
    }

    fun setNotesMode(mode: NotesMode) {
        _uiState.update { it.copy(notesMode = mode, isChoosingNoteDocument = false) }
        savePreferences()
        onNotesPaneVisibilityChanged()
    }

    private fun onNotesPaneVisibilityChanged() {
        if (!_uiState.value.isNoteDocumentVisible) notes.onPaneHidden()
        syncNoteDocument()
    }

    /** Called on every touch, so undo, bookmark and search follow the pane in use. */
    fun focusPane(pane: PaneId) {
        _uiState.update {
            if (it.lastTouchedPane == pane && !it.isStickyFocused) it else it.copy(lastTouchedPane = pane, isStickyFocused = false)
        }
    }

    // --- Actions on the pane touched last ---

    private val isStickyInUse: Boolean get() = _uiState.value.run { isStickyFocused && openSticky != null }

    fun undo() = if (isStickyInUse) stickies.undo() else focusedSession.undo()

    fun redo() = if (isStickyInUse) stickies.redo() else focusedSession.redo()

    fun toggleBookmark() = focusedSession.toggleBookmark()

    // Study tape acts on the pane touched last.
    fun hideAllTapes() = focusedSession.hideAllTapes()

    fun revealAllTapes() = focusedSession.revealAllTapes()

    fun startTapeStudy() = focusedSession.startTapeStudy()

    fun showSidePanel(tab: SidePanelTab?) = focusedSession.showSidePanel(tab)

    fun openSearch() {
        focusedSession.openSearch()
        _uiState.update { it.copy(isFullscreen = false) }
    }

    fun openPageField() {
        focusedSession.openPageField()
        _uiState.update { it.copy(isFullscreen = false) }
    }

    fun closeSearch() = focusedSession.closeSearch()

    fun clearSelections() {
        main.clearSelections()
        notes.clearSelections()
        stickies.onLassoSelected(emptySet())
    }

    fun setFullscreen(enabled: Boolean) {
        _uiState.update { it.copy(isFullscreen = enabled) }
    }

    // --- Tools ---

    fun setActiveTool(tool: DrawingTool) {
        applyTool(tool)
        shortcutResolver.syncActiveTool(tool)
    }

    /** Single path for every tool change so quick toggles always know the previous tool. */
    private fun applyTool(tool: DrawingTool) {
        val current = _uiState.value.activeTool
        if (tool == current) return
        if (current != DrawingTool.ERASER) {
            lastDistinctTool = current
            lastNonEraserTool = current
        }
        if (tool != DrawingTool.ERASER) lastNonEraserTool = tool
        clearSelections()
        _uiState.update { it.copy(activeTool = tool) }
        main.prepareTextSelection()
        notes.prepareTextSelection()
    }

    fun toggleEraserQuick() {
        setActiveTool(if (_uiState.value.activeTool == DrawingTool.ERASER) lastNonEraserTool else DrawingTool.ERASER)
    }

    fun switchToLastTool() {
        setActiveTool(if (lastDistinctTool != _uiState.value.activeTool) lastDistinctTool else lastNonEraserTool)
    }

    /** Colors the tool in use, or the pen when the active tool has no color. */
    fun setToolColor(colorArgb: Int) {
        _uiState.update {
            val recent = RecentColors.push(it.recentColors, colorArgb)
            when (it.activeTool) {
                DrawingTool.HIGHLIGHTER -> it.copy(highlighterColorArgb = colorArgb, recentColors = recent)
                DrawingTool.SHAPE, DrawingTool.TEXT_BOX -> it.copy(shapeColorArgb = colorArgb, recentColors = recent)
                else -> it.withActivePen { pen -> pen.copy(colorArgb = colorArgb) }.copy(recentColors = recent)
            }
        }
        savePreferences()
    }

    fun setToolSize(sizePt: Float) {
        _uiState.update {
            when (it.activeTool) {
                DrawingTool.HIGHLIGHTER -> it.copy(highlighterSizePt = sizePt)
                DrawingTool.ERASER -> it.copy(eraserRadiusPt = sizePt)
                DrawingTool.SHAPE, DrawingTool.TEXT_BOX -> it.copy(shapeSizePt = sizePt)
                else -> it.withActivePen { pen -> pen.copy(sizePt = sizePt) }
            }
        }
        savePreferences()
    }

    /** Thickness of the active tool, changed from the pen body. */
    private fun stepToolSize(direction: Int) {
        val state = _uiState.value
        val (size, range) = when (state.activeTool) {
            DrawingTool.HIGHLIGHTER -> state.highlighterSizePt to WorkspaceUiState.HIGHLIGHTER_SIZES
            DrawingTool.ERASER -> state.eraserRadiusPt to WorkspaceUiState.ERASER_SIZES
            DrawingTool.SHAPE, DrawingTool.TEXT_BOX -> state.shapeSizePt to WorkspaceUiState.PEN_SIZES
            else -> state.activePen.sizePt to WorkspaceUiState.PEN_SIZES
        }
        val next = (if (direction > 0) size * SIZE_STEP else size / SIZE_STEP).coerceIn(range)
        setToolSize(next)
        showStatus("Size %.1f pt".format(next))
    }

    private fun WorkspaceUiState.withActivePen(change: (PenPreset) -> PenPreset): WorkspaceUiState {
        val active = activePen.id
        return copy(pens = pens.map { if (it.id == active) change(it) else it })
    }

    /** Takes a pen from the pen case, also while another tool is in use. */
    fun selectPen(penId: String) {
        if (_uiState.value.pens.none { it.id == penId }) return
        _uiState.update { it.copy(activePenId = penId) }
        setActiveTool(DrawingTool.PEN)
        savePreferences()
    }

    /** Adds a pen that starts with the look of the current one, and takes it. */
    fun addPen(type: PenType) {
        val state = _uiState.value
        if (state.pens.size >= PenPreset.MAX_PENS) return
        val pen = state.activePen.copy(id = UUID.randomUUID().toString(), type = type)
        _uiState.update { it.copy(pens = it.pens + pen) }
        selectPen(pen.id)
    }

    /** The last pen always stays. */
    fun removePen(penId: String) {
        _uiState.update { state ->
            val index = state.pens.indexOfFirst { it.id == penId }
            if (index < 0 || state.pens.size == 1) return@update state
            val remaining = state.pens.filterNot { it.id == penId }
            val active = if (state.activePen.id == penId) remaining[index.coerceAtMost(remaining.lastIndex)].id else state.activePenId
            state.copy(pens = remaining, activePenId = active)
        }
        savePreferences()
    }

    /** Changes the pen in hand: type, line style, straight line, stabilization. The id never changes. */
    fun updateActivePen(change: (PenPreset) -> PenPreset) {
        _uiState.update { it.withActivePen { pen -> change(pen).copy(id = pen.id) } }
        savePreferences()
    }

    fun setPremiumPen(settings: PremiumPenSettings) {
        _uiState.update { it.withActivePen { pen -> pen.copy(premium = settings) } }
        savePreferences()
    }

    fun setFountainPen(settings: FountainPenSettings) {
        _uiState.update { it.withActivePen { pen -> pen.copy(fountain = settings) } }
        savePreferences()
    }

    private fun persistToolPref(block: suspend ToolPreferencesRepository.() -> Unit) {
        viewModelScope.launch { app.toolPreferencesRepository.block() }
    }

    fun setScrollAxis(v: ScrollAxis) = persistToolPref { setScrollAxis(v) }
    fun setPageLayout(v: PageLayout) = persistToolPref { setPageLayout(v) }
    fun setCoverAlone(v: Boolean) = persistToolPref { setCoverAlone(v) }
    fun setPageTint(v: PageTint) = persistToolPref { setPageTint(v) }
    fun setPressureWidth(v: Boolean) = persistToolPref { setPressureWidth(v) }
    fun setHoldToSnap(v: Boolean) = persistToolPref { setHoldToSnap(v) }
    fun setTapeAnswerPopup(v: Boolean) = persistToolPref { setTapeAnswerPopup(v) }

    fun setToolbarTools(tools: List<DrawingTool>) {
        val normalized = ToolbarLayout.decode(ToolbarLayout.encode(tools))
        _uiState.update { it.copy(toolbarLayout = it.toolbarLayout.copy(tools = normalized)) }
        persistToolPref { setToolbarTools(normalized) }
    }

    fun setToolbarPenSlots(slots: Int) {
        val clamped = ToolbarLayout.clampPenSlots(slots)
        _uiState.update { it.copy(toolbarLayout = it.toolbarLayout.copy(penSlots = clamped)) }
        persistToolPref { setToolbarPenSlots(clamped) }
    }

    fun setViewSettingsOpen(open: Boolean) = _uiState.update { it.copy(isViewSettingsOpen = open) }

    fun setThemeMode(mode: ThemeMode) {
        app.appearancePreferences.themeMode = mode
        _uiState.update { it.copy(themeMode = mode) }
    }

    fun setPartialEraser(enabled: Boolean) {
        _uiState.update { it.copy(isPartialEraser = enabled) }
        savePreferences()
    }

    private fun savePreferences() {
        savePreferencesJob?.cancel()
        savePreferencesJob = app.applicationScope.launch {
            delay(PREFERENCES_DEBOUNCE_MS)
            val s = _uiState.value
            runCatching {
                app.toolPreferencesRepository.save(
                    ToolPreferences(
                        pens = s.pens,
                        activePenId = s.activePenId,
                        shapeColorArgb = s.shapeColorArgb,
                        shapeSizePt = s.shapeSizePt,
                        highlighterColorArgb = s.highlighterColorArgb,
                        highlighterSizePt = s.highlighterSizePt,
                        recentColors = s.recentColors,
                        eraserRadiusPt = s.eraserRadiusPt,
                        isPartialEraser = s.isPartialEraser,
                        openTabIds = s.openTabIds,
                        activeDocumentId = s.activeDocument?.documentId,
                        isSplitViewEnabled = s.isSplitViewEnabled,
                        splitSide = s.splitSide,
                        notesPresentation = s.notesPresentation,
                        floatingWindow = s.floatingWindow,
                        isNoteDocumentShown = s.notesMode == NotesMode.DOCUMENT,
                        stickyWidthDp = s.stickyWidthDp,
                        stickyHeightDp = s.stickyHeightDp,
                    ),
                )
            }
        }
    }

    /**
     * Writes outlive the activity, so the last stroke before leaving the app is never lost.
     * [lock] is taken first when the write must not overlap other work.
     */
    private fun persist(lock: Mutex? = null, write: suspend () -> Unit) {
        app.applicationScope.launch {
            lock?.lock()
            try {
                writeMutex.withLock { write() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(statusMessage = "Could not save changes: ${e.message}") }
            } finally {
                lock?.unlock()
            }
        }
    }

    fun sendSelectionToNotes(pane: PaneId) {
        val source = _uiState.value.pane(pane)
        val active = source.textSelection ?: return
        clearSelections()
        revealCards()
        addNoteBlock(active.selection.text, active.pageIndex, boundsOf(active.selection.lineRects), doc = source.document)
    }

    private fun boundsOf(rects: List<PdfRect>) = PdfRect(
        rects.minOf { it.leftPt }, rects.minOf { it.topPt }, rects.maxOf { it.rightPt }, rects.maxOf { it.bottomPt },
    )

    // --- Sticky notes ---

    /** An area framed with Clip. Beside the document being read it can also become a sticky note. */
    fun onClipFramed(pane: PaneId, pageIndex: Int, rectPt: PdfRect) {
        if (pane == PaneId.MAIN) main.onClipFramed(pageIndex, rectPt) else captureExcerpt(pane, pageIndex, rectPt)
    }

    fun dismissClip() = main.clearSelections()

    fun clipToCards() {
        val clip = _uiState.value.main.pendingClip ?: return
        dismissClip()
        captureExcerpt(PaneId.MAIN, clip.pageIndex, clip.rectPt)
    }

    /** Opens at once under the name of the page; the printed text names the note when it has been read. */
    fun clipToSticky() {
        val clip = _uiState.value.main.pendingClip ?: return
        val doc = main.document ?: return
        createSticky(doc, clip.pageIndex, clip.rectPt, partText = null)
        val stickyId = _uiState.value.openSticky?.note?.stickyId ?: return
        viewModelScope.launch {
            val words = try {
                app.pdfTextIndex.pageWords(doc.documentId, clip.pageIndex) { openSource(doc) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                return@launch
            }
            stickies.suggestTitle(stickyId, StickyTitle.partText(words, clip.rectPt))
        }
    }

    fun selectionToSticky() {
        val active = _uiState.value.main.textSelection ?: return
        val doc = main.document ?: return
        createSticky(doc, active.pageIndex, boundsOf(active.selection.lineRects), active.selection.text)
    }

    private fun createSticky(doc: DocumentRecord, pageIndex: Int, partRect: PdfRect, partText: String?) {
        openStickyJob?.cancel()
        clearSelections()
        stickies.create(doc.documentId, pageIndex, partRect, partText)
        takePenForSticky()
    }

    /** The note is for writing: a tool that only works on printed pages gives way to the pen. */
    private fun takePenForSticky() {
        if (!_uiState.value.activeTool.worksOnPaper) setActiveTool(DrawingTool.PEN)
    }

    fun openSticky(stickyId: String, goToPart: Boolean) {
        openStickyJob?.cancel()
        if (goToPart) _uiState.value.stickyNotes.firstOrNull { it.stickyId == stickyId }?.let(::goToPartOf)
        if (_uiState.value.openSticky?.note?.stickyId == stickyId) {
            focusSticky()
            return
        }
        openStickyJob = viewModelScope.launch {
            stickies.open(stickyId)
            if (_uiState.value.openSticky?.note?.stickyId == stickyId) takePenForSticky()
        }
    }

    fun closeSticky() {
        openStickyJob?.cancel()
        stickies.close()
    }

    /** Called on every touch of the note, like [focusPane] for the panes. */
    fun focusSticky() {
        _uiState.update { if (it.isStickyFocused || it.openSticky == null) it else it.copy(isStickyFocused = true) }
    }

    fun moveStickyMarker(stickyId: String, centre: PdfPoint) = stickies.moveMarker(stickyId, centre)

    fun goToStickyPart() {
        _uiState.value.openSticky?.let { goToPartOf(it.note) }
    }

    private fun goToPartOf(note: StickyNote) = main.jumpToPage(note.pageIndex, note.partRect, zoomToRect = false)

    fun setStickySize(widthDp: Float, heightDp: Float) {
        _uiState.update {
            it.copy(
                stickyWidthDp = widthDp.coerceAtLeast(WorkspaceUiState.STICKY_MIN_WIDTH_DP),
                stickyHeightDp = heightDp.coerceAtLeast(WorkspaceUiState.STICKY_MIN_HEIGHT_DP),
            )
        }
        savePreferences()
    }

    /** Opens the cards for a new clip, but never replaces a note document that is being written in. */
    private fun revealCards() {
        if (!_uiState.value.isSplitViewEnabled) {
            _uiState.update { it.copy(isSplitViewEnabled = true, notesMode = NotesMode.CARDS) }
            savePreferences()
        } else if (_uiState.value.notesMode == NotesMode.DOCUMENT) {
            showStatus("Added to Cards")
        }
    }

    private fun openSource(doc: DocumentRecord): InputStream =
        app.safDocumentManager.openInputStream(Uri.parse(doc.uriString))

    // --- Split-View Study Notebook & Excerpt Backlinks ---

    fun toggleSplitView() {
        _uiState.update { it.copy(isSplitViewEnabled = !it.isSplitViewEnabled, isChoosingNoteDocument = false) }
        savePreferences()
        onNotesPaneVisibilityChanged()
    }

    /**
     * Shows the dropped tab on [side]. Another document opens there and stays paired with the main
     * one; dropping the main document itself only moves it to that side.
     */
    fun dropTab(documentId: String, side: SplitSide) {
        val isMain = documentId == main.document?.documentId
        _uiState.update {
            it.copy(
                isSplitViewEnabled = true,
                notesPresentation = NotesPresentation.DOCKED,
                splitSide = if (isMain) side.opposite else side,
                splitRatio = if (it.isSplitViewEnabled) it.splitRatio else EVEN_SPLIT,
                notesMode = if (isMain) it.notesMode else NotesMode.DOCUMENT,
                isChoosingNoteDocument = false,
            )
        }
        savePreferences()
        if (isMain || documentId == notes.document?.documentId) onNotesPaneVisibilityChanged() else attachNoteDocument(documentId)
    }

    /** Reported by the workspace; narrow workspaces show floating notes docked. */
    fun setWorkspaceWidthDp(widthDp: Float) {
        _uiState.update { if (it.workspaceWidthDp == widthDp) it else it.copy(workspaceWidthDp = widthDp) }
    }

    /** Remembers how the notes are shown. Floating is refused where the workspace is too narrow. */
    fun setNotesPresentation(presentation: NotesPresentation) {
        if (presentation == NotesPresentation.FLOATING && !_uiState.value.canFloatNotes) return
        _uiState.update { it.copy(notesPresentation = presentation, isChoosingNoteDocument = false) }
        savePreferences()
    }

    /**
     * The top-bar buttons: each opens the notes in its own presentation (floating quick notes or the
     * docked split), switches an open pane over to it, or closes the notes when already shown that way.
     */
    fun toggleNotes(presentation: NotesPresentation) {
        val state = _uiState.value
        val target = if (presentation == NotesPresentation.FLOATING && !state.canFloatNotes) NotesPresentation.DOCKED else presentation
        if (state.isSplitViewEnabled && state.effectiveNotesPresentation == target) {
            toggleSplitView()
            return
        }
        // Quick notes are a notebook page over the document (Flexcil-style), never the study cards.
        val mode = if (presentation == NotesPresentation.FLOATING) NotesMode.DOCUMENT else state.notesMode
        _uiState.update { it.copy(notesPresentation = target, notesMode = mode, isChoosingNoteDocument = false) }
        if (state.isSplitViewEnabled) {
            savePreferences()
            if (mode != state.notesMode) onNotesPaneVisibilityChanged()
        } else {
            toggleSplitView()
        }
    }

    /** The control inside the notes: docked becomes floating and the other way round. */
    fun toggleNotesPresentation() = setNotesPresentation(
        if (_uiState.value.effectiveNotesPresentation == NotesPresentation.FLOATING) NotesPresentation.DOCKED else NotesPresentation.FLOATING,
    )

    fun setFloatingWindow(bounds: FloatingWindowFractions) {
        _uiState.update { if (it.floatingWindow == bounds) it else it.copy(floatingWindow = bounds) }
        savePreferences()
    }

    fun adjustSplitRatio(delta: Float) {
        _uiState.update { it.copy(splitRatio = (it.splitRatio + delta).coerceIn(0.35f, 0.65f)) }
    }

    fun captureExcerpt(pane: PaneId, pageIndex: Int, rectPt: PdfRect) {
        val source = _uiState.value.pane(pane)
        val doc = source.document ?: return
        val blockId = UUID.randomUUID().toString()
        val strokes = source.pageStrokesMap[pageIndex].orEmpty()
        val textBoxes = source.pageTextBoxesMap[pageIndex].orEmpty()
        revealCards()
        viewModelScope.launch {
            try {
                val extracted = withContext(Dispatchers.IO) { openSource(doc) }.use { stream ->
                    app.pdfExcerptExtractor.extractExcerpt(
                        blockId = blockId,
                        documentId = doc.documentId,
                        sourcePdfStream = stream,
                        pageIndex = pageIndex,
                        regionPt = rectPt,
                        rendererEngine = if (pane == PaneId.NOTES) app.notesRendererEngine else app.pdfRendererEngine,
                        drawAnnotations = { AnnotationPainter().drawPage(it, strokes, textBoxes) },
                    )
                }
                addNoteBlock(extracted.quotedText, pageIndex, rectPt, extracted.snapshotFile?.absolutePath, blockId, doc)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(statusMessage = "Excerpt failed: ${e.message}") }
            }
        }
    }

    fun addStandaloneNoteBlock() = addNoteBlock(quote = null, pageIndex = null, rectPt = null, doc = null)

    private fun addNoteBlock(
        quote: String?,
        pageIndex: Int?,
        rectPt: PdfRect?,
        snapshotPath: String? = null,
        blockId: String = UUID.randomUUID().toString(),
        doc: DocumentRecord?,
    ) {
        val notebookId = _uiState.value.activeNotebookId
        val backlink = if (doc != null && pageIndex != null && rectPt != null) {
            ExcerptBacklink(doc.documentId, doc.displayName, pageIndex, rectPt)
        } else {
            null
        }
        persist {
            app.notebookRepository.upsertBlock(
                NoteBlock(
                    blockId = blockId,
                    notebookId = notebookId,
                    sortOrder = app.notebookRepository.getNextSortOrder(notebookId),
                    commentaryText = "",
                    quotedPdfText = quote,
                    snapshotPath = snapshotPath,
                    backlink = backlink,
                    createdAtEpochMs = System.currentTimeMillis(),
                ),
            )
        }
    }

    fun updateNoteCommentary(blockId: String, commentary: String) {
        persist { app.notebookRepository.updateCommentary(blockId, commentary) }
    }

    fun deleteNoteBlock(blockId: String) {
        val snapshot = _uiState.value.noteBlocks.firstOrNull { it.blockId == blockId }?.snapshotPath
        persist {
            app.notebookRepository.deleteBlock(blockId)
            if (snapshot != null) withContext(Dispatchers.IO) { File(snapshot).delete() }
        }
    }

    fun navigateToBacklink(backlink: ExcerptBacklink) {
        if (_uiState.value.activeDocument?.documentId == backlink.documentId) {
            main.jumpToPage(backlink.pageIndex, backlink.rectPt)
            return
        }
        if (notes.document?.documentId == backlink.documentId) {
            setNotesMode(NotesMode.DOCUMENT)
            notes.jumpToPage(backlink.pageIndex, backlink.rectPt)
            return
        }
        openDocumentAsync("Could not open source") {
            val stored = requireNotNull(app.documentRepository.getDocument(backlink.documentId)) {
                "it was removed from the library"
            }
            openInMainPane(Uri.parse(stored.uriString), stored.displayName)
            main.jumpToPage(backlink.pageIndex, backlink.rectPt)
        }
    }

    // --- Vector PDF Export via SAF ---

    fun exportFlattenedPdf(destinationUri: Uri) {
        val doc = _uiState.value.activeDocument ?: return
        stickies.flushInk()
        _uiState.update { it.copy(isExporting = true) }
        viewModelScope.launch {
            // Build the result aside first: the destination may be the source file itself, and
            // opening it for writing truncates it.
            val temp = File(app.cacheDir, "export-${UUID.randomUUID()}.pdf")
            try {
                writeMutex.withLock { }
                val strokes = app.strokeRepository.getAllDocumentStrokes(doc.documentId)
                val textBoxes = app.pageExtrasRepository.getTextBoxes(doc.documentId)
                val sheets = app.stickyNoteRepository.getNotes(doc.documentId)
                    .map { StickySheet(it, app.strokeRepository.getAllDocumentStrokes(it.stickyId)) }
                withContext(Dispatchers.IO) {
                    openSource(doc).use { input ->
                        temp.outputStream().use { app.pdfVectorFlattener.flatten(input, it, strokes, textBoxes, sheets) }
                    }
                    app.safDocumentManager.openOutputStream(destinationUri).use { output ->
                        temp.inputStream().use { it.copyTo(output) }
                    }
                }
                _uiState.update { it.copy(statusMessage = "Exported annotated PDF") }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(statusMessage = "Export failed: ${e.message}") }
            } finally {
                temp.delete()
                _uiState.update { it.copy(isExporting = false) }
            }
        }
    }

    // --- Backup & restore ---

    /** The validated archive behind [WorkspaceUiState.pendingRestore], copied into the cache. */
    private var importedArchive: File? = null

    /** Replaced in tests: the real one ends the process. */
    internal var relaunchApp: () -> Unit = {
        val intent = Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        app.startActivity(intent)
        Process.killProcess(Process.myPid())
        exitProcess(0)
    }

    fun backupLibrary(destination: Uri) {
        if (_uiState.value.backupProgress != null) return
        setBackupProgress("Backing up…")
        stickies.flushInk()
        viewModelScope.launch {
            try {
                writeMutex.withLock { }
                val manifest = withContext(Dispatchers.IO) {
                    app.safDocumentManager.openOutputStream(destination).buffered().use { out ->
                        app.libraryBackup.write(out, onProgress = { done, total -> reportProgress("Backing up…", done, total) })
                    }
                }
                val skipped = manifest.skippedDocuments.size
                showStatus(
                    "Backup saved: ${manifest.documentCount} documents, ${manifest.strokeCount} strokes" +
                        if (skipped > 0) ". $skipped PDF(s) could not be read; only their annotations were saved" else "",
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                withContext(Dispatchers.IO) { app.safDocumentManager.deleteQuietly(destination) }
                showStatus("Backup failed: ${e.message}")
            } finally {
                setBackupProgress(null)
            }
        }
    }

    /** Reads and checks [source]; only a valid archive reaches the confirmation dialog. */
    fun prepareRestore(source: Uri) {
        if (_uiState.value.backupProgress != null) return
        setBackupProgress("Reading backup…")
        viewModelScope.launch {
            try {
                val (file, manifest) = withContext(Dispatchers.IO) {
                    val copy = app.safDocumentManager.openInputStream(source).use { app.libraryBackup.copyToCache(it) }
                    try {
                        copy to app.libraryBackup.inspect(copy)
                    } catch (e: Exception) {
                        copy.delete()
                        throw e
                    }
                }
                importedArchive?.delete()
                importedArchive = file
                _uiState.update {
                    it.copy(
                        pendingRestore = RestorePreview(
                            documentCount = manifest.documentCount,
                            strokeCount = manifest.strokeCount,
                            createdAtEpochMs = manifest.createdAtEpochMs,
                            appVersionName = manifest.appVersionName,
                            skippedDocuments = manifest.skippedDocuments.size,
                        ),
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: BackupRejectedException) {
                showStatus(e.message ?: "This file is not a FlexNote backup.")
            } catch (e: Exception) {
                showStatus("Could not read the backup: ${e.message}")
            } finally {
                setBackupProgress(null)
            }
        }
    }

    fun cancelRestore() {
        importedArchive?.delete()
        importedArchive = null
        _uiState.update { it.copy(pendingRestore = null) }
    }

    /**
     * Saves a safety copy of the current library, stages the archive and restarts the app, which applies
     * it before opening the database. Any failure before the restart leaves the library untouched.
     */
    fun confirmRestore() {
        val archive = importedArchive ?: return
        if (_uiState.value.backupProgress != null) return
        closeSticky()
        _uiState.update { it.copy(pendingRestore = null, backupProgress = "Saving a safety copy…") }
        viewModelScope.launch {
            try {
                writeMutex.withLock { }
                withContext(Dispatchers.IO) {
                    app.libraryBackup.writeSafetyBackup()
                    app.libraryBackup.stage(archive) { done, total -> reportProgress("Restoring…", done, total) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                withContext(Dispatchers.IO) { app.libraryBackup.discardStaging() }
                showStatus(if (e is BackupRejectedException) e.message.orEmpty() else "Restore failed: ${e.message}")
                setBackupProgress(null)
                return@launch
            } finally {
                archive.delete()
                importedArchive = null
            }
            // Past this point the staged files win: drop the debounced write that would race them.
            savePreferencesJob?.cancel()
            writeMutex.withLock { }
            relaunchApp()
        }
    }

    private fun setBackupProgress(label: String?) {
        _uiState.update { it.copy(backupProgress = label) }
    }

    private fun reportProgress(label: String, done: Int, total: Int) {
        val percent = if (total == 0) 100 else done * 100 / total
        val text = "$label $percent%"
        if (_uiState.value.backupProgress != text) setBackupProgress(text)
    }

    // --- Stylus Hardware Shortcuts & Telemetry ---

    fun onStylusPacketObserved(packet: PointerPacket) {
        applyShortcutEffects(shortcutResolver.onStylusPacket(packet))
    }

    fun onTelemetryUpdated(snapshot: StylusTelemetrySnapshot) {
        _telemetry.update { snapshot.copy(lastKeyCode = it.lastKeyCode) }
    }

    fun onHardwareKeyDown(keyCode: Int, repeatCount: Int, eventTimeMs: Long): Boolean {
        if (keyCode in RESERVED_KEY_CODES) return false
        _telemetry.update { it.copy(lastKeyCode = keyCode, timestampMs = eventTimeMs) }
        if (_uiState.value.isListeningForCustomKey && repeatCount == 0) {
            updateShortcutConfig(_uiState.value.shortcutConfig.copy(customKeyCode = keyCode))
            _uiState.update { it.copy(isListeningForCustomKey = false, statusMessage = "Pen button captured (key $keyCode)") }
            return true
        }
        applyShortcutEffects(shortcutResolver.onKeyDown(keyCode, repeatCount, eventTimeMs))
        return shortcutResolver.isKeyHeld(keyCode)
    }

    fun onHardwareKeyUp(keyCode: Int, eventTimeMs: Long): Boolean {
        val wasHeld = shortcutResolver.isKeyHeld(keyCode)
        applyShortcutEffects(shortcutResolver.onKeyUp(keyCode, eventTimeMs))
        return wasHeld
    }

    /** The window lost focus, so releases of held pen buttons will not arrive here. */
    fun onHardwareKeysInterrupted() {
        applyShortcutEffects(shortcutResolver.releaseHeldKeys())
    }

    private fun applyShortcutEffects(effects: List<ShortcutEffect>) {
        for (effect in effects) {
            when (effect) {
                is ShortcutEffect.SwitchTool -> applyTool(effect.tool)
                ShortcutEffect.TriggerUndo -> undo()
                ShortcutEffect.TriggerRedo -> redo()
                is ShortcutEffect.StepStrokeSize -> stepToolSize(effect.direction)
            }
        }
    }

    fun openShortcutSettings() {
        _uiState.update { it.copy(isShortcutSettingsOpen = true, isFullscreen = false) }
    }

    fun closeShortcutSettings() {
        _uiState.update { it.copy(isShortcutSettingsOpen = false, isListeningForCustomKey = false) }
    }

    fun toggleListenForCustomKey() {
        _uiState.update { it.copy(isListeningForCustomKey = !it.isListeningForCustomKey) }
    }

    fun updateShortcutConfig(config: StylusShortcutConfig) {
        _uiState.update { it.copy(shortcutConfig = config) }
        viewModelScope.launch {
            app.stylusPreferencesRepository.updateConfig(config)
        }
    }

    fun showStatus(message: String) {
        _uiState.update { it.copy(statusMessage = message) }
    }

    fun dismissStatusMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    private companion object {
        const val NOTEBOOK_DIR = "notebooks"
        const val NEW_NOTEBOOK_PAGES = 5
        const val MAX_TABS = 8
        const val PREFERENCES_DEBOUNCE_MS = 400L
        const val SIZE_STEP = 1.2f
        const val EVEN_SPLIT = 0.5f

        /** System keys that must keep working while capturing a pen button. */
        val RESERVED_KEY_CODES = setOf(
            KeyEvent.KEYCODE_BACK,
            KeyEvent.KEYCODE_HOME,
            KeyEvent.KEYCODE_VOLUME_UP,
            KeyEvent.KEYCODE_VOLUME_DOWN,
            KeyEvent.KEYCODE_VOLUME_MUTE,
            KeyEvent.KEYCODE_POWER,
        )
    }
}
