package com.flexnote.ui.workspace

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.flexnote.core.domain.layout.SplitSide
import kotlin.math.roundToInt

/** A document tab on its way to one side of the workspace. Positions are in root coordinates. */
@Stable
class TabDragState(private val onDrop: (documentId: String, side: SplitSide) -> Unit) {

    internal class Dragged(val documentId: String, val title: String)

    internal var dragged by mutableStateOf<Dragged?>(null)
        private set
    internal var pointer by mutableStateOf(Offset.Zero)
        private set

    /** Where documents are shown; dropping anywhere else cancels. */
    internal var dropArea by mutableStateOf(Rect.Zero)

    internal val side: SplitSide?
        get() = SplitSide.nearest(pointer.x - dropArea.left, pointer.y - dropArea.top, dropArea.width, dropArea.height)

    internal fun start(documentId: String, title: String, at: Offset) {
        dragged = Dragged(documentId, title)
        pointer = at
    }

    internal fun moveBy(delta: Offset) {
        pointer += delta
    }

    internal fun finish() {
        val tab = dragged ?: return
        val target = side
        dragged = null
        if (target != null) onDrop(tab.documentId, target)
    }

    internal fun cancel() {
        dragged = null
    }
}

/** Long press picks the tab up, so scrolling the tab row and tapping keep working. */
internal fun Modifier.draggableTab(
    state: TabDragState,
    documentId: String,
    title: String,
    /** Called instead of dropping when the long press is released without any drag. */
    onLongPressTap: (() -> Unit)? = null,
): Modifier = composed {
    val currentOnLongPressTap by rememberUpdatedState(onLongPressTap)
    val haptics = LocalHapticFeedback.current
    val currentTitle by rememberUpdatedState(title)
    var coordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    onGloballyPositioned { coordinates = it }.pointerInput(state, documentId) {
        var dragDistance = 0f
        detectDragGesturesAfterLongPress(
            onDragStart = { local ->
                val origin = coordinates?.takeIf { it.isAttached }?.positionInRoot() ?: return@detectDragGesturesAfterLongPress
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                dragDistance = 0f
                state.start(documentId, currentTitle, origin + local)
            },
            onDrag = { change, amount ->
                change.consume()
                dragDistance += amount.getDistance()
                state.moveBy(amount)
            },
            onDragEnd = {
                val tap = currentOnLongPressTap
                if (tap != null && dragDistance < viewConfiguration.touchSlop) {
                    state.cancel()
                    tap()
                } else {
                    state.finish()
                }
            },
            onDragCancel = state::cancel,
        )
    }
}

/** Highlights the half a dragged tab would take and shows the tab under the finger. */
@Composable
internal fun TabDragOverlay(state: TabDragState, modifier: Modifier = Modifier) {
    val tab = state.dragged ?: return
    val density = LocalDensity.current
    Box(modifier.fillMaxSize()) {
        val area = state.dropArea
        val side = state.side
        if (side != null) {
            val width = if (side.isHorizontal) area.width / 2 else area.width
            val height = if (side.isHorizontal) area.height else area.height / 2
            val left = if (side == SplitSide.RIGHT) area.left + width else area.left
            val top = if (side == SplitSide.BOTTOM) area.top + height else area.top
            val shape = RoundedCornerShape(16.dp)
            Box(
                Modifier
                    .offset { IntOffset(left.roundToInt(), top.roundToInt()) }
                    .size(with(density) { width.toDp() }, with(density) { height.toDp() })
                    .padding(10.dp)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.18f), shape)
                    .border(2.dp, MaterialTheme.colorScheme.primary, shape),
                // Away from the center, where the dragged tab usually is.
                contentAlignment = Alignment.TopCenter,
            ) {
                Text(
                    "Open here",
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier
                        .padding(top = 24.dp)
                        .background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(10.dp))
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                )
            }
        }
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.primaryContainer,
            shadowElevation = 8.dp,
            // Beside the finger rather than under it.
            modifier = Modifier.offset { IntOffset(state.pointer.x.roundToInt() - 40.dp.roundToPx(), state.pointer.y.roundToInt() - 60.dp.roundToPx()) },
        ) {
            Text(
                tab.title,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 220.dp).padding(horizontal = 14.dp, vertical = 10.dp),
            )
        }
    }
}
