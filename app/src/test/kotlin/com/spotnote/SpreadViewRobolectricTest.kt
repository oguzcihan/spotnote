package com.spotnote

import android.content.Context
import android.net.Uri
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import com.spotnote.core.domain.model.PageLayout
import com.spotnote.core.domain.model.PageTemplate
import com.spotnote.core.pdf.NotebookPdfGenerator
import com.spotnote.ui.reader.PdfInkPageView
import com.spotnote.ui.state.WorkspaceViewModel
import com.spotnote.ui.theme.SpotnoteTheme
import com.spotnote.ui.workspace.WorkspaceSplitScreen
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

/** Composes the real reader (FakePdfRenderer: 5 pages) and checks spread navigation and its fallbacks. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], shadows = [FakePdfRenderer::class], qualifiers = "w1280dp-h800dp-xhdpi")
class SpreadViewRobolectricTest {
    private val app = ApplicationProvider.getApplicationContext<Context>() as SpotnoteApplication
    private lateinit var viewModel: WorkspaceViewModel
    private lateinit var activity: ComponentActivity

    @After
    fun tearDown() {
        viewModel.viewModelScope.cancel()
        runBlocking {
            withTimeout(10_000) {
                app.toolPreferencesRepository.setPageLayout(PageLayout.SINGLE)
                app.toolPreferencesRepository.setCoverAlone(true)
                app.toolPreferencesRepository.setScrollAxis(com.spotnote.core.domain.model.ScrollAxis.HORIZONTAL)
            }
        }
        app.resetStoredState()
    }

    private fun start() {
        viewModel = WorkspaceViewModel(app)
        activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        activity.setContent {
            val state by viewModel.uiState.collectAsState()
            SpotnoteTheme { WorkspaceSplitScreen(state, viewModel, {}, {}) }
        }
        viewModel.setPageLayout(PageLayout.SPREAD)
        viewModel.setCoverAlone(true)
        settleUntil { viewModel.uiState.value.viewSettings.pageLayout == PageLayout.SPREAD }
        settleUntil { viewModel.uiState.value.activeDocument != null && !viewModel.uiState.value.isLoadingDocument }
        val file = File(app.filesDir, "Spread.pdf")
        runBlocking { withTimeout(10_000) { NotebookPdfGenerator(app).create(file, PageTemplate.BLANK, pageCount = 2) } }
        val uri = Uri.fromFile(file)
        viewModel.openSafDocument(uri)
        val id = app.safDocumentManager.deriveDocumentId(uri)
        settleUntil { viewModel.uiState.value.activeDocument?.documentId == id && !viewModel.uiState.value.isLoadingDocument }
    }

    private val current get() = viewModel.uiState.value.main.currentPageIndex

    /** One test method: Compose binds its frame dispatcher to the looper of the first test in a JVM. */
    @Test
    fun spreadNavigationAndFallbacks() {
        start()
        // Jumping lands on the spread that holds the page; the left page becomes current.
        settleUntil { pageIndexes() == setOf(0) } // the cover is alone
        viewModel.main.jumpToPage(2) // spread (1, 2)
        settleUntil { current == 1 && pageIndexes() == setOf(1, 2) }
        // Both pages are as wide as half the reader.
        settleUntil { pageWidths().let { it.size == 2 && it.min() > 0 } }
        assertEquals(List(2) { activity.window.decorView.width / 2 }, pageWidths())
        viewModel.main.jumpToPage(4) // spread (3, 4)
        settleUntil { current == 3 && pageIndexes() == setOf(3, 4) }
        viewModel.main.jumpToPage(0)
        settleUntil { current == 0 && pageIndexes() == setOf(0) }

        // "First page alone" off regroups the spreads live.
        viewModel.setCoverAlone(false)
        settleUntil { pageIndexes() == setOf(0, 1) }
        viewModel.main.jumpToPage(3) // spread (2, 3)
        settleUntil { current == 2 && pageIndexes() == setOf(2, 3) }
        viewModel.setCoverAlone(true)
        settleUntil { pageIndexes().isNotEmpty() && 2 in pageIndexes() }

        // The vertical axis pages by spread too.
        viewModel.setScrollAxis(com.spotnote.core.domain.model.ScrollAxis.VERTICAL)
        settleUntil { viewModel.uiState.value.viewSettings.scrollAxis == com.spotnote.core.domain.model.ScrollAxis.VERTICAL }
        viewModel.main.jumpToPage(4)
        settleUntil { current == 3 && pageIndexes() == setOf(3, 4) }

        // Split view falls back to single pages: no rounding to the left page.
        viewModel.toggleSplitView()
        settle()
        viewModel.main.jumpToPage(4)
        settleUntil { current == 4 && 4 in pageIndexes() }
    }

    private fun findCompose(v: View): View? =
        if (v.javaClass.simpleName == "AndroidComposeView") v
        else (v as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { findCompose(g.getChildAt(it)) } }

    private fun pageIndexes(): Set<Int> = activity.window.decorView.findPages().map { it.pageIndexForTest() }.toSet()

    private fun pageWidths(): List<Int> = activity.window.decorView.findPages().map { it.width }

    private fun PdfInkPageView.pageIndexForTest(): Int =
        PdfInkPageView::class.java.getDeclaredField("pageIndex").apply { isAccessible = true }.getInt(this)

    private fun View.findPages(): List<PdfInkPageView> = when (this) {
        is PdfInkPageView -> listOf(this)
        is ViewGroup -> (0 until childCount).flatMap { getChildAt(it).findPages() }
        else -> emptyList()
    }

    private fun settle() = repeat(60) { tick() }

    private var ticks = 0

    /**
     * Robolectric never draws, so Compose is not always given the layout pass that composes the pager's
     * items (a real device lays out on the next frame). Every few ticks the test asks for it.
     */
    private fun tick() {
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(20))
        if (++ticks % 5 == 0) {
            findCompose(activity.window.decorView)?.let { c ->
                c.javaClass.methods.first { it.name == "measureAndLayout" && it.parameterCount == 1 }.invoke(c, false)
            }
        }
        Thread.sleep(2)
    }


    private fun settleUntil(condition: () -> Boolean) {
        val deadline = System.nanoTime() + 10_000_000_000L
        while (!condition()) {
            check(System.nanoTime() < deadline) { "Timed out: pages=${pageIndexes()} cur=$current metrics=${viewModel.uiState.value.main.pageMetricsMap.keys} status=${viewModel.uiState.value.statusMessage}" }
            tick()
        }
    }
}

/** Same reader in a pane narrower than 900 dp. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], shadows = [FakePdfRenderer::class], qualifiers = "w800dp-h1280dp-xhdpi")
class SpreadNarrowFallbackRobolectricTest {
    private val app = ApplicationProvider.getApplicationContext<Context>() as SpotnoteApplication
    private lateinit var viewModel: WorkspaceViewModel

    @After
    fun tearDown() {
        viewModel.viewModelScope.cancel()
        runBlocking { withTimeout(10_000) { app.toolPreferencesRepository.setPageLayout(PageLayout.SINGLE) } }
        app.resetStoredState()
    }

    @Test
    fun narrowPaneKeepsSinglePages() {
        viewModel = WorkspaceViewModel(app)
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        activity.setContent {
            val state by viewModel.uiState.collectAsState()
            SpotnoteTheme { WorkspaceSplitScreen(state, viewModel, {}, {}) }
        }
        fun wait(c: () -> Boolean) {
            val d = System.nanoTime() + 10_000_000_000L
            while (!c()) {
                check(System.nanoTime() < d) { "Timed out" }
                shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(20))
                Thread.sleep(2)
            }
        }
        wait { viewModel.uiState.value.activeDocument != null && !viewModel.uiState.value.isLoadingDocument }
        val file = File(app.filesDir, "Narrow.pdf")
        runBlocking { withTimeout(10_000) { NotebookPdfGenerator(app).create(file, PageTemplate.BLANK, pageCount = 2) } }
        val uri = Uri.fromFile(file)
        viewModel.openSafDocument(uri)
        val id = app.safDocumentManager.deriveDocumentId(uri)
        fun until(c: () -> Boolean) {
            val deadline = System.nanoTime() + 10_000_000_000L
            while (!c()) {
                check(System.nanoTime() < deadline) { "Timed out" }
                shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(20))
                Thread.sleep(2)
            }
        }
        until { viewModel.uiState.value.activeDocument?.documentId == id && !viewModel.uiState.value.isLoadingDocument }
        viewModel.setPageLayout(PageLayout.SPREAD)
        until { viewModel.uiState.value.viewSettings.pageLayout == PageLayout.SPREAD }
        viewModel.main.jumpToPage(2)
        until { viewModel.uiState.value.main.currentPageIndex == 2 } // a spread would make it 1
        assertEquals(2, viewModel.uiState.value.main.currentPageIndex)
    }
}
