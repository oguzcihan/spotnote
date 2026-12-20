package com.flexnote.ui.reader

import android.content.Context
import android.graphics.Canvas
import android.graphics.Matrix
import android.text.StaticLayout
import android.view.View
import androidx.core.graphics.withMatrix
import com.flexnote.core.domain.model.PageTone
import com.flexnote.core.domain.model.PdfPoint
import com.flexnote.core.domain.model.PdfRect
import com.flexnote.core.domain.model.TextBoxRecord
import com.flexnote.ui.ink.AnnotationPainter
import com.flexnote.ui.ink.AnnotationPainter.Companion.TEXT_LAYOUT_SCALE
import kotlin.math.max

/** Draws typed text boxes through the same frame-locked matrix as the PDF and ink layers. */
class TextBoxLayerView(context: Context) : View(context) {

    private class Entry(val record: TextBoxRecord, val layout: StaticLayout)

    private val painter = AnnotationPainter()
    private val pdfToViewMatrix = Matrix()
    private var entries: List<Entry> = emptyList()
    private var tone = PageTone.NONE
    private var draggedId: String? = null
    private var dragDxPt = 0f
    private var dragDyPt = 0f

    fun setTextBoxes(records: List<TextBoxRecord>) {
        if (records == entries.map { it.record }) return
        val previous = entries.associateBy { it.record }
        entries = records.map { previous[it] ?: Entry(it, AnnotationPainter.layoutTextBox(it, tone)) }
        invalidate()
    }

    /** Text is laid out in its display colour, so a new tone lays every box out again. */
    fun setTone(newTone: PageTone) {
        if (tone == newTone) return
        tone = newTone
        entries = entries.map { Entry(it.record, AnnotationPainter.layoutTextBox(it.record, newTone)) }
        invalidate()
    }

    fun applyPdfToViewMatrix(values: FloatArray) {
        pdfToViewMatrix.setValues(values)
        invalidate()
    }

    fun setDrag(textBoxId: String?, dxPt: Float, dyPt: Float) {
        draggedId = textBoxId
        dragDxPt = dxPt
        dragDyPt = dyPt
        invalidate()
    }

    /** Topmost text box at [point], with a margin so short texts stay easy to hit. */
    fun hitTest(point: PdfPoint): TextBoxRecord? =
        entries.lastOrNull { boundsOf(it).inflate(HIT_SLOP_PT).contains(point) }?.record

    private fun boundsOf(entry: Entry): PdfRect {
        val r = entry.record
        val lineWidth = (0 until entry.layout.lineCount).maxOfOrNull { entry.layout.getLineWidth(it) } ?: 0f
        return PdfRect(
            r.leftPt,
            r.topPt,
            r.leftPt + max(MIN_HIT_WIDTH_PT, lineWidth / TEXT_LAYOUT_SCALE),
            r.topPt + entry.layout.height / TEXT_LAYOUT_SCALE,
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        for (entry in entries) {
            val isDragged = entry.record.textBoxId == draggedId
            canvas.withMatrix(pdfToViewMatrix) {
                painter.drawTextBox(
                    this,
                    entry.record,
                    entry.layout,
                    if (isDragged) dragDxPt else 0f,
                    if (isDragged) dragDyPt else 0f,
                )
            }
        }
    }

    private companion object {
        const val HIT_SLOP_PT = 6f
        const val MIN_HIT_WIDTH_PT = 24f
    }
}
