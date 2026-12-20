package com.spotnote.core.domain.geometry

import com.spotnote.core.domain.model.PdfPoint
import com.spotnote.core.domain.model.PdfRect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PageViewportTransformTest {

    @Test
    fun roundTripViewAndPdfPointsAreExactAcrossZoomAndPanStates() {
        val base = PageViewportTransform(
            pageWidthPt = 595f,
            pageHeightPt = 842f,
            viewportWidthPx = 1600f,
            viewportHeightPx = 1200f,
        )
        assertFalse(base.isZoomed)

        val states = listOf(
            base,
            base.zoomAroundViewFocalPoint(800f, 600f, 1.75f, panDeltaXPx = 64f, panDeltaYPx = -42f),
            base.zoomAroundViewFocalPoint(420f, 310f, 3.25f, panDeltaXPx = -120f, panDeltaYPx = 85f),
            base.focusOnPdfRect(PdfRect(120f, 220f, 410f, 380f), targetZoom = 2.4f),
        )

        val testPoints = listOf(
            PdfPoint(0f, 0f),
            PdfPoint(297.5f, 421f),
            PdfPoint(595f, 842f),
            PdfPoint(123.4f, 678.9f),
        )

        for (transform in states) {
            for (pt in testPoints) {
                val (vx, vy) = transform.pdfToViewPoint(pt)
                val back = transform.viewToPdfPoint(vx, vy)
                assertEquals(pt.xPt, back.xPt, 1e-3f)
                assertEquals(pt.yPt, back.yPt, 1e-3f)
            }
            assertMatricesAreInverse(transform.toPdfToViewMatrixValues(), transform.toViewToPdfMatrixValues())
        }
        assertTrue(states[1].isZoomed)
        assertTrue(states[2].isZoomed)
    }

    @Test
    fun focalPointRemainsPinnedUnderFingersDuringPinchZoom() {
        val initial = PageViewportTransform(
            pageWidthPt = 612f,
            pageHeightPt = 792f,
            viewportWidthPx = 1800f,
            viewportHeightPx = 1200f,
        )
        val focalX = 950f
        val focalY = 520f
        val beforePdf = initial.viewToPdfPoint(focalX, focalY)

        val zoomed = initial.zoomAroundViewFocalPoint(
            focalXPx = focalX,
            focalYPx = focalY,
            scaleFactor = 2.2f,
            panDeltaXPx = 0f,
            panDeltaYPx = 0f,
        )
        val afterPdf = zoomed.viewToPdfPoint(focalX, focalY)

        assertEquals(beforePdf.xPt, afterPdf.xPt, 0.05f)
        assertEquals(beforePdf.yPt, afterPdf.yPt, 0.05f)
    }

    private fun assertMatricesAreInverse(a: FloatArray, b: FloatArray) {
        for (r in 0..2) {
            for (c in 0..2) {
                val dot = a[r * 3] * b[c] + a[r * 3 + 1] * b[3 + c] + a[r * 3 + 2] * b[6 + c]
                val expected = if (r == c) 1f else 0f
                assertEquals("Matrix product mismatch at ($r,$c)", expected, dot, 1e-4f)
            }
        }
    }

    private val paper = PageViewportTransform(300f, 900f, 600f, 800f, fit = PageFit.WIDTH)

    @Test
    fun widthFitStartsAtTheTopAndScrollsOnlyVertically() {
        assertEquals(2f, paper.totalScale, 0f)
        assertEquals(0f, paper.translateXPx, 0f)
        assertEquals(0f, paper.translateYPx, 0f)
        val down = paper.panBy(50f, -5000f)
        assertEquals(0f, down.translateXPx, 0f)
        // The end of the paper can rise a quarter of the viewport above the bottom.
        assertEquals(800f - 1800f - 200f, down.translateYPx, 0f)
        assertEquals(0f, down.panBy(0f, 9999f).translateYPx, 0f)
        assertTrue(paper.canPan)
    }

    @Test
    fun widthFitDoesNotZoom() {
        assertEquals(1f, paper.zoomAroundViewFocalPoint(10f, 10f, 3f).zoomScale, 0f)
    }

    @Test
    fun growingThePaperMovesNothing() {
        val scrolled = paper.panBy(0f, -300f)
        val point = PdfPoint(20f, 400f)
        assertEquals(scrolled.pdfToViewPoint(point), scrolled.withPageHeight(1100f).pdfToViewPoint(point))
    }

    @Test
    fun resizingKeepsTheTopLineInPlaceAndTheBottomReachable() {
        // Before, the top edge of the window showed y = 200 pt.
        val resized = paper.panBy(0f, -400f).resizedTo(300f, 400f)
        assertEquals(200f, resized.viewToPdfPoint(0f, 0f).yPt, 0.01f)
        assertEquals(900f, resized.panBy(0f, -9999f).viewToPdfPoint(0f, 300f).yPt, 0.01f)
    }

    @Test
    fun shortPaperGetsNoHeadroom() {
        val short = PageViewportTransform(300f, 300f, 600f, 800f, fit = PageFit.WIDTH)
        assertEquals(0f, short.panBy(0f, -500f).translateYPx, 0f)
    }

    @Test
    fun zoomedPageCanLiftItsBottomAwayFromTheScreenEdge() {
        val page = PageViewportTransform(600f, 800f, 600f, 800f).zoomAroundViewFocalPoint(300f, 400f, 2f)
        val bottom = page.panBy(0f, -99999f).pdfToViewPoint(PdfPoint(0f, 800f)).second
        assertEquals(800f * (1f - PageViewportTransform.WRITING_HEADROOM_FACTOR), bottom, 0.01f)
        // The top keeps its small overscroll only.
        val top = page.panBy(0f, 99999f).pdfToViewPoint(PdfPoint(0f, 0f)).second
        assertEquals(800f * 0.08f, top, 0.01f)
    }

    @Test
    fun unzoomedPageDoesNotMove() {
        val page = PageViewportTransform(600f, 800f, 600f, 800f)
        assertEquals(page.translateYPx, page.panBy(0f, -500f).translateYPx, 0f)
    }

    @Test
    fun pageFitStillPansOnlyWhenZoomed() {
        val page = PageViewportTransform(300f, 900f, 600f, 800f)
        assertFalse(page.canPan)
        assertTrue(page.zoomAroundViewFocalPoint(300f, 400f, 2f).canPan)
    }
}
