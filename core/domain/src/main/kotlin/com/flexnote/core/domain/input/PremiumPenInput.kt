package com.flexnote.core.domain.input

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.pow

/** Which ink a pen draws with. */
enum class PenType(val label: String) {
    STANDARD("Standard pen"),
    FOUNTAIN("Fountain pen"),
    PREMIUM("Premium pen"),
}

/** User settings of the premium pen. They only shape new ink; finished strokes never change. */
data class PremiumPenSettings(
    /** 0 = needs a firm hand, 1 = reacts to the lightest touch. */
    val pressureSensitivity: Float = 0.5f,
    val tiltShading: Boolean = true,
    val followBarrelRotation: Boolean = true,
    /** Angle of the nib edge above the writing line, 0..180, for an unrotated pen. */
    val nibAngleDegrees: Float = 40f,
)

/**
 * Turns raw pen axes into the values stored with a premium stroke.
 *
 * Everything the settings influence is resolved here, while writing. The stored samples then need
 * no settings to be drawn, so ink looks the same after a reload, in clips and in the exported PDF.
 */
object PremiumPenInput {

    private const val TWO_PI = (2 * PI).toFloat()

    /**
     * Real handwriting uses only the lower part of the digitizer range (Focus Pen Pro: median
     * about 0.13, 95% below 0.25, hard presses about 0.4), so the curve reaches 1 well before the
     * hardware maximum.
     */
    private const val FULL_PRESSURE_FIRM = 0.65f
    private const val FULL_PRESSURE_SOFT = 0.25f
    private const val PRESSURE_GAMMA = 0.7f

    /**
     * Raw pressure that maps to full line weight. Uncalibrated, it follows the sensitivity setting
     * between [FULL_PRESSURE_FIRM] and [FULL_PRESSURE_SOFT]. With a measured [calibratedFull] (the
     * writer's own 95th percentile) the same setting scales it, and the middle setting gives it
     * back unchanged.
     */
    fun fullPressure(settings: PremiumPenSettings, calibratedFull: Float? = null): Float {
        val sensitivity = settings.pressureSensitivity.coerceIn(0f, 1f)
        val uncalibrated = FULL_PRESSURE_FIRM + (FULL_PRESSURE_SOFT - FULL_PRESSURE_FIRM) * sensitivity
        if (calibratedFull == null) return uncalibrated
        val middle = FULL_PRESSURE_FIRM + (FULL_PRESSURE_SOFT - FULL_PRESSURE_FIRM) * 0.5f
        return PressureCalibrator.clampFullPressure(calibratedFull) * (uncalibrated / middle)
    }

    fun pressure(raw: Float, settings: PremiumPenSettings, calibratedFull: Float? = null): Float {
        val full = fullPressure(settings, calibratedFull)
        return (raw.coerceAtLeast(0f) / full).coerceAtMost(1f).pow(PRESSURE_GAMMA)
    }

    fun tilt(rawRadians: Float, settings: PremiumPenSettings): Float =
        if (settings.tiltShading) rawRadians.coerceIn(0f, (PI / 2).toFloat()) else 0f

    /**
     * Direction of the nib edge in page space: 0 points right and angles grow clockwise, as the
     * page's y axis points down. [barrelRotationRadians] is clockwise as well.
     */
    fun nibAngle(barrelRotationRadians: Float?, settings: PremiumPenSettings): Float {
        val base = -settings.nibAngleDegrees * (PI / 180).toFloat()
        val rotation = if (settings.followBarrelRotation) barrelRotationRadians ?: 0f else 0f
        return normalize(base + rotation)
    }

    /** Interpolates along the shorter way round, so crossing 0 does not spin the nib. */
    fun lerpAngle(from: Float, to: Float, fraction: Float): Float {
        var delta = normalize(to - from)
        if (delta > PI) delta -= TWO_PI
        return normalize(from + delta * fraction)
    }

    private fun normalize(radians: Float): Float = radians.mod(TWO_PI).let { if (it >= TWO_PI) 0f else it }
}

/**
 * Follows the barrel rotation reports of the Focus Pen Pro, given in turns (-0.5..0.5).
 *
 * The pen service sends an exact zero now and then, also between valid values, and before the pen
 * reports anything at all. A zero is therefore only believed when the pen was already close to it.
 */
class BarrelRotationTracker {

    var rotationRadians: Float? = null
        private set

    fun onTurns(turns: Float) {
        if (!turns.isFinite() || abs(turns) > 1f) return
        if (turns == 0f) {
            val last = rotationRadians ?: return
            if (abs(last) > ZERO_TOLERANCE_RADIANS) return
        }
        rotationRadians = (turns * 2 * PI).toFloat()
    }

    fun reset() {
        rotationRadians = null
    }

    private companion object {
        const val ZERO_TOLERANCE_RADIANS = 0.2f
    }
}
