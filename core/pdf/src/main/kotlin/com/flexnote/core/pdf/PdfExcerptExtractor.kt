package com.flexnote.core.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.RectF
import com.flexnote.core.domain.model.PdfRect
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripperByArea
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream

data class ExtractedExcerpt(
    val quotedText: String?,
    val snapshotFile: File?,
)

/**
 * Extracts both bounded selectable PDF text (`PDFTextStripperByArea`) and a crisp 2x visual
 * PNG snippet for Split-View Study Notebook excerpt cards.
 */
class PdfExcerptExtractor(private val context: Context) {

    suspend fun extractExcerpt(
        blockId: String,
        documentId: String,
        sourcePdfStream: InputStream,
        pageIndex: Int,
        regionPt: PdfRect,
        rendererEngine: PdfRendererEngine? = null,
        drawAnnotations: ((Canvas) -> Unit)? = null,
    ): ExtractedExcerpt = withContext(Dispatchers.IO) {
        PdfBoxInitializer.ensureInitialized(context)

        val normalized = regionPt.normalized()
        val quotedText = runCatching {
            PDDocument.load(sourcePdfStream).use { doc ->
                if (pageIndex !in 0 until doc.numberOfPages) return@use null
                val page = doc.getPage(pageIndex)
                val cropBox = page.cropBox
                // Regions use display coordinates, so a quarter turn swaps the page dimensions.
                val isQuarterTurn = page.rotation % 180 != 0
                val clamped = normalized.clampToPage(
                    if (isQuarterTurn) cropBox.height else cropBox.width,
                    if (isQuarterTurn) cropBox.width else cropBox.height,
                )
                val stripper = PDFTextStripperByArea().apply {
                    sortByPosition = true
                    addRegion(
                        REGION_KEY,
                        RectF(clamped.leftPt, clamped.topPt, clamped.rightPt, clamped.bottomPt),
                    )
                    extractRegions(page)
                }
                stripper.getTextForRegion(REGION_KEY)
                    ?.replace(Regex("[ \t]+"), " ")
                    ?.trim()
                    ?.takeIf { it.isNotBlank() }
            }
        }.getOrNull()

        val snapshotFile = rendererEngine?.let { engine ->
            runCatching {
                val bitmap = engine.renderRegionBitmap(
                    documentId, pageIndex, normalized, scaleFactor = 2.0f, drawAnnotations = drawAnnotations,
                )
                val dir = File(context.filesDir, "excerpts").apply { mkdirs() }
                val outFile = File(dir, "$blockId.png")
                outFile.outputStream().use { out ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 92, out)
                }
                bitmap.recycle()
                outFile
            }.getOrNull()
        }

        ExtractedExcerpt(
            quotedText = quotedText,
            snapshotFile = snapshotFile,
        )
    }

    companion object {
        private const val REGION_KEY = "flexnote_excerpt"
    }
}
