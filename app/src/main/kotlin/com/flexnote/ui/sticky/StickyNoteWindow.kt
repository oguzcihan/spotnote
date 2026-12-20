package com.flexnote.ui.sticky

import android.graphics.RectF
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.flexnote.core.domain.layout.FloatRect
import com.flexnote.core.domain.layout.FloatingWindowBounds
import com.flexnote.core.domain.layout.FloatingWindowFractions
import com.flexnote.core.domain.model.PageTone
import com.flexnote.core.domain.model.StickyColor
import com.flexnote.core.domain.model.StickyNote
import com.flexnote.core.domain.sticky.StickyPaper
import com.flexnote.core.domain.sticky.StickyPlacement
import com.flexnote.core.domain.sticky.StickyTitle
import com.flexnote.ui.components.LassoActions
import com.flexnote.ui.components.SelectionActionBar
import com.flexnote.ui.components.onPaneTouched
import com.flexnote.ui.notebook.FloatingNotesWindow
import com.flexnote.ui.reader.IsolatedTouchView
import com.flexnote.ui.reader.PagerTools
import com.flexnote.ui.reader.PaperStyle
import com.flexnote.ui.reader.PdfInkPageView
import com.flexnote.ui.state.OpenSticky
import com.flexnote.ui.state.WorkspaceUiState
import com.flexnote.ui.state.WorkspaceViewModel
import kotlinx.coroutines.delay

private val HEADER_INK = Color(0xFF1F2933)
private val HEADER_BUTTON = 40.dp
private val PART_GAP = 12.dp

/** How long to wait for the position of a part that may not be on screen. */
private const val PLACEMENT_TIMEOUT_MS = 500L

/** Title of a note for lists and headers; the page is named once, also when it is the title. */
internal fun StickyNote.titleWithPage(): String =
    if (title == StickyTitle.from(null, pageIndex)) title else "$title · p. ${pageIndex + 1}"

/**
 * The open sticky note, in a window over the workspace of [areaSize]. It opens beside [partInArea],
 * the visible part it belongs to, in pixels of that workspace.
 */
@Composable
fun StickyNoteWindow(
    uiState: WorkspaceUiState,
    viewModel: WorkspaceViewModel,
    tools: PagerTools,
    areaSize: IntSize,
    partInArea: FloatRect?,
) {
    val sticky = uiState.openSticky ?: return
    val density = LocalDensity.current
    // Every note gets a view of its own, so that ink can never be reported for another note.
    key(sticky.note.stickyId) {
        val bounds = sticky.bounds
        LaunchedEffect(bounds == null, partInArea != null, areaSize) {
            if (bounds != null || areaSize.width <= 0 || areaSize.height <= 0) return@LaunchedEffect
            val place = if (partInArea == null) {
                delay(PLACEMENT_TIMEOUT_MS)
                FloatingWindowFractions()
            } else {
                with(density) {
                    val areaWidth = areaSize.width.toFloat()
                    val areaHeight = areaSize.height.toFloat()
                    val rect = StickyPlacement.beside(
                        partInArea, uiState.stickyWidthDp.dp.toPx(), uiState.stickyHeightDp.dp.toPx(),
                        areaWidth, areaHeight, PART_GAP.toPx(),
                    )
                    FloatingWindowBounds.toFractions(rect, areaWidth, areaHeight)
                }
            }
            viewModel.stickies.setBounds(place)
        }
        if (bounds != null) {
            val color = sticky.note.color
            val onTouched = { isPen: Boolean ->
                // A hand resting on the note while writing on the page must not take the focus.
                if (isPen || !viewModel.uiState.value.isStylusEngaged) viewModel.focusSticky()
            }
            FloatingNotesWindow(
                areaSize = areaSize,
                bounds = bounds,
                onBoundsChange = viewModel.stickies::setBounds,
                onResized = { rect -> with(density) { viewModel.setStickySize(rect.width.toDp().value, rect.height.toDp().value) } },
                headerColor = Color(color.lineArgb),
                pageColor = Color(color.paperArgb),
                header = {
                    Row(Modifier.fillMaxSize().onPaneTouched(onTouched), verticalAlignment = Alignment.CenterVertically) {
                        StickyHeader(sticky.note, viewModel, Modifier.weight(1f))
                    }
                },
            ) {
                StickySheet(sticky, viewModel, tools, Modifier.fillMaxSize().onPaneTouched(onTouched))
            }
        }
    }
}

@Composable
private fun StickyHeader(note: StickyNote, viewModel: WorkspaceViewModel, titleModifier: Modifier) {
    var isMenuOpen by remember { mutableStateOf(false) }
    var isRenaming by remember { mutableStateOf(false) }
    var isDeleting by remember { mutableStateOf(false) }

    Box(Modifier.padding(start = 12.dp, end = 4.dp).size(14.dp).background(Color(note.color.markerArgb), CircleShape))
    Box(titleModifier) {
        Text(
            note.titleWithPage(),
            color = HEADER_INK,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClickLabel = "Go to its page", onClick = viewModel::goToStickyPart)
                .padding(horizontal = 6.dp, vertical = 8.dp),
        )
    }
    Box {
        IconButton(onClick = { isMenuOpen = true }, modifier = Modifier.size(HEADER_BUTTON)) {
            Icon(Icons.Default.MoreVert, "Sticky note options", tint = HEADER_INK, modifier = Modifier.size(20.dp))
        }
        DropdownMenu(expanded = isMenuOpen, onDismissRequest = { isMenuOpen = false }) {
            DropdownMenuItem(text = { Text("Rename") }, onClick = { isMenuOpen = false; isRenaming = true })
            Row(Modifier.padding(horizontal = 6.dp)) {
                StickyColor.entries.forEach { color ->
                    ColorDot(color, isSelected = color == note.color) {
                        isMenuOpen = false
                        viewModel.stickies.setColor(color)
                    }
                }
            }
            DropdownMenuItem(
                text = { Text("Delete", color = MaterialTheme.colorScheme.error) },
                onClick = { isMenuOpen = false; isDeleting = true },
            )
        }
    }
    IconButton(onClick = viewModel::closeSticky, modifier = Modifier.size(HEADER_BUTTON)) {
        Icon(Icons.Default.Close, "Close sticky note", tint = HEADER_INK, modifier = Modifier.size(18.dp))
    }

    if (isRenaming) {
        var title by remember { mutableStateOf(note.title) }
        AlertDialog(
            onDismissRequest = { isRenaming = false },
            title = { Text("Rename") },
            text = { OutlinedTextField(value = title, onValueChange = { title = it }, singleLine = true) },
            confirmButton = {
                TextButton(enabled = title.isNotBlank(), onClick = { isRenaming = false; viewModel.stickies.rename(title) }) {
                    Text("Rename")
                }
            },
            dismissButton = { TextButton(onClick = { isRenaming = false }) { Text("Cancel") } },
        )
    }
    if (isDeleting) {
        AlertDialog(
            onDismissRequest = { isDeleting = false },
            title = { Text("Delete this sticky note?") },
            text = { Text("Its handwriting will be removed. The document is not changed.") },
            confirmButton = {
                TextButton(onClick = { isDeleting = false; viewModel.stickies.delete() }) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { isDeleting = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun ColorDot(color: StickyColor, isSelected: Boolean, onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(40.dp)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics {
                contentDescription = color.label
                selected = isSelected
            },
    ) {
        val outline = if (isSelected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outlineVariant
        Box(
            Modifier
                .size(24.dp)
                .background(Color(color.markerArgb), CircleShape)
                .border(if (isSelected) 2.5.dp else 1.dp, outline, CircleShape),
        )
    }
}

/** The paper: the ink view of a page, without a PDF behind it. */
@Composable
private fun StickySheet(sticky: OpenSticky, viewModel: WorkspaceViewModel, tools: PagerTools, modifier: Modifier) {
    val stickies = viewModel.stickies
    val note = sticky.note
    val inkView = remember { arrayOfNulls<PdfInkPageView>(1) }
    var anchor by remember { mutableStateOf<RectF?>(null) }
    val paper = remember(note.color) { PaperStyle(fillArgb = note.color.paperArgb, lineArgb = note.color.lineArgb) }

    DisposableEffect(Unit) {
        val flusher: () -> Unit = { inkView[0]?.flushPendingEdits() }
        stickies.inkFlusher = flusher
        onDispose { if (stickies.inkFlusher === flusher) stickies.inkFlusher = null }
    }
    // The process may be gone before the pause after which the view reports on its own.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { stickies.flushInk() }

    BoxWithConstraints(modifier) {
        val heightPt = StickyPaper.displayHeight(
            note.paperHeightPt, constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat(),
        )
        IsolatedTouchView(
            factory = { ctx ->
                PdfInkPageView(ctx).apply {
                    inkView[0] = this
                    strokeStyleProvider = { viewModel.uiState.value.activeStrokeStyle }
                    onStrokesEdited = { removed, added -> stickies.onStrokesEdited(note.stickyId, removed, added) }
                    onLassoSelected = stickies::onLassoSelected
                    onSelectionAnchorChanged = { anchor = it }
                    onUndoRequested = stickies::undo
                    onRedoRequested = stickies::redo
                    onStylusEngagementChanged = stickies::setStylusEngaged
                    onStylusPacketObserved = viewModel::onStylusPacketObserved
                    onTelemetryUpdated = viewModel::onTelemetryUpdated
                }
            },
            update = { view ->
                view.setPaper(paper)
                view.bindPage(note.stickyId, 0, StickyPaper.WIDTH_PT, heightPt)
                view.setTone(PageTone.NONE)
                view.setViewBehaviour(tools.view.pressureWidth, tools.view.holdToSnap, tools.view.tapeAnswerPopup)
                view.setStrokeStyle(tools.strokeStyle)
                view.setPremiumPenSettings(tools.premiumPen)
                view.setFountainPenSettings(tools.fountainPen)
                view.setPenCapture(tools.penCapture)
                view.setHoverPreviewEnabled(tools.showHoverPreview)
                view.setScribbleToEraseEnabled(tools.scribbleToErase)
                view.setEraserOptions(tools.eraserRadiusPt, tools.isPartialEraser)
                view.setDryStrokes(sticky.strokes)
                view.setSelections(textRects = emptyList(), strokeIds = sticky.lassoStrokeIds)
            },
            modifier = Modifier.fillMaxSize(),
        )
        val bar = anchor
        if (bar != null && sticky.lassoStrokeIds.isNotEmpty()) {
            SelectionActionBar(anchorPx = bar, modifier = Modifier.fillMaxSize()) {
                LassoActions(
                    onRecolor = stickies::recolorLasso,
                    onDuplicate = stickies::duplicateLasso,
                    onDelete = stickies::deleteLasso,
                )
            }
        }
    }
}
