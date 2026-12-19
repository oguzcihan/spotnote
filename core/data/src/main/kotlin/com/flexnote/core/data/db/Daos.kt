package com.flexnote.core.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface DocumentDao {
    @Query("SELECT * FROM documents ORDER BY updatedAtEpochMs DESC")
    fun observeAllDocuments(): Flow<List<DocumentEntity>>

    @Query("SELECT * FROM documents WHERE documentId = :documentId LIMIT 1")
    suspend fun getDocumentById(documentId: String): DocumentEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDocument(entity: DocumentEntity)

    @Query("UPDATE documents SET lastPageIndex = :pageIndex, updatedAtEpochMs = :updatedAtMs WHERE documentId = :documentId")
    suspend fun updateLastPage(documentId: String, pageIndex: Int, updatedAtMs: Long)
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
