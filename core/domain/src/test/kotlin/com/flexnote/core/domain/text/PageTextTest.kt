package com.flexnote.core.domain.text

import com.flexnote.core.domain.model.PdfPoint
import com.flexnote.core.domain.model.PdfRect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PageTextTest {

    // Line 0: "Ink stays sharp" / line 1: "when zoo-" / line 2: "med İSTANBUL"
    private val words = listOf(
        word("Ink", 10f, 0), word("stays", 50f, 0), word("sharp", 90f, 0),
        word("when", 10f, 1), word("zoo-", 50f, 1),
        word("med", 10f, 2), word("İSTANBUL", 50f, 2),
    )

    @Test
    fun dragSelectsReadingOrderRangeInEitherDirection() {
        val forward = TextSelector.select(words, PdfPoint(60f, 105f), PdfPoint(20f, 125f))!!
        assertEquals("stays sharp when", forward.text)
        assertEquals(2, forward.lineRects.size)
        assertEquals(PdfRect(50f, 100f, 120f, 110f), forward.lineRects[0])
        assertEquals(forward, TextSelector.select(words, PdfPoint(20f, 125f), PdfPoint(60f, 105f)))
    }

    @Test
    fun overshootingTheLineEndStaysOnThatLine() {
        assertEquals("Ink stays sharp", TextSelector.select(words, PdfPoint(12f, 105f), PdfPoint(400f, 107f))!!.text)
    }

    @Test
    fun gestureFarFromTextSelectsNothing() {
        assertNull(TextSelector.select(words, PdfPoint(300f, 600f), PdfPoint(400f, 600f)))
        assertNull(TextSelector.select(emptyList(), PdfPoint(0f, 0f), PdfPoint(1f, 1f)))
    }

    @Test
    fun hyphenatedLineBreaksAreJoined() {
        assertEquals("zoomed", TextSelector.build(words.subList(4, 6))!!.text)
    }

    @Test
    fun searchMatchesAcrossWordsAndFoldsTurkishI() {
        val phrase = TextSearcher.search(3, words, "  SHARP   when ")
        assertEquals(1, phrase.size)
        assertEquals(3, phrase[0].pageIndex)
        assertEquals(2, phrase[0].lineRects.size)
        assertEquals(1, TextSearcher.search(0, words, "istanbul").size)
        assertEquals(1, TextSearcher.search(0, words, "ıstan").size)
        assertEquals(0, TextSearcher.search(0, words, "   ").size)
    }

    private fun word(text: String, x: Float, line: Int) =
        PdfWord(text, PdfRect(x, 100f + line * 20f, x + 30f, 110f + line * 20f), line)
}
