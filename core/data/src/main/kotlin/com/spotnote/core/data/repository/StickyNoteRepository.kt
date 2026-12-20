package com.spotnote.core.data.repository

import com.spotnote.core.data.db.StickyNoteDao
import com.spotnote.core.data.db.StickyNoteEntity
import com.spotnote.core.domain.model.PdfPoint
import com.spotnote.core.domain.model.PdfRect
import com.spotnote.core.domain.model.StickyColor
import com.spotnote.core.domain.model.StickyNote
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/** Sticky notes without their ink, which [StrokeRepository] keeps under the id of the note. */
class StickyNoteRepository(private val dao: StickyNoteDao) {

    /** Notes of a document in reading order: by page, then from top to bottom. */
    fun observe(documentId: String): Flow<List<StickyNote>> =
        dao.observeNotes(documentId).map { list -> list.map { it.toDomain() } }

    suspend fun getNotes(documentId: String): List<StickyNote> = observe(documentId).first()

    suspend fun upsert(note: StickyNote) = dao.upsertNote(
        StickyNoteEntity(
            stickyId = note.stickyId,
            documentId = note.documentId,
            pageIndex = note.pageIndex,
            partLeftPt = note.partRect.leftPt,
            partTopPt = note.partRect.topPt,
            partRightPt = note.partRect.rightPt,
            partBottomPt = note.partRect.bottomPt,
            title = note.title,
            color = note.color.name,
            paperHeightPt = note.paperHeightPt,
            createdAtEpochMs = note.createdAtEpochMs,
            markerXPt = note.markerAt?.xPt,
            markerYPt = note.markerAt?.yPt,
        ),
    )

    suspend fun setTitle(stickyId: String, title: String) = dao.setTitle(stickyId, title)

    suspend fun setColor(stickyId: String, color: StickyColor) = dao.setColor(stickyId, color.name)

    suspend fun setPaperHeight(stickyId: String, heightPt: Float) = dao.setPaperHeight(stickyId, heightPt)

    suspend fun setMarker(stickyId: String, centre: PdfPoint) = dao.setMarker(stickyId, centre.xPt, centre.yPt)

    /** Deletes the note together with its ink. */
    suspend fun delete(stickyId: String) = dao.deleteNote(stickyId)

    /** Discards a note that was never written on. */
    suspend fun deleteIfBlank(stickyId: String) = dao.deleteNoteIfBlank(stickyId)

    private fun StickyNoteEntity.toDomain() = StickyNote(
        stickyId = stickyId,
        documentId = documentId,
        pageIndex = pageIndex,
        partRect = PdfRect(partLeftPt, partTopPt, partRightPt, partBottomPt),
        title = title,
        color = StickyColor.entries.firstOrNull { it.name == color } ?: StickyColor.YELLOW,
        paperHeightPt = paperHeightPt,
        createdAtEpochMs = createdAtEpochMs,
        markerAt = markerXPt?.let { x -> markerYPt?.let { y -> PdfPoint(x, y) } },
    )
}
