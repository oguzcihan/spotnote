package com.spotnote

import android.content.Context
import androidx.activity.compose.setContent
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import com.spotnote.core.domain.model.PageTemplate
import com.spotnote.core.domain.model.PdfRect
import com.spotnote.core.domain.model.StickyNote
import com.spotnote.ui.state.PaneId
import com.spotnote.ui.state.SidePanelTab
import com.spotnote.ui.state.WorkspaceUiState
import com.spotnote.ui.state.WorkspaceViewModel
import com.spotnote.ui.theme.SpotnoteTheme
import com.spotnote.ui.workspace.WorkspaceSplitScreen
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The `Sticky notes` tab of the page navigator. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], shadows = [FakePdfRenderer::class], qualifiers = "w1280dp-h800dp-mdpi")
class StickyListRobolectricTest {
    private val app = ApplicationProvider.getApplicationContext<Context>() as SpotnoteApplication
    private val viewModel = WorkspaceViewModel(app)
    private val state: WorkspaceUiState get() = viewModel.uiState.value

    @After
    fun tearDown() {
        viewModel.viewModelScope.cancel()
        app.resetStoredState()
    }

    @Test
    fun listLeadsToTheNotes() {
        val screen = ComposeScreen()
        screen.activity.setContent {
            val s by viewModel.uiState.collectAsState()
            SpotnoteTheme { WorkspaceSplitScreen(s, viewModel, {}, {}) }
        }
        screen.until("the sample is open") { state.activeDocument != null && !state.isLoadingDocument && screen.pages().isNotEmpty() }
        val documentId = state.activeDocument!!.documentId

        // Empty, it says how to add one.
        viewModel.showSidePanel(SidePanelTab.PAGES)
        screen.click("Sticky notes")
        screen.until("the hint shows") { screen.nodes("No sticky notes yet").isNotEmpty() }
        assertEquals(1, screen.nodes("Frame a part of the page with Clip, then choose Sticky note.").size)

        // In page order, then from top to bottom.
        runBlocking {
            for ((title, page, top) in listOf(Triple("Third", 2, 50f), Triple("Second", 0, 400f), Triple("First", 0, 50f))) {
                app.stickyNoteRepository.upsert(
                    StickyNote(title, documentId, page, PdfRect(50f, top, 250f, top + 80f), title, createdAtEpochMs = 1L),
                )
            }
        }
        screen.until("the notes are listed") { listOf("First", "Second", "Third").all { screen.nodes(it).isNotEmpty() } }
        screen.settle()
        val tops = listOf("First", "Second", "Third").map { screen.bounds(it).top }
        assertEquals(tops.sorted(), tops)

        // Choosing one goes to its page and opens it.
        screen.click("Third")
        screen.until("the note is open on its page") {
            state.openSticky?.note?.stickyId == "Third" && state.main.currentPageIndex == 2 && state.openSticky?.bounds != null
        }
        viewModel.closeSticky()

        // The notes beside the document have no sticky notes of their own.
        viewModel.showSidePanel(null)
        viewModel.toggleSplitView()
        viewModel.createNoteDocument("Notes", PageTemplate.LINED)
        screen.until("the note document shows") { state.isNoteDocumentVisible && !state.isLoadingDocument }
        viewModel.session(PaneId.NOTES).showSidePanel(SidePanelTab.PAGES)
        screen.until("its navigator shows") { screen.nodes("Bookmarks").isNotEmpty() }
        assertTrue(screen.nodes("Sticky notes").isEmpty())
    }
}
