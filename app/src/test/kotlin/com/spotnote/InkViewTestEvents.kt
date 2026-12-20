package com.spotnote

import android.view.MotionEvent
import com.spotnote.ui.reader.PdfInkPageView

/** One contact of a synthetic `MotionEvent`. */
internal class TestPointer(val id: Int, val x: Float, val y: Float, val tool: Int)

internal fun fingerAt(id: Int, x: Float, y: Float) = TestPointer(id, x, y, MotionEvent.TOOL_TYPE_FINGER)
internal fun penAt(id: Int, x: Float, y: Float) = TestPointer(id, x, y, MotionEvent.TOOL_TYPE_STYLUS)

internal fun PdfInkPageView.sendTouch(timeMs: Long, action: Int, vararg pointers: TestPointer) {
    val base = 10_000L
    val props = pointers.map { p -> MotionEvent.PointerProperties().apply { id = p.id; toolType = p.tool } }
    val coords = pointers.map { p ->
        MotionEvent.PointerCoords().apply { x = p.x; y = p.y; pressure = 0.5f; size = 0.01f }
    }
    val event = MotionEvent.obtain(
        base, base + timeMs, action, pointers.size, props.toTypedArray(), coords.toTypedArray(),
        0, 0, 1f, 1f, 0, 0, 0, 0,
    )
    onTouchEvent(event)
    event.recycle()
}
