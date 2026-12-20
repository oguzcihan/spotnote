package com.spotnote.core.pdf

import android.content.Context
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Generates a bundled multi-page offline academic PDF on first launch so users can immediately
 * test 120Hz single-page snapping, palm-rejected stylus annotation, split-view excerpt backlinks,
 * and lossless vector PDF export before importing their own SAF documents.
 */
object SamplePdfGenerator {

    private const val SAMPLE_FILE_NAME = "spotnote_sample_study_guide.pdf"

    /** False only before the first launch, so a sample removed by the user never comes back. */
    fun exists(context: Context): Boolean = File(context.filesDir, "samples/$SAMPLE_FILE_NAME").exists()

    suspend fun ensureSamplePdf(context: Context): File = withContext(Dispatchers.IO) {
        PdfBoxInitializer.ensureInitialized(context)
        val dir = File(context.filesDir, "samples").apply { mkdirs() }
        val file = File(dir, SAMPLE_FILE_NAME)
        if (file.exists() && file.length() > 1024L) return@withContext file

        PDDocument().use { doc ->
            addPage(
                doc = doc,
                title = "1. Low-Latency Digital Ink Architecture",
                subtitle = "Spotnote Reference Study Guide  •  Page 1 of 4",
                paragraphs = listOf(
                    "Modern 120Hz Android tablets (such as the Xiaomi Pad 7) provide an 8.3ms frame budget.",
                    "To keep stylus strokes glued to the physical nib, rendering must separate three layers:",
                    "  (a) Cached PDF raster layer rendered off the UI thread via PdfRenderer.",
                    "  (b) Committed dry vector strokes drawn with CanvasStrokeRenderer.",
                    "  (c) Front-buffered wet ink via androidx.ink InProgressStrokesView + MotionEventPredictor.",
                    "",
                    "Key Invariant — Canonical Coordinates:",
                    "All stroke samples and excerpt backlinks are persisted in unscaled 72-DPI PDF points.",
                    "During pinch-to-zoom, the bitmap matrix, dry stroke matrix, and motionEventToWorldTransform",
                    "update synchronously on the same frame so stylus alignment never drifts.",
                    "",
                    "Try writing or highlighting below, then test two-finger tap (Undo) and three-finger tap (Redo).",
                ),
                noteBoxLabel = "Annotation Space — Write notes or test pressure sensitivity here",
            )

            addPage(
                doc = doc,
                title = "2. Broad-Phase Spatial Hit-Testing",
                subtitle = "Spotnote Reference Study Guide  •  Page 2 of 4",
                paragraphs = listOf(
                    "Dense lecture pages quickly accumulate hundreds of vector strokes. Evaluating exact",
                    "segment-to-polyline distance against every stroke on each 120Hz eraser event wastes CPU.",
                    "",
                    "Two-stage filtering keeps erasing smooth:",
                    "  1. Broad phase: O(n) axis-aligned bounding-box (AABB) overlap check against persisted",
                    "     stroke bounds stored alongside each FXSK binary record in Room SQLite.",
                    "  2. Narrow phase: Exact distance check only on broad-phase survivors.",
                    "",
                    "Excerpt Challenge:",
                    "Switch to the Excerpt tool in the top toolbar and drag a rectangle over the equation box",
                    "below to clip it into your side-by-side Study Notebook with a tappable backlink!",
                ),
                noteBoxLabel = "Equation Reference:  d(S1, S2) <= r_eraser + (w_stroke / 2)",
            )

            addPage(
                doc = doc,
                title = "3. Lossless Vector PDF Flattening",
                subtitle = "Spotnote Reference Study Guide  •  Page 3 of 4",
                paragraphs = listOf(
                    "Rasterizing annotated PDF pages destroys text selectability and inflates file size.",
                    "Spotnote uses PdfBox-Android to append native PDF Bezier vector paths directly to each",
                    "page content stream (AppendMode.APPEND, resetContext = true).",
                    "",
                    "Coordinate Mapping from Top-Left Display Space to PDF User Space:",
                    "  Rotate 0 deg:   pdfX = crop.llx + xPt,   pdfY = crop.ury - yPt",
                    "  Rotate 90 deg:  pdfX = crop.llx + yPt,   pdfY = crop.lly + xPt",
                    "  Rotate 180 deg: pdfX = crop.urx - xPt,   pdfY = crop.lly + yPt",
                    "  Rotate 270 deg: pdfX = crop.urx - yPt,   pdfY = crop.ury - xPt",
                    "",
                    "Highlighter strokes configure PDExtendedGraphicsState with BlendMode.MULTIPLY so the",
                    "underlying black typography remains sharp, high-contrast, and searchable after export.",
                ),
                noteBoxLabel = "Export Test — Highlight this sentence and export via the Save icon",
            )

            addPage(
                doc = doc,
                title = "4. Active Stylus Ergonomics & Fallbacks",
                subtitle = "Spotnote Reference Study Guide  •  Page 4 of 4",
                paragraphs = listOf(
                    "Hardware barrel buttons vary across Android tablets and HyperOS firmware releases.",
                    "Spotnote supports:",
                    "  - Standard MotionEvent.BUTTON_STYLUS_PRIMARY / BUTTON_STYLUS_SECONDARY masks",
                    "  - Hold-for-eraser (momentary) and hover quick-click toggle behavior",
                    "  - Tail-end TOOL_TYPE_ERASER automatic switching",
                    "  - Custom OEM KeyEvent capture for pens that emit keycodes instead of button flags",
                    "  - Edge-docked Floating Quick-Tool Pill when a ROM suppresses pen buttons entirely",
                    "",
                    "Open Stylus Settings (top right) to inspect live pressure, tilt, buttonState, and keyCode.",
                ),
                noteBoxLabel = "Summary & Personal Action Items",
            )

            doc.save(file)
        }
        file
    }

    private fun addPage(
        doc: PDDocument,
        title: String,
        subtitle: String,
        paragraphs: List<String>,
        noteBoxLabel: String,
    ) {
        val page = PDPage(PDRectangle.A4)
        doc.addPage(page)
        val width = page.mediaBox.width
        val height = page.mediaBox.height

        PDPageContentStream(doc, page).use { cs ->
            // Header accent rule.
            cs.setNonStrokingColor(0.14f, 0.34f, 0.62f)
            cs.addRect(48f, height - 54f, width - 96f, 4f)
            cs.fill()

            cs.beginText()
            cs.setFont(PDType1Font.HELVETICA_BOLD, 20f)
            cs.setNonStrokingColor(0.08f, 0.14f, 0.24f)
            cs.newLineAtOffset(48f, height - 86f)
            cs.showText(title)
            cs.endText()

            cs.beginText()
            cs.setFont(PDType1Font.HELVETICA, 10f)
            cs.setNonStrokingColor(0.38f, 0.44f, 0.52f)
            cs.newLineAtOffset(48f, height - 106f)
            cs.showText(subtitle)
            cs.endText()

            var y = height - 144f
            for (line in paragraphs) {
                if (line.isNotEmpty()) {
                    cs.beginText()
                    cs.setFont(PDType1Font.HELVETICA, 12f)
                    cs.setNonStrokingColor(0.12f, 0.15f, 0.20f)
                    cs.newLineAtOffset(48f, y)
                    cs.showText(line)
                    cs.endText()
                }
                y -= 20f
            }

            // Bottom annotation / excerpt callout box.
            val boxTop = y - 24f
            val boxBottom = 96f
            if (boxTop > boxBottom + 40f) {
                cs.setNonStrokingColor(0.95f, 0.97f, 0.99f)
                cs.setStrokingColor(0.68f, 0.76f, 0.86f)
                cs.setLineWidth(1f)
                cs.addRect(48f, boxBottom, width - 96f, boxTop - boxBottom)
                cs.fillAndStroke()

                cs.beginText()
                cs.setFont(PDType1Font.HELVETICA_BOLD, 11f)
                cs.setNonStrokingColor(0.14f, 0.34f, 0.62f)
                cs.newLineAtOffset(64f, boxTop - 26f)
                cs.showText(noteBoxLabel)
                cs.endText()

                // Light ruled study lines.
                cs.setStrokingColor(0.86f, 0.90f, 0.94f)
                cs.setLineWidth(0.5f)
                var ruleY = boxTop - 56f
                while (ruleY > boxBottom + 24f) {
                    cs.moveTo(64f, ruleY)
                    cs.lineTo(width - 64f, ruleY)
                    cs.stroke()
                    ruleY -= 28f
                }
            }
        }
    }
}
