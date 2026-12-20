package com.spotnote.core.domain.geometry

import com.spotnote.core.domain.model.DrawingTool
import com.spotnote.core.domain.model.PdfPoint
import com.spotnote.core.domain.model.StrokeSample
import com.spotnote.core.domain.model.StrokeStyle
import com.spotnote.core.domain.model.VectorStrokeRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StrokeEditingTest {

    @Test
    fun partialEraserSplitsALongSegmentEvenWithoutSamplesUnderTheEraser() {
        val line = stroke("a", 0f to 50f, 100f to 50f)
        val runs = PartialEraser.erase(line, PdfPoint(50f, 40f), PdfPoint(50f, 60f), radiusPt = 5f)!!

        assertEquals(2, runs.size)
        assertEquals(44f, runs[0].last().xPt, 2f)
        assertEquals(56f, runs[1].first().xPt, 2f)
        assertTrue(runs.flatten().zipWithNext().all { (a, b) -> b.elapsedMillis >= a.elapsedMillis })
    }

    @Test
    fun partialEraserReportsUntouchedAndFullyErasedStrokes() {
        val line = stroke("a", 0f to 50f, 10f to 50f)
        assertNull(PartialEraser.erase(line, PdfPoint(50f, 90f), PdfPoint(60f, 90f), 5f))
        assertEquals(emptyList<Any>(), PartialEraser.erase(line, PdfPoint(0f, 50f), PdfPoint(10f, 50f), 5f))
    }

    @Test
    fun lassoSelectsStrokesMostlyInsideAConcaveLoop() {
        // "U" shaped loop: the middle stroke sits in the notch and must not be selected.
        val loop = listOf(0f to 0f, 30f to 0f, 30f to 70f, 60f to 70f, 60f to 0f, 90f to 0f, 90f to 100f, 0f to 100f)
            .map { PdfPoint(it.first, it.second) }
        val inside = stroke("in", 10f to 10f, 10f to 60f)
        val notch = stroke("notch", 45f to 10f, 45f to 60f)
        val mostlyOut = stroke("out", 85f to 50f, 120f to 50f, 160f to 50f)

        assertEquals(listOf("in"), LassoSelector.select(listOf(inside, notch, mostlyOut), loop).map { it.strokeId })
    }

    @Test
    fun translateMovesSamplesAndBounds() {
        val moved = StrokeEditing.translate(stroke("a", 0f to 0f, 10f to 10f), 5f, -3f)
        assertEquals(5f, moved.samples[0].xPt, 0f)
        assertEquals(VectorStrokeRecord.computeBoundingBox(moved.samples, 2f), moved.boundingBoxPt)
    }

    private fun stroke(id: String, vararg pts: Pair<Float, Float>): VectorStrokeRecord {
        val samples = pts.mapIndexed { i, p -> StrokeSample(p.first, p.second, elapsedMillis = i * 100L) }
        return VectorStrokeRecord(
            id, "doc", 0, StrokeStyle(DrawingTool.PEN, 0, 2f),
            VectorStrokeRecord.computeBoundingBox(samples, 2f), samples, 1L, 1L,
        )
    }
}
