package com.spotnote

import android.view.InputDevice
import android.view.MotionEvent
import com.spotnote.core.domain.geometry.FountainNib
import com.spotnote.core.domain.input.FountainPenInput
import com.spotnote.core.domain.input.FountainPenSettings
import com.spotnote.core.domain.input.PremiumPenInput
import com.spotnote.core.domain.input.PremiumPenSettings
import com.spotnote.ui.pen.FocusPenPosture
import com.spotnote.ui.pen.fountainCopyOf
import com.spotnote.ui.pen.premiumCopyOf
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.math.PI

@RunWith(RobolectricTestRunner::class)
class PremiumPenEventsRobolectricTest {

    @After
    fun tearDown() = FocusPenPosture.setBridgeActive(false)

    @Test
    fun copyKeepsPositionsAndTimesButResolvesPenAxes() {
        val source = penEvent(MotionEvent.ACTION_MOVE, time = 110L, x = 10f, pressure = 0.1f)
        source.addBatch(120L, arrayOf(coords(x = 20f, pressure = 0.3f)), 0)
        val settings = PremiumPenSettings(tiltShading = false)

        val copy = premiumCopyOf(source, settings, fromNibAngle = 1f, toNibAngle = 2f)

        assertEquals(1, copy.historySize)
        assertEquals(110L, copy.getHistoricalEventTime(0))
        assertEquals(120L, copy.eventTime)
        assertEquals(10f, copy.getHistoricalX(0, 0), 0f)
        assertEquals(20f, copy.x, 0f)
        assertEquals(MotionEvent.TOOL_TYPE_STYLUS, copy.getToolType(0))
        assertEquals(PremiumPenInput.pressure(0.1f, settings), copy.getHistoricalPressure(0, 0), 1e-4f)
        assertEquals(PremiumPenInput.pressure(0.3f, settings), copy.pressure, 1e-4f)
        assertEquals(0f, copy.getAxisValue(MotionEvent.AXIS_TILT), 0f)
        // Ink reads orientation + 90 degrees, which has to give the nib direction back.
        assertEquals(1.5f, copy.getHistoricalOrientation(0, 0) + (PI / 2).toFloat(), 1e-4f)
        assertEquals(2f, copy.orientation + (PI / 2).toFloat(), 1e-4f)
    }

    @Test
    fun fountainCopyPutsSpeedIntoPressureAndSharpnessIntoTilt() {
        fun lastPressure(step: Float): Float {
            val source = penEvent(MotionEvent.ACTION_MOVE, time = 0L, x = 0f, pressure = 0.15f)
            for (i in 1..30) source.addBatch(i * 4L, arrayOf(coords(x = i * step, pressure = 0.15f)), 0)
            val copy = fountainCopyOf(source, FountainPenInput(), FountainPenSettings(tipSharpness = 1f), density = 2f)
            assertEquals(30, copy.historySize)
            assertEquals(30 * step, copy.x, 1e-3f)
            assertEquals(FountainNib.FULL_SHARPNESS_TILT, copy.getAxisValue(MotionEvent.AXIS_TILT), 1e-4f)
            return copy.pressure
        }
        assertTrue(lastPressure(step = 6f) < lastPressure(step = 0.5f) * 0.65f)
    }

    @Test
    fun rotationIsReadOnlyWhileThePenServiceIsConnected() {
        val event = rotationEvent(turns = 0.25f)
        assertFalse("a game controller's event must pass", FocusPenPosture.onMotionEvent(event))
        assertNull(FocusPenPosture.rotationRadians)

        FocusPenPosture.setBridgeActive(true)
        assertTrue(FocusPenPosture.onMotionEvent(event))
        assertEquals((PI / 2).toFloat(), FocusPenPosture.rotationRadians!!, 1e-4f)
        assertFalse(FocusPenPosture.onMotionEvent(penEvent(MotionEvent.ACTION_MOVE, 5L, 1f, 0.2f)))

        FocusPenPosture.setBridgeActive(false)
        assertNull("a stale angle must not survive a disconnect", FocusPenPosture.rotationRadians)
    }

    private fun coords(x: Float, pressure: Float) = MotionEvent.PointerCoords().apply {
        this.x = x
        y = 5f
        this.pressure = pressure
        setAxisValue(MotionEvent.AXIS_TILT, 1.1f)
    }

    private fun penEvent(action: Int, time: Long, x: Float, pressure: Float) =
        event(action, time, coords(x, pressure), MotionEvent.TOOL_TYPE_STYLUS, InputDevice.SOURCE_STYLUS)

    private fun rotationEvent(turns: Float) = event(
        MotionEvent.ACTION_MOVE, 1L,
        MotionEvent.PointerCoords().apply { setAxisValue(MotionEvent.AXIS_LTRIGGER, turns) },
        MotionEvent.TOOL_TYPE_UNKNOWN, InputDevice.SOURCE_JOYSTICK,
    )

    private fun event(action: Int, time: Long, coords: MotionEvent.PointerCoords, tool: Int, source: Int): MotionEvent {
        val properties = MotionEvent.PointerProperties().apply { toolType = tool }
        return MotionEvent.obtain(100L, time, action, 1, arrayOf(properties), arrayOf(coords), 0, 0, 1f, 1f, 0, 0, source, 0)
    }
}
