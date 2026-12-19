package com.flexnote.core.domain.input

import kotlin.math.hypot

/** High-level chorded finger tap commands inspired by Flexcil ergonomics. */
enum class MultiFingerTapAction {
    UNDO,
    REDO,
}

/**
 * Recognizes 2-finger tap (Undo) and 3-finger tap (Redo) without:
 * - Emitting premature 2-finger Undo while a 3-finger Redo chord is landing.
 * - Firing during pinch-to-zoom or panning drags.
 *
 * Evaluation occurs strictly when the final finger lifts within [maxTapDurationMs],
 * all chord fingers arrived within [chordWindowMs], and no finger moved beyond [touchSlopPx].
 */
class MultiFingerTapDetector(
    private val touchSlopPx: Float = DEFAULT_TOUCH_SLOP_PX,
    private val maxTapDurationMs: Long = DEFAULT_MAX_TAP_DURATION_MS,
    private val chordWindowMs: Long = DEFAULT_CHORD_WINDOW_MS,
) {
    private val activeDownPositions = HashMap<Int, Pair<Float, Float>>()
    private var peakPointerCount = 0
    private var firstDownTimeMs = 0L
    private var lastAdditionalDownTimeMs = 0L
    private var invalidated = false
    private var activeSequence = false

    fun onFingerPointerEvent(
        action: PointerAction,
        pointerId: Int,
        eventTimeMs: Long,
        xPx: Float,
        yPx: Float,
    ): MultiFingerTapAction? {
        return when (action) {
            PointerAction.DOWN -> {
                reset()
                activeSequence = true
                firstDownTimeMs = eventTimeMs
                lastAdditionalDownTimeMs = eventTimeMs
                activeDownPositions[pointerId] = xPx to yPx
                peakPointerCount = 1
                null
            }
            PointerAction.POINTER_DOWN -> {
                if (!activeSequence) return null
                activeDownPositions[pointerId] = xPx to yPx
                if (activeDownPositions.size > peakPointerCount) {
                    peakPointerCount = activeDownPositions.size
                    lastAdditionalDownTimeMs = eventTimeMs
                    if (lastAdditionalDownTimeMs - firstDownTimeMs > chordWindowMs) {
                        invalidated = true
                    }
                }
                if (peakPointerCount > 3) {
                    invalidated = true
                }
                null
            }
            PointerAction.MOVE -> {
                if (!activeSequence || invalidated) return null
                val start = activeDownPositions[pointerId] ?: return null
                val dist = hypot(xPx - start.first, yPx - start.second)
                if (dist > touchSlopPx) {
                    invalidated = true
                }
                null
            }
            PointerAction.POINTER_UP -> {
                if (!activeSequence) return null
                activeDownPositions.remove(pointerId)
                null
            }
            PointerAction.UP -> {
                if (!activeSequence) return null
                val durationMs = eventTimeMs - firstDownTimeMs
                val chordSpreadMs = lastAdditionalDownTimeMs - firstDownTimeMs
                val result = if (
                    !invalidated &&
                    durationMs in 0L..maxTapDurationMs &&
                    chordSpreadMs in 0L..chordWindowMs
                ) {
                    when (peakPointerCount) {
                        2 -> MultiFingerTapAction.UNDO
                        3 -> MultiFingerTapAction.REDO
                        else -> null
                    }
                } else {
                    null
                }
                reset()
                result
            }
            PointerAction.CANCEL -> {
                reset()
                null
            }
            PointerAction.HOVER_ENTER,
            PointerAction.HOVER_MOVE,
            PointerAction.HOVER_EXIT,
            -> null
        }
    }

    /** Convenience overload for batch-updating multiple pointer coordinates on MOVE events. */
    fun onFingerMoveSample(pointerId: Int, xPx: Float, yPx: Float) {
        if (!activeSequence || invalidated) return
        val start = activeDownPositions[pointerId] ?: return
        if (hypot(xPx - start.first, yPx - start.second) > touchSlopPx) {
            invalidated = true
        }
    }

    fun cancel() {
        reset()
    }

    private fun reset() {
        activeDownPositions.clear()
        peakPointerCount = 0
        firstDownTimeMs = 0L
        lastAdditionalDownTimeMs = 0L
        invalidated = false
        activeSequence = false
    }

    companion object {
        const val DEFAULT_TOUCH_SLOP_PX = 36f
        const val DEFAULT_MAX_TAP_DURATION_MS = 250L
        const val DEFAULT_CHORD_WINDOW_MS = 85L
    }
}
