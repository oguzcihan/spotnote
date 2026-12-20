package com.spotnote.core.domain.model

import kotlin.math.roundToInt

/**
 * Colour transforms for page tints.
 *
 * NIGHT is "invert, then rotate hue by 180 degrees": inversion flips lightness (black ink -> white) and the
 * rotation puts hues back, so blue stays blue and red stays reddish. The standard hue-rotation matrix with
 * luminance weights (0.213, 0.715, 0.072) at angle 180 degrees (cos = -1, sin = 0) is
 *
 *     H = [ -0.574  1.430  0.144 ]
 *         [  0.426  0.430  0.144 ]
 *         [  0.426  1.430 -0.856 ]
 *
 * Inversion is c' = 1 - c, so H(1 - c) = -H c + H*1 and every row of H sums to 1, giving the combined matrix
 * -H with a constant offset of 1 (255 in Android's 0..255 [android.graphics.ColorMatrix] layout).
 */
object PageTintColors {
    private const val WR = 0.213f
    private const val WG = 0.715f
    private const val WB = 0.072f

    /** 180 degree hue rotation (3x3, row-major) built from the general formula with cos = -1, sin = 0. */
    private val HUE_180: FloatArray = run {
        val c = -1f
        val s = 0f
        floatArrayOf(
            WR + c * (1 - WR) + s * -WR, WG + c * -WG + s * -WG, WB + c * -WB + s * (1 - WB),
            WR + c * -WR + s * 0.143f, WG + c * (1 - WG) + s * 0.140f, WB + c * -WB + s * -0.283f,
            WR + c * -WR + s * -(1 - WR), WG + c * -WG + s * WG, WB + c * (1 - WB) + s * WB,
        )
    }

    private val SEPIA_SCALE = floatArrayOf(0.96f, 0.90f, 0.78f)

    private fun isNight(tint: PageTint, systemDark: Boolean) =
        tint == PageTint.NIGHT || (tint == PageTint.AUTO && systemDark)

    /** Colour an ink/text colour is drawn with on a page using [tint]. Alpha is preserved. */
    fun displayColor(argb: Int, tint: PageTint, systemDark: Boolean): Int {
        if (!isNight(tint, systemDark)) return argb
        val matrix = nightMatrix()
        val r = (argb shr 16) and 0xFF
        val g = (argb shr 8) and 0xFF
        val b = argb and 0xFF
        fun channel(row: Int): Int {
            val o = row * 5
            val v = matrix[o] * r + matrix[o + 1] * g + matrix[o + 2] * b + matrix[o + 4]
            return v.roundToInt().coerceIn(0, 255)
        }
        return (argb and 0xFF000000.toInt()) or (channel(0) shl 16) or (channel(1) shl 8) or channel(2)
    }

    /**
     * Colour of paper-side chrome (fill, border) on a page using [tint]: the page matrix applied to [argb].
     * Unlike [displayColor] this also tints for SEPIA, because paper is part of the page bitmap's look.
     */
    fun pageColor(argb: Int, tint: PageTint, systemDark: Boolean): Int {
        if (isNight(tint, systemDark)) return displayColor(argb, PageTint.NIGHT, systemDark)
        if (tint != PageTint.SEPIA) return argb
        fun scale(shift: Int, k: Float) = (((argb shr shift) and 0xFF) * k).roundToInt().coerceIn(0, 255)
        return (argb and 0xFF000000.toInt()) or (scale(16, SEPIA_SCALE[0]) shl 16) or
            (scale(8, SEPIA_SCALE[1]) shl 8) or scale(0, SEPIA_SCALE[2])
    }

    /** 4x5 matrix in Android [android.graphics.ColorMatrix] layout for the PDF bitmap, or null for no filter. */
    fun pageColorMatrix(tint: PageTint, systemDark: Boolean): FloatArray? = when {
        isNight(tint, systemDark) -> nightMatrix()
        tint == PageTint.SEPIA -> floatArrayOf(
            SEPIA_SCALE[0], 0f, 0f, 0f, 0f,
            0f, SEPIA_SCALE[1], 0f, 0f, 0f,
            0f, 0f, SEPIA_SCALE[2], 0f, 0f,
            0f, 0f, 0f, 1f, 0f,
        )
        else -> null
    }

    private fun nightMatrix(): FloatArray {
        val h = HUE_180
        return floatArrayOf(
            -h[0], -h[1], -h[2], 0f, 255f,
            -h[3], -h[4], -h[5], 0f, 255f,
            -h[6], -h[7], -h[8], 0f, 255f,
            0f, 0f, 0f, 1f, 0f,
        )
    }
}

/**
 * How a page is toned on screen: [tint] resolved against the app theme ([systemDark], for AUTO).
 * Display only: stored colours, thumbnails and exports never see it.
 */
data class PageTone(val tint: PageTint = PageTint.NORMAL, val systemDark: Boolean = false) {
    /** Colour ink and text are drawn with. SEPIA leaves ink alone. */
    fun ink(argb: Int): Int = PageTintColors.displayColor(argb, tint, systemDark)

    /** Colour of paper fill and border. */
    fun paper(argb: Int): Int = PageTintColors.pageColor(argb, tint, systemDark)

    /** Matrix for the page bitmap, null when the page is shown as rendered. */
    val bitmapMatrix: FloatArray? get() = PageTintColors.pageColorMatrix(tint, systemDark)

    val isIdentity: Boolean get() = bitmapMatrix == null

    companion object {
        val NONE = PageTone()
    }
}
