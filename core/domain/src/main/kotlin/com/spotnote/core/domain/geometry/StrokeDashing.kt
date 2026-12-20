package com.spotnote.core.domain.geometry

import com.spotnote.core.domain.input.LineStyle
import com.spotnote.core.domain.model.StrokeSample
import kotlin.math.hypot
import kotlin.math.max

/**
 * Cuts a finished stroke into dashes or dots along its arc length. The pieces are stored as separate
 * strokes, so a dashed line is drawn exactly like any other ink and needs no render-time work.
 */
object StrokeDashing {

    /** Dash and gap lengths in units of the stroke width. */
    private const val DASH = 3f
    private const val DASH_GAP = 2f
    private const val DOT = 1f
    private const val DOT_GAP = 1.5f

    /** Widths below this are treated as this wide, so hairlines still get visible dashes. */
    private const val MIN_WIDTH_PT = 0.5f

    /** Returns the pieces in drawing order; [LineStyle.SOLID] and degenerate input return the stroke whole. */
    fun split(samples: List<StrokeSample>, widthPt: Float, style: LineStyle): List<List<StrokeSample>> {
        if (style == LineStyle.SOLID || samples.size < 2) return listOf(samples)
        val width = max(widthPt, MIN_WIDTH_PT)
        val on = width * if (style == LineStyle.DASHED) DASH else DOT
        val off = width * if (style == LineStyle.DASHED) DASH_GAP else DOT_GAP

        val cumulative = FloatArray(samples.size)
        for (i in 1 until samples.size) {
            cumulative[i] = cumulative[i - 1] + hypot(samples[i].xPt - samples[i - 1].xPt, samples[i].yPt - samples[i - 1].yPt)
        }
        val total = cumulative.last()
        if (total <= on) return listOf(samples)

        val pieces = ArrayList<List<StrokeSample>>()
        var start = 0f
        while (start < total) {
            // A short remainder is kept as a dash of its own only when it is long enough to see.
            val end = minOf(start + on, total)
            if (end - start >= on * MIN_LAST_PIECE) pieces.add(piece(samples, cumulative, start, end))
            start += on + off
        }
        return pieces.ifEmpty { listOf(samples) }
    }

    private const val MIN_LAST_PIECE = 0.5f

    private fun piece(samples: List<StrokeSample>, cumulative: FloatArray, from: Float, to: Float): List<StrokeSample> {
        val out = ArrayList<StrokeSample>()
        out.add(at(samples, cumulative, from))
        for (i in 1 until samples.size - 1) {
            if (cumulative[i] > from && cumulative[i] < to) out.add(samples[i])
        }
        out.add(at(samples, cumulative, to))
        return out
    }

    private fun at(samples: List<StrokeSample>, cumulative: FloatArray, distance: Float): StrokeSample {
        var i = 1
        while (i < samples.lastIndex && cumulative[i] < distance) i++
        val a = samples[i - 1]
        val b = samples[i]
        val span = cumulative[i] - cumulative[i - 1]
        val t = if (span <= 0f) 0f else ((distance - cumulative[i - 1]) / span).coerceIn(0f, 1f)
        fun lerp(x: Float, y: Float) = x + (y - x) * t
        return StrokeSample(
            xPt = lerp(a.xPt, b.xPt),
            yPt = lerp(a.yPt, b.yPt),
            pressure = lerp(a.pressure, b.pressure),
            tiltRadians = lerp(a.tiltRadians, b.tiltRadians),
            orientationRadians = a.orientationRadians,
            elapsedMillis = a.elapsedMillis + ((b.elapsedMillis - a.elapsedMillis) * t).toLong(),
        )
    }
}

/** Straight segment from the first to the last point of a stroke, with an even width. */
object StraightStroke {
    private const val STEP_PT = 2f

    fun from(samples: List<StrokeSample>): List<StrokeSample> {
        if (samples.size < 2) return samples
        val first = samples.first()
        val last = samples.last()
        val pressure = samples.map { it.pressure }.average().toFloat()
        val length = hypot(last.xPt - first.xPt, last.yPt - first.yPt)
        val steps = max(1, kotlin.math.ceil(length / STEP_PT).toInt())
        val duration = last.elapsedMillis - first.elapsedMillis
        return (0..steps).map { i ->
            val t = i.toFloat() / steps
            StrokeSample(
                xPt = first.xPt + (last.xPt - first.xPt) * t,
                yPt = first.yPt + (last.yPt - first.yPt) * t,
                pressure = pressure,
                tiltRadians = first.tiltRadians,
                orientationRadians = first.orientationRadians,
                elapsedMillis = first.elapsedMillis + (duration * t).toLong(),
            )
        }
    }
}
