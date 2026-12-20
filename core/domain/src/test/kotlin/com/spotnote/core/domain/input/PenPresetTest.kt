package com.spotnote.core.domain.input

import org.junit.Assert.assertEquals
import org.junit.Test

class PenPresetTest {

    private val pens = listOf(
        PenPreset("a", PenType.STANDARD, 0xFFDC2626.toInt(), 1.25f),
        PenPreset("b", PenType.PREMIUM, -1, 4f, PremiumPenSettings(0.8f, false, true, 75.5f)),
        PenPreset("f", PenType.FOUNTAIN, 5, 3f, fountain = FountainPenSettings(0.75f, 0.2f)),
    )

    @Test
    fun pensSurviveStorage() = assertEquals(pens, PenPreset.decode(PenPreset.encode(pens)))

    @Test
    fun oneUnreadablePenDoesNotLoseTheOthers() {
        val text = "x|LASER|1|2.0|0.5|true|true|40.0;broken;" + PenPreset.encode(pens) + ";c|STANDARD|1|NaN|0.5|true|true|40.0"
        assertEquals(pens, PenPreset.decode(text))
        assertEquals(emptyList<PenPreset>(), PenPreset.decode(""))
    }

    @Test
    fun anOlderPenCaseKeepsItsPensAndGetsAFountainPenOnce() {
        val old = "a|STANDARD|7|1.5|0.5|true|true|40.0;b|PREMIUM|8|2.0|0.9|true|false|30.0"
        val pens = PenPreset.decode(old)
        assertEquals(listOf("a", "b"), pens.dropLast(1).map { it.id })
        assertEquals(0.9f, pens[1].premium.pressureSensitivity, 0f)
        assertEquals(PenPreset("starter-fountain", PenType.FOUNTAIN, 7, 1.5f), pens.last())
        // Removing it is respected, because the case is saved in the new format.
        val removed = pens.dropLast(1)
        assertEquals(removed, PenPreset.decode(PenPreset.encode(removed)))
    }

    @Test
    fun theStarterSetKeepsTheOlderSinglePen() {
        val settings = PremiumPenSettings(pressureSensitivity = 0.9f)
        val starter = PenPreset.starterSet(colorArgb = 7, sizePt = 3f, premium = settings)
        assertEquals(7, starter.first { it.type == PenType.STANDARD }.colorArgb)
        assertEquals(settings, starter.single { it.type == PenType.PREMIUM }.premium)
        assertEquals(starter.size, starter.map { it.id }.distinct().size)
    }

    @Test
    fun captureSettingsSurviveStorage() {
        val styled = listOf(PenPreset("s", PenType.FOUNTAIN, 3, 2f, lineStyle = LineStyle.DOTTED, straightLine = true, stabilization = 0.6f))
        val decoded = PenPreset.decode(PenPreset.encode(styled))
        assertEquals(styled, decoded)
        assertEquals(PenCaptureSettings(LineStyle.DOTTED, true, 0.6f), decoded.single().capture)
    }

    @Test
    fun pensWithoutCaptureSettingsGetTheDefaults() {
        val tenFields = "a|STANDARD|7|1.5|0.5|true|true|40.0|0.5|0.5;b|PREMIUM|8|2.0|0.9|true|false|30.0|0.1|0.2"
        val pens = PenPreset.decode(tenFields)
        assertEquals(listOf("a", "b"), pens.map { it.id })
        pens.forEach {
            assertEquals(PenCaptureSettings(), it.capture)
        }
        assertEquals(0.2f, pens[1].fountain.tipSharpness, 0f)
    }

    @Test
    fun unreadableCaptureSettingsSkipOnlyThatPen() {
        val good = PenPreset.encode(listOf(PenPreset("g")))
        val badStyle = "x|STANDARD|1|2.0|0.5|true|true|40.0|0.5|0.5|WAVY|false|0.0"
        val badStabilization = "y|STANDARD|1|2.0|0.5|true|true|40.0|0.5|0.5|SOLID|false|1.5"
        assertEquals(listOf("g"), PenPreset.decode("$badStyle;$badStabilization;$good").map { it.id })
    }
}
