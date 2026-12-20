package com.flexnote.core.domain.geometry

import com.flexnote.core.domain.input.LineStyle
import com.flexnote.core.domain.model.StrokeSample
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import kotlin.math.hypot
import org.junit.Test

class StrokeDashingTest {

    private fun horizontal(length: Float, step: Float = 1f): List<StrokeSample> =
        (0..(length / step).toInt()).map { StrokeSample(it * step, 5f, pressure = 0.4f, elapsedMillis = it.toLong()) }

    private fun length(piece: List<StrokeSample>) =
        piece.zipWithNext().sumOf { (a, b) -> hypot(b.xPt - a.xPt, b.yPt - a.yPt).toDouble() }.toFloat()

    @Test
    fun solidIsReturnedWhole() {
        val line = horizontal(100f)
        assertEquals(listOf(line), StrokeDashing.split(line, 2f, LineStyle.SOLID))
    }

    @Test
    fun dashesAreThreeWidthsLongWithGapsOfTwo() {
        val pieces = StrokeDashing.split(horizontal(100f), 2f, LineStyle.DASHED)
        assertTrue(pieces.size >= 10)
        pieces.dropLast(1).forEach { assertEquals(6f, length(it), 0.01f) }
        assertEquals(0f, pieces[0].first().xPt, 0.001f)
        // Dash 6, gap 4: the next one starts at 10.
        assertEquals(10f, pieces[1].first().xPt, 0.01f)
    }

    @Test
    fun dotsAreOneWidthLongWithGapsOfOneAndAHalf() {
        val pieces = StrokeDashing.split(horizontal(100f), 2f, LineStyle.DOTTED)
        pieces.dropLast(1).forEach { assertEquals(2f, length(it), 0.01f) }
        assertEquals(5f, pieces[1].first().xPt, 0.01f)
    }

    @Test
    fun piecesFollowACurveAndKeepVertices() {
        val bend = listOf(StrokeSample(0f, 0f), StrokeSample(4f, 0f), StrokeSample(4f, 10f))
        val pieces = StrokeDashing.split(bend, 2f, LineStyle.DASHED)
        // The dash across the corner (first dash, 0 to 6 along the path) holds the corner point.
        val corner = pieces.first { p -> p.any { it.xPt == 4f && it.yPt == 0f } }
        assertTrue(corner.size >= 3)
        assertTrue(pieces.all { it.size >= 2 })
    }

    @Test
    fun aStrokeShorterThanOneDashStaysWhole() {
        val tiny = horizontal(4f)
        assertEquals(listOf(tiny), StrokeDashing.split(tiny, 2f, LineStyle.DASHED))
    }

    @Test
    fun interpolatedSamplesKeepPressureAndTime() {
        val pieces = StrokeDashing.split(horizontal(40f, step = 10f), 2f, LineStyle.DASHED)
        assertEquals(0.4f, pieces[1].first().pressure, 1e-4f)
        assertEquals(1L, pieces[1].first().elapsedMillis)
    }

    @Test
    fun straightStrokeRunsFromFirstToLastWithEvenPressure() {
        val wobbly = listOf(
            StrokeSample(0f, 0f, pressure = 0.2f), StrokeSample(30f, 12f, pressure = 0.6f),
            StrokeSample(60f, -9f, pressure = 0.4f), StrokeSample(100f, 0f, pressure = 0.4f),
        )
        val straight = StraightStroke.from(wobbly)
        assertEquals(0f, straight.first().yPt, 0f)
        assertEquals(100f, straight.last().xPt, 1e-3f)
        assertTrue(straight.all { it.yPt == 0f })
        assertTrue(straight.all { it.pressure == straight.first().pressure })
        assertEquals(0.4f, straight.first().pressure, 1e-4f)
        assertTrue(straight.size > 40)
    }

    @Test
    fun aSinglePointStaysAsItIs() {
        val dot = listOf(StrokeSample(1f, 1f))
        assertEquals(dot, StraightStroke.from(dot))
    }
}
