package com.flexnote

import android.content.Context
import android.os.Looper
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import com.flexnote.core.domain.model.DrawingTool
import com.flexnote.core.domain.model.PageLayout
import com.flexnote.core.domain.model.PageTint
import com.flexnote.core.domain.model.ScrollAxis
import com.flexnote.core.domain.model.ToolbarLayout
import com.flexnote.ui.state.WorkspaceViewModel
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], shadows = [FakePdfRenderer::class])
class ToolbarLayoutRobolectricTest {
    private val app = ApplicationProvider.getApplicationContext<Context>() as FlexNoteApplication
    private lateinit var viewModel: WorkspaceViewModel

    @Before
    fun setUp() {
        viewModel = WorkspaceViewModel(app)
    }

    @After
    fun tearDown() {
        viewModel.viewModelScope.cancel()
        runBlocking {
            withTimeout(10_000) {
                app.toolPreferencesRepository.setToolbarTools(ToolbarLayout.DEFAULT_TOOLS)
                app.toolPreferencesRepository.setToolbarPenSlots(ToolbarLayout.DEFAULT_PEN_SLOTS)
                app.toolPreferencesRepository.setPageLayout(PageLayout.SINGLE)
                app.toolPreferencesRepository.setPageTint(PageTint.NORMAL)
                app.toolPreferencesRepository.setScrollAxis(ScrollAxis.HORIZONTAL)
            }
        }
        app.resetStoredState()
    }

    @Test
    fun toolbarChangesReachStateAndAreNormalized() {
        viewModel.setToolbarPenSlots(99)
        assertEquals(ToolbarLayout.MAX_PEN_SLOTS, viewModel.uiState.value.toolbarLayout.penSlots)
        viewModel.setToolbarTools(listOf(DrawingTool.LASSO, DrawingTool.MASK))
        val tools = viewModel.uiState.value.toolbarLayout.tools
        assertEquals(setOf(DrawingTool.LASSO, DrawingTool.MASK, DrawingTool.ERASER), tools.toSet())
        assertFalse(tools.isEmpty())
    }

    @Test
    fun viewSettingsArePersistedAndCollected() {
        viewModel.setPageLayout(PageLayout.SPREAD)
        awaitUntil { viewModel.uiState.value.viewSettings.pageLayout == PageLayout.SPREAD }
    }

    @Test
    fun pageTintAndScrollAxisReachState() {
        viewModel.setPageTint(PageTint.NIGHT)
        viewModel.setScrollAxis(ScrollAxis.VERTICAL)
        awaitUntil {
            val v = viewModel.uiState.value.viewSettings
            v.pageTint == PageTint.NIGHT && v.scrollAxis == ScrollAxis.VERTICAL
        }
    }

    private fun awaitUntil(condition: () -> Boolean) {
        val deadline = System.nanoTime() + 10_000_000_000L
        while (!condition()) {
            check(System.nanoTime() < deadline) { "Timed out" }
            shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(20))
            Thread.sleep(2)
        }
    }
}
