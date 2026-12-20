package com.spotnote.core.domain.layout

/** How the notes are shown next to the document being read. */
enum class NotesPresentation {
    /** Split view: the notes take a share of the workspace. */
    DOCKED,

    /** A card over the document; the reader keeps the full workspace. */
    FLOATING;

    companion object {
        /** Narrower workspaces have no room for a card over the page. */
        const val MIN_FLOATING_WORKSPACE_DP = 600f

        /** Unknown ([widthDp] is NaN) counts as wide enough, so the first frame does not flip presentations. */
        fun canFloat(widthDp: Float): Boolean = !(widthDp < MIN_FLOATING_WORKSPACE_DP)

        /** What is shown for the [wanted] presentation in a workspace [widthDp] wide. */
        fun resolve(wanted: NotesPresentation, widthDp: Float): NotesPresentation =
            if (wanted == FLOATING && !canFloat(widthDp)) DOCKED else wanted
    }
}

/** Plain rectangle, in whatever unit the caller works in (pixels in the UI). */
data class FloatRect(val left: Float, val top: Float, val width: Float, val height: Float) {
    val right: Float get() = left + width
    val bottom: Float get() = top + height
}

/**
 * Position and size of the floating window as fractions of the workspace, so that it survives
 * rotation and a changed window size.
 */
data class FloatingWindowFractions(
    val left: Float = DEFAULT_LEFT,
    val top: Float = DEFAULT_TOP,
    val width: Float = DEFAULT_WIDTH,
    val height: Float = DEFAULT_HEIGHT,
) {
    companion object {
        const val DEFAULT_WIDTH = 0.45f
        const val DEFAULT_HEIGHT = 0.55f
        const val DEFAULT_LEFT = 1f - DEFAULT_WIDTH - 0.02f
        const val DEFAULT_TOP = (1f - DEFAULT_HEIGHT) / 2f
    }
}

/** Pure bounds arithmetic of the floating notes window. */
object FloatingWindowBounds {
    const val MIN_WIDTH_DP = 280f
    const val MIN_HEIGHT_DP = 320f

    /** Moves [rect] by the drag, keeping it inside the area. */
    fun move(rect: FloatRect, dx: Float, dy: Float, areaWidth: Float, areaHeight: Float): FloatRect =
        clampPosition(rect.copy(left = rect.left + dx, top = rect.top + dy), areaWidth, areaHeight)

    /** Drags the bottom-right corner: the top-left stays, the size is limited by the minimum and the area. */
    fun resize(
        rect: FloatRect,
        dx: Float,
        dy: Float,
        areaWidth: Float,
        areaHeight: Float,
        minWidth: Float,
        minHeight: Float,
    ): FloatRect = clamp(rect.copy(width = rect.width + dx, height = rect.height + dy), areaWidth, areaHeight, minWidth, minHeight)

    /** Size within the minimum and the area (the area wins when it is smaller than the minimum), then position inside. */
    fun clamp(rect: FloatRect, areaWidth: Float, areaHeight: Float, minWidth: Float, minHeight: Float): FloatRect {
        val width = rect.width.coerceIn(minOf(minWidth, areaWidth), areaWidth.coerceAtLeast(0f))
        val height = rect.height.coerceIn(minOf(minHeight, areaHeight), areaHeight.coerceAtLeast(0f))
        return clampPosition(rect.copy(width = width, height = height), areaWidth, areaHeight)
    }

    fun clampPosition(rect: FloatRect, areaWidth: Float, areaHeight: Float): FloatRect = rect.copy(
        left = rect.left.coerceIn(0f, (areaWidth - rect.width).coerceAtLeast(0f)),
        top = rect.top.coerceIn(0f, (areaHeight - rect.height).coerceAtLeast(0f)),
    )

    fun toRect(f: FloatingWindowFractions, areaWidth: Float, areaHeight: Float, minWidth: Float, minHeight: Float): FloatRect =
        clamp(
            FloatRect(f.left * areaWidth, f.top * areaHeight, f.width * areaWidth, f.height * areaHeight),
            areaWidth, areaHeight, minWidth, minHeight,
        )

    fun toFractions(rect: FloatRect, areaWidth: Float, areaHeight: Float): FloatingWindowFractions {
        if (areaWidth <= 0f || areaHeight <= 0f) return FloatingWindowFractions()
        return FloatingWindowFractions(rect.left / areaWidth, rect.top / areaHeight, rect.width / areaWidth, rect.height / areaHeight)
    }

    /** Stored values are untrusted: NaN or out-of-range fractions fall back to the defaults. */
    fun sanitize(f: FloatingWindowFractions): FloatingWindowFractions {
        val ok = listOf(f.left, f.top, f.width, f.height).all { it.isFinite() } &&
            f.width in 0.05f..1f && f.height in 0.05f..1f && f.left in 0f..1f && f.top in 0f..1f
        return if (ok) f else FloatingWindowFractions()
    }
}
