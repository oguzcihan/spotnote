package com.flexnote.core.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.flexnote.core.data.db.FlexNoteDatabase
import com.flexnote.core.data.repository.DocumentRepository
import com.flexnote.core.data.repository.StickyNoteRepository
import com.flexnote.core.data.repository.StrokeRepository
import com.flexnote.core.domain.model.DocumentRecord
import com.flexnote.core.domain.model.DrawingTool
import com.flexnote.core.domain.model.PdfPoint
import com.flexnote.core.domain.model.PdfRect
import com.flexnote.core.domain.model.StickyColor
import com.flexnote.core.domain.model.StickyNote
import com.flexnote.core.domain.model.StrokeSample
import com.flexnote.core.domain.model.StrokeStyle
import com.flexnote.core.domain.model.VectorStrokeRecord
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class StickyNoteStorageRobolectricTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val db = Room.inMemoryDatabaseBuilder(context, FlexNoteDatabase::class.java).allowMainThreadQueries().build()
    private val documents = DocumentRepository(db.documentDao())
    private val strokes = StrokeRepository(db.strokeDao())
    private val stickies = StickyNoteRepository(db.stickyNoteDao())

    @After
    fun tearDown() = db.close()

    @Test
    fun noteRoundTripsAndUpdates() = runTest {
        val note = note("n1", "doc-1", page = 3).copy(title = "Çğış", color = StickyColor.PINK, paperHeightPt = 560f)
        stickies.upsert(note)
        assertEquals(listOf(note), stickies.observe("doc-1").first())

        stickies.setTitle("n1", "Part 2")
        stickies.setColor("n1", StickyColor.GREEN)
        stickies.setPaperHeight("n1", 760f)
        assertEquals(
            listOf(note.copy(title = "Part 2", color = StickyColor.GREEN, paperHeightPt = 760f)),
            stickies.observe("doc-1").first(),
        )
    }

    @Test
    fun markerKeepsThePlaceItWasMovedTo() = runTest {
        val moved = note("n1", "doc-1").copy(markerAt = PdfPoint(12.5f, 480f))
        stickies.upsert(moved)
        assertEquals(listOf(moved), stickies.getNotes("doc-1"))
        stickies.setMarker("n1", PdfPoint(99f, 10f))
        stickies.setTitle("n1", "Part 2")
        assertEquals(listOf(moved.copy(title = "Part 2", markerAt = PdfPoint(99f, 10f))), stickies.getNotes("doc-1"))
    }

    @Test
    fun notesComeInPageOrderThenTopToBottom() = runTest {
        stickies.upsert(note("late", "doc-1", page = 2))
        stickies.upsert(note("low", "doc-1", page = 0, top = 400f))
        stickies.upsert(note("high", "doc-1", page = 0, top = 20f))
        assertEquals(listOf("high", "low", "late"), stickies.observe("doc-1").first().map { it.stickyId })
    }

    @Test
    fun unknownColorReadsAsYellow() = runTest {
        stickies.upsert(note("n1", "doc-1"))
        db.openHelper.writableDatabase.execSQL("UPDATE sticky_notes SET color = 'TEAL'")
        assertEquals(StickyColor.YELLOW, stickies.observe("doc-1").first().single().color)
    }

    @Test
    fun deletingANoteDeletesItsInkOnly() = runTest {
        stickies.upsert(note("n1", "doc-1"))
        stickies.upsert(note("n2", "doc-1"))
        for (id in listOf("n1", "n2", "doc-1")) strokes.saveStroke(stroke("ink-$id", id))

        stickies.delete("n1")

        assertEquals(listOf("n2"), stickies.observe("doc-1").first().map { it.stickyId })
        assertTrue(strokes.getAllDocumentStrokes("n1").isEmpty())
        assertEquals(1, strokes.getAllDocumentStrokes("n2").size)
        assertEquals(1, strokes.getAllDocumentStrokes("doc-1").size)
    }

    @Test
    fun deletingADocumentDeletesItsNotesAndTheirInkOnly() = runTest {
        for (id in listOf("doc-1", "doc-2")) documents.upsertDocument(DocumentRecord(id, "file:///$id", id, 1, updatedAtEpochMs = 1L))
        stickies.upsert(note("n1", "doc-1"))
        stickies.upsert(note("n2", "doc-2"))
        strokes.saveStroke(stroke("s1", "n1"))
        strokes.saveStroke(stroke("s2", "n2"))
        strokes.saveStroke(stroke("p1", "doc-1"))

        documents.deleteDocument("doc-1")

        assertTrue(stickies.observe("doc-1").first().isEmpty())
        assertTrue(strokes.getAllDocumentStrokes("n1").isEmpty())
        assertTrue(strokes.getAllDocumentStrokes("doc-1").isEmpty())
        assertEquals(listOf("n2"), stickies.observe("doc-2").first().map { it.stickyId })
        assertEquals(listOf("s2"), strokes.getAllDocumentStrokes("n2").map { it.strokeId })
    }

    @Test
    fun blankNoteIsDiscardedButInkKeepsIt() = runTest {
        stickies.upsert(note("n1", "doc-1"))
        stickies.upsert(note("blank", "doc-1"))
        strokes.saveStroke(stroke("s1", "n1"))

        stickies.deleteIfBlank("n1")
        stickies.deleteIfBlank("blank")

        assertEquals(listOf("n1"), stickies.observe("doc-1").first().map { it.stickyId })
    }

    private fun note(id: String, documentId: String, page: Int = 0, top: Float = 20f) =
        StickyNote(id, documentId, page, PdfRect(10f, top, 200f, top + 100f), "Part", createdAtEpochMs = 1L)

    private fun stroke(id: String, documentId: String): VectorStrokeRecord {
        val samples = listOf(StrokeSample(1f, 1f), StrokeSample(5f, 5f, elapsedMillis = 8L))
        return VectorStrokeRecord(
            id, documentId, 0, StrokeStyle(DrawingTool.PEN, 0, 2f),
            VectorStrokeRecord.computeBoundingBox(samples, 2f), samples, 1L, 1L,
        )
    }
}
