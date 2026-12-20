package com.spotnote.core.domain.geometry

import com.spotnote.core.domain.model.StrokeSample
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Shape of the premium pen's flat nib: a bar with fully rounded ends.
 *
 * For `DrawingTool.PREMIUM_PEN` samples, `pressure` is already curve-corrected and
 * `orientationRadians` holds the direction of the nib edge rather than the pen's azimuth. The ink
 * brush and the plain vector renderers share these constants so that both give the same line.
 */
object PremiumNib {

    /** Nib axes as multiples of the pen size, at full pressure. */
    const val LONG_AXIS = 1.7f
    const val SHORT_AXIS = 0.55f

    /** Nib scale at zero pressure; it grows linearly to 1 at full pressure. */
    const val MIN_PRESSURE_SCALE = 0.2f

    /** A normal grip is around 45 degrees, so only a clearly lowered pen widens the nib. */
    const val TILT_START_RADIANS = (52 * PI / 180).toFloat()
    const val TILT_END_RADIANS = (66 * PI / 180).toFloat()
    const val MAX_TILT_SCALE = 1.9f

    fun scale(sample: StrokeSample): Float {
        val pressure = MIN_PRESSURE_SCALE + (1f - MIN_PRESSURE_SCALE) * sample.pressure.coerceIn(0f, 1f)
        val tilt = ((sample.tiltRadians - TILT_START_RADIANS) / (TILT_END_RADIANS - TILT_START_RADIANS)).coerceIn(0f, 1f)
        return pressure * (1f + (MAX_TILT_SCALE - 1f) * tilt)
    }

    /** Line width left by the nib when it moves by ([dx], [dy]). */
    fun width(sample: StrokeSample, dx: Float, dy: Float, sizePt: Float): Float {
        val scale = scale(sample) * sizePt
        val length = hypot(dx, dy)
        if (length == 0f) return LONG_AXIS * scale
        // Extent of the bar across the direction of travel; its round ends add SHORT_AXIS.
        val nibX = cos(sample.orientationRadians)
        val nibY = sin(sample.orientationRadians)
        val across = abs(dx * nibY - dy * nibX) / length
        return ((LONG_AXIS - SHORT_AXIS) * across + SHORT_AXIS) * scale
    }

    /** Width of each piece between consecutive samples; a single sample yields one dot. */
    fun segmentWidths(samples: List<StrokeSample>, sizePt: Float): FloatArray {
        if (samples.size < 2) return FloatArray(samples.size) { width(samples[it], 0f, 0f, sizePt) }
        return FloatArray(samples.size - 1) { i ->
            val a = samples[i]
            val b = samples[i + 1]
            val dx = b.xPt - a.xPt
            val dy = b.yPt - a.yPt
            (width(a, dx, dy, sizePt) + width(b, dx, dy, sizePt)) / 2f
        }
    }
}
