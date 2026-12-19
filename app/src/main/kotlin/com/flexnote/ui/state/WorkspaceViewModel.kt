package com.flexnote.ui.state

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.flexnote.FlexNoteApplication
import com.flexnote.core.data.repository.NotebookRepository
import com.flexnote.core.domain.history.StrokeCommand
import com.flexnote.core.domain.history.UndoRedoCommandStack
import com.flexnote.core.domain.input.PointerPacket
import com.flexnote.core.domain.input.ShortcutEffect
import com.flexnote.core.domain.input.StylusShortcutConfig
import com.flexnote.core.domain.input.StylusShortcutResolver
import com.flexnote.core.domain.input.StylusTelemetrySnapshot
import com.flexnote.core.domain.model.DocumentRecord
import com.flexnote.core.domain.model.DrawingTool
import com.flexnote.core.domain.model.ExcerptBacklink
import com.flexnote.core.domain.model.NoteBlock
import com.flexnote.core.domain.model.PdfPageMetrics
import com.flexnote.core.domain.model.PdfRect
import com.flexnote.core.domain.model.VectorStrokeRecord
import com.flexnote.core.pdf.SamplePdfGenerator
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * Coordinates PDF loading/rendering, Room stroke persistence, Undo/Redo history,
 * Split-View Study Notebook backlinks, SAF vector PDF export, and stylus hardware shortcuts.
 */
class WorkspaceViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as FlexNoteApplication
    private val undoStack = UndoRedoCommandStack(maxDepth = 100)
    private val shortcutResolver = StylusShortcutResolver(
        configProvider = { _uiState.value.shortcutConfig },
    )

    private val _uiState = MutableStateFlow(WorkspaceUiState())
    val uiState: StateFlow<WorkspaceUiState> = _uiState.asStateFlow()

    private var lastNonEraserTool: DrawingTool = DrawingTool.PEN
    private var lastDistinctTool: DrawingTool = DrawingTool.HIGHLIGHTER
    private var focusRequestCounter = 1L

    init {
        viewModelScope.launch {
            undoStack.state.collect { history ->
                _uiState.update { it.copy(undoRedoState = history) }
            }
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
        loadSampleStudyPdf()
    }

    fun loadSampleStudyPdf() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingDocument = true, statusMessage = null) }
            runCatching {
                val sampleFile = SamplePdfGenerator.ensureSamplePdf(app)
                openPdfUriInternal(Uri.fromFile(sampleFile), displayNameOverride = "FlexNote Study Guide.pdf")
            }.onFailure { err ->
                _uiState.update { it.copy(isLoadingDocument = false, statusMessage = "Failed to load sample PDF: ${err.message}") }
            }
        }
    }

    fun openSafDocument(uri: Uri) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingDocument = true, statusMessage = null) }
            runCatching {
                app.safDocumentManager.takePersistableReadPermission(uri)
                val name = app.safDocumentManager.resolveDisplayName(uri)
                openPdfUriInternal(uri, displayNameOverride = name)
            }.onFailure { err ->
                _uiState.update { it.copy(isLoadingDocument = false, statusMessage = "Could not open PDF: ${err.message}") }
            }
        }
    }

    private suspend fun openPdfUriInternal(uri: Uri, displayNameOverride: String) {
        val docId = app.safDocumentManager.deriveDocumentId(uri)
        val pfd = app.safDocumentManager.openReadOnlyFileDescriptor(uri)
        val pageCount = app.pdfRendererEngine.open(docId, pfd)

        val existing = app.documentRepository.getDocument(docId)
        val initialPage = (existing?.lastPageIndex ?: 0).coerceIn(0, (pageCount - 1).coerceAtLeast(0))
        val record = DocumentRecord(
            documentId = docId,
            uriString = uri.toString(),
            displayName = displayNameOverride,
            pageCount = pageCount,
            lastPageIndex = initialPage,
            updatedAtEpochMs = System.currentTimeMillis(),
        )
        app.documentRepository.upsertDocument(record)

        val allStrokes = app.strokeRepository.getAllDocumentStrokes(docId)
            .groupBy { it.pageIndex }

        val firstMetrics = if (pageCount > 0) {
            mapOf(initialPage to app.pdfRendererEngine.getPageMetrics(initialPage))
        } else {
            emptyMap()
        }

        undoStack.clear()
        _uiState.update {
            it.copy(
                activeDocument = record,
                currentPageIndex = initialPage,
                pageMetricsMap = firstMetrics,
                pageStrokesMap = allStrokes,
                isLoadingDocument = false,
                isCurrentPageZoomed = false,
                statusMessage = null,
            )
        }
    }

    suspend fun loadPageBitmap(pageIndex: Int, targetWidthPx: Int): Bitmap? {
        return runCatching {
            val metrics = app.pdfRendererEngine.getPageMetrics(pageIndex)
            _uiState.update { state ->
                if (state.pageMetricsMap.containsKey(pageIndex)) state
                else state.copy(pageMetricsMap = state.pageMetricsMap + (pageIndex to metrics))
            }
            app.pdfRendererEngine.renderPage(pageIndex, targetWidthPx)
        }.getOrNull()
    }

    fun getPageMetrics(pageIndex: Int): PdfPageMetrics {
        return _uiState.value.pageMetricsMap[pageIndex] ?: PdfPageMetrics(pageIndex, 595f, 842f, 0)
    }

    fun onPageChanged(pageIndex: Int) {
        val doc = _uiState.value.activeDocument ?: return
        if (pageIndex == _uiState.value.currentPageIndex) return
        _uiState.update { it.copy(currentPageIndex = pageIndex, isCurrentPageZoomed = false) }
        viewModelScope.launch {
            app.documentRepository.updateLastPage(doc.documentId, pageIndex)
        }
    }

    fun setActiveTool(tool: DrawingTool) {
        val current = _uiState.value.activeTool
        if (tool == current) return
        if (current != DrawingTool.ERASER) {
            lastDistinctTool = current
            lastNonEraserTool = current
        }
        if (tool != DrawingTool.ERASER) {
            lastNonEraserTool = tool
        }
        shortcutResolver.syncActiveTool(tool)
        _uiState.update { it.copy(activeTool = tool) }
    }

    fun toggleEraserQuick() {
        val target = if (_uiState.value.activeTool == DrawingTool.ERASER) lastNonEraserTool else DrawingTool.ERASER
        setActiveTool(target)
    }

    fun switchToLastTool() {
        val current = _uiState.value.activeTool
        val target = if (lastDistinctTool != current) lastDistinctTool else lastNonEraserTool
        setActiveTool(target)
    }

    fun setPenColor(colorArgb: Int) {
        _uiState.update { it.copy(penColorArgb = colorArgb, activeTool = DrawingTool.PEN) }
        shortcutResolver.syncActiveTool(DrawingTool.PEN)
    }

    fun setHighlighterColor(colorArgb: Int) {
        _uiState.update { it.copy(highlighterColorArgb = colorArgb, activeTool = DrawingTool.HIGHLIGHTER) }
        shortcutResolver.syncActiveTool(DrawingTool.HIGHLIGHTER)
    }

    fun setPenSize(sizePt: Float) {
        _uiState.update { it.copy(penSizePt = sizePt) }
    }

    fun setStylusEngaged(engaged: Boolean) {
        if (_uiState.value.isStylusEngaged != engaged) {
            _uiState.update { it.copy(isStylusEngaged = engaged) }
        }
    }

    fun setCurrentPageZoomed(zoomed: Boolean) {
        if (_uiState.value.isCurrentPageZoomed != zoomed) {
            _uiState.update { it.copy(isCurrentPageZoomed = zoomed) }
        }
    }

    fun onStrokeCommitted(record: VectorStrokeRecord) {
        _uiState.update { state ->
            val updatedPage = (state.pageStrokesMap[record.pageIndex].orEmpty() + record)
            state.copy(pageStrokesMap = state.pageStrokesMap + (record.pageIndex to updatedPage))
        }
        undoStack.record(StrokeCommand.AddStroke(record))
        viewModelScope.launch {
            app.strokeRepository.saveStroke(record)
        }
    }

    fun onStrokesErased(pageIndex: Int, erased: List<VectorStrokeRecord>) {
        if (erased.isEmpty()) return
        val erasedIds = erased.map { it.strokeId }.toSet()
        _uiState.update { state ->
            val remaining = state.pageStrokesMap[pageIndex].orEmpty().filterNot { it.strokeId in erasedIds }
            state.copy(pageStrokesMap = state.pageStrokesMap + (pageIndex to remaining))
        }
        undoStack.record(StrokeCommand.RemoveStrokes(pageIndex, erased))
        viewModelScope.launch {
            app.strokeRepository.deleteStrokes(erasedIds.toList())
        }
    }

    fun undo() {
        val cmd = undoStack.undo() ?: return
        applyCommandInverse(cmd)
    }

    fun redo() {
        val cmd = undoStack.redo() ?: return
        applyCommandForward(cmd)
    }

    private fun applyCommandInverse(cmd: StrokeCommand) {
        when (cmd) {
            is StrokeCommand.AddStroke -> {
                _uiState.update { state ->
                    val filtered = state.pageStrokesMap[cmd.pageIndex].orEmpty()
                        .filterNot { it.strokeId == cmd.stroke.strokeId }
                    state.copy(pageStrokesMap = state.pageStrokesMap + (cmd.pageIndex to filtered))
                }
                viewModelScope.launch { app.strokeRepository.deleteStrokes(listOf(cmd.stroke.strokeId)) }
            }
            is StrokeCommand.RemoveStrokes -> {
                _uiState.update { state ->
                    val restored = (state.pageStrokesMap[cmd.pageIndex].orEmpty() + cmd.strokes)
                        .sortedWith(compareBy({ it.zIndex }, { it.createdAtEpochMs }))
                    state.copy(pageStrokesMap = state.pageStrokesMap + (cmd.pageIndex to restored))
                }
                viewModelScope.launch { app.strokeRepository.saveStrokes(cmd.strokes) }
            }
            is StrokeCommand.ReplacePageStrokes -> {
                _uiState.update { state ->
                    state.copy(pageStrokesMap = state.pageStrokesMap + (cmd.pageIndex to cmd.before))
                }
                viewModelScope.launch {
                    val docId = _uiState.value.activeDocument?.documentId ?: return@launch
                    app.strokeRepository.clearPage(docId, cmd.pageIndex)
                    app.strokeRepository.saveStrokes(cmd.before)
                }
            }
        }
    }

    private fun applyCommandForward(cmd: StrokeCommand) {
        when (cmd) {
            is StrokeCommand.AddStroke -> {
                _uiState.update { state ->
                    val restored = (state.pageStrokesMap[cmd.pageIndex].orEmpty() + cmd.stroke)
                        .sortedWith(compareBy({ it.zIndex }, { it.createdAtEpochMs }))
                    state.copy(pageStrokesMap = state.pageStrokesMap + (cmd.pageIndex to restored))
                }
                viewModelScope.launch { app.strokeRepository.saveStroke(cmd.stroke) }
            }
            is StrokeCommand.RemoveStrokes -> {
                val ids = cmd.strokes.map { it.strokeId }.toSet()
                _uiState.update { state ->
                    val filtered = state.pageStrokesMap[cmd.pageIndex].orEmpty()
                        .filterNot { it.strokeId in ids }
                    state.copy(pageStrokesMap = state.pageStrokesMap + (cmd.pageIndex to filtered))
                }
                viewModelScope.launch { app.strokeRepository.deleteStrokes(ids.toList()) }
            }
            is StrokeCommand.ReplacePageStrokes -> {
                _uiState.update { state ->
                    state.copy(pageStrokesMap = state.pageStrokesMap + (cmd.pageIndex to cmd.after))
                }
                viewModelScope.launch {
                    val docId = _uiState.value.activeDocument?.documentId ?: return@launch
                    app.strokeRepository.clearPage(docId, cmd.pageIndex)
                    app.strokeRepository.saveStrokes(cmd.after)
                }
            }
        }
    }

    // --- Split-View Study Notebook & Excerpt Backlinks ---

    fun toggleSplitView() {
        _uiState.update { it.copy(isSplitViewEnabled = !it.isSplitViewEnabled) }
    }

    fun updateSplitRatio(ratio: Float) {
        _uiState.update { it.copy(splitRatio = ratio.coerceIn(0.35f, 0.65f)) }
    }

    fun captureExcerpt(pageIndex: Int, rectPt: PdfRect) {
        val doc = _uiState.value.activeDocument ?: return
        val blockId = UUID.randomUUID().toString()
        val notebookId = _uiState.value.activeNotebookId
        _uiState.update { it.copy(isSplitViewEnabled = true, statusMessage = "Clipping excerpt from page ${pageIndex + 1}...") }

        viewModelScope.launch {
            runCatching {
                val uri = Uri.parse(doc.uriString)
                val extracted = app.safDocumentManager.openInputStream(uri).use { stream ->
                    app.pdfExcerptExtractor.extractExcerpt(
                        blockId = blockId,
                        sourcePdfStream = stream,
                        pageIndex = pageIndex,
                        regionPt = rectPt,
                        rendererEngine = app.pdfRendererEngine,
                    )
                }
                val sortOrder = app.notebookRepository.getNextSortOrder(notebookId)
                val block = NoteBlock(
                    blockId = blockId,
                    notebookId = notebookId,
                    sortOrder = sortOrder,
                    commentaryText = "",
                    quotedPdfText = extracted.quotedText,
                    snapshotPath = extracted.snapshotFile?.absolutePath,
                    backlink = ExcerptBacklink(
                        documentId = doc.documentId,
                        documentTitle = doc.displayName,
                        pageIndex = pageIndex,
                        rectPt = rectPt,
                    ),
                    createdAtEpochMs = System.currentTimeMillis(),
                )
                app.notebookRepository.upsertBlock(block)
                _uiState.update { it.copy(statusMessage = "Excerpt linked to page ${pageIndex + 1}") }
            }.onFailure { err ->
                _uiState.update { it.copy(statusMessage = "Excerpt failed: ${err.message}") }
            }
        }
    }

    fun addStandaloneNoteBlock() {
        val notebookId = _uiState.value.activeNotebookId
        viewModelScope.launch {
            val sortOrder = app.notebookRepository.getNextSortOrder(notebookId)
            val block = NoteBlock(
                blockId = UUID.randomUUID().toString(),
                notebookId = notebookId,
                sortOrder = sortOrder,
                commentaryText = "",
                createdAtEpochMs = System.currentTimeMillis(),
            )
            app.notebookRepository.upsertBlock(block)
        }
    }

    fun updateNoteCommentary(blockId: String, commentary: String) {
        _uiState.update { state ->
            state.copy(
                noteBlocks = state.noteBlocks.map { block ->
                    if (block.blockId == blockId) block.copy(commentaryText = commentary) else block
                },
            )
        }
        viewModelScope.launch {
            app.notebookRepository.updateCommentary(blockId, commentary)
        }
    }

    fun deleteNoteBlock(blockId: String) {
        viewModelScope.launch {
            app.notebookRepository.deleteBlock(blockId)
        }
    }

    fun navigateToBacklink(backlink: ExcerptBacklink) {
        viewModelScope.launch {
            val activeDoc = _uiState.value.activeDocument
            if (activeDoc == null || activeDoc.documentId != backlink.documentId) {
                val stored = app.documentRepository.getDocument(backlink.documentId)
                if (stored != null) {
                    openPdfUriInternal(Uri.parse(stored.uriString), stored.displayName)
                } else {
                    _uiState.update { it.copy(statusMessage = "Source document not found locally") }
                    return@launch
                }
            }
            val req = BacklinkFocusRequest(
                requestId = focusRequestCounter++,
                pageIndex = backlink.pageIndex,
                rectPt = backlink.rectPt,
            )
            _uiState.update {
                it.copy(
                    currentPageIndex = backlink.pageIndex,
                    backlinkFocusRequest = req,
                    statusMessage = "Jumped to ${backlink.documentTitle} · p. ${backlink.pageIndex + 1}",
                )
            }
        }
    }

    fun clearBacklinkFocusRequest(requestId: Long) {
        if (_uiState.value.backlinkFocusRequest?.requestId == requestId) {
            _uiState.update { it.copy(backlinkFocusRequest = null) }
        }
    }

    // --- Vector PDF Export via SAF ---

    fun exportFlattenedPdf(destinationUri: Uri) {
        val doc = _uiState.value.activeDocument ?: return
        _uiState.update { it.copy(isExporting = true, statusMessage = "Exporting lossless vector PDF...") }
        viewModelScope.launch {
            runCatching {
                val strokes = app.strokeRepository.getAllDocumentStrokes(doc.documentId)
                val sourceUri = Uri.parse(doc.uriString)
                app.safDocumentManager.openInputStream(sourceUri).use { input ->
                    app.safDocumentManager.openOutputStream(destinationUri).use { output ->
                        app.pdfVectorFlattener.flatten(input, output, strokes)
                    }
                }
            }.onSuccess { count ->
                _uiState.update { it.copy(isExporting = false, statusMessage = "Exported PDF with $count vector strokes") }
            }.onFailure { err ->
                _uiState.update { it.copy(isExporting = false, statusMessage = "Export failed: ${err.message}") }
            }
        }
    }

    // --- Stylus Hardware Shortcuts & Telemetry ---

    fun onStylusPacketObserved(packet: PointerPacket) {
        val effects = shortcutResolver.onStylusPacket(packet)
        applyShortcutEffects(effects)
    }

    fun onTelemetryUpdated(snapshot: StylusTelemetrySnapshot) {
        _uiState.update { state ->
            state.copy(
                stylusTelemetry = snapshot.copy(lastKeyCode = state.stylusTelemetry.lastKeyCode),
            )
        }
    }

    fun onHardwareKeyDown(keyCode: Int, repeatCount: Int, eventTimeMs: Long): Boolean {
        _uiState.update { state ->
            state.copy(
                stylusTelemetry = state.stylusTelemetry.copy(
                    lastKeyCode = keyCode,
                    timestampMs = eventTimeMs,
                ),
            )
        }
        if (_uiState.value.isListeningForCustomKey && repeatCount == 0) {
            val updatedConfig = _uiState.value.shortcutConfig.copy(customKeyCode = keyCode)
            updateShortcutConfig(updatedConfig)
            _uiState.update { it.copy(isListeningForCustomKey = false, statusMessage = "Bound custom stylus keyCode=$keyCode") }
            return true
        }
        val effects = shortcutResolver.onKeyDown(keyCode, repeatCount, eventTimeMs)
        if (effects.isNotEmpty()) {
            applyShortcutEffects(effects)
            return true
        }
        return false
    }

    fun onHardwareKeyUp(keyCode: Int, eventTimeMs: Long): Boolean {
        val effects = shortcutResolver.onKeyUp(keyCode, eventTimeMs)
        if (effects.isNotEmpty()) {
            applyShortcutEffects(effects)
            return true
        }
        return false
    }

    private fun applyShortcutEffects(effects: List<ShortcutEffect>) {
        for (effect in effects) {
            when (effect) {
                is ShortcutEffect.SwitchTool -> {
                    _uiState.update { it.copy(activeTool = effect.tool) }
                }
                ShortcutEffect.TriggerUndo -> undo()
            }
        }
    }

    fun openShortcutSettings() {
        _uiState.update { it.copy(isShortcutSettingsOpen = true) }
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

    fun dismissStatusMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }
}
