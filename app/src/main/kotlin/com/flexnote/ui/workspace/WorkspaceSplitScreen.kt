package com.flexnote.ui.workspace

import android.app.SearchManager
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import java.text.DateFormat
import java.util.Date
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.flexnote.core.domain.layout.FloatRect
import com.flexnote.core.domain.layout.SplitSide
import com.flexnote.ui.components.FlexNoteTopBar
import com.flexnote.ui.components.FloatingQuickToolPill
import com.flexnote.ui.components.LassoActions
import com.flexnote.ui.components.SelectionActionBar
import com.flexnote.ui.components.TapeStudyBar
import com.flexnote.ui.components.TextBoxEditorDialog
import com.flexnote.ui.components.TextSelectionActions
import com.flexnote.ui.components.launchTextApp
import com.flexnote.ui.components.onPaneTouched
import com.flexnote.ui.components.processTextApps
import com.flexnote.ui.components.TopBarActions
import com.flexnote.ui.library.LibraryScreen
import com.flexnote.ui.notebook.NoteDocumentChooser
import com.flexnote.ui.notebook.NoteDocumentUnavailable
import com.flexnote.ui.notebook.FloatingNotesHeader
import com.flexnote.ui.notebook.FloatingNotesWindow
import com.flexnote.ui.notebook.NotesPaneHeader
import com.flexnote.core.domain.layout.NotesPresentation
import com.flexnote.ui.notebook.StudyNotebookPane
import com.flexnote.ui.reader.PagerCallbacks
import com.flexnote.ui.reader.PagerTools
import com.flexnote.ui.reader.ReaderSidePanel
import com.flexnote.ui.reader.SinglePagePdfPager
import com.flexnote.ui.settings.StylusSettingsPanel
import com.flexnote.ui.settings.ViewSettingsActions
import com.flexnote.ui.state.NotesMode
import com.flexnote.ui.state.PaneId
import com.flexnote.ui.state.RestorePreview
import com.flexnote.ui.state.SidePanelTab
import com.flexnote.ui.state.annotatedPages
import com.flexnote.ui.state.WorkspaceUiState
import com.flexnote.ui.state.WorkspaceViewModel
import com.flexnote.ui.sticky.StickyNoteWindow
import com.flexnote.ui.sticky.StickyPageCallbacks
import com.flexnote.ui.sticky.StickyPageModel
import com.flexnote.ui.theme.isDark

/** Root screen switching between the library and the document workspace. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WorkspaceSplitScreen(
    uiState: WorkspaceUiState,
    viewModel: WorkspaceViewModel,
    onRequestOpenPdf: () -> Unit,
    onRequestExportPdf: () -> Unit,
    onRequestBackup: () -> Unit = {},
    onRequestRestore: () -> Unit = {},
    /** The pen keeps the system bars away; shown as the lock in the top bar. */
    isWritingGuarded: Boolean = false,
) {
    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(uiState.statusMessage) {
        val msg = uiState.statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.dismissStatusMessage()
    }

    val actions = remember(viewModel, onRequestExportPdf, onRequestBackup, onRequestRestore) {
        TopBarActions(
            onOpenLibrary = viewModel::openLibrary,
            onSelectTab = viewModel::openDocument,
            onCloseTab = viewModel::closeTab,
            onTogglePanel = {
                viewModel.showSidePanel(if (viewModel.uiState.value.sidePanel == null) SidePanelTab.PAGES else null)
            },
            onToggleBookmark = viewModel::toggleBookmark,
            onHideAllTapes = viewModel::hideAllTapes,
            onRevealAllTapes = viewModel::revealAllTapes,
            onStudyTapes = viewModel::startTapeStudy,
            onSetViewSettingsOpen = viewModel::setViewSettingsOpen,
            viewSettings = ViewSettingsActions(
                onThemeModeChange = viewModel::setThemeMode,
                onScrollAxis = viewModel::setScrollAxis,
                onPageLayout = viewModel::setPageLayout,
                onCoverAlone = viewModel::setCoverAlone,
                onPageTint = viewModel::setPageTint,
                onPressureWidth = viewModel::setPressureWidth,
                onHoldToSnap = viewModel::setHoldToSnap,
                onTapeAnswerPopup = viewModel::setTapeAnswerPopup,
                onToolbarTools = viewModel::setToolbarTools,
                onToolbarPenSlots = viewModel::setToolbarPenSlots,
            ),
            onToggleNotes = { viewModel.toggleNotes(NotesPresentation.DOCKED) },
            onToggleQuickNotes = { viewModel.toggleNotes(NotesPresentation.FLOATING) },
            onExport = onRequestExportPdf,
            onBackup = onRequestBackup,
            onRestore = onRequestRestore,
            onFullscreen = { viewModel.setFullscreen(true) },
            onOpenSettings = {
                if (viewModel.uiState.value.isShortcutSettingsOpen) {
                    viewModel.closeShortcutSettings()
                } else {
                    viewModel.openShortcutSettings()
                }
            },
            onThemeModeChange = viewModel::setThemeMode,
            onSelectTool = viewModel::setActiveTool,
            onSwitchLastTool = viewModel::switchToLastTool,
            onSelectColor = viewModel::setToolColor,
            onSelectSize = viewModel::setToolSize,
            onPartialEraserChange = viewModel::setPartialEraser,
            onSelectPen = viewModel::selectPen,
            onAddPen = viewModel::addPen,
            onRemovePen = viewModel::removePen,
            onPremiumPenChange = viewModel::setPremiumPen,
            onFountainPenChange = viewModel::setFountainPen,
            onUpdateActivePen = viewModel::updateActivePen,
            onUndo = viewModel::undo,
            onRedo = viewModel::redo,
        )
    }

    val tabDrag = remember(viewModel) { TabDragState(onDrop = viewModel::dropTab) }

    uiState.pendingRestore?.let { RestoreConfirmDialog(it, onConfirm = viewModel::confirmRestore, onCancel = viewModel::cancelRestore) }

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        snackbarHost = { SnackbarHost(snackbarHostState, Modifier.windowInsetsPadding(stableNavigationBars(uiState.isFullscreen))) },
        topBar = {
            if (!uiState.isLibraryOpen && !uiState.isFullscreen) {
                Column(Modifier.background(MaterialTheme.colorScheme.surface).windowInsetsPadding(WindowInsets.statusBarsIgnoringVisibility)) {
                    FlexNoteTopBar(uiState, actions, tabDrag, isWritingGuarded = isWritingGuarded)
                }
            }
        },
    ) { innerPadding ->
        Box(
            Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            if (uiState.isLibraryOpen) {
                BackHandler(enabled = uiState.activeDocument != null) {
                    uiState.activeDocument?.let { viewModel.openDocument(it.documentId) }
                }
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                    LibraryScreen(
                        documents = uiState.documents,
                        prefs = uiState.libraryPrefs,
                        onSortChange = viewModel::setLibrarySort,
                        onFilterChange = viewModel::setLibraryFilter,
                        onListModeChange = viewModel::setLibraryListMode,
                        coverFile = viewModel::coverFile,
                        onOpenDocument = viewModel::openDocument,
                        onToggleFavorite = viewModel::toggleFavorite,
                        onSetFavorite = viewModel::setFavorites,
                        onImportPdf = onRequestOpenPdf,
                        onBackup = onRequestBackup,
                        onRestore = onRequestRestore,
                        isBackupBusy = uiState.backupProgress != null,
                        onCreateNotebook = viewModel::createNotebook,
                        onRename = viewModel::renameDocument,
                        onMoveToFolder = viewModel::moveDocumentToFolder,
                        onDelete = viewModel::deleteDocument,
                        themeMode = uiState.themeMode,
                        onThemeModeChange = viewModel::setThemeMode,
                        modifier = Modifier.safeDrawingPadding(),
                    )
                }
            } else {
                DocumentWorkspace(uiState, viewModel, Modifier.onGloballyPositioned { tabDrag.dropArea = it.boundsInRoot() })
            }
            uiState.backupProgress?.let { BusyOverlay(it) }
            if (uiState.isLoadingDocument || uiState.isExporting) {
                LinearProgressIndicator(
                    Modifier
                        .fillMaxWidth()
                        .then(if (uiState.isLibraryOpen) Modifier.statusBarsPadding() else Modifier),
                )
            }
        }
    }

    TabDragOverlay(tabDrag)

    PaneId.entries.forEach { id ->
        uiState.pane(id).textBoxDraft?.let { draft ->
            TextBoxEditorDialog(draft = draft, onFinish = viewModel.session(id)::finishTextBoxEdit)
        }
    }
}

@Composable
private fun DocumentWorkspace(uiState: WorkspaceUiState, viewModel: WorkspaceViewModel, modifier: Modifier) {
    BackHandler {
        when {
            uiState.isFullscreen -> viewModel.setFullscreen(false)
            uiState.isShortcutSettingsOpen -> viewModel.closeShortcutSettings()
            uiState.openSticky != null -> viewModel.closeSticky()
            uiState.main.hasSelection || uiState.notes.hasSelection -> viewModel.clearSelections()
            uiState.sidePanel != null -> viewModel.showSidePanel(null)
            uiState.isChoosingNoteDocument -> viewModel.setChoosingNoteDocument(false)
            else -> viewModel.openLibrary()
        }
    }

    var areaSize by remember { mutableStateOf(IntSize.Zero) }
    // Which note's part is where on screen, until its window has been placed. Not keyed by the note:
    // the callbacks below outlive a note and would go on writing to the state of an earlier one.
    var stickyPart by remember { mutableStateOf<Pair<String, FloatRect>?>(null) }
    val stickyCallbacks = remember(viewModel) {
        StickyPageCallbacks(
            onOpen = { viewModel.openSticky(it, goToPart = false) },
            onMove = viewModel::moveStickyMarker,
            isStylusEngaged = { viewModel.uiState.value.isStylusEngaged },
            onPartPositioned = { id, rect ->
                val open = viewModel.uiState.value.openSticky
                // Later positions are of no use, and storing them would recompose the workspace while zooming.
                if (open != null && open.note.stickyId == id && open.bounds == null) stickyPart = id to rect
            },
            onClipToSticky = viewModel::clipToSticky,
            onClipToCards = viewModel::clipToCards,
            onDismissClip = viewModel::dismissClip,
        )
    }
    val side = uiState.splitSide
    val density = LocalDensity.current
    Box(modifier.fillMaxSize().onSizeChanged { areaSize = it }) {
        LaunchedEffect(areaSize) {
            if (areaSize.width > 0) viewModel.setWorkspaceWidthDp(areaSize.width / density.density)
        }
        SplitLayout(
            side = side.takeIf { uiState.isNotesDocked },
            mainFraction = uiState.splitRatio,
            onMainResized = { deltaPx ->
                val total = if (side.isHorizontal) areaSize.width else areaSize.height
                viewModel.adjustSplitRatio(deltaPx / total.coerceAtLeast(1))
            },
            modifier = Modifier.fillMaxSize(),
            main = { Reader(uiState, viewModel, stickyCallbacks) },
            second = {
                val insets = if (uiState.isFullscreen) WindowInsets.safeDrawing else stableNavigationBars(false)
                NotesPane(
                    uiState = uiState,
                    viewModel = viewModel,
                    modifier = Modifier.fillMaxSize().windowInsetsPadding(insets.only(outerEdges(side.opposite))),
                )
            },
        )
        if (uiState.isNotesFloating || uiState.openSticky != null) {
            // After the reader, so above it. The reader keeps the full workspace, spreads included.
            var floatArea by remember { mutableStateOf(IntSize.Zero) }
            var floatOrigin by remember { mutableStateOf<Offset?>(null) }
            Box(
                Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(stableNavigationBars(uiState.isFullscreen))
                    .onSizeChanged { floatArea = it }
                    .onGloballyPositioned { floatOrigin = it.positionInRoot() },
            ) {
                if (uiState.isNotesFloating) FloatingNotes(uiState, viewModel, floatArea)
                val part = floatOrigin?.let { origin ->
                    stickyPart?.takeIf { (id, _) -> id == uiState.openSticky?.note?.stickyId }
                        ?.let { (_, rect) -> rect.copy(left = rect.left - origin.x, top = rect.top - origin.y) }
                }
                StickyNoteWindow(uiState, viewModel, uiState.pagerTools(uiState.themeMode.isDark()), floatArea, part)
            }
        }
        if (uiState.isShortcutSettingsOpen) {
            StylusSettingsPanel(
                config = uiState.shortcutConfig,
                telemetry = viewModel.telemetry,
                isListeningForCustomKey = uiState.isListeningForCustomKey,
                onUpdateConfig = viewModel::updateShortcutConfig,
                onToggleListenForCustomKey = viewModel::toggleListenForCustomKey,
                onDismiss = viewModel::closeShortcutSettings,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .fillMaxHeight(),
            )
        }
    }
}

/**
 * The navigation bar's room. While writing, [WritingGuard] hides the bar; this room stays, so the page does
 * not move. In full screen the bars stay away and the room goes to the page.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun stableNavigationBars(isFullscreen: Boolean): WindowInsets =
    if (isFullscreen) WindowInsets.navigationBars else WindowInsets.navigationBarsIgnoringVisibility

/** Edges of a pane that touch the screen border when its neighbor is on [neighbor]. */
private fun outerEdges(neighbor: SplitSide?): WindowInsetsSides {
    var edges = WindowInsetsSides.Horizontal + WindowInsetsSides.Vertical
    if (neighbor == SplitSide.TOP) edges = WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom
    if (neighbor == SplitSide.BOTTOM) edges = WindowInsetsSides.Horizontal + WindowInsetsSides.Top
    if (neighbor == SplitSide.LEFT) edges = WindowInsetsSides.Right + WindowInsetsSides.Vertical
    if (neighbor == SplitSide.RIGHT) edges = WindowInsetsSides.Left + WindowInsetsSides.Vertical
    return edges
}

@Composable
private fun FloatingNotes(uiState: WorkspaceUiState, viewModel: WorkspaceViewModel, areaSize: IntSize) {
    val owner = uiState.main.document
    val noteDocument = uiState.notes.document.takeIf { uiState.isNoteDocumentVisible }
    FloatingNotesWindow(
        areaSize = areaSize,
        bounds = uiState.floatingWindow,
        onBoundsChange = viewModel::setFloatingWindow,
        header = {
            FloatingNotesHeader(
                title = noteDocument?.displayName ?: if (uiState.notesMode == NotesMode.DOCUMENT) "Quick notes" else uiState.notebookTitle,
                notebooks = uiState.documents.filter {
                    it.isNotebook && it.documentId != owner?.documentId && it.documentId != noteDocument?.documentId
                },
                canShowPages = noteDocument != null,
                onExpand = { viewModel.setNotesPresentation(NotesPresentation.DOCKED) },
                onPages = {
                    val session = viewModel.session(PaneId.NOTES)
                    session.showSidePanel(if (uiState.notes.sidePanel == null) SidePanelTab.PAGES else null)
                },
                onAddPage = { viewModel.addNotebookPage(PaneId.NOTES) },
                onPickNotebook = { viewModel.setNotesMode(NotesMode.DOCUMENT); viewModel.attachNoteDocument(it) },
                onNewNotebook = { viewModel.setNotesMode(NotesMode.DOCUMENT); viewModel.setChoosingNoteDocument(true) },
                onShowCards = { viewModel.setNotesMode(NotesMode.CARDS) },
                onDetach = if (noteDocument != null) ({ viewModel.detachNoteDocument() }) else null,
                onClose = viewModel::toggleSplitView,
            )
        },
    ) {
        NotesPaneBody(uiState, viewModel)
    }
}

/** The split pane: study cards, or the note document of the document being read. */
@Composable
private fun NotesPane(uiState: WorkspaceUiState, viewModel: WorkspaceViewModel, modifier: Modifier) {
    Column(modifier) {
        NotesPaneHeader(
            mode = uiState.notesMode,
            noteDocument = uiState.notes.document.takeIf { uiState.isNoteDocumentVisible },
            onSelectMode = viewModel::setNotesMode,
            onAddPage = { viewModel.addNotebookPage(PaneId.NOTES) },
            onChangeDocument = { viewModel.setChoosingNoteDocument(true) },
            onDetachDocument = { viewModel.detachNoteDocument() },
            onClose = viewModel::toggleSplitView,
            onFloat = if (uiState.canFloatNotes) ({ viewModel.setNotesPresentation(NotesPresentation.FLOATING) }) else null,
        )
        NotesPaneBody(uiState, viewModel)
    }
}

@Composable
private fun NotesPaneBody(uiState: WorkspaceUiState, viewModel: WorkspaceViewModel) {
    val owner = uiState.main.document
    run {
        when {
            uiState.notesMode == NotesMode.CARDS || owner == null -> StudyNotebookPane(
                title = uiState.notebookTitle,
                blocks = uiState.noteBlocks,
                onAddNoteBlock = viewModel::addStandaloneNoteBlock,
                onUpdateCommentary = viewModel::updateNoteCommentary,
                onDeleteBlock = viewModel::deleteNoteBlock,
                onBacklinkClick = viewModel::navigateToBacklink,
            )
            uiState.isNoteDocumentVisible -> DocumentPane(PaneId.NOTES, uiState, viewModel, Modifier.fillMaxSize())
            uiState.isChoosingNoteDocument || uiState.needsQuickNotebook ||
                (owner.noteDocumentId == null && !uiState.isLoadingDocument) -> NoteDocumentChooser(
                owner = owner,
                notebooks = uiState.documents.filter {
                    it.isNotebook && it.documentId != owner.documentId && it.documentId != owner.noteDocumentId
                },
                isBusy = uiState.isLoadingDocument,
                onCreate = { title, template -> viewModel.createNoteDocument(title, template) },
                onPick = { viewModel.attachNoteDocument(it) },
                onCancel = when {
                    uiState.isChoosingNoteDocument -> ({ viewModel.setChoosingNoteDocument(false) })
                    uiState.needsQuickNotebook -> viewModel::toggleSplitView
                    else -> null
                },
            )
            else -> NoteDocumentUnavailable(
                isLoading = uiState.isLoadingDocument,
                onRetry = { viewModel.setNotesMode(NotesMode.DOCUMENT) },
                onChoose = { viewModel.setChoosingNoteDocument(true) },
            )
        }
    }
}

/** The shared toolbar, as a page or a sticky note needs it. */
internal fun WorkspaceUiState.pagerTools(systemDark: Boolean) = PagerTools(
    strokeStyle = activeStrokeStyle,
    premiumPen = activePen.premium,
    fountainPen = activePen.fountain,
    penCapture = activePen.capture,
    eraserRadiusPt = eraserRadiusPt,
    isPartialEraser = isPartialEraser,
    showHoverPreview = shortcutConfig.showHoverPreview,
    scribbleToErase = shortcutConfig.scribbleToErase,
    view = viewSettings,
    systemDark = systemDark,
)

/** One editable document with its own search bar, side panel and selection actions. */
@Composable
private fun DocumentPane(
    id: PaneId,
    uiState: WorkspaceUiState,
    viewModel: WorkspaceViewModel,
    modifier: Modifier,
    /** Set for the document being read: only that one has sticky notes. */
    stickyCallbacks: StickyPageCallbacks? = null,
) {
    val context = LocalContext.current
    val pane = uiState.pane(id)
    val session = viewModel.session(id)
    val callbacks = remember(viewModel, id) {
        PagerCallbacks(
            currentStrokeStyle = { viewModel.uiState.value.activeStrokeStyle },
            onExcerptCaptured = { page, rect -> viewModel.onClipFramed(id, page, rect) },
            onStylusPacket = viewModel::onStylusPacketObserved,
            onTelemetry = viewModel::onTelemetryUpdated,
            onOpenPageSearch = {
                viewModel.focusPane(id)
                viewModel.openPageField()
            },
        )
    }
    Column(
        modifier.onPaneTouched { isPen ->
            // A hand resting on the other pane or behind a note while writing must not take the focus.
            val state = viewModel.uiState.value
            if (isPen || (!state.isStylusEngaged && state.openSticky == null)) viewModel.focusPane(id)
        },
    ) {
        if (uiState.isNoteDocumentVisible) {
            // Marks the pane that undo, bookmark and search act on.
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(2.dp)
                    .background(if (uiState.focusedPane == id) MaterialTheme.colorScheme.primary else Color.Transparent),
            )
        }
        Box(Modifier.fillMaxWidth().weight(1f)) {
            SinglePagePdfPager(
                pane = pane,
                session = session,
                tools = uiState.pagerTools(uiState.themeMode.isDark()),
                callbacks = callbacks,
                isPagingLocked = uiState.isStylusEngaged,
                isBehindNote = uiState.openSticky != null,
                preloadedPages = if (id == PaneId.MAIN) 1 else 0,
                allowSpread = id == PaneId.MAIN && !uiState.isNotesDocked,
                stickies = stickyCallbacks?.let { StickyPageModel(uiState.stickyNotes, uiState.openSticky?.note, pane.pendingClip) },
                stickyCallbacks = stickyCallbacks,
                modifier = Modifier.fillMaxSize().then(
                    if (id == PaneId.MAIN) {
                        val neighbor = uiState.splitSide.takeIf { uiState.isNotesDocked }
                        Modifier.windowInsetsPadding(stableNavigationBars(uiState.isFullscreen).only(outerEdges(neighbor)))
                    } else {
                        Modifier
                    },
                ),
            ) { anchor ->
                SelectionActionBar(anchorPx = anchor, modifier = Modifier.fillMaxSize()) {
                    val text = pane.textSelection?.selection?.text
                    if (text != null) {
                        val textApps = remember { context.processTextApps() }
                        TextSelectionActions(
                            highlightColorArgb = uiState.highlighterColorArgb,
                            onCopy = {
                                context.copyText(text)
                                session.clearSelections()
                            },
                            onMarkUp = session::markUpSelection,
                            onAddToNotes = { viewModel.sendSelectionToNotes(id) },
                            onStickyNote = if (stickyCallbacks != null) viewModel::selectionToSticky else null,
                            onTranslate = {
                                if (!context.sendText(Intent.ACTION_TRANSLATE, text)) {
                                    viewModel.showStatus("No translation app is installed")
                                }
                            },
                            onLookUp = {
                                if (!context.sendText(Intent.ACTION_DEFINE, text) &&
                                    !context.sendText(Intent.ACTION_WEB_SEARCH, text)
                                ) {
                                    viewModel.showStatus("No dictionary or search app is installed")
                                }
                            },
                            onWebSearch = {
                                if (!context.sendText(Intent.ACTION_WEB_SEARCH, text)) {
                                    viewModel.showStatus("No browser or search app is installed")
                                }
                            },
                            textApps = textApps,
                            onTextApp = { app ->
                                if (!context.launchTextApp(app, text)) viewModel.showStatus("Could not open ${app.label}")
                            },
                        )
                    } else {
                        LassoActions(
                            onRecolor = session::recolorLassoSelection,
                            onDuplicate = session::duplicateLassoSelection,
                            onDelete = session::deleteLassoSelection,
                        )
                    }
                }
            }

            val document = pane.document
            val panel = pane.sidePanel
            if (document != null && panel != null && !uiState.isFullscreen) {
                val annotated = remember(pane.pageStrokesMap, pane.pageTextBoxesMap) {
                    annotatedPages(pane.pageStrokesMap, pane.pageTextBoxesMap)
                }
                ReaderSidePanel(
                    document = document,
                    selectedTab = panel,
                    currentPageIndex = pane.currentPageIndex,
                    bookmarkedPages = pane.bookmarkedPages,
                    outline = pane.outline,
                    search = pane.search,
                    annotatedPages = annotated,
                    stickyNotes = if (stickyCallbacks != null) uiState.stickyNotes else null,
                    focusRequested = pane.panelFocusRequested,
                    loadThumbnail = session::loadPageBitmap,
                    onSelectTab = session::showSidePanel,
                    onJumpToPage = { session.jumpToPage(it) },
                    onSetBookmarked = session::setPageBookmarked,
                    onAddPage = { viewModel.addNotebookPage(id) },
                    onConsumeFocus = session::consumePanelFocus,
                    onSearchQueryChange = session::setSearchQuery,
                    onSearchStep = session::stepSearchHit,
                    onSelectHit = session::selectSearchHit,
                    onGoToSearchedPage = { session.goToSearchedPage() },
                    onOpenSticky = { viewModel.openSticky(it, goToPart = true) },
                    onClose = { session.showSidePanel(null) },
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .fillMaxHeight()
                        .fillMaxWidth(0.45f)
                        .widthIn(max = 360.dp),
                )
            }

            if (pane.isTapeStudyActive) {
                val (revealed, total) = remember(pane.pageStrokesMap, pane.revealedTapeIds) { session.tapeCounter(pane) }
                TapeStudyBar(
                    revealed = revealed,
                    total = total,
                    onRevealNext = session::revealNextTape,
                    onHideAgain = session::hideLastTape,
                    onRevealAll = session::revealAllTapes,
                    onExit = session::exitTapeStudy,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 18.dp),
                )
            }
        }
    }
}

@Composable
private fun Reader(uiState: WorkspaceUiState, viewModel: WorkspaceViewModel, stickyCallbacks: StickyPageCallbacks) {
    Box(Modifier.fillMaxSize()) {
        DocumentPane(PaneId.MAIN, uiState, viewModel, Modifier.fillMaxSize(), stickyCallbacks)

        // The top bar offers the same actions, so nothing covers the page unless it is hidden.
        if (uiState.isFullscreen) {
            Row(
                modifier = Modifier.align(Alignment.TopEnd).padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (uiState.shortcutConfig.showFloatingFallbackPill) {
                    FloatingQuickToolPill(
                        activeTool = uiState.activeTool,
                        canUndo = uiState.undoRedoState.canUndo,
                        canRedo = uiState.undoRedoState.canRedo,
                        onToggleEraser = viewModel::toggleEraserQuick,
                        onSwitchLastTool = viewModel::switchToLastTool,
                        onUndo = viewModel::undo,
                        onRedo = viewModel::redo,
                    )
                }
                SmallFloatingActionButton(onClick = { viewModel.setFullscreen(false) }) {
                    Icon(Icons.Default.FullscreenExit, contentDescription = "Exit full screen")
                }
            }
        }
    }
}

private fun Context.copyText(text: String) {
    getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("FlexNote", text))
}

/** Hands the selected text to another app; false when none can handle [action]. */
private fun Context.sendText(action: String, text: String): Boolean = try {
    val extra = if (action == Intent.ACTION_WEB_SEARCH) SearchManager.QUERY else Intent.EXTRA_TEXT
    startActivity(Intent(action).putExtra(extra, text))
    true
} catch (_: ActivityNotFoundException) {
    false
}

/** Blocks the screen while a backup or restore runs: an edit made now could miss the archive or be replaced. */
@Composable
private fun BusyOverlay(label: String) {
    BackHandler {}
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.45f))
            // Swallows every touch so nothing underneath reacts.
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) awaitPointerEvent().changes.forEach { it.consume() }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface, shadowElevation = 6.dp) {
            Row(
                Modifier.padding(horizontal = 28.dp, vertical = 22.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 3.dp)
                Text(label, style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}

@Composable
private fun RestoreConfirmDialog(preview: RestorePreview, onConfirm: () -> Unit, onCancel: () -> Unit) {
    val date = remember(preview.createdAtEpochMs) {
        DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(preview.createdAtEpochMs))
    }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("Restore this backup?") },
        text = {
            Text(
                "Restoring replaces your current library with the backup from $date: " +
                    "${preview.documentCount} documents and ${preview.strokeCount} strokes." +
                    (if (preview.skippedDocuments > 0) " ${preview.skippedDocuments} PDF(s) were not saved in it, only their annotations." else "") +
                    "\n\nA safety copy of what you have now is saved first, and the app restarts to finish.",
            )
        },
        confirmButton = { TextButton(onClick = onConfirm) { Text("Replace library") } },
        dismissButton = { TextButton(onClick = onCancel) { Text("Cancel") } },
    )
}
