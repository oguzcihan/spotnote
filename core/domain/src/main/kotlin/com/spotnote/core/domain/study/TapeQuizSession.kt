package com.spotnote.core.domain.study

import com.spotnote.core.domain.model.PdfRect

/** One piece of study tape: its stroke id, page and bounding box in PDF points (y grows downwards). */
data class TapeRef(val id: String, val pageIndex: Int, val boundsPt: PdfRect)

/**
 * Immutable step-through state over the tapes of one document.
 *
 * Reading order is page index, then top edge, then left edge (ties fall back to the id so the order
 * is deterministic). [revealedIds] keeps the order in which tapes were opened, so "hide again"
 * closes the one revealed last. Ids that no longer exist are dropped, which keeps the session valid
 * when a tape is erased or its drawing is undone.
 */
class TapeQuizSession private constructor(
    /** Every tape in reading order. */
    val tapes: List<TapeRef>,
    val revealedIds: List<String>,
) {
    val total: Int get() = tapes.size
    val revealedCount: Int get() = revealedIds.size
    val hiddenCount: Int get() = total - revealedCount
    val isComplete: Boolean get() = total > 0 && hiddenCount == 0

    /** The tape "reveal next" opens: the first hidden one in reading order. */
    val nextHidden: TapeRef? get() = tapes.firstOrNull { it.id !in revealedIds }

    /** The tape "hide again" closes: the one revealed most recently. */
    val lastRevealed: TapeRef? get() = revealedIds.lastOrNull()?.let { id -> tapes.first { it.id == id } }

    fun isRevealed(id: String): Boolean = id in revealedIds

    fun revealNext(): TapeQuizSession = nextHidden?.let { copyWith(revealedIds + it.id) } ?: this

    fun hideLast(): TapeQuizSession = if (revealedIds.isEmpty()) this else copyWith(revealedIds.dropLast(1))

    fun revealAll(): TapeQuizSession =
        copyWith(revealedIds + tapes.map { it.id }.filter { it !in revealedIds })

    fun hideAll(): TapeQuizSession = copyWith(emptyList())

    /** A direct tap on a tape. Unknown ids change nothing. */
    fun toggle(id: String): TapeQuizSession = when {
        tapes.none { it.id == id } -> this
        id in revealedIds -> copyWith(revealedIds - id)
        else -> copyWith(revealedIds + id)
    }

    private fun copyWith(revealed: List<String>) = TapeQuizSession(tapes, revealed)

    companion object {
        private val READING_ORDER = compareBy<TapeRef>(
            { it.pageIndex },
            { it.boundsPt.topPt },
            { it.boundsPt.leftPt },
            { it.id },
        )

        fun of(tapes: Collection<TapeRef>, revealedIds: Collection<String> = emptyList()): TapeQuizSession {
            val ordered = tapes.sortedWith(READING_ORDER)
            val known = ordered.mapTo(HashSet()) { it.id }
            return TapeQuizSession(ordered, revealedIds.filter { it in known }.distinct())
        }
    }
}
