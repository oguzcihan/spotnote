package com.flexnote.core.data.repository

import com.flexnote.core.data.db.DocumentDao
import com.flexnote.core.data.db.DocumentEntity
import com.flexnote.core.data.db.NoteBlockEntity
import com.flexnote.core.data.db.NotebookDao
import com.flexnote.core.data.db.NotebookEntity
import com.flexnote.core.data.db.StrokeDao
import com.flexnote.core.data.db.StrokeEntity
import com.flexnote.core.domain.model.DocumentRecord
import com.flexnote.core.domain.model.ExcerptBacklink
import com.flexnote.core.domain.model.NoteBlock
import com.flexnote.core.domain.model.PdfRect
import com.flexnote.core.domain.model.StudyNotebook
import com.flexnote.core.domain.model.VectorStrokeRecord
import com.flexnote.core.domain.serialization.StrokeBinaryCodec
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class DocumentRepository(private val dao: DocumentDao) {
    fun observeDocuments(): Flow<List<DocumentRecord>> =
        dao.observeAllDocuments().map { list -> list.map { it.toDomain() } }

    suspend fun getDocument(documentId: String): DocumentRecord? =
        dao.getDocumentById(documentId)?.toDomain()

    suspend fun upsertDocument(record: DocumentRecord) {
        dao.upsertDocument(
            DocumentEntity(
                documentId = record.documentId,
                uriString = record.uriString,
                displayName = record.displayName,
                pageCount = record.pageCount,
                lastPageIndex = record.lastPageIndex,
                updatedAtEpochMs = record.updatedAtEpochMs,
            ),
        )
    }

    suspend fun updateLastPage(documentId: String, pageIndex: Int, updatedAtMs: Long = System.currentTimeMillis()) {
        dao.updateLastPage(documentId, pageIndex, updatedAtMs)
    }

    private fun DocumentEntity.toDomain(): DocumentRecord = DocumentRecord(
        documentId = documentId,
        uriString = uriString,
        displayName = displayName,
        pageCount = pageCount,
        lastPageIndex = lastPageIndex,
        updatedAtEpochMs = updatedAtEpochMs,
    )
}

class StrokeRepository(private val dao: StrokeDao) {
    fun observePageStrokes(documentId: String, pageIndex: Int): Flow<List<VectorStrokeRecord>> =
        dao.observePageStrokes(documentId, pageIndex).map { entities ->
            entities.map { StrokeBinaryCodec.decode(it.fxskBlob) }
        }

    suspend fun getPageStrokes(documentId: String, pageIndex: Int): List<VectorStrokeRecord> =
        dao.getPageStrokes(documentId, pageIndex).map { StrokeBinaryCodec.decode(it.fxskBlob) }

    suspend fun getAllDocumentStrokes(documentId: String): List<VectorStrokeRecord> =
        dao.getAllDocumentStrokes(documentId).map { StrokeBinaryCodec.decode(it.fxskBlob) }

    suspend fun getNextZIndex(documentId: String, pageIndex: Int): Long =
        dao.getMaxZIndex(documentId, pageIndex) + 1L

    suspend fun saveStroke(stroke: VectorStrokeRecord) {
        dao.upsertStroke(stroke.toEntity())
    }

    suspend fun saveStrokes(strokes: List<VectorStrokeRecord>) {
        if (strokes.isEmpty()) return
        dao.upsertStrokes(strokes.map { it.toEntity() })
    }

    suspend fun deleteStrokes(strokeIds: List<String>) {
        if (strokeIds.isEmpty()) return
        dao.deleteStrokesByIds(strokeIds)
    }

    suspend fun clearPage(documentId: String, pageIndex: Int) {
        dao.deletePageStrokes(documentId, pageIndex)
    }

    private fun VectorStrokeRecord.toEntity(): StrokeEntity = StrokeEntity(
        strokeId = strokeId,
        documentId = documentId,
        pageIndex = pageIndex,
        zIndex = zIndex,
        bboxLeftPt = boundingBoxPt.leftPt,
        bboxTopPt = boundingBoxPt.topPt,
        bboxRightPt = boundingBoxPt.rightPt,
        bboxBottomPt = boundingBoxPt.bottomPt,
        fxskBlob = StrokeBinaryCodec.encode(this),
        createdAtEpochMs = createdAtEpochMs,
    )
}

class NotebookRepository(private val dao: NotebookDao) {
    fun observeNotebooks(): Flow<List<StudyNotebook>> =
        dao.observeNotebooks().map { list -> list.map { it.toDomain() } }

    suspend fun getOrCreateDefaultNotebook(
        notebookId: String = DEFAULT_NOTEBOOK_ID,
        title: String = "Study Notes",
        linkedDocumentId: String? = null,
    ): StudyNotebook {
        val existing = dao.getNotebook(notebookId)
        if (existing != null) return existing.toDomain()
        val created = NotebookEntity(
            notebookId = notebookId,
            title = title,
            linkedDocumentId = linkedDocumentId,
            updatedAtEpochMs = System.currentTimeMillis(),
        )
        dao.upsertNotebook(created)
        return created.toDomain()
    }

    fun observeBlocks(notebookId: String): Flow<List<NoteBlock>> =
        dao.observeBlocks(notebookId).map { list -> list.map { it.toDomain() } }

    suspend fun getBlocks(notebookId: String): List<NoteBlock> =
        dao.getBlocks(notebookId).map { it.toDomain() }

    suspend fun getNextSortOrder(notebookId: String): Int =
        dao.getMaxSortOrder(notebookId) + 1

    suspend fun upsertBlock(block: NoteBlock) {
        val backlink = block.backlink
        dao.upsertBlock(
            NoteBlockEntity(
                blockId = block.blockId,
                notebookId = block.notebookId,
                sortOrder = block.sortOrder,
                commentaryText = block.commentaryText,
                quotedPdfText = block.quotedPdfText,
                snapshotPath = block.snapshotPath,
                backlinkDocumentId = backlink?.documentId,
                backlinkDocumentTitle = backlink?.documentTitle,
                backlinkPageIndex = backlink?.pageIndex,
                backlinkLeftPt = backlink?.rectPt?.leftPt,
                backlinkTopPt = backlink?.rectPt?.topPt,
                backlinkRightPt = backlink?.rectPt?.rightPt,
                backlinkBottomPt = backlink?.rectPt?.bottomPt,
                createdAtEpochMs = block.createdAtEpochMs,
            ),
        )
    }

    suspend fun updateCommentary(blockId: String, commentary: String) {
        dao.updateBlockCommentary(blockId, commentary)
    }

    suspend fun deleteBlock(blockId: String) {
        dao.deleteBlock(blockId)
    }

    private fun NotebookEntity.toDomain(): StudyNotebook = StudyNotebook(
        notebookId = notebookId,
        title = title,
        linkedDocumentId = linkedDocumentId,
        updatedAtEpochMs = updatedAtEpochMs,
    )

    private fun NoteBlockEntity.toDomain(): NoteBlock {
        val backlink = if (
            backlinkDocumentId != null &&
            backlinkDocumentTitle != null &&
            backlinkPageIndex != null &&
            backlinkLeftPt != null &&
            backlinkTopPt != null &&
            backlinkRightPt != null &&
            backlinkBottomPt != null
        ) {
            ExcerptBacklink(
                documentId = backlinkDocumentId,
                documentTitle = backlinkDocumentTitle,
                pageIndex = backlinkPageIndex,
                rectPt = PdfRect(
                    leftPt = backlinkLeftPt,
                    topPt = backlinkTopPt,
                    rightPt = backlinkRightPt,
                    bottomPt = backlinkBottomPt,
                ),
            )
        } else {
            null
        }
        return NoteBlock(
            blockId = blockId,
            notebookId = notebookId,
            sortOrder = sortOrder,
            commentaryText = commentaryText,
            quotedPdfText = quotedPdfText,
            snapshotPath = snapshotPath,
            backlink = backlink,
            createdAtEpochMs = createdAtEpochMs,
        )
    }

    companion object {
        const val DEFAULT_NOTEBOOK_ID = "default-study-notebook"
    }
}
