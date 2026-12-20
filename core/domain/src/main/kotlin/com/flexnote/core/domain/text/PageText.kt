package com.flexnote.core.domain.text

import com.flexnote.core.domain.model.PdfPoint
import com.flexnote.core.domain.model.PdfRect
import kotlin.math.max
import kotlin.math.min

/** One printed word. Words of a page are kept in reading order; [lineIndex] groups visual lines. */
data class PdfWord(
    val text: String,
    val rectPt: PdfRect,
    val lineIndex: Int,
)

data class TextSelection(
    val text: String,
    val lineRects: List<PdfRect>,
)

data class TextSearchHit(
    val pageIndex: Int,
    val lineRects: List<PdfRect>,
    val snippet: String,
)

/** Resolves pen gestures over printed text into reading-order selections. */
object TextSelector {

    /** Distance a gesture may start away from a word and still grab it. */
    const val DEFAULT_REACH_PT = 14f

    fun select(
        words: List<PdfWord>,
        start: PdfPoint,
        end: PdfPoint,
        reachPt: Float = DEFAULT_REACH_PT,
    ): TextSelection? {
        val from = nearestWordIndex(words, start) ?: return null
        if (distanceSq(words[from].rectPt, start) > reachPt * reachPt) return null
        val to = nearestWordIndex(words, end) ?: return null
        return build(words.subList(min(from, to), max(from, to) + 1))
    }

    fun build(words: List<PdfWord>): TextSelection? {
        if (words.isEmpty()) return null
        val lines = words.groupBy { it.lineIndex }.values
        return TextSelection(
            text = joinLines(lines.map { line -> line.joinToString(" ") { it.text } }),
            lineRects = lines.map { line -> line.map { it.rectPt }.reduce(::union) },
        )
    }

    /** Joins wrapped lines, undoing end-of-line hyphenation. */
    private fun joinLines(lines: List<String>): String {
        val out = StringBuilder()
        for (line in lines) {
            val hyphenated = out.length >= 2 && out.last() == '-' && out[out.length - 2].isLetter() &&
                line.firstOrNull()?.isLowerCase() == true
            when {
                hyphenated -> out.setLength(out.length - 1)
                out.isNotEmpty() -> out.append(' ')
            }
            out.append(line)
        }
        return out.toString()
    }

    private fun nearestWordIndex(words: List<PdfWord>, point: PdfPoint): Int? =
        words.indices.minByOrNull { i ->
            val r = words[i].rectPt
            val dx = axisGap(point.xPt, r.leftPt, r.rightPt)
            val dy = axisGap(point.yPt, r.topPt, r.bottomPt)
            // Weight vertical distance so dragging past a line end stays on that line.
            dx * dx + dy * dy * VERTICAL_WEIGHT
        }

    private fun distanceSq(r: PdfRect, p: PdfPoint): Float {
        val dx = axisGap(p.xPt, r.leftPt, r.rightPt)
        val dy = axisGap(p.yPt, r.topPt, r.bottomPt)
        return dx * dx + dy * dy
    }

    private fun axisGap(v: Float, low: Float, high: Float): Float = max(0f, max(low - v, v - high))

    private fun union(a: PdfRect, b: PdfRect) = PdfRect(
        min(a.leftPt, b.leftPt),
        min(a.topPt, b.topPt),
        max(a.rightPt, b.rightPt),
        max(a.bottomPt, b.bottomPt),
    )

    private const val VERTICAL_WEIGHT = 16f
}

/** Case-insensitive phrase search that also treats Turkish dotted and dotless i as equal. */
object TextSearcher {

    fun search(pageIndex: Int, words: List<PdfWord>, query: String): List<TextSearchHit> {
        val needle = fold(query.trim().replace(WHITESPACE, " "))
        if (needle.isEmpty() || words.isEmpty()) return emptyList()

        val haystack = StringBuilder()
        val wordStarts = IntArray(words.size)
        words.forEachIndexed { i, word ->
            if (i > 0) haystack.append(' ')
            wordStarts[i] = haystack.length
            haystack.append(fold(word.text))
        }

        val hits = ArrayList<TextSearchHit>()
        var at = haystack.indexOf(needle)
        while (at >= 0) {
            val first = wordIndexAt(wordStarts, at)
            val last = wordIndexAt(wordStarts, at + needle.length - 1)
            val selection = TextSelector.build(words.subList(first, last + 1))
            if (selection != null) {
                val snippet = words
                    .subList(max(0, first - SNIPPET_WORDS), min(words.size, last + 1 + SNIPPET_WORDS))
                    .joinToString(" ") { it.text }
                hits.add(TextSearchHit(pageIndex, selection.lineRects, snippet))
            }
            at = haystack.indexOf(needle, at + needle.length)
        }
        return hits
    }

    private fun wordIndexAt(starts: IntArray, offset: Int): Int {
        val i = starts.binarySearch(offset)
        return if (i >= 0) i else -i - 2
    }

    /** Folds char by char so offsets stay aligned with the original text. */
    private fun fold(value: String): String = buildString(value.length) {
        for (c in value) {
            append(
                when (c) {
                    'I', 'İ', 'ı' -> 'i'
                    else -> c.lowercaseChar()
                },
            )
        }
    }

    private val WHITESPACE = Regex("\\s+")
    private const val SNIPPET_WORDS = 5
}
