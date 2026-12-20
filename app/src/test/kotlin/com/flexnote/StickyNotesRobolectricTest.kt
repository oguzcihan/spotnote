package com.flexnote

import android.content.Context
import android.net.Uri
import android.os.Looper
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import com.flexnote.core.domain.model.DrawingTool
import com.flexnote.core.domain.model.PageTemplate
import com.flexnote.core.domain.model.PdfPoint
import com.flexnote.core.domain.model.PdfRect
import com.flexnote.core.domain.model.StickyColor
import com.flexnote.core.domain.model.StickyNote
import com.flexnote.core.domain.model.StrokeSample
import com.flexnote.core.domain.model.StrokeStyle
import com.flexnote.core.domain.model.VectorStrokeRecord
import com.flexnote.core.domain.text.TextSelection
import com.flexnote.core.pdf.NotebookPdfGenerator
import com.flexnote.ui.state.PaneId
import com.flexnote.ui.state.WorkspaceUiState
import com.flexnote.ui.state.WorkspaceViewModel
import com.tom_roush.pdfbox.pdmodel.PDDocument
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

/** Sticky notes through the real ViewModel, database and files. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], shadows = [FakePdfRenderer::class])
class StickyNotesRobolectricTest {

    private val app = ApplicationProvider.getApplicationContext<Context>() as FlexNoteApplication
    private lateinit var viewModel: WorkspaceViewModel
    private lateinit var sampleId: String
    private lateinit var pdf: String
    private val state: WorkspaceUiState get() = viewModel.uiState.value

    @Before
    fun setUp() {
        viewModel = WorkspaceViewModel(app)
        awaitUntil { state.activeDocument != null && !state.isLoadingDocument }
        sampleId = state.activeDocument!!.documentId
        pdf = openPdf("Physics")
    }

    @After
    fun tearDown() {
        viewModel.viewModelScope.cancel()
        app.resetStoredState()
    }

    @Test
    fun clipOffersAChoiceAndCreatesNothingYet() {
        viewModel.onClipFramed(PaneId.MAIN, 0, PART)
        assertEquals(PART, state.main.pendingClip!!.rectPt)
        settle()
        assertTrue(state.noteBlocks.isEmpty() && storedNotes(pdf).isEmpty())

        viewModel.dismissClip()
        assertNull(state.main.pendingClip)
        settle()
        assertTrue(state.noteBlocks.isEmpty() && storedNotes(pdf).isEmpty())
    }

    @Test
    fun turningThePageOrChangingTheToolDismissesTheChoice() {
        viewModel.onClipFramed(PaneId.MAIN, 0, PART)
        viewModel.main.onPageChanged(1)
        assertNull(state.main.pendingClip)

        viewModel.onClipFramed(PaneId.MAIN, 1, PART)
        viewModel.setActiveTool(DrawingTool.HIGHLIGHTER)
        assertNull(state.main.pendingClip)
    }

    @Test
    fun clipToStickyOpensItWithThePen() {
        viewModel.setActiveTool(DrawingTool.EXCERPT_SELECT)
        val note = newSticky(page = 0)
        assertEquals(PART, note.partRect)
        assertEquals(pdf, note.documentId)
        assertEquals(DrawingTool.PEN, state.activeTool)
        assertNull(state.main.pendingClip)
        awaitUntil { storedNotes(pdf).map { it.stickyId } == listOf(note.stickyId) }
    }

    @Test
    fun scannedPartGetsThePageName() {
        newSticky(page = 1)
        settle()
        assertEquals("Sticky · p. 2", state.openSticky!!.note.title)
        assertNull(state.statusMessage)
    }

    @Test
    fun printedTextNamesTheClip() {
        viewModel.openDocument(sampleId)
        awaitUntil { state.activeDocument?.documentId == sampleId && !state.isLoadingDocument }
        val note = newSticky(page = 0, part = PdfRect(0f, 0f, 595f, 842f))
        awaitUntil { state.openSticky!!.note.title != "Sticky · p. 1" }
        assertEquals("1. Low-Latency Digital Ink Architecture", state.openSticky!!.note.title)
        awaitUntil { storedNotes(sampleId).singleOrNull()?.title == state.openSticky!!.note.title }
        assertEquals(note.stickyId, state.openSticky!!.note.stickyId)
    }

    @Test
    fun selectedTextNamesTheSticky() {
        val lines = listOf(PdfRect(20f, 30f, 200f, 44f), PdfRect(10f, 46f, 120f, 60f))
        viewModel.main.onTextSelected(0, TextSelection("Part 2 Reading", lines))
        viewModel.selectionToSticky()
        assertEquals("Part 2 Reading", state.openSticky!!.note.title)
        assertEquals(PdfRect(10f, 30f, 200f, 60f), state.openSticky!!.note.partRect)
        assertNull(state.main.textSelection)
    }

    @Test
    fun inkReachesOnlyTheSticky() {
        val id = newSticky().stickyId
        viewModel.stickies.onStrokesEdited(id, emptyList(), listOf(stroke("s", id)))
        assertEquals(listOf("s"), state.openSticky!!.strokes.map { it.strokeId })
        assertTrue(state.main.pageStrokesMap[0].isNullOrEmpty())
        awaitUntil { storedStrokes(id) == listOf("s") }
        assertTrue(storedStrokes(pdf).isEmpty())
    }

    @Test
    fun undoFollowsTheStickyThenThePage() {
        val id = newSticky().stickyId
        viewModel.main.onStrokesEdited(0, emptyList(), listOf(stroke("page", pdf)))
        viewModel.stickies.onStrokesEdited(id, emptyList(), listOf(stroke("s", id)))

        viewModel.focusSticky()
        awaitUntil { state.undoRedoState.canUndo }
        viewModel.undo()
        assertTrue(state.openSticky!!.strokes.isEmpty())
        assertEquals(1, state.main.pageStrokesMap[0]!!.size)
        viewModel.redo()
        assertEquals(1, state.openSticky!!.strokes.size)

        viewModel.focusPane(PaneId.MAIN)
        viewModel.undo()
        assertEquals(0, state.main.pageStrokesMap[0]!!.size)
        assertEquals(1, state.openSticky!!.strokes.size)
    }

    @Test
    fun writingInTheStickyKeepsAHandFromTurningPages() {
        newSticky()
        viewModel.stickies.setStylusEngaged(true)
        assertTrue(state.isStylusEngaged)
        viewModel.closeSticky()
        assertFalse(state.isStylusEngaged)
    }

    @Test
    fun closingFlushesTheLastStrokeAndKeepsTheNote() {
        val id = newSticky().stickyId
        viewModel.stickies.inkFlusher = { viewModel.stickies.onStrokesEdited(id, emptyList(), listOf(stroke("last", id))) }
        viewModel.closeSticky()
        assertNull(state.openSticky)
        awaitUntil { storedStrokes(id) == listOf("last") }
        settle()
        assertEquals(listOf(id), storedNotes(pdf).map { it.stickyId })
    }

    @Test
    fun blankNewStickyIsDiscardedOnClose() {
        newSticky()
        awaitUntil { storedNotes(pdf).size == 1 }
        viewModel.closeSticky()
        awaitUntil { storedNotes(pdf).isEmpty() && state.stickyNotes.isEmpty() }
    }

    @Test
    fun olderStickyErasedBlankIsKept() {
        val id = newSticky().stickyId
        val ink = stroke("s", id)
        viewModel.stickies.onStrokesEdited(id, emptyList(), listOf(ink))
        viewModel.closeSticky()

        open(id)
        assertEquals(listOf("s"), state.openSticky!!.strokes.map { it.strokeId })
        viewModel.stickies.onStrokesEdited(id, listOf(ink), emptyList())
        viewModel.closeSticky()
        awaitUntil { storedStrokes(id).isEmpty() }
        settle()
        assertEquals(listOf(id), storedNotes(pdf).map { it.stickyId })
    }

    @Test
    fun openingAnotherStickyReplacesTheFirst() {
        val first = writtenSticky("a")
        val second = writtenSticky("b")
        assertEquals(second, state.openSticky!!.note.stickyId)
        open(first)
        assertEquals(listOf("a"), state.openSticky!!.strokes.map { it.strokeId })
        assertEquals(2, storedNotes(pdf).size)
    }

    @Test
    fun turningThePageKeepsItOpen() {
        val id = newSticky().stickyId
        viewModel.main.onPageChanged(1)
        assertEquals(id, state.openSticky!!.note.stickyId)

        viewModel.goToStickyPart()
        assertEquals(0, state.main.pageFocusRequest!!.pageIndex)
        assertEquals(PART, state.main.pageFocusRequest!!.rectPt)
        assertFalse(state.main.pageFocusRequest!!.zoomToRect)
    }

    @Test
    fun switchingDocumentOrLibraryClosesIt() {
        val id = writtenSticky("a")
        viewModel.openLibrary()
        assertNull(state.openSticky)

        viewModel.openDocument(pdf)
        open(id)
        viewModel.openDocument(sampleId)
        awaitUntil { state.activeDocument?.documentId == sampleId && !state.isLoadingDocument }
        assertNull(state.openSticky)
        awaitUntil { state.stickyNotes.isEmpty() }
        assertEquals(listOf("a"), storedStrokes(id))
    }

    @Test
    fun deletingTheDocumentWhileOpenLeavesNoInk() {
        val id = writtenSticky("a")
        awaitUntil { storedStrokes(id).isNotEmpty() }
        viewModel.deleteDocument(pdf)
        assertNull(state.openSticky)
        viewModel.stickies.onStrokesEdited(id, emptyList(), listOf(stroke("late", id)))
        awaitUntil { storedNotes(pdf).isEmpty() }
        settle()
        assertTrue(storedStrokes(id).isEmpty())
    }

    @Test
    fun deletingTheStickyRemovesItsInk() {
        val id = writtenSticky("a")
        viewModel.stickies.delete()
        assertNull(state.openSticky)
        viewModel.stickies.onStrokesEdited(id, emptyList(), listOf(stroke("late", id)))
        awaitUntil { storedNotes(pdf).isEmpty() && storedStrokes(id).isEmpty() }
        settle()
        assertTrue(storedStrokes(id).isEmpty() && state.stickyNotes.isEmpty())
    }

    @Test
    fun nameAndColourAreStoredAndABlankNameIsRefused() {
        newSticky()
        viewModel.stickies.rename("  Exercise 3 ")
        viewModel.stickies.rename("   ")
        viewModel.stickies.setColor(StickyColor.BLUE)
        assertEquals("Exercise 3", state.openSticky!!.note.title)
        awaitUntil { storedNotes(pdf).singleOrNull()?.let { it.title == "Exercise 3" && it.color == StickyColor.BLUE } == true }
    }

    @Test
    fun lowInkGrowsThePaper() {
        val id = newSticky().stickyId
        viewModel.stickies.onStrokesEdited(id, emptyList(), listOf(stroke("low", id, bottom = 499f)))
        assertEquals(560f, state.openSticky!!.note.paperHeightPt, 0f)
        viewModel.stickies.undo()
        assertEquals(560f, state.openSticky!!.note.paperHeightPt, 0f)
        awaitUntil { storedNotes(pdf).singleOrNull()?.paperHeightPt == 560f }
    }

    @Test
    fun undoTakesTheStrokeTheViewStillHolds() {
        val id = writtenSticky("a")
        viewModel.stickies.inkFlusher = {
            viewModel.stickies.inkFlusher = null
            viewModel.stickies.onStrokesEdited(id, emptyList(), listOf(stroke("b", id)))
        }
        viewModel.undo()
        assertEquals(listOf("a"), state.openSticky!!.strokes.map { it.strokeId })
        viewModel.redo()
        assertEquals(setOf("a", "b"), state.openSticky!!.strokes.map { it.strokeId }.toSet())
    }

    @Test
    fun paperIsNeverShorterThanItsInk() {
        val note = StickyNote("low", pdf, 0, PART, "Low", createdAtEpochMs = 1L)
        runBlocking {
            app.stickyNoteRepository.upsert(note)
            app.strokeRepository.replaceStrokes(emptyList(), listOf(stroke("s", "low", bottom = 699f)))
        }
        open("low")
        // 700 pt of ink and 60 pt of margin, in steps of 200 pt from 360.
        assertEquals(760f, state.openSticky!!.note.paperHeightPt, 0f)
    }

    @Test
    fun movedMarkerIsRemembered() {
        val id = writtenSticky("a")
        viewModel.moveStickyMarker(id, PdfPoint(30f, 40f))
        assertEquals(PdfPoint(30f, 40f), state.openSticky!!.note.markerAt)
        assertEquals(PART, state.openSticky!!.note.partRect)
        awaitUntil { storedNotes(pdf).singleOrNull()?.markerAt == PdfPoint(30f, 40f) }
    }

    @Test
    fun exportCarriesTheStickyNotes() {
        val id = newSticky().stickyId
        // Still held back by the ink view when the export starts.
        viewModel.stickies.inkFlusher = {
            viewModel.stickies.inkFlusher = null
            viewModel.stickies.onStrokesEdited(id, emptyList(), listOf(stroke("late", id)))
        }
        val file = File(app.cacheDir, "sent.pdf").apply { writeBytes(ByteArray(0)) }
        viewModel.exportFlattenedPdf(Uri.fromFile(file))
        awaitUntil { !state.isExporting }
        assertEquals("Exported annotated PDF", state.statusMessage)
        val source = File(Uri.parse(state.activeDocument!!.uriString).path!!)
        val pages = PDDocument.load(source).use { it.numberOfPages }
        PDDocument.load(file).use { assertEquals(pages + 1, it.numberOfPages) }
    }

    @Test
    fun lassoEditsStayInTheSticky() {
        val id = writtenSticky("a")
        viewModel.stickies.onLassoSelected(setOf("a"))
        viewModel.stickies.recolorLasso(0xFFDC2626.toInt())
        assertEquals(0xFFDC2626.toInt(), state.openSticky!!.strokes.single().style.colorArgb)
        viewModel.stickies.duplicateLasso()
        assertEquals(2, state.openSticky!!.strokes.size)
        assertFalse("a" in state.openSticky!!.lassoStrokeIds)
        viewModel.stickies.deleteLasso()
        assertEquals(listOf("a"), state.openSticky!!.strokes.map { it.strokeId })
        assertTrue(state.openSticky!!.lassoStrokeIds.isEmpty())
    }

    @Test
    fun windowSizeIsRemembered() {
        viewModel.setStickySize(500f, 600f)
        awaitUntil { runBlocking { app.toolPreferencesRepository.load() }.stickyHeightDp == 600f }
        viewModel.viewModelScope.cancel()
        viewModel = WorkspaceViewModel(app)
        awaitUntil { state.activeDocument != null && !state.isLoadingDocument }
        assertEquals(500f, state.stickyWidthDp, 0f)
        assertEquals(600f, state.stickyHeightDp, 0f)

        viewModel.setStickySize(10f, 10f)
        assertEquals(280f, state.stickyWidthDp, 0f)
        assertEquals(320f, state.stickyHeightDp, 0f)
    }

    @Test
    fun clipInTheNotesPaneStillMakesACard() {
        viewModel.toggleSplitView()
        viewModel.createNoteDocument("Physics notes", PageTemplate.LINED)
        awaitUntil { state.isNoteDocumentVisible && !state.isLoadingDocument }
        viewModel.onClipFramed(PaneId.NOTES, 0, PART)
        assertNull(state.notes.pendingClip)
        assertEquals("Added to Cards", state.statusMessage)
    }

    @Test
    fun clipToCardsUsesTheCards() {
        viewModel.onClipFramed(PaneId.MAIN, 0, PART)
        viewModel.clipToCards()
        assertNull(state.main.pendingClip)
        assertNull(state.openSticky)
        assertTrue(state.isSplitViewEnabled)
    }

    private fun newSticky(page: Int = 0, part: PdfRect = PART): StickyNote {
        viewModel.onClipFramed(PaneId.MAIN, page, part)
        viewModel.clipToSticky()
        assertNotNull(state.openSticky)
        return state.openSticky!!.note
    }

    private fun writtenSticky(strokeId: String): String {
        val id = newSticky().stickyId
        viewModel.stickies.onStrokesEdited(id, emptyList(), listOf(stroke(strokeId, id)))
        return id
    }

    private fun open(id: String) {
        awaitUntil { !state.isLoadingDocument && state.stickyNotes.any { it.stickyId == id } }
        viewModel.openSticky(id, goToPart = false)
        awaitUntil { state.openSticky?.note?.stickyId == id }
    }

    private fun openPdf(name: String): String {
        val file = File(app.filesDir, "$name.pdf")
        runBlocking { NotebookPdfGenerator(app).create(file, PageTemplate.BLANK, pageCount = 2) }
        val uri = Uri.fromFile(file)
        viewModel.openSafDocument(uri)
        val id = app.safDocumentManager.deriveDocumentId(uri)
        awaitUntil { state.activeDocument?.documentId == id && !state.isLoadingDocument }
        return id
    }

    private fun storedStrokes(id: String): List<String> =
        runBlocking { app.strokeRepository.getAllDocumentStrokes(id).map { it.strokeId } }

    private fun storedNotes(documentId: String): List<StickyNote> =
        runBlocking { app.stickyNoteRepository.observe(documentId).first() }

    private fun settle() = repeat(30) {
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(50))
        Thread.sleep(5)
    }

    private fun awaitUntil(condition: () -> Boolean) {
        val deadline = System.nanoTime() + 10_000_000_000L
        while (!condition()) {
            check(System.nanoTime() < deadline) { "Timed out: sticky=${state.openSticky} notes=${state.stickyNotes} status=${state.statusMessage}" }
            shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(20))
            Thread.sleep(2)
        }
    }

    private fun stroke(id: String, documentId: String, bottom: Float = 60f): VectorStrokeRecord {
        val samples = listOf(StrokeSample(10f, 10f), StrokeSample(60f, bottom))
        return VectorStrokeRecord(
            id, documentId, 0, StrokeStyle(DrawingTool.PEN, 0xFF000000.toInt(), 2f),
            VectorStrokeRecord.computeBoundingBox(samples, 2f), samples, 1L, 1L,
        )
    }

    private companion object {
        val PART = PdfRect(40f, 60f, 300f, 200f)
    }
}
