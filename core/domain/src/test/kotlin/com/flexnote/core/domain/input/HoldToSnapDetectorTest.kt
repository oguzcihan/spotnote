package com.flexnote.core.domain.input

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HoldToSnapDetectorTest {
    private fun drawLine(d: HoldToSnapDetector, upToX: Float = 40f): Long {
        var t = 0L
        var x = 0f
        while (x <= upToX) { d.onSample(x, 0f, t); x += 2f; t += 8 }
        return t
    }

    @Test fun holdAtEndFiresOnce() {
        val d = HoldToSnapDetector()
        var t = drawLine(d)
        var fired = 0
        repeat(80) { if (d.onSample(40f, 0f, t)) fired++; t += 10 }
        assertTrue(d.shouldSnap); assertTrue(fired == 1)
    }

    @Test fun slowWritingDoesNotFire() {
        val d = HoldToSnapDetector()
        var t = 0L
        repeat(100) { i -> assertFalse(d.onSample(i * 4f, 0f, t)); t += 50 }
        assertFalse(d.shouldSnap)
    }

    @Test fun shortDotDoesNotFire() {
        val d = HoldToSnapDetector()
        var t = 0L
        repeat(100) { d.onSample(1f, 1f, t); t += 20 }
        assertFalse(d.shouldSnap)
    }

    @Test fun jitterUnderThreeFires() {
        val d = HoldToSnapDetector()
        var t = drawLine(d)
        repeat(100) { i -> d.onSample(40f + (i % 2) * 1.5f, (i % 3) * 1f, t); t += 10 }
        assertTrue(d.shouldSnap)
    }

    @Test fun movementResetsTimer() {
        val d = HoldToSnapDetector()
        var t = drawLine(d)
        repeat(30) { d.onSample(40f, 0f, t); t += 10 } // 300 ms
        d.onSample(50f, 0f, t); t += 10 // moves away
        repeat(30) { d.onSample(50f, 0f, t); t += 10 } // 300 ms again
        assertFalse(d.shouldSnap)
        repeat(20) { d.onSample(50f, 0f, t); t += 10 }
        assertTrue(d.shouldSnap)
    }

    @Test fun resetAllowsNewStroke() {
        val d = HoldToSnapDetector()
        var t = drawLine(d)
        repeat(60) { d.onSample(40f, 0f, t); t += 10 }
        assertTrue(d.shouldSnap)
        d.reset()
        assertFalse(d.shouldSnap)
    }
}
