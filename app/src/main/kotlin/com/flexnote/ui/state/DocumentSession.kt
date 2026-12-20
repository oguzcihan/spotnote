package com.flexnote.ui.state

import android.graphics.Bitmap
import android.net.Uri
import com.flexnote.FlexNoteApplication
import com.flexnote.core.domain.geometry.StrokeEditing
import com.flexnote.core.domain.history.PageCommand
import com.flexnote.core.domain.history.UndoRedoCommandStack
import com.flexnote.core.domain.model.DocumentRecord
import com.flexnote.core.domain.model.DrawingTool
import com.flexnote.core.domain.model.PdfPoint
import com.flexnote.core.domain.model.PdfRect
import com.flexnote.core.domain.model.StrokeStyle
import com.flexnote.core.domain.model.TextBoxRecord
import com.flexnote.core.domain.model.VectorStrokeRecord
import com.flexnote.core.domain.study.TapeQuizSession
import com.flexnote.core.domain.study.TapeRef
import com.flexnote.core.domain.text.PdfWord
import com.flexnote.core.domain.text.PageNumberQuery
import com.flexnote.core.domain.text.TextSearchHit
import com.flexnote.core.domain.text.TextSelection
import com.flexnote.core.domain.text.TextSelector
import com.flexnote.core.pdf.PdfRendererEngine
import com.flexnote.core.pdf.PdfTextIndex
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.util.UUID

/** What a [DocumentSession] needs from the workspace around it. */
interface SessionHost {
    val app: FlexNoteApplication
    val scope: CoroutineScope

    /** The shared toolbar settings. */
    val tools: WorkspaceUiState

    /** Queues a database write that outlives the activity. */
    fun persist(write: suspend () -> Unit)

    /** Suspends until every write queued so far has finished. */
    suspend fun awaitWrites()

    fun showStatus(message: String)
}

/**
 * One open document with its pages, ink, text boxes, selection, search and undo history.
 *
 * The workspace holds one session per pane. They share nothing but the toolbar, so an edit can
 * only ever reach the document of the pane it was made in. [engine] and [textIndex] belong to this
 * session alone because both keep exactly one document open.
 */
class DocumentSession(
    private val host: SessionHost,
    private val engine: PdfRendererEngine,
    private val textIndex: PdfTextIndex,
    private val state: () -> DocumentPaneState,
    private val update: ((DocumentPaneState) -> DocumentPaneState) -> Unit,
) {
    private val app get() = host.app
    private val undoStack = UndoRedoCommandStack(maxDepth = 100)
    private var focusRequestCounter = 1L
    private var bookmarksJob: Job? = null
    private var outlineJob: Job? = null
    private var searchJob: Job? = null
    private val pageWords = HashMap<Int, List<PdfWord>>()

    val document: DocumentRecord? get() = state().document

    init {
        host.scope.launch {
            undoStack.state.collect { history -> update { it.copy(undoRedoState = history) } }
        }
    }

    // --- Opening & closing ---

    /** Opens [uri], replacing the current document only once the new one proved readable. */
    suspend fun open(uri: Uri, displayName: String, isNotebook: Boolean = false, folderName: String = "") {
        val docId = app.resolveDocumentId(uri)
        // Finish pending edits before reading the record and its annotations back.
        host.awaitWrites()
        val existing = app.documentRepository.getDocument(docId)
        val pageCount = withContext(Dispatchers.IO) {
            engine.open(docId, app.safDocumentManager.openReadOnlyFileDescriptor(uri))
        }
        val initialPage = (existing?.lastPageIndex ?: 0).coerceIn(0, (pageCount - 1).coerceAtLeast(0))
        val now = System.currentTimeMillis()
        // A name chosen in the library outlives re-importing the same file.
        val record = existing?.copy(
            uriString = uri.toString(),
            pageCount = pageCount,
            lastPageIndex = initialPage,
            updatedAtEpochMs = now,
        ) ?: DocumentRecord(
            documentId = docId,
            uriString = uri.toString(),
            displayName = displayName,
            pageCount = pageCount,
            lastPageIndex = initialPage,
            updatedAtEpochMs = now,
            isNotebook = isNotebook,
            folderName = folderName,
        )
        app.documentRepository.upsertDocument(record)
        val strokes = app.strokeRepository.getAllDocumentStrokes(docId).groupBy { it.pageIndex }
        val textBoxes = app.pageExtrasRepository.getTextBoxes(docId).groupBy { it.pageIndex }
        val firstMetrics = if (pageCount > 0) {
            mapOf(initialPage to engine.getPageMetrics(docId, initialPage))
        } else {
            emptyMap()
        }

        resetTransientState()
        update {
            DocumentPaneState(
                document = record,
                currentPageIndex = initialPage,
                pageMetricsMap = firstMetrics,
                pageStrokesMap = strokes,
                pageTextBoxesMap = textBoxes,
                sidePanel = it.sidePanel,
            )
        }
        bookmarksJob = host.scope.launch {
            app.pageExtrasRepository.observeBookmarks(docId).collect { list ->
                update { it.copy(bookmarkedPages = list.map { b -> b.pageIndex }) }
            }
        }
        if (state().sidePanel == SidePanelTab.OUTLINE) loadOutline()
        prepareTextSelection()
        saveCover(docId)
    }

    fun close() {
        if (document == null) return
        resetTransientState()
        update { DocumentPaneState() }
        engine.trimMemory(aggressive = true)
        app.applicationScope.launch { textIndex.close() }
    }

    private fun resetTransientState() {
        undoStack.clear()
        pageWords.clear()
        searchJob?.cancel()
        outlineJob?.cancel()
        bookmarksJob?.cancel()
    }

    /** The page views are gone: forget their gestures and free bitmaps that can be rendered again. */
    fun onPaneHidden() {
        update {
            it.copy(
                textSelection = null, lassoSelection = null, pendingClip = null,
                isStylusEngaged = false, isCurrentPageZoomed = false,
            )
        }
        engine.trimMemory(aggressive = true)
    }

    /** Appends a page to an app-created notebook and goes there. */
    suspend fun addNotebookPage() {
        val doc = document?.takeIf { it.isNotebook } ?: return
        val uri = Uri.parse(doc.uriString)
        val pageCount = app.notebookPdfGenerator.appendPage(File(requireNotNull(uri.path)))
        textIndex.close()
        engine.open(doc.documentId, app.safDocumentManager.openReadOnlyFileDescriptor(uri))
        app.documentRepository.updatePageCount(doc.documentId, pageCount)
        update { it.copy(document = it.document?.copy(pageCount = pageCount)) }
        jumpToPage(pageCount - 1)
    }

    private fun saveCover(documentId: String) {
        host.scope.launch {
            val file = app.coverFile(documentId)
            if (file.exists()) return@launch
            runCatching {
                val bitmap = engine.renderPage(documentId, 0, COVER_WIDTH_PX)
                withContext(Dispatchers.IO) {
                    file.parentFile?.mkdirs()
                    file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 90, it) }
                }
            }
        }
    }

    private fun openSource(doc: DocumentRecord): InputStream =
        app.safDocumentManager.openInputStream(Uri.parse(doc.uriString))

    // --- Pages ---

    suspend fun loadPageBitmap(documentId: String, pageIndex: Int, targetWidthPx: Int): Bitmap? = renderOrNull {
        val metrics = engine.getPageMetrics(documentId, pageIndex)
        update { pane ->
            if (pane.document?.documentId != documentId || pane.pageMetricsMap[pageIndex] == metrics) {
                pane
            } else {
                pane.copy(pageMetricsMap = pane.pageMetricsMap + (pageIndex to metrics))
            }
        }
        engine.renderPage(documentId, pageIndex, targetWidthPx)
    }

    suspend fun loadDetailTile(documentId: String, pageIndex: Int, rectPt: PdfRect, scale: Float): Bitmap? =
        renderOrNull { engine.renderRegionBitmap(documentId, pageIndex, rectPt, scale, MAX_DETAIL_TILE_PX) }

    private suspend fun renderOrNull(block: suspend () -> Bitmap): Bitmap? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    fun onPageChanged(pageIndex: Int) {
        val doc = document ?: return
        if (pageIndex == state().currentPageIndex) return
        clearSelections()
        update { it.copy(currentPageIndex = pageIndex, isCurrentPageZoomed = false) }
        prepareTextSelection()
        host.scope.launch { app.documentRepository.updateLastPage(doc.documentId, pageIndex) }
    }

    fun jumpToPage(pageIndex: Int, rectPt: PdfRect? = null, zoomToRect: Boolean = true) {
        val request = PageFocusRequest(focusRequestCounter++, pageIndex, rectPt, zoomToRect)
        update { it.copy(pageFocusRequest = request) }
    }

    fun clearPageFocusRequest(requestId: Long) {
        update { if (it.pageFocusRequest?.requestId == requestId) it.copy(pageFocusRequest = null) else it }
    }

    fun toggleBookmark() {
        val pane = state()
        val doc = pane.document ?: return
        val page = pane.currentPageIndex
        host.scope.launch {
            app.pageExtrasRepository.setBookmarked(doc.documentId, page, page !in pane.bookmarkedPages)
        }
    }

    fun showSidePanel(tab: SidePanelTab?) {
        if (tab == null) searchJob?.cancel()
        update {
            it.copy(
                sidePanel = tab,
                // Closing the panel ends the search and its highlights; switching tabs keeps them.
                search = if (tab == null) null else it.search,
                panelFocusRequested = tab == SidePanelTab.SEARCH,
            )
        }
        if (tab == SidePanelTab.OUTLINE) loadOutline()
    }

    /** Opens the Pages tab with its page number field focused. */
    fun openPageField() {
        update { if (it.document == null) it else it.copy(sidePanel = SidePanelTab.PAGES, panelFocusRequested = true) }
    }

    fun consumePanelFocus() {
        update { if (it.panelFocusRequested) it.copy(panelFocusRequested = false) else it }
    }

    fun setPageBookmarked(pageIndex: Int, bookmarked: Boolean) {
        val doc = document ?: return
        host.scope.launch { app.pageExtrasRepository.setBookmarked(doc.documentId, pageIndex, bookmarked) }
    }

    private fun loadOutline() {
        val doc = document ?: return
        if (state().outline != null || outlineJob?.isActive == true) return
        outlineJob = host.scope.launch {
            val entries = runCatching {
                textIndex.outline(doc.documentId) { openSource(doc) }
            }.getOrElse { if (it is CancellationException) throw it else emptyList() }
            update { if (it.document?.documentId == doc.documentId) it.copy(outline = entries) else it }
        }
    }

    fun setStylusEngaged(engaged: Boolean) {
        update { if (it.isStylusEngaged == engaged) it else it.copy(isStylusEngaged = engaged) }
    }

    fun setCurrentPageZoomed(zoomed: Boolean) {
        update { if (it.isCurrentPageZoomed == zoomed) it else it.copy(isCurrentPageZoomed = zoomed) }
    }

    // --- Study tape ---

    /** Reveal state is viewing state: none of these touch the undo history or the database. */
    private fun tapeQuiz(pane: DocumentPaneState = state()): TapeQuizSession {
        val tapes = pane.pageStrokesMap.values.flatMap { page ->
            page.filter { it.style.tool == DrawingTool.MASK }.map { TapeRef(it.strokeId, it.pageIndex, it.boundingBoxPt) }
        }
        return TapeQuizSession.of(tapes, pane.revealedTapeIds)
    }

    /** Tapes of the open document and how many are revealed, for the study control. */
    fun tapeCounter(pane: DocumentPaneState): Pair<Int, Int> = tapeQuiz(pane).let { it.revealedCount to it.total }

    private fun setQuiz(quiz: TapeQuizSession, study: Boolean? = null) =
        update { it.copy(revealedTapeIds = quiz.revealedIds, isTapeStudyActive = study ?: it.isTapeStudyActive) }

    /** False (with a status message) when the document has no tape. */
    private fun requireTapes(): TapeQuizSession? {
        val quiz = tapeQuiz()
        if (quiz.total == 0) host.showStatus("No tapes in this document")
        return quiz.takeIf { it.total > 0 }
    }

    fun hideAllTapes() {
        val quiz = requireTapes() ?: return
        setQuiz(quiz.hideAll())
    }

    fun revealAllTapes() {
        val quiz = requireTapes() ?: return
        setQuiz(quiz.revealAll())
    }

    fun toggleTape(id: String) = setQuiz(tapeQuiz().toggle(id))

    /** Covers every tape and shows the step-through control. */
    fun startTapeStudy() {
        val quiz = requireTapes() ?: return
        setQuiz(quiz.hideAll(), study = true)
    }

    /** Leaving covers all tapes again, as tape is meant to be. */
    fun exitTapeStudy() = update { it.copy(revealedTapeIds = emptyList(), isTapeStudyActive = false) }

    fun revealNextTape() {
        val quiz = tapeQuiz()
        val next = quiz.nextHidden ?: return
        setQuiz(quiz.revealNext())
        // Go to the tape and pulse it; the viewport keeps its zoom.
        jumpToPage(next.pageIndex, next.boundsPt, zoomToRect = false)
    }

    fun hideLastTape() = setQuiz(tapeQuiz().hideLast())

    // --- Page edits & history ---

    fun onStrokesEdited(pageIndex: Int, removed: List<VectorStrokeRecord>, added: List<VectorStrokeRecord>) {
        if (removed.isEmpty() && added.isEmpty()) return
        execute(PageCommand.ChangeStrokes(pageIndex, removed, added))
    }

    private fun execute(command: PageCommand) {
        undoStack.record(command)
        apply(command)
    }

    fun undo() {
        val command = undoStack.undo() ?: return
        apply(
            when (command) {
                is PageCommand.ChangeStrokes -> command.copy(removed = command.added, added = command.removed)
                is PageCommand.ChangeTextBoxes -> command.copy(removed = command.added, added = command.removed)
            },
        )
        revealEditedPage(command)
    }

    fun redo() {
        val command = undoStack.redo() ?: return
        apply(command)
        revealEditedPage(command)
    }

    /** Undoing an edit on another page must be visible, so go there. */
    private fun revealEditedPage(command: PageCommand) {
        clearSelections()
        if (command.pageIndex != state().currentPageIndex) jumpToPage(command.pageIndex)
    }

    private fun apply(command: PageCommand) {
        val page = command.pageIndex
        when (command) {
            is PageCommand.ChangeStrokes -> {
                val removedIds = command.removed.map { it.strokeId }
                val removedSet = removedIds.toSet()
                update { pane ->
                    val strokes = (pane.pageStrokesMap[page].orEmpty().filterNot { it.strokeId in removedSet } + command.added)
                        .sortedWith(compareBy({ it.zIndex }, { it.createdAtEpochMs }))
                    pane.copy(pageStrokesMap = pane.pageStrokesMap + (page to strokes))
                }
                host.persist { app.strokeRepository.replaceStrokes(removedIds, command.added) }
            }
            is PageCommand.ChangeTextBoxes -> {
                val removedIds = command.removed.map { it.textBoxId }
                update { pane ->
                    val boxes = pane.pageTextBoxesMap[page].orEmpty().filterNot { it.textBoxId in removedIds } + command.added
                    pane.copy(pageTextBoxesMap = pane.pageTextBoxesMap + (page to boxes))
                }
                host.persist { app.pageExtrasRepository.replaceTextBoxes(removedIds, command.added) }
            }
        }
    }

    // --- Printed text: selection & search ---

    fun prepareTextSelection() {
        val pane = state()
        val doc = pane.document ?: return
        val page = pane.currentPageIndex
        if (host.tools.activeTool != DrawingTool.TEXT_SELECT || page in pageWords) return
        host.scope.launch {
            val words = try {
                textIndex.pageWords(doc.documentId, page) { openSource(doc) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                emptyList()
            }
            if (document?.documentId != doc.documentId) return@launch
            pageWords[page] = words
        }
    }

    fun resolveTextSelection(pageIndex: Int, start: PdfPoint, end: PdfPoint): TextSelection? {
        val words = pageWords[pageIndex] ?: return null
        if (words.isEmpty()) host.showStatus("This page has no selectable text. Use Clip to capture an area.")
        return TextSelector.select(words, start, end)
    }

    /**
     * The words under a tape at [rectPt], or null when the page has no text there. Quiet, unlike
     * [resolveTextSelection]: a tap on tape over a scan must not complain about missing text.
     */
    fun coveredText(pageIndex: Int, rectPt: PdfRect): String? {
        val words = pageWords[pageIndex].orEmpty()
        if (words.isEmpty()) return null
        val y = (rectPt.topPt + rectPt.bottomPt) / 2f
        val start = PdfPoint(rectPt.leftPt + TAPE_TEXT_INSET_PT, y)
        val end = PdfPoint(rectPt.rightPt - TAPE_TEXT_INSET_PT, y)
        return TextSelector.select(words, start, end)?.text?.trim()?.takeIf { it.isNotEmpty() }
    }

    fun onTextSelected(pageIndex: Int, selection: TextSelection?) {
        update { it.copy(textSelection = selection?.let { s -> ActiveTextSelection(pageIndex, s) }) }
    }

    fun clearSelections() {
        update { if (it.hasSelection) it.copy(textSelection = null, lassoSelection = null, pendingClip = null) else it }
    }

    /** Holds the framed area until the user picks what to make of it. */
    fun onClipFramed(pageIndex: Int, rectPt: PdfRect) {
        update { it.copy(pendingClip = PendingClip(pageIndex, rectPt)) }
    }

    /** Marks up the selected lines with ordinary ink, so undo, erasing and export just work. */
    fun markUpSelection(markup: TextMarkup) {
        val active = state().textSelection ?: return
        val doc = document ?: return
        val tools = host.tools
        val firstZ = nextZIndex(active.pageIndex)
        val strokes = active.selection.lineRects.mapIndexed { i, rect ->
            val height = rect.heightPt.coerceAtLeast(1f)
            val style = when (markup) {
                TextMarkup.HIGHLIGHT -> StrokeStyle(
                    DrawingTool.HIGHLIGHTER, tools.highlighterColorArgb, height, WorkspaceUiState.HIGHLIGHTER_OPACITY,
                )
                TextMarkup.TAPE -> StrokeStyle(DrawingTool.MASK, WorkspaceUiState.MASK_COLOR_ARGB, height * 1.1f, 1f)
                else -> StrokeStyle(DrawingTool.PEN, tools.activePen.colorArgb, TEXT_LINE_SIZE_PT, 1f)
            }
            val y = when (markup) {
                TextMarkup.UNDERLINE -> rect.bottomPt
                TextMarkup.STRIKETHROUGH -> rect.topPt + height * 0.58f
                else -> rect.center.yPt
            }
            val samples = StrokeEditing.horizontalLine(rect.leftPt, rect.rightPt, y)
            VectorStrokeRecord(
                strokeId = UUID.randomUUID().toString(),
                documentId = doc.documentId,
                pageIndex = active.pageIndex,
                style = style,
                boundingBoxPt = VectorStrokeRecord.computeBoundingBox(samples, style.sizePt),
                samples = samples,
                createdAtEpochMs = System.currentTimeMillis(),
                zIndex = firstZ + i,
            )
        }
        onStrokesEdited(active.pageIndex, emptyList(), strokes)
        clearSelections()
    }

    private fun nextZIndex(pageIndex: Int): Long =
        (state().pageStrokesMap[pageIndex].orEmpty().maxOfOrNull { it.zIndex } ?: 0L) + 1L

    /** Opens the page navigator on its Search tab with the field focused. */
    fun openSearch() {
        update {
            if (it.document == null) it
            else it.copy(sidePanel = SidePanelTab.SEARCH, search = it.search ?: SearchState(), panelFocusRequested = true)
        }
    }

    fun closeSearch() {
        searchJob?.cancel()
        update { it.copy(search = null) }
    }

    fun setSearchQuery(query: String) {
        val doc = document ?: return
        searchJob?.cancel()
        val isSearchable = query.trim().length >= MIN_QUERY_LENGTH
        val pageNumber = PageNumberQuery.pageNumber(query)
        update {
            it.copy(search = SearchState(query = query, isRunning = isSearchable, pageNumber = pageNumber, pageCount = doc.pageCount))
        }
        if (!isSearchable) return
        searchJob = host.scope.launch {
            delay(SEARCH_DEBOUNCE_MS)
            // A page number is most likely meant as a page: the text hits stay one arrow away.
            var hasJumped = pageNumber != null
            fun publish(hits: List<TextSearchHit>, running: Boolean) {
                update { pane ->
                    val search = pane.search?.takeIf { it.query == query } ?: return@update pane
                    pane.copy(search = search.copy(hits = hits, isRunning = running))
                }
            }
            try {
                val hits = textIndex.search(doc.documentId, query, { openSource(doc) }) { partial ->
                    publish(partial, running = true)
                    if (!hasJumped) {
                        hasJumped = true
                        jumpToPage(partial.first().pageIndex)
                    }
                }
                publish(hits, running = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                publish(emptyList(), running = false)
                host.showStatus("Search failed: ${e.message}")
            }
        }
    }

    /** Opens the page a query such as `12` or `page 12` names. Returns false when it names none. */
    fun goToSearchedPage(): Boolean {
        val index = state().search?.pageJumpIndex ?: return false
        jumpToPage(index)
        return true
    }

    /** Makes the tapped result the active one and opens its page. */
    fun selectSearchHit(index: Int) {
        val search = state().search ?: return
        val hit = search.hits.getOrNull(index) ?: return
        update { it.copy(search = search.copy(activeIndex = index)) }
        jumpToPage(hit.pageIndex)
    }

    fun stepSearchHit(delta: Int) {
        val search = state().search?.takeIf { it.hits.isNotEmpty() } ?: return
        val index = Math.floorMod(search.activeIndex + delta, search.hits.size)
        update { it.copy(search = search.copy(activeIndex = index)) }
        jumpToPage(search.hits[index].pageIndex)
    }

    // --- Lasso ---

    fun onLassoSelected(pageIndex: Int, strokeIds: Set<String>) {
        update {
            it.copy(lassoSelection = if (strokeIds.isEmpty()) null else ActiveLassoSelection(pageIndex, strokeIds))
        }
    }

    private fun lassoStrokes(): List<VectorStrokeRecord> {
        val pane = state()
        val lasso = pane.lassoSelection ?: return emptyList()
        return pane.pageStrokesMap[lasso.pageIndex].orEmpty().filter { it.strokeId in lasso.strokeIds }
    }

    fun deleteLassoSelection() {
        val lasso = state().lassoSelection ?: return
        val strokes = lassoStrokes()
        clearSelections()
        onStrokesEdited(lasso.pageIndex, strokes, emptyList())
    }

    fun recolorLassoSelection(colorArgb: Int) {
        val lasso = state().lassoSelection ?: return
        val strokes = lassoStrokes()
        onStrokesEdited(lasso.pageIndex, strokes, strokes.map { it.copy(style = it.style.copy(colorArgb = colorArgb)) })
    }

    fun duplicateLassoSelection() {
        val lasso = state().lassoSelection ?: return
        val firstZ = nextZIndex(lasso.pageIndex)
        val copies = lassoStrokes().mapIndexed { i, stroke ->
            StrokeEditing.translate(stroke, DUPLICATE_OFFSET_PT, DUPLICATE_OFFSET_PT)
                .copy(strokeId = UUID.randomUUID().toString(), zIndex = firstZ + i)
        }
        onStrokesEdited(lasso.pageIndex, emptyList(), copies)
        onLassoSelected(lasso.pageIndex, copies.map { it.strokeId }.toSet())
    }

    // --- Text boxes ---

    fun onTextBoxTapped(pageIndex: Int, existing: TextBoxRecord?, at: PdfPoint) {
        val pane = state()
        val doc = pane.document ?: return
        val pageWidth = pane.pageMetricsMap[pageIndex]?.widthPt ?: return
        val draft = if (existing != null) {
            TextBoxDraft(existing, isNew = false)
        } else {
            val left = at.xPt.coerceIn(0f, (pageWidth - MIN_TEXT_WIDTH_PT).coerceAtLeast(0f))
            TextBoxDraft(
                TextBoxRecord(
                    textBoxId = UUID.randomUUID().toString(),
                    documentId = doc.documentId,
                    pageIndex = pageIndex,
                    leftPt = left,
                    topPt = at.yPt.coerceAtLeast(0f),
                    widthPt = (pageWidth - left - TEXT_RIGHT_MARGIN_PT).coerceIn(MIN_TEXT_WIDTH_PT, MAX_TEXT_WIDTH_PT),
                    text = "",
                    fontSizePt = DEFAULT_FONT_SIZE_PT,
                    colorArgb = host.tools.shapeColorArgb,
                    createdAtEpochMs = System.currentTimeMillis(),
                ),
                isNew = true,
            )
        }
        update { it.copy(textBoxDraft = draft) }
    }

    /** Saves the edited text box; blank text deletes it. A null [result] discards the edit. */
    fun finishTextBoxEdit(result: TextBoxRecord?) {
        val draft = state().textBoxDraft ?: return
        update { it.copy(textBoxDraft = null) }
        if (result == null || result == draft.record) return
        val removed = if (draft.isNew) emptyList() else listOf(draft.record)
        val added = if (result.text.isBlank()) emptyList() else listOf(result)
        if (removed.isEmpty() && added.isEmpty()) return
        execute(PageCommand.ChangeTextBoxes(draft.record.pageIndex, removed, added))
    }

    fun onTextBoxMoved(before: TextBoxRecord, after: TextBoxRecord) {
        execute(PageCommand.ChangeTextBoxes(before.pageIndex, listOf(before), listOf(after)))
    }

    private companion object {
        const val COVER_WIDTH_PX = 420
        const val MAX_DETAIL_TILE_PX = 3200
        const val SEARCH_DEBOUNCE_MS = 300L
        const val MIN_QUERY_LENGTH = 2
        const val TEXT_LINE_SIZE_PT = 1.6f
        const val TAPE_TEXT_INSET_PT = 1.5f
        const val DUPLICATE_OFFSET_PT = 14f
        const val MIN_TEXT_WIDTH_PT = 80f
        const val MAX_TEXT_WIDTH_PT = 320f
        const val TEXT_RIGHT_MARGIN_PT = 24f
        const val DEFAULT_FONT_SIZE_PT = 14f
    }
}
