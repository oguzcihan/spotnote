package com.spotnote.core.domain.geometry

import com.spotnote.core.domain.model.StrokeSample
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

class ShapeRecognizerTest {

    @Test
    fun nearlyHorizontalStrokeBecomesAnExactHorizontalLine() {
        val shape = ShapeRecognizer.recognize(outline(closed = false, 10f to 100f, 210f to 106f))!!
        assertEquals(ShapeKind.LINE, shape.kind)
        assertTrue(shape.samples.all { it.yPt == shape.samples[0].yPt })
    }

    @Test
    fun recognizesWobblyEllipseRectangleAndTriangle() {
        val ellipse = (0..80).map { i ->
            val t = 2 * PI * i / 80 + 0.7
            (200 + 90 * cos(t)).toFloat() to (200 + 50 * sin(t)).toFloat()
        }
        assertEquals(ShapeKind.ELLIPSE, ShapeRecognizer.recognize(jitter(ellipse))!!.kind)
        assertEquals(
            ShapeKind.RECTANGLE,
            ShapeRecognizer.recognize(outline(true, 50f to 50f, 200f to 54f, 203f to 150f, 48f to 147f))!!.kind,
        )
        assertEquals(
            ShapeKind.RECTANGLE,
            ShapeRecognizer.recognize(outline(true, 50f to 50f, 150f to 50f, 150f to 150f, 50f to 150f))!!.kind,
        )
        assertEquals(
            ShapeKind.TRIANGLE,
            ShapeRecognizer.recognize(outline(true, 100f to 40f, 180f to 180f, 20f to 175f))!!.kind,
        )
    }

    @Test
    fun shapeStartedMidEdgeHasNoExtraCorner() {
        val shape = ShapeRecognizer.recognize(
            outline(true, 120f to 50f, 200f to 50f, 200f to 150f, 50f to 150f, 50f to 50f),
        )!!
        assertEquals(ShapeKind.RECTANGLE, shape.kind)
    }

    @Test
    fun handwritingIsLeftAlone() {
        val wave = (0..100).map { i -> i * 2f to (100 + 20 * sin(i / 6.0)).toFloat() }
        assertNull(ShapeRecognizer.recognize(jitter(wave)))
    }

    @Test
    fun producedSamplesHaveStrictlyIncreasingTime() {
        val shape = ShapeRecognizer.recognize(outline(true, 50f to 50f, 200f to 50f, 200f to 150f, 50f to 150f))!!
        assertTrue(shape.samples.zipWithNext().all { (a, b) -> b.elapsedMillis > a.elapsedMillis })
    }

    private fun outline(closed: Boolean, vararg corners: Pair<Float, Float>): List<StrokeSample> {
        val ring = if (closed) corners.toList() + corners.first() else corners.toList()
        val pts = ring.zipWithNext().flatMap { (a, b) ->
            (0 until 25).map { s ->
                val t = s / 25f
                (a.first + (b.first - a.first) * t) to (a.second + (b.second - a.second) * t)
            }
        } + if (closed) emptyList() else listOf(corners.last())
        return jitter(pts)
    }

    private fun jitter(points: List<Pair<Float, Float>>): List<StrokeSample> {
        val random = Random(7)
        return points.mapIndexed { i, p ->
            StrokeSample(
                p.first + random.nextFloat() * 2f - 1f,
                p.second + random.nextFloat() * 2f - 1f,
                elapsedMillis = i * 8L,
            )
        }
    }
}
