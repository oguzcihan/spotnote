package com.flexnote.core.domain.model

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class PageTintColorsTest {
    private fun night(c: Int) = PageTintColors.displayColor(c, PageTint.NIGHT, false)
    private fun r(c: Int) = (c shr 16) and 0xFF
    private fun g(c: Int) = (c shr 8) and 0xFF
    private fun b(c: Int) = c and 0xFF

    private fun applyMatrix(m: FloatArray, argb: Int): Int {
        val src = floatArrayOf(r(argb).toFloat(), g(argb).toFloat(), b(argb).toFloat(), (argb ushr 24).toFloat())
        val out = IntArray(4) { row ->
            val o = row * 5
            val v = m[o] * src[0] + m[o + 1] * src[1] + m[o + 2] * src[2] + m[o + 3] * src[3] + m[o + 4]
            Math.round(v).coerceIn(0, 255)
        }
        return (out[3] shl 24) or (out[0] shl 16) or (out[1] shl 8) or out[2]
    }

    @Test fun blackBecomesNearWhite() { assertTrue(r(night(0xFF000000.toInt())) >= 250) }
    @Test fun whiteBecomesNearBlack() { assertTrue(r(night(0xFFFFFFFF.toInt())) <= 5) }
    @Test fun blueKeepsBlueHue() {
        val c = night(0xFF0000FF.toInt())
        assertTrue(b(c) > r(c) && b(c) > g(c))
    }
    @Test fun redStaysReddish() {
        val c = night(0xFFFF0000.toInt())
        assertTrue(r(c) > g(c) && r(c) > b(c))
    }
    @Test fun alphaPreserved() { assertEquals(0x80, night(0x80123456.toInt()) ushr 24) }
    @Test fun normalSepiaAndLightAutoAreIdentity() {
        val c = 0xFF336699.toInt()
        assertEquals(c, PageTintColors.displayColor(c, PageTint.NORMAL, true))
        assertEquals(c, PageTintColors.displayColor(c, PageTint.SEPIA, true))
        assertEquals(c, PageTintColors.displayColor(c, PageTint.AUTO, false))
        assertEquals(night(c), PageTintColors.displayColor(c, PageTint.AUTO, true))
    }
    @Test fun matrixShapes() {
        assertNull(PageTintColors.pageColorMatrix(PageTint.NORMAL, true))
        assertNull(PageTintColors.pageColorMatrix(PageTint.AUTO, false))
        assertEquals(20, PageTintColors.pageColorMatrix(PageTint.NIGHT, false)!!.size)
        assertNotNull(PageTintColors.pageColorMatrix(PageTint.AUTO, true))
        val sepia = PageTintColors.pageColorMatrix(PageTint.SEPIA, false)!!
        assertEquals(0.96f, sepia[0], 0f); assertEquals(0.90f, sepia[6], 0f); assertEquals(0.78f, sepia[12], 0f)
    }
    @Test fun nightMatrixMatchesDisplayColor() {
        val m = PageTintColors.pageColorMatrix(PageTint.NIGHT, false)!!
        for (c in listOf(0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 0xFF0000FF.toInt(), 0xFFE53935.toInt(), 0x80336699.toInt())) {
            val a = applyMatrix(m, c); val d = night(c)
            assertTrue(abs(r(a) - r(d)) <= 1 && abs(g(a) - g(d)) <= 1 && abs(b(a) - b(d)) <= 1)
            assertEquals(c ushr 24, a ushr 24)
        }
    }
    @Test fun hueRowsSumToOne() {
        val m = PageTintColors.pageColorMatrix(PageTint.NIGHT, false)!!
        for (row in 0..2) assertEquals(-1f, m[row * 5] + m[row * 5 + 1] + m[row * 5 + 2], 0.01f)
        assertArrayEquals(floatArrayOf(0f, 0f, 0f, 1f, 0f), m.copyOfRange(15, 20), 0f)
    }
}
