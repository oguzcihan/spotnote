package com.flexnote

import android.content.Context
import android.graphics.RectF
import android.view.MotionEvent
import androidx.activity.compose.setContent
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import com.flexnote.core.domain.model.PageLayout
import com.flexnote.core.domain.model.PageTemplate
import com.flexnote.core.domain.model.PdfPoint
import com.flexnote.core.domain.model.PdfRect
import com.flexnote.core.domain.model.StickyNote
import com.flexnote.ui.reader.PdfInkPageView
import com.flexnote.ui.state.WorkspaceUiState
import com.flexnote.ui.state.WorkspaceViewModel
import com.flexnote.ui.theme.FlexNoteTheme
import com.flexnote.ui.workspace.WorkspaceSplitScreen
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private const val OUTLINE = "Part of the open sticky note"
private val PART = PdfRect(100f, 160f, 300f, 300f)

private fun note(title: String, documentId: String, page: Int, part: PdfRect = PART) =
    StickyNote(title, documentId, page, part, title, createdAtEpochMs = 1L)

private fun PdfInkPageView.inWindow(point: PdfPoint): Pair<Float, Float> {
    val origin = IntArray(2).also(::getLocationInWindow)
    val (x, y) = getViewportTransform().pdfToViewPoint(point)
    return x + origin[0] to y + origin[1]
}

/** Markers, the part outline and the clip menu on a page. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], shadows = [FakePdfRenderer::class], qualifiers = "w1280dp-h800dp-mdpi")
class StickyPageOverlayRobolectricTest {
    private val app = ApplicationProvider.getApplicationContext<Context>() as FlexNoteApplication
    private val viewModel = WorkspaceViewModel(app)
    private val state: WorkspaceUiState get() = viewModel.uiState.value

    @After
    fun tearDown() {
        viewModel.viewModelScope.cancel()
        app.resetStoredState()
    }

    @Test
    fun markersOutlineAndClipMenu() {
        val screen = ComposeScreen()
        screen.activity.setContent {
            val s by viewModel.uiState.collectAsState()
            FlexNoteTheme { WorkspaceSplitScreen(s, viewModel, {}, {}) }
        }
        screen.until("the sample is open") { state.activeDocument != null && !state.isLoadingDocument && screen.pages().isNotEmpty() }
        val documentId = state.activeDocument!!.documentId
        fun page(index: Int) = screen.pages().first { it.privateField("pageIndex") == index }
        runBlocking {
            app.stickyNoteRepository.upsert(note("A", documentId, 0))
            app.stickyNoteRepository.upsert(note("B", documentId, 0, PART.copy(topPt = 165f)))
        }
        screen.until("both markers show") { screen.nodes("Sticky note: A").isNotEmpty() && screen.nodes("Sticky note: B").isNotEmpty() }
        screen.settle()

        // On the top right corner of the part, 32 dp at any zoom.
        fun assertMarkerAtCorner() {
            val marker = screen.bounds("Sticky note: A")
            val (x, y) = page(0).inWindow(PdfPoint(PART.rightPt, PART.topPt))
            assertEquals(x, marker.center.x, 1f)
            assertEquals(y, marker.center.y, 1f)
            assertEquals(32f, marker.width, 0.5f)
            assertEquals(32f, marker.height, 0.5f)
        }
        assertMarkerAtCorner()
        assertTrue("Markers do not cover each other", screen.bounds("Sticky note: B").top >= screen.bounds("Sticky note: A").bottom - 0.5f)
        val plain = page(0).getViewportTransform()
        val (cornerX, cornerY) = plain.pdfToViewPoint(PdfPoint(PART.rightPt, PART.topPt))
        page(0).applyViewportTransformOnFrame(plain.zoomAroundViewFocalPoint(cornerX - 30f, cornerY - 30f, 2f))
        screen.settle()
        assertEquals(2f, page(0).getViewportTransform().zoomScale, 0.01f)
        assertMarkerAtCorner()
        // With the corner out of view there is nothing to mark.
        page(0).applyViewportTransformOnFrame(plain.zoomAroundViewFocalPoint(cornerX, cornerY + 300f, 2f))
        screen.settle()
        assertTrue(screen.nodes("Sticky note: A").isEmpty())
        page(0).applyViewportTransformOnFrame(plain)
        screen.settle()

        // A pen tap opens the note and leaves no ink on the page.
        assertTrue(screen.nodes(OUTLINE).isEmpty())
        screen.bounds("Sticky note: A").center.let { screen.tap(it.x, it.y, MotionEvent.TOOL_TYPE_STYLUS) }
        screen.until("the note is open") { state.openSticky?.note?.stickyId == "A" && state.openSticky?.bounds != null }
        assertEquals(0, (page(0).privateField("pendingAdded") as List<*>).size)
        assertTrue(state.main.pageStrokesMap[0].isNullOrEmpty())
        screen.until("the part is outlined") { screen.nodes(OUTLINE).size == 1 }
        val window = state.openSticky!!.bounds!!
        val partRight = page(0).inWindow(PdfPoint(PART.rightPt, PART.topPt)).first
        assertTrue("Beside the part: $window, part ends at $partRight", window.left * 1280f >= partRight)
        viewModel.closeSticky()
        screen.until("the outline is gone") { screen.nodes(OUTLINE).isEmpty() }

        // A part on the right half: the window goes to its left, in the size last used.
        runBlocking { app.stickyNoteRepository.upsert(note("C", documentId, 0, PdfRect(420f, 160f, 560f, 300f))) }
        screen.until("the third marker shows") { screen.nodes("Sticky note: C").isNotEmpty() }
        viewModel.setStickySize(300f, 350f)
        viewModel.openSticky("C", goToPart = false)
        screen.until("the note is open") { state.openSticky?.note?.stickyId == "C" && state.openSticky?.bounds != null }
        val placed = state.openSticky!!.bounds!!
        val partLeft = page(0).inWindow(PdfPoint(420f, 160f)).first
        assertEquals(300f / 1280f, placed.width, 0.001f)
        assertTrue("Left of the part: $placed, part starts at $partLeft", (placed.left + placed.width) * 1280f <= partLeft)
        viewModel.closeSticky()
        screen.settle()

        // A hand resting on a marker opens nothing; a finger tap and the pen do.
        val spot = screen.bounds("Sticky note: A").center
        viewModel.main.setStylusEngaged(true)
        screen.tap(spot.x, spot.y, MotionEvent.TOOL_TYPE_FINGER)
        screen.settle()
        assertNull("Hand while the pen writes", state.openSticky)
        screen.tap(spot.x, spot.y, MotionEvent.TOOL_TYPE_STYLUS)
        screen.until("the pen opens it") { state.openSticky?.note?.stickyId == "A" }
        viewModel.closeSticky()
        viewModel.main.setStylusEngaged(false)
        screen.settle()
        screen.tap(spot.x, spot.y, MotionEvent.TOOL_TYPE_FINGER, holdTicks = 50)
        screen.settle()
        assertNull("Hand that rested for a second", state.openSticky)
        screen.tap(spot.x, spot.y, MotionEvent.TOOL_TYPE_FINGER)
        screen.until("a finger tap opens it") { state.openSticky?.note?.stickyId == "A" }
        viewModel.closeSticky()
        screen.settle()

        // Held and dragged, a marker moves; its part stays.
        fun stored(id: String) = runBlocking { app.stickyNoteRepository.getNotes(documentId) }.first { it.stickyId == id }
        fun dragTo(target: PdfPoint, tool: Int, isHeld: Boolean = true, onTheWay: () -> Unit = {}) {
            val from = screen.bounds("Sticky note: A").center
            val (x, y) = page(0).inWindow(target)
            screen.drag(from.x, from.y, x, y, tool, isHeld, onTheWay)
        }
        fun assertMarkerAt(what: String, point: PdfPoint) {
            val (x, y) = page(0).inWindow(point)
            val centre = screen.bounds("Sticky note: A").center
            assertEquals("$what: x", x, centre.x, 1.5f)
            assertEquals("$what: y", y, centre.y, 1.5f)
            assertNull("$what: no note opened", state.openSticky)
        }
        val corner = PdfPoint(PART.rightPt, PART.topPt)
        val byPen = PdfPoint(200f, 520f)
        val byFinger = PdfPoint(380f, 600f)
        dragTo(byPen, MotionEvent.TOOL_TYPE_FINGER, isHeld = false)
        assertNull("A swipe across it", stored("A").markerAt)
        assertEquals("A swipe across it turns the page", 1, state.main.currentPageIndex)
        viewModel.main.jumpToPage(0)
        screen.until("the first page is back") { state.main.currentPageIndex == 0 }
        screen.settle()
        assertMarkerAt("After the swipe", corner)
        dragTo(byPen, MotionEvent.TOOL_TYPE_STYLUS)
        assertMarkerAt("Pen", byPen)
        assertEquals(byPen.xPt, stored("A").markerAt!!.xPt, 2f)
        assertEquals(byPen.yPt, stored("A").markerAt!!.yPt, 2f)
        assertEquals(PART, stored("A").partRect)
        assertTrue("No ink on the page", state.main.pageStrokesMap[0].isNullOrEmpty())
        assertEquals("The page stayed", 0, state.main.currentPageIndex)
        viewModel.main.setStylusEngaged(true)
        dragTo(byFinger, MotionEvent.TOOL_TYPE_FINGER)
        assertMarkerAt("Hand while the pen writes", byPen)
        viewModel.main.setStylusEngaged(false)
        dragTo(byFinger, MotionEvent.TOOL_TYPE_FINGER) { viewModel.main.setStylusEngaged(true) }
        assertMarkerAt("The pen came while the hand moved it", byPen)
        viewModel.main.setStylusEngaged(false)
        dragTo(byFinger, MotionEvent.TOOL_TYPE_FINGER)
        assertMarkerAt("Finger", byFinger)
        // Off the page it stops at the edge.
        dragTo(PdfPoint(-60f, 600f), MotionEvent.TOOL_TYPE_FINGER)
        assertEquals(10f, stored("A").markerAt!!.xPt, 0f)
        screen.bounds("Sticky note: A").center.let { screen.tap(it.x, it.y, MotionEvent.TOOL_TYPE_FINGER) }
        screen.until("a moved marker opens its note") { state.openSticky?.note?.stickyId == "A" }
        viewModel.closeSticky()
        screen.settle()

        // Clip asks what to make of the area.
        page(0).onExcerptCaptured!!.invoke(0, PART)
        screen.until("the clip menu shows") { screen.nodes("To cards").isNotEmpty() && screen.nodes("Sticky note").isNotEmpty() }
        screen.click("Dismiss")
        assertNull(state.main.pendingClip)
        screen.until("the clip menu is gone") { screen.nodes("To cards").isEmpty() }
        assertTrue(state.noteBlocks.isEmpty() && state.openSticky == null)

        page(0).onExcerptCaptured!!.invoke(0, PART)
        viewModel.main.jumpToPage(1)
        screen.until("the page is turned") { state.main.currentPageIndex == 1 }
        assertNull(state.main.pendingClip)
        screen.until("the clip menu is gone") { screen.nodes("To cards").isEmpty() }

        page(1).onExcerptCaptured!!.invoke(1, PART)
        screen.click("Sticky note")
        assertEquals(1, state.openSticky!!.note.pageIndex)
    }
}

/** Two pages side by side, then a note document beside the one being read. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], shadows = [FakePdfRenderer::class], qualifiers = "w1280dp-h800dp-mdpi")
class StickySpreadRobolectricTest {
    private val app = ApplicationProvider.getApplicationContext<Context>() as FlexNoteApplication
    private val viewModel = WorkspaceViewModel(app)
    private val state: WorkspaceUiState get() = viewModel.uiState.value

    @After
    fun tearDown() {
        viewModel.viewModelScope.cancel()
        runBlocking {
            app.toolPreferencesRepository.setPageLayout(PageLayout.SINGLE)
            app.toolPreferencesRepository.setCoverAlone(true)
        }
        app.resetStoredState()
    }

    @Test
    fun everyPageShowsItsOwnNotesAndTheNotesPaneNone() {
        val screen = ComposeScreen()
        screen.activity.setContent {
            val s by viewModel.uiState.collectAsState()
            FlexNoteTheme { WorkspaceSplitScreen(s, viewModel, {}, {}) }
        }
        viewModel.setPageLayout(PageLayout.SPREAD)
        viewModel.setCoverAlone(false)
        screen.until("a spread shows") { !state.isLoadingDocument && screen.pages().map { it.privateField("pageIndex") }.toSet() == setOf(0, 1) }
        val documentId = state.activeDocument!!.documentId
        runBlocking {
            app.stickyNoteRepository.upsert(note("left", documentId, 0))
            app.stickyNoteRepository.upsert(note("right", documentId, 1))
        }
        screen.until("both markers show") { screen.nodes("Sticky note: left").size == 1 && screen.nodes("Sticky note: right").size == 1 }
        screen.settle()
        for ((index, title) in listOf("left", "right").withIndex()) {
            val view = screen.pages().first { it.privateField("pageIndex") == index }
            val origin = IntArray(2).also(view::getLocationInWindow)
            val area = RectF(origin[0].toFloat(), 0f, origin[0] + view.width.toFloat(), 800f)
            val marker = screen.bounds("Sticky note: $title").center
            assertTrue("$title at $marker, page $area", area.contains(marker.x, marker.y))
        }

        viewModel.toggleSplitView()
        viewModel.createNoteDocument("Notes", PageTemplate.LINED)
        screen.until("the note document shows") { state.isNoteDocumentVisible && screen.page(state.notes.document!!.documentId) != null }
        val notesId = state.notes.document!!.documentId
        runBlocking { app.stickyNoteRepository.upsert(note("hidden", notesId, 0)) }
        screen.settle()
        assertTrue(screen.nodes("Sticky note: hidden").isEmpty())
        val cards = state.noteBlocks.size
        screen.page(notesId)!!.onExcerptCaptured!!.invoke(0, PART)
        screen.settle()
        assertTrue(screen.nodes("To cards").isEmpty())
        assertNull(state.notes.pendingClip)
        screen.until("the clip became a card") { state.noteBlocks.size == cards + 1 || state.statusMessage != null }
    }
}
