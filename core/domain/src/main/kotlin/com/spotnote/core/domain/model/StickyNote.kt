package com.spotnote.core.domain.model

import com.spotnote.core.domain.sticky.StickyPaper

/** Paper colours of a sticky note. Stored by name, so entries must not be renamed. */
enum class StickyColor(val label: String, val paperArgb: Int, val lineArgb: Int, val markerArgb: Int) {
    YELLOW("Yellow", 0xFFFFF9C4.toInt(), 0xFFE6DC9A.toInt(), 0xFFFDD835.toInt()),
    PINK("Pink", 0xFFFCE4EC.toInt(), 0xFFEBC4D2.toInt(), 0xFFF06292.toInt()),
    BLUE("Blue", 0xFFE3F2FD.toInt(), 0xFFBCD7EC.toInt(), 0xFF42A5F5.toInt()),
    GREEN("Green", 0xFFE8F5E9.toInt(), 0xFFC2DEC4.toInt(), 0xFF66BB6A.toInt()),
    ORANGE("Orange", 0xFFFFF3E0.toInt(), 0xFFEBD3B0.toInt(), 0xFFFFA726.toInt()),
}

/**
 * A handwritten note that belongs to one part of a page. Its ink is stored like page ink, under
 * [stickyId] as the document and page 0.
 */
data class StickyNote(
    val stickyId: String,
    val documentId: String,
    val pageIndex: Int,
    val partRect: PdfRect,
    val title: String,
    val color: StickyColor = StickyColor.YELLOW,
    val paperHeightPt: Float = StickyPaper.INITIAL_HEIGHT_PT,
    val createdAtEpochMs: Long,
    /** Centre of the page marker once the reader has moved it. */
    val markerAt: PdfPoint? = null,
) {
    /** Where the marker is: on the top right corner of the part until it is moved. */
    val markerPoint: PdfPoint get() = markerAt ?: PdfPoint(partRect.rightPt, partRect.topPt)
}
