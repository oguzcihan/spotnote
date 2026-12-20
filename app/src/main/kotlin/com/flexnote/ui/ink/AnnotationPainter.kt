package com.flexnote.ui.ink

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.flexnote.core.domain.geometry.VariableWidthInk
import com.flexnote.core.domain.model.DrawingTool
import com.flexnote.core.domain.model.PageTone
import com.flexnote.core.domain.model.TextBoxRecord
import com.flexnote.core.domain.model.VectorStrokeRecord
import kotlin.math.roundToInt

/**
 * Paints annotations with plain Android graphics on a canvas already scaled to PDF points.
 * Works on bitmaps and in JVM tests, where the native ink renderer does not.
 */
class AnnotationPainter {

    private val path = Path()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val multiply = PorterDuffXfermode(PorterDuff.Mode.MULTIPLY)

    /** Draws a whole page in the same order as the reader: text, ink, then covering tape. */
    fun drawPage(canvas: Canvas, strokes: List<VectorStrokeRecord>, textBoxes: List<TextBoxRecord>) {
        textBoxes.forEach { drawTextBox(canvas, it, layoutTextBox(it)) }
        strokes
            .sortedWith(compareBy({ it.style.tool == DrawingTool.MASK }, { it.zIndex }, { it.createdAtEpochMs }))
            .forEach { drawStroke(canvas, it) }
    }

    fun drawStroke(
        canvas: Canvas,
        record: VectorStrokeRecord,
        opacity: Float = record.style.opacity,
        tone: PageTone = PageTone.NONE,
    ) {
        val samples = record.samples
        if (samples.isEmpty()) return
        val color = tone.ink(record.style.colorArgb)
        val alpha = (opacity * Color.alpha(color)).toInt().coerceIn(20, 255)
        paint.color = Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color))
        paint.xfermode = if (record.style.tool == DrawingTool.HIGHLIGHTER) multiply else null
        val isDrawn = VariableWidthInk.draw(record) { x0, y0, x1, y1, width ->
            paint.strokeWidth = width
            canvas.drawLine(x0, y0, x1, y1, paint)
        }
        if (isDrawn) return
        path.reset()
        path.moveTo(samples[0].xPt, samples[0].yPt)
        if (samples.size == 1) {
            path.lineTo(samples[0].xPt + 0.1f, samples[0].yPt)
        } else {
            for (i in 1 until samples.size) path.lineTo(samples[i].xPt, samples[i].yPt)
        }
        paint.strokeWidth = record.style.sizePt
        canvas.drawPath(path, paint)
    }

    fun drawTextBox(canvas: Canvas, record: TextBoxRecord, layout: StaticLayout, dxPt: Float = 0f, dyPt: Float = 0f) {
        canvas.save()
        canvas.translate(record.leftPt + dxPt, record.topPt + dyPt)
        canvas.scale(1f / TEXT_LAYOUT_SCALE, 1f / TEXT_LAYOUT_SCALE)
        layout.draw(canvas)
        canvas.restore()
    }

    companion object {
        /** Text is laid out larger than page units because glyph metrics are poor at ~12px. */
        const val TEXT_LAYOUT_SCALE = 4f

        fun layoutTextBox(record: TextBoxRecord, tone: PageTone = PageTone.NONE): StaticLayout {
            val paint = TextPaint(TextPaint.ANTI_ALIAS_FLAG).apply {
                textSize = record.fontSizePt * TEXT_LAYOUT_SCALE
                color = tone.ink(record.colorArgb)
                isSubpixelText = true
            }
            val width = (record.widthPt * TEXT_LAYOUT_SCALE).roundToInt().coerceAtLeast(1)
            return StaticLayout.Builder.obtain(record.text, 0, record.text.length, paint, width)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setIncludePad(false)
                .build()
        }
    }
}
