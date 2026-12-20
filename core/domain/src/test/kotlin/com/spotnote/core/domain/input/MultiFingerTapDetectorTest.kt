package com.spotnote.core.domain.input

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MultiFingerTapDetectorTest {

    @Test
    fun twoFingerTapEmitsUndo() {
        val detector = MultiFingerTapDetector()
        assertNull(detector.onFingerPointerEvent(PointerAction.DOWN, 0, 100L, 100f, 100f))
        assertNull(detector.onFingerPointerEvent(PointerAction.POINTER_DOWN, 1, 120L, 180f, 105f))
        assertNull(detector.onFingerPointerEvent(PointerAction.POINTER_UP, 1, 180L, 182f, 106f))
        val action = detector.onFingerPointerEvent(PointerAction.UP, 0, 195L, 101f, 101f)
        assertEquals(MultiFingerTapAction.UNDO, action)
    }

    @Test
    fun threeFingerTapEmitsOnlyRedoWithoutPrematureUndo() {
        val detector = MultiFingerTapDetector()
        assertNull(detector.onFingerPointerEvent(PointerAction.DOWN, 0, 100L, 100f, 100f))
        assertNull(detector.onFingerPointerEvent(PointerAction.POINTER_DOWN, 1, 115L, 160f, 100f))
        assertNull(detector.onFingerPointerEvent(PointerAction.POINTER_DOWN, 2, 130L, 220f, 100f))
        assertNull(detector.onFingerPointerEvent(PointerAction.POINTER_UP, 2, 190L, 222f, 101f))
        assertNull(detector.onFingerPointerEvent(PointerAction.POINTER_UP, 1, 200L, 162f, 101f))
        val action = detector.onFingerPointerEvent(PointerAction.UP, 0, 210L, 102f, 101f)
        assertEquals(MultiFingerTapAction.REDO, action)
    }

    @Test
    fun pinchZoomMovementExceedingSlopDoesNotEmitUndo() {
        val detector = MultiFingerTapDetector(touchSlopPx = 24f)
        assertNull(detector.onFingerPointerEvent(PointerAction.DOWN, 0, 100L, 100f, 100f))
        assertNull(detector.onFingerPointerEvent(PointerAction.POINTER_DOWN, 1, 110L, 200f, 100f))
        assertNull(detector.onFingerPointerEvent(PointerAction.MOVE, 1, 150L, 280f, 100f))
        assertNull(detector.onFingerPointerEvent(PointerAction.POINTER_UP, 1, 190L, 280f, 100f))
        assertNull(detector.onFingerPointerEvent(PointerAction.UP, 0, 200L, 100f, 100f))
    }

    @Test
    fun slowTwoFingerHoldDoesNotEmitUndo() {
        val detector = MultiFingerTapDetector(maxTapDurationMs = 250L)
        assertNull(detector.onFingerPointerEvent(PointerAction.DOWN, 0, 100L, 100f, 100f))
        assertNull(detector.onFingerPointerEvent(PointerAction.POINTER_DOWN, 1, 120L, 150f, 100f))
        assertNull(detector.onFingerPointerEvent(PointerAction.POINTER_UP, 1, 450L, 150f, 100f))
        assertNull(detector.onFingerPointerEvent(PointerAction.UP, 0, 480L, 100f, 100f))
    }
}
