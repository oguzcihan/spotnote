package com.flexnote.core.domain.input

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FountainPenInputTest {

    /** Pressure after a straight stroke of 40 samples at the given speed. */
    private fun write(dpPerSecond: Float, raw: Float = 0.15f, settings: FountainPenSettings = FountainPenSettings()): Float {
        val input = FountainPenInput()
        return (0..40).map { i -> input.pressure(raw, i * 4 * dpPerSecond / 1000f, 0f, i * 4L, settings) }.last()
    }

    @Test
    fun quickStrokesAreThinnerThanSlowOnes() {
        assertTrue(write(700f) < write(80f) * 0.65f)
        assertEquals(write(0f), write(60f), 1e-3f)
    }

    @Test
    fun sensitivityChangesTheContrastAndZeroGivesAnEvenLine() {
        fun contrast(s: Float) = FountainPenSettings(pressureSensitivity = s).let { write(80f, 0.35f, it) - write(500f, 0.08f, it) }
        assertEquals(0f, contrast(0f), 1e-4f)
        assertTrue(contrast(0.5f) > 0.3f)
        assertTrue(contrast(1f) > contrast(0.5f))
    }

    @Test
    fun theJumpToTheNextStrokeIsNotSpeed() {
        val input = FountainPenInput()
        val settings = FountainPenSettings()
        val first = input.pressure(0.15f, 0f, 0f, 0L, settings)
        input.reset()
        assertEquals(first, input.pressure(0.15f, 900f, 900f, 10L, settings), 1e-4f)
        // A repeated timestamp must not divide by zero.
        assertEquals(first, input.pressure(0.15f, 950f, 900f, 10L, settings), 1e-4f)
    }
}
