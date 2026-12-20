package com.spotnote.core.pdf

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.spotnote.core.domain.model.DrawingTool
import com.spotnote.core.domain.model.PdfPoint
import com.spotnote.core.domain.model.PdfRect
import com.spotnote.core.domain.model.StickyColor
import com.spotnote.core.domain.model.StickyNote
import com.spotnote.core.domain.model.StrokeSample
import com.spotnote.core.domain.model.StrokeStyle
import com.spotnote.core.domain.model.VectorStrokeRecord
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageDestination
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
            assertTrue("Original page 0 text must remain selectable", exportedText.contains("Spotnote Vector Preservation Test"))
        }
    }

    @Test
    fun premiumStrokesKeepTheirChangingLineWidth() = runTest {
        val quarterTurn = (Math.PI / 2).toFloat()
        val samples = listOf(
            StrokeSample(60f, 100f, 0f, 0f, quarterTurn, 0L),
            StrokeSample(120f, 100f, 0f, 0f, quarterTurn, 8L),
            StrokeSample(180f, 100f, 1f, 0f, quarterTurn, 16L),
            StrokeSample(240f, 100f, 1f, 0f, quarterTurn, 24L),
        )
        val stroke = VectorStrokeRecord(
            strokeId = "premium",
            documentId = "doc-test",
            pageIndex = 0,
            style = StrokeStyle(DrawingTool.PREMIUM_PEN, 0xFF000000.toInt(), sizePt = 10f),
            boundingBoxPt = VectorStrokeRecord.computeBoundingBox(samples, 10f),
            samples = samples,
            createdAtEpochMs = 1L,
            zIndex = 1L,
        )
        val out = ByteArrayOutputStream()
        PdfBoxVectorFlattener(context).flatten(ByteArrayInputStream(buildTwoPageTestPdf()), out, listOf(stroke))

        val content = PDDocument.load(out.toByteArray()).use { doc ->
            doc.getPage(0).contents.use { it.readBytes().toString(Charsets.ISO_8859_1) }
        }
        val widths = Regex("""([0-9.]+) w\b""").findAll(content).map { it.groupValues[1].toFloat() }.toList().takeLast(3)
        // Long axis 1.7 x 10 pt, at 20%, 60% and 100% of the pressure range.
        listOf(3.4f, 10.2f, 17f).zip(widths).forEach { (expected, actual) -> assertEquals(expected, actual, 0.05f) }
        assertEquals(3, widths.size)
    }

    @Test
    fun stickyNotesBecomeLinkedPages() = runTest {
        val source = PDDocument.load(buildTwoPageTestPdf()).use { doc ->
            doc.getPage(0).annotations = listOf(PDAnnotationLink().apply { rectangle = PDRectangle(5f, 5f, 10f, 10f) })
            ByteArrayOutputStream().also(doc::save).toByteArray()
        }
        val part = PdfRect(50f, 60f, 300f, 200f)
        val moved = StickyNote("a", "d", 0, part, "Şıklar", StickyColor.PINK, markerAt = PdfPoint(400f, 500f), createdAtEpochMs = 1L)
        val sheets = listOf(
            StickySheet(moved, listOf(ink("i1", "a"))),
            StickySheet(moved.copy(stickyId = "blank", title = "Blank"), emptyList()),
            StickySheet(moved.copy(stickyId = "b", pageIndex = 1, title = "Turned"), listOf(ink("i2", "b", bottom = 900f))),
            StickySheet(moved.copy(stickyId = "lost", pageIndex = 99), listOf(ink("i3", "lost"))),
        )
        val out = ByteArrayOutputStream()
        PdfBoxVectorFlattener(context).flatten(ByteArrayInputStream(source), out, emptyList(), stickies = sheets)

        PDDocument.load(out.toByteArray()).use { doc ->
            assertEquals("One page per written note", 4, doc.numberOfPages)
            fun text(page: Int) = PDFTextStripper().apply { startPage = page + 1; endPage = page + 1 }.getText(doc)
            fun links(page: Int) = doc.getPage(page).annotations.filterIsInstance<PDAnnotationLink>()
            fun target(link: PDAnnotationLink) = (link.destination as PDPageDestination).retrievePageNumber()
            fun displayWidth(page: PDPage) = if (page.rotation % 180 == 0) page.cropBox.width else page.cropBox.height

            assertEquals("The source's own link stays", 2, links(0).size)
            for ((page, sheet) in listOf(0 to 2, 1 to 3)) {
                val link = links(page).last()
                assertEquals(sheet, target(link))
                val box = doc.getPage(page).cropBox
                val marker = PdfBoxVectorFlattener.toPdfUserSpace(
                    400f, 500f, box.lowerLeftX, box.lowerLeftY, box.upperRightX, box.upperRightY, doc.getPage(page).rotation,
                )
                assertEquals(marker.xPt, (link.rectangle.lowerLeftX + link.rectangle.upperRightX) / 2, 0.1f)
                assertEquals(marker.yPt, (link.rectangle.lowerLeftY + link.rectangle.upperRightY) / 2, 0.1f)
                assertEquals(20f, link.rectangle.width, 0.1f)

                assertEquals("As wide as its page", displayWidth(doc.getPage(page)), doc.getPage(sheet).cropBox.width, 0.5f)
                assertEquals(page, target(links(sheet).single()))
                assertTrue(text(sheet), text(sheet).contains("Back to p. ${page + 1}"))
                val content = doc.getPage(sheet).contents.use { it.readBytes().toString(Charsets.ISO_8859_1) }
                assertTrue("Ink in its own colour", Regex("""0\.2\d* 0\.4\d* 0\.6\d* RG""").containsMatchIn(content))
            }
            assertTrue(text(2), text(2).contains("Şıklar"))
            // Paper shorter than its ink is drawn long enough: 300 pt wide, scaled to the page.
            val long = doc.getPage(3).cropBox
            assertTrue("$long", long.height / long.width * 300f >= 900f)
        }
    }

    private fun ink(id: String, stickyId: String, bottom: Float = 60f): VectorStrokeRecord {
        val samples = listOf(StrokeSample(40f, bottom - 20f), StrokeSample(120f, bottom, elapsedMillis = 9L))
        return VectorStrokeRecord(
            id, stickyId, 0, StrokeStyle(DrawingTool.PEN, 0xFF336699.toInt(), 2f),
            VectorStrokeRecord.computeBoundingBox(samples, 2f), samples, 1L, 1L,
        )
    }

    @Test
    fun excerptExtractorReadsOnlyTextInsideTargetPdfRect() = runTest {
        val sourceBytes = buildTwoPageTestPdf()
        val extractor = PdfExcerptExtractor(context)
        val result = extractor.extractExcerpt(
            blockId = "blk-1",
            documentId = "doc-test",
            sourcePdfStream = ByteArrayInputStream(sourceBytes),
            pageIndex = 0,
            regionPt = PdfRect(leftPt = 40f, topPt = 60f, rightPt = 400f, bottomPt = 115f),
            rendererEngine = null,
        )
        assertNotNull(result.quotedText)
        assertTrue("Expected target region text, got: ${result.quotedText}", result.quotedText!!.contains("Spotnote Vector Preservation Test"))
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
                cs.showText("Spotnote Vector Preservation Test")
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
