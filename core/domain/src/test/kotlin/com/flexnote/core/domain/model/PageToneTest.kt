package com.flexnote.core.domain.model

import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue

class PageToneTest {
    private val white = 0xFFFFFFFF.toInt()

    @Test fun normalChangesNothing() {
        val tone = PageTone(PageTint.NORMAL, systemDark = true)
        assertEquals(white, tone.paper(white))
        assertEquals(0xFF123456.toInt(), tone.ink(0xFF123456.toInt()))
        assertTrue(tone.isIdentity)
        assertNull(tone.bitmapMatrix)
    }

    @Test fun autoFollowsTheAppTheme() {
        assertTrue(PageTone(PageTint.AUTO, systemDark = false).isIdentity)
        val dark = PageTone(PageTint.AUTO, systemDark = true)
        assertTrue(!dark.isIdentity)
        assertTrue((dark.paper(white) and 0xFF) <= 5)
        assertTrue((dark.ink(0xFF000000.toInt()) and 0xFF) >= 250)
    }

    @Test fun sepiaTintsPaperButNotInk() {
        val tone = PageTone(PageTint.SEPIA)
        assertEquals(0xFFF5E6C7.toInt(), tone.paper(white))
        assertEquals(0xFF0000FF.toInt(), tone.ink(0xFF0000FF.toInt()))
        assertTrue(!tone.isIdentity)
    }

    @Test fun pageColorMatchesTheBitmapMatrixForNight() {
        val tone = PageTone(PageTint.NIGHT)
        assertEquals(tone.ink(0xFFCBD5E1.toInt()), tone.paper(0xFFCBD5E1.toInt()))
    }
}
