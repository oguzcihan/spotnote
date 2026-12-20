package com.spotnote.core.domain.input

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class StrokeStabilizerTest {

    @Test
    fun zeroStrengthPassesTheInputThrough() {
        val s = StrokeStabilizer()
        s.reset()
        for (i in 0..20) {
            s.filter(i * 3f, i * i * 0.5f, i * 4L, 0f)
            assertEquals(i * 3f, s.x, 0f)
            assertEquals(i * i * 0.5f, s.y, 0f)
        }
    }

    @Test
    fun theFirstSampleIsNeverMoved() {
        val s = StrokeStabilizer()
        s.reset()
        s.filter(7f, 9f, 100L, 1f)
        assertEquals(7f, s.x, 0f)
        assertEquals(9f, s.y, 0f)
    }

    @Test
    fun strongerSettingsFollowACornerMoreSlowly() {
        fun lagAfterCorner(strength: Float): Float {
            val s = StrokeStabilizer()
            s.reset()
            for (i in 0..10) s.filter(i * 10f, 0f, i * 8L, strength)
            for (i in 1..3) s.filter(100f, i * 10f, 80L + i * 8L, strength)
            return abs(s.y - 30f)
        }
        assertTrue(lagAfterCorner(0.2f) < lagAfterCorner(0.6f))
        assertTrue(lagAfterCorner(0.6f) < lagAfterCorner(1f))
    }

    @Test
    fun smoothingDoesNotDependOnTheReportRate() {
        fun settle(stepMs: Long): Float {
            val s = StrokeStabilizer()
            s.reset()
            s.filter(0f, 0f, 0L, 0.5f)
            var t = 0L
            while (t < 50L) { t += stepMs; s.filter(10f, 0f, t, 0.5f) }
            return s.x
        }
        assertEquals(settle(5L), settle(10L), 0.05f)
    }

    @Test
    fun aJitteryLineGetsStraighter() {
        val s = StrokeStabilizer()
        s.reset()
        var rawSpread = 0f
        var smoothSpread = 0f
        for (i in 0..100) {
            val jitter = if (i % 2 == 0) 3f else -3f
            s.filter(i * 2f, jitter, i * 8L, 0.5f)
            if (i > 20) { rawSpread = maxOf(rawSpread, abs(jitter)); smoothSpread = maxOf(smoothSpread, abs(s.y)) }
        }
        assertTrue(smoothSpread < rawSpread / 2)
    }

    @Test
    fun finishLandsOnTheRawPosition() {
        val s = StrokeStabilizer()
        s.reset()
        s.filter(0f, 0f, 0L, 1f); s.filter(50f, 0f, 8L, 1f)
        s.finish(50f, 0f)
        assertEquals(50f, s.x, 0f)
    }
}
