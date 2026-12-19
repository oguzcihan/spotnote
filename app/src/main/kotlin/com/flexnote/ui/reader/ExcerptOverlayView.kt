package com.flexnote.ui.reader

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import com.flexnote.core.domain.model.PdfRect

/**
 * Layer 4 overlay rendering the active stylus marquee rectangle during Excerpt Capture mode
 * and optional eraser cursor ring during erasing.
 */
class ExcerptOverlayView(context: Context) : View(context) {

    private val pdfToViewMatrix = Matrix()
    private var selectionRectPt: PdfRect? = null
    private var eraserCursorPt: Pair<Float, Float>? = null
    private var eraserRadiusPt: Float = 14f

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(42, 26, 86, 160)
        style = Paint.Style.FILL
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(26, 86, 160)
        style = Paint.Style.STROKE
        strokeWidth = 3f
        pathEffect = DashPathEffect(floatArrayOf(12f, 8f), 0f)
    }
    private val eraserPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(180, 100, 116, 139)
        style = Paint.Style.STROKE
        strokeWidth = 2.5f
    }
    private val tempRect = RectF()
    private val tempValues = FloatArray(9)

    fun applyPdfToViewMatrix(values: FloatArray) {
        pdfToViewMatrix.setValues(values)
        invalidate()
    }

    fun setSelectionRect(rectPt: PdfRect?) {
        selectionRectPt = rectPt
        invalidate()
    }

    fun setEraserCursor(pointPt: Pair<Float, Float>?, radiusPt: Float) {
        eraserCursorPt = pointPt
        eraserRadiusPt = radiusPt
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val rect = selectionRectPt
        if (rect != null && !rect.isEmpty) {
            val n = rect.normalized()
            tempRect.set(n.leftPt, n.topPt, n.rightPt, n.bottomPt)
            pdfToViewMatrix.mapRect(tempRect)
            canvas.drawRoundRect(tempRect, 6f, 6f, fillPaint)
            canvas.drawRoundRect(tempRect, 6f, 6f, borderPaint)
        }

        val cursor = eraserCursorPt
        if (cursor != null) {
            val pts = floatArrayOf(cursor.first, cursor.second)
            pdfToViewMatrix.mapPoints(pts)
            pdfToViewMatrix.getValues(tempValues)
            val radiusPx = (eraserRadiusPt * tempValues[Matrix.MSCALE_X]).coerceAtLeast(6f)
            canvas.drawCircle(pts[0], pts[1], radiusPx, eraserPaint)
        }
    }
}
