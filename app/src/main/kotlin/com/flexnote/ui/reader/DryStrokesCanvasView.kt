package com.flexnote.ui.reader

import android.content.Context
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.RectF
import android.view.View
import androidx.core.graphics.withMatrix
import androidx.ink.rendering.android.canvas.CanvasStrokeRenderer
import androidx.ink.strokes.Stroke
import com.flexnote.core.domain.model.DrawingTool
import com.flexnote.core.domain.model.PageTone
import com.flexnote.core.domain.model.VectorStrokeRecord
import com.flexnote.ui.ink.AnnotationPainter
import com.flexnote.ui.ink.InkStrokeMapper

/**
 * Layer 2 of the 120Hz page stack: renders committed ("dry") vector strokes synchronized to the
 * exact same [pdfToViewMatrix] as the PDF bitmap and wet `InProgressStrokesView` layers.
 *
 * Uses `androidx.ink`'s [CanvasStrokeRenderer] when native `libink.so` is available (Android devices)
 * and gracefully falls back to [AnnotationPainter] rendering inside host JVM Robolectric tests.
 */
class DryStrokesCanvasView(context: Context) : View(context) {

    private val pdfToViewMatrix = Matrix()
    private val strokes = ArrayList<Pair<VectorStrokeRecord, Stroke?>>()
    private var draggedIds: Set<String> = emptySet()
    private val dragMatrix = Matrix()
    private var pageWidthPt = 0f
    private var pageHeightPt = 0f
    private val pageClip = RectF()
    private var revealedMaskIds: Set<String> = emptySet()
    private val fallbackPainter = AnnotationPainter()
    private var tone = PageTone.NONE

    private val renderer: CanvasStrokeRenderer? = runCatching {
        CanvasStrokeRenderer.create()
    }.getOrNull()

    fun setStrokes(records: List<VectorStrokeRecord>) {
        // Reuse native Stroke instances to avoid JNI churn. The record itself must match, because
        // moving or recoloring a stroke keeps its ID.
        val existingById = strokes.associateBy { (rec, _) -> rec.strokeId }
        strokes.clear()
        for (record in records.sortedWith(compareBy({ it.zIndex }, { it.createdAtEpochMs }))) {
            val existing = existingById[record.strokeId]?.takeIf { it.first === record }?.second
            val ink = existing ?: if (renderer != null) {
                runCatching { InkStrokeMapper.toInkStroke(record, tone) }.getOrNull()
            } else {
                null
            }
            strokes.add(record to ink)
        }
        invalidate()
    }

    /** Native strokes carry their display colour, so a new tone rebuilds them all. */
    fun setTone(newTone: PageTone) {
        if (tone == newTone) return
        tone = newTone
        if (renderer != null) {
            for (i in strokes.indices) {
                val record = strokes[i].first
                strokes[i] = record to runCatching { InkStrokeMapper.toInkStroke(record, newTone) }.getOrNull()
            }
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

    /** Previews a lasso move without rebuilding native strokes on every frame. */
    fun setDrag(ids: Set<String>, dxPt: Float, dyPt: Float) {
        draggedIds = ids
        dragMatrix.set(pdfToViewMatrix)
        dragMatrix.preTranslate(dxPt, dyPt)
        invalidate()
    }

    /** Ink is clipped to the page, matching what an exported PDF shows. */
    fun setPageSize(widthPt: Float, heightPt: Float) {
        if (pageWidthPt == widthPt && pageHeightPt == heightPt) return
        pageWidthPt = widthPt
        pageHeightPt = heightPt
        invalidate()
    }

    fun setRevealedMasks(ids: Set<String>) {
        if (revealedMaskIds == ids) return
        revealedMaskIds = ids
        invalidate()
    }

    /** Visible for tests: IDs currently drawn, in draw order. */
    internal fun strokeIds(): List<String> = strokes.map { it.first.strokeId }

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
        pageClip.set(0f, 0f, pageWidthPt, pageHeightPt)
        pdfToViewMatrix.mapRect(pageClip)
        canvas.clipRect(pageClip)
        // Tape always covers the ink below it, whichever was drawn first.
        for (maskPass in listOf(false, true)) {
            for ((record, inkStroke) in strokes) {
                if ((record.style.tool == DrawingTool.MASK) != maskPass) continue
                val matrix = if (record.strokeId in draggedIds) dragMatrix else pdfToViewMatrix
                // The ink renderer only uses the matrix for anti-aliasing: it expects a canvas that
                // already carries the same transform.
                canvas.withMatrix(matrix) {
                    if (record.strokeId in revealedMaskIds) {
                        fallbackPainter.drawStroke(this, record, REVEALED_MASK_OPACITY, tone)
                    } else if (inkRenderer != null && inkStroke != null) {
                        inkRenderer.draw(this, inkStroke, matrix)
                    } else {
                        fallbackPainter.drawStroke(this, record, tone = tone)
                    }
                }
            }
        }
    }

    private companion object {
        /** A faint outline keeps revealed tape discoverable so it can be closed again. */
        const val REVEALED_MASK_OPACITY = 0.18f
    }
}
