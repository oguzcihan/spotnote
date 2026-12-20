package com.flexnote.core.domain.geometry

import com.flexnote.core.domain.model.StrokeSample
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.hypot

/**
 * Shape of the fountain pen's line: a round nib that swells with pressure and runs out to a point
 * at both ends of the stroke.
 *
 * For `DrawingTool.FOUNTAIN_PEN` samples, `pressure` already includes writing speed and the user's
 * sensitivity, and `tiltRadians` holds the tip sharpness (see [sharpnessToTilt]), because the nib is
 * round and has no use for the pen's tilt. The ink brush and the plain vector renderers share these
 * constants so that both give the same line.
 */
object FountainNib {

    /** Line width as a multiple of the pen size at zero and at full pressure. */
    const val MIN_PRESSURE_SCALE = 0.35f
    const val MAX_PRESSURE_SCALE = 1.65f

    /** Length of the tapered ends in multiples of the pen size, and what is left at the very end. */
    const val START_TAPER_SIZES = 2f
    const val START_TAPER_FLOOR = 0.45f
    const val END_TAPER_SIZES = 4f
    const val END_TAPER_FLOOR = 0.15f

    const val FULL_SHARPNESS_TILT = (PI / 2).toFloat()

    /** Pieces are kept this short, so that a taper between distant samples shows no steps. */
    private const val MAX_PIECE_SIZES = 0.5f
    private const val MAX_PIECES_PER_SEGMENT = 24

    fun sharpnessToTilt(sharpness: Float): Float = sharpness.coerceIn(0f, 1f) * FULL_SHARPNESS_TILT

    /** Line width at a point that is [traveledPt] from the start and [remainingPt] from the end. */
    fun width(pressure: Float, sharpnessTilt: Float, traveledPt: Float, remainingPt: Float, sizePt: Float): Float {
        val swell = lerp(MIN_PRESSURE_SCALE, MAX_PRESSURE_SCALE, pressure.coerceIn(0f, 1f))
        val start = lerp(START_TAPER_FLOOR, 1f, (traveledPt / (START_TAPER_SIZES * sizePt)).coerceIn(0f, 1f))
        val end = lerp(END_TAPER_FLOOR, 1f, (remainingPt / (END_TAPER_SIZES * sizePt)).coerceIn(0f, 1f))
        val sharpness = (sharpnessTilt / FULL_SHARPNESS_TILT).coerceIn(0f, 1f)
        return sizePt * swell * lerp(1f, start, sharpness) * lerp(1f, end, sharpness)
    }

    internal inline fun forEachPiece(
        samples: List<StrokeSample>,
        sizePt: Float,
        line: (x0: Float, y0: Float, x1: Float, y1: Float, width: Float) -> Unit,
    ) {
        val first = samples.first()
        if (samples.size == 1) {
            line(first.xPt, first.yPt, first.xPt, first.yPt, width(first.pressure, first.tiltRadians, 0f, 0f, sizePt))
            return
        }
        var total = 0f
        for (i in 1 until samples.size) total += distance(samples[i - 1], samples[i])
        var traveled = 0f
        for (i in 1 until samples.size) {
            val a = samples[i - 1]
            val b = samples[i]
            val length = distance(a, b)
            val pieces = ceil(length / (MAX_PIECE_SIZES * sizePt)).toInt().coerceIn(1, MAX_PIECES_PER_SEGMENT)
            for (piece in 0 until pieces) {
                val from = piece / pieces.toFloat()
                val to = (piece + 1) / pieces.toFloat()
                val middle = (from + to) / 2f
                val at = traveled + length * middle
                val width = width(lerp(a.pressure, b.pressure, middle), a.tiltRadians, at, total - at, sizePt)
                line(lerp(a.xPt, b.xPt, from), lerp(a.yPt, b.yPt, from), lerp(a.xPt, b.xPt, to), lerp(a.yPt, b.yPt, to), width)
            }
            traveled += length
        }
    }

    internal fun distance(a: StrokeSample, b: StrokeSample): Float = hypot(b.xPt - a.xPt, b.yPt - a.yPt)

    internal fun lerp(from: Float, to: Float, fraction: Float): Float = from + (to - from) * fraction
}
