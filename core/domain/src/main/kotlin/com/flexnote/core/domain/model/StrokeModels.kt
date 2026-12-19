package com.flexnote.core.domain.model

import kotlin.math.max
import kotlin.math.min

/**
 * Single captured input sample expressed in canonical 72-DPI PDF points.
 */
data class StrokeSample(
    val xPt: Float,
    val yPt: Float,
    val pressure: Float = 0.5f,
    val tiltRadians: Float = 0f,
    val orientationRadians: Float = 0f,
    val elapsedMillis: Long = 0L,
)

/**
 * Brush styling metadata for a persisted vector stroke.
 */
data class StrokeStyle(
    val tool: DrawingTool,
    val colorArgb: Int,
    val sizePt: Float,
    val opacity: Float = if (tool == DrawingTool.HIGHLIGHTER) 0.35f else 1.0f,
) {
    init {
        require(sizePt > 0f) { "Stroke sizePt must be positive" }
        require(opacity in 0f..1f) { "Stroke opacity must be in 0..1" }
    }
}

/**
 * Pure-Kotlin representation of an immutable vector ink stroke bound to `(documentId, pageIndex)`.
 * Decoupled from `androidx.ink` JNI types so `:core:domain` unit tests execute natively on any JVM.
 */
data class VectorStrokeRecord(
    val strokeId: String,
    val documentId: String,
    val pageIndex: Int,
    val style: StrokeStyle,
    val boundingBoxPt: PdfRect,
    val samples: List<StrokeSample>,
    val createdAtEpochMs: Long,
    val zIndex: Long,
) {
    init {
        require(samples.isNotEmpty()) { "VectorStrokeRecord requires at least one sample" }
    }

    companion object {
        /**
         * Computes a tight axis-aligned bounding box inflated by half the stroke width
         * so broad-phase intersection checks always capture the rendered ink edge.
         */
        fun computeBoundingBox(samples: List<StrokeSample>, sizePt: Float): PdfRect {
            require(samples.isNotEmpty()) { "Cannot compute bounding box for empty samples" }
            var minX = Float.POSITIVE_INFINITY
            var minY = Float.POSITIVE_INFINITY
            var maxX = Float.NEGATIVE_INFINITY
            var maxY = Float.NEGATIVE_INFINITY
            for (s in samples) {
                minX = min(minX, s.xPt)
                minY = min(minY, s.yPt)
                maxX = max(maxX, s.xPt)
                maxY = max(maxY, s.yPt)
            }
            val halfWidth = max(0f, sizePt * 0.5f)
            return PdfRect(
                leftPt = minX - halfWidth,
                topPt = minY - halfWidth,
                rightPt = maxX + halfWidth,
                bottomPt = maxY + halfWidth,
            )
        }
    }
}
