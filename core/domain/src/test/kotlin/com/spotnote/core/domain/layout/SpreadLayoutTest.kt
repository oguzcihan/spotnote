package com.spotnote.core.domain.layout

import org.junit.Assert.assertEquals
import org.junit.Test

class SpreadLayoutTest {
    @Test fun empty() = assertEquals(0, SpreadLayout(0, true).spreadCount)
    @Test fun single() {
        for (cover in listOf(true, false)) {
            val l = SpreadLayout(1, cover)
            assertEquals(1, l.spreadCount); assertEquals(listOf(0), l.pagesOfSpread(0))
        }
    }
    @Test fun twoPages() {
        assertEquals(2, SpreadLayout(2, true).spreadCount)
        assertEquals(listOf(1), SpreadLayout(2, true).pagesOfSpread(1))
        assertEquals(1, SpreadLayout(2, false).spreadCount)
        assertEquals(listOf(0, 1), SpreadLayout(2, false).pagesOfSpread(0))
    }
    @Test fun coverAloneOdd() {
        val l = SpreadLayout(5, true)
        assertEquals(3, l.spreadCount)
        assertEquals(listOf(0), l.pagesOfSpread(0))
        assertEquals(listOf(1, 2), l.pagesOfSpread(1))
        assertEquals(listOf(3, 4), l.pagesOfSpread(2))
    }
    @Test fun noCoverOdd() {
        val l = SpreadLayout(5, false)
        assertEquals(3, l.spreadCount)
        assertEquals(listOf(4), l.pagesOfSpread(2))
    }
    @Test fun roundTrips() {
        for (cover in listOf(true, false)) for (n in 1..9) {
            val l = SpreadLayout(n, cover)
            for (p in 0 until n) assertEquals(true, p in l.pagesOfSpread(l.spreadOfPage(p)))
            val all = (0 until l.spreadCount).flatMap { l.pagesOfSpread(it) }
            assertEquals((0 until n).toList(), all)
        }
    }
}
