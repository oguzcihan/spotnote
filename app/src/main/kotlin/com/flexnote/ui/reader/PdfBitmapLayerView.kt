package com.flexnote.ui.reader

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import com.flexnote.core.domain.model.PageTone
import com.flexnote.core.domain.model.PdfRect

/** Ruled note paper, drawn instead of a PDF page. */
data class PaperStyle(val fillArgb: Int, val lineArgb: Int, val lineSpacingPt: Float = 24f)

/**
 * Layer 1 of the 120Hz page stack: renders the cached PDF bitmap (in canonical PDF points)
 * transformed through the frame-locked [pdfToViewMatrix]. Also renders the temporary pulsing
 * highlight frame when navigating back from a Study Notebook excerpt backlink.
 */
class PdfBitmapLayerView(context: Context) : View(context) {

    private var pageBitmap: Bitmap? = null
    private var detailBitmap: Bitmap? = null
    private var detailRectPt: PdfRect? = null
    private var pageWidthPt: Float = 595f
    private var pageHeightPt: Float = 842f

    private val pdfToViewMatrix = Matrix()
    private val bitmapDrawMatrix = Matrix()
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)

    private val paperShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }
    private val paperBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = PAPER_BORDER
        style = Paint.Style.STROKE
        strokeWidth = 2f
    }

    private var highlightRectPt: PdfRect? = null
    private var highlightAlpha: Float = 0f
    private val highlightFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(26, 86, 160)
        style = Paint.Style.FILL
    }
    private val highlightStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(26, 86, 160)
        style = Paint.Style.STROKE
        strokeWidth = 4f
    }

    private var paper: PaperStyle? = null
    private val paperFillPaint = Paint().apply { style = Paint.Style.FILL }
    private val paperLinePaint = Paint().apply { strokeWidth = 2f }
    private val linePoints = FloatArray(4)

    private val tempRect = RectF()
    private var tone = PageTone.NONE

    private companion object {
        val PAPER_BORDER = Color.rgb(203, 213, 225)
    }

    /** Filters the page bitmap and detail tile and tones the paper to match; nothing is re-rendered. */
    fun setTone(tone: PageTone) {
        if (this.tone == tone) return
        this.tone = tone
        val matrix = tone.bitmapMatrix
        bitmapPaint.colorFilter = matrix?.let { ColorMatrixColorFilter(ColorMatrix(it)) }
        paperShadowPaint.color = tone.paper(Color.WHITE)
        paperBorderPaint.color = tone.paper(PAPER_BORDER)
        invalidate()
    }

    /** Shows note paper in its own colours; null shows the PDF page again. */
    fun setPaper(style: PaperStyle?) {
        if (paper == style) return
        paper = style
        if (style != null) {
            paperFillPaint.color = style.fillArgb
            paperLinePaint.color = style.lineArgb
        }
        invalidate()
    }

    fun setPageBitmap(bitmap: Bitmap?, widthPt: Float, heightPt: Float) {
        pageBitmap = bitmap
        pageWidthPt = widthPt.coerceAtLeast(1f)
        pageHeightPt = heightPt.coerceAtLeast(1f)
        invalidate()
    }

    /** Sharp patch drawn over the base bitmap for the region visible after zooming. */
    fun setDetailTile(bitmap: Bitmap?, rectPt: PdfRect?) {
        if (detailBitmap === bitmap && detailRectPt == rectPt) return
        detailBitmap = bitmap
        detailRectPt = rectPt
        invalidate()
    }

    fun applyPdfToViewMatrix(values: FloatArray) {
        pdfToViewMatrix.setValues(values)
        invalidate()
    }

    fun copyPdfToViewMatrix(out: Matrix) {
        out.set(pdfToViewMatrix)
    }

    fun setBacklinkHighlight(rectPt: PdfRect?, alpha: Float) {
        highlightRectPt = rectPt
        highlightAlpha = alpha.coerceIn(0f, 1f)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        paper?.let {
            drawPaper(canvas, it)
            return
        }

        tempRect.set(0f, 0f, pageWidthPt, pageHeightPt)
        pdfToViewMatrix.mapRect(tempRect)
        canvas.drawRect(tempRect, paperShadowPaint)

        val bmp = pageBitmap
        if (bmp != null && !bmp.isRecycled) {
            bitmapDrawMatrix.setScale(
                pageWidthPt / bmp.width.toFloat(),
                pageHeightPt / bmp.height.toFloat(),
            )
            bitmapDrawMatrix.postConcat(pdfToViewMatrix)
            canvas.drawBitmap(bmp, bitmapDrawMatrix, bitmapPaint)
        }
        canvas.drawRect(tempRect, paperBorderPaint)

        val tile = detailBitmap
        val tileRect = detailRectPt
        if (tile != null && tileRect != null && !tile.isRecycled) {
            bitmapDrawMatrix.setScale(tileRect.widthPt / tile.width, tileRect.heightPt / tile.height)
            bitmapDrawMatrix.postTranslate(tileRect.leftPt, tileRect.topPt)
            bitmapDrawMatrix.postConcat(pdfToViewMatrix)
            canvas.drawBitmap(tile, bitmapDrawMatrix, bitmapPaint)
        }

        val hl = highlightRectPt
        if (hl != null && highlightAlpha > 0.01f) {
            val n = hl.normalized()
            tempRect.set(n.leftPt, n.topPt, n.rightPt, n.bottomPt)
            pdfToViewMatrix.mapRect(tempRect)
            highlightFillPaint.alpha = (highlightAlpha * 68f).toInt()
            highlightStrokePaint.alpha = (highlightAlpha * 235f).toInt()
            canvas.drawRoundRect(tempRect, 8f, 8f, highlightFillPaint)
            canvas.drawRoundRect(tempRect, 8f, 8f, highlightStrokePaint)
        }
    }

    private fun drawPaper(canvas: Canvas, style: PaperStyle) {
        tempRect.set(0f, 0f, pageWidthPt, pageHeightPt)
        pdfToViewMatrix.mapRect(tempRect)
        canvas.drawRect(tempRect, paperFillPaint)
        var y = style.lineSpacingPt
        while (y < pageHeightPt) {
            linePoints[0] = 0f
            linePoints[1] = y
            linePoints[2] = pageWidthPt
            linePoints[3] = y
            pdfToViewMatrix.mapPoints(linePoints)
            if (linePoints[1] > height) break
            if (linePoints[1] >= 0f) canvas.drawLine(linePoints[0], linePoints[1], linePoints[2], linePoints[3], paperLinePaint)
            y += style.lineSpacingPt
        }
    }
}
