package com.spotnote

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import com.spotnote.core.domain.model.DrawingTool
import com.spotnote.core.domain.model.PageTint
import com.spotnote.core.domain.model.PageTone
import com.spotnote.core.domain.model.StrokeSample
import com.spotnote.core.domain.model.StrokeStyle
import com.spotnote.core.domain.model.VectorStrokeRecord
import com.spotnote.ui.ink.AnnotationPainter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AnnotationPainterRobolectricTest {

    @Test
    fun inkFollowsTheCanvasTransformAndTapeCoversIt() {
        val bitmap = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap).apply {
            drawColor(Color.WHITE)
            scale(2f, 2f)
            translate(-100f, -100f)
        }
        val ink = line("ink", DrawingTool.PEN, Color.RED, 4f, 110f, 190f, z = 2)
        val tape = line("tape", DrawingTool.MASK, Color.BLUE, 10f, 160f, 190f, z = 1)

        AnnotationPainter().drawPage(canvas, listOf(tape, ink), emptyList())

        assertEquals(Color.RED, bitmap.getPixel(60, 100)) // Page point (130, 150).
        assertEquals(Color.BLUE, bitmap.getPixel(150, 100)) // Tape wins although the ink is newer.
        assertEquals(Color.WHITE, bitmap.getPixel(60, 60))
    }

    @Test
    fun nightToneDrawsBlackInkLightAndNormalToneLeavesItAlone() {
        fun pixelOfBlackInk(tone: PageTone): Int {
            val bitmap = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap).apply { drawColor(Color.GRAY) }
            AnnotationPainter().drawStroke(canvas, line("ink", DrawingTool.PEN, Color.BLACK, 10f, 20f, 80f, z = 1), tone = tone)
            return bitmap.getPixel(50, 150)
        }
        assertEquals(Color.BLACK, pixelOfBlackInk(PageTone.NONE))
        assertTrue(Color.red(pixelOfBlackInk(PageTone(PageTint.NIGHT))) > 240)
        assertEquals(Color.BLACK, pixelOfBlackInk(PageTone(PageTint.SEPIA)))
    }

    @Test
    fun premiumInkIsDrawnWithTheWidthOfItsNib() {
        fun inkHeight(nibRadians: Float, pressure: Float): Int {
            val bitmap = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap).apply { drawColor(Color.WHITE) }
            val samples = listOf(
                StrokeSample(40f, 100f, pressure, 0f, nibRadians),
                StrokeSample(160f, 100f, pressure, 0f, nibRadians, elapsedMillis = 5L),
            )
            val style = StrokeStyle(DrawingTool.PREMIUM_PEN, Color.RED, 20f, opacity = 1f)
            val box = VectorStrokeRecord.computeBoundingBox(samples, 20f)
            AnnotationPainter().drawStroke(canvas, VectorStrokeRecord("p", "d", 0, style, box, samples, 1L, 1L))
            return (0 until 200).count { bitmap.getPixel(100, it) != Color.WHITE }
        }
        val quarterTurn = (Math.PI / 2).toFloat()
        val broad = inkHeight(quarterTurn, pressure = 1f)
        assertEquals(34f, broad.toFloat(), 2f) // Long axis 1.7 x 20.
        assertEquals(11f, inkHeight(0f, pressure = 1f).toFloat(), 2f) // Short axis 0.55 x 20.
        assertTrue(inkHeight(quarterTurn, pressure = 0.2f) < broad / 2)
    }

    private fun line(id: String, tool: DrawingTool, color: Int, size: Float, x0: Float, x1: Float, z: Long): VectorStrokeRecord {
        val samples = listOf(StrokeSample(x0, 150f), StrokeSample(x1, 150f, elapsedMillis = 5L))
        val style = StrokeStyle(tool, color, size, opacity = 1f)
        return VectorStrokeRecord(id, "d", 0, style, VectorStrokeRecord.computeBoundingBox(samples, size), samples, 1L, z)
    }
}
