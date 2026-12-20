package com.flexnote.core.data

import android.content.Context
import com.flexnote.core.data.backup.LibraryBackup
import com.flexnote.core.data.db.FlexNoteDatabase
import com.flexnote.core.data.preferences.StylusPreferencesRepository
import com.flexnote.core.data.preferences.ToolPreferencesRepository
import com.flexnote.core.data.repository.DocumentRepository
import com.flexnote.core.data.repository.NotebookRepository
import com.flexnote.core.data.repository.PageExtrasRepository
import com.flexnote.core.data.repository.StickyNoteRepository
import com.flexnote.core.data.repository.StrokeRepository
import com.flexnote.core.data.saf.SafDocumentManager

/**
 * Facade bundling local-first repositories so `:app` remains decoupled from Room internals.
 */
class FlexNoteDataGraph private constructor(
    val documentRepository: DocumentRepository,
    val strokeRepository: StrokeRepository,
    val notebookRepository: NotebookRepository,
    val pageExtrasRepository: PageExtrasRepository,
    val stickyNoteRepository: StickyNoteRepository,
    val toolPreferencesRepository: ToolPreferencesRepository,
    val stylusPreferencesRepository: StylusPreferencesRepository,
    val safDocumentManager: SafDocumentManager,
    val libraryBackup: LibraryBackup,
) {
    companion object {
        fun create(context: Context): FlexNoteDataGraph {
            val appContext = context.applicationContext
            val db = FlexNoteDatabase.getInstance(appContext)
            return FlexNoteDataGraph(
                documentRepository = DocumentRepository(db.documentDao()),
                strokeRepository = StrokeRepository(db.strokeDao()),
                notebookRepository = NotebookRepository(db.notebookDao()),
                pageExtrasRepository = PageExtrasRepository(db.pageExtrasDao()),
                stickyNoteRepository = StickyNoteRepository(db.stickyNoteDao()),
                toolPreferencesRepository = ToolPreferencesRepository(appContext),
                stylusPreferencesRepository = StylusPreferencesRepository(appContext),
                safDocumentManager = SafDocumentManager(appContext),
                libraryBackup = LibraryBackup(appContext) { db.openHelper.writableDatabase },
            )
        }
    }
}
