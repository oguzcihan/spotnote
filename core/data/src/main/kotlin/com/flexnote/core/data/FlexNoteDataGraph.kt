package com.flexnote.core.data

import android.content.Context
import com.flexnote.core.data.db.FlexNoteDatabase
import com.flexnote.core.data.preferences.StylusPreferencesRepository
import com.flexnote.core.data.repository.DocumentRepository
import com.flexnote.core.data.repository.NotebookRepository
import com.flexnote.core.data.repository.StrokeRepository
import com.flexnote.core.data.saf.SafDocumentManager

/**
 * Facade bundling local-first repositories so `:app` remains decoupled from Room internals.
 */
class FlexNoteDataGraph private constructor(
    val documentRepository: DocumentRepository,
    val strokeRepository: StrokeRepository,
    val notebookRepository: NotebookRepository,
    val stylusPreferencesRepository: StylusPreferencesRepository,
    val safDocumentManager: SafDocumentManager,
) {
    companion object {
        fun create(context: Context): FlexNoteDataGraph {
            val appContext = context.applicationContext
            val db = FlexNoteDatabase.getInstance(appContext)
            return FlexNoteDataGraph(
                documentRepository = DocumentRepository(db.documentDao()),
                strokeRepository = StrokeRepository(db.strokeDao()),
                notebookRepository = NotebookRepository(db.notebookDao()),
                stylusPreferencesRepository = StylusPreferencesRepository(appContext),
                safDocumentManager = SafDocumentManager(appContext),
            )
        }
    }
}
