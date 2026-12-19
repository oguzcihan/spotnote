package com.flexnote.core.domain.geometry

import com.flexnote.core.domain.model.PdfPoint
import com.flexnote.core.domain.model.PdfRect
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
}
