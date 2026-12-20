package com.spotnote.ui.state

import com.spotnote.core.data.preferences.ThemeMode
import com.spotnote.core.domain.model.ToolbarLayout
import com.spotnote.core.domain.model.ViewSettings
import com.spotnote.core.domain.history.UndoRedoState
import com.spotnote.core.domain.input.PenPreset
import com.spotnote.core.domain.input.PenType
import com.spotnote.core.domain.input.StylusShortcutConfig
import com.spotnote.core.domain.layout.FloatingWindowFractions
import com.spotnote.core.domain.layout.NotesPresentation
import com.spotnote.core.domain.layout.SplitSide
import com.spotnote.core.domain.model.DocumentRecord
import com.spotnote.core.domain.model.DrawingTool
import com.spotnote.core.domain.model.NoteBlock
import com.spotnote.core.domain.model.OutlineEntry
import com.spotnote.core.domain.model.PdfPageMetrics
import com.spotnote.core.domain.model.PdfRect
import com.spotnote.core.domain.model.StickyNote
import com.spotnote.core.domain.model.StrokeStyle
import com.spotnote.core.domain.model.TextBoxRecord
import com.spotnote.core.domain.model.VectorStrokeRecord
import com.spotnote.core.domain.text.TextSearchHit
import com.spotnote.core.domain.text.TextSelection

/**
 * Pending page jump consumed by [com.spotnote.ui.reader.SinglePagePdfPager]. With a [rectPt] the
 * viewport also zooms to that region and pulses a highlight.
 */
data class PageFocusRequest(
    val requestId: Long,
    val pageIndex: Int,
    val rectPt: PdfRect? = null,
    /** False pulses [rectPt] without zooming the viewport to it. */
    val zoomToRect: Boolean = true,
)

data class ActiveTextSelection(val pageIndex: Int, val selection: TextSelection)

data class ActiveLassoSelection(val pageIndex: Int, val strokeIds: Set<String>)

/** An area framed with Clip, waiting for the choice between a card and a sticky note. */
data class PendingClip(val pageIndex: Int, val rectPt: PdfRect)

/** The sticky note on screen; see [StickyNoteSession]. */
data class OpenSticky(
    val note: StickyNote,
    val strokes: List<VectorStrokeRecord> = emptyList(),
    val undoRedoState: UndoRedoState = UndoRedoState(),
    val lassoStrokeIds: Set<String> = emptySet(),
    val isStylusEngaged: Boolean = false,
    /** Null until the window has been placed beside its part. */
    val bounds: FloatingWindowFractions? = null,
)

data class TextBoxDraft(val record: TextBoxRecord, val isNew: Boolean)

/** Tabs of the page navigator, in display order. [label] doubles as the icon description. */
enum class SidePanelTab(val label: String) {
    SEARCH("Search"),
    PAGES("Pages"),
    OUTLINE("Outline"),
    BOOKMARKS("Bookmarks"),
    ANNOTATED("Annotated pages"),
    STICKIES("Sticky notes"),
}

enum class TextMarkup { HIGHLIGHT, UNDERLINE, STRIKETHROUGH, TAPE }

data class SearchState(
    val query: String = "",
    val hits: List<TextSearchHit> = emptyList(),
    val activeIndex: Int = 0,
    val isRunning: Boolean = false,
    /** 1-based page the query names, such as `12` or `page 12`; null for ordinary text. */
    val pageNumber: Int? = null,
    val pageCount: Int = 0,
) {
    val activeHit: TextSearchHit? get() = hits.getOrNull(activeIndex)

    /** Page to open for a page query, or null when the document has no such page. */
    val pageJumpIndex: Int? get() = pageNumber?.takeIf { it in 1..pageCount }?.minus(1)
}

/** The two places a document can be open in. */
enum class PaneId { MAIN, NOTES }

/** What the split pane shows: the study cards or the note document. */
enum class NotesMode(val label: String) { CARDS("Cards"), DOCUMENT("Note") }

/** Everything that belongs to one open document; see [DocumentSession]. */
data class DocumentPaneState(
    val document: DocumentRecord? = null,
    val currentPageIndex: Int = 0,
    val pageMetricsMap: Map<Int, PdfPageMetrics> = emptyMap(),
    val pageStrokesMap: Map<Int, List<VectorStrokeRecord>> = emptyMap(),
    val pageTextBoxesMap: Map<Int, List<TextBoxRecord>> = emptyMap(),
    val undoRedoState: UndoRedoState = UndoRedoState(),
    val isStylusEngaged: Boolean = false,
    val isCurrentPageZoomed: Boolean = false,
    val pageFocusRequest: PageFocusRequest? = null,
    val textSelection: ActiveTextSelection? = null,
    val lassoSelection: ActiveLassoSelection? = null,
    val pendingClip: PendingClip? = null,
    val textBoxDraft: TextBoxDraft? = null,
    val sidePanel: SidePanelTab? = null,
    /** The panel was opened for typing: its field takes the focus once, then this is cleared. */
    val panelFocusRequested: Boolean = false,
    val bookmarkedPages: List<Int> = emptyList(),
    /** Null until the outline of the document has been read. */
    val outline: List<OutlineEntry>? = null,
    val search: SearchState? = null,
    /**
     * Tapes currently peeked at, oldest first. Viewing state only: never persisted and never an undo
     * step, so every tape is covered again whenever the document is opened.
     */
    val revealedTapeIds: List<String> = emptyList(),
    /** Study-tapes mode: the floating step-through control is shown. */
    val isTapeStudyActive: Boolean = false,
) {
    val hasSelection: Boolean get() = textSelection != null || lassoSelection != null || pendingClip != null
}

/**
 * Explicit immutable UI contract for the entire Spotnote tablet workspace.
 */
data class WorkspaceUiState(
    val isLibraryOpen: Boolean = false,
    val documents: List<DocumentRecord> = emptyList(),
    val libraryPrefs: com.spotnote.core.domain.model.LibraryViewPrefs = com.spotnote.core.domain.model.LibraryViewPrefs(),
    val openTabIds: List<String> = emptyList(),
    /** The document being read. Tabs, export and the library refer to this pane. */
    val main: DocumentPaneState = DocumentPaneState(),
    /** The note document opened beside it. */
    val notes: DocumentPaneState = DocumentPaneState(),
    val lastTouchedPane: PaneId = PaneId.MAIN,
    /** Sticky notes of the document being read, in reading order. */
    val stickyNotes: List<StickyNote> = emptyList(),
    val openSticky: OpenSticky? = null,
    /** The open sticky note was touched last, so undo and redo belong to it. */
    val isStickyFocused: Boolean = false,
    val stickyWidthDp: Float = 400f,
    val stickyHeightDp: Float = 480f,
    val activeTool: DrawingTool = DrawingTool.PEN,
    /** Never empty. */
    val pens: List<PenPreset> = PenPreset.starterSet(),
    val activePenId: String = pens.first().id,
    val shapeColorArgb: Int = PenPreset.DEFAULT_COLOR_ARGB,
    val shapeSizePt: Float = PenPreset.DEFAULT_SIZE_PT,
    val highlighterColorArgb: Int = 0xFFFDE047.toInt(),
    val highlighterSizePt: Float = 16.0f,
    /** Colours last used for ink, newest first. */
    val recentColors: List<Int> = emptyList(),
    val eraserRadiusPt: Float = 10f,
    val isPartialEraser: Boolean = false,
    /** The notes are open, docked or floating (see [notesPresentation]). */
    val isSplitViewEnabled: Boolean = false,
    /** Last used presentation; [effectiveNotesPresentation] is what is shown. */
    val notesPresentation: NotesPresentation = NotesPresentation.DOCKED,
    val floatingWindow: FloatingWindowFractions = FloatingWindowFractions(),
    /** Width of the document workspace; NaN until measured. */
    val workspaceWidthDp: Float = Float.NaN,
    val notesMode: NotesMode = NotesMode.DOCUMENT,
    /** The user is picking another note document although one is attached. */
    val isChoosingNoteDocument: Boolean = false,
    /** Share of the main document. */
    val splitRatio: Float = 0.62f,
    val splitSide: SplitSide = SplitSide.RIGHT,
    val activeNotebookId: String = "default-study-notebook",
    val notebookTitle: String = "Study Notes",
    val noteBlocks: List<NoteBlock> = emptyList(),
    val isFullscreen: Boolean = false,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val viewSettings: ViewSettings = ViewSettings(),
    val toolbarLayout: ToolbarLayout = ToolbarLayout(),
    val isViewSettingsOpen: Boolean = false,
    val shortcutConfig: StylusShortcutConfig = StylusShortcutConfig(),
    val isShortcutSettingsOpen: Boolean = false,
    val isListeningForCustomKey: Boolean = false,
    val statusMessage: String? = null,
    val isExporting: Boolean = false,
    /** Label of a running backup or restore. The screen is blocked meanwhile: edits made now would be lost. */
    val backupProgress: String? = null,
    /** A validated archive waiting for the user to confirm replacing the library. */
    val pendingRestore: RestorePreview? = null,
    val isLoadingDocument: Boolean = false,
) {
    val canFloatNotes: Boolean get() = NotesPresentation.canFloat(workspaceWidthDp)

    val effectiveNotesPresentation: NotesPresentation
        get() = NotesPresentation.resolve(notesPresentation, workspaceWidthDp)

    /** The split view is on screen: the reader shares the workspace. */
    val isNotesDocked: Boolean get() = isSplitViewEnabled && effectiveNotesPresentation == NotesPresentation.DOCKED

    /** The notes float over a full-size reader. */
    val isNotesFloating: Boolean get() = isSplitViewEnabled && effectiveNotesPresentation == NotesPresentation.FLOATING

    val isNoteDocumentVisible: Boolean
        get() = isSplitViewEnabled && notesMode == NotesMode.DOCUMENT && notes.document != null && !isChoosingNoteDocument &&
            !needsQuickNotebook

    /**
     * Floating quick notes only ever show a notebook. When the document paired with the one being
     * read is a PDF (paired by dropping its tab), the window offers to pick or create a notebook.
     */
    val needsQuickNotebook: Boolean
        get() = isNotesFloating && notesMode == NotesMode.DOCUMENT && notes.document?.isNotebook == false

    /** Undo, bookmark, search and the side panel act on this pane: the one touched last. */
    val focusedPane: PaneId
        get() = if (lastTouchedPane == PaneId.NOTES && isNoteDocumentVisible) PaneId.NOTES else PaneId.MAIN

    val focused: DocumentPaneState get() = pane(focusedPane)

    fun pane(id: PaneId): DocumentPaneState = if (id == PaneId.NOTES) notes else main

    /** The pen is in use in a pane or the sticky note; a resting hand must not turn pages meanwhile. */
    val isStylusEngaged: Boolean
        get() = main.isStylusEngaged || notes.isStylusEngaged || openSticky?.isStylusEngaged == true

    // The shared toolbar shows the document being read and the state of the focused pane.
    val activeDocument: DocumentRecord? get() = main.document
    val currentPageIndex: Int get() = focused.currentPageIndex
    val bookmarkedPages: List<Int> get() = focused.bookmarkedPages
    val undoRedoState: UndoRedoState
        get() = openSticky?.takeIf { isStickyFocused }?.undoRedoState ?: focused.undoRedoState
    val search: SearchState? get() = focused.search
    val sidePanel: SidePanelTab? get() = focused.sidePanel

    val openTabs: List<DocumentRecord>
        get() = openTabIds.mapNotNull { id -> documents.firstOrNull { it.documentId == id } }

    val activePen: PenPreset get() = pens.firstOrNull { it.id == activePenId } ?: pens.first()

    val activeStrokeStyle: StrokeStyle
        get() = when (activeTool) {
            DrawingTool.PEN -> {
                val pen = activePen
                val ink = when (pen.type) {
                    PenType.STANDARD -> DrawingTool.PEN
                    PenType.FOUNTAIN -> DrawingTool.FOUNTAIN_PEN
                    PenType.PREMIUM -> DrawingTool.PREMIUM_PEN
                }
                StrokeStyle(ink, pen.colorArgb, pen.sizePt, opacity = 1.0f)
            }
            DrawingTool.SHAPE -> StrokeStyle(activeTool, shapeColorArgb, shapeSizePt, opacity = 1.0f)
            DrawingTool.HIGHLIGHTER ->
                StrokeStyle(activeTool, highlighterColorArgb, highlighterSizePt, opacity = HIGHLIGHTER_OPACITY)
            DrawingTool.MASK -> StrokeStyle(activeTool, MASK_COLOR_ARGB, MASK_SIZE_PT, opacity = 1.0f)
            else -> StrokeStyle(activeTool, 0xFF1A56A0.toInt(), 2f, opacity = 1.0f)
        }

    companion object {
        val PEN_SIZES = 0.8f..8f
        val HIGHLIGHTER_SIZES = 6f..32f
        val ERASER_SIZES = 3f..28f
        const val HIGHLIGHTER_OPACITY = 0.38f
        const val MASK_SIZE_PT = 20f
        const val MASK_COLOR_ARGB = 0xFFF2B8A0.toInt()
        const val STICKY_MIN_WIDTH_DP = 280f
        const val STICKY_MIN_HEIGHT_DP = 320f
    }
}

/** What the restore dialog tells the user about the archive. */
data class RestorePreview(
    val documentCount: Int,
    val strokeCount: Int,
    val createdAtEpochMs: Long,
    val appVersionName: String,
    val skippedDocuments: Int,
)
