package com.spotnote.ui.reader

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import com.spotnote.core.domain.model.PdfPoint
import com.spotnote.core.domain.model.PdfRect

/**
 * Topmost overlay rendering transient gesture feedback: excerpt marquee, eraser ring, nib preview, lasso loop
 * and selection frame, selected text lines and search hits.
 */
class ExcerptOverlayView(context: Context) : View(context) {

    private val pdfToViewMatrix = Matrix()
    private var selectionRectPt: PdfRect? = null
    private var eraserCursorPt: Pair<Float, Float>? = null
    private var eraserRadiusPt: Float = 14f
    private var nibPreview: NibPreview? = null
    private var lassoPath: List<PdfPoint> = emptyList()
    private var textSelection: List<PdfRect> = emptyList()
    private var searchHits: List<PdfRect> = emptyList()
    private var activeSearchHit: List<PdfRect> = emptyList()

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
    private val nibFillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val nibBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(150, 100, 116, 139)
        style = Paint.Style.STROKE
        strokeWidth = 1.5f
    }
    private val textSelectionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(72, 26, 86, 160) }
    private val searchHitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(96, 250, 204, 21) }
    private val activeSearchHitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(130, 249, 115, 22) }
    private val lassoShape = Path()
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

    /** Shows where and how the hovering pen would write; null hides it. */
    fun setNibPreview(preview: NibPreview?) {
        if (nibPreview == preview) return
        nibPreview = preview
        invalidate()
    }

    fun setLassoPath(points: List<PdfPoint>) {
        lassoPath = points
        invalidate()
    }

    fun setTextSelection(lineRects: List<PdfRect>) {
        if (textSelection == lineRects) return
        textSelection = lineRects
        invalidate()
    }

    fun setSearchHighlights(all: List<PdfRect>, active: List<PdfRect>) {
        if (searchHits == all && activeSearchHit == active) return
        searchHits = all
        activeSearchHit = active
        invalidate()
    }

    private fun drawRects(canvas: Canvas, rects: List<PdfRect>, paint: Paint) {
        for (rect in rects) {
            tempRect.set(rect.leftPt, rect.topPt, rect.rightPt, rect.bottomPt)
            pdfToViewMatrix.mapRect(tempRect)
            canvas.drawRoundRect(tempRect, 4f, 4f, paint)
        }
    }

    private fun drawNibPreview(canvas: Canvas, preview: NibPreview) {
        val center = floatArrayOf(preview.xPt, preview.yPt)
        pdfToViewMatrix.mapPoints(center)
        pdfToViewMatrix.getValues(tempValues)
        val scale = tempValues[Matrix.MSCALE_X]
        // Thin nibs stay visible at low zoom.
        val halfLong = (preview.longAxisPt * scale / 2f).coerceAtLeast(MIN_NIB_PX)
        val halfShort = (preview.shortAxisPt * scale / 2f).coerceAtLeast(MIN_NIB_PX / 2f)
        tempRect.set(center[0] - halfLong, center[1] - halfShort, center[0] + halfLong, center[1] + halfShort)
        nibFillPaint.color = preview.colorArgb
        nibFillPaint.alpha = NIB_PREVIEW_ALPHA
        canvas.save()
        canvas.rotate(Math.toDegrees(preview.angleRadians.toDouble()).toFloat(), center[0], center[1])
        canvas.drawRoundRect(tempRect, halfShort, halfShort, nibFillPaint)
        canvas.drawRoundRect(tempRect, halfShort, halfShort, nibBorderPaint)
        canvas.restore()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        drawRects(canvas, searchHits, searchHitPaint)
        drawRects(canvas, activeSearchHit, activeSearchHitPaint)
        drawRects(canvas, textSelection, textSelectionPaint)
        if (lassoPath.size > 1) {
            lassoShape.reset()
            lassoShape.moveTo(lassoPath[0].xPt, lassoPath[0].yPt)
            for (i in 1 until lassoPath.size) lassoShape.lineTo(lassoPath[i].xPt, lassoPath[i].yPt)
            lassoShape.transform(pdfToViewMatrix)
            canvas.drawPath(lassoShape, borderPaint)
        }
        val rect = selectionRectPt
        if (rect != null && !rect.isEmpty) {
            val n = rect.normalized()
            tempRect.set(n.leftPt, n.topPt, n.rightPt, n.bottomPt)
            pdfToViewMatrix.mapRect(tempRect)
            canvas.drawRoundRect(tempRect, 6f, 6f, fillPaint)
            canvas.drawRoundRect(tempRect, 6f, 6f, borderPaint)
        }

        nibPreview?.let { drawNibPreview(canvas, it) }

        val cursor = eraserCursorPt
        if (cursor != null) {
            val pts = floatArrayOf(cursor.first, cursor.second)
            pdfToViewMatrix.mapPoints(pts)
            pdfToViewMatrix.getValues(tempValues)
            val radiusPx = (eraserRadiusPt * tempValues[Matrix.MSCALE_X]).coerceAtLeast(6f)
            canvas.drawCircle(pts[0], pts[1], radiusPx, eraserPaint)
        }
    }

    private companion object {
        const val MIN_NIB_PX = 4f
        const val NIB_PREVIEW_ALPHA = 140
    }
}

/** Footprint of the pen tip on the page, in PDF points; [angleRadians] turns clockwise. */
data class NibPreview(
    val xPt: Float,
    val yPt: Float,
    val longAxisPt: Float,
    val shortAxisPt: Float,
    val angleRadians: Float,
    val colorArgb: Int,
)
