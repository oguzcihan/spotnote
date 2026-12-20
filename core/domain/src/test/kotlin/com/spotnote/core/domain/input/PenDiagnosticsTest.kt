package com.spotnote.core.domain.input

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PenDiagnosticsTest {

    @Test
    fun ratesCoverTheWindowAndResetAfterwards() {
        val acc = PenDiagnosticsAccumulator()
        acc.reset(0L)
        repeat(10) { acc.onPenEvent(sampleCount = 3, maxGapMs = 8L, dispatchDelayMs = 2L) }
        val first = acc.snapshot(500L)
        assertEquals(20f, first.eventsPerSecond, 0.01f)
        assertEquals(60f, first.samplesPerSecond, 0.01f)
        assertEquals(8L, first.maxSampleGapMs)
        val second = acc.snapshot(1000L)
        assertEquals(0f, second.eventsPerSecond, 0f)
        assertEquals(0L, second.maxSampleGapMs)
    }

    @Test
    fun dispatchDelayPercentiles() {
        val acc = PenDiagnosticsAccumulator()
        acc.reset(0L)
        repeat(95) { acc.onPenEvent(1, 0L, 3L) }
        repeat(5) { acc.onPenEvent(1, 0L, 40L) }
        val snap = acc.snapshot(1000L)
        assertEquals(3, snap.dispatchDelayP50Ms)
        assertEquals(3, snap.dispatchDelayP95Ms)
        repeat(90) { acc.onPenEvent(1, 0L, 3L) }
        repeat(10) { acc.onPenEvent(1, 0L, 40L) }
        assertEquals(40, acc.snapshot(2000L).dispatchDelayP95Ms)
    }

    @Test
    fun predictionHorizonAndNullRate() {
        val acc = PenDiagnosticsAccumulator()
        acc.reset(0L)
        acc.onPrediction(8L)
        acc.onPrediction(12L)
        acc.onPrediction(null)
        acc.onPrediction(null)
        val snap = acc.snapshot(1000L)
        assertEquals(10f, snap.predictionHorizonMs, 1e-4f)
        assertEquals(0.5f, snap.nullPredictionRate, 1e-4f)
    }

    @Test
    fun sessionCountersSurviveWindowsUntilReset() {
        val acc = PenDiagnosticsAccumulator()
        acc.reset(0L)
        acc.onCanceled()
        acc.onPalmRejected("stylus_down")
        acc.onPalmRejected("stylus_down")
        acc.onPalmRejected("palm_touch_major")
        repeat(100) { acc.onPressureSample(0.13f) }
        acc.onPressureSample(0.39f)
        acc.snapshot(500L)
        val snap = acc.snapshot(1000L)
        assertEquals(1, snap.canceledCount)
        assertEquals(2, snap.palmRejections["stylus_down"])
        assertEquals(0.13f, snap.pressureP50, 0.01f)
        assertEquals(0.39f, snap.pressureMax, 1e-4f)
        acc.reset(2000L)
        val cleared = acc.snapshot(2500L)
        assertEquals(0, cleared.canceledCount)
        assertTrue(cleared.palmRejections.isEmpty())
    }
}

class PenInputRoutingTest {

    @Test
    fun canceledLiftsAreCancels() {
        assertTrue(PenInputRouting.isCanceledLift(PointerAction.UP, true))
        assertTrue(PenInputRouting.isCanceledLift(PointerAction.POINTER_UP, true))
        assertFalse(PenInputRouting.isCanceledLift(PointerAction.UP, false))
        assertFalse(PenInputRouting.isCanceledLift(PointerAction.MOVE, true))
        assertFalse(PenInputRouting.isCanceledLift(PointerAction.DOWN, true))
    }

    @Test
    fun recognizesPenDeviceNames() {
        assertTrue(PenInputRouting.isPenDeviceName("Xiaomi Focus Pen"))
        assertTrue(PenInputRouting.isPenDeviceName("stylus_joystick"))
        assertFalse(PenInputRouting.isPenDeviceName("Xbox Wireless Controller"))
        assertFalse(PenInputRouting.isPenDeviceName(null))
    }
}
