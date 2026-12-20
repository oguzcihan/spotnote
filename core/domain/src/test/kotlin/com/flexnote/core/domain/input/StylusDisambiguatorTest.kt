package com.flexnote.core.domain.input

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StylusDisambiguatorTest {

    @Test
    fun stylusDownAndHoverRejectFingerWithinCooldown() {
        val disambiguator = StylusDisambiguator(palmCooldownMs = 180L, palmTouchMajorThresholdPx = 90f)

        val hover = disambiguator.classify(
            PointerPacket(PointerAction.HOVER_ENTER, ToolKind.STYLUS, pointerId = 1, eventTimeMs = 100L, xPx = 10f, yPx = 10f),
        )
        assertTrue(hover is DisambiguationDecision.RouteStylus)

        val fingerDuringHover = disambiguator.classify(
            PointerPacket(PointerAction.DOWN, ToolKind.FINGER, pointerId = 2, eventTimeMs = 110L, xPx = 50f, yPx = 50f),
        )
        assertTrue(fingerDuringHover is DisambiguationDecision.RejectPalm)

        disambiguator.classify(
            PointerPacket(PointerAction.DOWN, ToolKind.STYLUS, pointerId = 1, eventTimeMs = 120L, xPx = 12f, yPx = 12f),
        )
        disambiguator.classify(
            PointerPacket(PointerAction.UP, ToolKind.STYLUS, pointerId = 1, eventTimeMs = 200L, xPx = 40f, yPx = 40f),
        )
        disambiguator.classify(
            PointerPacket(PointerAction.HOVER_EXIT, ToolKind.STYLUS, pointerId = 1, eventTimeMs = 220L, xPx = 40f, yPx = 40f),
        )

        val fingerDuringCooldown = disambiguator.classify(
            PointerPacket(PointerAction.DOWN, ToolKind.FINGER, pointerId = 3, eventTimeMs = 350L, xPx = 60f, yPx = 60f),
        )
        assertEquals(DisambiguationDecision.RejectPalm("stylus_cooldown"), fingerDuringCooldown)

        val fingerAfterCooldown = disambiguator.classify(
            PointerPacket(PointerAction.DOWN, ToolKind.FINGER, pointerId = 3, eventTimeMs = 450L, xPx = 60f, yPx = 60f),
        )
        assertEquals(DisambiguationDecision.RouteFinger, fingerAfterCooldown)
    }

    @Test
    fun stylusLandingMidFingerPanCancelsActiveFingerGesture() {
        val disambiguator = StylusDisambiguator()

        val fingerDown = disambiguator.classify(
            PointerPacket(PointerAction.DOWN, ToolKind.FINGER, pointerId = 0, eventTimeMs = 100L, xPx = 100f, yPx = 100f),
        )
        assertEquals(DisambiguationDecision.RouteFinger, fingerDown)
        assertTrue(disambiguator.isFingerGestureActive)

        val stylusDown = disambiguator.classify(
            PointerPacket(PointerAction.DOWN, ToolKind.STYLUS, pointerId = 1, eventTimeMs = 115L, xPx = 200f, yPx = 200f),
        )
        assertEquals(
            DisambiguationDecision.RouteStylus(isHover = false, cancelInFlightFingerGesture = true),
            stylusDown,
        )
        assertFalse(disambiguator.isFingerGestureActive)
        assertTrue(disambiguator.isStylusDown)
    }

    @Test
    fun oversizedSingleFingerContactIsRejectedAsPalm() {
        val disambiguator = StylusDisambiguator(palmTouchMajorThresholdPx = 80f)

        val decision = disambiguator.classify(
            PointerPacket(
                action = PointerAction.DOWN,
                toolType = ToolKind.FINGER,
                pointerId = 0,
                eventTimeMs = 500L,
                xPx = 120f,
                yPx = 300f,
                touchMajorPx = 120f,
                pointerCount = 1,
            ),
        )
        assertEquals(DisambiguationDecision.RejectPalm("palm_touch_major"), decision)
    }

    @Test
    fun stylusPointerUpReleasesFingerInputAfterCooldown() {
        val d = StylusDisambiguator(palmCooldownMs = 180L)
        d.classify(PointerPacket(PointerAction.POINTER_DOWN, ToolKind.STYLUS, 1, 100L, 0f, 0f, pointerCount = 2))
        d.classify(PointerPacket(PointerAction.POINTER_UP, ToolKind.STYLUS, 1, 200L, 0f, 0f, pointerCount = 2))

        val finger = d.classify(PointerPacket(PointerAction.DOWN, ToolKind.FINGER, 0, 1_000L, 0f, 0f))
        assertEquals(DisambiguationDecision.RouteFinger, finger)
    }

    @Test
    fun lostHoverExitDoesNotBlockFingersForever() {
        val d = StylusDisambiguator(palmCooldownMs = 180L)
        d.classify(PointerPacket(PointerAction.HOVER_MOVE, ToolKind.STYLUS, 0, 100L, 0f, 0f))

        val during = d.classify(PointerPacket(PointerAction.DOWN, ToolKind.FINGER, 0, 600L, 0f, 0f))
        assertTrue(during is DisambiguationDecision.RejectPalm)
        val later = d.classify(PointerPacket(PointerAction.DOWN, ToolKind.FINGER, 0, 5_000L, 0f, 0f))
        assertEquals(DisambiguationDecision.RouteFinger, later)
    }
}
