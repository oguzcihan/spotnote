package com.spotnote.core.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.spotnote.core.data.db.SpotnoteDatabase
import com.spotnote.core.data.repository.DocumentRepository
import com.spotnote.core.data.saf.SafDocumentManager
import android.net.Uri
import java.io.File
import com.spotnote.core.data.repository.PageExtrasRepository
import com.spotnote.core.data.repository.StickyNoteRepository
import com.spotnote.core.data.repository.StrokeRepository
import com.spotnote.core.domain.model.DocumentRecord
import com.spotnote.core.domain.model.DrawingTool
import com.spotnote.core.domain.model.PdfPoint
import com.spotnote.core.domain.model.PdfRect
import com.spotnote.core.domain.model.StickyColor
import com.spotnote.core.domain.model.StickyNote
import com.spotnote.core.domain.model.StrokeSample
import com.spotnote.core.domain.model.StrokeStyle
import com.spotnote.core.domain.model.TextBoxRecord
import com.spotnote.core.domain.model.VectorStrokeRecord
import com.spotnote.core.domain.serialization.StrokeBinaryCodec
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class MigrationAndLibraryRobolectricTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun version1DatabaseKeepsItsRowsAndMatchesTheCurrentSchema() = runTest {
        createVersion1Database()
        val db = Room.databaseBuilder(context, SpotnoteDatabase::class.java, DB_NAME)
            .addMigrations(SpotnoteDatabase.MIGRATION_1_2, SpotnoteDatabase.MIGRATION_2_3, SpotnoteDatabase.MIGRATION_3_4, SpotnoteDatabase.MIGRATION_4_5, SpotnoteDatabase.MIGRATION_5_6)
            .allowMainThreadQueries()
            .build()

        // Opening validates the migrated schema against the entities.
        val doc = DocumentRepository(db.documentDao()).getDocument("doc-1")!!
        assertEquals("lecture.pdf", doc.displayName)
        assertEquals(false, doc.isNotebook)
        assertEquals("", doc.folderName)
        assertTrue(PageExtrasRepository(db.pageExtrasDao()).getTextBoxes("doc-1").isEmpty())
        db.close()
    }

    @Test
    fun version2DatabaseKeepsItsInkAndMetadata() = runTest {
        createVersion1Database()
        val ink = stroke("s", "doc-1")
        val file = context.getDatabasePath(DB_NAME)
        // Bring the file to a populated version 2, as it is on devices in use.
        FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context).name(file.name).callback(
                object : SupportSQLiteOpenHelper.Callback(2) {
                    override fun onCreate(db: SupportSQLiteDatabase) = Unit
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) =
                        SpotnoteDatabase.MIGRATION_1_2.migrate(db)
                },
            ).build(),
        ).use { helper ->
            val db = helper.writableDatabase
            assertEquals(2, db.version)
            db.execSQL("UPDATE documents SET isNotebook = 1, folderName = 'Physics'")
            db.execSQL("INSERT INTO bookmarks VALUES ('doc-1', 3, 7)")
            db.execSQL("INSERT INTO text_boxes VALUES ('t', 'doc-1', 1, 1, 2, 100, 'çğış', 12, 0, 1)")
            db.execSQL(
                "INSERT INTO page_strokes VALUES ('s', 'doc-1', 0, 1, 0, 0, 6, 6, ?, 1)",
                arrayOf(StrokeBinaryCodec.encode(ink)),
            )
        }

        val db = Room.databaseBuilder(context, SpotnoteDatabase::class.java, DB_NAME)
            .addMigrations(SpotnoteDatabase.MIGRATION_2_3, SpotnoteDatabase.MIGRATION_3_4, SpotnoteDatabase.MIGRATION_4_5, SpotnoteDatabase.MIGRATION_5_6)
            .allowMainThreadQueries()
            .build()
        val doc = DocumentRepository(db.documentDao()).getDocument("doc-1")!!
        assertEquals(true, doc.isNotebook)
        assertEquals("Physics", doc.folderName)
        assertNull(doc.noteDocumentId)
        assertEquals(listOf(ink), StrokeRepository(db.strokeDao()).getAllDocumentStrokes("doc-1"))
        val extras = PageExtrasRepository(db.pageExtrasDao())
        assertEquals("çğış", extras.getTextBoxes("doc-1").single().text)
        assertEquals(3, extras.observeBookmarks("doc-1").first().single().pageIndex)
        db.close()
    }

    @Test
    fun version3DatabaseMigratesToFavouritesAndSizesWithDefaults() = runTest {
        createVersion1Database()
        FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context).name(context.getDatabasePath(DB_NAME).name).callback(
                object : SupportSQLiteOpenHelper.Callback(3) {
                    override fun onCreate(db: SupportSQLiteDatabase) = Unit
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
                        SpotnoteDatabase.MIGRATION_1_2.migrate(db)
                        SpotnoteDatabase.MIGRATION_2_3.migrate(db)
                    }
                },
            ).build(),
        ).use { helper -> assertEquals(3, helper.writableDatabase.version) }

        val db = Room.databaseBuilder(context, SpotnoteDatabase::class.java, DB_NAME)
            .addMigrations(SpotnoteDatabase.MIGRATION_3_4, SpotnoteDatabase.MIGRATION_4_5, SpotnoteDatabase.MIGRATION_5_6)
            .allowMainThreadQueries()
            .build()
        val doc = DocumentRepository(db.documentDao()).getDocument("doc-1")!!
        assertEquals("lecture.pdf", doc.displayName)
        assertEquals(false, doc.isFavorite)
        assertEquals(0L, doc.fileSizeBytes)
        db.close()
    }

    @Test
    fun version4DatabaseGainsStickyNotesAndKeepsItsInk() = runTest {
        createVersion1Database()
        val ink = stroke("s", "doc-1")
        FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context).name(context.getDatabasePath(DB_NAME).name).callback(
                object : SupportSQLiteOpenHelper.Callback(4) {
                    override fun onCreate(db: SupportSQLiteDatabase) = Unit
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
                        SpotnoteDatabase.MIGRATION_1_2.migrate(db)
                        SpotnoteDatabase.MIGRATION_2_3.migrate(db)
                        SpotnoteDatabase.MIGRATION_3_4.migrate(db)
                    }
                },
            ).build(),
        ).use { helper ->
            val db = helper.writableDatabase
            assertEquals(4, db.version)
            db.execSQL("UPDATE documents SET isFavorite = 1")
            db.execSQL(
                "INSERT INTO page_strokes VALUES ('s', 'doc-1', 0, 1, 0, 0, 6, 6, ?, 1)",
                arrayOf(StrokeBinaryCodec.encode(ink)),
            )
        }

        val db = Room.databaseBuilder(context, SpotnoteDatabase::class.java, DB_NAME)
            .addMigrations(SpotnoteDatabase.MIGRATION_4_5, SpotnoteDatabase.MIGRATION_5_6)
            .allowMainThreadQueries()
            .build()
        assertEquals(true, DocumentRepository(db.documentDao()).getDocument("doc-1")!!.isFavorite)
        assertEquals(listOf(ink), StrokeRepository(db.strokeDao()).getAllDocumentStrokes("doc-1"))
        val note = StickyNote("n", "doc-1", 0, PdfRect(1f, 2f, 3f, 4f), "Part", createdAtEpochMs = 1L)
        StickyNoteRepository(db.stickyNoteDao()).apply {
            assertTrue(observe("doc-1").first().isEmpty())
            upsert(note)
            assertEquals(listOf(note), observe("doc-1").first())
        }
        db.close()
    }

    @Test
    fun version5DatabaseKeepsItsStickyNotes() = runTest {
        createVersion1Database()
        FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context).name(context.getDatabasePath(DB_NAME).name).callback(
                object : SupportSQLiteOpenHelper.Callback(5) {
                    override fun onCreate(db: SupportSQLiteDatabase) = Unit
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
                        SpotnoteDatabase.MIGRATION_1_2.migrate(db)
                        SpotnoteDatabase.MIGRATION_2_3.migrate(db)
                        SpotnoteDatabase.MIGRATION_3_4.migrate(db)
                        SpotnoteDatabase.MIGRATION_4_5.migrate(db)
                    }
                },
            ).build(),
        ).use { helper ->
            val db = helper.writableDatabase
            assertEquals(5, db.version)
            db.execSQL("INSERT INTO sticky_notes VALUES ('n', 'doc-1', 2, 1, 2, 3, 4, 'Part', 'PINK', 560, 7)")
            db.execSQL(
                "INSERT INTO page_strokes VALUES ('s', 'n', 0, 1, 0, 0, 6, 6, ?, 1)",
                arrayOf(StrokeBinaryCodec.encode(stroke("s", "n"))),
            )
        }

        val db = Room.databaseBuilder(context, SpotnoteDatabase::class.java, DB_NAME)
            .addMigrations(SpotnoteDatabase.MIGRATION_5_6)
            .allowMainThreadQueries()
            .build()
        val note = StickyNote("n", "doc-1", 2, PdfRect(1f, 2f, 3f, 4f), "Part", StickyColor.PINK, 560f, 7L)
        val stickies = StickyNoteRepository(db.stickyNoteDao())
        assertEquals(listOf(note), stickies.getNotes("doc-1"))
        assertEquals(listOf("s"), StrokeRepository(db.strokeDao()).getAllDocumentStrokes("n").map { it.strokeId })
        stickies.setMarker("n", PdfPoint(30f, 40f))
        assertEquals(listOf(note.copy(markerAt = PdfPoint(30f, 40f))), stickies.getNotes("doc-1"))
        db.close()
    }

    @Test
    fun favouriteAndSizeCanBeSetAndSurviveReopeningUpserts() = runTest {
        val db = Room.inMemoryDatabaseBuilder(context, SpotnoteDatabase::class.java).allowMainThreadQueries().build()
        val documents = DocumentRepository(db.documentDao())
        documents.upsertDocument(DocumentRecord("d", "file:///d.pdf", "d", 1, updatedAtEpochMs = 1L))
        documents.setFavorite("d", true)
        documents.updateFileSize("d", 1234L)

        // Re-opening builds a fresh record with default favourite/size.
        documents.upsertDocument(DocumentRecord("d", "file:///d.pdf", "d", 5, lastPageIndex = 2, updatedAtEpochMs = 2L))
        documents.getDocument("d")!!.let {
            assertEquals(true, it.isFavorite)
            assertEquals(1234L, it.fileSizeBytes)
            assertEquals(5, it.pageCount)
        }

        documents.setFavorite("d", false)
        assertEquals(false, documents.getDocument("d")!!.isFavorite)
        documents.upsertDocument(DocumentRecord("d", "file:///d.pdf", "d", 5, updatedAtEpochMs = 3L, fileSizeBytes = 99L))
        assertEquals(99L, documents.getDocument("d")!!.fileSizeBytes)
        db.close()
    }

    @Test
    fun sizeLookupAndBackfillUseMetadataOnly() = runTest {
        val sizes = SafDocumentManager(context)
        val file = File(context.filesDir, "sized.pdf").apply { writeBytes(ByteArray(2048)) }
        val uri = Uri.fromFile(file)
        assertEquals(2048L, sizes.querySizeBytes(uri))
        assertNull(sizes.querySizeBytes(Uri.fromFile(File(context.filesDir, "missing.pdf"))))
        assertNull(sizes.querySizeBytes(Uri.parse("content://nobody/doc")))

        val db = Room.inMemoryDatabaseBuilder(context, SpotnoteDatabase::class.java).allowMainThreadQueries().build()
        val documents = DocumentRepository(db.documentDao())
        documents.upsertDocument(DocumentRecord("a", uri.toString(), "a", 1, updatedAtEpochMs = 1L))
        documents.upsertDocument(DocumentRecord("b", "file:///nonexistent/b.pdf", "b", 1, updatedAtEpochMs = 1L))
        documents.upsertDocument(DocumentRecord("c", uri.toString(), "c", 1, updatedAtEpochMs = 1L, fileSizeBytes = 7L))

        assertEquals(1, documents.backfillMissingFileSizes(sizes))
        assertEquals(2048L, documents.getDocument("a")!!.fileSizeBytes)
        assertEquals(0L, documents.getDocument("b")!!.fileSizeBytes)
        assertEquals(7L, documents.getDocument("c")!!.fileSizeBytes)

        file.writeBytes(ByteArray(10))
        assertEquals(10L, documents.refreshFileSize("a", uri, sizes))
        assertEquals(10L, documents.getDocument("a")!!.fileSizeBytes)
        assertNull(documents.refreshFileSize("b", Uri.parse("file:///nonexistent/b.pdf"), sizes))
        db.close()
    }

    @Test
    fun noteDocumentLinkSurvivesReopeningAndEndsWithTheNotebook() = runTest {
        val db = Room.inMemoryDatabaseBuilder(context, SpotnoteDatabase::class.java).allowMainThreadQueries().build()
        val documents = DocumentRepository(db.documentDao())
        for (id in listOf("pdf", "note")) documents.upsertDocument(DocumentRecord(id, "file:///$id", id, 1, updatedAtEpochMs = 1L))

        documents.setNoteDocument("pdf", "note")
        documents.upsertDocument(documents.getDocument("pdf")!!.copy(pageCount = 2))
        assertEquals("note", documents.getDocument("pdf")!!.noteDocumentId)

        documents.deleteDocument("note")
        assertNull(documents.getDocument("pdf")!!.noteDocumentId)
        db.close()
    }

    @Test
    fun deletingADocumentRemovesItsAnnotationsOnly() = runTest {
        val db = Room.inMemoryDatabaseBuilder(context, SpotnoteDatabase::class.java).allowMainThreadQueries().build()
        val strokes = StrokeRepository(db.strokeDao())
        val extras = PageExtrasRepository(db.pageExtrasDao())
        val documents = DocumentRepository(db.documentDao())
        for (id in listOf("a", "b")) {
            strokes.replaceStrokes(emptyList(), listOf(stroke("s-$id", id)))
            extras.setBookmarked(id, 2, true)
            extras.replaceTextBoxes(emptyList(), listOf(TextBoxRecord("t-$id", id, 0, 1f, 2f, 100f, "çğış", 12f, 0, 1L)))
        }

        documents.deleteDocument("a")

        assertNull(documents.getDocument("a"))
        assertTrue(strokes.getAllDocumentStrokes("a").isEmpty())
        assertTrue(extras.getTextBoxes("a").isEmpty())
        assertTrue(extras.observeBookmarks("a").first().isEmpty())
        assertEquals(1, strokes.getAllDocumentStrokes("b").size)
        assertEquals("çğış", extras.getTextBoxes("b").single().text)
        assertEquals(2, extras.observeBookmarks("b").first().single().pageIndex)
        db.close()
    }

    @Test
    fun replacingAStrokeWithTheSameIdUpdatesItInPlace() = runTest {
        val db = Room.inMemoryDatabaseBuilder(context, SpotnoteDatabase::class.java).allowMainThreadQueries().build()
        val strokes = StrokeRepository(db.strokeDao())
        val original = stroke("s", "a")
        strokes.saveStroke(original)
        val recolored = original.copy(style = original.style.copy(colorArgb = 42))
        strokes.replaceStrokes(listOf("s"), listOf(recolored))
        assertEquals(listOf(recolored), strokes.getPageStrokes("a", 0))
        db.close()
    }

    private fun stroke(id: String, documentId: String): VectorStrokeRecord {
        val samples = listOf(StrokeSample(1f, 1f), StrokeSample(5f, 5f, elapsedMillis = 8L))
        return VectorStrokeRecord(
            id, documentId, 0, StrokeStyle(DrawingTool.PEN, 0, 2f),
            VectorStrokeRecord.computeBoundingBox(samples, 2f), samples, 1L, 1L,
        )
    }

    private fun createVersion1Database() {
        val file = context.getDatabasePath(DB_NAME)
        file.parentFile?.mkdirs()
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            db.execSQL("CREATE TABLE documents (documentId TEXT NOT NULL, uriString TEXT NOT NULL, displayName TEXT NOT NULL, pageCount INTEGER NOT NULL, lastPageIndex INTEGER NOT NULL, updatedAtEpochMs INTEGER NOT NULL, PRIMARY KEY(documentId))")
            db.execSQL("CREATE TABLE page_strokes (strokeId TEXT NOT NULL, documentId TEXT NOT NULL, pageIndex INTEGER NOT NULL, zIndex INTEGER NOT NULL, bboxLeftPt REAL NOT NULL, bboxTopPt REAL NOT NULL, bboxRightPt REAL NOT NULL, bboxBottomPt REAL NOT NULL, fxskBlob BLOB NOT NULL, createdAtEpochMs INTEGER NOT NULL, PRIMARY KEY(strokeId))")
            db.execSQL("CREATE INDEX index_page_strokes_documentId_pageIndex_zIndex ON page_strokes (documentId, pageIndex, zIndex)")
            db.execSQL("CREATE TABLE notebooks (notebookId TEXT NOT NULL, title TEXT NOT NULL, linkedDocumentId TEXT, updatedAtEpochMs INTEGER NOT NULL, PRIMARY KEY(notebookId))")
            db.execSQL("CREATE TABLE note_blocks (blockId TEXT NOT NULL, notebookId TEXT NOT NULL, sortOrder INTEGER NOT NULL, commentaryText TEXT NOT NULL, quotedPdfText TEXT, snapshotPath TEXT, backlinkDocumentId TEXT, backlinkDocumentTitle TEXT, backlinkPageIndex INTEGER, backlinkLeftPt REAL, backlinkTopPt REAL, backlinkRightPt REAL, backlinkBottomPt REAL, createdAtEpochMs INTEGER NOT NULL, PRIMARY KEY(blockId))")
            db.execSQL("CREATE INDEX index_note_blocks_notebookId_sortOrder ON note_blocks (notebookId, sortOrder)")
            db.execSQL("INSERT INTO documents VALUES ('doc-1', 'file:///x.pdf', 'lecture.pdf', 4, 2, 10)")
            db.version = 1
        }
    }

    private companion object {
        const val DB_NAME = "migration-test.db"
    }
}
