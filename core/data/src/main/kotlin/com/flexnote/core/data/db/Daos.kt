package com.flexnote.core.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

data class DocumentUriRow(val documentId: String, val uriString: String)

@Dao
interface DocumentDao {
    @Query("SELECT * FROM documents ORDER BY updatedAtEpochMs DESC")
    fun observeAllDocuments(): Flow<List<DocumentEntity>>

    @Query("SELECT * FROM documents WHERE documentId = :documentId LIMIT 1")
    suspend fun getDocumentById(documentId: String): DocumentEntity?

    @Query("SELECT documentId FROM documents WHERE uriString = :uriString LIMIT 1")
    suspend fun getDocumentIdByUri(uriString: String): String?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDocument(entity: DocumentEntity)

    @Query("UPDATE documents SET lastPageIndex = :pageIndex, updatedAtEpochMs = :updatedAtMs WHERE documentId = :documentId")
    suspend fun updateLastPage(documentId: String, pageIndex: Int, updatedAtMs: Long)

    @Query("UPDATE documents SET displayName = :displayName WHERE documentId = :documentId")
    suspend fun rename(documentId: String, displayName: String)

    @Query("UPDATE documents SET folderName = :folderName WHERE documentId = :documentId")
    suspend fun moveToFolder(documentId: String, folderName: String)

    @Query("UPDATE documents SET pageCount = :pageCount WHERE documentId = :documentId")
    suspend fun updatePageCount(documentId: String, pageCount: Int)

    @Query("UPDATE documents SET isFavorite = :isFavorite WHERE documentId = :documentId")
    suspend fun setFavorite(documentId: String, isFavorite: Boolean)

    @Query("UPDATE documents SET fileSizeBytes = :bytes WHERE documentId = :documentId")
    suspend fun updateFileSize(documentId: String, bytes: Long)

    @Query("SELECT documentId, uriString FROM documents WHERE fileSizeBytes = 0")
    suspend fun getDocumentsMissingFileSize(): List<DocumentUriRow>

    /**
     * Inserts or replaces a document row but keeps the user-owned [DocumentEntity.isFavorite] and, when the
     * incoming size is unknown (0), the cached [DocumentEntity.fileSizeBytes].
     */
    @Transaction
    suspend fun upsertPreservingLibraryFields(entity: DocumentEntity) {
        val existing = getDocumentById(entity.documentId)
        upsertDocument(
            if (existing == null) entity else entity.copy(
                isFavorite = existing.isFavorite,
                fileSizeBytes = if (entity.fileSizeBytes > 0) entity.fileSizeBytes else existing.fileSizeBytes,
            ),
        )
    }

    @Query("UPDATE documents SET noteDocumentId = :noteDocumentId WHERE documentId = :documentId")
    suspend fun setNoteDocument(documentId: String, noteDocumentId: String?)

    @Query("UPDATE documents SET noteDocumentId = NULL WHERE noteDocumentId = :noteDocumentId")
    suspend fun detachNoteDocumentEverywhere(noteDocumentId: String)

    @Query("DELETE FROM documents WHERE documentId = :documentId")
    suspend fun deleteDocumentRow(documentId: String)

    @Query("DELETE FROM page_strokes WHERE documentId = :documentId")
    suspend fun deleteDocumentStrokes(documentId: String)

    @Query("DELETE FROM text_boxes WHERE documentId = :documentId")
    suspend fun deleteDocumentTextBoxes(documentId: String)

    @Query("DELETE FROM bookmarks WHERE documentId = :documentId")
    suspend fun deleteDocumentBookmarks(documentId: String)

    @Query("DELETE FROM page_strokes WHERE documentId IN (SELECT stickyId FROM sticky_notes WHERE documentId = :documentId)")
    suspend fun deleteDocumentStickyInk(documentId: String)

    @Query("DELETE FROM sticky_notes WHERE documentId = :documentId")
    suspend fun deleteDocumentStickyNotes(documentId: String)

    /**
     * Removes a document with its ink, text boxes, bookmarks and sticky notes. Study notes are kept. Documents
     * that used it as their note document only lose the link.
     */
    @Transaction
    suspend fun deleteDocumentCascade(documentId: String) {
        // The notes lead to their ink, so the ink goes first.
        deleteDocumentStickyInk(documentId)
        deleteDocumentStickyNotes(documentId)
        deleteDocumentStrokes(documentId)
        deleteDocumentTextBoxes(documentId)
        deleteDocumentBookmarks(documentId)
        detachNoteDocumentEverywhere(documentId)
        deleteDocumentRow(documentId)
    }
}

@Dao
interface PageExtrasDao {
    @Query("SELECT * FROM bookmarks WHERE documentId = :documentId ORDER BY pageIndex ASC")
    fun observeBookmarks(documentId: String): Flow<List<BookmarkEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBookmark(entity: BookmarkEntity)

    @Query("DELETE FROM bookmarks WHERE documentId = :documentId AND pageIndex = :pageIndex")
    suspend fun deleteBookmark(documentId: String, pageIndex: Int)

    @Query("SELECT * FROM text_boxes WHERE documentId = :documentId ORDER BY createdAtEpochMs ASC")
    suspend fun getTextBoxes(documentId: String): List<TextBoxEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTextBoxes(entities: List<TextBoxEntity>)

    @Query("DELETE FROM text_boxes WHERE textBoxId IN (:ids)")
    suspend fun deleteTextBoxes(ids: List<String>)

    @Transaction
    suspend fun replaceTextBoxes(removedIds: List<String>, added: List<TextBoxEntity>) {
        deleteTextBoxes(removedIds)
        upsertTextBoxes(added)
    }
}

@Dao
interface StickyNoteDao {
    @Query("SELECT * FROM sticky_notes WHERE documentId = :documentId ORDER BY pageIndex ASC, partTopPt ASC, createdAtEpochMs ASC")
    fun observeNotes(documentId: String): Flow<List<StickyNoteEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertNote(entity: StickyNoteEntity)

    @Query("UPDATE sticky_notes SET title = :title WHERE stickyId = :stickyId")
    suspend fun setTitle(stickyId: String, title: String)

    @Query("UPDATE sticky_notes SET color = :color WHERE stickyId = :stickyId")
    suspend fun setColor(stickyId: String, color: String)

    @Query("UPDATE sticky_notes SET paperHeightPt = :heightPt WHERE stickyId = :stickyId")
    suspend fun setPaperHeight(stickyId: String, heightPt: Float)

    @Query("UPDATE sticky_notes SET markerXPt = :xPt, markerYPt = :yPt WHERE stickyId = :stickyId")
    suspend fun setMarker(stickyId: String, xPt: Float, yPt: Float)

    @Query("DELETE FROM page_strokes WHERE documentId = :stickyId")
    suspend fun deleteInk(stickyId: String)

    @Query("DELETE FROM sticky_notes WHERE stickyId = :stickyId")
    suspend fun deleteNoteRow(stickyId: String)

    @Transaction
    suspend fun deleteNote(stickyId: String) {
        deleteInk(stickyId)
        deleteNoteRow(stickyId)
    }

    @Query(
        "DELETE FROM sticky_notes WHERE stickyId = :stickyId " +
            "AND NOT EXISTS (SELECT 1 FROM page_strokes WHERE documentId = :stickyId)",
    )
    suspend fun deleteNoteIfBlank(stickyId: String)
}

@Dao
interface StrokeDao {
    @Query(
        "SELECT * FROM page_strokes WHERE documentId = :documentId AND pageIndex = :pageIndex ORDER BY zIndex ASC, createdAtEpochMs ASC",
    )
    fun observePageStrokes(documentId: String, pageIndex: Int): Flow<List<StrokeEntity>>

    @Query(
        "SELECT * FROM page_strokes WHERE documentId = :documentId AND pageIndex = :pageIndex ORDER BY zIndex ASC, createdAtEpochMs ASC",
    )
    suspend fun getPageStrokes(documentId: String, pageIndex: Int): List<StrokeEntity>

    @Query(
        "SELECT * FROM page_strokes WHERE documentId = :documentId ORDER BY pageIndex ASC, zIndex ASC, createdAtEpochMs ASC",
    )
    suspend fun getAllDocumentStrokes(documentId: String): List<StrokeEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertStroke(entity: StrokeEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertStrokes(entities: List<StrokeEntity>)

    @Query("DELETE FROM page_strokes WHERE strokeId IN (:strokeIds)")
    suspend fun deleteStrokesByIds(strokeIds: List<String>)

    @Transaction
    suspend fun replaceStrokes(removedIds: List<String>, added: List<StrokeEntity>) {
        // SQLite limits the number of bound variables per statement.
        removedIds.chunked(500).forEach { deleteStrokesByIds(it) }
        upsertStrokes(added)
    }

    @Query("DELETE FROM page_strokes WHERE documentId = :documentId AND pageIndex = :pageIndex")
    suspend fun deletePageStrokes(documentId: String, pageIndex: Int)

    @Query("SELECT COALESCE(MAX(zIndex), 0) FROM page_strokes WHERE documentId = :documentId AND pageIndex = :pageIndex")
    suspend fun getMaxZIndex(documentId: String, pageIndex: Int): Long
}

@Dao
interface NotebookDao {
    @Query("SELECT * FROM notebooks ORDER BY updatedAtEpochMs DESC")
    fun observeNotebooks(): Flow<List<NotebookEntity>>

    @Query("SELECT * FROM notebooks WHERE notebookId = :notebookId LIMIT 1")
    suspend fun getNotebook(notebookId: String): NotebookEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertNotebook(entity: NotebookEntity)

    @Query("SELECT * FROM note_blocks WHERE notebookId = :notebookId ORDER BY sortOrder ASC, createdAtEpochMs ASC")
    fun observeBlocks(notebookId: String): Flow<List<NoteBlockEntity>>

    @Query("SELECT * FROM note_blocks WHERE notebookId = :notebookId ORDER BY sortOrder ASC, createdAtEpochMs ASC")
    suspend fun getBlocks(notebookId: String): List<NoteBlockEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBlock(entity: NoteBlockEntity)

    @Query("UPDATE note_blocks SET commentaryText = :commentary WHERE blockId = :blockId")
    suspend fun updateBlockCommentary(blockId: String, commentary: String)

    @Query("DELETE FROM note_blocks WHERE blockId = :blockId")
    suspend fun deleteBlock(blockId: String)

    @Query("SELECT COALESCE(MAX(sortOrder), -1) FROM note_blocks WHERE notebookId = :notebookId")
    suspend fun getMaxSortOrder(notebookId: String): Int
}
