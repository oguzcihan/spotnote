package com.flexnote.core.domain.layout

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SplitSideTest {

    @Test
    fun theNearestEdgeWinsRelativeToTheShapeOfTheArea() {
        assertEquals(SplitSide.LEFT, SplitSide.nearest(100f, 1000f, 1000f, 2000f))
        assertEquals(SplitSide.RIGHT, SplitSide.nearest(900f, 1000f, 1000f, 2000f))
        assertEquals(SplitSide.TOP, SplitSide.nearest(500f, 300f, 1000f, 2000f))
        assertEquals(SplitSide.BOTTOM, SplitSide.nearest(500f, 1700f, 1000f, 2000f))
        // 200 px from the left but 300 px from the top: the top is closer in a tall area.
        assertEquals(SplitSide.TOP, SplitSide.nearest(200f, 300f, 1000f, 2000f))
    }

    @Test
    fun droppingOutsideTheAreaSelectsNothing() {
        assertNull(SplitSide.nearest(500f, -1f, 1000f, 2000f))
        assertNull(SplitSide.nearest(1001f, 5f, 1000f, 2000f))
        assertNull(SplitSide.nearest(0f, 0f, 0f, 0f))
    }

    @Test
    fun oppositeIsItsOwnInverse() {
        SplitSide.entries.forEach {
            assertEquals(it, it.opposite.opposite)
            assertEquals(it.isHorizontal, it.opposite.isHorizontal)
        }
    }
}
