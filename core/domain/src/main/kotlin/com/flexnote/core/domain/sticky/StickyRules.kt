package com.flexnote.core.domain.sticky

import com.flexnote.core.domain.layout.FloatRect
import com.flexnote.core.domain.layout.FloatingWindowBounds
import com.flexnote.core.domain.model.PdfPoint
import com.flexnote.core.domain.model.PdfRect
import com.flexnote.core.domain.text.PdfWord
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/** Names a note after the text of its part. */
object StickyTitle {
    const val MAX_LENGTH = 40
    private val WHITESPACE = Regex("\\s+")

    /** First line of [partText] with text in it, or the page for scans and empty areas. */
    fun from(partText: String?, pageIndex: Int): String =
        partText.orEmpty().lineSequence()
            .map { it.trim().replace(WHITESPACE, " ") }
            .firstOrNull { it.isNotEmpty() }
            ?.take(MAX_LENGTH)?.trimEnd()
            ?: "Sticky · p. ${pageIndex + 1}"

    /** The printed words whose centre lies in [part], one line of text per printed line. */
    fun partText(words: List<PdfWord>, part: PdfRect): String =
        words.filter { part.contains(it.rectPt.center) }
            .groupBy { it.lineIndex }.values
            .joinToString("\n") { line -> line.joinToString(" ") { it.text } }
}

/** Size of the paper, in points. The width never changes, so ink never has to be reflowed. */
object StickyPaper {
    const val WIDTH_PT = 300f
    const val INITIAL_HEIGHT_PT = 360f
    const val BOTTOM_MARGIN_PT = 60f
    const val STEP_PT = 200f

    /** Keeps free paper below the lowest ink. Never shrinks. */
    fun grownHeight(currentPt: Float, inkBottomPt: Float): Float {
        val missing = inkBottomPt + BOTTOM_MARGIN_PT - currentPt
        return if (missing <= 0f) currentPt else currentPt + ceil(missing / STEP_PT) * STEP_PT
    }

    /** The paper at least fills its window, so that every visible spot can be written on. */
    fun displayHeight(storedPt: Float, viewportWidthPx: Float, viewportHeightPx: Float): Float =
        if (viewportWidthPx <= 0f) storedPt else max(storedPt, viewportHeightPx * WIDTH_PT / viewportWidthPx)
}

object StickyPlacement {
    /** A window next to [part] on the side with more room, always completely inside the area. */
    fun beside(part: FloatRect, width: Float, height: Float, areaWidth: Float, areaHeight: Float, gap: Float): FloatRect {
        val isRight = areaWidth - part.right >= part.left
        val left = if (isRight) part.right + gap else part.left - gap - width
        return FloatingWindowBounds.clamp(FloatRect(left, part.top, width, height), areaWidth, areaHeight, 0f, 0f)
    }
}

/** Top-left corner of a page marker, in view pixels. */
data class MarkerSpot(val stickyId: String, val x: Float, val y: Float)

object StickyMarkers {
    /** Size of the marker in an exported PDF, in points. */
    const val SIZE_PT = 20f

    /** The nearest centre that keeps a whole marker on the page. */
    fun insidePage(centre: PdfPoint, pageWidthPt: Float, pageHeightPt: Float): PdfPoint {
        fun clamp(value: Float, length: Float) = min(SIZE_PT / 2, length / 2).let { value.coerceIn(it, length - it) }
        return PdfPoint(clamp(centre.xPt, pageWidthPt), clamp(centre.yPt, pageHeightPt))
    }

    /** Moves markers of neighbouring parts down until none covers another. Keeps the order of [wanted]. */
    fun stack(wanted: List<MarkerSpot>, sizePx: Float): List<MarkerSpot> {
        val placed = LinkedHashMap<String, MarkerSpot>()
        for (spot in wanted.sortedWith(compareBy({ it.y }, { it.x }))) {
            var y = spot.y
            for (other in placed.values.sortedBy { it.y }) {
                if (kotlin.math.abs(other.x - spot.x) < sizePx && kotlin.math.abs(other.y - y) < sizePx) y = other.y + sizePx
            }
            placed[spot.stickyId] = spot.copy(y = y)
        }
        return wanted.map { placed.getValue(it.stickyId) }
    }
}
