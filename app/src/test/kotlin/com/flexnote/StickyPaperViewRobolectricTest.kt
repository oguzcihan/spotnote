package com.flexnote

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.MotionEvent
import android.view.ViewGroup
import com.flexnote.core.domain.geometry.PageViewportTransform
import com.flexnote.core.domain.model.DrawingTool
import com.flexnote.core.domain.model.PdfPoint
import com.flexnote.core.domain.model.PdfRect
import com.flexnote.core.domain.model.StrokeSample
import com.flexnote.core.domain.model.StrokeStyle
import com.flexnote.core.domain.model.VectorStrokeRecord
import com.flexnote.core.domain.text.TextSelection
import com.flexnote.ui.reader.PaperStyle
import com.flexnote.ui.reader.PdfInkPageView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.GraphicsMode

/** [PdfInkPageView] as the paper of a sticky note: fit to width, vertical scroll, no PDF. */
@RunWith(RobolectricTestRunner::class)
class StickyPaperViewRobolectricTest {

    private lateinit var activity: Activity
    private lateinit var view: PdfInkPageView

    @Before
    fun setUp() {
        activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        view = newView()
        view.setPaper(PAPER)
        view.bindPage("note", 0, 300f, 900f)
    }

    @Test
    fun fingerScrollsPaperVertically() {
        dragFinger(fromY = 600f, toY = 400f, dx = 80f)
        val t = view.getViewportTransform()
        assertEquals(2f, t.totalScale, 0f)
        assertEquals(-200f, t.translateYPx, 20f)
        assertEquals(0f, t.translateXPx, 0f)
    }

    @Test
    fun growingPaperKeepsScrollAndInk() {
        val removed = ArrayList<String>()
        view.onStrokesEdited = { gone, _ -> removed += gone.map { it.strokeId } }
        view.setDryStrokes(listOf(stroke("ink", 300f)))
        dragFinger(fromY = 600f, toY = 300f)
        val before = view.getViewportTransform().pdfToViewPoint(PdfPoint(20f, 400f))

        view.bindPage("note", 0, 300f, 1100f)

        assertEquals(before, view.getViewportTransform().pdfToViewPoint(PdfPoint(20f, 400f)))
        eraseAcross(yPt = 300f)
        assertEquals(listOf("ink"), removed)
    }

    @Test
    fun resizingKeepsTheTopLine() {
        dragFinger(fromY = 700f, toY = 300f)
        assertEquals(200f, view.getViewportTransform().viewToPdfPoint(0f, 0f).yPt, 0.5f)
        resize(300, 400)
        assertEquals(200f, view.getViewportTransform().viewToPdfPoint(0f, 0f).yPt, 0.5f)
    }

    @Test
    fun readerToolsDoNothingOnPaper() {
        assertEquals(emptyList<String>(), callsOfReaderTools(view))

        // The same gestures do reach an ordinary page.
        val page = newView()
        page.bindPage("doc", 0, 300f, 400f)
        assertEquals(listOf("clip", "text", "box"), callsOfReaderTools(page))
    }

    @Test
    fun eraserWorksOnPaper() {
        val removed = ArrayList<String>()
        view.onStrokesEdited = { gone, _ -> removed += gone.map { it.strokeId } }
        view.setDryStrokes(listOf(stroke("ink", 100f)))
        eraseAcross(yPt = 100f)
        assertEquals(listOf("ink"), removed)
    }

    @Test
    fun ordinaryPageStillResetsWhenItsSizeChanges() {
        val page = newView()
        page.bindPage("doc", 0, 300f, 400f)
        page.applyViewportTransformOnFrame(page.getViewportTransform().zoomAroundViewFocalPoint(300f, 400f, 2f))
        page.bindPage("doc", 0, 300f, 500f)
        assertEquals(1f, page.getViewportTransform().zoomScale, 0f)
    }

    @Test
    fun viewportChangesAreReported() {
        val seen = ArrayList<PageViewportTransform>()
        view.onViewportChanged = { seen += it }
        dragFinger(fromY = 600f, toY = 500f)
        resize(300, 400)
        assertTrue(seen.isNotEmpty())
        assertEquals(view.getViewportTransform(), seen.last())
        assertEquals(300f, seen.last().viewportWidthPx, 0f)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun paperIsDrawnInItsColourWithLines() {
        val bitmap = Bitmap.createBitmap(600, 800, Bitmap.Config.ARGB_8888)
        view.pdfBitmapLayer.draw(Canvas(bitmap))
        assertEquals(PAPER.fillArgb, bitmap.getPixel(300, 20))
        assertEquals(PAPER.lineArgb, bitmap.getPixel(300, 48))
    }

    private fun callsOfReaderTools(target: PdfInkPageView): List<String> {
        val calls = ArrayList<String>()
        target.onExcerptCaptured = { _, _ -> calls += "clip" }
        target.textSelectionProvider = { _, _ -> TextSelection("word", listOf(PdfRect(50f, 50f, 100f, 60f))) }
        target.onTextSelected = { if (it != null) calls += "text" }
        target.onTextBoxTapped = { _, _ -> calls += "box" }
        target.onStrokesEdited = { _, _ -> calls += "ink" }
        var at = 0L
        for (tool in listOf(DrawingTool.EXCERPT_SELECT, DrawingTool.TEXT_SELECT, DrawingTool.TEXT_BOX, DrawingTool.MASK)) {
            target.setStrokeStyle(StrokeStyle(tool, 0xFF000000.toInt(), 12f))
            val end = if (tool == DrawingTool.TEXT_BOX) 200f else 500f
            target.sendTouch(at, MotionEvent.ACTION_DOWN, penAt(0, 200f, 200f))
            target.sendTouch(at + 10, MotionEvent.ACTION_MOVE, penAt(0, end, end))
            target.sendTouch(at + 20, MotionEvent.ACTION_UP, penAt(0, end, end))
            at += 1_000
        }
        return calls
    }

    private fun eraseAcross(yPt: Float) {
        view.setStrokeStyle(StrokeStyle(DrawingTool.ERASER, 0xFF64748B.toInt(), 14f))
        val (x, y) = view.getViewportTransform().pdfToViewPoint(PdfPoint(100f, yPt))
        view.sendTouch(5_000, MotionEvent.ACTION_DOWN, penAt(0, x, y))
        view.sendTouch(5_010, MotionEvent.ACTION_MOVE, penAt(0, x + 20f, y))
        view.sendTouch(5_020, MotionEvent.ACTION_UP, penAt(0, x + 20f, y))
    }

    private fun dragFinger(fromY: Float, toY: Float, dx: Float = 0f) {
        view.sendTouch(0, MotionEvent.ACTION_DOWN, fingerAt(0, 300f, fromY))
        view.sendTouch(20, MotionEvent.ACTION_MOVE, fingerAt(0, 300f + dx / 2, (fromY + toY) / 2))
        view.sendTouch(40, MotionEvent.ACTION_MOVE, fingerAt(0, 300f + dx, toY))
        view.sendTouch(60, MotionEvent.ACTION_UP, fingerAt(0, 300f + dx, toY))
    }

    private fun newView(): PdfInkPageView = PdfInkPageView(activity, skipNativeInkInit = true).also {
        activity.setContentView(it, ViewGroup.LayoutParams(600, 800))
        shadowOf(Looper.getMainLooper()).idle()
        check(it.width == 600 && it.height == 800)
    }

    private fun resize(width: Int, height: Int) {
        view.layoutParams = view.layoutParams.apply { this.width = width; this.height = height }
        shadowOf(Looper.getMainLooper()).idle()
        check(view.width == width && view.height == height)
    }

    private fun stroke(id: String, y: Float): VectorStrokeRecord {
        val samples = listOf(StrokeSample(50f, y, elapsedMillis = 0L), StrokeSample(200f, y, elapsedMillis = 10L))
        return VectorStrokeRecord(
            id, "note", 0, StrokeStyle(DrawingTool.PEN, 0xFF000000.toInt(), 2f),
            VectorStrokeRecord.computeBoundingBox(samples, 2f), samples, 1L, 1L,
        )
    }

    private companion object {
        val PAPER = PaperStyle(fillArgb = 0xFFFFF9C4.toInt(), lineArgb = 0xFFE6DC9A.toInt())
    }
}
