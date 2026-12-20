package com.flexnote.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.graphics.vector.group
import androidx.compose.ui.unit.dp

private const val STROKE_WIDTH = 1.6f

private fun icon(name: String, block: ImageVector.Builder.() -> Unit): ImageVector =
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply(block).build()

/** An unfilled outline: round caps and joins, the colour comes from the icon tint. */
private fun ImageVector.Builder.line(d: String, width: Float = STROKE_WIDTH) {
    addPath(
        PathParser().parsePathString(d).toNodes(),
        stroke = SolidColor(Color.Black),
        strokeLineWidth = width,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round,
    )
}

private fun ImageVector.Builder.solid(d: String) {
    addPath(PathParser().parsePathString(d).toNodes(), fill = SolidColor(Color.Black))
}

/** One thin-line icon family for the whole top bar (24 viewport, 1.6 stroke, round ends). */
internal object FlexIcons {
    val Back = icon("Back") { line("M19 12H5M11 6l-6 6 6 6") }
    val Pages = icon("Pages") {
        line("M4.5 4.5h6v6h-6zM13.5 4.5h6v6h-6zM4.5 13.5h6v6h-6zM13.5 13.5h6v6h-6z")
    }
    val Eraser = icon("Eraser") {
        line("M13.5 4.5l6 6L11 19H7.5l-4-4zM8.5 9.5l6 6M12 19h8")
    }
    val Select = icon("Select") { line("M8 4h8M12 4v16M8 20h8") }
    val Clip = icon("Clip") { line("M7 3v14h14M3 7h14v14") }
    val Lasso = icon("Lasso") {
        line("M12 4c4.4 0 8 2.2 8 5s-3.6 5-8 5-8-2.2-8-5 3.6-5 8-5zM10 14c-.6 2.2-.2 3.8 1.5 5 1.2.9 2.6.9 3.5.4")
    }
    val Shape = icon("Shape") {
        line("M8 4.5L13 13.5H3zM20.5 15.5a5 5 0 1 1-10 0 5 5 0 0 1 10 0z")
    }
    val Tape = icon("Tape") {
        group(rotate = -20f, pivotX = 12f, pivotY = 12f) {
            line("M4 7.5h16l-1 1.5 1 1.5-1 1.5 1 1.5-1 1.5 1 1.5H4l1-1.5-1-1.5 1-1.5-1-1.5 1-1.5zM8.5 12h2M13 12h2")
        }
    }
    val TextBox = icon("TextBox") { line("M4 4h16v16H4zM8.5 9h7M12 9v7") }
    val Add = icon("Add") { line("M12 5v14M5 12h14") }
    val Undo = icon("Undo") { line("M9 14L4 9l5-5M4 9h10a6 6 0 0 1 0 12h-3") }
    val Redo = icon("Redo") { line("M15 14l5-5-5-5M20 9H10a6 6 0 0 0 0 12h3") }
    val More = icon("More") {
        solid("M12 4.2a1.6 1.6 0 1 0 0 3.2 1.6 1.6 0 0 0 0-3.2z")
        solid("M12 10.4a1.6 1.6 0 1 0 0 3.2 1.6 1.6 0 0 0 0-3.2z")
        solid("M12 16.6a1.6 1.6 0 1 0 0 3.2 1.6 1.6 0 0 0 0-3.2z")
    }
    val Eye = icon("Eye") {
        line("M2.5 12S6 5.5 12 5.5 21.5 12 21.5 12 18 18.5 12 18.5 2.5 12 2.5 12zM12 9.5a2.5 2.5 0 1 0 0 5 2.5 2.5 0 0 0 0-5z")
    }
    val EyeOff = icon("EyeOff") {
        line("M2.5 12S6 5.5 12 5.5c1.3 0 2.5.3 3.5.8M21.5 12s-3.5 6.5-9.5 6.5c-1.3 0-2.5-.3-3.5-.8M4 4l16 16")
    }
    val ChevronNext = icon("ChevronNext") { line("M9 6l6 6-6 6") }
    val Search = icon("Search") { line("M10.5 4a6.5 6.5 0 1 0 0 13 6.5 6.5 0 0 0 0-13zM15.5 15.5L20 20") }
    val Bookmark = icon("Bookmark") { line("M7 4h10v16l-5-4-5 4z") }
    val BookmarkFilled = icon("BookmarkFilled") {
        solid("M7 4h10v16l-5-4-5 4z")
        line("M7 4h10v16l-5-4-5 4z")
    }
    /** A note page with a pencil across its corner: floating quick notes. */
    val QuickNote = icon("QuickNote") { line("M14 4H5.5v16h13v-7M8.5 9h4M8.5 12.5h3M20.5 4.5l-1-1-7 7-.8 2.3 2.3-.8z") }
    val Notes = icon("Notes") { line("M3.5 5h17v14h-17zM12 5v14") }
    val Fullscreen = icon("Fullscreen") { line("M4 9V4h5M15 4h5v5M20 15v5h-5M9 20H4v-5") }
    val Lock = icon("Lock") { line("M6 10.5h12v9.5H6zM8.5 10.5V8a3.5 3.5 0 0 1 7 0v2.5M12 14v2.5") }
    val LockOpen = icon("LockOpen") { line("M6 10.5h12v9.5H6zM8.5 10.5V7a3.5 3.5 0 0 1 6.8-1.2M12 14v2.5") }
    val Close = icon("Close") { line("M6 6l12 12M18 6L6 18") }
    val ChevronUp = icon("ChevronUp") { line("M7 14l5-5 5 5") }
    val Outline = icon("Outline") { line("M9 6h11M9 12h11M9 18h11M4 6h.01M4 12h.01M4 18h.01", width = 2.2f) }
    val Annotated = icon("Annotated") { line("M3.5 15c1.6-6 3-9 4.5-9s.5 9 2.5 9 2-6 4-6 1.2 4.5 3 4.5 2-1.5 3-3") }
    val Chevron = icon("Chevron") { line("M7 10l5 5 5-5") }
    val Delete = icon("Delete") { line("M5 7h14M10 4h4M7 7l1 13h8l1-13M10 11v5M14 11v5") }
    val Export = icon("Export") { line("M12 4v11M7.5 10.5L12 15l4.5-4.5M5 19h14") }
    val Settings = icon("Settings") { line("M4 7h9M17 7h3M4 17h3M11 17h9M15 4.5v5M9 14.5v5") }
    val Backup = icon("Backup") { line("M12 16V6M7.5 10.5L12 6l4.5 4.5M5 19h14") }
    val Restore = icon("Restore") { line("M12 8v4l3 2M4.5 12a7.5 7.5 0 1 0 2.2-5.3M4 4v4h4") }
    val ViewSettings = icon("ViewSettings") {
        line("M5 3.5h10l4 4v13H5zM14.5 3.5v4.5H19M8 13h8M8 17h8M11 11v4M14 15v4")
    }
    val Marker = icon("Marker") { line("M14.5 4.5l5 5-8 8H7.5v-4zM7.5 17.5L4 20.5h6M12.5 6.5l5 5") }
    val Ruler = icon("Ruler") { line("M3.5 16.5L16.5 3.5l4 4-13 13zM7 13l2.5 2.5M10 10l2 2M13 7l2.5 2.5") }
    val Minus = icon("Minus") { line("M5 12h14") }
    val DragHandle = icon("DragHandle") { line("M5 9h14M5 15h14") }
    val ScrollHorizontal = icon("ScrollHorizontal") { line("M7 5.5h10v13H7zM3 12h2.5M3 12l1.8-1.8M3 12l1.8 1.8M21 12h-2.5M21 12l-1.8-1.8M21 12l-1.8 1.8") }
    val ScrollVertical = icon("ScrollVertical") { line("M6.5 7h11v10h-11zM12 3v2.5M12 3l-1.8 1.8M12 3l1.8 1.8M12 21v-2.5M12 21l-1.8-1.8M12 21l1.8-1.8") }
    val PageSingle = icon("PageSingle") { line("M7 4.5h10v15H7z") }
    val PageSpread = icon("PageSpread") { line("M3.5 5.5h8.5v13H3.5zM12 5.5h8.5v13H12z") }
    val Menu = icon("Menu") { line("M4 7h16M4 12h16M4 17h16") }
    val Documents = icon("Documents") { line("M7 3.5h8l4 4v13H7zM15 3.5v4h4M10 12.5h6M10 16h6") }
    val Folder = icon("Folder") { line("M3.5 6.5h6l2 2h9v10h-17z") }
    val FolderMove = icon("FolderMove") { line("M3.5 6.5h6l2 2h9v10h-17zM9 13.5h6M12.5 11l2.5 2.5-2.5 2.5") }
    val Star = icon("Star") { line("M12 4l2.4 5 5.4.7-4 3.8 1 5.4-4.8-2.7-4.8 2.7 1-5.4-4-3.8 5.4-.7z") }
    val StarFilled = icon("StarFilled") {
        solid("M12 4l2.4 5 5.4.7-4 3.8 1 5.4-4.8-2.7-4.8 2.7 1-5.4-4-3.8 5.4-.7z")
        line("M12 4l2.4 5 5.4.7-4 3.8 1 5.4-4.8-2.7-4.8 2.7 1-5.4-4-3.8 5.4-.7z")
    }
    val Sort = icon("Sort") { line("M7 5v14M7 19l-3-3M7 19l3-3M17 19V5M17 5l-3 3M17 5l3 3") }
    val ListView = icon("ListView") { line("M9 6h11M9 12h11M9 18h11M4.5 6h.01M4.5 12h.01M4.5 18h.01", width = 2.2f) }
    val GridView = icon("GridView") { line("M4.5 4.5h6v6h-6zM13.5 4.5h6v6h-6zM4.5 13.5h6v6h-6zM13.5 13.5h6v6h-6z") }
    val SelectMode = icon("SelectMode") { line("M4.5 4.5h15v15h-15zM8 12l3 3 5-6") }
    val Check = icon("Check") { line("M5 12.5l4.5 4.5L19 7.5") }
    val Recent = icon("Recent") { line("M12 4.5a7.5 7.5 0 1 0 0 15 7.5 7.5 0 0 0 0-15zM12 8v4.5l3 1.5") }
    val Notebook = icon("Notebook") { line("M6 3.5h12v17H6zM9 3.5v17M12 8h3") }
    val Pdf = icon("Pdf") { line("M7 3.5h8l4 4v13H7zM15 3.5v4h4M9.5 14h5") }
    val Filter = icon("Filter") { line("M4 6h16M7 12h10M10 18h4") }
    /** A square note with a folded corner. */
    val Sticky = icon("Sticky") { line("M5 4.5h14v9.5l-5.5 5.5H5zM19 14h-5.5v5.5M8.5 9h7M8.5 12.5h3.5") }
    val Rename = icon("Rename") { line("M14.5 5.5l4 4L8 20H4v-4zM12.5 7.5l4 4") }
}
