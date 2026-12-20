package com.spotnote.core.pdf

import android.content.Context
import com.spotnote.core.domain.model.PageTemplate
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/**
 * Creates app-owned notebooks as ordinary PDFs, so ink, search, thumbnails and export work on
 * them exactly as on imported documents.
 */
class NotebookPdfGenerator(private val context: Context) {

    suspend fun create(file: File, template: PageTemplate, pageCount: Int) = withContext(Dispatchers.IO) {
        PdfBoxInitializer.ensureInitialized(context)
        PDDocument().use { doc ->
            repeat(pageCount) { addPage(doc, template) }
            doc.documentInformation.setCustomMetadataValue(TEMPLATE_KEY, template.name)
            saveAtomically(doc, file)
        }
    }

    /** Appends one page in the notebook's own template and returns the new page count. */
    suspend fun appendPage(file: File): Int = withContext(Dispatchers.IO) {
        PdfBoxInitializer.ensureInitialized(context)
        PDDocument.load(file).use { doc ->
            val template = doc.documentInformation.getCustomMetadataValue(TEMPLATE_KEY)
                ?.let { name -> PageTemplate.entries.firstOrNull { it.name == name } }
                ?: PageTemplate.BLANK
            addPage(doc, template)
            saveAtomically(doc, file)
            doc.numberOfPages
        }
    }

    /** Writes next to the target and renames, so a crash never leaves a truncated notebook. */
    private fun saveAtomically(doc: PDDocument, file: File) {
        file.parentFile?.mkdirs()
        val temp = File(file.parentFile, "${file.name}.tmp")
        doc.save(temp)
        if (!temp.renameTo(file)) {
            temp.delete()
            throw IOException("Could not write ${file.name}")
        }
    }

    private fun addPage(doc: PDDocument, template: PageTemplate) {
        val page = PDPage(PDRectangle.A4)
        doc.addPage(page)
        val w = page.mediaBox.width
        val h = page.mediaBox.height
        PDPageContentStream(doc, page).use { cs ->
            cs.setStrokingColor(0.80f, 0.85f, 0.91f)
            cs.setNonStrokingColor(0.66f, 0.72f, 0.80f)
            cs.setLineWidth(0.6f)
            fun line(x1: Float, y1: Float, x2: Float, y2: Float) {
                cs.moveTo(x1, y1)
                cs.lineTo(x2, y2)
            }
            when (template) {
                PageTemplate.BLANK -> Unit
                PageTemplate.LINED -> ruled(h - 80f, 40f).forEach { y -> line(36f, y, w - 36f, y) }
                PageTemplate.GRID -> {
                    steps(GRID_PT, w).forEach { x -> line(x, 0f, x, h) }
                    steps(GRID_PT, h).forEach { y -> line(0f, y, w, y) }
                }
                PageTemplate.DOTTED -> for (x in steps(GRID_PT, w)) {
                    for (y in steps(GRID_PT, h)) cs.addRect(x - 0.6f, y - 0.6f, 1.2f, 1.2f)
                }
                PageTemplate.CORNELL -> {
                    val cue = 170f
                    val summary = 150f
                    ruled(h - 110f, summary + 12f).forEach { y -> line(cue + 10f, y, w - 30f, y) }
                    line(30f, h - 80f, w - 30f, h - 80f)
                    line(cue, h - 80f, cue, summary)
                    line(30f, summary, w - 30f, summary)
                }
            }
            if (template == PageTemplate.DOTTED) cs.fill() else if (template != PageTemplate.BLANK) cs.stroke()
        }
    }

    private fun ruled(top: Float, bottom: Float) = generateSequence(top) { it - LINE_PT }.takeWhile { it >= bottom }

    private fun steps(step: Float, limit: Float) = generateSequence(step) { it + step }.takeWhile { it < limit }

    private companion object {
        const val TEMPLATE_KEY = "SpotnoteTemplate"
        const val LINE_PT = 24f
        const val GRID_PT = 20f
    }
}
