package com.spotnote.core.pdf

import com.spotnote.core.domain.model.PdfPoint
import com.spotnote.core.domain.model.StickyNote
import com.spotnote.core.domain.model.VectorStrokeRecord
import com.spotnote.core.domain.sticky.MarkerSpot
import com.spotnote.core.domain.sticky.StickyMarkers
import com.spotnote.core.domain.sticky.StickyPaper
import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSInteger
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDFont
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageDestination
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageFitDestination
import com.tom_roush.pdfbox.util.Matrix
import kotlin.math.abs
import kotlin.math.min

/** A sticky note with its ink, as it goes into an exported PDF. */
data class StickySheet(val note: StickyNote, val strokes: List<VectorStrokeRecord>)

/**
 * Adds sticky notes to an exported PDF. The note annotation of the PDF standard holds typed text only,
 * so every note becomes a page of its own at the end, and an icon on the page it belongs to links there.
 */
internal class StickySheetWriter(
    private val document: PDDocument,
    private val font: PDFont,
    private val drawStrokes: (PDPageContentStream, List<VectorStrokeRecord>, (Float, Float) -> PdfPoint) -> Unit,
) {
    fun append(sheets: List<StickySheet>) {
        for ((pageIndex, ofPage) in sheets.groupBy { it.note.pageIndex }) {
            val page = document.getPage(pageIndex)
            val targets = ofPage.map { it.note to appendSheet(it, page) }
            addIcons(page, targets)
        }
    }

    // --- The note itself ---

    private fun appendSheet(sheet: StickySheet, source: PDPage): PDPage {
        val note = sheet.note
        val paperHeight = StickyPaper.grownHeight(note.paperHeightPt, sheet.strokes.maxOf { it.boundingBoxPt.bottomPt })
        val height = paperHeight + HEADER_PT
        // As wide as the page it belongs to, so that it looks the same size in a continuous view.
        val scale = min(source.displayWidth / StickyPaper.WIDTH_PT, MAX_PAGE_PT / height)
        val page = PDPage(PDRectangle(StickyPaper.WIDTH_PT * scale, height * scale))
        document.addPage(page)

        val back = "Back to p. ${note.pageIndex + 1}"
        val backWidth = widthOf(back, BACK_SIZE_PT)
        val backLeft = StickyPaper.WIDTH_PT - PADDING_PT - backWidth
        PDPageContentStream(document, page).use { cs ->
            cs.transform(Matrix.getScaleInstance(scale, scale))
            cs.fill(note.color.paperArgb, 0f, 0f, StickyPaper.WIDTH_PT, paperHeight)
            cs.fill(note.color.lineArgb, 0f, paperHeight, StickyPaper.WIDTH_PT, HEADER_PT)
            cs.stroke(note.color.lineArgb, 0.7f)
            var line = LINE_SPACING_PT
            while (line < paperHeight) {
                cs.moveTo(0f, paperHeight - line)
                cs.lineTo(StickyPaper.WIDTH_PT, paperHeight - line)
                line += LINE_SPACING_PT
            }
            cs.stroke()
            val title = fitted(note.title, TITLE_SIZE_PT, backLeft - PADDING_PT * 2)
            cs.text(title, TITLE_SIZE_PT, PADDING_PT, paperHeight + 10f, INK_ARGB)
            cs.text(back, BACK_SIZE_PT, backLeft, paperHeight + 10f, LINK_ARGB)

            // Like on screen, ink ends at the edge of the paper.
            cs.addRect(0f, 0f, StickyPaper.WIDTH_PT, paperHeight)
            cs.clip()
            drawStrokes(cs, sheet.strokes.sortedWith(compareBy({ it.zIndex }, { it.createdAtEpochMs }))) { x, y ->
                PdfPoint(x, paperHeight - y)
            }
        }
        val backArea = PDRectangle(
            (backLeft - PADDING_PT) * scale, paperHeight * scale, (backWidth + PADDING_PT * 2) * scale, HEADER_PT * scale,
        )
        page.addLink(backArea, source, back)
        return page
    }

    /** One line of [text] that fits [widthPt]; characters the font does not have become '?'. */
    private fun fitted(text: String, sizePt: Float, widthPt: Float): String {
        val line = PdfBoxVectorFlattener.wrapText(text, font, sizePt, Float.MAX_VALUE).first()
        if (widthOf(line, sizePt) <= widthPt) return line
        return (line.length downTo 0).map { line.take(it).trimEnd() + "…" }.first { it == "…" || widthOf(it, sizePt) <= widthPt }
    }

    private fun widthOf(text: String, sizePt: Float) = font.getStringWidth(text) / 1000f * sizePt

    // --- The icon on the page ---

    private fun addIcons(page: PDPage, targets: List<Pair<StickyNote, PDPage>>) {
        val size = StickyMarkers.SIZE_PT
        val wanted = targets.map { (note, _) ->
            val centre = StickyMarkers.insidePage(note.markerPoint, page.displayWidth, page.displayHeight)
            MarkerSpot(note.stickyId, centre.xPt - size / 2, centre.yPt - size / 2)
        }
        val spots = StickyMarkers.stack(wanted, size)
        val box = page.cropBox
        fun at(x: Float, y: Float) = PdfBoxVectorFlattener.toPdfUserSpace(
            x, y, box.lowerLeftX, box.lowerLeftY, box.upperRightX, box.upperRightY, page.displayRotation,
        )
        PDPageContentStream(document, page, PDPageContentStream.AppendMode.APPEND, true, true).use { cs ->
            for ((i, spot) in spots.withIndex()) {
                fun path(vararg points: Pair<Float, Float>) = points.forEachIndexed { n, (dx, dy) ->
                    val p = at(spot.x + dx, spot.y + dy)
                    if (n == 0) cs.moveTo(p.xPt, p.yPt) else cs.lineTo(p.xPt, p.yPt)
                }
                cs.fill(targets[i].first.color.markerArgb)
                cs.stroke(INK_ARGB, 1f)
                // A sheet with its corner turned up, and writing on it.
                path(1f to 1f, size - 1f to 1f, size - 1f to 13f, 13f to size - 1f, 1f to size - 1f)
                cs.closeAndFillAndStroke()
                path(size - 1f to 13f, 13f to 13f, 13f to size - 1f)
                path(5f to 6f, 15f to 6f)
                path(5f to 10f, 15f to 10f)
                cs.stroke()
            }
        }
        for ((i, spot) in spots.withIndex()) {
            val a = at(spot.x, spot.y)
            val b = at(spot.x + size, spot.y + size)
            val area = PDRectangle(min(a.xPt, b.xPt), min(a.yPt, b.yPt), abs(a.xPt - b.xPt), abs(a.yPt - b.yPt))
            page.addLink(area, targets[i].second, targets[i].first.title)
        }
    }

    private fun PDPage.addLink(area: PDRectangle, target: PDPage, label: String) {
        val link = PDAnnotationLink().apply {
            rectangle = area
            destination = PDPageFitDestination().apply<PDPageDestination> { setPage(target) }
            contents = label
            // Viewers draw a black frame around links that do not say otherwise.
            border = COSArray().apply { repeat(3) { add(COSInteger.ZERO) } }
        }
        annotations = annotations + link
    }

    // --- Drawing ---

    private val PDPage.displayRotation get() = ((rotation % 360) + 360) % 360
    private val PDPage.displayWidth get() = if (displayRotation % 180 == 0) cropBox.width else cropBox.height
    private val PDPage.displayHeight get() = if (displayRotation % 180 == 0) cropBox.height else cropBox.width

    private fun PDPageContentStream.fill(argb: Int) = setNonStrokingColor(argb.channel(16), argb.channel(8), argb.channel(0))

    private fun PDPageContentStream.fill(argb: Int, x: Float, y: Float, width: Float, height: Float) {
        fill(argb)
        addRect(x, y, width, height)
        fill()
    }

    private fun PDPageContentStream.stroke(argb: Int, widthPt: Float) {
        setStrokingColor(argb.channel(16), argb.channel(8), argb.channel(0))
        setLineWidth(widthPt)
    }

    private fun PDPageContentStream.text(text: String, sizePt: Float, x: Float, y: Float, argb: Int) {
        fill(argb)
        beginText()
        setFont(font, sizePt)
        newLineAtOffset(x, y)
        showText(text)
        endText()
    }

    private fun Int.channel(shift: Int) = (this shr shift and 0xFF) / 255f

    private companion object {
        const val HEADER_PT = 28f
        const val PADDING_PT = 10f
        const val LINE_SPACING_PT = 24f
        const val TITLE_SIZE_PT = 11f
        const val BACK_SIZE_PT = 9f
        const val INK_ARGB = 0xFF1F2933.toInt()
        const val LINK_ARGB = 0xFF1A56A0.toInt()

        /** Largest page side that PDF viewers have to support. */
        const val MAX_PAGE_PT = 14_400f
    }
}
