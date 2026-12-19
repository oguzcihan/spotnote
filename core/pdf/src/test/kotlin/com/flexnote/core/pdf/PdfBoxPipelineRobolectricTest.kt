package com.flexnote.core.pdf

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.flexnote.core.domain.model.DrawingTool
import com.flexnote.core.domain.model.PdfRect
import com.flexnote.core.domain.model.StrokeSample
import com.flexnote.core.domain.model.StrokeStyle
import com.flexnote.core.domain.model.VectorStrokeRecord
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

@RunWith(RobolectricTestRunner::class)
class PdfBoxPipelineRobolectricTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        PdfBoxInitializer.ensureInitialized(context)
    }

    @Test
    fun initializerIsIdempotentUnderConcurrentCalls() = runTest {
        PdfBoxInitializer.resetFlagForTesting()
        val jobs = (0 until 8).map {
            async { PdfBoxInitializer.ensureInitialized(context) }
        }
        jobs.awaitAll()
        assertTrue(PdfBoxInitializer.isInitialized())
    }

    @Test
    fun flattenerAppendsVectorStrokesWithoutRasterizingSelectableText() = runTest {
        val sourceBytes = buildTwoPageTestPdf()
        val originalStreamSize = readPageContentLength(sourceBytes, pageIndex = 0)
        val originalRotatedStreamSize = readPageContentLength(sourceBytes, pageIndex = 1)

        val penSamples = listOf(
            StrokeSample(60f, 100f, 0.7f, 0f, 0f, 0L),
            StrokeSample(180f, 120f, 0.8f, 0f, 0f, 16L),
            StrokeSample(260f, 95f, 0.6f, 0f, 0f, 32L),
        )
        val highlighterSamples = listOf(
            StrokeSample(50f, 150f, 1.0f, 0f, 0f, 0L),
            StrokeSample(240f, 150f, 1.0f, 0f, 0f, 20L),
        )
        val strokes = listOf(
            VectorStrokeRecord(
                strokeId = "pen-0",
                documentId = "doc-test",
                pageIndex = 0,
                style = StrokeStyle(DrawingTool.PEN, 0xFF0D47A1.toInt(), sizePt = 2.5f),
                boundingBoxPt = VectorStrokeRecord.computeBoundingBox(penSamples, 2.5f),
                samples = penSamples,
                createdAtEpochMs = 1L,
                zIndex = 1L,
            ),
            VectorStrokeRecord(
                strokeId = "hl-1",
                documentId = "doc-test",
                pageIndex = 1,
                style = StrokeStyle(DrawingTool.HIGHLIGHTER, 0xFFFFEB3B.toInt(), sizePt = 16f, opacity = 0.35f),
                boundingBoxPt = VectorStrokeRecord.computeBoundingBox(highlighterSamples, 16f),
                samples = highlighterSamples,
                createdAtEpochMs = 2L,
                zIndex = 2L,
            ),
        )

        val out = ByteArrayOutputStream()
        val count = PdfBoxVectorFlattener(context).flatten(
            sourcePdfStream = ByteArrayInputStream(sourceBytes),
            outputPdfStream = out,
            strokes = strokes,
        )
        assertEquals(2, count)

        val sourceText = PDDocument.load(sourceBytes).use { PDFTextStripper().getText(it) }
        val exportedBytes = out.toByteArray()
        assertTrue(readPageContentLength(exportedBytes, 0) > originalStreamSize)
        assertTrue(readPageContentLength(exportedBytes, 1) > originalRotatedStreamSize)

        PDDocument.load(exportedBytes).use { doc ->
            val exportedText = PDFTextStripper().getText(doc)
            assertEquals("All selectable text (including rotated page 1) must be preserved identically", sourceText, exportedText)
            assertTrue("Original page 0 text must remain selectable", exportedText.contains("FlexNote Vector Preservation Test"))
        }
    }

    @Test
    fun excerptExtractorReadsOnlyTextInsideTargetPdfRect() = runTest {
        val sourceBytes = buildTwoPageTestPdf()
        val extractor = PdfExcerptExtractor(context)
        val result = extractor.extractExcerpt(
            blockId = "blk-1",
            sourcePdfStream = ByteArrayInputStream(sourceBytes),
            pageIndex = 0,
            regionPt = PdfRect(leftPt = 40f, topPt = 60f, rightPt = 400f, bottomPt = 115f),
            rendererEngine = null,
        )
        assertNotNull(result.quotedText)
        assertTrue("Expected target region text, got: ${result.quotedText}", result.quotedText!!.contains("FlexNote Vector Preservation Test"))
        assertFalse("Outside region text should be excluded, got: ${result.quotedText}", result.quotedText!!.contains("Unrelated Footer Marker"))
    }

    private fun buildTwoPageTestPdf(): ByteArray {
        val out = ByteArrayOutputStream()
        PDDocument().use { doc ->
            val p0 = PDPage(PDRectangle.A4)
            doc.addPage(p0)
            PDPageContentStream(doc, p0).use { cs ->
                cs.beginText()
                cs.setFont(PDType1Font.HELVETICA_BOLD, 16f)
                cs.newLineAtOffset(50f, p0.mediaBox.height - 90f)
                cs.showText("FlexNote Vector Preservation Test")
                cs.endText()

                cs.beginText()
                cs.setFont(PDType1Font.HELVETICA, 12f)
                cs.newLineAtOffset(50f, 120f)
                cs.showText("Unrelated Footer Marker")
                cs.endText()
            }

            val p1 = PDPage(PDRectangle.A4).apply { rotation = 90 }
            doc.addPage(p1)
            PDPageContentStream(doc, p1).use { cs ->
                cs.beginText()
                cs.setFont(PDType1Font.HELVETICA, 14f)
                cs.newLineAtOffset(60f, 200f)
                cs.showText("Rotated Page Selectable Text")
                cs.endText()
            }

            doc.save(out)
        }
        return out.toByteArray()
    }

    private fun readPageContentLength(pdfBytes: ByteArray, pageIndex: Int): Int {
        return PDDocument.load(pdfBytes).use { doc ->
            var total = 0
            val iter = doc.getPage(pageIndex).contentStreams
            while (iter.hasNext()) {
                total += iter.next().createInputStream().use { it.readBytes().size }
            }
            total
        }
    }
}
