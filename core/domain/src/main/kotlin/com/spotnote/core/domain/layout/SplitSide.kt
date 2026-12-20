package com.spotnote.core.domain.layout

/** Edge of the workspace where the second document sits. */
enum class SplitSide {
    LEFT, TOP, RIGHT, BOTTOM;

    /** The panes are next to each other rather than stacked. */
    val isHorizontal: Boolean get() = this == LEFT || this == RIGHT

    /** The second document comes before the main one in reading order. */
    val isLeading: Boolean get() = this == LEFT || this == TOP

    val opposite: SplitSide
        get() = when (this) {
            LEFT -> RIGHT
            RIGHT -> LEFT
            TOP -> BOTTOM
            BOTTOM -> TOP
        }

    companion object {
        /** Side whose edge is closest to the point relative to the area's size; null outside the area. */
        fun nearest(x: Float, y: Float, width: Float, height: Float): SplitSide? {
            if (width <= 0f || height <= 0f || x !in 0f..width || y !in 0f..height) return null
            val fx = x / width
            val fy = y / height
            return listOf(LEFT to fx, RIGHT to 1f - fx, TOP to fy, BOTTOM to 1f - fy).minBy { it.second }.first
        }
    }
}
