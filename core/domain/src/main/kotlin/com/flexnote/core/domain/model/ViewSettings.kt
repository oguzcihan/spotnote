package com.flexnote.core.domain.model

enum class ScrollAxis { HORIZONTAL, VERTICAL }

enum class PageLayout { SINGLE, SPREAD }

enum class PageTint { NORMAL, NIGHT, SEPIA, AUTO }

enum class LibrarySort { RECENT, NAME, SIZE }

enum class LibraryFilter { ALL, PDFS, NOTEBOOKS, FAVORITES }

/** Reader view and pen behaviour switches. Enums are persisted by name. */
data class ViewSettings(
    val scrollAxis: ScrollAxis = ScrollAxis.HORIZONTAL,
    val pageLayout: PageLayout = PageLayout.SINGLE,
    /** In [PageLayout.SPREAD], page 0 is shown alone like a book cover. */
    val coverAlone: Boolean = true,
    val pageTint: PageTint = PageTint.NORMAL,
    val pressureWidth: Boolean = true,
    val holdToSnap: Boolean = true,
    val tapeAnswerPopup: Boolean = true,
)

data class LibraryViewPrefs(
    val sort: LibrarySort = LibrarySort.RECENT,
    val filter: LibraryFilter = LibraryFilter.ALL,
    val isList: Boolean = false,
)

/** Which tools the top bar shows, in order, and how many pen preset slots exist. Pens are presets, not tools here. */
data class ToolbarLayout(
    val tools: List<DrawingTool> = DEFAULT_TOOLS,
    val penSlots: Int = DEFAULT_PEN_SLOTS,
) {
    companion object {
        const val MIN_PEN_SLOTS = 1
        const val MAX_PEN_SLOTS = 12
        const val DEFAULT_PEN_SLOTS = 12

        val DEFAULT_TOOLS: List<DrawingTool> = listOf(
            DrawingTool.HIGHLIGHTER,
            DrawingTool.ERASER,
            DrawingTool.TEXT_SELECT,
            DrawingTool.EXCERPT_SELECT,
            DrawingTool.LASSO,
            DrawingTool.SHAPE,
            DrawingTool.MASK,
            DrawingTool.TEXT_BOX,
        )

        val DEFAULT = ToolbarLayout()

        /** Tools the user may place in the bar; pen ink styles are never tools. */
        private val CONFIGURABLE = DEFAULT_TOOLS.toSet()

        /** Names, never ordinals, so that reordering the enum cannot corrupt a stored layout. */
        fun encode(tools: List<DrawingTool>): String = tools.joinToString(",") { it.name }

        /**
         * Drops unknown names, non-configurable tools and duplicates. [DrawingTool.ERASER] is forced visible
         * (at its default position when absent). Empty or invalid input yields [DEFAULT_TOOLS].
         */
        fun decode(raw: String?): List<DrawingTool> {
            val parsed = raw.orEmpty().split(',')
                .mapNotNull { name -> DrawingTool.entries.firstOrNull { it.name == name.trim() } }
                .filter { it in CONFIGURABLE }
                .distinct()
            if (parsed.isEmpty()) return DEFAULT_TOOLS
            if (DrawingTool.ERASER in parsed) return parsed
            val index = DEFAULT_TOOLS.indexOf(DrawingTool.ERASER).coerceAtMost(parsed.size)
            return parsed.toMutableList().apply { add(index, DrawingTool.ERASER) }
        }

        fun clampPenSlots(value: Int): Int = value.coerceIn(MIN_PEN_SLOTS, MAX_PEN_SLOTS)
    }
}
