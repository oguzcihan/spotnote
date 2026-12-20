package com.flexnote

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
import com.flexnote.core.domain.layout.SplitSide
import com.flexnote.core.domain.model.PageTemplate
import com.flexnote.ui.reader.PdfInkPageView
import com.flexnote.ui.state.NotesMode
import com.flexnote.ui.state.WorkspaceViewModel
import com.flexnote.ui.theme.FlexNoteTheme
import com.flexnote.ui.workspace.WorkspaceSplitScreen
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Composes the real workspace at tablet size and walks through the states of the split pane. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], shadows = [FakePdfRenderer::class], qualifiers = "w777dp-h1164dp-xhdpi")
class SplitScreenRobolectricTest {

    @Test
    fun bothDocumentsAreLiveAndTheNotesPaneKeepsOnePageAlive() {
        val app = ApplicationProvider.getApplicationContext<Context>() as FlexNoteApplication
        val viewModel = WorkspaceViewModel(app)
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        activity.setContent {
            val state by viewModel.uiState.collectAsState()
            FlexNoteTheme { WorkspaceSplitScreen(state, viewModel, {}, {}) }
        }
        fun pages() = activity.window.decorView.findPages()
        fun settle() = repeat(60) {
            shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(20))
            Thread.sleep(2)
        }
        settle()
        val alone = pages().size

        viewModel.toggleSplitView()
        settle()
        assertEquals("The chooser shows no page", alone, pages().size)

        viewModel.createNoteDocument("Notes", PageTemplate.GRID)
        settle()
        assertEquals(alone + 1, pages().size)
        assertEquals(2, pages().map { it.documentIdForTest() }.distinct().size)

        // Changing the side must keep the views, because their native ink surfaces are costly to rebuild.
        val views = pages()
        val mainId = viewModel.uiState.value.main.document!!.documentId
        for (side in SplitSide.entries) {
            viewModel.dropTab(mainId, side)
            settle()
            assertEquals(side.opposite, viewModel.uiState.value.splitSide)
            assertEquals(views.toSet(), pages().toSet())
        }

        viewModel.setNotesMode(NotesMode.CARDS)
        settle()
        assertEquals(alone, pages().size)

        viewModel.setNotesMode(NotesMode.DOCUMENT)
        viewModel.setFullscreen(true)
        settle()
        assertEquals(alone + 1, pages().size)

        viewModel.viewModelScope.cancel()
    }

    @After
    fun tearDown() = (ApplicationProvider.getApplicationContext<Context>() as FlexNoteApplication).resetStoredState()

    private fun PdfInkPageView.documentIdForTest(): Any? =
        PdfInkPageView::class.java.getDeclaredField("documentId").apply { isAccessible = true }.get(this)

    private fun View.findPages(): List<PdfInkPageView> = when (this) {
        is PdfInkPageView -> listOf(this)
        is ViewGroup -> (0 until childCount).flatMap { getChildAt(it).findPages() }
        else -> emptyList()
    }
}
