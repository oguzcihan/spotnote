package com.flexnote.core.domain.input

/** Normalized tool kind mapped from Android `MotionEvent.getToolType`. */
enum class ToolKind {
    STYLUS,
    ERASER,
    FINGER,
    MOUSE,
    UNKNOWN,
}

/** Normalized action mapped from Android `MotionEvent.actionMasked`. */
enum class PointerAction {
    DOWN,
    POINTER_DOWN,
    MOVE,
    POINTER_UP,
    UP,
    CANCEL,
    HOVER_ENTER,
    HOVER_MOVE,
    HOVER_EXIT,
}

/** Pure-Kotlin input packet decoupled from `android.view.MotionEvent`. */
data class PointerPacket(
    val action: PointerAction,
    val toolType: ToolKind,
    val pointerId: Int,
    val eventTimeMs: Long,
    val xPx: Float,
    val yPx: Float,
    val touchMajorPx: Float = 0f,
    val buttonState: Int = 0,
    val pointerCount: Int = 1,
)

/**
 * Output of [StylusDisambiguator.classify].
 */
sealed interface DisambiguationDecision {
    /** Route packet to active stylus ink/eraser/excerpt engine. */
    data class RouteStylus(
        val isHover: Boolean,
        val cancelInFlightFingerGesture: Boolean,
    ) : DisambiguationDecision

    /** Route packet to finger navigation / pinch-zoom / multi-finger tap detectors. */
    data object RouteFinger : DisambiguationDecision

    /** Drop packet due to palm rejection or unsupported tool noise. */
    data class RejectPalm(val reason: String) : DisambiguationDecision
}

/**
 * Deterministic stylus-vs-finger disambiguation and palm rejection state machine.
 *
 * Guarantees:
 * - Active stylus (`STYLUS`, `ERASER`) never triggers finger paging or pinch-zoom.
 * - Finger contacts are suppressed while the stylus is touching, hovering, or within
 *   [palmCooldownMs] after stylus lift/hover exit.
 * - When a stylus lands while a spurious palm finger gesture is active, the router instructs
 *   the caller to cancel the in-flight finger gesture immediately.
 * - Oversized single-finger contacts exceeding [palmTouchMajorThresholdPx] are rejected.
 */
class StylusDisambiguator(
    private val palmCooldownMs: Long = DEFAULT_PALM_COOLDOWN_MS,
    private val palmTouchMajorThresholdPx: Float = DEFAULT_PALM_TOUCH_MAJOR_PX,
) {
    var isStylusDown: Boolean = false
        private set

    var isStylusHovering: Boolean = false
        private set

    var isFingerGestureActive: Boolean = false
        private set

    private var lastStylusActivityTimeMs: Long = Long.MIN_VALUE

    fun isStylusEngaged(eventTimeMs: Long): Boolean {
        if (isStylusDown) return true
        if (lastStylusActivityTimeMs == Long.MIN_VALUE) return false
        val elapsed = eventTimeMs - lastStylusActivityTimeMs
        // A pen in range keeps emitting hover packets; silence means HOVER_EXIT went elsewhere.
        if (isStylusHovering && elapsed <= HOVER_TIMEOUT_MS) return true
        return elapsed in 0L..palmCooldownMs
    }

    fun classify(packet: PointerPacket): DisambiguationDecision {
        return when (packet.toolType) {
            ToolKind.STYLUS, ToolKind.ERASER -> handleStylus(packet)
            ToolKind.FINGER -> handleFinger(packet)
            ToolKind.MOUSE -> DisambiguationDecision.RouteFinger
            ToolKind.UNKNOWN -> DisambiguationDecision.RejectPalm("unknown_tool")
        }
    }

    fun reset() {
        isStylusDown = false
        isStylusHovering = false
        isFingerGestureActive = false
        lastStylusActivityTimeMs = Long.MIN_VALUE
    }

    private fun handleStylus(packet: PointerPacket): DisambiguationDecision {
        lastStylusActivityTimeMs = packet.eventTimeMs
        val shouldCancelFinger = isFingerGestureActive && packet.action in setOf(
            PointerAction.DOWN,
            PointerAction.POINTER_DOWN,
            PointerAction.HOVER_ENTER,
        )
        if (shouldCancelFinger) {
            isFingerGestureActive = false
        }

        return when (packet.action) {
            PointerAction.DOWN, PointerAction.POINTER_DOWN -> {
                isStylusDown = true
                DisambiguationDecision.RouteStylus(isHover = false, cancelInFlightFingerGesture = shouldCancelFinger)
            }
            PointerAction.MOVE -> {
                isStylusDown = true
                DisambiguationDecision.RouteStylus(isHover = false, cancelInFlightFingerGesture = false)
            }
            // POINTER_UP: the pen lifted while a resting palm keeps the gesture stream alive.
            PointerAction.UP, PointerAction.CANCEL, PointerAction.POINTER_UP -> {
                isStylusDown = false
                DisambiguationDecision.RouteStylus(isHover = false, cancelInFlightFingerGesture = false)
            }
            PointerAction.HOVER_ENTER, PointerAction.HOVER_MOVE -> {
                isStylusHovering = true
                DisambiguationDecision.RouteStylus(isHover = true, cancelInFlightFingerGesture = shouldCancelFinger)
            }
            PointerAction.HOVER_EXIT -> {
                isStylusHovering = false
                DisambiguationDecision.RouteStylus(isHover = true, cancelInFlightFingerGesture = false)
            }
        }
    }

    private fun handleFinger(packet: PointerPacket): DisambiguationDecision {
        if (packet.action == PointerAction.CANCEL) {
            isFingerGestureActive = false
            return DisambiguationDecision.RouteFinger
        }

        if (isStylusDown) {
            isFingerGestureActive = false
            return DisambiguationDecision.RejectPalm("stylus_down")
        }
        if (isStylusEngaged(packet.eventTimeMs)) {
            isFingerGestureActive = false
            return DisambiguationDecision.RejectPalm(if (isStylusHovering) "stylus_hover" else "stylus_cooldown")
        }
        isStylusHovering = false

        if (packet.pointerCount == 1 && packet.touchMajorPx > palmTouchMajorThresholdPx) {
            isFingerGestureActive = false
            return DisambiguationDecision.RejectPalm("palm_touch_major")
        }

        when (packet.action) {
            PointerAction.DOWN, PointerAction.POINTER_DOWN, PointerAction.MOVE -> {
                isFingerGestureActive = true
            }
            PointerAction.UP -> {
                isFingerGestureActive = false
            }
            PointerAction.POINTER_UP,
            PointerAction.HOVER_ENTER,
            PointerAction.HOVER_MOVE,
            PointerAction.HOVER_EXIT,
            PointerAction.CANCEL,
            -> Unit
        }
        return DisambiguationDecision.RouteFinger
    }

    companion object {
        const val DEFAULT_PALM_COOLDOWN_MS = 180L
        const val HOVER_TIMEOUT_MS = 1_500L
        const val DEFAULT_PALM_TOUCH_MAJOR_PX = 96f
    }
}
