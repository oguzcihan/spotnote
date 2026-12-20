package com.spotnote.core.domain.geometry

import com.spotnote.core.domain.model.PdfPoint
import com.spotnote.core.domain.model.PdfRect
import com.spotnote.core.domain.model.StrokeSample
import com.spotnote.core.domain.model.VectorStrokeRecord
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** Immutable edits applied to lasso selections. */
object StrokeEditing {

    fun translate(stroke: VectorStrokeRecord, dxPt: Float, dyPt: Float): VectorStrokeRecord {
        val b = stroke.boundingBoxPt
        return stroke.copy(
            boundingBoxPt = PdfRect(b.leftPt + dxPt, b.topPt + dyPt, b.rightPt + dxPt, b.bottomPt + dyPt),
            samples = stroke.samples.map { it.copy(xPt = it.xPt + dxPt, yPt = it.yPt + dyPt) },
        )
    }

    fun withSamples(stroke: VectorStrokeRecord, samples: List<StrokeSample>, strokeId: String): VectorStrokeRecord =
        stroke.copy(
            strokeId = strokeId,
            samples = samples,
            boundingBoxPt = VectorStrokeRecord.computeBoundingBox(samples, stroke.style.sizePt),
        )

    /** Evenly sampled horizontal line, used to mark up printed text as regular ink. */
    fun horizontalLine(fromX: Float, toX: Float, y: Float): List<StrokeSample> {
        val steps = max(1, ceil((toX - fromX) / LINE_STEP_PT).toInt())
        return (0..steps).map { i ->
            StrokeSample(fromX + (toX - fromX) * i / steps, y, pressure = 0.5f, elapsedMillis = i * LINE_STEP_MS)
        }
    }

    private const val LINE_STEP_PT = 2f
    private const val LINE_STEP_MS = 4L

    fun unionBounds(strokes: Collection<VectorStrokeRecord>): PdfRect? =
        strokes.map { it.boundingBoxPt }.reduceOrNull { a, b ->
            PdfRect(
                min(a.leftPt, b.leftPt),
                min(a.topPt, b.topPt),
                max(a.rightPt, b.rightPt),
                max(a.bottomPt, b.bottomPt),
            )
        }
}

/** Selects strokes whose samples lie mostly inside a freeform loop. */
object LassoSelector {

    fun select(strokes: List<VectorStrokeRecord>, polygon: List<PdfPoint>): List<VectorStrokeRecord> {
        if (polygon.size < 3) return emptyList()
        val bounds = PdfRect(
            polygon.minOf { it.xPt },
            polygon.minOf { it.yPt },
            polygon.maxOf { it.xPt },
            polygon.maxOf { it.yPt },
        )
        return strokes.filter { stroke ->
            // Broad-phase AABB rejection before the per-sample polygon test.
            bounds.intersects(stroke.boundingBoxPt) &&
                stroke.samples.count { contains(polygon, it.xPt, it.yPt) } * 2 >= stroke.samples.size
        }
    }

    internal fun contains(polygon: List<PdfPoint>, x: Float, y: Float): Boolean {
        var inside = false
        var j = polygon.lastIndex
        for (i in polygon.indices) {
            val a = polygon[i]
            val b = polygon[j]
            if ((a.yPt > y) != (b.yPt > y) &&
                x < (b.xPt - a.xPt) * (y - a.yPt) / (b.yPt - a.yPt) + a.xPt
            ) {
                inside = !inside
            }
            j = i
        }
        return inside
    }
}

/** Cuts the part of a stroke covered by an eraser movement and keeps the remaining pieces. */
object PartialEraser {

    /**
     * Returns null when the stroke is untouched, otherwise the sample runs that survive
     * (an empty list means the stroke is fully erased).
     */
    fun erase(
        stroke: VectorStrokeRecord,
        startPt: PdfPoint,
        endPt: PdfPoint,
        radiusPt: Float,
    ): List<List<StrokeSample>>? {
        val limit = radiusPt + stroke.style.sizePt * 0.5f
        val limitSq = limit * limit
        val dense = densify(stroke.samples, max(0.5f, limit * 0.25f))
        val runs = ArrayList<List<StrokeSample>>()
        var current = ArrayList<StrokeSample>()
        var touched = false
        for (sample in dense) {
            val distSq = StrokeSpatialHitTester.pointToSegmentDistanceSq(
                PdfPoint(sample.xPt, sample.yPt),
                startPt,
                endPt,
            )
            if (distSq <= limitSq) {
                touched = true
                if (current.isNotEmpty()) runs.add(current)
                current = ArrayList()
            } else {
                current.add(sample)
            }
        }
        if (!touched) return null
        if (current.isNotEmpty()) runs.add(current)
        // Single leftover points are invisible crumbs rather than intentional dots.
        return runs.filter { it.size >= 2 }
    }

    private fun densify(samples: List<StrokeSample>, stepPt: Float): List<StrokeSample> {
        val out = ArrayList<StrokeSample>(samples.size)
        for (i in samples.indices) {
            val b = samples[i]
            if (i > 0) {
                val a = samples[i - 1]
                val steps = ceil(hypot(b.xPt - a.xPt, b.yPt - a.yPt) / stepPt).toInt()
                for (s in 1 until steps) {
                    val t = s.toFloat() / steps
                    out.add(
                        a.copy(
                            xPt = a.xPt + (b.xPt - a.xPt) * t,
                            yPt = a.yPt + (b.yPt - a.yPt) * t,
                            pressure = a.pressure + (b.pressure - a.pressure) * t,
                            elapsedMillis = a.elapsedMillis + ((b.elapsedMillis - a.elapsedMillis) * t).toLong(),
                        ),
                    )
                }
            }
            out.add(b)
        }
        return out
    }
}
