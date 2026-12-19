package com.flexnote

import android.app.Application
import com.flexnote.core.data.FlexNoteDataGraph
import com.flexnote.core.data.preferences.StylusPreferencesRepository
import com.flexnote.core.data.repository.DocumentRepository
import com.flexnote.core.data.repository.NotebookRepository
import com.flexnote.core.data.repository.StrokeRepository
import com.flexnote.core.data.saf.SafDocumentManager
import com.flexnote.core.pdf.PdfBoxInitializer
import com.flexnote.core.pdf.PdfBoxVectorFlattener
import com.flexnote.core.pdf.PdfExcerptExtractor
import com.flexnote.core.pdf.PdfRendererEngine

/**
 * Application bootstrap owning local-first repositories, PDF engine, and
 * thread-safe one-time `PdfBoxInitializer` setup.
 */
class FlexNoteApplication : Application() {

    lateinit var dataGraph: FlexNoteDataGraph
        private set
    val documentRepository: DocumentRepository get() = dataGraph.documentRepository
    val strokeRepository: StrokeRepository get() = dataGraph.strokeRepository
    val notebookRepository: NotebookRepository get() = dataGraph.notebookRepository
    val stylusPreferencesRepository: StylusPreferencesRepository get() = dataGraph.stylusPreferencesRepository
    val safDocumentManager: SafDocumentManager get() = dataGraph.safDocumentManager
    lateinit var pdfRendererEngine: PdfRendererEngine
        private set
    lateinit var pdfVectorFlattener: PdfBoxVectorFlattener
        private set
    lateinit var pdfExcerptExtractor: PdfExcerptExtractor
        private set

    override fun onCreate() {
        super.onCreate()
        // Safe one-time PdfBox-Android resource loader initialization before any PDFBox work.
        PdfBoxInitializer.ensureInitialized(this)

        dataGraph = FlexNoteDataGraph.create(this)
        pdfRendererEngine = PdfRendererEngine()
        pdfVectorFlattener = PdfBoxVectorFlattener(this)
        pdfExcerptExtractor = PdfExcerptExtractor(this)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_RUNNING_LOW) {
            pdfRendererEngine.trimMemory(aggressive = level >= TRIM_MEMORY_UI_HIDDEN)
        }
    }
}
