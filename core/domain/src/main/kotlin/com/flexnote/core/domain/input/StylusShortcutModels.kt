package com.flexnote.core.domain.input

import com.flexnote.core.domain.model.DrawingTool

/**
 * User-configurable actions bindable to active stylus barrel buttons or OEM `KeyEvent` codes.
 */
enum class StylusShortcutAction(val label: String) {
    SWITCH_TO_ERASER("Switch to eraser"),
    SWITCH_TO_LAST_TOOL("Switch to last tool"),
    UNDO("Undo"),
    CAPTURE_EXCERPT("Capture excerpt"),
    NONE("Disabled"),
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
)

/**
 * Side-effect returned by [StylusShortcutResolver] when a hardware button or key event fires.
 */
sealed interface ShortcutEffect {
    data class SwitchTool(val tool: DrawingTool, val isMomentary: Boolean = false) : ShortcutEffect
    data object TriggerUndo : ShortcutEffect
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
    val timestampMs: Long = 0L,
)
