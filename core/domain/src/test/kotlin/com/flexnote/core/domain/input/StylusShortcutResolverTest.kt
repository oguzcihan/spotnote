package com.flexnote.core.domain.input

import com.flexnote.core.domain.model.DrawingTool
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StylusShortcutResolverTest {

    @Test
    fun primaryButtonHoldToEraseRestoresPenOnRelease() {
        val config = StylusShortcutConfig(
            primaryButtonAction = StylusShortcutAction.SWITCH_TO_ERASER,
            eraserMode = EraserActivationMode.HOLD_MOMENTARY_OR_HOVER_TOGGLE,
        )
        val resolver = StylusShortcutResolver(configProvider = { config })

        val press = resolver.onStylusPacket(
            PointerPacket(PointerAction.HOVER_MOVE, ToolKind.STYLUS, 1, 100L, 10f, 10f, buttonState = StylusShortcutResolver.BUTTON_STYLUS_PRIMARY),
        )
        assertEquals(listOf(ShortcutEffect.SwitchTool(DrawingTool.ERASER, isMomentary = true)), press)

        // Draw while holding primary button.
        resolver.onStylusPacket(
            PointerPacket(PointerAction.DOWN, ToolKind.STYLUS, 1, 120L, 12f, 12f, buttonState = StylusShortcutResolver.BUTTON_STYLUS_PRIMARY),
        )
        val release = resolver.onStylusPacket(
            PointerPacket(PointerAction.UP, ToolKind.STYLUS, 1, 200L, 40f, 40f, buttonState = 0),
        )
        assertEquals(listOf(ShortcutEffect.SwitchTool(DrawingTool.PEN, isMomentary = false)), release)
    }

    @Test
    fun primaryButtonQuickHoverClickTogglesEraserOnAndOff() {
        val config = StylusShortcutConfig(
            primaryButtonAction = StylusShortcutAction.SWITCH_TO_ERASER,
            eraserMode = EraserActivationMode.HOLD_MOMENTARY_OR_HOVER_TOGGLE,
        )
        val resolver = StylusShortcutResolver(configProvider = { config }, hoverClickThresholdMs = 280L)

        // First quick click turns ERASER on.
        val press1 = resolver.onStylusPacket(
            PointerPacket(PointerAction.HOVER_MOVE, ToolKind.STYLUS, 1, 100L, 10f, 10f, buttonState = StylusShortcutResolver.BUTTON_STYLUS_PRIMARY),
        )
        assertEquals(listOf(ShortcutEffect.SwitchTool(DrawingTool.ERASER, isMomentary = true)), press1)
        val release1 = resolver.onStylusPacket(
            PointerPacket(PointerAction.HOVER_MOVE, ToolKind.STYLUS, 1, 180L, 10f, 10f, buttonState = 0),
        )
        assertTrue(release1.isEmpty())

        // Second quick click toggles back to PEN.
        resolver.onStylusPacket(
            PointerPacket(PointerAction.HOVER_MOVE, ToolKind.STYLUS, 1, 500L, 10f, 10f, buttonState = StylusShortcutResolver.BUTTON_STYLUS_PRIMARY),
        )
        val release2 = resolver.onStylusPacket(
            PointerPacket(PointerAction.HOVER_MOVE, ToolKind.STYLUS, 1, 580L, 10f, 10f, buttonState = 0),
        )
        assertEquals(listOf(ShortcutEffect.SwitchTool(DrawingTool.PEN, isMomentary = false)), release2)
    }

    @Test
    fun secondaryButtonCyclesLastToolAndUndoIsEdgeTriggered() {
        var config = StylusShortcutConfig(secondaryButtonAction = StylusShortcutAction.SWITCH_TO_LAST_TOOL)
        val resolver = StylusShortcutResolver(configProvider = { config })

        // Switch PEN -> HIGHLIGHTER so lastDistinctTool = PEN.
        resolver.syncActiveTool(DrawingTool.HIGHLIGHTER)
        val swap1 = resolver.onStylusPacket(
            PointerPacket(PointerAction.HOVER_MOVE, ToolKind.STYLUS, 1, 100L, 10f, 10f, buttonState = StylusShortcutResolver.BUTTON_STYLUS_SECONDARY),
        )
        assertEquals(listOf(ShortcutEffect.SwitchTool(DrawingTool.PEN, isMomentary = false)), swap1)

        resolver.onStylusPacket(
            PointerPacket(PointerAction.HOVER_MOVE, ToolKind.STYLUS, 1, 150L, 10f, 10f, buttonState = 0),
        )

        // Now bind UNDO and verify held hover moves do not duplicate Undo events.
        config = config.copy(secondaryButtonAction = StylusShortcutAction.UNDO)
        val undo1 = resolver.onStylusPacket(
            PointerPacket(PointerAction.HOVER_MOVE, ToolKind.STYLUS, 1, 200L, 10f, 10f, buttonState = StylusShortcutResolver.BUTTON_STYLUS_SECONDARY),
        )
        val undoHeld = resolver.onStylusPacket(
            PointerPacket(PointerAction.HOVER_MOVE, ToolKind.STYLUS, 1, 210L, 12f, 12f, buttonState = StylusShortcutResolver.BUTTON_STYLUS_SECONDARY),
        )
        assertEquals(listOf(ShortcutEffect.TriggerUndo), undo1)
        assertTrue(undoHeld.isEmpty())
    }

    @Test
    fun customOemKeyCodeIgnoresRepeatsAndGracefullyNoOpsWhenUnmapped() {
        val resolver = StylusShortcutResolver(
            configProvider = {
                StylusShortcutConfig(customKeyCode = 149, customKeyAction = StylusShortcutAction.UNDO)
            },
        )
        assertTrue(resolver.onKeyDown(keyCode = 150, repeatCount = 0, eventTimeMs = 100L).isEmpty())
        assertTrue(resolver.onKeyDown(keyCode = 149, repeatCount = 1, eventTimeMs = 110L).isEmpty())
        assertEquals(listOf(ShortcutEffect.TriggerUndo), resolver.onKeyDown(keyCode = 149, repeatCount = 0, eventTimeMs = 120L))
    }

    @Test
    fun heldSqueezeErasesTemporarilyAndIgnoresKeyRepeats() {
        val resolver = StylusShortcutResolver(configProvider = { StylusShortcutConfig() })
        val squeeze = FocusPenGesture.SQUEEZE.keyCode
        assertEquals(
            listOf(ShortcutEffect.SwitchTool(DrawingTool.ERASER, isMomentary = true)),
            resolver.onKeyDown(squeeze, 0, 100L),
        )
        assertTrue(resolver.onKeyDown(squeeze, 1, 150L).isEmpty())
        // Erasing during a hold shorter than a click must still end with the release.
        resolver.onStylusPacket(PointerPacket(PointerAction.DOWN, ToolKind.STYLUS, 1, 160L, 1f, 1f))
        assertEquals(
            listOf(ShortcutEffect.SwitchTool(DrawingTool.PEN, isMomentary = false)),
            resolver.onKeyUp(squeeze, 260L),
        )
    }

    @Test
    fun losingFocusEndsASqueezeWhoseKeyUpNeverArrives() {
        val resolver = StylusShortcutResolver(configProvider = { StylusShortcutConfig() })
        resolver.onKeyDown(FocusPenGesture.SQUEEZE.keyCode, 0, 100L)
        assertEquals(
            listOf(ShortcutEffect.SwitchTool(DrawingTool.PEN, isMomentary = false)),
            resolver.releaseHeldKeys(),
        )
        assertTrue(resolver.releaseHeldKeys().isEmpty())
    }

    @Test
    fun barrelSlidesDoNothingUntilTheUserPicksAnAction() {
        val resolver = StylusShortcutResolver(configProvider = { StylusShortcutConfig() })
        for (gesture in listOf(FocusPenGesture.SLIDE_UP, FocusPenGesture.SLIDE_DOWN)) {
            assertTrue(resolver.onKeyDown(gesture.keyCode, 0, 1L).isEmpty())
            assertTrue(resolver.onKeyUp(gesture.keyCode, 2L).isEmpty())
        }
    }

    @Test
    fun barrelSlidesStepTheSizeAndACapturedKeyWins() {
        var config = StylusShortcutConfig(slideUpAction = StylusShortcutAction.THICKER_STROKE)
        val resolver = StylusShortcutResolver(configProvider = { config })
        val up = FocusPenGesture.SLIDE_UP.keyCode
        assertEquals(listOf(ShortcutEffect.StepStrokeSize(1)), resolver.onKeyDown(up, 0, 1L))
        resolver.onKeyUp(up, 2L)
        config = config.copy(customKeyCode = up, customKeyAction = StylusShortcutAction.REDO)
        assertEquals(listOf(ShortcutEffect.TriggerRedo), resolver.onKeyDown(up, 0, 3L))
    }
}
