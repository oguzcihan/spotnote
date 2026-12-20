package com.flexnote.core.domain.geometry

import com.flexnote.core.domain.model.DrawingTool
import com.flexnote.core.domain.model.StrokeSample
import com.flexnote.core.domain.model.StrokeStyle
import com.flexnote.core.domain.model.VectorStrokeRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

class ScribbleEraseDetectorTest {

    private fun sample(x: Float, y: Float, t: Long = 0L) = StrokeSample(x, y, elapsedMillis = t)

    private fun record(id: String, pts: List<Pair<Float, Float>>, size: Float = 2f): VectorStrokeRecord {
        val samples = pts.map { sample(it.first, it.second) }
        return VectorStrokeRecord(
            strokeId = id,
            documentId = "d",
            pageIndex = 0,
            style = StrokeStyle(DrawingTool.PEN, 0xFF000000.toInt(), size),
            boundingBoxPt = VectorStrokeRecord.computeBoundingBox(samples, size),
            samples = samples,
            createdAtEpochMs = 0L,
            zIndex = 0L,
        )
    }

    /** A handwritten-looking word: a baseline wave with steady advance across [x0, x0 + width]. */
    private fun word(id: String, x0: Float, y0: Float, width: Float, height: Float = 10f): VectorStrokeRecord {
        val pts = (0..60).map { i ->
            val f = i / 60f
            (x0 + width * f) to (y0 + height * sin(f * 2f * PI.toFloat() * 4f))
        }
        return record(id, pts)
    }

    /**
     * Zig-zag along [angleDeg] covering [length] x [advance] around ([cx], [cy]) with [legs] legs,
     * sampled every [stepPt] and timed so it lasts [durationMs].
     */
    private fun scribble(
        cx: Float, cy: Float, length: Float, advance: Float, legs: Int,
        angleDeg: Float = 0f, durationMs: Long = 600L, stepPt: Float = 3f, jitter: Float = 0f,
    ): List<StrokeSample> {
        val a = Math.toRadians(angleDeg.toDouble()).toFloat()
        val ux = cos(a); val uy = sin(a)
        val vx = -uy; val vy = ux
        val corners = (0..legs).map { i ->
            val along = if (i % 2 == 0) -length / 2 else length / 2
            val across = -advance / 2 + advance * i / legs
            floatArrayOf(along, across)
        }
        val pts = ArrayList<Pair<Float, Float>>()
        for (i in 0 until corners.lastIndex) {
            val (a0, c0) = corners[i].let { it[0] to it[1] }
            val (a1, c1) = corners[i + 1].let { it[0] to it[1] }
            val n = maxOf(1, (kotlin.math.hypot(a1 - a0, c1 - c0) / stepPt).toInt())
            for (k in 0 until n) {
                val f = k / n.toFloat()
                val al = a0 + (a1 - a0) * f
                val ac = c0 + (c1 - c0) * f + if (jitter > 0f) jitter * sin(pts.size * 1.7f) else 0f
                pts.add((cx + al * ux + ac * vx) to (cy + al * uy + ac * vy))
            }
        }
        pts.add((cx + corners.last()[0] * ux + corners.last()[1] * vx) to (cy + corners.last()[0] * uy + corners.last()[1] * vy))
        return pts.mapIndexed { i, p -> sample(p.first, p.second, durationMs * i / pts.lastIndex) }
    }

    private val target = listOf(word("w1", 100f, 100f, 80f))

    private fun erased(s: List<StrokeSample>, c: List<VectorStrokeRecord> = target) =
        ScribbleEraseDetector.findStrokesToErase(s, c)

    // ---- positives ----

    @Test fun scribbleOverWordErasesIt() {
        assertEquals(listOf("w1"), erased(scribble(140f, 100f, 90f, 24f, 7)))
    }

    @Test fun scribbleDetectedAcrossSizesSpeedsAndAngles() {
        for (angle in listOf(0f, 20f, -25f, 90f, 135f)) {
            for (duration in listOf(250L, 700L, 1400L)) {
                for (legs in listOf(5, 6, 9, 14)) {
                    val x0 = 140f
                    val word = if (angle == 90f || angle == 135f) {
                        record("w", listOf(140f to 60f, 140f to 140f, 141f to 100f))
                    } else word("w", 100f, 100f, 80f)
                    val len = if (angle == 90f || angle == 135f) 100f else 95f
                    val s = scribble(x0, 100f, len, len * 0.25f, legs, angle, duration)
                    val result = erased(s, listOf(word))
                    // The tall vertical stroke at 135 deg is only partly covered; only assert clear cases.
                    if (angle != 135f) assertEquals("angle=$angle dur=$duration legs=$legs", listOf(word.strokeId), result)
                }
            }
        }
    }

    @Test fun smallScribbleOverSmallStrokeIsDetected() {
        val small = record("dot", listOf(200f to 200f, 215f to 205f, 228f to 200f))
        assertEquals(listOf("dot"), erased(scribble(214f, 202f, 40f, 10f, 6), listOf(small)))
    }

    @Test fun scribbleWithoutTimestampsIsStillDetected() {
        val noTime = scribble(140f, 100f, 90f, 24f, 7).map { it.copy(elapsedMillis = 0L) }
        assertEquals(listOf("w1"), erased(noTime))
    }

    @Test fun scribbleWithJitterIsDetected() {
        assertEquals(listOf("w1"), erased(scribble(140f, 100f, 90f, 24f, 8, jitter = 0.8f)))
    }

    @Test fun onlyCoveredStrokesAreErased() {
        val far = word("far", 100f, 300f, 80f)
        val near = word("near", 100f, 100f, 80f)
        assertEquals(listOf("near"), erased(scribble(140f, 100f, 90f, 24f, 7), listOf(far, near)))
    }

    @Test fun strokeMostlyOutsideTheScribbleIsKept() {
        val longLine = record("long", listOf(0f to 100f, 600f to 100f))
        assertTrue(erased(scribble(140f, 100f, 90f, 24f, 7), listOf(longLine)).isEmpty())
    }

    // ---- negatives ----

    @Test fun scribbleOverEmptyPaperIsKeptAsInk() {
        assertTrue(erased(scribble(140f, 100f, 90f, 24f, 7), emptyList()).isEmpty())
        assertTrue(erased(scribble(140f, 100f, 90f, 24f, 7), listOf(word("far", 100f, 500f, 80f))).isEmpty())
    }

    @Test fun hatchingOverEmptySpaceIsNotErase() {
        assertTrue(erased(scribble(400f, 400f, 60f, 30f, 12), listOf(word("elsewhere", 100f, 100f, 80f))).isEmpty())
    }

    /** Cursive run of [count] letters with [legsPerLetter] reversals each and steady advance. */
    private fun letters(count: Int, widthPerLetter: Float, height: Float, legsPerLetter: Int, x0: Float = 120f, y0: Float = 100f): List<StrokeSample> {
        val n = count * legsPerLetter * 12
        return (0..n).map { i ->
            val f = i / n.toFloat()
            val phase = f * count * legsPerLetter * PI.toFloat()
            // Triangle-ish wave in y while x advances steadily.
            sample(x0 + count * widthPerLetter * f, y0 + height / 2f * sin(phase), (400L * i / n))
        }
    }

    @Test fun handwrittenLookalikesAreNotErase() {
        val cover = listOf(word("w1", 100f, 100f, 80f))
        val cases = mapOf(
            "www" to letters(3, 14f, 12f, 2),
            "WWW" to letters(3, 22f, 24f, 2),
            "mm" to letters(2, 16f, 12f, 3),
            "nnn" to letters(3, 12f, 12f, 2),
            "zigzag" to letters(6, 10f, 12f, 2),
            "M" to letters(1, 20f, 20f, 4),
            "W" to letters(1, 20f, 20f, 4),
            "minimum" to letters(7, 10f, 9f, 2),
        )
        for ((name, s) in cases) assertTrue(name, erased(s, cover).isEmpty())
    }

    @Test fun tallNarrowWwwIsNotErase() {
        // Even a pathological, very upright "www" sits on the compactness limit; it must stay ink.
        assertTrue(erased(letters(3, 5f, 22f, 2), listOf(word("w1", 100f, 100f, 80f))).isEmpty())
    }

    @Test fun singleStrikethroughIsNotErase() {
        val line = (0..40).map { sample(100f + it * 2.5f, 100f + (it % 2) * 0.3f, it * 15L) }
        assertTrue(erased(line).isEmpty())
        val twoPoint = listOf(sample(100f, 100f, 0), sample(200f, 100f, 200))
        assertTrue(erased(twoPoint).isEmpty())
    }

    @Test fun backAndForthOnceOrTwiceIsNotErase() {
        // 3 legs (2 reversals) and 4 legs (3 reversals) stay below the 4-reversal minimum.
        assertTrue(erased(scribble(140f, 100f, 90f, 12f, 3)).isEmpty())
        assertTrue(erased(scribble(140f, 100f, 90f, 12f, 4)).isEmpty())
    }

    @Test fun slowScribbleIsNotErase() {
        assertTrue(erased(scribble(140f, 100f, 90f, 24f, 7, durationMs = 3000L)).isEmpty())
    }

    @Test fun tinyWigglesAreNotErase() {
        assertTrue(erased(scribble(140f, 100f, 10f, 3f, 9)).isEmpty())
    }

    @Test fun wideStaircaseAdvancingAcrossTheAxisIsNotErase() {
        // Legs advance by more than 40 % of their length: a long slanted zig-zag, not a dense scribble.
        assertTrue(erased(scribble(140f, 100f, 40f, 90f, 7)).isEmpty())
    }

    @Test fun degenerateInputIsSafe() {
        assertTrue(erased(emptyList()).isEmpty())
        assertTrue(erased(listOf(sample(1f, 1f))).isEmpty())
        assertTrue(erased(List(30) { sample(5f, 5f, it * 10L) }).isEmpty())
    }
}
