package com.spotnote.core.domain.model

import kotlin.math.max
import kotlin.math.min

/**
 * Coordinate in canonical, unscaled, rotation-normalized 72-DPI PDF page points.
 * Origin is the top-left corner of the displayed page.
 */
data class PdfPoint(
    val xPt: Float,
    val yPt: Float,
)

/**
 * Axis-aligned bounding rectangle in canonical 72-DPI PDF page points (top-left origin).
 */
data class PdfRect(
    val leftPt: Float,
    val topPt: Float,
    val rightPt: Float,
    val bottomPt: Float,
) {
    val widthPt: Float get() = max(0f, rightPt - leftPt)
    val heightPt: Float get() = max(0f, bottomPt - topPt)
    val center: PdfPoint get() = PdfPoint((leftPt + rightPt) * 0.5f, (topPt + bottomPt) * 0.5f)
    val isEmpty: Boolean get() = rightPt <= leftPt || bottomPt <= topPt

    /** Ensures left <= right and top <= bottom. */
    fun normalized(): PdfRect = PdfRect(
        leftPt = min(leftPt, rightPt),
        topPt = min(topPt, bottomPt),
        rightPt = max(leftPt, rightPt),
        bottomPt = max(topPt, bottomPt),
    )

    /** Expands all edges outward by [deltaPt] PDF points. */
    fun inflate(deltaPt: Float): PdfRect = PdfRect(
        leftPt = leftPt - deltaPt,
        topPt = topPt - deltaPt,
        rightPt = rightPt + deltaPt,
        bottomPt = bottomPt + deltaPt,
    )

    /**
     * Inclusive AABB overlap test matching broad-phase `RectF.intersects` semantics
     * (touching edges count as overlapping so thin strokes/erasers are never missed).
     */
    fun intersects(other: PdfRect): Boolean =
        leftPt <= other.rightPt &&
            rightPt >= other.leftPt &&
            topPt <= other.bottomPt &&
            bottomPt >= other.topPt

    fun contains(point: PdfPoint): Boolean =
        point.xPt in leftPt..rightPt && point.yPt in topPt..bottomPt

    fun clampToPage(pageWidthPt: Float, pageHeightPt: Float): PdfRect {
        val n = normalized()
        return PdfRect(
            leftPt = n.leftPt.coerceIn(0f, pageWidthPt),
            topPt = n.topPt.coerceIn(0f, pageHeightPt),
            rightPt = n.rightPt.coerceIn(0f, pageWidthPt),
            bottomPt = n.bottomPt.coerceIn(0f, pageHeightPt),
        )
    }

    companion object {
        fun fromPoints(a: PdfPoint, b: PdfPoint): PdfRect = PdfRect(
            leftPt = min(a.xPt, b.xPt),
            topPt = min(a.yPt, b.yPt),
            rightPt = max(a.xPt, b.xPt),
            bottomPt = max(a.yPt, b.yPt),
        )
    }
}

/**
 * Display dimensions and original PDF `/Rotate` value for a single page.
 */
data class PdfPageMetrics(
    val pageIndex: Int,
    val widthPt: Float,
    val heightPt: Float,
    val rotationDeg: Int = 0,
) {
    init {
        require(pageIndex >= 0) { "pageIndex must be non-negative" }
        require(widthPt > 0f && heightPt > 0f) { "Page dimensions must be positive" }
    }
}
