package com.spotnote.ui.reader

import android.annotation.SuppressLint
import android.content.Context
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.viewinterop.AndroidView

/**
 * An [AndroidView] that sees exactly the contacts that started on it.
 *
 * Compose hands every interop view the whole `MotionEvent`, contacts on other views included, and a
 * gesture that begins while another view is touched is dropped because it starts with
 * `ACTION_POINTER_DOWN`. With two pages side by side that loses the pen in one pane while a hand
 * rests on the other, and lets a finger in each pane zoom both.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun <T : View> IsolatedTouchView(factory: (Context) -> T, update: (T) -> Unit, modifier: Modifier = Modifier) {
    val holder = remember { arrayOfNulls<TouchIsolationFrame<T>>(1) }
    AndroidView(
        factory = { context -> TouchIsolationFrame(context, factory(context)).also { holder[0] = it } },
        update = { update(it.content) },
        modifier = modifier.pointerInteropFilter { event ->
            // Refusing ACTION_DOWN leaves ordinary gestures to the AndroidView itself. Only those
            // that join a gesture elsewhere continue here, where the AndroidView ignores them.
            if (event.actionMasked != MotionEvent.ACTION_DOWN) holder[0]?.dispatchTouchEvent(event)
            false
        },
    )
}

/** Forwards a gesture of its own to [content], without the contacts that began elsewhere. */
@SuppressLint("ViewConstructor")
internal class TouchIsolationFrame<T : View>(context: Context, val content: T) : FrameLayout(context) {

    /** Tool type by pointer id. */
    private val ownPointers = LinkedHashMap<Int, Int>()
    private var gestureDownTime = 0L
    private var lastEventTime = -1L
    private var lastAction = -1

    init {
        isMotionEventSplittingEnabled = false
        addView(content, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        // Compose also routes hovering through here; a page gets that as a generic motion event.
        if (event.actionMasked > MotionEvent.ACTION_POINTER_UP) return false
        // The AndroidView may still forward what the filter above has already delivered.
        if (event.eventTime == lastEventTime && event.action == lastAction) return true
        lastEventTime = event.eventTime
        lastAction = event.action

        val index = event.actionIndex
        val pointerId = event.getPointerId(index)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                cancelUnfinishedGesture(event.eventTime)
                own(pointerId, event)
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                val isInside = event.getX(index) in 0f..width.toFloat() && event.getY(index) in 0f..height.toFloat()
                if (!isInside) return true
                own(pointerId, event)
            }
            MotionEvent.ACTION_POINTER_UP -> if (pointerId !in ownPointers) return true
            MotionEvent.ACTION_CANCEL -> {
                // Compose makes up this event, so its pointer need not be one of ours.
                cancelUnfinishedGesture(event.eventTime)
                return true
            }
        }
        if (ownPointers.isEmpty()) return true

        val hasForeignPointers = (0 until event.pointerCount).any { event.getPointerId(it) !in ownPointers }
        val isHandled = if (hasForeignPointers) {
            val own = event.onlyOwnPointers()
            super.dispatchTouchEvent(own).also { own.recycle() }
        } else {
            super.dispatchTouchEvent(event)
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_POINTER_UP -> ownPointers.remove(pointerId)
            MotionEvent.ACTION_UP -> ownPointers.clear()
        }
        return isHandled
    }

    /** A gesture that joined one elsewhere gets no cancel from Compose; it ends at the next touch. */
    private fun cancelUnfinishedGesture(time: Long) {
        if (ownPointers.isEmpty()) return
        // Name the pen if there is one: the page only drops unfinished ink for a pen event.
        val (pointerId, tool) = ownPointers.entries.firstOrNull { it.value != MotionEvent.TOOL_TYPE_FINGER }
            ?: ownPointers.entries.first()
        ownPointers.clear()
        val properties = MotionEvent.PointerProperties().apply {
            id = pointerId
            toolType = tool
        }
        val cancel = MotionEvent.obtain(
            gestureDownTime, time, MotionEvent.ACTION_CANCEL, 1, arrayOf(properties), arrayOf(MotionEvent.PointerCoords()),
            0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0,
        )
        super.dispatchTouchEvent(cancel)
        cancel.recycle()
    }

    private fun own(pointerId: Int, event: MotionEvent) {
        if (ownPointers.isEmpty()) gestureDownTime = event.eventTime
        ownPointers[pointerId] = event.getToolType(event.actionIndex)
    }

    /** Copies the event with its batched history, which smooth ink depends on. */
    private fun MotionEvent.onlyOwnPointers(): MotionEvent {
        val indices = (0 until pointerCount).filter { getPointerId(it) in ownPointers }
        val properties = Array(indices.size) { i ->
            MotionEvent.PointerProperties().also { getPointerProperties(indices[i], it) }
        }
        fun coords(read: (pointerIndex: Int, out: MotionEvent.PointerCoords) -> Unit) =
            Array(indices.size) { i -> MotionEvent.PointerCoords().also { read(indices[i], it) } }

        val isFirstOrLast = indices.size == 1
        val ownAction = when (actionMasked) {
            MotionEvent.ACTION_POINTER_DOWN ->
                if (isFirstOrLast) MotionEvent.ACTION_DOWN else pointerAction(actionMasked, indices.indexOf(actionIndex))
            MotionEvent.ACTION_POINTER_UP ->
                if (isFirstOrLast) MotionEvent.ACTION_UP else pointerAction(actionMasked, indices.indexOf(actionIndex))
            else -> actionMasked
        }
        fun obtain(time: Long, first: Array<MotionEvent.PointerCoords>) = MotionEvent.obtain(
            gestureDownTime, time, ownAction, indices.size, properties, first,
            metaState, buttonState, xPrecision, yPrecision, deviceId, edgeFlags, source, flags,
        )

        val current = coords(::getPointerCoords)
        if (historySize == 0) return obtain(eventTime, current)
        val copy = obtain(getHistoricalEventTime(0), coords { p, out -> getHistoricalPointerCoords(p, 0, out) })
        for (h in 1 until historySize) {
            copy.addBatch(getHistoricalEventTime(h), coords { p, out -> getHistoricalPointerCoords(p, h, out) }, metaState)
        }
        copy.addBatch(eventTime, current, metaState)
        return copy
    }

    private fun pointerAction(action: Int, index: Int) = action or (index shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
}
