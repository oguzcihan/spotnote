package com.spotnote.core.domain.input

/** How a finished stroke is cut up: baked into the stored strokes, so ink looks the same everywhere. */
enum class LineStyle { SOLID, DASHED, DOTTED }

/** What the capture of a pen stroke needs besides its ink: straightening, dashing and smoothing. */
data class PenCaptureSettings(
    val lineStyle: LineStyle = LineStyle.SOLID,
    val straightLine: Boolean = false,
    /** 0 = the input as it is, 1 = the strongest smoothing. */
    val stabilization: Float = 0f,
)

/** One pen of the user's pen case. Each keeps its own ink, color, size and nib settings. */
data class PenPreset(
    val id: String,
    val type: PenType = PenType.STANDARD,
    val colorArgb: Int = DEFAULT_COLOR_ARGB,
    val sizePt: Float = DEFAULT_SIZE_PT,
    /** Only used by [PenType.PREMIUM]. */
    val premium: PremiumPenSettings = PremiumPenSettings(),
    /** Only used by [PenType.FOUNTAIN]. */
    val fountain: FountainPenSettings = FountainPenSettings(),
    val lineStyle: LineStyle = LineStyle.SOLID,
    /** Every stroke becomes a straight segment from its first to its last point. */
    val straightLine: Boolean = false,
    /** 0..1, see [PenCaptureSettings.stabilization]. */
    val stabilization: Float = 0f,
) {
    val capture: PenCaptureSettings get() = PenCaptureSettings(lineStyle, straightLine, stabilization)

    companion object {
        const val DEFAULT_COLOR_ARGB = 0xFF0F172A.toInt()
        const val DEFAULT_SIZE_PT = 2.4f
        const val MAX_PENS = 12

        private const val PEN_SEPARATOR = ";"
        private const val FIELD_SEPARATOR = "|"
        private const val FIELD_COUNT = 13

        /** Pens saved before line style, straight line and stabilization. */
        private const val PRE_CAPTURE_FIELD_COUNT = 10

        /** Pens saved before the fountain pen existed. */
        private const val OLD_FIELD_COUNT = 8
        private const val FOUNTAIN_STARTER_ID = "starter-fountain"

        /** The pens before the user changes anything; the arguments carry over an older single pen. */
        fun starterSet(
            colorArgb: Int = DEFAULT_COLOR_ARGB,
            sizePt: Float = DEFAULT_SIZE_PT,
            premium: PremiumPenSettings = PremiumPenSettings(),
        ): List<PenPreset> = listOf(
            PenPreset("starter-1", PenType.STANDARD, colorArgb, sizePt),
            PenPreset("starter-2", PenType.STANDARD, 0xFFDC2626.toInt(), sizePt),
            PenPreset(FOUNTAIN_STARTER_ID, PenType.FOUNTAIN, colorArgb, sizePt),
            PenPreset("starter-3", PenType.PREMIUM, colorArgb, sizePt, premium),
        )

        fun encode(pens: List<PenPreset>): String = pens.joinToString(PEN_SEPARATOR) { pen ->
            listOf(
                pen.id, pen.type.name, pen.colorArgb, pen.sizePt, pen.premium.pressureSensitivity,
                pen.premium.tiltShading, pen.premium.followBarrelRotation, pen.premium.nibAngleDegrees,
                pen.fountain.pressureSensitivity, pen.fountain.tipSharpness,
                pen.lineStyle.name, pen.straightLine, pen.stabilization,
            ).joinToString(FIELD_SEPARATOR)
        }

        /** Skips entries it can not read, so one bad pen never costs the others. */
        fun decode(text: String): List<PenPreset> {
            val entries = text.split(PEN_SEPARATOR)
            val pens = entries.mapNotNull(::decodePen).distinctBy { it.id }.take(MAX_PENS)
            // Once, when an older pen case is read: the new kind of pen joins it.
            val isOlderCase = pens.isNotEmpty() && entries.all { it.split(FIELD_SEPARATOR).size == OLD_FIELD_COUNT }
            if (!isOlderCase || pens.size == MAX_PENS) return pens
            return pens + PenPreset(FOUNTAIN_STARTER_ID, PenType.FOUNTAIN, pens.first().colorArgb, pens.first().sizePt)
        }

        private fun decodePen(text: String): PenPreset? {
            val fields = text.split(FIELD_SEPARATOR)
            if (fields.size !in setOf(FIELD_COUNT, PRE_CAPTURE_FIELD_COUNT, OLD_FIELD_COUNT) || fields[0].isEmpty()) return null
            fun number(index: Int) = fields[index].toFloatOrNull()?.takeIf { it.isFinite() }
            return PenPreset(
                id = fields[0],
                type = PenType.entries.firstOrNull { it.name == fields[1] } ?: return null,
                colorArgb = fields[2].toIntOrNull() ?: return null,
                sizePt = number(3)?.takeIf { it > 0f } ?: return null,
                premium = PremiumPenSettings(
                    pressureSensitivity = number(4) ?: return null,
                    tiltShading = fields[5].toBooleanStrictOrNull() ?: return null,
                    followBarrelRotation = fields[6].toBooleanStrictOrNull() ?: return null,
                    nibAngleDegrees = number(7) ?: return null,
                ),
                fountain = if (fields.size == OLD_FIELD_COUNT) {
                    FountainPenSettings()
                } else {
                    FountainPenSettings(number(8) ?: return null, number(9) ?: return null)
                },
                lineStyle = if (fields.size == FIELD_COUNT) {
                    LineStyle.entries.firstOrNull { it.name == fields[10] } ?: return null
                } else {
                    LineStyle.SOLID
                },
                straightLine = if (fields.size == FIELD_COUNT) fields[11].toBooleanStrictOrNull() ?: return null else false,
                stabilization = if (fields.size == FIELD_COUNT) {
                    number(12)?.takeIf { it in 0f..1f } ?: return null
                } else {
                    0f
                },
            )
        }
    }
}
