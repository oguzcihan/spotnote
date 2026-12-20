package com.flexnote.core.domain.study

import com.flexnote.core.domain.model.PdfRect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TapeQuizSessionTest {
    private fun tape(id: String, page: Int, left: Float, top: Float) =
        TapeRef(id, page, PdfRect(left, top, left + 50f, top + 12f))

    private val sample = listOf(
        tape("p1-low", 1, 10f, 200f),
        tape("p0-right", 0, 300f, 100f),
        tape("p0-left", 0, 20f, 100f),
        tape("p0-top", 0, 400f, 40f),
    )

    @Test
    fun readingOrderIsPageThenTopThenLeft() {
        val session = TapeQuizSession.of(sample)
        assertEquals(listOf("p0-top", "p0-left", "p0-right", "p1-low"), session.tapes.map { it.id })
    }

    @Test
    fun equalPositionsFallBackToIdForDeterminism() {
        val session = TapeQuizSession.of(listOf(tape("b", 0, 1f, 1f), tape("a", 0, 1f, 1f)))
        assertEquals(listOf("a", "b"), session.tapes.map { it.id })
    }

    @Test
    fun revealNextWalksTheOrderAndStopsAtTheEnd() {
        var session = TapeQuizSession.of(sample)
        val opened = mutableListOf<String>()
        repeat(4) {
            opened += session.nextHidden!!.id
            session = session.revealNext()
        }
        assertEquals(listOf("p0-top", "p0-left", "p0-right", "p1-low"), opened)
        assertTrue(session.isComplete)
        assertNull(session.nextHidden)
        assertEquals(4, session.revealNext().revealedCount)
    }

    @Test
    fun hideLastClosesTheMostRecentlyRevealed() {
        val session = TapeQuizSession.of(sample).revealNext().revealNext().toggle("p1-low")
        assertEquals("p1-low", session.lastRevealed?.id)
        val back = session.hideLast()
        assertEquals("p0-left", back.lastRevealed?.id)
        assertEquals(2, back.revealedCount)
    }

    @Test
    fun revealNextSkipsTapesOpenedByHand() {
        val session = TapeQuizSession.of(sample).toggle("p0-top").revealNext()
        assertEquals(listOf("p0-top", "p0-left"), session.revealedIds)
    }

    @Test
    fun hideLastOnNothingRevealedIsANoOp() {
        val session = TapeQuizSession.of(sample)
        assertEquals(0, session.hideLast().revealedCount)
        assertNull(session.lastRevealed)
    }

    @Test
    fun toggleFlipsAndIgnoresUnknownIds() {
        val session = TapeQuizSession.of(sample)
        assertTrue(session.toggle("p0-left").isRevealed("p0-left"))
        assertFalse(session.toggle("p0-left").toggle("p0-left").isRevealed("p0-left"))
        assertEquals(0, session.toggle("ghost").revealedCount)
    }

    @Test
    fun revealAllAndHideAllCoverEveryTape() {
        val session = TapeQuizSession.of(sample).toggle("p1-low")
        val all = session.revealAll()
        assertEquals(4, all.revealedCount)
        assertEquals(4, all.revealedIds.distinct().size)
        assertEquals(0, all.hideAll().revealedCount)
        assertEquals(4, all.hideAll().hiddenCount)
    }

    @Test
    fun staleRevealedIdsAreDropped() {
        val session = TapeQuizSession.of(sample, listOf("p0-left", "gone", "p0-left"))
        assertEquals(listOf("p0-left"), session.revealedIds)
    }

    @Test
    fun emptyDocumentHasNothingToStep() {
        val session = TapeQuizSession.of(emptyList())
        assertEquals(0, session.total)
        assertFalse(session.isComplete)
        assertNull(session.nextHidden)
        assertEquals(0, session.revealAll().revealedCount)
    }
}
