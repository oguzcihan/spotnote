package com.spotnote.core.domain.geometry

import com.spotnote.core.domain.model.PdfPoint
import com.spotnote.core.domain.model.PdfRect
import com.spotnote.core.domain.model.StrokeSample
import com.spotnote.core.domain.model.VectorStrokeRecord
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Decides whether a just-finished pen stroke is a "scribble to erase" gesture (a dense back-and-forth
 * zig-zag drawn over existing ink) and, if so, which strokes it erases.
 *
 * The detector is deliberately CONSERVATIVE: a false negative leaves a harmless scribble on the page
 * (undoable), a false positive silently destroys notes. Every criterion below must hold:
 *
 * 1. **Size and speed** – at least [Config.minExtentPt] along the principal axis and, when the samples
 *    carry timing, a total duration of at most [Config.maxDurationMs].
 * 2. **Direction reversals** – the path is resampled at ~1 pt and projected onto its principal axis (PCA).
 *    A reversal only counts once the projection moves back by `max(minLegPt, minLegFraction * extent)`,
 *    so jitter and small wiggles are ignored and every leg spans ≥ 40 % of the scribble. At least
 *    [Config.minReversals] reversals (≥ 5 legs) are required.
 * 3. **Dense and compact** – path length / bbox diagonal ≥ [Config.minPathToDiagonal], and the extent across
 *    the axis is ≤ [Config.maxAspect] of the extent along it. Handwriting like "www", "mm", "M" or cursive
 *    advances steadily across the axis, so it has no reversals along its (long) principal axis or is not compact.
 * 4. **Parallel, overlapping legs** – every leg points within [Config.maxLegAngleDeg] of the axis and spans at
 *    least [Config.minLegOverlap] of the span of the leg before it (scribbles retrace themselves).
 * 5. **Coverage** – only strokes whose polyline lies at least [Config.minCoverage] (by length) inside the
 *    scribble's inflated bounding box are erased. A scribble covering nothing is ordinary ink (empty result).
 *
 * The function is pure: scribble samples + candidate strokes in, ids to erase out (empty = not an erase).
 */
object ScribbleEraseDetector {

    data class Config(
        val minSamples: Int = 12,
        val minExtentPt: Float = 20f,
        val maxDurationMs: Long = 1500L,
        val minReversals: Int = 4,
        val minLegPt: Float = 6f,
        val minLegFraction: Float = 0.4f,
        val minPathToDiagonal: Float = 3f,
        val maxAspect: Float = 0.4f,
        val maxLegAngleDeg: Float = 35f,
        val minLegOverlap: Float = 0.6f,
        val minCoverage: Float = 0.6f,
        val coverageMarginPt: Float = 4f,
        val resampleStepPt: Float = 1f,
    )

    /** Returns ids of [candidates] erased by the scribble; empty when the stroke is not a scribble-erase. */
    fun findStrokesToErase(
        scribble: List<StrokeSample>,
        candidates: List<VectorStrokeRecord>,
        config: Config = Config(),
    ): List<String> {
        if (candidates.isEmpty() || scribble.size < config.minSamples) return emptyList()
        val duration = scribble.last().elapsedMillis - scribble.first().elapsedMillis
        // Timing is optional: a zero span means the source carried no timestamps.
        if (duration > config.maxDurationMs) return emptyList()

        val path = resample(scribble, config.resampleStepPt)
        if (path.size < config.minSamples) return emptyList()
        val shape = analyzeShape(path, config) ?: return emptyList()

        val region = shape.bounds.inflate(config.coverageMarginPt)
        val covered = ArrayList<String>()
        for (stroke in candidates) {
            // Broad phase: cheap AABB reject before walking the polyline.
            if (!region.intersects(stroke.boundingBoxPt)) continue
            val margin = stroke.style.sizePt * 0.5f
            if (coveredFraction(stroke.samples, region.inflate(margin)) >= config.minCoverage) {
                covered.add(stroke.strokeId)
            }
        }
        return covered
    }

    private class Shape(val bounds: PdfRect)

    private fun analyzeShape(path: List<Pt>, config: Config): Shape? {
        var minX = Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE
        var cx = 0f
        var cy = 0f
        for (p in path) {
            minX = min(minX, p.x); maxX = max(maxX, p.x)
            minY = min(minY, p.y); maxY = max(maxY, p.y)
            cx += p.x; cy += p.y
        }
        cx /= path.size; cy /= path.size
        val bounds = PdfRect(minX, minY, maxX, maxY)

        // Principal axis via PCA of the uniformly resampled path.
        var sxx = 0f
        var syy = 0f
        var sxy = 0f
        for (p in path) {
            val dx = p.x - cx
            val dy = p.y - cy
            sxx += dx * dx; syy += dy * dy; sxy += dx * dy
        }
        val axisAngle = 0.5f * atan2(2f * sxy, sxx - syy)
        val ux = cos(axisAngle)
        val uy = sin(axisAngle)

        val t = FloatArray(path.size) { path[it].x * ux + path[it].y * uy }
        val minorMin = path.minOf { -it.x * uy + it.y * ux }
        val minorMax = path.maxOf { -it.x * uy + it.y * ux }
        val extent = t.max() - t.min()
        val minor = minorMax - minorMin
        if (extent < config.minExtentPt) return null
        if (minor > extent * config.maxAspect) return null

        val diagonal = hypot(maxX - minX, maxY - minY)
        var length = 0f
        for (i in 1 until path.size) length += hypot(path[i].x - path[i - 1].x, path[i].y - path[i - 1].y)
        if (diagonal <= 0f || length / diagonal < config.minPathToDiagonal) return null

        val legs = findLegs(t, max(config.minLegPt, config.minLegFraction * extent))
        if (legs.size - 1 < config.minReversals) return null

        val cosLimit = cos(Math.toRadians(config.maxLegAngleDeg.toDouble())).toFloat()
        for ((i, leg) in legs.withIndex()) {
            val dx = path[leg.endIndex].x - path[leg.startIndex].x
            val dy = path[leg.endIndex].y - path[leg.startIndex].y
            val len = hypot(dx, dy)
            if (len <= 0f || abs(dx * ux + dy * uy) / len < cosLimit) return null
            if (i > 0) {
                val prev = legs[i - 1]
                val overlap = min(max(leg.startT, leg.endT), max(prev.startT, prev.endT)) -
                    max(min(leg.startT, leg.endT), min(prev.startT, prev.endT))
                val shorter = min(abs(leg.endT - leg.startT), abs(prev.endT - prev.startT))
                if (shorter <= 0f || overlap / shorter < config.minLegOverlap) return null
            }
        }
        return Shape(bounds)
    }

    private class Leg(val startIndex: Int, val endIndex: Int, val startT: Float, val endT: Float)

    /** Hysteresis peak detection: a direction flip only counts after retreating at least [minLeg]. */
    private fun findLegs(t: FloatArray, minLeg: Float): List<Leg> {
        val legs = ArrayList<Leg>()
        var dir = 0
        var startIdx = 0
        var extIdx = 0
        for (i in 1 until t.size) {
            when {
                dir == 0 -> if (abs(t[i] - t[startIdx]) >= minLeg) {
                    dir = if (t[i] > t[startIdx]) 1 else -1
                    extIdx = i
                }
                dir > 0 -> if (t[i] >= t[extIdx]) extIdx = i else if (t[extIdx] - t[i] >= minLeg) {
                    legs.add(Leg(startIdx, extIdx, t[startIdx], t[extIdx]))
                    startIdx = extIdx; extIdx = i; dir = -1
                }
                else -> if (t[i] <= t[extIdx]) extIdx = i else if (t[i] - t[extIdx] >= minLeg) {
                    legs.add(Leg(startIdx, extIdx, t[startIdx], t[extIdx]))
                    startIdx = extIdx; extIdx = i; dir = 1
                }
            }
        }
        if (dir != 0) legs.add(Leg(startIdx, extIdx, t[startIdx], t[extIdx]))
        return legs
    }

    private class Pt(val x: Float, val y: Float)

    private fun resample(samples: List<StrokeSample>, step: Float): List<Pt> {
        val out = ArrayList<Pt>()
        var prev = Pt(samples[0].xPt, samples[0].yPt)
        out.add(prev)
        for (i in 1 until samples.size) {
            val cur = Pt(samples[i].xPt, samples[i].yPt)
            val d = hypot(cur.x - prev.x, cur.y - prev.y)
            val n = (d / step).toInt()
            for (k in 1..n) {
                val f = k * step / d
                out.add(Pt(prev.x + (cur.x - prev.x) * f, prev.y + (cur.y - prev.y) * f))
            }
            prev = cur
            if (out.size > MAX_RESAMPLED) return out
        }
        return out
    }

    /** Share of the polyline's length that lies inside [region] (a lone sample counts as 0 or 1). */
    private fun coveredFraction(samples: List<StrokeSample>, region: PdfRect): Float {
        if (samples.size == 1) return if (region.contains(PdfPoint(samples[0].xPt, samples[0].yPt))) 1f else 0f
        var total = 0f
        var inside = 0f
        for (i in 0 until samples.lastIndex) {
            val ax = samples[i].xPt
            val ay = samples[i].yPt
            val bx = samples[i + 1].xPt
            val by = samples[i + 1].yPt
            val len = hypot(bx - ax, by - ay)
            if (len == 0f) continue
            val steps = max(1, (len / COVERAGE_STEP_PT).toInt())
            val segLen = len / steps
            for (k in 0 until steps) {
                val f = (k + 0.5f) / steps
                total += segLen
                if (region.contains(PdfPoint(ax + (bx - ax) * f, ay + (by - ay) * f))) inside += segLen
            }
        }
        return if (total == 0f) 1f else inside / total
    }

    private const val COVERAGE_STEP_PT = 2f
    private const val MAX_RESAMPLED = 20_000
}
