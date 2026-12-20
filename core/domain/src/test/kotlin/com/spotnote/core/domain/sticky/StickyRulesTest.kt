package com.spotnote.core.domain.sticky

import com.spotnote.core.domain.model.StickyNote
import com.spotnote.core.domain.model.PdfPoint
import com.spotnote.core.domain.layout.FloatRect
import com.spotnote.core.domain.model.PdfRect
import com.spotnote.core.domain.text.PdfWord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StickyRulesTest {

    @Test
    fun titleIsTheFirstNonBlankLineCutAt40() {
        assertEquals("Part 2 Reading", StickyTitle.from("\n  Part 2   Reading \nAnswer the questions", 23))
        assertEquals(40, StickyTitle.from("x".repeat(90), 0).length)
    }

    @Test
    fun partWithoutTextIsNamedAfterItsPage() {
        for (text in listOf(null, "", " \n\t ")) assertEquals("Sticky · p. 24", StickyTitle.from(text, 23))
    }

    @Test
    fun partTextHoldsTheWordsInsideLineByLine() {
        fun word(text: String, x: Float, line: Int) = PdfWord(text, PdfRect(x, line * 20f, x + 30f, line * 20f + 10f), line)
        val words = listOf(word("Part", 10f, 1), word("2", 50f, 1), word("aside", 400f, 1), word("Answer", 10f, 2), word("below", 10f, 9))
        assertEquals("Part 2\nAnswer", StickyTitle.partText(words, PdfRect(0f, 15f, 200f, 60f)))
        assertEquals("", StickyTitle.partText(emptyList(), PdfRect(0f, 0f, 200f, 60f)))
    }

    @Test
    fun paperGrowsInStepsAndNeverShrinks() {
        assertEquals(360f, StickyPaper.grownHeight(360f, 300f), 0f)
        assertEquals(560f, StickyPaper.grownHeight(360f, 301f), 0f)
        assertEquals(960f, StickyPaper.grownHeight(360f, 800f), 0f)
        assertEquals(960f, StickyPaper.grownHeight(960f, 0f), 0f)
    }

    @Test
    fun paperFillsAWindowTallerThanItself() {
        assertEquals(600f, StickyPaper.displayHeight(360f, 300f, 600f), 0.01f)
        assertEquals(960f, StickyPaper.displayHeight(960f, 300f, 600f), 0.01f)
    }

    @Test
    fun windowOpensOnTheRoomierSide() {
        val right = StickyPlacement.beside(FloatRect(50f, 100f, 300f, 200f), 400f, 480f, 1200f, 900f, 12f)
        assertEquals(FloatRect(362f, 100f, 400f, 480f), right)
        val left = StickyPlacement.beside(FloatRect(800f, 100f, 300f, 200f), 400f, 480f, 1200f, 900f, 12f)
        assertEquals(FloatRect(388f, 100f, 400f, 480f), left)
    }

    @Test
    fun windowStaysInsideForEdgeFullPageAndOffScreenParts() {
        val parts = listOf(
            FloatRect(0f, 850f, 100f, 50f),
            FloatRect(0f, 0f, 1200f, 900f),
            FloatRect(-900f, -700f, 1000f, 800f),
            FloatRect(1100f, 880f, 900f, 600f),
        )
        for (part in parts) {
            val r = StickyPlacement.beside(part, 400f, 480f, 1200f, 900f, 12f)
            assertTrue("$part -> $r", r.left >= 0f && r.top >= 0f && r.right <= 1200f && r.bottom <= 900f)
        }
    }

    @Test
    fun overlappingMarkersStackDownwards() {
        val out = StickyMarkers.stack(
            listOf(MarkerSpot("a", 10f, 10f), MarkerSpot("b", 12f, 14f), MarkerSpot("c", 300f, 10f)),
            sizePx = 30f,
        )
        assertEquals(listOf(MarkerSpot("a", 10f, 10f), MarkerSpot("b", 12f, 40f), MarkerSpot("c", 300f, 10f)), out)
    }

    @Test
    fun markerSitsOnThePartUntilItIsMoved() {
        val note = StickyNote("n", "d", 0, PdfRect(10f, 20f, 110f, 90f), "Part", createdAtEpochMs = 1L)
        assertEquals(PdfPoint(110f, 20f), note.markerPoint)
        assertEquals(PdfPoint(5f, 6f), note.copy(markerAt = PdfPoint(5f, 6f)).markerPoint)
    }

    @Test
    fun movedMarkerStaysOnThePage() {
        assertEquals(PdfPoint(200f, 300f), StickyMarkers.insidePage(PdfPoint(200f, 300f), 595f, 842f))
        assertEquals(PdfPoint(10f, 832f), StickyMarkers.insidePage(PdfPoint(-80f, 2000f), 595f, 842f))
        assertEquals(PdfPoint(585f, 10f), StickyMarkers.insidePage(PdfPoint(700f, -1f), 595f, 842f))
        // A page smaller than a marker.
        assertEquals(PdfPoint(6f, 4f), StickyMarkers.insidePage(PdfPoint(50f, 50f), 12f, 8f))
    }
}
