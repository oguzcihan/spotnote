package com.flexnote.ui.state

import com.flexnote.core.domain.history.UndoRedoState
import com.flexnote.core.domain.input.StylusShortcutConfig
import com.flexnote.core.domain.input.StylusTelemetrySnapshot
import com.flexnote.core.domain.model.DocumentRecord
import com.flexnote.core.domain.model.DrawingTool
import com.flexnote.core.domain.model.NoteBlock
import com.flexnote.core.domain.model.PdfPageMetrics
import com.flexnote.core.domain.model.PdfRect
import com.flexnote.core.domain.model.StrokeStyle
import com.flexnote.core.domain.model.VectorStrokeRecord

/**
 * Pending animated backlink navigation directive consumed by [com.flexnote.ui.reader.SinglePagePdfPager].
 */
data class BacklinkFocusRequest(
    val requestId: Long,
    val pageIndex: Int,
    val rectPt: PdfRect,
)

/**
 * Explicit immutable UI contract for the entire FlexNote tablet workspace.
 */
data class WorkspaceUiState(
    val activeDocument: DocumentRecord? = null,
    val currentPageIndex: Int = 0,
    val pageMetricsMap: Map<Int, PdfPageMetrics> = emptyMap(),
    val pageStrokesMap: Map<Int, List<VectorStrokeRecord>> = emptyMap(),
    val activeTool: DrawingTool = DrawingTool.PEN,
    val penColorArgb: Int = 0xFF0F172A.toInt(),
    val penSizePt: Float = 2.4f,
    val highlighterColorArgb: Int = 0xFFFDE047.toInt(),
    val highlighterSizePt: Float = 16.0f,
    val undoRedoState: UndoRedoState = UndoRedoState(),
    val isStylusEngaged: Boolean = false,
    val isCurrentPageZoomed: Boolean = false,
    val isSplitViewEnabled: Boolean = false,
    val splitRatio: Float = 0.62f,
    val activeNotebookId: String = "default-study-notebook",
    val notebookTitle: String = "Study Notes",
    val noteBlocks: List<NoteBlock> = emptyList(),
    val backlinkFocusRequest: BacklinkFocusRequest? = null,
    val shortcutConfig: StylusShortcutConfig = StylusShortcutConfig(),
    val stylusTelemetry: StylusTelemetrySnapshot = StylusTelemetrySnapshot(),
    val isShortcutSettingsOpen: Boolean = false,
    val isListeningForCustomKey: Boolean = false,
    val statusMessage: String? = null,
    val isExporting: Boolean = false,
    val isLoadingDocument: Boolean = false,
) {
    val activeStrokeStyle: StrokeStyle
        get() = when (activeTool) {
            DrawingTool.PEN -> StrokeStyle(DrawingTool.PEN, penColorArgb, penSizePt, opacity = 1.0f)
            DrawingTool.HIGHLIGHTER -> StrokeStyle(DrawingTool.HIGHLIGHTER, highlighterColorArgb, highlighterSizePt, opacity = 0.38f)
            DrawingTool.ERASER -> StrokeStyle(DrawingTool.ERASER, 0xFF64748B.toInt(), 14f, opacity = 1.0f)
            DrawingTool.EXCERPT_SELECT -> StrokeStyle(DrawingTool.EXCERPT_SELECT, 0xFF1A56A0.toInt(), 2f, opacity = 1.0f)
        }
}
