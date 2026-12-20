package com.spotnote.core.domain.input

import kotlin.math.exp

/**
 * Smooths the input positions of one stroke with a time-based exponential moving average, so the
 * result does not depend on the digitizer's report rate. The time constant grows with the strength;
 * at 0 the input is returned unchanged and nothing is delayed. Not thread safe, one per gesture.
 */
class StrokeStabilizer {
    var x = 0f
        private set
    var y = 0f
        private set
    private var lastTimeMs = 0L
    private var started = false

    fun reset() {
        started = false
    }

    /** Feeds one raw sample; [x] and [y] then hold the smoothed position. The first sample is kept as it is. */
    fun filter(rawX: Float, rawY: Float, timeMs: Long, strength: Float) {
        val tau = strength.coerceIn(0f, 1f) * MAX_TIME_CONSTANT_MS
        if (!started || tau <= 0f) {
            x = rawX
            y = rawY
            lastTimeMs = timeMs
            started = true
            return
        }
        val dt = (timeMs - lastTimeMs).coerceAtLeast(0L)
        lastTimeMs = timeMs
        val alpha = 1f - exp(-dt / tau)
        x += (rawX - x) * alpha
        y += (rawY - y) * alpha
    }

    /** The pen lifts at its true position, so the stroke ends where the writer ended it. */
    fun finish(rawX: Float, rawY: Float) {
        x = rawX
        y = rawY
    }

    companion object {
        /** Time constant at full strength: a tip that stops is caught up after about 150 ms. */
        const val MAX_TIME_CONSTANT_MS = 50f
    }
}
