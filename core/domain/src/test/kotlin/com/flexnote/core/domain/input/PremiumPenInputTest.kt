package com.flexnote.core.domain.input

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI

class PremiumPenInputTest {

    private val settings = PremiumPenSettings()
    private val pi = PI.toFloat()

    @Test
    fun ordinaryHandwritingPressureSpreadsOverMostOfTheRange() {
        val light = PremiumPenInput.pressure(0.04f, settings)
        val normal = PremiumPenInput.pressure(0.13f, settings)
        val firm = PremiumPenInput.pressure(0.39f, settings)
        assertTrue("light=$light", light < 0.25f)
        assertTrue("normal=$normal", normal in 0.35f..0.55f)
        assertTrue("firm=$firm", firm > 0.85f)
        assertEquals(0f, PremiumPenInput.pressure(0f, settings), 0f)
        assertEquals(1f, PremiumPenInput.pressure(1f, settings), 0f)
    }

    @Test
    fun higherSensitivityNeedsLessForce() {
        val normal = PremiumPenInput.pressure(0.13f, settings)
        assertTrue(PremiumPenInput.pressure(0.13f, settings.copy(pressureSensitivity = 1f)) > normal)
        assertTrue(PremiumPenInput.pressure(0.13f, settings.copy(pressureSensitivity = 0f)) < normal)
    }

    @Test
    fun barrelRotationTurnsTheNibClockwiseUnlessSwitchedOff() {
        val flat = settings.copy(nibAngleDegrees = 0f)
        assertEquals(0f, PremiumPenInput.nibAngle(null, flat), 1e-5f)
        assertEquals(1f, PremiumPenInput.nibAngle(1f, flat), 1e-5f)
        assertEquals(2 * pi - 1f, PremiumPenInput.nibAngle(-1f, flat), 1e-5f)
        assertEquals(0f, PremiumPenInput.nibAngle(1f, flat.copy(followBarrelRotation = false)), 1e-5f)
    }

    @Test
    fun angleInterpolationTakesTheShortWayAcrossZero() {
        val middle = PremiumPenInput.lerpAngle(2 * pi - 0.3f, 0.1f, 0.5f)
        assertEquals(2 * pi - 0.1f, middle, 1e-4f)
    }

    @Test
    fun trackerIgnoresStrayZerosAndNonsense() {
        val tracker = BarrelRotationTracker()
        tracker.onTurns(0f)
        assertNull("a pen that never reported rotation has none", tracker.rotationRadians)

        tracker.onTurns(0.25f)
        tracker.onTurns(0f)
        tracker.onTurns(Float.NaN)
        assertEquals(pi / 2, tracker.rotationRadians!!, 1e-5f)

        tracker.onTurns(0.01f)
        tracker.onTurns(0f)
        assertEquals("a real zero is accepted when approached", 0f, tracker.rotationRadians!!, 0f)
    }
}
