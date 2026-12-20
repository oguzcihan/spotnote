package com.spotnote.core.domain.layout

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FloatingWindowTest {
    private val rect = FloatRect(100f, 100f, 400f, 340f)

    @Test
    fun moveStaysInsideTheArea() {
        val moved = FloatingWindowBounds.move(rect, 5000f, -5000f, 1000f, 800f)
        assertEquals(FloatRect(600f, 0f, 400f, 340f), moved)
        assertEquals(FloatRect(0f, 460f, 400f, 340f), FloatingWindowBounds.move(rect, -5000f, 5000f, 1000f, 800f))
    }

    @Test
    fun resizeKeepsMinimumAndAreaLimit() {
        val small = FloatingWindowBounds.resize(rect, -1000f, -1000f, 1000f, 800f, 280f, 320f)
        assertEquals(280f, small.width, 0f)
        assertEquals(320f, small.height, 0f)
        val big = FloatingWindowBounds.resize(rect, 5000f, 5000f, 1000f, 800f, 280f, 320f)
        assertEquals(1000f, big.width, 0f)
        assertEquals(800f, big.height, 0f)
        assertEquals(0f, big.left, 0f)
        assertEquals(0f, big.top, 0f)
    }

    @Test
    fun areaSmallerThanMinimumWins() {
        val r = FloatingWindowBounds.clamp(rect, 200f, 250f, 280f, 320f)
        assertEquals(FloatRect(0f, 0f, 200f, 250f), r)
    }

    @Test
    fun fractionsRoundTripAndFollowTheArea() {
        val f = FloatingWindowBounds.toFractions(rect, 1000f, 800f)
        assertEquals(rect, FloatingWindowBounds.toRect(f, 1000f, 800f, 280f, 320f))
        // Rotated: same fractions, new pixels.
        val rotated = FloatingWindowBounds.toRect(f, 800f, 1000f, 280f, 320f)
        assertEquals(0.4f * 800f, rotated.width, 0.01f)
        assertTrue(rotated.right <= 800f && rotated.bottom <= 1000f)
    }

    @Test
    fun defaultsAreRightMiddleAndInsideTheArea() {
        val d = FloatingWindowFractions()
        assertEquals(0.45f, d.width, 0f)
        assertEquals(0.55f, d.height, 0f)
        assertEquals(0.225f, d.top, 0.0001f)
        assertTrue(d.left + d.width <= 1f)
    }

    @Test
    fun sanitizeRejectsGarbage() {
        val d = FloatingWindowFractions()
        assertEquals(d, FloatingWindowBounds.sanitize(FloatingWindowFractions(Float.NaN, 0f, 0.5f, 0.5f)))
        assertEquals(d, FloatingWindowBounds.sanitize(FloatingWindowFractions(0f, 0f, 0f, 0.5f)))
        val ok = FloatingWindowFractions(0.1f, 0.2f, 0.3f, 0.4f)
        assertEquals(ok, FloatingWindowBounds.sanitize(ok))
    }

    @Test
    fun floatingNeedsAWideWorkspace() {
        assertTrue(NotesPresentation.canFloat(600f))
        assertFalse(NotesPresentation.canFloat(599f))
        assertTrue("unknown width does not flip the first frame", NotesPresentation.canFloat(Float.NaN))
        assertEquals(NotesPresentation.DOCKED, NotesPresentation.resolve(NotesPresentation.FLOATING, 500f))
        assertEquals(NotesPresentation.FLOATING, NotesPresentation.resolve(NotesPresentation.FLOATING, 800f))
        assertEquals(NotesPresentation.DOCKED, NotesPresentation.resolve(NotesPresentation.DOCKED, 800f))
    }
}
