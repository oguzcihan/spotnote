package com.flexnote.core.domain.geometry

import com.flexnote.core.domain.model.PdfPoint
import com.flexnote.core.domain.model.PdfRect
import kotlin.math.max
import kotlin.math.min

/** How a page rests in its viewport. */
enum class PageFit {
    /** The whole page is visible and centred; panning needs zoom. */
    PAGE,

    /** The page fills the width from the top and scrolls vertically. It does not zoom. */
    WIDTH,
}

/**
 * Immutable viewport transform mapping bijectively between screen view pixels and
 * canonical, unscaled, rotation-normalized 72-DPI PDF points (top-left origin).
 *
 * Produces exact analytical row-major 3x3 affine matrices (`pdfToView` and `viewToPdf`)
 * so the PDF bitmap layer, dry strokes canvas, excerpt overlay, and `InProgressStrokesView`
 * `motionEventToWorldTransform` can be synchronized on the exact same UI frame.
 */
data class PageViewportTransform(
    val pageWidthPt: Float,
    val pageHeightPt: Float,
    val viewportWidthPx: Float,
    val viewportHeightPx: Float,
    val zoomScale: Float = 1.0f,
    val panOffsetXPx: Float = 0f,
    val panOffsetYPx: Float = 0f,
    val rotationDeg: Int = 0,
    val fit: PageFit = PageFit.PAGE,
) {
    val fitScale: Float = if (pageWidthPt > 0f && pageHeightPt > 0f && viewportWidthPx > 0f && viewportHeightPx > 0f) {
        val widthScale = viewportWidthPx / pageWidthPt
        if (fit == PageFit.WIDTH) widthScale else min(widthScale, viewportHeightPx / pageHeightPt)
    } else {
        1.0f
    }

    val totalScale: Float = fitScale * zoomScale

    private val baseLeftPx: Float = (viewportWidthPx - pageWidthPt * fitScale) * 0.5f
    private val baseTopPx: Float =
        if (fit == PageFit.WIDTH) 0f else (viewportHeightPx - pageHeightPt * fitScale) * 0.5f

    /** Screen X coordinate of PDF point (0, 0). */
    val translateXPx: Float = baseLeftPx * zoomScale + (viewportWidthPx * 0.5f) * (1f - zoomScale) + panOffsetXPx

    /** Screen Y coordinate of PDF point (0, 0). */
    val translateYPx: Float = baseTopPx * zoomScale + (viewportHeightPx * 0.5f) * (1f - zoomScale) + panOffsetYPx

    /** True when the page is meaningfully zoomed beyond fit-to-viewport scale. */
    val isZoomed: Boolean get() = zoomScale > ZOOM_EPSILON_THRESHOLD

    /** A single finger moves the page instead of turning it. */
    val canPan: Boolean
        get() = if (fit == PageFit.WIDTH) pageHeightPt * totalScale > viewportHeightPx else isZoomed

    fun pdfToViewPoint(point: PdfPoint): Pair<Float, Float> =
        (point.xPt * totalScale + translateXPx) to (point.yPt * totalScale + translateYPx)

    fun viewToPdfPoint(xPx: Float, yPx: Float): PdfPoint {
        val inv = if (totalScale > 0f) 1f / totalScale else 1f
        return PdfPoint(
            xPt = (xPx - translateXPx) * inv,
            yPt = (yPx - translateYPx) * inv,
        )
    }

    fun pdfToViewRect(rect: PdfRect): FloatArray {
        val n = rect.normalized()
        val (l, t) = pdfToViewPoint(PdfPoint(n.leftPt, n.topPt))
        val (r, b) = pdfToViewPoint(PdfPoint(n.rightPt, n.bottomPt))
        return floatArrayOf(l, t, r, b)
    }

    fun viewToPdfRect(leftPx: Float, topPx: Float, rightPx: Float, bottomPx: Float): PdfRect {
        val a = viewToPdfPoint(leftPx, topPx)
        val b = viewToPdfPoint(rightPx, bottomPx)
        return PdfRect.fromPoints(a, b).clampToPage(pageWidthPt, pageHeightPt)
    }

    /**
     * 9-element row-major affine matrix values compatible with `android.graphics.Matrix.setValues`
     * mapping canonical PDF points -> view pixels.
     */
    fun toPdfToViewMatrixValues(): FloatArray = floatArrayOf(
        totalScale, 0f, translateXPx,
        0f, totalScale, translateYPx,
        0f, 0f, 1f,
    )

    /**
     * Exact analytical inverse mapping view pixels (`MotionEvent` coordinates) -> canonical PDF points.
     * Passed directly to `InProgressStrokesView.startStroke(..., motionEventToWorldTransform = ...)`.
     */
    fun toViewToPdfMatrixValues(): FloatArray {
        val inv = if (totalScale > 0f) 1f / totalScale else 1f
        return floatArrayOf(
            inv, 0f, -translateXPx * inv,
            0f, inv, -translateYPx * inv,
            0f, 0f, 1f,
        )
    }

    /**
     * Returns a new transform scaled around [focalXPx], [focalYPx] with optional pan delta,
     * keeping the underlying PDF coordinate pinned beneath the user's fingers while clamping
     * zoom and pan inside navigable bounds.
     */
    fun zoomAroundViewFocalPoint(
        focalXPx: Float,
        focalYPx: Float,
        scaleFactor: Float,
        panDeltaXPx: Float = 0f,
        panDeltaYPx: Float = 0f,
    ): PageViewportTransform {
        if (fit == PageFit.WIDTH) return panBy(panDeltaXPx, panDeltaYPx)
        val pdfAtFocal = viewToPdfPoint(focalXPx, focalYPx)
        val clampedZoom = (zoomScale * scaleFactor).coerceIn(MIN_ZOOM, MAX_ZOOM)
        val nextScale = fitScale * clampedZoom
        val desiredTx = focalXPx + panDeltaXPx - pdfAtFocal.xPt * nextScale
        val desiredTy = focalYPx + panDeltaYPx - pdfAtFocal.yPt * nextScale

        val unpannedTx = baseLeftPx * clampedZoom + (viewportWidthPx * 0.5f) * (1f - clampedZoom)
        val unpannedTy = baseTopPx * clampedZoom + (viewportHeightPx * 0.5f) * (1f - clampedZoom)

        return copy(
            zoomScale = clampedZoom,
            panOffsetXPx = desiredTx - unpannedTx,
            panOffsetYPx = desiredTy - unpannedTy,
        ).clampedPan()
    }

    fun panBy(dxPx: Float, dyPx: Float): PageViewportTransform =
        copy(
            panOffsetXPx = panOffsetXPx + dxPx,
            panOffsetYPx = panOffsetYPx + dyPx,
        ).clampedPan()

    /** The same view of a page that became longer or shorter. */
    fun withPageHeight(heightPt: Float): PageViewportTransform = copy(pageHeightPt = heightPt).clampedPan()

    /** The same view in a viewport of another size. With [PageFit.WIDTH] the top line stays at the top. */
    fun resizedTo(widthPx: Float, heightPx: Float): PageViewportTransform {
        val resized = copy(viewportWidthPx = widthPx, viewportHeightPx = heightPx)
        val panY = if (fit == PageFit.WIDTH) panOffsetYPx * resized.fitScale / fitScale else panOffsetYPx
        return resized.copy(panOffsetYPx = panY).clampedPan()
    }

    /** Returns the default fit-to-viewport transform (zoom 1.0x, zero pan). */
    fun reset(): PageViewportTransform = copy(zoomScale = 1.0f, panOffsetXPx = 0f, panOffsetYPx = 0f)

    /**
     * Produces a transform centered on [rect] at an appropriate magnification for backlink jumps.
     */
    fun focusOnPdfRect(rect: PdfRect, targetZoom: Float = 1.85f): PageViewportTransform {
        val clampedZoom = targetZoom.coerceIn(MIN_ZOOM, MAX_ZOOM)
        val nextScale = fitScale * clampedZoom
        val center = rect.normalized().center
        val desiredTx = viewportWidthPx * 0.5f - center.xPt * nextScale
        val desiredTy = viewportHeightPx * 0.5f - center.yPt * nextScale
        val unpannedTx = baseLeftPx * clampedZoom + (viewportWidthPx * 0.5f) * (1f - clampedZoom)
        val unpannedTy = baseTopPx * clampedZoom + (viewportHeightPx * 0.5f) * (1f - clampedZoom)
        return copy(
            zoomScale = clampedZoom,
            panOffsetXPx = desiredTx - unpannedTx,
            panOffsetYPx = desiredTy - unpannedTy,
        ).clampedPan()
    }

    private fun clampedPan(): PageViewportTransform {
        if (viewportWidthPx <= 0f || viewportHeightPx <= 0f) return this
        val headroom = viewportHeightPx * WRITING_HEADROOM_FACTOR
        if (fit == PageFit.WIDTH) {
            val end = viewportHeightPx - pageHeightPt * totalScale
            val lowest = if (end < 0f) end - headroom else 0f
            return copy(panOffsetXPx = 0f, panOffsetYPx = panOffsetYPx.coerceIn(lowest, 0f))
        }
        val contentWidth = pageWidthPt * totalScale
        val contentHeight = pageHeightPt * totalScale
        val maxPanX = max(0f, (contentWidth - viewportWidthPx) * 0.5f + viewportWidthPx * PAN_OVERSCROLL_FACTOR)
        val overflowY = max(0f, (contentHeight - viewportHeightPx) * 0.5f)
        val maxPanY = overflowY + viewportHeightPx * PAN_OVERSCROLL_FACTOR
        val clampedX = if (zoomScale <= ZOOM_EPSILON_THRESHOLD) 0f else panOffsetXPx.coerceIn(-maxPanX, maxPanX)
        val clampedY = if (zoomScale <= ZOOM_EPSILON_THRESHOLD) 0f else panOffsetYPx.coerceIn(-(overflowY + headroom), maxPanY)
        return if (clampedX == panOffsetXPx && clampedY == panOffsetYPx) this else copy(
            panOffsetXPx = clampedX,
            panOffsetYPx = clampedY,
        )
    }

    companion object {
        const val MIN_ZOOM = 1.0f
        const val MAX_ZOOM = 5.0f
        const val ZOOM_EPSILON_THRESHOLD = 1.01f
        private const val PAN_OVERSCROLL_FACTOR = 0.08f

        /**
         * How far the end of a scrolling or zoomed page can be lifted above the bottom of the viewport, as a
         * share of its height: the last lines can be written away from the screen edge, where the hand would
         * otherwise rest on the gesture strip of the system. An unzoomed fitted page does not move.
         */
        const val WRITING_HEADROOM_FACTOR = 0.25f
    }
}
