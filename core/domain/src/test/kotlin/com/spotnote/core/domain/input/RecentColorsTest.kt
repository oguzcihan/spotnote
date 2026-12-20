package com.spotnote.core.domain.input

import org.junit.Assert.assertEquals
import org.junit.Test

class RecentColorsTest {
    @Test
    fun newestFirstWithoutRepeats() {
        assertEquals(listOf(3, 1, 2), RecentColors.push(listOf(1, 2), 3))
        assertEquals(listOf(2, 1, 3), RecentColors.push(listOf(1, 2, 3), 2))
    }

    @Test
    fun keepsOnlyTheLastEight() {
        val full = (1..8).toList()
        val next = RecentColors.push(full, 99)
        assertEquals(8, next.size)
        assertEquals(99, next.first())
        assertEquals(7, next.last())
    }

    @Test
    fun survivesStorageAndBadText() {
        val colors = listOf(-16777216, 5, -1)
        assertEquals(colors, RecentColors.decode(RecentColors.encode(colors)))
        assertEquals(listOf(1, 2), RecentColors.decode("1,x,2,1,"))
        assertEquals(emptyList<Int>(), RecentColors.decode(null))
    }
}
