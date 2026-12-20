package com.spotnote.core.domain.geometry

import com.spotnote.core.domain.model.DrawingTool
import com.spotnote.core.domain.model.PdfPoint
import com.spotnote.core.domain.model.PdfRect
import com.spotnote.core.domain.model.StrokeSample
import com.spotnote.core.domain.model.StrokeStyle
import com.spotnote.core.domain.model.VectorStrokeRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StrokeSpatialHitTesterTest {

    private fun makeLineStroke(id: String, x0: Float, y0: Float, x1: Float, y1: Float, widthPt: Float = 2f): VectorStrokeRecord {
        val samples = listOf(
            StrokeSample(x0, y0, 0.5f, 0f, 0f, 0L),
            StrokeSample(x1, y1, 0.5f, 0f, 0f, 16L),
        )
        return VectorStrokeRecord(
            strokeId = id,
            documentId = "doc-1",
            pageIndex = 0,
            style = StrokeStyle(DrawingTool.PEN, 0xFF111111.toInt(), widthPt),
            boundingBoxPt = VectorStrokeRecord.computeBoundingBox(samples, widthPt),
            samples = samples,
            createdAtEpochMs = 100L,
            zIndex = 1L,
        )
    }

    @Test
    fun broadPhaseAabbRejectsMajorityOfStrokesOnDensePage() {
        val strokes = (0 until 500).map { i ->
            val y = i * 5f
            makeLineStroke("s-$i", x0 = 50f, y0 = y, x1 = 150f, y1 = y + 1f)
        }
        val result = StrokeSpatialHitTester.findStrokesHitByEraserSegment(
            strokes = strokes,
            startPt = PdfPoint(100f, 500f),
            endPt = PdfPoint(100f, 502f),
            eraserRadiusPt = 6f,
        )
        assertEquals(500, result.broadPhaseTested)
        assertTrue("Expected broad-phase to reject >95% of strokes, got narrow=${result.narrowPhaseEvaluated}", result.narrowPhaseEvaluated < 10)
        assertTrue(result.hitStrokeIds.contains("s-100"))
    }

    @Test
    fun narrowPhaseDoesNotHitDiagonalStrokeInsideSameBoundingBox() {
        // Stroke goes from (0, 0) to (100, 100) — its AABB covers (90, 10), far from the line.
        val diagonal = makeLineStroke("diag", 0f, 0f, 100f, 100f, widthPt = 2f)
        val miss = StrokeSpatialHitTester.findStrokesHitByEraserSegment(
            strokes = listOf(diagonal),
            startPt = PdfPoint(90f, 10f),
            endPt = PdfPoint(92f, 12f),
            eraserRadiusPt = 4f,
        )
        assertEquals(1, miss.narrowPhaseEvaluated)
        assertTrue(miss.hitStrokeIds.isEmpty())

        val hit = StrokeSpatialHitTester.findStrokesHitByEraserSegment(
            strokes = listOf(diagonal),
            startPt = PdfPoint(48f, 52f),
            endPt = PdfPoint(52f, 48f),
            eraserRadiusPt = 4f,
        )
        assertEquals(listOf("diag"), hit.hitStrokeIds)
    }

    @Test
    fun marqueeSelectionUsesBroadPhaseAndFindsOnlyIntersectingStrokes() {
        val s1 = makeLineStroke("inside", 100f, 100f, 120f, 120f)
        val s2 = makeLineStroke("crossing", 80f, 110f, 160f, 110f)
        val s3 = makeLineStroke("outside", 300f, 300f, 400f, 320f)

        val result = StrokeSpatialHitTester.findStrokesIntersectingRect(
            strokes = listOf(s1, s2, s3),
            selectionRectPt = PdfRect(95f, 95f, 140f, 140f),
        )
        assertEquals(3, result.broadPhaseTested)
        assertEquals(2, result.narrowPhaseEvaluated)
        assertEquals(listOf("inside", "crossing"), result.hitStrokeIds)
    }
}
