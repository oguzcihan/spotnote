package com.flexnote.core.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        DocumentEntity::class,
        StrokeEntity::class,
        NotebookEntity::class,
        NoteBlockEntity::class,
    ],
    version = 1,
    exportSchema = false,
)
abstract class FlexNoteDatabase : RoomDatabase() {
    abstract fun documentDao(): DocumentDao
    abstract fun strokeDao(): StrokeDao
    abstract fun notebookDao(): NotebookDao

    companion object {
        private const val DATABASE_NAME = "flexnote.db"

        @Volatile
        private var instance: FlexNoteDatabase? = null

        fun getInstance(context: Context): FlexNoteDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    FlexNoteDatabase::class.java,
                    DATABASE_NAME,
                ).build().also { instance = it }
            }
        }
    }
}
