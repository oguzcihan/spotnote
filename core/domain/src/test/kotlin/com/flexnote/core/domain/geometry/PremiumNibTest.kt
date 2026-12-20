package com.flexnote.core.domain.geometry

import com.flexnote.core.domain.model.StrokeSample
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI

class PremiumNibTest {

    private fun sample(pressure: Float = 1f, tiltDegrees: Float = 45f, nib: Float = 0f, x: Float = 0f) =
        StrokeSample(x, 0f, pressure, (tiltDegrees * PI / 180).toFloat(), nib)

    @Test
    fun nibIsThinAlongItsEdgeAndBroadAcrossIt() {
        assertEquals(PremiumNib.SHORT_AXIS * 2f, PremiumNib.width(sample(), 1f, 0f, 2f), 1e-4f)
        assertEquals(PremiumNib.LONG_AXIS * 2f, PremiumNib.width(sample(), 0f, 1f, 2f), 1e-4f)
        // Turning the barrel a quarter swaps thin and broad strokes.
        val turned = sample(nib = (PI / 2).toFloat())
        assertEquals(PremiumNib.LONG_AXIS * 2f, PremiumNib.width(turned, 1f, 0f, 2f), 1e-4f)
    }

    @Test
    fun diagonalWidthMatchesTheNativeInkBrush() {
        // Measured on a Xiaomi Pad 7 with androidx.ink 1.0.0: size 10, 40 degree nib, full pressure.
        val nib = (40 * PI / 180).toFloat()
        assertEquals(12.89f, PremiumNib.width(sample(tiltDegrees = 40f, nib = nib), 1f, 0f, 10f), 0.02f)
    }

    @Test
    fun pressureAndLowTiltWidenTheLine() {
        val light = PremiumNib.width(sample(pressure = 0.1f), 0f, 1f, 2f)
        val firm = PremiumNib.width(sample(pressure = 0.9f), 0f, 1f, 2f)
        assertTrue(firm > light * 2.5f)
        assertEquals(1f, PremiumNib.scale(sample(tiltDegrees = 45f)), 1e-4f)
        assertEquals(PremiumNib.MAX_TILT_SCALE, PremiumNib.scale(sample(tiltDegrees = 67f)), 1e-4f)
    }

    @Test
    fun segmentWidthsCoverEverySegmentAndSingleDots() {
        assertEquals(1, PremiumNib.segmentWidths(listOf(sample()), 2f).size)
        assertEquals(2, PremiumNib.segmentWidths(listOf(sample(), sample(x = 1f), sample(x = 2f)), 2f).size)
    }
}
