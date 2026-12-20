package com.flexnote.core.pdf

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.flexnote.core.domain.model.DrawingTool
import com.flexnote.core.domain.model.PageTemplate
import com.flexnote.core.domain.model.PdfRect
import com.flexnote.core.domain.model.StrokeSample
import com.flexnote.core.domain.model.StrokeStyle
import com.flexnote.core.domain.model.TextBoxRecord
import com.flexnote.core.domain.model.VectorStrokeRecord
import com.flexnote.core.domain.text.TextSelector
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageFitDestination
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDDocumentOutline
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.util.Matrix
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File

@RunWith(RobolectricTestRunner::class)
class PdfFeaturesRobolectricTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        PdfBoxInitializer.ensureInitialized(context)
    }

    @Test
    fun wordRectanglesMatchWhereTextIsPrinted() = runTest {
        val bytes = samplePdf()
        val words = PdfTextIndex(context).pageWords("d", 0) { ByteArrayInputStream(bytes) }

        assertEquals(listOf("Alpha", "beta", "gamma", "Second", "line"), words.map { it.text })
        val alpha = words[0].rectPt
        // The baseline is 100pt below the top edge and the text starts at x = 50pt.
        assertEquals(50f, alpha.leftPt, 1.5f)
        assertTrue("$alpha", alpha.topPt in 80f..92f && alpha.bottomPt in 100f..106f)
        assertEquals("beta gamma", TextSelector.select(words, words[1].rectPt.center, words[2].rectPt.center)!!.text)
        assertTrue(words[3].lineIndex > words[2].lineIndex)
    }

    @Test
    fun rotatedPagesReportDisplayCoordinates() = runTest {
        val bytes = samplePdf()
        val words = PdfTextIndex(context).pageWords("d", 1) { ByteArrayInputStream(bytes) }
        val rect = words.single().rectPt
        assertEquals("Landscape", words.single().text)
        assertEquals(700f, rect.leftPt, 2f)
        assertTrue("$rect", rect.topPt in 80f..92f && rect.bottomPt in 100f..106f)

        // x = 700pt lies beyond the unrotated page width, which used to clamp the region away.
        val excerpt = PdfExcerptExtractor(context).extractExcerpt(
            "b", "d", ByteArrayInputStream(bytes), 1, PdfRect(690f, 80f, 835f, 110f), null,
        )
        assertEquals("Landscape", excerpt.quotedText)
    }

    @Test
    fun searchAndOutlineCoverTheWholeDocument() = runTest {
        val bytes = samplePdf()
        val index = PdfTextIndex(context)
        val hits = index.search("d", "LANDSCAPE", { ByteArrayInputStream(bytes) }) {}
        assertEquals(listOf(1), hits.map { it.pageIndex })
        val outline = index.outline("d") { ByteArrayInputStream(bytes) }
        assertEquals(listOf("Chapter" to 0, "Detail" to 1), outline.map { it.title to it.pageIndex })
        assertEquals(listOf(0, 1), outline.map { it.depth })
    }

    @Test
    fun exportEmbedsTurkishTextBoxesAndSkipsMaskingTape() = runTest {
        val bytes = samplePdf()
        val samples = listOf(StrokeSample(10f, 10f), StrokeSample(90f, 10f, elapsedMillis = 9L))
        val tape = VectorStrokeRecord(
            "m", "d", 0, StrokeStyle(DrawingTool.MASK, 0xFF94A3B8.toInt(), 18f),
            VectorStrokeRecord.computeBoundingBox(samples, 18f), samples, 1L, 1L,
        )
        val out = ByteArrayOutputStream()
        val count = PdfBoxVectorFlattener(context).flatten(
            ByteArrayInputStream(bytes), out, listOf(tape),
            listOf(
                TextBoxRecord("t0", "d", 0, 50f, 300f, 200f, "Şığır çözümü ≈ 😀", 14f, 0xFF000000.toInt(), 1L),
                TextBoxRecord("t1", "d", 1, 300f, 300f, 200f, "Rotated note", 14f, 0xFF000000.toInt(), 1L),
            ),
        )
        assertEquals(0, count)
        val exported = out.toByteArray()
        PDDocument.load(exported).use { assertTrue(PDFTextStripper().getText(it).contains("Şığır çözümü")) }
        val rotated = PdfTextIndex(context).pageWords("x", 1) { ByteArrayInputStream(exported) }
        val note = rotated.first { it.text == "Rotated" }.rectPt
        assertEquals(300f, note.leftPt, 2f)
        assertTrue("$note", note.topPt in 295f..312f)
    }

    @Test
    fun notebooksGrowPageByPageInTheirTemplate() = runTest {
        val generator = NotebookPdfGenerator(context)
        for (template in PageTemplate.entries) {
            val file = File(context.filesDir, "notebooks/${template.name}.pdf")
            generator.create(file, template, pageCount = 2)
            assertEquals(3, generator.appendPage(file))
            PDDocument.load(file).use { doc ->
                fun content(i: Int) = doc.getPage(i).contents.use { it.readBytes().decodeToString() }
                assertEquals("Appended page must repeat the $template template", content(0), content(2))
            }
            assertTrue(File(file.path + ".tmp").exists().not())
        }
    }

    @Test
    fun textWrapBreaksLongWordsAndKeepsEmptyLines() {
        val font = PDType1Font.HELVETICA
        val lines = PdfBoxVectorFlattener.wrapText("aaaa bbbb\n\n" + "c".repeat(40), font, 10f, 30f)
        assertEquals(listOf("aaaa", "bbbb", ""), lines.take(3))
        assertEquals(40, lines.drop(3).sumOf { it.length })
        assertTrue(lines.all { font.getStringWidth(it) / 100f <= 30f })
    }

    private fun samplePdf(): ByteArray {
        val out = ByteArrayOutputStream()
        PDDocument().use { doc ->
            val first = PDPage(PDRectangle.A4)
            val second = PDPage(PDRectangle.A4).apply { rotation = 90 }
            doc.addPage(first)
            doc.addPage(second)
            PDPageContentStream(doc, first).use { cs ->
                cs.beginText()
                cs.setFont(PDType1Font.HELVETICA, 16f)
                cs.newLineAtOffset(50f, first.mediaBox.height - 100f)
                cs.showText("Alpha beta gamma")
                cs.newLineAtOffset(0f, -24f)
                cs.showText("Second line")
                cs.endText()
            }
            PDPageContentStream(doc, second).use { cs ->
                cs.beginText()
                cs.setFont(PDType1Font.HELVETICA, 16f)
                // Display position (700, 100) on a page rotated by 90 degrees.
                cs.setTextMatrix(Matrix.getRotateInstance(Math.PI / 2, 100f, 700f))
                cs.showText("Landscape")
                cs.endText()
            }
            val outline = PDDocumentOutline()
            fun item(title: String, page: PDPage) = PDOutlineItem().apply {
                this.title = title
                destination = PDPageFitDestination().apply { setPage(page) }
            }
            val chapter = item("Chapter", first)
            chapter.addLast(item("Detail", second))
            outline.addLast(chapter)
            doc.documentCatalog.documentOutline = outline
            doc.save(out)
        }
        return out.toByteArray()
    }
}
