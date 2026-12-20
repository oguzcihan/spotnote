package com.flexnote

import android.app.Activity
import android.os.Looper
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import com.flexnote.core.domain.model.DrawingTool
import com.flexnote.core.domain.model.PdfPoint
import com.flexnote.core.domain.model.PdfRect
import com.flexnote.core.domain.model.StrokeSample
import com.flexnote.core.domain.model.StrokeStyle
import com.flexnote.core.domain.model.VectorStrokeRecord
import com.flexnote.ui.reader.PdfInkPageView
import com.flexnote.ui.reader.TapeAnswerRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.util.concurrent.TimeUnit

/** Regression tests driving [PdfInkPageView] with real `MotionEvent` sequences. */
@RunWith(RobolectricTestRunner::class)
class PdfInkPageViewInputRobolectricTest {

    private lateinit var view: PdfInkPageView

    @Before
    fun setUp() {
        // Attached to a window because View.postDelayed only runs for attached views.
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        view = PdfInkPageView(activity, skipNativeInkInit = true)
        activity.setContentView(view)
        view.measure(
            View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(1400, View.MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, 1000, 1400)
        view.bindPage("doc", 0, 500f, 700f)
    }

    @Test
    fun liftingOneFingerAfterPinchDoesNotJumpTheViewport() {
        view.applyViewportTransformOnFrame(view.getViewportTransform().zoomAroundViewFocalPoint(500f, 700f, 2f))
        send(0, MotionEvent.ACTION_DOWN, finger(0, 200f, 300f))
        send(10, pointerAction(MotionEvent.ACTION_POINTER_DOWN, 1), finger(0, 200f, 300f), finger(1, 800f, 900f))
        send(20, pointerAction(MotionEvent.ACTION_POINTER_UP, 0), finger(0, 200f, 300f), finger(1, 800f, 900f))
        val before = view.getViewportTransform()

        send(30, MotionEvent.ACTION_MOVE, finger(1, 802f, 901f))

        val after = view.getViewportTransform()
        assertEquals(before.panOffsetXPx + 2f, after.panOffsetXPx, 0.6f)
        assertEquals(before.panOffsetYPx + 1f, after.panOffsetYPx, 0.6f)
    }

    @Test
    fun stylusEngagementIsReleasedByItselfAfterPenLeaves() {
        val engagement = ArrayList<Boolean>()
        view.onStylusEngagementChanged = { engagement.add(it) }
        view.setStrokeStyle(ERASER)
        send(0, MotionEvent.ACTION_DOWN, pen(0, 100f, 100f))
        send(20, MotionEvent.ACTION_UP, pen(0, 100f, 100f))
        assertTrue(engagement.last())

        shadowOf(Looper.getMainLooper()).idleFor(400, TimeUnit.MILLISECONDS)
        assertEquals(false, engagement.last())
    }

    @Test
    fun recompositionDuringEraserDragDoesNotResurrectErasedStrokes() {
        val strokes = listOf(stroke("a", 100f), stroke("b", 300f))
        val erased = ArrayList<String>()
        view.onStrokesEdited = { removed, _ -> erased.addAll(removed.map { it.strokeId }) }
        view.setStrokeStyle(ERASER)
        view.setDryStrokes(strokes)

        send(0, MotionEvent.ACTION_DOWN, pen(0, 200f, 200f))
        assertEquals(listOf("b"), view.dryStrokesLayer.strokeIds())
        view.setDryStrokes(strokes.toList())
        assertEquals(listOf("b"), view.dryStrokesLayer.strokeIds())

        send(20, MotionEvent.ACTION_UP, pen(0, 200f, 200f))
        assertEquals(listOf("a"), erased)
    }

    @Test
    fun stylusIsTrackedWhenPalmOwnsPointerIndexZero() {
        val erased = ArrayList<String>()
        view.onStrokesEdited = { removed, _ -> erased.addAll(removed.map { it.strokeId }) }
        view.setStrokeStyle(ERASER)
        view.setDryStrokes(listOf(stroke("a", 100f), stroke("b", 300f)))

        send(0, MotionEvent.ACTION_DOWN, finger(0, 900f, 1300f))
        send(10, pointerAction(MotionEvent.ACTION_POINTER_DOWN, 1), finger(0, 900f, 1300f), pen(1, 200f, 420f))
        // MOVE always reports actionIndex 0, which is the palm here.
        send(20, MotionEvent.ACTION_MOVE, finger(0, 900f, 1300f), pen(1, 200f, 600f))
        send(30, pointerAction(MotionEvent.ACTION_POINTER_UP, 1), finger(0, 900f, 1300f), pen(1, 200f, 600f))

        assertEquals(listOf("b"), erased)
    }

    @Test
    fun penContactBesideThePageIsIgnored() {
        view.bindPage("doc", 1, 250f, 700f) // Centered: the page covers x = 250..750 px.
        view.setStrokeStyle(StrokeStyle(DrawingTool.TEXT_BOX, 0, 2f))
        val taps = ArrayList<PdfPoint>()
        view.onTextBoxTapped = { _, at -> taps.add(at) }

        send(0, MotionEvent.ACTION_DOWN, pen(0, 100f, 400f))
        send(10, MotionEvent.ACTION_UP, pen(0, 100f, 400f))
        assertTrue(taps.isEmpty())

        send(400, MotionEvent.ACTION_DOWN, pen(0, 500f, 400f))
        send(410, MotionEvent.ACTION_UP, pen(0, 500f, 400f))
        assertEquals(listOf(PdfPoint(125f, 200f)), taps)
    }

    @Test
    fun hoveringPenLeavesThePageCleanUnlessThePreviewIsEnabled() {
        view.setStrokeStyle(StrokeStyle(DrawingTool.PEN, 0xFF000000.toInt(), 2f))
        hover(0)
        assertEquals(null, nibPreview())
        view.setHoverPreviewEnabled(true)
        hover(20)
        assertTrue(nibPreview() != null)
        view.setHoverPreviewEnabled(false)
        assertEquals(null, nibPreview())
    }

    @Test
    fun tappingHiddenTapeAsksForTheAnswerWhenThePopupIsOn() {
        val toggled = ArrayList<String>()
        val requests = ArrayList<TapeAnswerRequest?>()
        view.onTapeToggled = { toggled.add(it) }
        view.onTapeAnswerRequested = { requests.add(it) }
        view.coveredTextProvider = { "Paris" }
        view.setDryStrokes(listOf(tape("t1", 100f)))

        tapAtPagePoint(100f, 100f)

        assertTrue(toggled.isEmpty())
        val request = requests.filterNotNull().single()
        assertEquals("t1", request.tapeId)
        assertEquals("Paris", request.answer)
    }

    @Test
    fun tapeRevealsAtOnceWhenThePopupIsOffOrThereIsNoCoveredText() {
        val toggled = ArrayList<String>()
        view.onTapeToggled = { toggled.add(it) }
        view.setDryStrokes(listOf(tape("t1", 100f)))

        view.coveredTextProvider = { null }
        tapAtPagePoint(100f, 100f)
        assertEquals(listOf("t1"), toggled)

        view.setRevealedTapes(emptySet())
        view.coveredTextProvider = { "Paris" }
        view.setViewBehaviour(pressureWidth = true, holdToSnap = true, tapeAnswerPopup = false)
        tapAtPagePoint(100f, 100f, at = 1_000L)
        assertEquals(listOf("t1", "t1"), toggled)
    }

    private fun tapAtPagePoint(xPt: Float, yPt: Float, at: Long = 0L) {
        // The activity lays the view out again on idle, which resets the viewport.
        shadowOf(Looper.getMainLooper()).idle()
        val px = view.getViewportTransform().pdfToViewRect(PdfRect(xPt, yPt, xPt, yPt))
        tapFinger(px[0], px[1], at)
    }

    private fun tapFinger(x: Float, y: Float, at: Long = 0L) {
        send(at, MotionEvent.ACTION_DOWN, finger(0, x, y))
        send(at + 20, MotionEvent.ACTION_UP, finger(0, x, y))
        shadowOf(Looper.getMainLooper()).idleFor(500, TimeUnit.MILLISECONDS)
    }

    private fun tape(id: String, y: Float): VectorStrokeRecord {
        val samples = listOf(StrokeSample(50f, y, elapsedMillis = 0L), StrokeSample(200f, y, elapsedMillis = 10L))
        return VectorStrokeRecord(
            strokeId = id, documentId = "doc", pageIndex = 0,
            style = StrokeStyle(DrawingTool.MASK, 0xFFF2B8A0.toInt(), 12f),
            boundingBoxPt = VectorStrokeRecord.computeBoundingBox(samples, 12f),
            samples = samples, createdAtEpochMs = 1L, zIndex = 1L,
        )
    }

    private fun hover(timeMs: Long) {
        val properties = arrayOf(
            MotionEvent.PointerProperties().apply {
                id = 0
                toolType = MotionEvent.TOOL_TYPE_STYLUS
            },
        )
        val coords = arrayOf(
            MotionEvent.PointerCoords().apply {
                x = 300f
                y = 300f
            },
        )
        val event = MotionEvent.obtain(
            timeMs, timeMs, MotionEvent.ACTION_HOVER_MOVE, 1, properties, coords, 0, 0, 1f, 1f, 0, 0,
            InputDevice.SOURCE_STYLUS, 0,
        )
        view.onGenericMotionEvent(event)
        event.recycle()
    }

    private fun nibPreview(): Any? {
        val overlay = PdfInkPageView::class.java.getDeclaredField("excerptOverlay").apply { isAccessible = true }.get(view)!!
        return overlay.javaClass.getDeclaredField("nibPreview").apply { isAccessible = true }.get(overlay)
    }

    private class P(val id: Int, val x: Float, val y: Float, val tool: Int)

    private fun finger(id: Int, x: Float, y: Float) = P(id, x, y, MotionEvent.TOOL_TYPE_FINGER)
    private fun pen(id: Int, x: Float, y: Float) = P(id, x, y, MotionEvent.TOOL_TYPE_STYLUS)
    private fun pointerAction(action: Int, index: Int) = action or (index shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)

    private fun send(timeMs: Long, action: Int, vararg pointers: P) {
        val base = 10_000L
        val props = pointers.map { p -> MotionEvent.PointerProperties().apply { id = p.id; toolType = p.tool } }
        val coords = pointers.map { p ->
            MotionEvent.PointerCoords().apply { x = p.x; y = p.y; pressure = 0.5f; size = 0.01f }
        }
        val event = MotionEvent.obtain(
            base, base + timeMs, action, pointers.size, props.toTypedArray(), coords.toTypedArray(),
            0, 0, 1f, 1f, 0, 0, 0, 0,
        )
        view.onTouchEvent(event)
        event.recycle()
    }

    private fun stroke(id: String, y: Float): VectorStrokeRecord {
        val samples = listOf(StrokeSample(50f, y, elapsedMillis = 0L), StrokeSample(200f, y, elapsedMillis = 10L))
        return VectorStrokeRecord(
            strokeId = id,
            documentId = "doc",
            pageIndex = 0,
            style = StrokeStyle(DrawingTool.PEN, 0xFF000000.toInt(), 2f),
            boundingBoxPt = VectorStrokeRecord.computeBoundingBox(samples, 2f),
            samples = samples,
            createdAtEpochMs = 1L,
            zIndex = PdfPoint(0f, y).yPt.toLong(),
        )
    }

    private companion object {
        val ERASER = StrokeStyle(DrawingTool.ERASER, 0xFF64748B.toInt(), 14f)
    }
}
