package com.flexnote

import android.content.Context
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import com.flexnote.ui.reader.IsolatedTouchView
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** Two pages side by side in Compose: every contact belongs to the page it started on. */
@RunWith(RobolectricTestRunner::class)
class PaneTouchRobolectricTest {

    private val log = ArrayList<String>()
    private val cancelledTools = ArrayList<Int>()
    private lateinit var root: View
    private val downTime = SystemClock.uptimeMillis()

    @Before
    fun setUp() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        activity.setContent {
            Row(Modifier.fillMaxSize()) {
                for (name in listOf("left", "right")) {
                    IsolatedTouchView(
                        factory = { RecordingView(it, name) },
                        update = {},
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    )
                }
            }
        }
        shadowOf(Looper.getMainLooper()).idle()
        root = activity.window.decorView
    }

    @Test
    fun penWritesInOnePaneWhileAHandRestsOnTheOther() {
        send(0, MotionEvent.ACTION_DOWN, HAND at 0.75f)
        send(10, pointer(MotionEvent.ACTION_POINTER_DOWN, 1), HAND at 0.75f, PEN at 0.25f)
        send(20, MotionEvent.ACTION_MOVE, HAND at 0.75f, PEN at 0.3f)
        send(30, pointer(MotionEvent.ACTION_POINTER_UP, 1), HAND at 0.75f, PEN at 0.3f)
        send(40, MotionEvent.ACTION_UP, HAND at 0.75f)

        assertEquals(listOf("DOWN 1", "MOVE 1", "UP 1"), eventsOf("left"))
        assertEquals(listOf("DOWN 0", "MOVE 0", "UP 0"), eventsOf("right"))
    }

    @Test
    fun secondStrokeArrivesOnceWhileTheHandStaysDown() {
        send(0, MotionEvent.ACTION_DOWN, PEN at 0.25f)
        send(10, pointer(MotionEvent.ACTION_POINTER_DOWN, 1), PEN at 0.25f, HAND at 0.75f)
        send(20, pointer(MotionEvent.ACTION_POINTER_UP, 0), PEN at 0.25f, HAND at 0.75f)
        log.clear()

        send(30, pointer(MotionEvent.ACTION_POINTER_DOWN, 0), PEN at 0.2f, HAND at 0.75f)
        send(40, MotionEvent.ACTION_MOVE, PEN at 0.3f, HAND at 0.75f)
        send(50, pointer(MotionEvent.ACTION_POINTER_UP, 1), PEN at 0.3f, HAND at 0.75f)
        send(60, MotionEvent.ACTION_MOVE, PEN at 0.35f)
        send(70, MotionEvent.ACTION_UP, PEN at 0.35f)

        assertEquals(listOf("DOWN 1", "MOVE 1", "MOVE 1", "UP 1"), eventsOf("left"))
        assertEquals("UP 0", eventsOf("right").last())
    }

    @Test
    fun twoFingersOnOnePaneStayAPinch() {
        send(0, MotionEvent.ACTION_DOWN, HAND at 0.6f)
        send(10, pointer(MotionEvent.ACTION_POINTER_DOWN, 1), HAND at 0.6f, PEN at 0.9f)
        send(20, MotionEvent.ACTION_MOVE, HAND at 0.65f, PEN at 0.85f)
        send(30, pointer(MotionEvent.ACTION_POINTER_UP, 1), HAND at 0.65f, PEN at 0.85f)
        send(40, MotionEvent.ACTION_UP, HAND at 0.65f)

        assertEquals(listOf("DOWN 0", "POINTER_DOWN(1) 0,1", "MOVE 0,1", "POINTER_UP(1) 0,1", "UP 0"), eventsOf("right"))
        assertEquals(emptyList<String>(), eventsOf("left"))
    }

    @Test
    fun systemCancelEndsTheGestureOfBothPanes() {
        send(0, MotionEvent.ACTION_DOWN, HAND at 0.75f)
        send(10, pointer(MotionEvent.ACTION_POINTER_DOWN, 1), HAND at 0.75f, PEN at 0.25f)
        send(20, MotionEvent.ACTION_CANCEL, HAND at 0.75f, PEN at 0.25f)
        assertEquals(listOf("DOWN 0", "CANCEL 0"), eventsOf("right").filter { !it.startsWith("MOVE") })

        send(30, MotionEvent.ACTION_DOWN, PEN at 0.25f)
        send(40, MotionEvent.ACTION_UP, PEN at 0.25f)
        assertEquals(listOf("DOWN 1", "CANCEL 1", "DOWN 1", "UP 1"), eventsOf("left"))
        assertEquals(listOf(MotionEvent.TOOL_TYPE_FINGER, MotionEvent.TOOL_TYPE_STYLUS), cancelledTools)
    }

    private fun eventsOf(name: String) = log.filter { it.startsWith("$name ") }.map { it.removePrefix("$name ") }

    private infix fun Int.at(xFraction: Float) = this to xFraction

    private fun pointer(action: Int, index: Int) = action or (index shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)

    private fun send(delayMs: Long, action: Int, vararg contacts: Pair<Int, Float>) {
        val event = MotionEvent.obtain(
            downTime, downTime + delayMs, action, contacts.size,
            Array(contacts.size) { i ->
                MotionEvent.PointerProperties().apply {
                    id = contacts[i].first
                    toolType = if (id == PEN) MotionEvent.TOOL_TYPE_STYLUS else MotionEvent.TOOL_TYPE_FINGER
                }
            },
            Array(contacts.size) { i ->
                MotionEvent.PointerCoords().apply {
                    x = contacts[i].second * root.width
                    y = root.height / 2f
                    pressure = 1f
                }
            },
            0, 0, 1f, 1f, 0, 0, android.view.InputDevice.SOURCE_TOUCHSCREEN, 0,
        )
        root.dispatchTouchEvent(event)
        event.recycle()
    }

    private inner class RecordingView(context: Context, private val name: String) : View(context) {
        override fun onTouchEvent(event: MotionEvent): Boolean {
            val action = MotionEvent.actionToString(event.action).removePrefix("ACTION_")
            log += "$name $action " + (0 until event.pointerCount).joinToString(",") { event.getPointerId(it).toString() }
            if (event.actionMasked == MotionEvent.ACTION_CANCEL) cancelledTools += event.getToolType(0)
            return true
        }
    }

    private companion object {
        const val HAND = 0
        const val PEN = 1
    }
}
