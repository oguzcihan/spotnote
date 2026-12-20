package com.spotnote

import android.content.Context
import android.graphics.Point
import android.net.Uri
import android.os.Looper
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import com.spotnote.core.data.preferences.ThemeMode
import com.spotnote.core.data.preferences.ToolPreferences
import com.spotnote.core.domain.input.PenType
import com.spotnote.core.domain.layout.SplitSide
import com.spotnote.core.domain.model.DrawingTool
import com.spotnote.core.domain.model.LibraryFilter
import com.spotnote.core.domain.model.LibrarySort
import com.spotnote.core.domain.model.LibraryViewPrefs
import com.spotnote.core.domain.model.PageTemplate
import com.spotnote.core.domain.model.StrokeSample
import com.spotnote.core.domain.model.StrokeStyle
import com.spotnote.core.domain.model.VectorStrokeRecord
import com.spotnote.core.pdf.NotebookPdfGenerator
import com.spotnote.ui.state.NotesMode
import com.spotnote.ui.state.PaneId
import com.spotnote.ui.state.WorkspaceUiState
import com.spotnote.ui.state.WorkspaceViewModel
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import java.io.File

/** Drives the real ViewModel, database and files with a document open in each pane. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], shadows = [FakePdfRenderer::class])
class DocumentPanesRobolectricTest {

    private val app = ApplicationProvider.getApplicationContext<Context>() as SpotnoteApplication
    private lateinit var viewModel: WorkspaceViewModel
    private val state: WorkspaceUiState get() = viewModel.uiState.value

    @Before
    fun setUp() {
        viewModel = WorkspaceViewModel(app)
        awaitUntil { state.activeDocument != null && !state.isLoadingDocument }
        openPdf("Physics")
    }

    @After
    fun tearDown() {
        viewModel.viewModelScope.cancel()
        app.resetStoredState()
    }

    @Test
    fun strokesReachOnlyTheDocumentOfTheirPane() {
        val (pdf, note) = createNote()

        viewModel.main.onStrokesEdited(0, emptyList(), listOf(stroke("on-pdf", pdf)))
        viewModel.notes.onStrokesEdited(0, emptyList(), listOf(stroke("on-note", note)))

        assertEquals(listOf("on-pdf"), state.main.pageStrokesMap[0]!!.map { it.strokeId })
        assertEquals(listOf("on-note"), state.notes.pageStrokesMap[0]!!.map { it.strokeId })
        awaitUntil { storedStrokes(pdf) == listOf("on-pdf") && storedStrokes(note) == listOf("on-note") }
    }

    @Test
    fun undoFollowsThePaneTouchedLast() {
        val (pdf, note) = createNote()
        viewModel.main.onStrokesEdited(0, emptyList(), listOf(stroke("on-pdf", pdf)))
        viewModel.notes.onStrokesEdited(0, emptyList(), listOf(stroke("on-note", note)))

        viewModel.focusPane(PaneId.MAIN)
        awaitUntil { state.undoRedoState.canUndo }
        viewModel.undo()
        assertEquals(0, state.main.pageStrokesMap[0]!!.size)
        assertEquals(1, state.notes.pageStrokesMap[0]!!.size)

        viewModel.focusPane(PaneId.NOTES)
        viewModel.undo()
        assertEquals(0, state.notes.pageStrokesMap[0]!!.size)
        viewModel.redo()
        assertEquals(1, state.notes.pageStrokesMap[0]!!.size)
        assertEquals(0, state.main.pageStrokesMap[0]!!.size)
    }

    @Test
    fun hidingTheNoteDocumentReturnsTheToolbarToTheMainPane() {
        createNote()
        assertEquals(PaneId.NOTES, state.focusedPane)
        viewModel.setNotesMode(NotesMode.CARDS)
        assertEquals(PaneId.MAIN, state.focusedPane)
        viewModel.setNotesMode(NotesMode.DOCUMENT)
        viewModel.toggleSplitView()
        assertEquals(PaneId.MAIN, state.focusedPane)
    }

    @Test
    fun pagesAndBookmarksAreIndependent() {
        val (pdf, note) = createNote()
        viewModel.notes.onPageChanged(3)
        viewModel.toggleBookmark()
        awaitUntil { state.notes.bookmarkedPages == listOf(3) }
        assertEquals(0, state.main.currentPageIndex)
        assertEquals(emptyList<Int>(), state.main.bookmarkedPages)
        awaitUntil { runBlocking { app.documentRepository.getDocument(note)!!.lastPageIndex == 3 } }
        assertEquals(0, runBlocking { app.documentRepository.getDocument(pdf)!!.lastPageIndex })
    }

    @Test
    fun addingAPageGrowsTheNoteDocumentOnly() {
        createNote()
        val before = state.notes.document!!.pageCount
        val mainBefore = state.main.document!!.pageCount
        viewModel.addNotebookPage(PaneId.NOTES)
        awaitUntil { state.notes.document!!.pageCount == before + 1 }
        assertEquals(mainBefore, state.main.document!!.pageCount)
    }

    @Test
    fun noteDocumentFollowsItsPdfAndReturnsAfterARestart() {
        val (pdf, note) = createNote()
        // Written last, so it is the most recently updated document.
        viewModel.notes.onPageChanged(2)

        val other = openPdf("Chemistry")
        awaitUntil { state.notes.document == null }
        assertNull(state.main.document!!.noteDocumentId)

        viewModel.openDocument(pdf)
        awaitUntil { state.notes.document?.documentId == note }
        assertNotEquals(other, state.activeDocument!!.documentId)
        awaitUntil { runBlocking { app.toolPreferencesRepository.load().activeDocumentId == pdf } }

        viewModel = WorkspaceViewModel(app)
        awaitUntil { state.notes.document != null }
        assertEquals(pdf, state.activeDocument!!.documentId)
        assertEquals(note, state.notes.document!!.documentId)
        assertTrue(state.isNoteDocumentVisible)
        assertEquals(2, state.notes.currentPageIndex)
    }

    @Test
    fun openingTheNoteDocumentAsATabClosesItInTheNotesPane() {
        val (pdf, note) = createNote()
        viewModel.openDocument(note)
        awaitUntil { state.activeDocument?.documentId == note && !state.isLoadingDocument }
        assertNull(state.notes.document)

        viewModel.attachNoteDocument(note)
        settle()
        assertNull("A document must not become its own note", state.notes.document)

        viewModel.openDocument(pdf)
        awaitUntil { state.notes.document?.documentId == note }
    }

    @Test
    fun deletingTheNoteDocumentClosesThePaneAndTheLink() {
        val (pdf, note) = createNote()
        val file = File(Uri.parse(state.notes.document!!.uriString).path!!)
        viewModel.deleteDocument(note)
        awaitUntil { state.notes.document == null && state.main.document!!.noteDocumentId == null && !file.exists() }
        assertEquals(pdf, state.activeDocument!!.documentId)
        assertFalse(state.isNoteDocumentVisible)
    }

    @Test
    fun detachingKeepsTheNotebookInTheLibrary() {
        val (pdf, note) = createNote()
        viewModel.detachNoteDocument()
        awaitUntil { state.notes.document == null && state.main.document!!.noteDocumentId == null }
        assertNull(runBlocking { app.documentRepository.getDocument(pdf)!!.noteDocumentId })

        viewModel.attachNoteDocument(note)
        awaitUntil { state.notes.document?.documentId == note }
        assertEquals(note, runBlocking { app.documentRepository.getDocument(pdf)!!.noteDocumentId })
    }

    @Test
    fun closingTheLastTabClosesTheNoteDocumentToo() {
        createNote()
        state.openTabIds.forEach(viewModel::closeTab)
        awaitUntil { state.isLibraryOpen && state.activeDocument == null && state.notes.document == null }
    }

    @Test
    fun droppingATabOpensThatPdfOnTheChosenSide() {
        val physics = state.activeDocument!!.documentId
        val chemistry = openPdf("Chemistry")

        viewModel.dropTab(physics, SplitSide.BOTTOM)
        awaitUntil { state.isNoteDocumentVisible && !state.isLoadingDocument }
        assertEquals(chemistry, state.main.document!!.documentId)
        assertEquals(physics, state.notes.document!!.documentId)
        assertEquals(SplitSide.BOTTOM, state.splitSide)

        // Moving the second document keeps both open and only changes the side.
        viewModel.dropTab(physics, SplitSide.LEFT)
        settle()
        assertEquals(SplitSide.LEFT, state.splitSide)
        assertEquals(physics, state.notes.document!!.documentId)
        assertEquals(setOf(physics, chemistry), setOf(physics, chemistry) intersect state.openTabIds.toSet())
    }

    @Test
    fun droppingTheMainTabMovesTheMainDocumentToThatSide() {
        val (pdf, note) = createNote()
        viewModel.dropTab(pdf, SplitSide.TOP)
        settle()
        assertEquals("The note document takes the other half", SplitSide.BOTTOM, state.splitSide)
        assertEquals(pdf, state.main.document!!.documentId)
        assertEquals(note, state.notes.document!!.documentId)
        awaitUntil { runBlocking { app.toolPreferencesRepository.load().splitSide == SplitSide.BOTTOM } }
    }

    @Test
    fun everyPenKeepsItsOwnLookAndSurvivesARestart() {
        val first = state.activePen
        viewModel.addPen(PenType.PREMIUM)
        val premium = state.activePen.id
        viewModel.setToolColor(0xFF15803D.toInt())
        viewModel.setToolSize(5f)
        viewModel.setPremiumPen(state.activePen.premium.copy(nibAngleDegrees = 90f))
        assertEquals(DrawingTool.PREMIUM_PEN, state.activeStrokeStyle.tool)
        assertEquals(first, state.pens.first { it.id == first.id })

        // Coloring a shape leaves the pens alone.
        viewModel.setActiveTool(DrawingTool.SHAPE)
        viewModel.setToolColor(0xFF7C3AED.toInt())
        assertEquals(0xFF15803D.toInt(), state.activePen.colorArgb)

        viewModel.selectPen(first.id)
        assertEquals(DrawingTool.PEN, state.activeStrokeStyle.tool)
        assertEquals(first.colorArgb, state.activeStrokeStyle.colorArgb)
        viewModel.selectPen(premium)

        val pens = state.pens
        awaitUntil { runBlocking { app.toolPreferencesRepository.load() }.let { it.pens == pens && it.activePenId == premium } }
        viewModel = WorkspaceViewModel(app)
        awaitUntil { state.activeDocument != null && !state.isLoadingDocument }
        assertEquals(pens, state.pens)
        assertEquals(premium, state.activePen.id)

        viewModel.removePen(premium)
        assertTrue(state.pens.none { it.id == premium })
        state.pens.forEach { viewModel.removePen(it.id) }
        assertEquals("The last pen stays", 1, state.pens.size)
        assertEquals(state.pens.single(), state.activePen)
    }

    /** Opens the split and creates the note document; returns the ids of both documents. */
    @Test
    fun theChosenThemeSurvivesARestart() {
        assertEquals(ThemeMode.SYSTEM, state.themeMode)
        viewModel.setThemeMode(ThemeMode.DARK)
        assertEquals(ThemeMode.DARK, state.themeMode)
        val restarted = WorkspaceViewModel(app)
        assertEquals(ThemeMode.DARK, restarted.uiState.value.themeMode)
        restarted.viewModelScope.cancel()
    }

    @Test
    fun searchingAPageNumberOpensThatPageOfThePaneInUse() {
        createNote()
        viewModel.focusPane(PaneId.MAIN)
        viewModel.openSearch()
        viewModel.main.setSearchQuery("page 4")
        assertEquals(3, state.main.search!!.pageJumpIndex)
        assertTrue(viewModel.main.goToSearchedPage())
        assertEquals(3, state.main.pageFocusRequest!!.pageIndex)
        assertNull(state.notes.pageFocusRequest)

        // The fake document has five pages.
        viewModel.main.setSearchQuery("9")
        assertEquals(9, state.main.search!!.pageNumber)
        assertNull(state.main.search!!.pageJumpIndex)
        assertFalse(viewModel.main.goToSearchedPage())

        viewModel.main.setSearchQuery("velocity")
        assertNull(state.main.search!!.pageNumber)
        assertFalse(viewModel.main.goToSearchedPage())
    }

    @Test
    fun revealAllAndHideAllAreViewingStateNotEdits() {
        val pdf = state.main.document!!.documentId
        viewModel.main.onStrokesEdited(0, emptyList(), listOf(tape("t1", pdf, 40f), tape("t2", pdf, 10f)))
        settle()
        viewModel.undo()
        assertEquals(0, state.main.pageStrokesMap[0]!!.size)
        viewModel.redo()
        assertTrue(state.undoRedoState.canUndo)
        assertFalse(state.undoRedoState.canRedo)

        viewModel.revealAllTapes()
        assertEquals(setOf("t1", "t2"), state.main.revealedTapeIds.toSet())
        viewModel.hideAllTapes()
        assertTrue(state.main.revealedTapeIds.isEmpty())
        // Neither action touched the history: the next undo still removes the tapes themselves.
        assertFalse(state.undoRedoState.canRedo)
        viewModel.undo()
        assertEquals(0, state.main.pageStrokesMap[0]!!.size)
    }

    @Test
    fun noTapesGivesAStatusMessageAndNoStudyMode() {
        viewModel.startTapeStudy()
        assertEquals("No tapes in this document", state.statusMessage)
        assertFalse(state.main.isTapeStudyActive)
    }

    @Test
    fun studyModeStepsInReadingOrderAndExitCoversEverything() {
        val pdf = state.main.document!!.documentId
        viewModel.main.onStrokesEdited(0, emptyList(), listOf(tape("low", pdf, 40f), tape("high", pdf, 10f)))
        viewModel.revealAllTapes()

        viewModel.startTapeStudy()
        assertTrue(state.main.isTapeStudyActive)
        assertTrue(state.main.revealedTapeIds.isEmpty())

        viewModel.main.revealNextTape()
        assertEquals(listOf("high"), state.main.revealedTapeIds)
        assertEquals(1 to 2, viewModel.main.tapeCounter(state.main))
        viewModel.main.toggleTape("low")
        assertEquals(2 to 2, viewModel.main.tapeCounter(state.main))
        viewModel.main.hideLastTape()
        assertEquals(listOf("high"), state.main.revealedTapeIds)

        viewModel.main.exitTapeStudy()
        assertFalse(state.main.isTapeStudyActive)
        assertTrue(state.main.revealedTapeIds.isEmpty())
    }

    @Test
    fun tapeActionsActInTheFocusedPane() {
        val (pdf, note) = createNote()
        viewModel.main.onStrokesEdited(0, emptyList(), listOf(tape("on-pdf", pdf, 10f)))
        viewModel.notes.onStrokesEdited(0, emptyList(), listOf(tape("on-note", note, 10f)))

        viewModel.focusPane(PaneId.NOTES)
        viewModel.revealAllTapes()
        assertEquals(listOf("on-note"), state.notes.revealedTapeIds)
        assertTrue(state.main.revealedTapeIds.isEmpty())
    }

    private fun tape(id: String, documentId: String, topPt: Float): VectorStrokeRecord {
        val samples = listOf(StrokeSample(10f, topPt), StrokeSample(90f, topPt))
        return VectorStrokeRecord(
            strokeId = id,
            documentId = documentId,
            pageIndex = 0,
            style = StrokeStyle(DrawingTool.MASK, WorkspaceUiState.MASK_COLOR_ARGB, WorkspaceUiState.MASK_SIZE_PT),
            boundingBoxPt = VectorStrokeRecord.computeBoundingBox(samples, WorkspaceUiState.MASK_SIZE_PT),
            samples = samples,
            createdAtEpochMs = 1L,
            zIndex = 1L,
        )
    }

    private fun createNote(): Pair<String, String> {
        viewModel.toggleSplitView()
        viewModel.createNoteDocument("Physics notes", PageTemplate.LINED)
        awaitUntil { state.isNoteDocumentVisible && !state.isLoadingDocument }
        return state.main.document!!.documentId to state.notes.document!!.documentId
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

    private fun storedStrokes(documentId: String): List<String> =
        runBlocking { app.strokeRepository.getAllDocumentStrokes(documentId).map { it.strokeId } }

    private fun settle() = repeat(30) {
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(50))
        Thread.sleep(5)
    }

    /** Runs the main looper while background dispatchers do their work. */
    @Test
    fun favouriteTogglesAndLibraryPrefsReachState() {
        val id = state.activeDocument!!.documentId
        assertFalse(state.documents.first { it.documentId == id }.isFavorite)

        viewModel.toggleFavorite(id)
        awaitUntil { state.documents.first { it.documentId == id }.isFavorite }
        viewModel.setFavorites(listOf(id), false)
        awaitUntil { !state.documents.first { it.documentId == id }.isFavorite }

        viewModel.setLibraryFilter(LibraryFilter.FAVORITES)
        viewModel.setLibrarySort(LibrarySort.SIZE)
        viewModel.setLibraryListMode(true)
        awaitUntil { state.libraryPrefs == LibraryViewPrefs(LibrarySort.SIZE, LibraryFilter.FAVORITES, true) }
        viewModel.setLibraryFilter(LibraryFilter.ALL)
        viewModel.setLibrarySort(LibrarySort.RECENT)
        viewModel.setLibraryListMode(false)
        awaitUntil { state.libraryPrefs == LibraryViewPrefs() }
    }

    private fun awaitUntil(condition: () -> Boolean) {
        val deadline = System.nanoTime() + 10_000_000_000L
        while (!condition()) {
            check(System.nanoTime() < deadline) {
                "Timed out: main=${state.main.document} notes=${state.notes.document} status=${state.statusMessage}"
            }
            shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(20))
            Thread.sleep(2)
        }
    }

    private fun stroke(id: String, documentId: String): VectorStrokeRecord {
        val samples = listOf(StrokeSample(10f, 10f), StrokeSample(60f, 60f))
        return VectorStrokeRecord(
            strokeId = id,
            documentId = documentId,
            pageIndex = 0,
            style = StrokeStyle(DrawingTool.PEN, 0xFF000000.toInt(), 2f),
            boundingBoxPt = VectorStrokeRecord.computeBoundingBox(samples, 2f),
            samples = samples,
            createdAtEpochMs = 1L,
            zIndex = 1L,
        )
    }
}

/** The stores are singletons that outlive the application Robolectric creates for each test. */
internal fun SpotnoteApplication.resetStoredState() {
    applicationScope.cancel()
    runBlocking { kotlinx.coroutines.withTimeout(10_000) { toolPreferencesRepository.save(ToolPreferences()) } }
    appearancePreferences.themeMode = ThemeMode.SYSTEM
    val database = Class.forName("com.spotnote.core.data.db.SpotnoteDatabase")
    val instance = database.getDeclaredField("instance").apply { isAccessible = true }
    database.getMethod("close").invoke(instance.get(null))
    instance.set(null, null)
}

/** Robolectric has no PDF rasterizer: every file opens as [PAGES] blank A4 pages. */
@Implements(android.graphics.pdf.PdfRenderer::class)
class FakePdfRenderer {
    companion object {
        private const val PAGES = 5

        @Implementation @JvmStatic
        fun nativeCreate(fd: Int, size: Long): Long = 1L

        @Implementation @JvmStatic
        fun nativeGetPageCount(document: Long): Int = PAGES

        @Implementation @JvmStatic
        fun nativeOpenPageAndGetSize(document: Long, pageIndex: Int, outSize: Point): Long {
            outSize.set(595, 842)
            return pageIndex + 1L
        }
    }
}
