package com.spotnote.core.domain.layout

import com.spotnote.core.domain.model.PageLayout

/** When a two-page spread may be shown, and how it is labelled. Pure, so it is unit-tested. */
object SpreadPolicy {
    const val MIN_PANE_WIDTH_DP = 900
    const val MIN_PAGE_WIDTH_PORTRAIT_DP = 380

    /**
     * The layout actually used. A spread needs the full-width MAIN pane (not split view), a pane at least
     * [MIN_PANE_WIDTH_DP] wide and, in portrait, pages at least [MIN_PAGE_WIDTH_PORTRAIT_DP] wide.
     */
    fun effectiveLayout(
        requested: PageLayout,
        isMainPane: Boolean,
        splitViewEnabled: Boolean,
        paneWidthDp: Float,
        paneHeightDp: Float,
    ): PageLayout {
        if (requested != PageLayout.SPREAD) return PageLayout.SINGLE
        if (!isMainPane || splitViewEnabled) return PageLayout.SINGLE
        if (paneWidthDp < MIN_PANE_WIDTH_DP) return PageLayout.SINGLE
        val isPortrait = paneHeightDp > paneWidthDp
        if (isPortrait && paneWidthDp / 2f < MIN_PAGE_WIDTH_PORTRAIT_DP) return PageLayout.SINGLE
        return PageLayout.SPREAD
    }

    /** The page a spread stands for in session state: its left (first) page. */
    fun representativePage(pages: List<Int>): Int = pages.first()

    /** "12–13 / 169" for a spread, "12 / 169" for one page (pages are 0-based, labels 1-based). */
    fun badgeText(pages: List<Int>, pageCount: Int): String {
        val first = pages.first() + 1
        val last = pages.last() + 1
        return if (first == last) "$first / $pageCount" else "$first–$last / $pageCount"
    }
}
