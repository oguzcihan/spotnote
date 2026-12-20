package com.flexnote.core.domain.layout

/** Maps pages to two-page spreads. With [coverAlone], page 0 is a spread of its own, then (1,2), (3,4)... */
class SpreadLayout(val pageCount: Int, val coverAlone: Boolean) {
    private val lead = if (coverAlone && pageCount > 0) 1 else 0

    val spreadCount: Int
        get() = if (pageCount <= 0) 0 else lead + (pageCount - lead + 1) / 2

    fun pagesOfSpread(spreadIndex: Int): List<Int> {
        require(spreadIndex in 0 until spreadCount) { "spread $spreadIndex out of range" }
        if (spreadIndex < lead) return listOf(0)
        val first = lead + (spreadIndex - lead) * 2
        return if (first + 1 < pageCount) listOf(first, first + 1) else listOf(first)
    }

    fun spreadOfPage(pageIndex: Int): Int {
        require(pageIndex in 0 until pageCount) { "page $pageIndex out of range" }
        return if (pageIndex < lead) 0 else lead + (pageIndex - lead) / 2
    }
}
