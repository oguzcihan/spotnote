package com.spotnote.core.domain.input

import com.spotnote.core.domain.model.DrawingTool

/**
 * User-configurable actions bindable to active stylus barrel buttons or OEM `KeyEvent` codes.
 */
enum class StylusShortcutAction(val label: String) {
    SWITCH_TO_ERASER("Switch to eraser"),
    SWITCH_TO_LAST_TOOL("Switch to last tool"),
    UNDO("Undo"),
    CAPTURE_EXCERPT("Capture excerpt"),
    NONE("Disabled"),
    REDO("Redo"),
    THICKER_STROKE("Thicker stroke"),
    THINNER_STROKE("Thinner stroke"),
}

/**
 * Behavior for [StylusShortcutAction.SWITCH_TO_ERASER] when bound to a hardware button.
 */
enum class EraserActivationMode(val label: String) {
    HOLD_MOMENTARY_OR_HOVER_TOGGLE("Hold to erase / tap to toggle"),
    TOGGLE_ONLY("Tap to toggle"),
}

/**
 * Persisted stylus shortcut configuration (DataStore-backed in `:core:data`).
 */
data class StylusShortcutConfig(
    val primaryButtonAction: StylusShortcutAction = StylusShortcutAction.SWITCH_TO_ERASER,
    val secondaryButtonAction: StylusShortcutAction = StylusShortcutAction.SWITCH_TO_LAST_TOOL,
    val customKeyCode: Int? = null,
    val customKeyAction: StylusShortcutAction = StylusShortcutAction.SWITCH_TO_ERASER,
    val eraserMode: EraserActivationMode = EraserActivationMode.HOLD_MOMENTARY_OR_HOVER_TOGGLE,
    val showFloatingFallbackPill: Boolean = true,
    /** Draws the pen tip on the page while the pen hovers. Off, because it distracts while writing. */
    val showHoverPreview: Boolean = false,
    /** A quick zig-zag scribble drawn with a pen over existing ink erases it instead of being kept. */
    val scribbleToErase: Boolean = true,
    val squeezeAction: StylusShortcutAction = StylusShortcutAction.SWITCH_TO_ERASER,
    val doubleTapAction: StylusShortcutAction = StylusShortcutAction.SWITCH_TO_LAST_TOOL,
    /** Slides are off: a finger slips along the barrel while writing, and the pen misses most real slides. */
    val slideUpAction: StylusShortcutAction = StylusShortcutAction.NONE,
    val slideDownAction: StylusShortcutAction = StylusShortcutAction.NONE,
) {
    /** A key the user captured explicitly wins over the built-in Focus Pen Pro gestures. */
    fun actionForKey(keyCode: Int): StylusShortcutAction? = when {
        keyCode == customKeyCode -> customKeyAction
        else -> when (FocusPenGesture.fromKeyCode(keyCode)) {
            FocusPenGesture.SQUEEZE -> squeezeAction
            FocusPenGesture.DOUBLE_TAP -> doubleTapAction
            FocusPenGesture.SLIDE_UP -> slideUpAction
            FocusPenGesture.SLIDE_DOWN -> slideDownAction
            null -> null
        }
    }
}

/**
 * Barrel gestures of the Xiaomi Focus Pen Pro, which HyperOS delivers as gamepad key codes
 * (`KEYCODE_BUTTON_7`..`KEYCODE_BUTTON_10`).
 */
enum class FocusPenGesture(val keyCode: Int, val label: String) {
    SQUEEZE(194, "Squeeze"),
    DOUBLE_TAP(195, "Double tap"),
    SLIDE_UP(196, "Slide up"),
    SLIDE_DOWN(197, "Slide down"),
    ;

    companion object {
        fun fromKeyCode(keyCode: Int): FocusPenGesture? = entries.firstOrNull { it.keyCode == keyCode }
    }
}

/**
 * Side-effect returned by [StylusShortcutResolver] when a hardware button or key event fires.
 */
sealed interface ShortcutEffect {
    data class SwitchTool(val tool: DrawingTool, val isMomentary: Boolean = false) : ShortcutEffect
    data object TriggerUndo : ShortcutEffect
    data object TriggerRedo : ShortcutEffect

    /** One step thicker (`+1`) or thinner (`-1`). */
    data class StepStrokeSize(val direction: Int) : ShortcutEffect
}

/**
 * Live diagnostic telemetry displayed inside Stylus Settings so users on devices like
 * Xiaomi Pad 7 / HyperOS can observe exact firmware button or `KeyEvent` signals.
 */
data class StylusTelemetrySnapshot(
    val lastToolType: ToolKind = ToolKind.UNKNOWN,
    val lastButtonStateMask: Int = 0,
    val lastKeyCode: Int? = null,
    val lastPressure: Float = 0f,
    val lastTiltDegrees: Float = 0f,
    /** Null until the pen reports barrel rotation. */
    val barrelRotationDegrees: Float? = null,
    val timestampMs: Long = 0L,
)
