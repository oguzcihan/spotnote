package com.spotnote.core.domain.model

/**
 * Active interaction tool on the PDF canvas.
 *
 * `FXSK` blobs persist the ordinal, so new entries must only ever be appended.
 */
enum class DrawingTool {
    PEN,
    HIGHLIGHTER,
    ERASER,
    EXCERPT_SELECT,

    /** Pen gesture mode: drag across printed text to select it. */
    TEXT_SELECT,

    /** Freeform loop selecting ink to move, recolor, duplicate or delete. */
    LASSO,

    /** Pen strokes snapped to lines, ellipses, triangles and rectangles. Persisted as [PEN]. */
    SHAPE,

    /** Opaque study tape that hides content until it is tapped. */
    MASK,

    /** Typed text boxes. */
    TEXT_BOX,

    /**
     * Ink style of [PEN] with a flat nib driven by pressure, tilt and barrel rotation. Only ever a
     * stroke style, never the selected tool. See `PremiumNib` for how its samples are read.
     */
    PREMIUM_PEN,

    /** Ink style of [PEN] with a round nib driven by pressure and speed. See `FountainNib`. */
    FOUNTAIN_PEN,
    ;

    /** Tools whose contact produces a wet ink stroke. */
    val drawsInk: Boolean
        get() = isPenInk || this == HIGHLIGHTER || this == SHAPE || this == MASK

    /** The pen tool itself and the ink styles it writes with. */
    val isPenInk: Boolean
        get() = this == PEN || this == PREMIUM_PEN || this == FOUNTAIN_PEN
}
