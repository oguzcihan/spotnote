package com.spotnote.core.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.spotnote.core.domain.input.PenPreset
import com.spotnote.core.domain.input.RecentColors
import com.spotnote.core.domain.layout.FloatingWindowBounds
import com.spotnote.core.domain.layout.FloatingWindowFractions
import com.spotnote.core.domain.layout.NotesPresentation
import com.spotnote.core.domain.layout.SplitSide
import com.spotnote.core.domain.model.LibraryFilter
import com.spotnote.core.domain.model.LibrarySort
import com.spotnote.core.domain.model.LibraryViewPrefs
import com.spotnote.core.domain.model.PageLayout
import com.spotnote.core.domain.model.PageTint
import com.spotnote.core.domain.model.ScrollAxis
import com.spotnote.core.domain.model.ToolbarLayout
import com.spotnote.core.domain.model.ViewSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

internal val Context.toolDataStore: DataStore<Preferences> by preferencesDataStore(name = "tool_preferences")

/** Tool look and open tabs restored on the next launch. */
data class ToolPreferences(
    val pens: List<PenPreset> = PenPreset.starterSet(),
    val activePenId: String = pens.first().id,
    /** Shapes and typed text; separate, so that coloring a shape never changes a pen. */
    val shapeColorArgb: Int = PenPreset.DEFAULT_COLOR_ARGB,
    val shapeSizePt: Float = PenPreset.DEFAULT_SIZE_PT,
    val highlighterColorArgb: Int = 0xFFFDE047.toInt(),
    val highlighterSizePt: Float = 16f,
    val eraserRadiusPt: Float = 10f,
    val isPartialEraser: Boolean = false,
    val openTabIds: List<String> = emptyList(),
    /** The document that was being read; the note document beside it does not count. */
    val activeDocumentId: String? = null,
    val isSplitViewEnabled: Boolean = false,
    /** The split pane shows the note document instead of the study cards. */
    val isNoteDocumentShown: Boolean = true,
    val splitSide: SplitSide = SplitSide.RIGHT,
    /** Last used way of showing the notes; the window may still be docked in a narrow workspace. */
    val notesPresentation: NotesPresentation = NotesPresentation.DOCKED,
    val floatingWindow: FloatingWindowFractions = FloatingWindowFractions(),
    /** Colours last used for ink, newest first. */
    val recentColors: List<Int> = emptyList(),
    /** Last size of a sticky note window. */
    val stickyWidthDp: Float = 400f,
    val stickyHeightDp: Float = 480f,
)

class ToolPreferencesRepository(private val context: Context) {

    val viewSettings: Flow<ViewSettings> = context.toolDataStore.data.map { p ->
        val d = ViewSettings()
        ViewSettings(
            scrollAxis = enumOf(p[VIEW_SCROLL_AXIS], d.scrollAxis),
            pageLayout = enumOf(p[VIEW_PAGE_LAYOUT], d.pageLayout),
            coverAlone = p[VIEW_COVER_ALONE] ?: d.coverAlone,
            pageTint = enumOf(p[VIEW_PAGE_TINT], d.pageTint),
            pressureWidth = p[PEN_PRESSURE_WIDTH] ?: d.pressureWidth,
            holdToSnap = p[PEN_HOLD_TO_SNAP] ?: d.holdToSnap,
            tapeAnswerPopup = p[TAPE_ANSWER_POPUP] ?: d.tapeAnswerPopup,
        )
    }

    val toolbarLayout: Flow<ToolbarLayout> = context.toolDataStore.data.map { p ->
        ToolbarLayout(
            tools = ToolbarLayout.decode(p[TOOLBAR_TOOLS]),
            penSlots = ToolbarLayout.clampPenSlots(p[TOOLBAR_PEN_SLOTS] ?: ToolbarLayout.DEFAULT_PEN_SLOTS),
        )
    }

    val libraryViewPrefs: Flow<LibraryViewPrefs> = context.toolDataStore.data.map { p ->
        val d = LibraryViewPrefs()
        LibraryViewPrefs(
            sort = enumOf(p[LIBRARY_SORT], d.sort),
            filter = enumOf(p[LIBRARY_FILTER], d.filter),
            isList = p[LIBRARY_LIST_MODE] ?: d.isList,
        )
    }

    suspend fun setScrollAxis(value: ScrollAxis) = edit { it[VIEW_SCROLL_AXIS] = value.name }
    suspend fun setPageLayout(value: PageLayout) = edit { it[VIEW_PAGE_LAYOUT] = value.name }
    suspend fun setCoverAlone(value: Boolean) = edit { it[VIEW_COVER_ALONE] = value }
    suspend fun setPageTint(value: PageTint) = edit { it[VIEW_PAGE_TINT] = value.name }
    suspend fun setPressureWidth(value: Boolean) = edit { it[PEN_PRESSURE_WIDTH] = value }
    suspend fun setHoldToSnap(value: Boolean) = edit { it[PEN_HOLD_TO_SNAP] = value }
    suspend fun setTapeAnswerPopup(value: Boolean) = edit { it[TAPE_ANSWER_POPUP] = value }
    suspend fun setToolbarTools(tools: List<com.spotnote.core.domain.model.DrawingTool>) =
        edit { it[TOOLBAR_TOOLS] = ToolbarLayout.encode(ToolbarLayout.decode(ToolbarLayout.encode(tools))) }
    suspend fun setToolbarPenSlots(value: Int) = edit { it[TOOLBAR_PEN_SLOTS] = ToolbarLayout.clampPenSlots(value) }
    suspend fun setLibrarySort(value: LibrarySort) = edit { it[LIBRARY_SORT] = value.name }
    suspend fun setLibraryFilter(value: LibraryFilter) = edit { it[LIBRARY_FILTER] = value.name }
    suspend fun setLibraryListMode(value: Boolean) = edit { it[LIBRARY_LIST_MODE] = value }

    private suspend fun edit(block: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        withContext(Dispatchers.IO) { context.toolDataStore.edit { block(it) } }
    }

    private inline fun <reified E : Enum<E>> enumOf(name: String?, default: E): E =
        enumValues<E>().firstOrNull { it.name == name } ?: default

    suspend fun load(): ToolPreferences {
        val prefs = context.toolDataStore.data.first()
        val fallback = ToolPreferences()
        val pens = prefs[PENS]?.let(PenPreset::decode)?.ifEmpty { null } ?: pensFromSinglePen(prefs)
        return ToolPreferences(
            pens = pens,
            activePenId = (pens.firstOrNull { it.id == prefs[ACTIVE_PEN] } ?: pens.first()).id,
            shapeColorArgb = prefs[SHAPE_COLOR] ?: fallback.shapeColorArgb,
            shapeSizePt = prefs[SHAPE_SIZE] ?: fallback.shapeSizePt,
            highlighterColorArgb = prefs[HIGHLIGHTER_COLOR] ?: fallback.highlighterColorArgb,
            highlighterSizePt = prefs[HIGHLIGHTER_SIZE] ?: fallback.highlighterSizePt,
            eraserRadiusPt = prefs[ERASER_RADIUS] ?: fallback.eraserRadiusPt,
            isPartialEraser = prefs[PARTIAL_ERASER] ?: fallback.isPartialEraser,
            openTabIds = prefs[OPEN_TABS]?.split(',')?.filter { it.isNotEmpty() }.orEmpty(),
            splitSide = SplitSide.entries.firstOrNull { it.name == prefs[SPLIT_SIDE] } ?: fallback.splitSide,
            activeDocumentId = prefs[ACTIVE_DOCUMENT]?.ifEmpty { null },
            isSplitViewEnabled = prefs[SPLIT_VIEW] ?: fallback.isSplitViewEnabled,
            isNoteDocumentShown = prefs[NOTE_DOCUMENT_SHOWN] ?: fallback.isNoteDocumentShown,
            recentColors = RecentColors.decode(prefs[RECENT_COLORS]),
            notesPresentation = enumOf(prefs[NOTES_PRESENTATION], fallback.notesPresentation),
            stickyWidthDp = prefs[STICKY_WIDTH] ?: fallback.stickyWidthDp,
            stickyHeightDp = prefs[STICKY_HEIGHT] ?: fallback.stickyHeightDp,
            floatingWindow = FloatingWindowBounds.sanitize(
                FloatingWindowFractions(
                    left = prefs[FLOAT_LEFT] ?: fallback.floatingWindow.left,
                    top = prefs[FLOAT_TOP] ?: fallback.floatingWindow.top,
                    width = prefs[FLOAT_WIDTH] ?: fallback.floatingWindow.width,
                    height = prefs[FLOAT_HEIGHT] ?: fallback.floatingWindow.height,
                ),
            ),
        )
    }

    /** Versions before the pen case stored one pen, under the keys shapes use now. */
    private fun pensFromSinglePen(prefs: Preferences): List<PenPreset> = PenPreset.starterSet(
        colorArgb = prefs[SHAPE_COLOR] ?: PenPreset.DEFAULT_COLOR_ARGB,
        sizePt = prefs[SHAPE_SIZE] ?: PenPreset.DEFAULT_SIZE_PT,
    )

    suspend fun save(value: ToolPreferences) {
        withContext(Dispatchers.IO) { context.toolDataStore.edit { prefs ->
            prefs[PENS] = PenPreset.encode(value.pens)
            prefs[ACTIVE_PEN] = value.activePenId
            prefs[SHAPE_COLOR] = value.shapeColorArgb
            prefs[SHAPE_SIZE] = value.shapeSizePt
            prefs[HIGHLIGHTER_COLOR] = value.highlighterColorArgb
            prefs[HIGHLIGHTER_SIZE] = value.highlighterSizePt
            prefs[ERASER_RADIUS] = value.eraserRadiusPt
            prefs[PARTIAL_ERASER] = value.isPartialEraser
            prefs[OPEN_TABS] = value.openTabIds.joinToString(",")
            prefs[SPLIT_SIDE] = value.splitSide.name
            prefs[ACTIVE_DOCUMENT] = value.activeDocumentId.orEmpty()
            prefs[SPLIT_VIEW] = value.isSplitViewEnabled
            prefs[NOTE_DOCUMENT_SHOWN] = value.isNoteDocumentShown
            prefs[RECENT_COLORS] = RecentColors.encode(value.recentColors)
            prefs[NOTES_PRESENTATION] = value.notesPresentation.name
            prefs[FLOAT_LEFT] = value.floatingWindow.left
            prefs[FLOAT_TOP] = value.floatingWindow.top
            prefs[FLOAT_WIDTH] = value.floatingWindow.width
            prefs[FLOAT_HEIGHT] = value.floatingWindow.height
            prefs[STICKY_WIDTH] = value.stickyWidthDp
            prefs[STICKY_HEIGHT] = value.stickyHeightDp
        } }
    }

    private companion object {
        val PENS = stringPreferencesKey("pens")
        val ACTIVE_PEN = stringPreferencesKey("active_pen")
        val SHAPE_COLOR = intPreferencesKey("pen_color")
        val SHAPE_SIZE = floatPreferencesKey("pen_size")
        val HIGHLIGHTER_COLOR = intPreferencesKey("highlighter_color")
        val HIGHLIGHTER_SIZE = floatPreferencesKey("highlighter_size")
        val ERASER_RADIUS = floatPreferencesKey("eraser_radius")
        val PARTIAL_ERASER = booleanPreferencesKey("partial_eraser")
        val OPEN_TABS = stringPreferencesKey("open_tabs")
        val SPLIT_SIDE = stringPreferencesKey("split_side")
        val ACTIVE_DOCUMENT = stringPreferencesKey("active_document")
        val SPLIT_VIEW = booleanPreferencesKey("split_view")
        val NOTE_DOCUMENT_SHOWN = booleanPreferencesKey("note_document_shown")
        val RECENT_COLORS = stringPreferencesKey("recent_colors")
        val NOTES_PRESENTATION = stringPreferencesKey("notes_presentation")
        val FLOAT_LEFT = floatPreferencesKey("notes_float_left")
        val FLOAT_TOP = floatPreferencesKey("notes_float_top")
        val FLOAT_WIDTH = floatPreferencesKey("notes_float_width")
        val FLOAT_HEIGHT = floatPreferencesKey("notes_float_height")
        val STICKY_WIDTH = floatPreferencesKey("sticky_width_dp")
        val STICKY_HEIGHT = floatPreferencesKey("sticky_height_dp")
        val VIEW_SCROLL_AXIS = stringPreferencesKey("view_scroll_axis")
        val VIEW_PAGE_LAYOUT = stringPreferencesKey("view_page_layout")
        val VIEW_COVER_ALONE = booleanPreferencesKey("view_cover_alone")
        val VIEW_PAGE_TINT = stringPreferencesKey("view_page_tint")
        val PEN_PRESSURE_WIDTH = booleanPreferencesKey("pen_pressure_width")
        val PEN_HOLD_TO_SNAP = booleanPreferencesKey("pen_hold_to_snap")
        val TAPE_ANSWER_POPUP = booleanPreferencesKey("tape_answer_popup")
        val TOOLBAR_TOOLS = stringPreferencesKey("toolbar_tools")
        val TOOLBAR_PEN_SLOTS = intPreferencesKey("toolbar_pen_slots")
        val LIBRARY_SORT = stringPreferencesKey("library_sort")
        val LIBRARY_FILTER = stringPreferencesKey("library_filter")
        val LIBRARY_LIST_MODE = booleanPreferencesKey("library_list_mode")
    }
}
