package com.flexnote.core.domain.model

/**
 * Tappable source link tying a study note block back to an exact PDF region.
 */
data class ExcerptBacklink(
    val documentId: String,
    val documentTitle: String,
    val pageIndex: Int,
    val rectPt: PdfRect,
) {
    init {
        require(pageIndex >= 0) { "pageIndex must be non-negative" }
    }
}

/**
 * Study notebook container stored locally in Room.
 */
data class StudyNotebook(
    val notebookId: String,
    val title: String,
    val linkedDocumentId: String? = null,
    val updatedAtEpochMs: Long,
)

/**
 * Ordered block inside a [StudyNotebook]. Can hold user commentary, an extracted PDF quote,
 * a cropped visual PNG snapshot path, and a tappable [ExcerptBacklink].
 */
data class NoteBlock(
    val blockId: String,
    val notebookId: String,
    val sortOrder: Int,
    val commentaryText: String,
    val quotedPdfText: String? = null,
    val snapshotPath: String? = null,
    val backlink: ExcerptBacklink? = null,
    val createdAtEpochMs: Long,
)

/**
 * Metadata for a locally imported PDF document (SAF persistable URI or app-private sample PDF).
 */
data class DocumentRecord(
    val documentId: String,
    val uriString: String,
    val displayName: String,
    val pageCount: Int,
    val lastPageIndex: Int = 0,
    val updatedAtEpochMs: Long,
)
