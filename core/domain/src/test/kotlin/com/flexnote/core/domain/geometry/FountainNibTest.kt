package com.flexnote.core.domain.geometry

import com.flexnote.core.domain.model.DrawingTool
import com.flexnote.core.domain.model.StrokeSample
import com.flexnote.core.domain.model.StrokeStyle
import com.flexnote.core.domain.model.VectorStrokeRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FountainNibTest {

    private class Piece(val x0: Float, val x1: Float, val width: Float)

    private fun line(vararg xs: Float, pressure: Float = 0.5f, sharpness: Float = 1f, tool: DrawingTool = DrawingTool.FOUNTAIN_PEN): VectorStrokeRecord {
        val samples = xs.map { StrokeSample(it, 0f, pressure, FountainNib.sharpnessToTilt(sharpness)) }
        return VectorStrokeRecord("s", "d", 0, StrokeStyle(tool, 0, 2f), VectorStrokeRecord.computeBoundingBox(samples, 2f), samples, 1L, 1L)
    }

    private fun pieces(stroke: VectorStrokeRecord) = buildList {
        assertTrue(VariableWidthInk.draw(stroke) { x0, _, x1, _, width -> add(Piece(x0, x1, width)) })
    }

    @Test
    fun sharpTipsTaperBothEndsWithoutSteps() {
        // Two distant samples: the taper has to appear between them all the same.
        val pieces = pieces(line(0f, 30f))
        val full = pieces.maxOf { it.width }
        assertEquals(2f, full, 1e-3f)
        assertTrue(pieces.first().width < full * 0.7f)
        assertTrue(pieces.last().width < full * 0.35f)
        pieces.zipWithNext().forEach { (a, b) ->
            assertEquals(a.x1, b.x0, 1e-3f)
            assertTrue(kotlin.math.abs(a.width - b.width) < full * 0.2f)
        }
        assertEquals(30f, pieces.last().x1, 1e-3f)
    }

    @Test
    fun roundTipsKeepTheFullWidthAndPressureSwellsTheLine() {
        assertTrue(pieces(line(0f, 30f, sharpness = 0f)).all { kotlin.math.abs(it.width - 2f) < 1e-3f })
        val light = pieces(line(0f, 30f, pressure = 0.1f, sharpness = 0f)).first().width
        val firm = pieces(line(0f, 30f, pressure = 0.9f, sharpness = 0f)).first().width
        assertTrue(firm > light * 2.5f)
    }

    @Test
    fun aDotStaysVisibleAndOtherToolsAreLeftAlone() {
        val dot = pieces(line(5f, sharpness = 0.5f)).single()
        assertTrue("dot of ${dot.width} pt", dot.width > 0.6f)
        assertFalse(VariableWidthInk.draw(line(0f, 30f, tool = DrawingTool.PEN)) { _, _, _, _, _ -> error("nothing to draw") })
    }
}
