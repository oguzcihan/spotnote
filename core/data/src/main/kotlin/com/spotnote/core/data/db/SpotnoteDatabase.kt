package com.spotnote.core.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/** Room schema version; the backup manifest records it to refuse archives from newer builds. */
const val SPOTNOTE_SCHEMA_VERSION = 6

@Database(
    entities = [
        DocumentEntity::class,
        StrokeEntity::class,
        NotebookEntity::class,
        NoteBlockEntity::class,
        BookmarkEntity::class,
        TextBoxEntity::class,
        StickyNoteEntity::class,
    ],
    version = SPOTNOTE_SCHEMA_VERSION,
    exportSchema = false,
)
abstract class SpotnoteDatabase : RoomDatabase() {
    abstract fun documentDao(): DocumentDao
    abstract fun strokeDao(): StrokeDao
    abstract fun notebookDao(): NotebookDao
    abstract fun pageExtrasDao(): PageExtrasDao
    abstract fun stickyNoteDao(): StickyNoteDao

    companion object {
        const val DATABASE_NAME = "spotnote.db"

        /** Adds library metadata, bookmarks and text boxes without touching existing rows. */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE documents ADD COLUMN isNotebook INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE documents ADD COLUMN folderName TEXT NOT NULL DEFAULT ''")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS bookmarks (documentId TEXT NOT NULL, pageIndex INTEGER NOT NULL, " +
                        "createdAtEpochMs INTEGER NOT NULL, PRIMARY KEY(documentId, pageIndex))",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS text_boxes (textBoxId TEXT NOT NULL, documentId TEXT NOT NULL, " +
                        "pageIndex INTEGER NOT NULL, leftPt REAL NOT NULL, topPt REAL NOT NULL, widthPt REAL NOT NULL, " +
                        "text TEXT NOT NULL, fontSizePt REAL NOT NULL, colorArgb INTEGER NOT NULL, " +
                        "createdAtEpochMs INTEGER NOT NULL, PRIMARY KEY(textBoxId))",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_text_boxes_documentId_pageIndex ON text_boxes (documentId, pageIndex)",
                )
            }
        }

        /** Lets a document remember the notebook opened beside it. */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE documents ADD COLUMN noteDocumentId TEXT")
            }
        }

        /** Library favourites and the cached source file size. */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE documents ADD COLUMN isFavorite INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE documents ADD COLUMN fileSizeBytes INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** Handwritten notes on parts of a page. */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS sticky_notes (stickyId TEXT NOT NULL, documentId TEXT NOT NULL, " +
                        "pageIndex INTEGER NOT NULL, partLeftPt REAL NOT NULL, partTopPt REAL NOT NULL, " +
                        "partRightPt REAL NOT NULL, partBottomPt REAL NOT NULL, title TEXT NOT NULL, color TEXT NOT NULL, " +
                        "paperHeightPt REAL NOT NULL, createdAtEpochMs INTEGER NOT NULL, PRIMARY KEY(stickyId))",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_sticky_notes_documentId_pageIndex ON sticky_notes (documentId, pageIndex)",
                )
            }
        }

        /** Lets the marker of a sticky note be moved on its page. */
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE sticky_notes ADD COLUMN markerXPt REAL")
                db.execSQL("ALTER TABLE sticky_notes ADD COLUMN markerYPt REAL")
            }
        }

        @Volatile
        private var instance: SpotnoteDatabase? = null

        fun getInstance(context: Context): SpotnoteDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    SpotnoteDatabase::class.java,
                    DATABASE_NAME,
                ).addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6).build().also { instance = it }
            }
        }
    }
}
