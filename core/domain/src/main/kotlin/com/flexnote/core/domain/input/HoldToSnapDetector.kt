package com.flexnote.core.domain.input

import kotlin.math.hypot

/**
 * Detects "draw then hold still" on an in-progress stroke. Feed samples in page points and milliseconds;
 * [shouldSnap] turns true once, after the pen rests within [HOLD_RADIUS_PT] of an anchor for [HOLD_MS]
 * and the stroke is at least [MIN_PATH_PT] long. Call [reset] at the start of each stroke.
 */
class HoldToSnapDetector {
    var shouldSnap: Boolean = false
        private set

    private var anchorX = 0f
    private var anchorY = 0f
    private var anchorT = 0L
    private var lastX = 0f
    private var lastY = 0f
    private var pathLength = 0f
    private var hasSample = false

    fun reset() {
        shouldSnap = false
        pathLength = 0f
        hasSample = false
    }

    /** Returns true only on the sample that triggers the snap; at most once per stroke. */
    fun onSample(xPt: Float, yPt: Float, tMs: Long): Boolean {
        if (!hasSample) {
            hasSample = true
            anchorX = xPt; anchorY = yPt; anchorT = tMs
            lastX = xPt; lastY = yPt
            return false
        }
        pathLength += hypot(xPt - lastX, yPt - lastY)
        lastX = xPt; lastY = yPt
        if (hypot(xPt - anchorX, yPt - anchorY) > HOLD_RADIUS_PT) {
            anchorX = xPt; anchorY = yPt; anchorT = tMs
            return false
        }
        if (!shouldSnap && pathLength >= MIN_PATH_PT && tMs - anchorT >= HOLD_MS) {
            shouldSnap = true
            return true
        }
        return false
    }

    companion object {
        const val HOLD_RADIUS_PT = 3f
        const val HOLD_MS = 450L
        const val MIN_PATH_PT = 12f
    }
}
