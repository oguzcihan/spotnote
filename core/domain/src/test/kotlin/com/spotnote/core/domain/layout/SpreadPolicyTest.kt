package com.spotnote.core.domain.layout

import com.spotnote.core.domain.model.PageLayout.SINGLE
import com.spotnote.core.domain.model.PageLayout.SPREAD
import org.junit.Assert.assertEquals
import org.junit.Test

class SpreadPolicyTest {
    private fun eff(req: com.spotnote.core.domain.model.PageLayout = SPREAD, main: Boolean = true, split: Boolean = false, w: Float = 1280f, h: Float = 800f) =
        SpreadPolicy.effectiveLayout(req, main, split, w, h)

    @Test fun landscapeMainPaneGetsSpread() = assertEquals(SPREAD, eff())
    @Test fun singleRequestedStaysSingle() = assertEquals(SINGLE, eff(req = SINGLE))
    @Test fun splitViewFallsBack() = assertEquals(SINGLE, eff(split = true))
    @Test fun notesPaneFallsBack() = assertEquals(SINGLE, eff(main = false))
    @Test fun narrowPaneFallsBack() = assertEquals(SINGLE, eff(w = 899f, h = 600f))
    @Test fun threshold() = assertEquals(SPREAD, eff(w = 900f, h = 600f))
    @Test fun widePortraitOk() = assertEquals(SPREAD, eff(w = 900f, h = 1400f))

    @Test fun badge() {
        assertEquals("12–13 / 169", SpreadPolicy.badgeText(listOf(11, 12), 169))
        assertEquals("1 / 169", SpreadPolicy.badgeText(listOf(0), 169))
        assertEquals("169 / 169", SpreadPolicy.badgeText(listOf(168), 169))
    }
    @Test fun representativeIsLeft() = assertEquals(11, SpreadPolicy.representativePage(listOf(11, 12)))
}
