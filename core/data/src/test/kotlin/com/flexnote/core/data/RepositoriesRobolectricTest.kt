package com.flexnote.core.data

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.flexnote.core.data.db.FlexNoteDatabase
import com.flexnote.core.data.repository.DocumentRepository
import com.flexnote.core.data.repository.NotebookRepository
import com.flexnote.core.data.repository.StrokeRepository
import com.flexnote.core.domain.model.DocumentRecord
import com.flexnote.core.domain.model.DrawingTool
import com.flexnote.core.domain.model.ExcerptBacklink
import com.flexnote.core.domain.model.NoteBlock
import com.flexnote.core.domain.model.PdfRect
import com.flexnote.core.domain.model.StrokeSample
import com.flexnote.core.domain.model.StrokeStyle
import com.flexnote.core.domain.model.VectorStrokeRecord
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class RepositoriesRobolectricTest {

    private lateinit var db: FlexNoteDatabase
    private lateinit var documentRepo: DocumentRepository
    private lateinit var strokeRepo: StrokeRepository
    private lateinit var notebookRepo: NotebookRepository

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            FlexNoteDatabase::class.java,
        ).allowMainThreadQueries().build()
        documentRepo = DocumentRepository(db.documentDao())
        strokeRepo = StrokeRepository(db.strokeDao())
        notebookRepo = NotebookRepository(db.notebookDao())
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun strokeRepositoryRoundTripsFxskBlobAndOrdering() = runTest {
        documentRepo.upsertDocument(
            DocumentRecord("doc-1", "content://sample/doc.pdf", "doc.pdf", pageCount = 10, lastPageIndex = 2, updatedAtEpochMs = 1L),
        )
        val samples = listOf(
            StrokeSample(12f, 34f, 0.6f, 0.1f, 0.2f, 0L),
            StrokeSample(48f, 96f, 0.8f, 0.1f, 0.2f, 16L),
        )
        val s1 = VectorStrokeRecord(
            strokeId = "s-1",
            documentId = "doc-1",
            pageIndex = 2,
            style = StrokeStyle(DrawingTool.PEN, 0xFF1565C0.toInt(), 3.0f),
            boundingBoxPt = VectorStrokeRecord.computeBoundingBox(samples, 3.0f),
            samples = samples,
            createdAtEpochMs = 100L,
            zIndex = 2L,
        )
        val s2 = s1.copy(strokeId = "s-2", zIndex = 1L)
        strokeRepo.saveStrokes(listOf(s1, s2))

        val loaded = strokeRepo.getPageStrokes("doc-1", 2)
        assertEquals(listOf("s-2", "s-1"), loaded.map { it.strokeId })
        assertEquals(s1, loaded[1])

        strokeRepo.deleteStrokes(listOf("s-2"))
        assertEquals(listOf("s-1"), strokeRepo.getPageStrokes("doc-1", 2).map { it.strokeId })
    }

    @Test
    fun notebookRepositoryPersistsOrderedBlocksWithExcerptBacklinks() = runTest {
        val notebook = notebookRepo.getOrCreateDefaultNotebook(title = "Linear Algebra")
        val rect = PdfRect(48f, 120f, 310f, 240f)
        val block = NoteBlock(
            blockId = "b-1",
            notebookId = notebook.notebookId,
            sortOrder = 0,
            commentaryText = "Review eigen-decomposition proof",
            quotedPdfText = "A v = lambda v",
            snapshotPath = "/tmp/b-1.png",
            backlink = ExcerptBacklink("doc-1", "lecture.pdf", pageIndex = 4, rectPt = rect),
            createdAtEpochMs = 500L,
        )
        notebookRepo.upsertBlock(block)
        notebookRepo.updateCommentary("b-1", "Updated note text")

        val blocks = notebookRepo.getBlocks(notebook.notebookId)
        assertEquals(1, blocks.size)
        assertEquals("Updated note text", blocks[0].commentaryText)
        assertEquals(4, blocks[0].backlink?.pageIndex)
        assertEquals(rect, blocks[0].backlink?.rectPt)

        notebookRepo.deleteBlock("b-1")
        assertTrue(notebookRepo.getBlocks(notebook.notebookId).isEmpty())
    }
}
