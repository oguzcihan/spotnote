package com.spotnote.core.domain.text

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PageNumberQueryTest {

    @Test
    fun plainAndPrefixedNumbersNameAPage() {
        listOf("12", " 12 ", "p12", "P.12", "p. 12", "pg 12", "page 12", "Page12", "s.12", "sayfa 12").forEach {
            assertEquals(it, 12, PageNumberQuery.pageNumber(it))
        }
    }

    @Test
    fun ordinaryTextIsNotAPageQuery() {
        listOf("", "chapter 12", "12a", "1.5", "12 13", "pages 12", "-3", "p", "1234567").forEach {
            assertNull(it, PageNumberQuery.pageNumber(it))
        }
    }

    @Test
    fun indexIsZeroBasedAndLimitedToTheDocument() {
        assertEquals(0, PageNumberQuery.pageIndex("1", pageCount = 40))
        assertEquals(39, PageNumberQuery.pageIndex("page 40", pageCount = 40))
        assertNull(PageNumberQuery.pageIndex("41", pageCount = 40))
        assertNull(PageNumberQuery.pageIndex("0", pageCount = 40))
        assertNull(PageNumberQuery.pageIndex("3", pageCount = 0))
    }
}
