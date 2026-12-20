package com.flexnote.ui.sticky

import android.graphics.RectF
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.flexnote.core.domain.geometry.PageViewportTransform
import com.flexnote.core.domain.layout.FloatRect
import com.flexnote.core.domain.model.PdfPoint
import com.flexnote.core.domain.model.PdfRect
import com.flexnote.core.domain.model.StickyNote
import com.flexnote.core.domain.sticky.MarkerSpot
import com.flexnote.core.domain.sticky.StickyMarkers
import com.flexnote.ui.components.ClipActions
import com.flexnote.ui.components.FlexIcons
import com.flexnote.ui.components.SelectionActionBar
import com.flexnote.ui.state.PendingClip
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlin.math.abs
import kotlin.math.roundToInt

private val MARKER_SIZE = 32.dp
private val MARKER_INK = Color(0xFF1F2933)

/** Sticky notes of the document in the reader. A data class, so unrelated state changes skip the pages. */
data class StickyPageModel(val notes: List<StickyNote>, val openNote: StickyNote?, val pendingClip: PendingClip?)

class StickyPageCallbacks(
    val onOpen: (stickyId: String) -> Unit,
    /** The pen is in use somewhere, so a finger on the page is most likely the resting hand. */
    val isStylusEngaged: () -> Boolean,
    /** Where the visible part of the open note is, in pixels of the Compose root. */
    val onPartPositioned: (stickyId: String, inRoot: FloatRect) -> Unit,
    val onClipToSticky: () -> Unit,
    val onClipToCards: () -> Unit,
    val onDismissClip: () -> Unit,
)

/**
 * Everything sticky notes draw over page [pageIndex]: a marker per note, the outline of the open
 * note's part and the menu of a framed area. Only markers and the menu take touches.
 *
 * [transform] is read while placing and drawing, so moving the page does not recompose anything.
 */
@Composable
fun StickyPageOverlay(
    pageIndex: Int,
    transform: () -> PageViewportTransform?,
    /** The page is in its place, not sliding past. */
    isSettled: () -> Boolean,
    model: StickyPageModel,
    callbacks: StickyPageCallbacks,
    modifier: Modifier = Modifier,
) {
    Box(modifier.clipToBounds()) {
        model.openNote?.takeIf { it.pageIndex == pageIndex }?.let { note ->
            key(note.stickyId) { OpenPart(note, transform, isSettled, callbacks.onPartPositioned) }
        }
        Markers(model.notes.filter { it.pageIndex == pageIndex }, transform, callbacks)
        model.pendingClip?.takeIf { it.pageIndex == pageIndex }?.let { clip ->
            PartFrame(clip.rectPt, MaterialTheme.colorScheme.primary, transform, Modifier)
            transform()?.let { t ->
                val (left, top, right, bottom) = t.pdfToViewRect(clip.rectPt)
                SelectionActionBar(anchorPx = RectF(left, top, right, bottom), modifier = Modifier.fillMaxSize()) {
                    ClipActions(callbacks.onClipToSticky, callbacks.onClipToCards, callbacks.onDismissClip)
                }
            }
        }
    }
}

@Composable
private fun OpenPart(
    note: StickyNote,
    transform: () -> PageViewportTransform?,
    isSettled: () -> Boolean,
    onPositioned: (stickyId: String, inRoot: FloatRect) -> Unit,
) {
    var coordinates by remember { mutableStateOf<Pair<Offset, Size>?>(null) }
    val report by rememberUpdatedState(onPositioned)
    PartFrame(
        note.partRect, Color(note.color.markerArgb), transform,
        Modifier
            .onGloballyPositioned { c: LayoutCoordinates ->
                coordinates = c.positionInRoot() to Size(c.size.width.toFloat(), c.size.height.toFloat())
            }
            .semantics { contentDescription = "Part of the open sticky note" },
    )
    LaunchedEffect(note.stickyId) {
        snapshotFlow {
            val (origin, size) = coordinates ?: return@snapshotFlow null
            val t = transform()?.takeIf { it.isLaidOutFor(size.width) && isSettled() } ?: return@snapshotFlow null
            val (left, top, right, bottom) = t.pdfToViewRect(note.partRect)
            val l = left.coerceIn(0f, size.width)
            val u = top.coerceIn(0f, size.height)
            val visible = FloatRect(l, u, right.coerceIn(0f, size.width) - l, bottom.coerceIn(0f, size.height) - u)
            visible.takeIf { it.width > 0f && it.height > 0f }
                ?.let { it.copy(left = it.left + origin.x, top = it.top + origin.y) }
        }.filterNotNull().distinctUntilChanged().collect { report(note.stickyId, it) }
    }
}

/** False until the page view has been laid out at its real size. */
private fun PageViewportTransform.isLaidOutFor(widthPx: Float) = widthPx > 1f && abs(viewportWidthPx - widthPx) <= 1f

@Composable
private fun PartFrame(rectPt: PdfRect, color: Color, transform: () -> PageViewportTransform?, modifier: Modifier) {
    Spacer(
        modifier.fillMaxSize().drawBehind {
            val (left, top, right, bottom) = transform()?.pdfToViewRect(rectPt) ?: return@drawBehind
            drawRoundRect(
                color, Offset(left, top), Size(right - left, bottom - top),
                CornerRadius(4.dp.toPx()), Stroke(1.5.dp.toPx()),
            )
        },
    )
}

/** Markers keep their size and sit on the top right corner of their part, while that is in view. */
@Composable
private fun Markers(notes: List<StickyNote>, transform: () -> PageViewportTransform?, callbacks: StickyPageCallbacks) {
    if (notes.isEmpty()) return
    Layout(
        modifier = Modifier.fillMaxSize(),
        content = { notes.forEach { note -> key(note.stickyId) { Marker(note, callbacks.isStylusEngaged, onClick = { callbacks.onOpen(note.stickyId) }) } } },
    ) { measurables, constraints ->
        val placeables = measurables.map { it.measure(Constraints()) }
        val width = constraints.maxWidth.toFloat()
        val height = constraints.maxHeight.toFloat()
        layout(constraints.maxWidth, constraints.maxHeight) {
            val t = transform() ?: return@layout
            val size = MARKER_SIZE.toPx()
            val indexOf = notes.withIndex().associate { (i, note) -> note.stickyId to i }
            val wanted = notes.mapNotNull { note ->
                val (x, y) = t.pdfToViewPoint(PdfPoint(note.partRect.rightPt, note.partRect.topPt))
                if (x !in 0f..width || y !in 0f..height) return@mapNotNull null
                // A part at the edge of the screen still gets a whole marker.
                MarkerSpot(
                    note.stickyId,
                    (x - size / 2).coerceIn(0f, (width - size).coerceAtLeast(0f)),
                    (y - size / 2).coerceIn(0f, (height - size).coerceAtLeast(0f)),
                )
            }
            for (spot in StickyMarkers.stack(wanted, size)) {
                placeables[indexOf.getValue(spot.stickyId)].place(spot.x.roundToInt(), spot.y.roundToInt())
            }
        }
    }
}

/**
 * A tap of the pen, or a short one of a finger while the pen is not in use. Opening a note ends the
 * writing in another one, so a hand resting on a marker must never do it, not even when it lifts.
 */
private suspend fun PointerInputScope.detectDeliberateTap(isStylusEngaged: () -> Boolean, onTap: () -> Unit) = awaitEachGesture {
    val down = awaitFirstDown()
    val isPen = down.type == PointerType.Stylus || down.type == PointerType.Eraser
    val wasEngaged = isStylusEngaged()
    val up = waitForUpOrCancellation() ?: return@awaitEachGesture
    val isResting = up.uptimeMillis - down.uptimeMillis >= viewConfiguration.longPressTimeoutMillis
    if (!isPen && (isResting || wasEngaged || isStylusEngaged())) return@awaitEachGesture
    up.consume()
    onTap()
}

@Composable
private fun Marker(note: StickyNote, isStylusEngaged: () -> Boolean, onClick: () -> Unit) {
    val open by rememberUpdatedState(onClick)
    val shape = RoundedCornerShape(7.dp)
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(MARKER_SIZE)
            .pointerInput(Unit) { detectDeliberateTap(isStylusEngaged) { open() } }
            .semantics {
                contentDescription = "Sticky note: ${note.title}"
                role = Role.Button
                onClick { open(); true }
            },
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(26.dp).shadow(2.dp, shape).background(Color(note.color.markerArgb), shape),
        ) {
            Icon(FlexIcons.Sticky, contentDescription = null, tint = MARKER_INK, modifier = Modifier.size(20.dp))
        }
    }
}
