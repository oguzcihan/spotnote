package com.flexnote.ui.reader

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.view.View
import androidx.ink.rendering.android.canvas.CanvasStrokeRenderer
import androidx.ink.strokes.Stroke
import com.flexnote.core.domain.model.DrawingTool
import com.flexnote.core.domain.model.VectorStrokeRecord
import com.flexnote.ui.ink.InkStrokeMapper

/**
 * Layer 2 of the 120Hz page stack: renders committed ("dry") vector strokes synchronized to the
 * exact same [pdfToViewMatrix] as the PDF bitmap and wet `InProgressStrokesView` layers.
 *
 * Uses `androidx.ink`'s [CanvasStrokeRenderer] when native `libink.so` is available (Android devices)
 * and gracefully falls back to hardware-accelerated [Path] rendering inside host JVM Robolectric tests.
 */
class DryStrokesCanvasView(context: Context) : View(context) {

    private val pdfToViewMatrix = Matrix()
    private val strokes = ArrayList<Pair<VectorStrokeRecord, Stroke?>>()
    private val fallbackPath = Path()
    private val fallbackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val multiplyXfermode = PorterDuffXfermode(PorterDuff.Mode.MULTIPLY)

    private val renderer: CanvasStrokeRenderer? = runCatching {
        CanvasStrokeRenderer.create()
    }.getOrNull()

    fun setStrokes(records: List<VectorStrokeRecord>) {
        // Reuse already-built native Stroke instances when strokeId matches to avoid JNI churn.
        val existingById = strokes.associate { (rec, ink) -> rec.strokeId to ink }
        strokes.clear()
        for (record in records.sortedWith(compareBy({ it.zIndex }, { it.createdAtEpochMs }))) {
            val ink = existingById[record.strokeId] ?: if (renderer != null) {
                runCatching { InkStrokeMapper.toInkStroke(record) }.getOrNull()
            } else {
                null
            }
            strokes.add(record to ink)
        }
        invalidate()
    }

    fun appendStrokeImmediate(record: VectorStrokeRecord, inkStroke: Stroke?) {
        strokes.add(record to inkStroke)
        invalidate()
    }

    fun removeStrokesByIds(ids: Set<String>) {
        if (ids.isEmpty()) return
        val removed = strokes.removeAll { it.first.strokeId in ids }
        if (removed) invalidate()
    }

    fun applyPdfToViewMatrix(values: FloatArray) {
        pdfToViewMatrix.setValues(values)
        invalidate()
    }

    fun copyPdfToViewMatrix(out: Matrix) {
        out.set(pdfToViewMatrix)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val inkRenderer = renderer
        for ((record, inkStroke) in strokes) {
            if (inkRenderer != null && inkStroke != null) {
                inkRenderer.draw(canvas, inkStroke, pdfToViewMatrix)
            } else {
                drawFallbackPath(canvas, record)
            }
        }
    }

    private fun drawFallbackPath(canvas: Canvas, record: VectorStrokeRecord) {
        val samples = record.samples
        if (samples.isEmpty()) return

        fallbackPath.reset()
        fallbackPath.moveTo(samples[0].xPt, samples[0].yPt)
        if (samples.size == 1) {
            fallbackPath.lineTo(samples[0].xPt + 0.1f, samples[0].yPt)
        } else {
            for (i in 1 until samples.size) {
                fallbackPath.lineTo(samples[i].xPt, samples[i].yPt)
            }
        }
        fallbackPath.transform(pdfToViewMatrix)

        val alphaFromColor = Color.alpha(record.style.colorArgb) / 255f
        val effectiveAlpha = (record.style.opacity * alphaFromColor * 255f).toInt().coerceIn(20, 255)
        fallbackPaint.color = Color.argb(
            effectiveAlpha,
            Color.red(record.style.colorArgb),
            Color.green(record.style.colorArgb),
            Color.blue(record.style.colorArgb),
        )
        fallbackPaint.xfermode = if (record.style.tool == DrawingTool.HIGHLIGHTER) multiplyXfermode else null

        val matrixValues = FloatArray(9)
        pdfToViewMatrix.getValues(matrixValues)
        val scale = matrixValues[Matrix.MSCALE_X].coerceAtLeast(0.01f)
        fallbackPaint.strokeWidth = (record.style.sizePt * scale).coerceAtLeast(1f)
        canvas.drawPath(fallbackPath, fallbackPaint)
    }
}
