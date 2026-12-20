package com.flexnote.core.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.test.core.app.ApplicationProvider
import com.flexnote.core.data.preferences.ToolPreferencesRepository
import com.flexnote.core.data.preferences.toolDataStore
import com.flexnote.core.domain.model.DrawingTool
import com.flexnote.core.domain.model.LibraryFilter
import com.flexnote.core.domain.model.LibrarySort
import com.flexnote.core.domain.model.PageLayout
import com.flexnote.core.domain.model.PageTint
import com.flexnote.core.domain.model.ScrollAxis
import com.flexnote.core.domain.model.ToolbarLayout
import com.flexnote.core.domain.model.ViewSettings
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner


@RunWith(RobolectricTestRunner::class)
class ViewPreferencesRobolectricTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()

    @org.junit.Before fun clear() = runBlocking<Unit> { context.toolDataStore.edit { it.clear() } }

    @Test fun defaults() = runBlocking {
        val repo = ToolPreferencesRepository(context)
        assertEquals(ViewSettings(), repo.viewSettings.first())
        assertEquals(ToolbarLayout.DEFAULT, repo.toolbarLayout.first())
        assertEquals(com.flexnote.core.domain.model.LibraryViewPrefs(), repo.libraryViewPrefs.first())
    }

    @Test fun roundTrip() = runBlocking {
        val repo = ToolPreferencesRepository(context)
        repo.setScrollAxis(ScrollAxis.VERTICAL)
        repo.setPageLayout(PageLayout.SPREAD)
        repo.setCoverAlone(false)
        repo.setPageTint(PageTint.SEPIA)
        repo.setPressureWidth(false)
        repo.setHoldToSnap(false)
        repo.setTapeAnswerPopup(false)
        assertEquals(
            ViewSettings(ScrollAxis.VERTICAL, PageLayout.SPREAD, false, PageTint.SEPIA, false, false, false),
            repo.viewSettings.first(),
        )
        repo.setToolbarTools(listOf(DrawingTool.LASSO, DrawingTool.ERASER))
        repo.setToolbarPenSlots(5)
        assertEquals(ToolbarLayout(listOf(DrawingTool.LASSO, DrawingTool.ERASER), 5), repo.toolbarLayout.first())
        repo.setToolbarPenSlots(99)
        assertEquals(12, repo.toolbarLayout.first().penSlots)
        repo.setLibrarySort(LibrarySort.SIZE)
        repo.setLibraryFilter(LibraryFilter.FAVORITES)
        repo.setLibraryListMode(true)
        val lib = repo.libraryViewPrefs.first()
        assertEquals(LibrarySort.SIZE, lib.sort); assertEquals(LibraryFilter.FAVORITES, lib.filter); assertEquals(true, lib.isList)
    }

    @Test fun unknownEnumNamesFallBackAndEraserIsForced() = runBlocking {
        val repo = ToolPreferencesRepository(context)
        context.toolDataStore.edit {
            it[stringPreferencesKey("view_page_tint")] = "PURPLE"
            it[stringPreferencesKey("view_scroll_axis")] = "DIAGONAL"
            it[stringPreferencesKey("library_sort")] = "???"
            it[stringPreferencesKey("toolbar_tools")] = "MASK,BOGUS,LASSO"
        }
        assertEquals(PageTint.NORMAL, repo.viewSettings.first().pageTint)
        assertEquals(ScrollAxis.HORIZONTAL, repo.viewSettings.first().scrollAxis)
        assertEquals(LibrarySort.RECENT, repo.libraryViewPrefs.first().sort)
        assertEquals(listOf(DrawingTool.MASK, DrawingTool.ERASER, DrawingTool.LASSO), repo.toolbarLayout.first().tools)
    }
}
