package com.flexnote

import com.flexnote.ui.state.AnnotatedPage
import com.flexnote.ui.state.annotatedPages
import org.junit.Assert.assertEquals
import org.junit.Test

class AnnotatedPagesTest {
    @Test
    fun listsPagesWithStrokesOrTextBoxesInOrderAndSkipsEmptyOnes() {
        val stroke = "stroke"
        val box = "box"
        val result = annotatedPages(
            strokes = mapOf(5 to listOf(stroke, stroke), 2 to emptyList(), 0 to listOf(stroke)),
            textBoxes = mapOf(5 to listOf(box), 3 to listOf(box)),
        )
        assertEquals(
            listOf(AnnotatedPage(0, 1, 0), AnnotatedPage(3, 0, 1), AnnotatedPage(5, 2, 1)),
            result,
        )
    }
}
