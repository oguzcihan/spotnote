package com.flexnote.core.domain.input

/** The colours last used for ink, newest first, without repeats. */
object RecentColors {
    const val MAX = 8

    fun push(recent: List<Int>, colorArgb: Int): List<Int> =
        (listOf(colorArgb) + recent.filterNot { it == colorArgb }).take(MAX)

    fun encode(recent: List<Int>): String = recent.joinToString(",")

    fun decode(text: String?): List<Int> =
        text.orEmpty().split(',').mapNotNull { it.toIntOrNull() }.distinct().take(MAX)
}
