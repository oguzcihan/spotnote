package com.flexnote.core.domain.model

/** Page background of an app-created notebook. */
enum class PageTemplate(val label: String) {
    BLANK("Blank"),
    LINED("Lined"),
    GRID("Grid"),
    DOTTED("Dotted"),
    CORNELL("Cornell"),
}

data class PageBookmark(
    val documentId: String,
    val pageIndex: Int,
    val createdAtEpochMs: Long,
)

/** Typed text placed on a page, in canonical PDF points. Height follows from the wrapped text. */
data class TextBoxRecord(
    val textBoxId: String,
    val documentId: String,
    val pageIndex: Int,
    val leftPt: Float,
    val topPt: Float,
    val widthPt: Float,
    val text: String,
    val fontSizePt: Float,
    val colorArgb: Int,
    val createdAtEpochMs: Long,
)

data class OutlineEntry(
    val title: String,
    val pageIndex: Int,
    val depth: Int,
)
