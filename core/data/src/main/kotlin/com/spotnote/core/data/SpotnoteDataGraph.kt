package com.spotnote.core.data

import android.content.Context
import com.spotnote.core.data.backup.LibraryBackup
import com.spotnote.core.data.db.SpotnoteDatabase
import com.spotnote.core.data.preferences.StylusPreferencesRepository
import com.spotnote.core.data.preferences.ToolPreferencesRepository
import com.spotnote.core.data.repository.DocumentRepository
import com.spotnote.core.data.repository.NotebookRepository
import com.spotnote.core.data.repository.PageExtrasRepository
import com.spotnote.core.data.repository.StickyNoteRepository
import com.spotnote.core.data.repository.StrokeRepository
import com.spotnote.core.data.saf.SafDocumentManager

/**
 * Facade bundling local-first repositories so `:app` remains decoupled from Room internals.
 */
class SpotnoteDataGraph private constructor(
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
        fun create(context: Context): SpotnoteDataGraph {
            val appContext = context.applicationContext
            val db = SpotnoteDatabase.getInstance(appContext)
            return SpotnoteDataGraph(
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
