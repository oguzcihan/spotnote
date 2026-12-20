package com.flexnote

import android.content.Context
import android.view.MotionEvent
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import com.flexnote.core.domain.layout.FloatRect
import com.flexnote.core.domain.layout.FloatingWindowFractions
import com.flexnote.core.domain.model.DrawingTool
import com.flexnote.core.domain.model.PdfRect
import com.flexnote.core.domain.model.StickyColor
import com.flexnote.core.domain.model.StrokeSample
import com.flexnote.core.domain.model.StrokeStyle
import com.flexnote.core.domain.model.VectorStrokeRecord
import com.flexnote.ui.state.PaneId
import com.flexnote.ui.state.WorkspaceUiState
import com.flexnote.ui.state.WorkspaceViewModel
import com.flexnote.ui.sticky.StickyNoteWindow
import com.flexnote.ui.theme.FlexNoteTheme
import com.flexnote.ui.workspace.WorkspaceSplitScreen
import com.flexnote.ui.workspace.pagerTools
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The sticky note window in the real workspace. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], shadows = [FakePdfRenderer::class], qualifiers = "w1280dp-h800dp-mdpi")
class StickyWindowRobolectricTest {
    private val app = ApplicationProvider.getApplicationContext<Context>() as FlexNoteApplication
    private val viewModel = WorkspaceViewModel(app)
    private val state: WorkspaceUiState get() = viewModel.uiState.value
    private lateinit var screen: ComposeScreen

    @After
    fun tearDown() {
        viewModel.viewModelScope.cancel()
        app.resetStoredState()
    }

    @Test
    fun noteIsWrittenInChangedAndClosed() {
        screen = ComposeScreen()
        screen.activity.setContent {
            val s by viewModel.uiState.collectAsState()
            FlexNoteTheme { WorkspaceSplitScreen(s, viewModel, {}, {}) }
        }
        screen.until("the sample is open") { state.activeDocument != null && !state.isLoadingDocument && screen.pages().isNotEmpty() }
        val documentId = state.activeDocument!!.documentId
        fun storedNotes() = runBlocking { app.stickyNoteRepository.observe(documentId).first() }
        fun storedStrokes(id: String) = runBlocking { app.strokeRepository.getAllDocumentStrokes(id).map { it.strokeId } }

        // A finger turns the page, but not behind an open note: there it is the hand that writes.
        fun swipe(fromX: Float, toX: Float) = screen.drag(fromX, 400f, toX, 400f, MotionEvent.TOOL_TYPE_FINGER, isHeld = false)
        swipe(560f, 20f)
        assertEquals(1, state.main.currentPageIndex)
        swipe(20f, 560f)
        assertEquals(0, state.main.currentPageIndex)

        // The paper is its own page, above the page of the document.
        val first = openNote()
        swipe(560f, 20f)
        assertEquals("Behind the note", 0, state.main.currentPageIndex)
        assertEquals(first, state.openSticky?.note?.stickyId)
        assertTrue("Undo stays with the note", state.isStickyFocused)
        assertEquals(first, screen.pages().last().privateField("documentId"))
        assertNotNull(screen.page(documentId))

        // The last stroke survives an immediate close, and so does the note.
        hold(first, stroke("last", first))
        viewModel.closeSticky()
        screen.until("the window is gone") { screen.page(first) == null }
        screen.until("the stroke is stored") { storedStrokes(first) == listOf("last") }
        assertTrue(storedStrokes(documentId).isEmpty())
        assertEquals(listOf(first), storedNotes().map { it.stickyId })
        assertNull(viewModel.stickies.inkFlusher)

        // Back closes the note before anything else.
        openNote()
        screen.activity.onBackPressedDispatcher.onBackPressed()
        assertNull(state.openSticky)
        assertFalse(state.isLibraryOpen)

        // Name, colour and deleting, from the header.
        val second = openNote()
        screen.click("Sticky note options")
        screen.click("Blue")
        assertEquals(StickyColor.BLUE, state.openSticky!!.note.color)
        screen.click("Sticky note options")
        screen.click("Delete")
        screen.until("only the question is left") {
            screen.nodes("Delete this sticky note?").isNotEmpty() && screen.nodes("Rename").isEmpty()
        }
        assertNotNull("Nothing is deleted before the answer", state.openSticky)
        screen.click("Delete")
        assertNull(state.openSticky)
        screen.until("the note is deleted") { storedNotes().none { it.stickyId == second } }

        // Leaving the app saves what the view still holds.
        val third = openNote()
        hold(third, stroke("leaving", third))
        screen.controller.pause().stop()
        screen.until("the stroke is stored") { storedStrokes(third) == listOf("leaving") }
        assertEquals(third, state.openSticky!!.note.stickyId)
    }

    private fun openNote(): String {
        viewModel.onClipFramed(PaneId.MAIN, 0, PdfRect(40f, 60f, 300f, 200f))
        viewModel.clipToSticky()
        val id = state.openSticky!!.note.stickyId
        screen.until("the window shows") { state.openSticky!!.bounds != null && screen.page(id) != null }
        return id
    }

    /** A stroke that was just finished: the view reports it only after a pause. */
    private fun hold(stickyId: String, stroke: VectorStrokeRecord) {
        @Suppress("UNCHECKED_CAST")
        (screen.page(stickyId)!!.privateField("pendingAdded") as MutableList<VectorStrokeRecord>).add(stroke)
    }

    private fun stroke(id: String, documentId: String): VectorStrokeRecord {
        val samples = listOf(StrokeSample(10f, 10f), StrokeSample(60f, 60f))
        return VectorStrokeRecord(
            id, documentId, 0, StrokeStyle(DrawingTool.PEN, 0xFF000000.toInt(), 2f),
            VectorStrokeRecord.computeBoundingBox(samples, 2f), samples, 1L, 1L,
        )
    }
}

/** Where the window opens, for parts in awkward places. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], shadows = [FakePdfRenderer::class], qualifiers = "w1280dp-h800dp-mdpi")
class StickyWindowPlacementRobolectricTest {
    private val app = ApplicationProvider.getApplicationContext<Context>() as FlexNoteApplication
    private val viewModel = WorkspaceViewModel(app)
    private val state: WorkspaceUiState get() = viewModel.uiState.value

    @After
    fun tearDown() {
        viewModel.viewModelScope.cancel()
        app.resetStoredState()
    }

    @Test
    fun windowOpensInsideTheWorkspaceBesideThePart() {
        val screen = ComposeScreen()
        var part by mutableStateOf<FloatRect?>(null)
        screen.activity.setContent {
            val s by viewModel.uiState.collectAsState()
            Box(Modifier.fillMaxSize()) {
                StickyNoteWindow(s, viewModel, s.pagerTools(systemDark = false), IntSize(1280, 800), part)
            }
        }
        screen.until("the sample is open") { state.activeDocument != null && !state.isLoadingDocument }

        fun boundsFor(where: FloatRect?): FloatingWindowFractions {
            viewModel.closeSticky()
            part = where
            viewModel.onClipFramed(PaneId.MAIN, 0, PdfRect(40f, 60f, 300f, 200f))
            viewModel.clipToSticky()
            screen.until("the window is placed") { state.openSticky!!.bounds != null }
            return state.openSticky!!.bounds!!
        }

        fun assertInside(b: FloatingWindowFractions) {
            assertTrue("$b", b.left >= 0f && b.top >= 0f && b.left + b.width <= 1.0001f && b.top + b.height <= 1.0001f)
            assertEquals(400f / 1280f, b.width, 0.001f)
            assertEquals(480f / 800f, b.height, 0.001f)
        }

        val rightEdge = boundsFor(FloatRect(900f, 700f, 380f, 100f))
        assertInside(rightEdge)
        assertTrue("Left of the part: $rightEdge", (rightEdge.left + rightEdge.width) * 1280f <= 900f)

        val leftEdge = boundsFor(FloatRect(0f, 0f, 200f, 100f))
        assertInside(leftEdge)
        assertTrue("Right of the part: $leftEdge", leftEdge.left * 1280f >= 200f)

        assertInside(boundsFor(FloatRect(0f, 0f, 1280f, 800f)))

        // A part that is not on screen must not keep the note from opening.
        assertInside(boundsFor(null))
    }
}
