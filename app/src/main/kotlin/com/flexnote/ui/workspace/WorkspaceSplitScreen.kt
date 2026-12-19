package com.flexnote.ui.workspace

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.flexnote.ui.components.FlexNoteTopBar
import com.flexnote.ui.components.FloatingQuickToolPill
import com.flexnote.ui.notebook.StudyNotebookPane
import com.flexnote.ui.reader.SinglePagePdfPager
import com.flexnote.ui.settings.StylusShortcutSettingsSheet
import com.flexnote.ui.state.WorkspaceUiState
import com.flexnote.ui.state.WorkspaceViewModel

/**
 * Root tablet workspace shell integrating:
 * - Single-row annotation/navigation toolbar
 * - Single-page horizontal snap PDF reader
 * - Resizable side-by-side Study Notebook with tappable source backlinks
 * - Edge-docked floating fallback pill
 * - Stylus hardware shortcut settings & telemetry sheet
 */
@Composable
fun WorkspaceSplitScreen(
    uiState: WorkspaceUiState,
    viewModel: WorkspaceViewModel,
    onRequestOpenPdf: () -> Unit,
    onRequestExportPdf: () -> Unit,
) {
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(uiState.statusMessage) {
        val msg = uiState.statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.dismissStatusMessage()
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            Column {
                FlexNoteTopBar(
                    documentTitle = uiState.activeDocument?.displayName ?: "FlexNote",
                    activeTool = uiState.activeTool,
                    penColorArgb = uiState.penColorArgb,
                    highlighterColorArgb = uiState.highlighterColorArgb,
                    canUndo = uiState.undoRedoState.canUndo,
                    canRedo = uiState.undoRedoState.canRedo,
                    isSplitViewEnabled = uiState.isSplitViewEnabled,
                    isExporting = uiState.isExporting,
                    onOpenPdfClick = onRequestOpenPdf,
                    onSelectTool = viewModel::setActiveTool,
                    onSelectPenColor = viewModel::setPenColor,
                    onSelectHighlighterColor = viewModel::setHighlighterColor,
                    onUndoClick = viewModel::undo,
                    onRedoClick = viewModel::redo,
                    onToggleSplitView = viewModel::toggleSplitView,
                    onExportPdfClick = onRequestExportPdf,
                    onOpenStylusSettings = viewModel::openShortcutSettings,
                )
                if (uiState.isLoadingDocument || uiState.isExporting) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
        },
    ) { innerPadding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            val totalWidthPx = with(LocalDensity.current) { maxWidth.toPx().coerceAtLeast(1f) }
            val doc = uiState.activeDocument

            Row(modifier = Modifier.fillMaxSize()) {
                val readerModifier = if (uiState.isSplitViewEnabled) {
                    Modifier
                        .weight(uiState.splitRatio)
                        .fillMaxHeight()
                } else {
                    Modifier.fillMaxSize()
                }

                Box(modifier = readerModifier) {
                    SinglePagePdfPager(
                        documentId = doc?.documentId ?: "",
                        pageCount = doc?.pageCount ?: 0,
                        currentPageIndex = uiState.currentPageIndex,
                        activeStrokeStyle = uiState.activeStrokeStyle,
                        pageStrokesMap = uiState.pageStrokesMap,
                        isStylusEngaged = uiState.isStylusEngaged,
                        isCurrentPageZoomed = uiState.isCurrentPageZoomed,
                        backlinkFocusRequest = uiState.backlinkFocusRequest,
                        loadPageBitmap = viewModel::loadPageBitmap,
                        getPageMetrics = viewModel::getPageMetrics,
                        onPageChanged = viewModel::onPageChanged,
                        onStrokeCommitted = viewModel::onStrokeCommitted,
                        onStrokesErased = viewModel::onStrokesErased,
                        onExcerptCaptured = viewModel::captureExcerpt,
                        onUndoRequested = viewModel::undo,
                        onRedoRequested = viewModel::redo,
                        onStylusEngagementChanged = viewModel::setStylusEngaged,
                        onCurrentPageZoomChanged = viewModel::setCurrentPageZoomed,
                        onStylusPacketObserved = viewModel::onStylusPacketObserved,
                        onTelemetryUpdated = viewModel::onTelemetryUpdated,
                        onBacklinkFocusConsumed = viewModel::clearBacklinkFocusRequest,
                        modifier = Modifier.fillMaxSize(),
                    )

                    if (uiState.shortcutConfig.showFloatingFallbackPill) {
                        FloatingQuickToolPill(
                            activeTool = uiState.activeTool,
                            canUndo = uiState.undoRedoState.canUndo,
                            canRedo = uiState.undoRedoState.canRedo,
                            onToggleEraser = viewModel::toggleEraserQuick,
                            onSwitchLastTool = viewModel::switchToLastTool,
                            onUndo = viewModel::undo,
                            onRedo = viewModel::redo,
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .padding(end = 10.dp),
                        )
                    }
                }

                if (uiState.isSplitViewEnabled) {
                    // Draggable vertical divider clamped to 0.35..0.65 split ratio.
                    Box(
                        modifier = Modifier
                            .width(10.dp)
                            .fillMaxHeight()
                            .background(Color(0xFFE2E8F0))
                            .pointerInput(totalWidthPx, uiState.splitRatio) {
                                detectHorizontalDragGestures { _, dragAmount ->
                                    val deltaRatio = dragAmount / totalWidthPx
                                    viewModel.updateSplitRatio(uiState.splitRatio + deltaRatio)
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .width(3.dp)
                                .height(48.dp)
                                .background(Color(0xFF94A3B8), shape = RoundedCornerShape(2.dp)),
                        )
                    }

                    StudyNotebookPane(
                        title = uiState.notebookTitle,
                        blocks = uiState.noteBlocks,
                        onAddNoteBlock = viewModel::addStandaloneNoteBlock,
                        onUpdateCommentary = viewModel::updateNoteCommentary,
                        onDeleteBlock = viewModel::deleteNoteBlock,
                        onBacklinkClick = viewModel::navigateToBacklink,
                        modifier = Modifier
                            .weight(1f - uiState.splitRatio)
                            .fillMaxHeight(),
                    )
                }
            }
        }
    }

    if (uiState.isShortcutSettingsOpen) {
        StylusShortcutSettingsSheet(
            config = uiState.shortcutConfig,
            telemetry = uiState.stylusTelemetry,
            isListeningForCustomKey = uiState.isListeningForCustomKey,
            onUpdateConfig = viewModel::updateShortcutConfig,
            onToggleListenForCustomKey = viewModel::toggleListenForCustomKey,
            onDismiss = viewModel::closeShortcutSettings,
        )
    }
}
