package com.spotnote.ui.settings

import com.spotnote.core.domain.model.DrawingTool
import com.spotnote.core.domain.model.ToolbarLayout

/** Pure list edits behind the "Customize toolbar" page. */
internal object ToolbarEdit {
    /** Moves the item at [from] to [to]; out-of-range indices leave the list unchanged. */
    fun move(tools: List<DrawingTool>, from: Int, to: Int): List<DrawingTool> {
        if (from !in tools.indices || to !in tools.indices || from == to) return tools
        return tools.toMutableList().apply { add(to, removeAt(from)) }
    }

    /** The eraser can never be hidden. */
    fun canHide(tool: DrawingTool): Boolean = tool != DrawingTool.ERASER

    fun hide(tools: List<DrawingTool>, tool: DrawingTool): List<DrawingTool> =
        if (canHide(tool)) tools - tool else tools

    fun show(tools: List<DrawingTool>, tool: DrawingTool): List<DrawingTool> =
        if (tool in tools || tool !in ToolbarLayout.DEFAULT_TOOLS) tools else tools + tool

    fun hidden(tools: List<DrawingTool>): List<DrawingTool> = ToolbarLayout.DEFAULT_TOOLS.filter { it !in tools }
}
