package com.spotnote

import android.content.Context
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import com.spotnote.core.domain.layout.FloatingWindowFractions
import com.spotnote.core.domain.layout.NotesPresentation
import com.spotnote.core.domain.model.PageTemplate
import com.spotnote.ui.reader.PdfInkPageView
import com.spotnote.ui.state.WorkspaceUiState
import com.spotnote.ui.state.WorkspaceViewModel
import com.spotnote.ui.theme.SpotnoteTheme
import com.spotnote.ui.workspace.WorkspaceSplitScreen
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import com.spotnote.ui.state.NotesMode
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Presentation of the notes: docked split or floating window. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], shadows = [FakePdfRenderer::class], qualifiers = "w777dp-h1164dp-xhdpi")
class FloatingNotesRobolectricTest {

    private val app = ApplicationProvider.getApplicationContext<Context>() as SpotnoteApplication
    private val viewModel = WorkspaceViewModel(app)
    private val state: WorkspaceUiState get() = viewModel.uiState.value

    @After
    fun tearDown() {
        viewModel.viewModelScope.cancel()
        app.resetStoredState()
    }

    private fun settle() = repeat(60) {
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(20))
        Thread.sleep(2)
    }

    private fun awaitUntil(condition: () -> Boolean) {
        val deadline = System.nanoTime() + 10_000_000_000L
        while (!condition()) {
            check(System.nanoTime() < deadline) { "Timed out" }
            shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(20))
            Thread.sleep(2)
        }
    }

    @Test
    fun presentationTogglesFallsBackWhenNarrowAndPersists() {
        awaitUntil { state.activeDocument != null && !state.isLoadingDocument }
        assertEquals(NotesPresentation.DOCKED, state.notesPresentation)

        viewModel.toggleSplitView()
        assertTrue(state.isNotesDocked)
        assertFalse(state.isNotesFloating)

        viewModel.toggleNotesPresentation()
        assertEquals(NotesPresentation.FLOATING, state.notesPresentation)
        assertTrue(state.isNotesFloating)
        assertFalse("The reader gets the whole workspace", state.isNotesDocked)

        // Closing hides the notes; reopening keeps the last presentation.
        viewModel.toggleSplitView()
        assertFalse(state.isNotesFloating)
        viewModel.toggleSplitView()
        assertTrue(state.isNotesFloating)

        viewModel.setWorkspaceWidthDp(500f)
        assertEquals("Narrow workspaces dock", NotesPresentation.DOCKED, state.effectiveNotesPresentation)
        assertTrue(state.isNotesDocked)
        assertEquals("The choice is remembered", NotesPresentation.FLOATING, state.notesPresentation)
        viewModel.setNotesPresentation(NotesPresentation.DOCKED)
        viewModel.setNotesPresentation(NotesPresentation.FLOATING)
        assertEquals("Floating is refused while narrow", NotesPresentation.DOCKED, state.notesPresentation)

        viewModel.setWorkspaceWidthDp(900f)
        viewModel.setNotesPresentation(NotesPresentation.FLOATING)
        val bounds = FloatingWindowFractions(0.1f, 0.2f, 0.3f, 0.4f)
        viewModel.setFloatingWindow(bounds)

        awaitUntil {
            runBlocking { withTimeout(10_000) { app.toolPreferencesRepository.load() } }
                .let { it.notesPresentation == NotesPresentation.FLOATING && it.floatingWindow == bounds }
        }
        viewModel.viewModelScope.cancel()
        val restarted = WorkspaceViewModel(app)
        awaitUntil { restarted.uiState.value.activeDocument != null && !restarted.uiState.value.isLoadingDocument }
        assertEquals(NotesPresentation.FLOATING, restarted.uiState.value.notesPresentation)
        assertEquals(bounds, restarted.uiState.value.floatingWindow)
        restarted.viewModelScope.cancel()
    }

    @Test
    fun eachTopBarButtonOpensItsOwnPresentationAndClosesIt() {
        awaitUntil { state.activeDocument != null && !state.isLoadingDocument }
        viewModel.setWorkspaceWidthDp(900f)
        viewModel.setNotesMode(NotesMode.CARDS)
        viewModel.toggleNotes(NotesPresentation.FLOATING)
        assertTrue(state.isSplitViewEnabled)
        assertEquals(NotesPresentation.FLOATING, state.effectiveNotesPresentation)
        // Quick notes show a notebook page, not the study cards.
        assertEquals(NotesMode.DOCUMENT, state.notesMode)
        // The other button switches the open notes over instead of closing them.
        viewModel.toggleNotes(NotesPresentation.DOCKED)
        assertTrue(state.isSplitViewEnabled)
        assertEquals(NotesPresentation.DOCKED, state.effectiveNotesPresentation)
        viewModel.toggleNotes(NotesPresentation.DOCKED)
        assertFalse(state.isSplitViewEnabled)
        // Too narrow to float: quick notes open docked, and a second press closes them.
        viewModel.setWorkspaceWidthDp(500f)
        viewModel.toggleNotes(NotesPresentation.FLOATING)
        assertTrue(state.isSplitViewEnabled)
        assertEquals(NotesPresentation.DOCKED, state.effectiveNotesPresentation)
        viewModel.toggleNotes(NotesPresentation.FLOATING)
        assertFalse(state.isSplitViewEnabled)
    }

    @Test
    fun floatingWindowHasItsOwnPageAndLeavesTheReaderWhole() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        activity.setContent {
            val s by viewModel.uiState.collectAsState()
            SpotnoteTheme { WorkspaceSplitScreen(s, viewModel, {}, {}) }
        }
        settle()
        fun pages() = activity.window.decorView.findPages()
        val alone = pages().size

        viewModel.toggleSplitView()
        viewModel.setNotesPresentation(NotesPresentation.FLOATING)
        settle()
        viewModel.createNoteDocument("Notes", PageTemplate.GRID)
        settle()
        assertTrue(state.isNotesFloating)
        assertEquals("Reader keeps its spread plus the window's page", alone + 1, pages().size)
        assertEquals(2, pages().map { it.documentIdForTest() }.distinct().size)

        viewModel.toggleNotesPresentation()
        settle()
        assertTrue(state.isNotesDocked)
        // Docked, the reader shows a single page next to the notes; floating it keeps its spread.
        assertEquals(alone, pages().size)

        viewModel.toggleSplitView()
        settle()
        assertEquals(alone, pages().size)
    }

    private fun PdfInkPageView.documentIdForTest(): Any? =
        PdfInkPageView::class.java.getDeclaredField("documentId").apply { isAccessible = true }.get(this)

    private fun View.findPages(): List<PdfInkPageView> = when (this) {
        is PdfInkPageView -> listOf(this)
        is ViewGroup -> (0 until childCount).flatMap { getChildAt(it).findPages() }
        else -> emptyList()
    }
}
