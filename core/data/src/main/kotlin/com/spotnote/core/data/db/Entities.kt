package com.spotnote.core.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "documents")
data class DocumentEntity(
    @PrimaryKey val documentId: String,
    val uriString: String,
    val displayName: String,
    val pageCount: Int,
    val lastPageIndex: Int,
    val updatedAtEpochMs: Long,
    @ColumnInfo(defaultValue = "0")
    val isNotebook: Boolean = false,
    @ColumnInfo(defaultValue = "")
    val folderName: String = "",
    val noteDocumentId: String? = null,
    @ColumnInfo(defaultValue = "0")
    val isFavorite: Boolean = false,
    /** Cached source size in bytes; 0 means unknown. */
    @ColumnInfo(defaultValue = "0")
    val fileSizeBytes: Long = 0,
)

@Entity(tableName = "bookmarks", primaryKeys = ["documentId", "pageIndex"])
data class BookmarkEntity(
    val documentId: String,
    val pageIndex: Int,
    val createdAtEpochMs: Long,
)

@Entity(
    tableName = "text_boxes",
    indices = [
        Index(value = ["documentId", "pageIndex"]),
    ],
)
data class TextBoxEntity(
    @PrimaryKey val textBoxId: String,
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

/** A handwritten note on a part of a page. Its ink is in `page_strokes` under `stickyId` as the document. */
@Entity(
    tableName = "sticky_notes",
    indices = [
        Index(value = ["documentId", "pageIndex"]),
    ],
)
data class StickyNoteEntity(
    @PrimaryKey val stickyId: String,
    val documentId: String,
    val pageIndex: Int,
    val partLeftPt: Float,
    val partTopPt: Float,
    val partRightPt: Float,
    val partBottomPt: Float,
    val title: String,
    val color: String,
    val paperHeightPt: Float,
    val createdAtEpochMs: Long,
    /** Centre of the moved page marker; null while it sits on the part. */
    val markerXPt: Float? = null,
    val markerYPt: Float? = null,
)

/**
 * Persisted vector stroke indexed by `(documentId, pageIndex, zIndex)`.
 * Bounding-box columns enable O(n) broad-phase AABB pre-filtering (`RectF.intersects`)
 * before deserializing or running narrow-phase polyline distance checks.
 */
@Entity(
    tableName = "page_strokes",
    indices = [
        Index(value = ["documentId", "pageIndex", "zIndex"]),
    ],
)
data class StrokeEntity(
    @PrimaryKey val strokeId: String,
    val documentId: String,
    val pageIndex: Int,
    val zIndex: Long,
    val bboxLeftPt: Float,
    val bboxTopPt: Float,
    val bboxRightPt: Float,
    val bboxBottomPt: Float,
    @ColumnInfo(typeAffinity = ColumnInfo.BLOB)
    val fxskBlob: ByteArray,
    val createdAtEpochMs: Long,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is StrokeEntity) return false
        return strokeId == other.strokeId &&
            documentId == other.documentId &&
            pageIndex == other.pageIndex &&
            zIndex == other.zIndex &&
            bboxLeftPt == other.bboxLeftPt &&
            bboxTopPt == other.bboxTopPt &&
            bboxRightPt == other.bboxRightPt &&
            bboxBottomPt == other.bboxBottomPt &&
            fxskBlob.contentEquals(other.fxskBlob) &&
            createdAtEpochMs == other.createdAtEpochMs
    }

    override fun hashCode(): Int {
        var result = strokeId.hashCode()
        result = 31 * result + documentId.hashCode()
        result = 31 * result + pageIndex
        result = 31 * result + zIndex.hashCode()
        result = 31 * result + bboxLeftPt.hashCode()
        result = 31 * result + bboxTopPt.hashCode()
        result = 31 * result + bboxRightPt.hashCode()
        result = 31 * result + bboxBottomPt.hashCode()
        result = 31 * result + fxskBlob.contentHashCode()
        result = 31 * result + createdAtEpochMs.hashCode()
        return result
    }
}

@Entity(tableName = "notebooks")
data class NotebookEntity(
    @PrimaryKey val notebookId: String,
    val title: String,
    val linkedDocumentId: String?,
    val updatedAtEpochMs: Long,
)

@Entity(
    tableName = "note_blocks",
    indices = [
        Index(value = ["notebookId", "sortOrder"]),
    ],
)
data class NoteBlockEntity(
    @PrimaryKey val blockId: String,
    val notebookId: String,
    val sortOrder: Int,
    val commentaryText: String,
    val quotedPdfText: String?,
    val snapshotPath: String?,
    val backlinkDocumentId: String?,
    val backlinkDocumentTitle: String?,
    val backlinkPageIndex: Int?,
    val backlinkLeftPt: Float?,
    val backlinkTopPt: Float?,
    val backlinkRightPt: Float?,
    val backlinkBottomPt: Float?,
    val createdAtEpochMs: Long,
)
