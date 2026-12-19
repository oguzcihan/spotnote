package com.flexnote.ui.ink

import android.graphics.Color
import androidx.ink.brush.Brush
import androidx.ink.brush.InputToolType
import androidx.ink.brush.SelfOverlap
import androidx.ink.brush.StockBrushes
import androidx.ink.strokes.MutableStrokeInputBatch
import androidx.ink.strokes.Stroke
import androidx.ink.strokes.StrokeInput
import com.flexnote.core.domain.model.DrawingTool
import com.flexnote.core.domain.model.StrokeSample
import com.flexnote.core.domain.model.StrokeStyle
import com.flexnote.core.domain.model.VectorStrokeRecord
import java.util.UUID

/**
 * Android rendering boundary adapter converting pure-Kotlin `:core:domain` stroke records
 * to and from JNI-backed `androidx.ink` 1.0.0 objects.
 */
object InkStrokeMapper {

    fun toBrush(style: StrokeStyle): Brush {
        val family = when (style.tool) {
            DrawingTool.HIGHLIGHTER -> StockBrushes.highlighter(SelfOverlap.DISCARD)
            DrawingTool.PEN -> StockBrushes.pressurePen()
            DrawingTool.ERASER, DrawingTool.EXCERPT_SELECT -> StockBrushes.marker()
        }
        val effectiveAlpha = (style.opacity * 255f).toInt().coerceIn(20, 255)
        val argb = Color.argb(
            effectiveAlpha,
            Color.red(style.colorArgb),
            Color.green(style.colorArgb),
            Color.blue(style.colorArgb),
        )
        return Brush.createWithColorIntArgb(
            family = family,
            colorIntArgb = argb,
            size = style.sizePt.coerceAtLeast(0.5f),
            epsilon = 0.08f,
        )
    }

    /**
     * Converts a finished `androidx.ink.strokes.Stroke` (already recorded in canonical PDF points
     * via `motionEventToWorldTransform`) into a persistable [VectorStrokeRecord].
     */
    fun toDomainRecord(
        inkStroke: Stroke,
        documentId: String,
        pageIndex: Int,
        style: StrokeStyle,
        zIndex: Long,
        strokeId: String = UUID.randomUUID().toString(),
        createdAtEpochMs: Long = System.currentTimeMillis(),
    ): VectorStrokeRecord {
        val inputs = inkStroke.inputs
        val samples = ArrayList<StrokeSample>(inputs.size)
        val reusable = StrokeInput()
        for (i in 0 until inputs.size) {
            inputs.populate(i, reusable)
            samples.add(
                StrokeSample(
                    xPt = reusable.x,
                    yPt = reusable.y,
                    pressure = if (reusable.hasPressure) reusable.pressure.coerceIn(0f, 1f) else 0.5f,
                    tiltRadians = if (reusable.hasTilt) reusable.tiltRadians else 0f,
                    orientationRadians = if (reusable.hasOrientation) reusable.orientationRadians else 0f,
                    elapsedMillis = reusable.elapsedTimeMillis.coerceAtLeast(0L),
                ),
            )
        }
        require(samples.isNotEmpty()) { "Finished ink stroke contained zero samples" }
        return VectorStrokeRecord(
            strokeId = strokeId,
            documentId = documentId,
            pageIndex = pageIndex,
            style = style,
            boundingBoxPt = VectorStrokeRecord.computeBoundingBox(samples, style.sizePt),
            samples = samples,
            createdAtEpochMs = createdAtEpochMs,
            zIndex = zIndex,
        )
    }

    /**
     * Reconstructs an `androidx.ink.strokes.Stroke` from a persisted [VectorStrokeRecord].
     * Enforces strictly non-decreasing `elapsedTimeMillis` required by `MutableStrokeInputBatch`.
     */
    fun toInkStroke(record: VectorStrokeRecord): Stroke {
        val batch = MutableStrokeInputBatch()
        var lastElapsed = 0L
        for (sample in record.samples) {
            val safeElapsed = if (sample.elapsedMillis >= lastElapsed) sample.elapsedMillis else lastElapsed
            lastElapsed = safeElapsed
            batch.add(
                type = InputToolType.STYLUS,
                x = sample.xPt,
                y = sample.yPt,
                elapsedTimeMillis = safeElapsed,
                pressure = sample.pressure.coerceIn(0f, 1f),
                tiltRadians = sample.tiltRadians,
                orientationRadians = sample.orientationRadians,
            )
        }
        return Stroke(
            brush = toBrush(record.style),
            inputs = batch,
        )
    }
}
