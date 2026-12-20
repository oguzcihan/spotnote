package com.spotnote

import com.spotnote.core.domain.model.DrawingTool
import com.spotnote.core.domain.model.ToolbarLayout
import com.spotnote.ui.settings.ToolbarEdit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class ToolbarEditTest {
    private val tools = ToolbarLayout.DEFAULT_TOOLS

    @Test
    fun moveReordersAndIgnoresBadIndices() {
        val moved = ToolbarEdit.move(tools, 0, 2)
        assertEquals(tools[1], moved[0])
        assertEquals(tools[0], moved[2])
        assertEquals(tools.size, moved.size)
        assertEquals(tools, ToolbarEdit.move(tools, 0, 99))
        assertEquals(tools, ToolbarEdit.move(tools, 3, 3))
    }

    @Test
    fun eraserCannotBeHidden() {
        assertFalse(ToolbarEdit.canHide(DrawingTool.ERASER))
        assertEquals(tools, ToolbarEdit.hide(tools, DrawingTool.ERASER))
    }

    @Test
    fun hideThenShowMovesToolBetweenLists() {
        val hiddenLasso = ToolbarEdit.hide(tools, DrawingTool.LASSO)
        assertFalse(DrawingTool.LASSO in hiddenLasso)
        assertEquals(listOf(DrawingTool.LASSO), ToolbarEdit.hidden(hiddenLasso))
        val shown = ToolbarEdit.show(hiddenLasso, DrawingTool.LASSO)
        assertEquals(DrawingTool.LASSO, shown.last())
        assertEquals(shown, ToolbarEdit.show(shown, DrawingTool.LASSO))
        assertEquals(tools, ToolbarEdit.show(tools, DrawingTool.PEN))
    }
}
