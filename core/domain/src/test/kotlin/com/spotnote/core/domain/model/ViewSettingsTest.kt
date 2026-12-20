package com.spotnote.core.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ViewSettingsTest {
    @Test fun defaults() {
        val s = ViewSettings()
        assertEquals(ScrollAxis.HORIZONTAL, s.scrollAxis)
        assertEquals(PageLayout.SINGLE, s.pageLayout)
        assertTrue(s.coverAlone && s.pressureWidth && s.holdToSnap && s.tapeAnswerPopup)
        assertEquals(PageTint.NORMAL, s.pageTint)
        assertEquals(12, ToolbarLayout.DEFAULT.penSlots)
    }

    @Test fun encodeUsesNames() {
        assertEquals("ERASER,LASSO", ToolbarLayout.encode(listOf(DrawingTool.ERASER, DrawingTool.LASSO)))
    }

    @Test fun roundTripKeepsOrder() {
        val tools = listOf(DrawingTool.LASSO, DrawingTool.ERASER, DrawingTool.MASK)
        assertEquals(tools, ToolbarLayout.decode(ToolbarLayout.encode(tools)))
    }

    @Test fun decodeDropsUnknownAndDuplicates() {
        assertEquals(
            listOf(DrawingTool.LASSO, DrawingTool.ERASER),
            ToolbarLayout.decode("LASSO,BOGUS,LASSO,ERASER,PEN"),
        )
    }

    @Test fun decodeForcesEraserAtDefaultPosition() {
        val decoded = ToolbarLayout.decode("LASSO,MASK")
        assertEquals(listOf(DrawingTool.LASSO, DrawingTool.ERASER, DrawingTool.MASK).size, decoded.size)
        assertTrue(DrawingTool.ERASER in decoded)
        assertEquals(listOf(DrawingTool.LASSO, DrawingTool.ERASER, DrawingTool.MASK), decoded)
    }

    @Test fun emptyOrInvalidIsDefault() {
        assertEquals(ToolbarLayout.DEFAULT_TOOLS, ToolbarLayout.decode(""))
        assertEquals(ToolbarLayout.DEFAULT_TOOLS, ToolbarLayout.decode(null))
        assertEquals(ToolbarLayout.DEFAULT_TOOLS, ToolbarLayout.decode("X,Y"))
    }

    @Test fun penSlotsClamped() {
        assertEquals(1, ToolbarLayout.clampPenSlots(0))
        assertEquals(12, ToolbarLayout.clampPenSlots(99))
    }
}
