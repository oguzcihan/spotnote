package com.flexnote.core.domain.geometry

import com.flexnote.core.domain.model.PdfPoint
import com.flexnote.core.domain.model.StrokeSample
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

enum class ShapeKind { LINE, ELLIPSE, TRIANGLE, RECTANGLE, POLYGON }

data class RecognizedShape(val kind: ShapeKind, val samples: List<StrokeSample>)

/** Replaces a rough freehand drawing by the clean geometric shape it resembles. */
object ShapeRecognizer {

    /** Returns null when the drawing resembles no supported shape, so the original ink is kept. */
    fun recognize(samples: List<StrokeSample>): RecognizedShape? {
        if (samples.size < 3) return null
        val points = samples.map { PdfPoint(it.xPt, it.yPt) }
        val left = points.minOf { it.xPt }
        val right = points.maxOf { it.xPt }
        val top = points.minOf { it.yPt }
        val bottom = points.maxOf { it.yPt }
        val diagonal = hypot(right - left, bottom - top)
        if (diagonal < MIN_DIAGONAL_PT) return null

        val first = points.first()
        val last = points.last()
        val chord = distance(first, last)
        if (chord > diagonal * CLOSED_GAP_RATIO) {
            val maxDeviation = points.maxOf { sqrt(StrokeSpatialHitTester.pointToSegmentDistanceSq(it, first, last)) }
            return if (maxDeviation <= chord * LINE_DEVIATION_RATIO) line(first, last) else null
        }

        val cx = (left + right) / 2f
        val cy = (top + bottom) / 2f
        val rx = max(1f, (right - left) / 2f)
        val ry = max(1f, (bottom - top) / 2f)
        val ellipseError = points
            .map { abs(hypot((it.xPt - cx) / rx, (it.yPt - cy) / ry) - 1f) }
            .average()
        if (ellipseError < ELLIPSE_ERROR) return ellipse(cx, cy, rx, ry)

        val corners = closedCorners(points, diagonal * CORNER_TOLERANCE_RATIO)
        return when (corners.size) {
            3 -> polygon(ShapeKind.TRIANGLE, corners)
            4 -> if (isAxisAligned(corners)) {
                polygon(
                    ShapeKind.RECTANGLE,
                    listOf(PdfPoint(left, top), PdfPoint(right, top), PdfPoint(right, bottom), PdfPoint(left, bottom)),
                )
            } else {
                polygon(ShapeKind.POLYGON, corners)
            }
            5, 6 -> polygon(ShapeKind.POLYGON, corners)
            else -> null
        }
    }

    private fun line(a: PdfPoint, b: PdfPoint): RecognizedShape {
        val angle = abs(atan2(b.yPt - a.yPt, b.xPt - a.xPt)) * 180f / PI.toFloat()
        val end = when {
            angle < AXIS_SNAP_DEG || angle > 180f - AXIS_SNAP_DEG -> PdfPoint(b.xPt, a.yPt)
            abs(angle - 90f) < AXIS_SNAP_DEG -> PdfPoint(a.xPt, b.yPt)
            else -> b
        }
        return RecognizedShape(ShapeKind.LINE, trace(listOf(a, end)))
    }

    private fun ellipse(cx: Float, cy: Float, rx: Float, ry: Float): RecognizedShape {
        val circular = abs(rx - ry) / max(rx, ry) < CIRCLE_SNAP_RATIO
        val a = if (circular) (rx + ry) / 2f else rx
        val b = if (circular) a else ry
        val points = (0..ELLIPSE_SEGMENTS).map { i ->
            val t = 2.0 * PI * i / ELLIPSE_SEGMENTS
            PdfPoint(cx + a * cos(t).toFloat(), cy + b * sin(t).toFloat())
        }
        return RecognizedShape(ShapeKind.ELLIPSE, trace(points))
    }

    private fun polygon(kind: ShapeKind, corners: List<PdfPoint>) =
        RecognizedShape(kind, trace(corners + corners.first()))

    /** Evenly spaced samples along the outline, with constant pressure and monotonic time. */
    private fun trace(outline: List<PdfPoint>): List<StrokeSample> {
        val points = ArrayList<PdfPoint>()
        points.add(outline.first())
        for (i in 1 until outline.size) {
            val a = outline[i - 1]
            val b = outline[i]
            val steps = max(1, ceil(distance(a, b) / TRACE_STEP_PT).toInt())
            for (s in 1..steps) {
                val t = s.toFloat() / steps
                points.add(PdfPoint(a.xPt + (b.xPt - a.xPt) * t, a.yPt + (b.yPt - a.yPt) * t))
            }
        }
        return points.mapIndexed { i, p -> StrokeSample(p.xPt, p.yPt, pressure = 0.5f, elapsedMillis = i * TRACE_STEP_MS) }
    }

    /** Corner points of a closed outline, independent of where on the outline the pen started. */
    private fun closedCorners(points: List<PdfPoint>, tolerance: Float): List<PdfPoint> {
        // Start at the point farthest from the centroid: it is a true corner for any polygon.
        val cx = points.map { it.xPt }.average().toFloat()
        val cy = points.map { it.yPt }.average().toFloat()
        val start = points.indices.maxBy { hypot(points[it].xPt - cx, points[it].yPt - cy) }
        val ring = points.drop(start) + points.take(start) + points[start]
        val simplified = simplify(ring, tolerance).dropLast(1).toMutableList()
        // The gap between pen-down and pen-up can leave two points for one corner.
        var i = 0
        while (simplified.size > 3 && i < simplified.size) {
            val next = (i + 1) % simplified.size
            if (distance(simplified[i], simplified[next]) < tolerance * 2.5f) simplified.removeAt(next) else i++
        }
        return simplified
    }

    private fun simplify(points: List<PdfPoint>, tolerance: Float): List<PdfPoint> {
        if (points.size < 3) return points
        val a = points.first()
        val b = points.last()
        var index = 0
        var farthest = 0f
        for (i in 1 until points.lastIndex) {
            val d = sqrt(StrokeSpatialHitTester.pointToSegmentDistanceSq(points[i], a, b))
            if (d > farthest) {
                farthest = d
                index = i
            }
        }
        if (farthest <= tolerance) return listOf(a, b)
        return simplify(points.subList(0, index + 1), tolerance).dropLast(1) +
            simplify(points.subList(index, points.size), tolerance)
    }

    private fun isAxisAligned(corners: List<PdfPoint>): Boolean = corners.indices.all { i ->
        val a = corners[i]
        val b = corners[(i + 1) % corners.size]
        val angle = abs(atan2(b.yPt - a.yPt, b.xPt - a.xPt)) * 180f / PI.toFloat() % 90f
        angle < RECT_SNAP_DEG || angle > 90f - RECT_SNAP_DEG
    }

    private fun distance(a: PdfPoint, b: PdfPoint): Float = hypot(b.xPt - a.xPt, b.yPt - a.yPt)

    private const val MIN_DIAGONAL_PT = 10f
    private const val CLOSED_GAP_RATIO = 0.25f
    private const val LINE_DEVIATION_RATIO = 0.08f
    private const val ELLIPSE_ERROR = 0.085
    private const val CORNER_TOLERANCE_RATIO = 0.09f
    private const val AXIS_SNAP_DEG = 5f
    private const val RECT_SNAP_DEG = 14f
    private const val CIRCLE_SNAP_RATIO = 0.12f
    private const val ELLIPSE_SEGMENTS = 96
    private const val TRACE_STEP_PT = 2f
    private const val TRACE_STEP_MS = 4L
}
