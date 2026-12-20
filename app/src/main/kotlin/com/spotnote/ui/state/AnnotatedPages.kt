package com.spotnote.ui.state

/** A page that carries the reader's own marks. */
data class AnnotatedPage(val pageIndex: Int, val strokeCount: Int, val textBoxCount: Int)

/**
 * Pages with ink, highlights, text markups or text boxes, in page order. Built from what the pane has
 * already loaded, so it costs no query.
 */
fun annotatedPages(
    strokes: Map<Int, List<*>>,
    textBoxes: Map<Int, List<*>>,
): List<AnnotatedPage> =
    (strokes.keys + textBoxes.keys).sorted().mapNotNull { page ->
        val strokeCount = strokes[page].orEmpty().size
        val boxCount = textBoxes[page].orEmpty().size
        if (strokeCount + boxCount == 0) null else AnnotatedPage(page, strokeCount, boxCount)
    }
