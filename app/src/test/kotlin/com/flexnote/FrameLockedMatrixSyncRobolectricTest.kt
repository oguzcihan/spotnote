package com.flexnote

import android.graphics.Matrix
import android.graphics.RectF
import androidx.test.core.app.ApplicationProvider
import com.flexnote.core.domain.geometry.PageViewportTransform
import com.flexnote.core.domain.geometry.StrokeSpatialHitTester
import com.flexnote.core.domain.model.DrawingTool
import com.flexnote.core.domain.model.PdfPoint
import com.flexnote.core.domain.model.PdfRect
import com.flexnote.core.domain.model.StrokeSample
import com.flexnote.core.domain.model.StrokeStyle
import com.flexnote.core.domain.model.VectorStrokeRecord
import com.flexnote.ui.reader.PdfInkPageView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Verifies the frame-locked pinch-to-zoom & ink matrix synchronization invariant:
 * `PdfBitmapLayerView`, `DryStrokesCanvasView`, and `InProgressStrokesView`'s
 * `motionEventToWorldTransform` stay exact analytical inverses across zoom & pan updates.
 */
@RunWith(RobolectricTestRunner::class)
class FrameLockedMatrixSyncRobolectricTest {

    @Test
    fun allLayersUpdateSynchronouslyAndStayInverseAcrossZoomAndPan() {
        val pageView = PdfInkPageView(
            context = ApplicationProvider.getApplicationContext(),
            skipNativeInkInit = true,
        )
        pageView.bindPage(documentId = "doc-sync", pageIndex = 0, widthPt = 595f, heightPt = 842f)

        val base = PageViewportTransform(
            pageWidthPt = 595f,
            pageHeightPt = 842f,
            viewportWidthPx = 1600f,
            viewportHeightPx = 1200f,
        )
        val states = listOf(
            base,
            base.zoomAroundViewFocalPoint(800f, 600f, 1.75f, panDeltaXPx = 40f, panDeltaYPx = -25f),
            base.zoomAroundViewFocalPoint(500f, 450f, 3.5f, panDeltaXPx = -110f, panDeltaYPx = 90f),
        )

        val pdfMatrix = Matrix()
        val dryMatrix = Matrix()
        val worldInverseMatrix = Matrix()
        val pdfVals = FloatArray(9)
        val dryVals = FloatArray(9)
        val invVals = FloatArray(9)

        for (transform in states) {
            pageView.applyViewportTransformOnFrame(transform)

            pageView.pdfBitmapLayer.copyPdfToViewMatrix(pdfMatrix)
            pageView.dryStrokesLayer.copyPdfToViewMatrix(dryMatrix)
            pageView.copyMotionEventToWorldMatrix(worldInverseMatrix)

            pdfMatrix.getValues(pdfVals)
            dryMatrix.getValues(dryVals)
            worldInverseMatrix.getValues(invVals)

            // PDF bitmap layer and dry strokes layer must be bit-identical on the same frame.
            for (i in 0 until 9) {
                assertEquals("PDF vs dry matrix mismatch at index $i", pdfVals[i], dryVals[i], 1e-6f)
            }

            // `motionEventToWorldTransform` must map a zoomed screen point back to the exact PDF point.
            val samplePts = floatArrayOf(640f, 480f, 1120f, 760f)
            worldInverseMatrix.mapPoints(samplePts)
            val roundTrip = samplePts.clone()
            pdfMatrix.mapPoints(roundTrip)

            assertEquals(640f, roundTrip[0], 1e-2f)
            assertEquals(480f, roundTrip[1], 1e-2f)
            assertEquals(1120f, roundTrip[2], 1e-2f)
            assertEquals(760f, roundTrip[3], 1e-2f)
        }
    }

    @Test
    fun rectFIntersectsBroadPhaseFiltersPersistedBoundingBoxesBeforeNarrowPhase() {
        val strokes = (0 until 200).map { i ->
            val y = i * 10f
            val samples = listOf(
                StrokeSample(40f, y, 0.5f, 0f, 0f, 0L),
                StrokeSample(180f, y + 2f, 0.5f, 0f, 0f, 12L),
            )
            VectorStrokeRecord(
                strokeId = "stroke-$i",
                documentId = "doc-sync",
                pageIndex = 0,
                style = StrokeStyle(DrawingTool.PEN, 0xFF000000.toInt(), 2f),
                boundingBoxPt = VectorStrokeRecord.computeBoundingBox(samples, 2f),
                samples = samples,
                createdAtEpochMs = i.toLong(),
                zIndex = i.toLong(),
            )
        }

        val queryPdf = PdfRect.fromPoints(PdfPoint(100f, 500f), PdfPoint(100f, 505f)).inflate(8f)
        val queryRectF = RectF(queryPdf.leftPt, queryPdf.topPt, queryPdf.rightPt, queryPdf.bottomPt)
        val scratch = RectF()
        val candidates = strokes.filter { s ->
            scratch.set(s.boundingBoxPt.leftPt, s.boundingBoxPt.topPt, s.boundingBoxPt.rightPt, s.boundingBoxPt.bottomPt)
            RectF.intersects(queryRectF, scratch)
        }

        assertTrue("Expected RectF.intersects broad-phase to reject >95% of strokes, got ${candidates.size}", candidates.size <= 5)
        val result = StrokeSpatialHitTester.findStrokesHitByEraserSegment(
            strokes = candidates,
            startPt = PdfPoint(100f, 500f),
            endPt = PdfPoint(100f, 505f),
            eraserRadiusPt = 8f,
        )
        assertTrue(result.hitStrokeIds.contains("stroke-50"))
    }
}
