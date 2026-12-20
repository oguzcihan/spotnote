package com.flexnote.core.domain.input

/** Decisions about raw pen and touch events that need no Android types. */
object PenInputRouting {

    /**
     * A lift that carries `MotionEvent.FLAG_CANCELED` (Android 13+) was not meant by the user, for
     * example a palm or a pen that the system took back. Such a lift must undo the gesture instead
     * of finishing it.
     */
    fun isCanceledLift(action: PointerAction, flagCanceled: Boolean): Boolean =
        flagCanceled && (action == PointerAction.UP || action == PointerAction.POINTER_UP)

    private val penDeviceWords = listOf("pen", "stylus", "pencil", "focus")

    /** Name of an input device that belongs to an active pen, as opposed to a game controller. */
    fun isPenDeviceName(name: String?): Boolean {
        val lower = name?.lowercase() ?: return false
        return penDeviceWords.any { it in lower }
    }
}
