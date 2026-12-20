package com.spotnote

import android.view.MotionEvent
import com.spotnote.ui.pen.constantPressureCopyOf
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ConstantPressureEventsRobolectricTest {
    @Test
    fun everyPenSampleIncludingBatchedHistoryGetsTheConstantPressure() {
        fun coords(x: Float, pressure: Float) = arrayOf(MotionEvent.PointerCoords().apply { this.x = x; y = 5f; this.pressure = pressure })
        val props = arrayOf(MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_STYLUS })
        val source = MotionEvent.obtain(0L, 10L, MotionEvent.ACTION_MOVE, 1, props, coords(1f, 0.9f), 0, 0, 1f, 1f, 0, 0, 0, 0)
        source.addBatch(20L, coords(2f, 0.2f), 0)

        val copy = constantPressureCopyOf(source, 0.5f)

        assertEquals(1, copy.historySize)
        assertEquals(0.5f, copy.getHistoricalPressure(0, 0), 0f)
        assertEquals(0.5f, copy.pressure, 0f)
        assertEquals(2f, copy.x, 0f)
        copy.recycle()
        source.recycle()
    }
}
