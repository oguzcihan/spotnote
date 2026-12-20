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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChangeIgnoreConsumed
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalHapticFeedback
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
    /** The marker was dragged to a new centre, in points of its page. */
    val onMove: (stickyId: String, centre: PdfPoint) -> Unit,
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

/** Markers keep their size and sit on their point of the page, while that is in view. */
@Composable
private fun Markers(notes: List<StickyNote>, transform: () -> PageViewportTransform?, callbacks: StickyPageCallbacks) {
    if (notes.isEmpty()) return
    // The marker being moved and its centre, in view pixels.
    var held by remember { mutableStateOf<Pair<String, Offset>?>(null) }
    val centres = remember { HashMap<String, Offset>() }
    val haptics = LocalHapticFeedback.current
    Layout(
        modifier = Modifier.fillMaxSize(),
        content = {
            notes.forEach { note ->
                key(note.stickyId) {
                    val id = note.stickyId
                    val actions = MarkerActions(
                        onOpen = { callbacks.onOpen(id) },
                        onPickUp = {
                            held = centres[id]?.let { id to it }
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        },
                        onDrag = { by -> held = held?.let { (heldId, centre) -> heldId to centre + by } },
                        onDrop = { isMoved ->
                            val centre = held?.second
                            held = null
                            val t = transform()
                            if (isMoved && centre != null && t != null) {
                                val point = t.viewToPdfPoint(centre.x, centre.y)
                                callbacks.onMove(id, StickyMarkers.insidePage(point, t.pageWidthPt, t.pageHeightPt))
                            }
                        },
                    )
                    Marker(note, callbacks.isStylusEngaged, isHeld = { held?.first == id }, actions)
                }
            }
        },
    ) { measurables, constraints ->
        val placeables = measurables.map { it.measure(Constraints()) }
        val width = constraints.maxWidth.toFloat()
        val height = constraints.maxHeight.toFloat()
        layout(constraints.maxWidth, constraints.maxHeight) {
            val t = transform() ?: return@layout
            val size = MARKER_SIZE.toPx()
            val indexOf = notes.withIndex().associate { (i, note) -> note.stickyId to i }
            val wanted = notes.mapNotNull { note ->
                if (note.stickyId == held?.first) return@mapNotNull null
                val (x, y) = t.pdfToViewPoint(note.markerPoint)
                if (x !in 0f..width || y !in 0f..height) return@mapNotNull null
                // At the edge of the screen there is still a whole marker.
                MarkerSpot(
                    note.stickyId,
                    (x - size / 2).coerceIn(0f, (width - size).coerceAtLeast(0f)),
                    (y - size / 2).coerceIn(0f, (height - size).coerceAtLeast(0f)),
                )
            }
            for (spot in StickyMarkers.stack(wanted, size)) {
                centres[spot.stickyId] = Offset(spot.x + size / 2, spot.y + size / 2)
                placeables[indexOf.getValue(spot.stickyId)].place(spot.x.roundToInt(), spot.y.roundToInt())
            }
            held?.let { (id, centre) ->
                val index = indexOf[id] ?: return@let
                placeables[index].place((centre.x - size / 2).roundToInt(), (centre.y - size / 2).roundToInt(), zIndex = 1f)
            }
        }
    }
}

private class MarkerActions(
    val onOpen: () -> Unit,
    val onPickUp: () -> Unit,
    val onDrag: (by: Offset) -> Unit,
    val onDrop: (isMoved: Boolean) -> Unit,
)

/**
 * A tap opens the note, holding and dragging moves its marker. Both need the pen, or a finger while the
 * pen is not in use. Opening a note ends the writing in another one, so a hand resting on a marker must
 * never do it, not even when it lifts; and it must not carry the marker along either.
 */
private suspend fun PointerInputScope.detectMarkerGestures(
    isStylusEngaged: () -> Boolean,
    actions: () -> MarkerActions,
) = awaitEachGesture {
    val down = awaitFirstDown()
    val isPen = down.type == PointerType.Stylus || down.type == PointerType.Eraser
    val wasEngaged = isStylusEngaged()
    fun isHand() = !isPen && (wasEngaged || isStylusEngaged())

    var up: PointerInputChange? = null
    val isLongPress = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
        up = waitForUpOrCancellation()
        false
    } ?: true
    if (!isLongPress) {
        val lifted = up ?: return@awaitEachGesture
        val isResting = lifted.uptimeMillis - down.uptimeMillis >= viewConfiguration.longPressTimeoutMillis
        if (isHand() || (!isPen && isResting)) return@awaitEachGesture
        lifted.consume()
        actions().onOpen()
        return@awaitEachGesture
    }

    if (isHand()) return@awaitEachGesture
    var distance = Offset.Zero
    var isMoved = false
    var isDropped = false
    actions().onPickUp()
    try {
        while (true) {
            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
            if (isHand() || change.isConsumed) break
            change.consume()
            if (!change.pressed) {
                isDropped = true
                break
            }
            val by = change.positionChangeIgnoreConsumed()
            distance += by
            if (distance.getDistance() > viewConfiguration.touchSlop) isMoved = true
            actions().onDrag(by)
        }
    } finally {
        // Also when the marker goes away under the finger.
        actions().onDrop(isDropped && isMoved)
    }
    if (isPen && isDropped && !isMoved) actions().onOpen()
}

@Composable
private fun Marker(note: StickyNote, isStylusEngaged: () -> Boolean, isHeld: () -> Boolean, actions: MarkerActions) {
    val current by rememberUpdatedState(actions)
    val shape = RoundedCornerShape(7.dp)
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(MARKER_SIZE)
            .pointerInput(Unit) { detectMarkerGestures(isStylusEngaged) { current } }
            .semantics {
                contentDescription = "Sticky note: ${note.title}"
                role = Role.Button
                onClick { current.onOpen(); true }
            },
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .graphicsLayer {
                    val scale = if (isHeld()) 1.25f else 1f
                    scaleX = scale
                    scaleY = scale
                }
                .size(26.dp).shadow(2.dp, shape).background(Color(note.color.markerArgb), shape),
        ) {
            Icon(FlexIcons.Sticky, contentDescription = null, tint = MARKER_INK, modifier = Modifier.size(20.dp))
        }
    }
}
