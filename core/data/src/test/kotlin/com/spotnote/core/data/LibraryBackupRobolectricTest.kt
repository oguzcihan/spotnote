package com.spotnote.core.data

import android.content.Context
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.spotnote.core.data.backup.LibraryBackup
import com.spotnote.core.data.backup.RestoreApplier
import com.spotnote.core.data.db.SpotnoteDatabase
import com.spotnote.core.data.repository.DocumentRepository
import com.spotnote.core.data.repository.PageExtrasRepository
import com.spotnote.core.data.repository.StickyNoteRepository
import com.spotnote.core.data.repository.StrokeRepository
import com.spotnote.core.domain.backup.BackupFormat
import com.spotnote.core.domain.backup.BackupRejectedException
import com.spotnote.core.domain.backup.SafetyBackups
import com.spotnote.core.domain.model.DocumentRecord
import com.spotnote.core.domain.model.DrawingTool
import com.spotnote.core.domain.model.PdfRect
import com.spotnote.core.domain.model.StickyNote
import com.spotnote.core.domain.model.StrokeSample
import com.spotnote.core.domain.model.StrokeStyle
import com.spotnote.core.domain.model.TextBoxRecord
import com.spotnote.core.domain.model.VectorStrokeRecord
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileNotFoundException
import java.util.Random
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LibraryBackupRobolectricTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private var db: SpotnoteDatabase? = null
    private val backup = LibraryBackup(context) { openDb().openHelper.writableDatabase }
    private val pdfBytes = ByteArray(300_000).also { Random(7).nextBytes(it) }
    private val contentUri = Uri.parse("content://test.provider/lecture.pdf")

    @Before
    fun setUp() {
        // Every open gets a fresh stream, as a real provider hands out.
        shadowOf(context.contentResolver).registerInputStreamSupplier(contentUri) { ByteArrayInputStream(pdfBytes) }
    }

    @After
    fun tearDown() {
        db?.close()
        listOf("databases", "files", "shared_prefs").forEach { File(context.dataDir, it).deleteRecursively() }
    }

    @Test
    fun roundTripRestoresLibraryPreferencesFilesAndSourcePdfs() = runBlocking {
        val libraryFile = seedLibrary()
        val archive = File(context.cacheDir, "round-trip.zip")
        val manifest = archive.outputStream().use { backup.write(it, now = 1_000L) }
        assertEquals(2, manifest.documentCount)
        assertEquals(3, manifest.strokeCount)
        assertEquals(listOf("doc-saf"), manifest.sources.map { it.documentId })
        assertEquals(manifest, backup.inspect(archive))

        // Later changes, then the whole library is gone as after a reinstall.
        DocumentRepository(openDb().documentDao()).upsertDocument(DocumentRecord("late", "file:///late", "late", 1, updatedAtEpochMs = 9L))
        closeDb()
        wipeEverything()
        // A reinstall also loses the permission to read the original PDF.
        shadowOf(context.contentResolver).registerInputStreamSupplier(contentUri) { throw FileNotFoundException("gone") }

        backup.stage(archive)
        assertTrue(RestoreApplier.applyIfStaged(context))
        assertEquals("Library restored from backup", RestoreApplier.consumeResult(context))

        val documents = DocumentRepository(openDb().documentDao())
        val saf = documents.getDocument("doc-saf")!!
        val restoredPdf = File(Uri.parse(saf.uriString).path!!)
        assertEquals("file", Uri.parse(saf.uriString).scheme)
        assertEquals(File(context.filesDir, "documents"), restoredPdf.parentFile)
        assertArrayEquals(pdfBytes, restoredPdf.readBytes())
        assertEquals("Lecture", saf.displayName)
        assertEquals(libraryFile.readBytes().size, File(Uri.parse(documents.getDocument("doc-nb")!!.uriString).path!!).length().toInt())
        assertNull(documents.getDocument("late"))

        assertEquals(listOf("s-saf"), StrokeRepository(openDb().strokeDao()).getAllDocumentStrokes("doc-saf").map { it.strokeId })
        assertEquals(listOf("Part 2"), StickyNoteRepository(openDb().stickyNoteDao()).observe("doc-saf").first().map { it.title })
        assertEquals(listOf("s-sticky"), StrokeRepository(openDb().strokeDao()).getAllDocumentStrokes("sticky").map { it.strokeId })
        val extras = PageExtrasRepository(openDb().pageExtrasDao())
        assertEquals(3, extras.observeBookmarks("doc-saf").first().single().pageIndex)
        assertEquals("çğış", extras.getTextBoxes("doc-nb").single().text)
        assertEquals("png", File(context.filesDir, "excerpts/b1.png").readText())
        assertEquals("datastore", File(context.filesDir, "datastore/tool_preferences.preferences_pb").readText())
        assertTrue(File(context.dataDir, "shared_prefs/appearance.xml").readText().contains("DARK"))
        assertFalse(File(context.filesDir, "restore-staging").exists())
        assertFalse(File(context.filesDir, "restore-rollback").exists())
    }

    @Test
    fun backupFromASchemaV3DatabaseRestoresAndMigratesToV4() = runBlocking {
        val dbFile = context.getDatabasePath(SpotnoteDatabase.DATABASE_NAME).apply { parentFile!!.mkdirs() }
        // A version 3 library: documents table as shipped before favourites/sizes.
        val oldHelper = androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory().create(
            androidx.sqlite.db.SupportSQLiteOpenHelper.Configuration.builder(context).name(dbFile.name).callback(
                object : androidx.sqlite.db.SupportSQLiteOpenHelper.Callback(3) {
                    override fun onCreate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                        db.execSQL("CREATE TABLE documents (documentId TEXT NOT NULL, uriString TEXT NOT NULL, displayName TEXT NOT NULL, pageCount INTEGER NOT NULL, lastPageIndex INTEGER NOT NULL, updatedAtEpochMs INTEGER NOT NULL, isNotebook INTEGER NOT NULL DEFAULT 0, folderName TEXT NOT NULL DEFAULT '', noteDocumentId TEXT, PRIMARY KEY(documentId))")
                        db.execSQL("CREATE TABLE page_strokes (strokeId TEXT NOT NULL, documentId TEXT NOT NULL, pageIndex INTEGER NOT NULL, zIndex INTEGER NOT NULL, bboxLeftPt REAL NOT NULL, bboxTopPt REAL NOT NULL, bboxRightPt REAL NOT NULL, bboxBottomPt REAL NOT NULL, fxskBlob BLOB NOT NULL, createdAtEpochMs INTEGER NOT NULL, PRIMARY KEY(strokeId))")
                        db.execSQL("CREATE INDEX index_page_strokes_documentId_pageIndex_zIndex ON page_strokes (documentId, pageIndex, zIndex)")
                        db.execSQL("CREATE TABLE notebooks (notebookId TEXT NOT NULL, title TEXT NOT NULL, linkedDocumentId TEXT, updatedAtEpochMs INTEGER NOT NULL, PRIMARY KEY(notebookId))")
                        db.execSQL("CREATE TABLE note_blocks (blockId TEXT NOT NULL, notebookId TEXT NOT NULL, sortOrder INTEGER NOT NULL, commentaryText TEXT NOT NULL, quotedPdfText TEXT, snapshotPath TEXT, backlinkDocumentId TEXT, backlinkDocumentTitle TEXT, backlinkPageIndex INTEGER, backlinkLeftPt REAL, backlinkTopPt REAL, backlinkRightPt REAL, backlinkBottomPt REAL, createdAtEpochMs INTEGER NOT NULL, PRIMARY KEY(blockId))")
                        db.execSQL("CREATE INDEX index_note_blocks_notebookId_sortOrder ON note_blocks (notebookId, sortOrder)")
                        db.execSQL("CREATE TABLE bookmarks (documentId TEXT NOT NULL, pageIndex INTEGER NOT NULL, createdAtEpochMs INTEGER NOT NULL, PRIMARY KEY(documentId, pageIndex))")
                        db.execSQL("CREATE TABLE text_boxes (textBoxId TEXT NOT NULL, documentId TEXT NOT NULL, pageIndex INTEGER NOT NULL, leftPt REAL NOT NULL, topPt REAL NOT NULL, widthPt REAL NOT NULL, text TEXT NOT NULL, fontSizePt REAL NOT NULL, colorArgb INTEGER NOT NULL, createdAtEpochMs INTEGER NOT NULL, PRIMARY KEY(textBoxId))")
                        db.execSQL("CREATE INDEX index_text_boxes_documentId_pageIndex ON text_boxes (documentId, pageIndex)")
                        db.execSQL("INSERT INTO documents VALUES ('old', 'content://test.provider/lecture.pdf', 'Old', 3, 1, 5, 0, 'Physics', NULL)")
                    }
                    override fun onUpgrade(db: androidx.sqlite.db.SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                },
            ).build(),
        )
        val v3Backup = LibraryBackup(context) { oldHelper.writableDatabase }
        val archive = File(context.cacheDir, "v3.zip")
        archive.outputStream().use { v3Backup.write(it, now = 1_000L) }
        oldHelper.close()
        wipeEverything()

        backup.stage(archive)
        assertTrue(RestoreApplier.applyIfStaged(context))

        val restored = DocumentRepository(openDb().documentDao()).getDocument("old")!!
        assertEquals("Physics", restored.folderName)
        assertEquals(false, restored.isFavorite)
        assertEquals(0L, restored.fileSizeBytes)
    }

    @Test
    fun aStillReadableOriginalPdfIsKeptInsteadOfTheCopy() = runBlocking {
        seedLibrary()
        val archive = writeArchive()
        closeDb()

        backup.stage(archive)
        assertTrue(RestoreApplier.applyIfStaged(context))

        assertEquals(contentUri.toString(), DocumentRepository(openDb().documentDao()).getDocument("doc-saf")!!.uriString)
        assertFalse(File(context.filesDir, "documents/doc-saf.pdf").exists())
    }

    @Test
    fun stagingChangesNothingUntilItIsApplied() = runBlocking {
        seedLibrary()
        val archive = writeArchive()
        DocumentRepository(openDb().documentDao()).upsertDocument(DocumentRecord("late", "file:///late", "late", 1, updatedAtEpochMs = 9L))

        backup.stage(archive)

        assertNotNull(DocumentRepository(openDb().documentDao()).getDocument("late"))
        assertTrue(File(context.filesDir, "restore-staging/READY").exists())
    }

    @Test
    fun failedApplyPutsTheCurrentLibraryBack() = runBlocking {
        seedLibrary()
        val archive = writeArchive()
        DocumentRepository(openDb().documentDao()).upsertDocument(DocumentRecord("late", "file:///late", "late", 1, updatedAtEpochMs = 9L))
        File(context.filesDir, "excerpts/newer.png").writeText("newer")
        closeDb()
        backup.stage(archive)
        // The excerpts directory can not be set aside, after the database and preferences already were.
        File(context.filesDir, "restore-rollback/files/excerpts/blocker").apply { parentFile!!.mkdirs() }.writeText("x")

        assertFalse(RestoreApplier.applyIfStaged(context))

        assertTrue(RestoreApplier.consumeResult(context)!!.startsWith("Restore failed"))
        assertNotNull(DocumentRepository(openDb().documentDao()).getDocument("late"))
        assertEquals("newer", File(context.filesDir, "excerpts/newer.png").readText())
        assertTrue(File(context.dataDir, "shared_prefs/appearance.xml").readText().contains("DARK"))
        assertFalse(File(context.filesDir, "restore-staging").exists())
    }

    @Test
    fun foreignAndBrokenFilesAreRejectedWithoutChanges() = runBlocking {
        seedLibrary()
        val notZip = File(context.cacheDir, "notes.zip").apply { writeText("hello") }
        val foreign = zip("readme.txt" to "hi".toByteArray(), "manifest.json" to "{\"format\":\"other\"}".toByteArray())
        val noManifest = zip("db/spotnote.db" to ByteArray(10))

        for (file in listOf(notZip, foreign, noManifest)) assertRejected { backup.stage(file) }

        assertFalse(File(context.filesDir, "restore-staging").exists())
        assertNotNull(DocumentRepository(openDb().documentDao()).getDocument("doc-saf"))
    }

    @Test
    fun newerFormatOrDatabaseVersionIsRejected() = runBlocking {
        seedLibrary()
        val good = manifestJson()
        val newerFormat = zip("manifest.json" to good.replace("\"formatVersion\": 1", "\"formatVersion\": 2").toByteArray(), BackupFormat.DATABASE_ENTRY to ByteArray(8))
        val newerSchema = zip("manifest.json" to good.replace("\"schemaVersion\": 3", "\"schemaVersion\": 99").toByteArray(), BackupFormat.DATABASE_ENTRY to ByteArray(8))

        assertRejected { backup.inspect(newerFormat) }
        assertRejected { backup.inspect(newerSchema) }
        assertFalse(File(context.filesDir, "restore-staging").exists())
    }

    @Test
    fun pathTraversalEntryIsRejectedAndNothingIsWrittenOutside() = runBlocking {
        seedLibrary()
        val evil = zip(
            "manifest.json" to manifestJson().toByteArray(),
            BackupFormat.DATABASE_ENTRY to ByteArray(8),
            "files/excerpts/../../../evil.txt" to "pwned".toByteArray(),
        )

        assertRejected { backup.stage(evil) }

        assertFalse(File(context.filesDir.parentFile, "evil.txt").exists())
        assertFalse(File(context.filesDir, "restore-staging").exists())
    }

    @Test
    fun safetyBackupIsWrittenAndOnlyTheNewestThreeStay() = runBlocking {
        seedLibrary()
        repeat(5) { backup.writeSafetyBackup(now = 1_700_000_000_000L + it * 1_000L) }

        val kept = File(context.filesDir, "backups").listFiles().orEmpty().map { it.name }.sorted()
        assertEquals((2..4).map { SafetyBackups.fileName(1_700_000_000_000L + it * 1_000L) }, kept)
        assertEquals(2, backup.inspect(File(context.filesDir, "backups/${kept.last()}")).documentCount)
    }

    @Test
    fun unreadablePdfIsListedInsteadOfFailingTheBackup() = runBlocking {
        seedLibrary()
        DocumentRepository(openDb().documentDao())
            .upsertDocument(DocumentRecord("gone", "content://test.provider/revoked.pdf", "Revoked", 1, updatedAtEpochMs = 3L))

        val manifest = backup.inspect(writeArchive())

        assertEquals(listOf("Revoked"), manifest.skippedDocuments)
        assertEquals(listOf("doc-saf"), manifest.sources.map { it.documentId })
    }

    // --- helpers ---

    private fun openDb(): SpotnoteDatabase = db ?: Room.databaseBuilder(context, SpotnoteDatabase::class.java, SpotnoteDatabase.DATABASE_NAME)
        .addMigrations(SpotnoteDatabase.MIGRATION_1_2, SpotnoteDatabase.MIGRATION_2_3, SpotnoteDatabase.MIGRATION_3_4, SpotnoteDatabase.MIGRATION_4_5, SpotnoteDatabase.MIGRATION_5_6)
        .allowMainThreadQueries()
        .build()
        .also { db = it }

    private fun closeDb() {
        db?.close()
        db = null
    }

    private fun wipeEverything() {
        listOf("databases", "files", "shared_prefs").forEach { File(context.dataDir, it).deleteRecursively() }
    }

    private fun writeArchive(): File = File(context.cacheDir, "archive.zip").also { file -> file.outputStream().use { backup.write(it, now = 1_000L) } }

    private fun manifestJson(): String = backup.inspect(writeArchive()).toJson()

    /** A SAF-backed document and a notebook with ink, a bookmark and a text box, plus the loose files. */
    private suspend fun seedLibrary(): File {
        val documents = DocumentRepository(openDb().documentDao())
        val notebook = File(context.filesDir, "notebooks/nb.pdf").apply { parentFile!!.mkdirs(); writeBytes(ByteArray(2_000) { it.toByte() }) }
        documents.upsertDocument(DocumentRecord("doc-saf", contentUri.toString(), "Lecture", 4, 1, 5L, folderName = "Physics"))
        documents.upsertDocument(DocumentRecord("doc-nb", Uri.fromFile(notebook).toString(), "Notes", 2, 0, 6L, isNotebook = true))
        val strokes = StrokeRepository(openDb().strokeDao())
        strokes.saveStroke(stroke("s-saf", "doc-saf"))
        strokes.saveStroke(stroke("s-nb", "doc-nb"))
        strokes.saveStroke(stroke("s-sticky", "sticky"))
        StickyNoteRepository(openDb().stickyNoteDao())
            .upsert(StickyNote("sticky", "doc-saf", 2, PdfRect(1f, 2f, 3f, 4f), "Part 2", createdAtEpochMs = 1L))
        PageExtrasRepository(openDb().pageExtrasDao()).apply {
            setBookmarked("doc-saf", 3, true)
            replaceTextBoxes(emptyList(), listOf(TextBoxRecord("t", "doc-nb", 0, 1f, 2f, 100f, "çğış", 12f, 0, 1L)))
        }
        File(context.filesDir, "excerpts").mkdirs()
        File(context.filesDir, "excerpts/b1.png").writeText("png")
        File(context.filesDir, "datastore").mkdirs()
        File(context.filesDir, "datastore/tool_preferences.preferences_pb").writeText("datastore")
        context.getSharedPreferences("appearance", Context.MODE_PRIVATE).edit().putString("theme_mode", "DARK").commit()
        return notebook
    }

    private fun stroke(id: String, documentId: String): VectorStrokeRecord {
        val samples = listOf(StrokeSample(1f, 1f), StrokeSample(5f, 5f, elapsedMillis = 8L))
        return VectorStrokeRecord(
            id, documentId, 0, StrokeStyle(DrawingTool.PEN, 0, 2f),
            VectorStrokeRecord.computeBoundingBox(samples, 2f), samples, 1L, 1L,
        )
    }

    private fun zip(vararg entries: Pair<String, ByteArray>): File {
        val file = File(context.cacheDir, "crafted-${System.nanoTime()}.zip")
        ZipOutputStream(file.outputStream()).use { out ->
            for ((name, bytes) in entries) {
                out.putNextEntry(ZipEntry(name))
                out.write(bytes)
                out.closeEntry()
            }
        }
        return file
    }

    private fun assertRejected(block: () -> Unit) {
        try {
            block()
            fail("Expected the archive to be rejected")
        } catch (_: BackupRejectedException) {
        }
    }
}
