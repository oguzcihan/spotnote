package com.flexnote.core.pdf

import android.content.Context
import android.graphics.Color
import com.flexnote.core.domain.model.DrawingTool
import com.flexnote.core.domain.model.PdfPoint
import com.flexnote.core.domain.model.VectorStrokeRecord
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.graphics.blend.BlendMode
import com.tom_roush.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.io.OutputStream

/**
 * Lossless vector PDF flattener powered by PdfBox-Android.
 *
 * Appends vector Bezier stroke paths directly onto each annotated PDF page without rasterizing
 * underlying text or vector artwork. Highlighter strokes apply `BlendMode.MULTIPLY` and stroking
 * alpha so original dark text stays sharp and selectable in external PDF viewers.
 */
class PdfBoxVectorFlattener(private val context: Context) {

    suspend fun flatten(
        sourcePdfStream: InputStream,
        outputPdfStream: OutputStream,
        strokes: List<VectorStrokeRecord>,
    ): Int = withContext(Dispatchers.IO) {
        PdfBoxInitializer.ensureInitialized(context)

        val strokesByPage = strokes
            .groupBy { it.pageIndex }
            .mapValues { (_, list) -> list.sortedWith(compareBy({ it.zIndex }, { it.createdAtEpochMs })) }

        var flattenedStrokeCount = 0
        PDDocument.load(sourcePdfStream).use { document ->
            for ((pageIndex, pageStrokes) in strokesByPage) {
                if (pageIndex !in 0 until document.numberOfPages || pageStrokes.isEmpty()) continue
                val page = document.getPage(pageIndex)
                appendStrokesToPage(document, page, pageStrokes)
                flattenedStrokeCount += pageStrokes.size
            }
            document.save(outputPdfStream)
        }
        flattenedStrokeCount
    }

    private fun appendStrokesToPage(
        document: PDDocument,
        page: PDPage,
        strokes: List<VectorStrokeRecord>,
    ) {
        val cropBox = page.cropBox
        val rotation = ((page.rotation % 360) + 360) % 360

        PDPageContentStream(
            document,
            page,
            PDPageContentStream.AppendMode.APPEND,
            true,
            true, // Reset pre-existing CTM/graphics state so third-party PDFs never skew ink.
        ).use { cs ->
            for (stroke in strokes) {
                val samples = stroke.samples
                if (samples.isEmpty()) continue

                cs.saveGraphicsState()

                val alphaFromColor = Color.alpha(stroke.style.colorArgb) / 255f
                val effectiveAlpha = (stroke.style.opacity * alphaFromColor).coerceIn(0.05f, 1.0f)
                val gs = PDExtendedGraphicsState().apply {
                    strokingAlphaConstant = effectiveAlpha
                    nonStrokingAlphaConstant = effectiveAlpha
                    blendMode = if (stroke.style.tool == DrawingTool.HIGHLIGHTER) {
                        BlendMode.MULTIPLY
                    } else {
                        BlendMode.NORMAL
                    }
                }
                cs.setGraphicsStateParameters(gs)

                val red = Color.red(stroke.style.colorArgb) / 255f
                val green = Color.green(stroke.style.colorArgb) / 255f
                val blue = Color.blue(stroke.style.colorArgb) / 255f
                cs.setStrokingColor(red, green, blue)
                cs.setLineCapStyle(1) // Round cap
                cs.setLineJoinStyle(1) // Round join

                val avgPressure = if (stroke.style.tool == DrawingTool.PEN) {
                    samples.map { it.pressure.coerceIn(0.2f, 1.0f) }.average().toFloat()
                } else {
                    1.0f
                }
                val lineWidth = if (stroke.style.tool == DrawingTool.PEN) {
                    stroke.style.sizePt * (0.65f + 0.55f * avgPressure)
                } else {
                    stroke.style.sizePt
                }
                cs.setLineWidth(lineWidth.coerceAtLeast(0.5f))

                if (samples.size == 1) {
                    val p = toPdfUserSpace(samples[0].xPt, samples[0].yPt, cropBox.lowerLeftX, cropBox.lowerLeftY, cropBox.upperRightX, cropBox.upperRightY, rotation)
                    cs.moveTo(p.xPt, p.yPt)
                    cs.lineTo(p.xPt + 0.1f, p.yPt)
                    cs.stroke()
                } else {
                    val points = samples.map { s ->
                        toPdfUserSpace(s.xPt, s.yPt, cropBox.lowerLeftX, cropBox.lowerLeftY, cropBox.upperRightX, cropBox.upperRightY, rotation)
                    }
                    cs.moveTo(points[0].xPt, points[0].yPt)
                    if (points.size == 2) {
                        cs.lineTo(points[1].xPt, points[1].yPt)
                    } else {
                        for (i in 1 until points.lastIndex) {
                            val curr = points[i]
                            val next = points[i + 1]
                            val midX = (curr.xPt + next.xPt) * 0.5f
                            val midY = (curr.yPt + next.yPt) * 0.5f
                            // Elevate quadratic Bezier (control = curr, end = mid) to exact cubic Bezier.
                            val prev = if (i == 1) points[0] else PdfPoint(
                                (points[i - 1].xPt + curr.xPt) * 0.5f,
                                (points[i - 1].yPt + curr.yPt) * 0.5f,
                            )
                            val c1x = prev.xPt + (2f / 3f) * (curr.xPt - prev.xPt)
                            val c1y = prev.yPt + (2f / 3f) * (curr.yPt - prev.yPt)
                            val c2x = midX + (2f / 3f) * (curr.xPt - midX)
                            val c2y = midY + (2f / 3f) * (curr.yPt - midY)
                            cs.curveTo(c1x, c1y, c2x, c2y, midX, midY)
                        }
                        val last = points.last()
                        cs.lineTo(last.xPt, last.yPt)
                    }
                    cs.stroke()
                }

                cs.restoreGraphicsState()
            }
        }
    }

    internal companion object {
        /**
         * Converts canonical top-left post-rotation 72-DPI display coordinates `(xPt, yPt)`
         * into raw PDF bottom-left `/CropBox` user-space coordinates.
         */
        fun toPdfUserSpace(
            xPt: Float,
            yPt: Float,
            llx: Float,
            lly: Float,
            urx: Float,
            ury: Float,
            rotationDeg: Int,
        ): PdfPoint = when (rotationDeg) {
            90 -> PdfPoint(llx + yPt, lly + xPt)
            180 -> PdfPoint(urx - xPt, lly + yPt)
            270 -> PdfPoint(urx - yPt, ury - xPt)
            else -> PdfPoint(llx + xPt, ury - yPt)
        }
    }
}
