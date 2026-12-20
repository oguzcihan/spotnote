package com.spotnote.core.domain.input

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PressureCalibrationTest {

    private fun histogramOf(values: List<Float>) = PressureHistogram().also { h -> values.forEach(h::add) }

    @Test
    fun percentilesFollowTheSamples() {
        val histogram = histogramOf((1..100).map { it / 100f * 0.4f })
        assertEquals(0.2f, histogram.percentile(0.5f), 0.01f)
        assertEquals(0.38f, histogram.percentile(0.95f), 0.01f)
        assertEquals(0.4f, histogram.max, 1e-4f)
        assertEquals(100, histogram.total)
    }

    @Test
    fun ignoresInvalidSamplesAndClearsCompletely() {
        val histogram = histogramOf(listOf(Float.NaN, -1f, 0.2f))
        assertEquals(1, histogram.total)
        histogram.clear()
        assertEquals(0, histogram.total)
        assertEquals(0f, histogram.percentile(0.95f), 0f)
    }

    @Test
    fun tooFewSamplesGiveNoCalibration() {
        assertNull(PressureCalibrator.calibrate(histogramOf(List(PressureCalibrator.MIN_SAMPLES - 1) { 0.2f })))
    }

    @Test
    fun fullPressureIsTheNinetyFifthPercentileOfHandwriting() {
        // Focus Pen Pro writing: most samples near 0.13, a few firm strokes up to 0.25.
        val values = List(95) { 0.1f + it * 0.0016f } + List(5) { 0.25f }
        val result = checkNotNull(PressureCalibrator.calibrate(histogramOf(values)))
        assertEquals(0.25f, result.fullPressure, 0.01f)
        assertTrue(result.p5 < result.p95)
        assertEquals(100, result.sampleCount)
    }

    @Test
    fun fullPressureIsClampedToASaneRange() {
        val soft = checkNotNull(PressureCalibrator.calibrate(histogramOf(List(80) { 0.03f })))
        assertEquals(PressureCalibrator.MIN_FULL_PRESSURE, soft.fullPressure, 0f)
        val hard = checkNotNull(PressureCalibrator.calibrate(histogramOf(List(80) { 1f })))
        assertEquals(PressureCalibrator.MAX_FULL_PRESSURE, hard.fullPressure, 0f)
    }

    @Test
    fun calibrationStretchesTheCurveOverTheWritersRange() {
        val settings = PremiumPenSettings()
        val before = PremiumPenInput.pressure(0.25f, settings)
        val after = PremiumPenInput.pressure(0.25f, settings, calibratedFull = 0.25f)
        assertEquals(1f, after, 1e-4f)
        assertTrue("before=$before", before < after)
    }

    @Test
    fun uncalibratedBehaviourIsUnchanged() {
        val settings = PremiumPenSettings(pressureSensitivity = 0.3f)
        assertEquals(
            PremiumPenInput.pressure(0.13f, settings),
            PremiumPenInput.pressure(0.13f, settings, calibratedFull = null),
            0f,
        )
        assertEquals(0.65f + (0.25f - 0.65f) * 0.3f, PremiumPenInput.fullPressure(settings), 1e-5f)
    }

    @Test
    fun sensitivityStillScalesACalibratedCurve() {
        val calibrated = 0.25f
        val low = PremiumPenInput.pressure(0.13f, PremiumPenSettings(pressureSensitivity = 0f), calibrated)
        val mid = PremiumPenInput.pressure(0.13f, PremiumPenSettings(pressureSensitivity = 0.5f), calibrated)
        val high = PremiumPenInput.pressure(0.13f, PremiumPenSettings(pressureSensitivity = 1f), calibrated)
        assertTrue(low < mid && mid < high)
    }

    @Test
    fun fountainPenFeedsOnTheCalibration() {
        val settings = FountainPenSettings()
        val plain = FountainPenInput().pressure(0.2f, 0f, 0f, 0L, settings)
        val calibrated = FountainPenInput().pressure(0.2f, 0f, 0f, 0L, settings, calibratedFull = 0.2f)
        assertTrue("plain=$plain calibrated=$calibrated", calibrated > plain)
    }
}
