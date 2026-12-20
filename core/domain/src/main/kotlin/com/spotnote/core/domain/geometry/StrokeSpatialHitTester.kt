package com.spotnote.core.domain.geometry

import com.spotnote.core.domain.model.PdfPoint
import com.spotnote.core.domain.model.PdfRect
import com.spotnote.core.domain.model.VectorStrokeRecord
import kotlin.math.max
import kotlin.math.min

/**
 * Diagnostics and matched IDs returned by [StrokeSpatialHitTester].
 * Exposing broad-phase and narrow-phase counts makes O(n) AABB rejection directly testable.
 */
data class HitTestResult(
    val hitStrokeIds: List<String>,
    val broadPhaseTested: Int,
    val narrowPhaseEvaluated: Int,
)

/**
 * Two-stage spatial hit-tester keeping eraser and marquee/lasso selection responsive at 120Hz:
 * 1. Broad phase: O(n) axis-aligned bounding-box overlap pre-filter (`PdfRect.intersects`).
 * 2. Narrow phase: Exact segment-to-polyline distance (or rect intersection) only on survivors.
 */
object StrokeSpatialHitTester {

    fun findStrokesHitByEraserSegment(
        strokes: List<VectorStrokeRecord>,
        startPt: PdfPoint,
        endPt: PdfPoint,
        eraserRadiusPt: Float,
    ): HitTestResult {
        val radius = max(0f, eraserRadiusPt)
        val eraserAabb = PdfRect.fromPoints(startPt, endPt).inflate(radius)
        val hits = ArrayList<String>()
        var narrowEvaluated = 0

        for (stroke in strokes) {
            // Broad-phase O(n) AABB pre-filter against persisted stroke bounding box.
            if (!eraserAabb.intersects(stroke.boundingBoxPt)) continue

            narrowEvaluated++
            val threshold = radius + stroke.style.sizePt * 0.5f
            val thresholdSq = threshold * threshold
            if (polylineHitsSegment(stroke, startPt, endPt, thresholdSq)) {
                hits.add(stroke.strokeId)
            }
        }
        return HitTestResult(
            hitStrokeIds = hits,
            broadPhaseTested = strokes.size,
            narrowPhaseEvaluated = narrowEvaluated,
        )
    }

    fun findStrokesIntersectingRect(
        strokes: List<VectorStrokeRecord>,
        selectionRectPt: PdfRect,
    ): HitTestResult {
        val target = selectionRectPt.normalized()
        val hits = ArrayList<String>()
        var narrowEvaluated = 0

        for (stroke in strokes) {
            // Broad-phase O(n) AABB pre-filter.
            if (!target.intersects(stroke.boundingBoxPt)) continue

            narrowEvaluated++
            val samples = stroke.samples
            var matched = false
            val expanded = target.inflate(stroke.style.sizePt * 0.5f)
            if (samples.size == 1) {
                matched = expanded.contains(PdfPoint(samples[0].xPt, samples[0].yPt))
            } else {
                for (i in 0 until samples.lastIndex) {
                    val a = PdfPoint(samples[i].xPt, samples[i].yPt)
                    val b = PdfPoint(samples[i + 1].xPt, samples[i + 1].yPt)
                    if (segmentIntersectsRect(a, b, expanded)) {
                        matched = true
                        break
                    }
                }
            }
            if (matched) hits.add(stroke.strokeId)
        }
        return HitTestResult(
            hitStrokeIds = hits,
            broadPhaseTested = strokes.size,
            narrowPhaseEvaluated = narrowEvaluated,
        )
    }

    private fun polylineHitsSegment(
        stroke: VectorStrokeRecord,
        eraserA: PdfPoint,
        eraserB: PdfPoint,
        thresholdSq: Float,
    ): Boolean {
        val samples = stroke.samples
        if (samples.size == 1) {
            val pt = PdfPoint(samples[0].xPt, samples[0].yPt)
            return pointToSegmentDistanceSq(pt, eraserA, eraserB) <= thresholdSq
        }
        for (i in 0 until samples.lastIndex) {
            val sA = PdfPoint(samples[i].xPt, samples[i].yPt)
            val sB = PdfPoint(samples[i + 1].xPt, samples[i + 1].yPt)
            if (segmentToSegmentDistanceSq(eraserA, eraserB, sA, sB) <= thresholdSq) {
                return true
            }
        }
        return false
    }

    internal fun segmentIntersectsRect(a: PdfPoint, b: PdfPoint, rect: PdfRect): Boolean {
        if (rect.contains(a) || rect.contains(b)) return true
        val segBox = PdfRect.fromPoints(a, b)
        if (!segBox.intersects(rect)) return false

        val topLeft = PdfPoint(rect.leftPt, rect.topPt)
        val topRight = PdfPoint(rect.rightPt, rect.topPt)
        val bottomLeft = PdfPoint(rect.leftPt, rect.bottomPt)
        val bottomRight = PdfPoint(rect.rightPt, rect.bottomPt)

        return segmentsIntersect(a, b, topLeft, topRight) ||
            segmentsIntersect(a, b, topRight, bottomRight) ||
            segmentsIntersect(a, b, bottomRight, bottomLeft) ||
            segmentsIntersect(a, b, bottomLeft, topLeft)
    }

    internal fun pointToSegmentDistanceSq(p: PdfPoint, a: PdfPoint, b: PdfPoint): Float {
        val abX = b.xPt - a.xPt
        val abY = b.yPt - a.yPt
        val lenSq = abX * abX + abY * abY
        if (lenSq <= 1e-6f) {
            val dx = p.xPt - a.xPt
            val dy = p.yPt - a.yPt
            return dx * dx + dy * dy
        }
        val t = (((p.xPt - a.xPt) * abX + (p.yPt - a.yPt) * abY) / lenSq).coerceIn(0f, 1f)
        val projX = a.xPt + t * abX
        val projY = a.yPt + t * abY
        val dx = p.xPt - projX
        val dy = p.yPt - projY
        return dx * dx + dy * dy
    }

    internal fun segmentToSegmentDistanceSq(
        a: PdfPoint,
        b: PdfPoint,
        c: PdfPoint,
        d: PdfPoint,
    ): Float {
        if (segmentsIntersect(a, b, c, d)) return 0f
        return min(
            min(pointToSegmentDistanceSq(a, c, d), pointToSegmentDistanceSq(b, c, d)),
            min(pointToSegmentDistanceSq(c, a, b), pointToSegmentDistanceSq(d, a, b)),
        )
    }

    private fun segmentsIntersect(a: PdfPoint, b: PdfPoint, c: PdfPoint, d: PdfPoint): Boolean {
        val d1 = cross(c, d, a)
        val d2 = cross(c, d, b)
        val d3 = cross(a, b, c)
        val d4 = cross(a, b, d)

        if (((d1 > 0f && d2 < 0f) || (d1 < 0f && d2 > 0f)) &&
            ((d3 > 0f && d4 < 0f) || (d3 < 0f && d4 > 0f))
        ) {
            return true
        }
        return (d1 == 0f && onSegment(c, d, a)) ||
            (d2 == 0f && onSegment(c, d, b)) ||
            (d3 == 0f && onSegment(a, b, c)) ||
            (d4 == 0f && onSegment(a, b, d))
    }

    private fun cross(a: PdfPoint, b: PdfPoint, c: PdfPoint): Float =
        (b.xPt - a.xPt) * (c.yPt - a.yPt) - (b.yPt - a.yPt) * (c.xPt - a.xPt)

    private fun onSegment(a: PdfPoint, b: PdfPoint, p: PdfPoint): Boolean =
        p.xPt in min(a.xPt, b.xPt)..max(a.xPt, b.xPt) &&
            p.yPt in min(a.yPt, b.yPt)..max(a.yPt, b.yPt)
}
