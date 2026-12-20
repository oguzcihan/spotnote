package com.spotnote.core.domain.input

import kotlin.math.exp
import kotlin.math.hypot

/** User settings of the fountain pen. They only shape new ink; finished strokes never change. */
data class FountainPenSettings(
    /** How much the line swells and thins: 0 = even line, 0.5 = natural, 1 = expressive. */
    val pressureSensitivity: Float = 0.5f,
    /** 0 = round stroke ends, 1 = ends that run out to a point. */
    val tipSharpness: Float = 0.5f,
)

/**
 * Combines pen pressure and writing speed into the pressure stored with a fountain pen stroke: like
 * real ink, quick strokes get thinner and slow ones fuller. One instance follows one pen.
 */
class FountainPenInput {

    private var lastXDp = 0f
    private var lastYDp = 0f
    private var lastTimeMs = NO_TIME
    private var speedDpPerSecond = 0f

    /** Call at pen down, so that the way from the previous stroke does not count as speed. */
    fun reset() {
        lastTimeMs = NO_TIME
        speedDpPerSecond = 0f
    }

    /** Position is in screen dp: the speed of the hand matters, not the zoom of the page. */
    fun pressure(
        rawPressure: Float,
        xDp: Float,
        yDp: Float,
        timeMs: Long,
        settings: FountainPenSettings,
        calibratedFull: Float? = null,
    ): Float {
        followSpeed(xDp, yDp, timeMs)
        val quickness = ((speedDpPerSecond - SLOW_DP_PER_SECOND) / (FAST_DP_PER_SECOND - SLOW_DP_PER_SECOND)).coerceIn(0f, 1f)
        val natural = PremiumPenInput.pressure(rawPressure, NATURAL_CURVE, calibratedFull) * (1f - SPEED_THINNING * quickness)
        val contrast = settings.pressureSensitivity.coerceIn(0f, 1f) / 0.5f
        return (EVEN_PRESSURE + (natural - EVEN_PRESSURE) * contrast).coerceIn(0f, 1f)
    }

    private fun followSpeed(xDp: Float, yDp: Float, timeMs: Long) {
        val elapsed = timeMs - lastTimeMs
        if (lastTimeMs != NO_TIME && elapsed > 0) {
            val current = hypot(xDp - lastXDp, yDp - lastYDp) / elapsed * 1000f
            speedDpPerSecond += (current - speedDpPerSecond) * (1f - exp(-elapsed / SPEED_SMOOTHING_MS))
        } else if (lastTimeMs != NO_TIME) {
            return
        }
        lastXDp = xDp
        lastYDp = yDp
        lastTimeMs = timeMs
    }

    private companion object {
        const val NO_TIME = Long.MIN_VALUE

        /** Real handwriting on the Pad 7: median about 140 dp/s, quick strokes about 640 dp/s. */
        const val SLOW_DP_PER_SECOND = 80f
        const val FAST_DP_PER_SECOND = 700f
        const val SPEED_SMOOTHING_MS = 30f
        const val SPEED_THINNING = 0.5f

        /** Result of a typical grip, so that sensitivity changes the contrast and not the line weight. */
        const val EVEN_PRESSURE = 0.4f
        val NATURAL_CURVE = PremiumPenSettings()
    }
}
