package com.flexnote.core.domain.input

import com.flexnote.core.domain.model.DrawingTool

/**
 * Pure-Kotlin state machine resolving:
 * - Standard Android `MotionEvent.BUTTON_STYLUS_PRIMARY` (32) and `BUTTON_STYLUS_SECONDARY` (64).
 * - Hardware tail-end eraser (`ToolKind.ERASER`).
 * - User-captured OEM `KeyEvent` codes (e.g. Xiaomi Smart Pen / Focus Pen firmware mappings).
 * - Momentary hold-to-erase vs. hover quick-click toggle semantics.
 */
class StylusShortcutResolver(
    private val configProvider: () -> StylusShortcutConfig,
    private val hoverClickThresholdMs: Long = DEFAULT_HOVER_CLICK_MS,
) {
    private var previousPrimaryPressed = false
    private var previousSecondaryPressed = false
    private var primaryPressTimeMs = 0L
    private var secondaryPressTimeMs = 0L
    private var primaryDrewWhileHeld = false
    private var secondaryDrewWhileHeld = false

    private var activeTool: DrawingTool = DrawingTool.PEN
    private var lastNonEraserTool: DrawingTool = DrawingTool.PEN
    private var lastDistinctTool: DrawingTool = DrawingTool.HIGHLIGHTER

    private var tailEraserActive = false
    private var preTailEraserTool: DrawingTool = DrawingTool.PEN
    private var momentaryReturnTool: DrawingTool? = null
    private var momentarySourceButton: Int = 0

    private class HeldKey(val pressTimeMs: Long, var drewWhileHeld: Boolean = false)

    private val heldKeys = HashMap<Int, HeldKey>()

    fun syncActiveTool(tool: DrawingTool) {
        if (tool != activeTool) {
            if (activeTool != DrawingTool.ERASER && activeTool != tool) {
                lastDistinctTool = activeTool
            }
            if (tool != DrawingTool.ERASER) {
                lastNonEraserTool = tool
            }
            activeTool = tool
        }
    }

    /**
     * Evaluates a stylus packet (hover or contact) for button edges and `TOOL_TYPE_ERASER` swaps.
     */
    fun onStylusPacket(packet: PointerPacket): List<ShortcutEffect> {
        val effects = mutableListOf<ShortcutEffect>()
        val config = configProvider()

        // 1. Hardware tail-end eraser handling.
        val isTailEraser = packet.toolType == ToolKind.ERASER
        if (isTailEraser && !tailEraserActive) {
            tailEraserActive = true
            preTailEraserTool = activeTool
            if (activeTool != DrawingTool.ERASER) {
                effects.add(ShortcutEffect.SwitchTool(DrawingTool.ERASER, isMomentary = true))
                activeTool = DrawingTool.ERASER
            }
        } else if (!isTailEraser && tailEraserActive) {
            tailEraserActive = false
            if (activeTool != preTailEraserTool) {
                activeTool = preTailEraserTool
                effects.add(ShortcutEffect.SwitchTool(preTailEraserTool, isMomentary = false))
            }
        }

        val primaryPressed = (packet.buttonState and BUTTON_STYLUS_PRIMARY) != 0
        val secondaryPressed = (packet.buttonState and BUTTON_STYLUS_SECONDARY) != 0
        val isContact = packet.action == PointerAction.DOWN ||
            packet.action == PointerAction.MOVE ||
            packet.action == PointerAction.POINTER_DOWN

        if (isContact) heldKeys.values.forEach { it.drewWhileHeld = true }

        // 2. Primary button edges.
        if (primaryPressed && !previousPrimaryPressed) {
            primaryPressTimeMs = packet.eventTimeMs
            primaryDrewWhileHeld = isContact
            handleActionPress(
                action = config.primaryButtonAction,
                eraserMode = config.eraserMode,
                sourceButton = BUTTON_STYLUS_PRIMARY,
                effects = effects,
            )
        } else if (primaryPressed && isContact) {
            primaryDrewWhileHeld = true
        } else if (!primaryPressed && previousPrimaryPressed) {
            handleActionRelease(
                action = config.primaryButtonAction,
                eraserMode = config.eraserMode,
                sourceButton = BUTTON_STYLUS_PRIMARY,
                heldDurationMs = packet.eventTimeMs - primaryPressTimeMs,
                drewWhileHeld = primaryDrewWhileHeld,
                effects = effects,
            )
        }

        // 3. Secondary button edges.
        if (secondaryPressed && !previousSecondaryPressed) {
            secondaryPressTimeMs = packet.eventTimeMs
            secondaryDrewWhileHeld = isContact
            handleActionPress(
                action = config.secondaryButtonAction,
                eraserMode = config.eraserMode,
                sourceButton = BUTTON_STYLUS_SECONDARY,
                effects = effects,
            )
        } else if (secondaryPressed && isContact) {
            secondaryDrewWhileHeld = true
        } else if (!secondaryPressed && previousSecondaryPressed) {
            handleActionRelease(
                action = config.secondaryButtonAction,
                eraserMode = config.eraserMode,
                sourceButton = BUTTON_STYLUS_SECONDARY,
                heldDurationMs = packet.eventTimeMs - secondaryPressTimeMs,
                drewWhileHeld = secondaryDrewWhileHeld,
                effects = effects,
            )
        }

        previousPrimaryPressed = primaryPressed
        previousSecondaryPressed = secondaryPressed
        return effects
    }

    /**
     * Handles OEM stylus `KeyEvent` key-down events (ignoring key auto-repeats).
     */
    fun onKeyDown(keyCode: Int, repeatCount: Int, eventTimeMs: Long): List<ShortcutEffect> {
        if (repeatCount > 0) return emptyList()
        val config = configProvider()
        val action = config.actionForKey(keyCode) ?: return emptyList()
        if (keyCode in heldKeys) return emptyList()

        heldKeys[keyCode] = HeldKey(eventTimeMs)
        val effects = mutableListOf<ShortcutEffect>()
        handleActionPress(action, config.eraserMode, sourceForKey(keyCode), effects)
        return effects
    }

    fun onKeyUp(keyCode: Int, eventTimeMs: Long): List<ShortcutEffect> {
        val held = heldKeys.remove(keyCode) ?: return emptyList()
        val config = configProvider()
        val effects = mutableListOf<ShortcutEffect>()
        handleActionRelease(
            action = config.actionForKey(keyCode) ?: return emptyList(),
            eraserMode = config.eraserMode,
            sourceButton = sourceForKey(keyCode),
            heldDurationMs = eventTimeMs - held.pressTimeMs,
            drewWhileHeld = held.drewWhileHeld,
            effects = effects,
        )
        return effects
    }

    /** True while [keyCode] is held for an action, including its auto-repeats. */
    fun isKeyHeld(keyCode: Int): Boolean = keyCode in heldKeys

    /**
     * Ends every held key as a long hold. Needed when the window loses focus, because the key-up
     * then goes elsewhere and a temporary eraser would never end.
     */
    fun releaseHeldKeys(): List<ShortcutEffect> =
        heldKeys.keys.toList().flatMap { onKeyUp(it, eventTimeMs = Long.MAX_VALUE) }

    /** Negative, so a key can never collide with the button masks. */
    private fun sourceForKey(keyCode: Int): Int = -keyCode - 1

    fun reset() {
        previousPrimaryPressed = false
        previousSecondaryPressed = false
        heldKeys.clear()
        tailEraserActive = false
        momentaryReturnTool = null
        momentarySourceButton = 0
        primaryDrewWhileHeld = false
        secondaryDrewWhileHeld = false
    }

    private fun handleActionPress(
        action: StylusShortcutAction,
        eraserMode: EraserActivationMode,
        sourceButton: Int,
        effects: MutableList<ShortcutEffect>,
    ) {
        when (action) {
            StylusShortcutAction.SWITCH_TO_ERASER -> {
                if (eraserMode == EraserActivationMode.TOGGLE_ONLY) {
                    val target = if (activeTool == DrawingTool.ERASER) lastNonEraserTool else DrawingTool.ERASER
                    setTool(target, isMomentary = false, effects = effects)
                } else {
                    if (activeTool != DrawingTool.ERASER) {
                        momentaryReturnTool = activeTool
                        momentarySourceButton = sourceButton
                        setTool(DrawingTool.ERASER, isMomentary = true, effects = effects)
                    } else {
                        momentaryReturnTool = null
                        momentarySourceButton = sourceButton
                    }
                }
            }
            StylusShortcutAction.SWITCH_TO_LAST_TOOL -> {
                val target = if (lastDistinctTool != activeTool) lastDistinctTool else lastNonEraserTool
                setTool(target, isMomentary = false, effects = effects)
            }
            StylusShortcutAction.UNDO -> {
                effects.add(ShortcutEffect.TriggerUndo)
            }
            StylusShortcutAction.REDO -> effects.add(ShortcutEffect.TriggerRedo)
            StylusShortcutAction.THICKER_STROKE -> effects.add(ShortcutEffect.StepStrokeSize(1))
            StylusShortcutAction.THINNER_STROKE -> effects.add(ShortcutEffect.StepStrokeSize(-1))
            StylusShortcutAction.CAPTURE_EXCERPT -> {
                val target = if (activeTool == DrawingTool.EXCERPT_SELECT) lastNonEraserTool else DrawingTool.EXCERPT_SELECT
                setTool(target, isMomentary = false, effects = effects)
            }
            StylusShortcutAction.NONE -> Unit
        }
    }

    private fun handleActionRelease(
        action: StylusShortcutAction,
        eraserMode: EraserActivationMode,
        sourceButton: Int,
        heldDurationMs: Long,
        drewWhileHeld: Boolean,
        effects: MutableList<ShortcutEffect>,
    ) {
        if (action != StylusShortcutAction.SWITCH_TO_ERASER) return
        if (eraserMode == EraserActivationMode.TOGGLE_ONLY) return
        if (momentarySourceButton != sourceButton) return

        val returnTool = momentaryReturnTool
        momentarySourceButton = 0
        momentaryReturnTool = null

        val isQuickHoverClick = !drewWhileHeld && heldDurationMs in 0L..hoverClickThresholdMs
        if (returnTool != null) {
            // Long hold or actively drew while holding -> restore previous tool on release.
            // Quick hover click without drawing -> keep ERASER toggled on!
            if (!isQuickHoverClick) {
                setTool(returnTool, isMomentary = false, effects = effects)
            }
        } else if (activeTool == DrawingTool.ERASER && isQuickHoverClick) {
            // Second quick click while eraser is active toggles back to last non-eraser tool.
            setTool(lastNonEraserTool, isMomentary = false, effects = effects)
        }
    }

    private fun setTool(
        target: DrawingTool,
        isMomentary: Boolean,
        effects: MutableList<ShortcutEffect>,
    ) {
        if (target == activeTool) return
        if (activeTool != DrawingTool.ERASER && !isMomentary) {
            lastDistinctTool = activeTool
        }
        if (target != DrawingTool.ERASER) {
            lastNonEraserTool = target
        }
        activeTool = target
        effects.add(ShortcutEffect.SwitchTool(target, isMomentary = isMomentary))
    }

    companion object {
        // Matches android.view.MotionEvent.BUTTON_STYLUS_PRIMARY / SECONDARY constants.
        const val BUTTON_STYLUS_PRIMARY = 32
        const val BUTTON_STYLUS_SECONDARY = 64
        const val DEFAULT_HOVER_CLICK_MS = 280L
    }
}
