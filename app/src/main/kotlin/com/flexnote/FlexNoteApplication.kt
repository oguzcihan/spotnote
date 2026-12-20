package com.flexnote

import android.app.Application
import android.net.Uri
import com.flexnote.core.data.FlexNoteDataGraph
import com.flexnote.core.data.backup.LibraryBackup
import com.flexnote.core.data.backup.RestoreApplier
import com.flexnote.core.data.preferences.StylusPreferencesRepository
import com.flexnote.core.data.preferences.AppearancePreferences
import com.flexnote.core.data.preferences.ToolPreferencesRepository
import com.flexnote.core.data.repository.DocumentRepository
import com.flexnote.core.data.repository.NotebookRepository
import com.flexnote.core.data.repository.PageExtrasRepository
import com.flexnote.core.data.repository.StickyNoteRepository
import com.flexnote.core.data.repository.StrokeRepository
import com.flexnote.core.data.saf.SafDocumentManager
import com.flexnote.core.pdf.NotebookPdfGenerator
import com.flexnote.core.pdf.PdfBoxInitializer
import com.flexnote.core.pdf.PdfBoxVectorFlattener
import com.flexnote.core.pdf.PdfExcerptExtractor
import com.flexnote.core.pdf.PdfRendererEngine
import com.flexnote.core.pdf.PdfTextIndex
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.io.File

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
    val pageExtrasRepository: PageExtrasRepository get() = dataGraph.pageExtrasRepository
    val stickyNoteRepository: StickyNoteRepository get() = dataGraph.stickyNoteRepository
    val toolPreferencesRepository: ToolPreferencesRepository get() = dataGraph.toolPreferencesRepository
    val libraryBackup: LibraryBackup get() = dataGraph.libraryBackup
    val appearancePreferences: AppearancePreferences by lazy { AppearancePreferences(this) }

    /** For writes that must finish even when the activity is closed right after an edit. */
    val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    lateinit var pdfTextIndex: PdfTextIndex
        private set
    lateinit var notebookPdfGenerator: NotebookPdfGenerator
        private set
    lateinit var pdfRendererEngine: PdfRendererEngine
        private set

    /** The note document beside the main one needs its own: both classes keep one document open. */
    lateinit var notesRendererEngine: PdfRendererEngine
        private set
    lateinit var notesTextIndex: PdfTextIndex
        private set
    lateinit var pdfVectorFlattener: PdfBoxVectorFlattener
        private set
    lateinit var pdfExcerptExtractor: PdfExcerptExtractor
        private set

    override fun onCreate() {
        super.onCreate()
        // A staged restore replaces the database and preference files, so it must run before anything opens them.
        RestoreApplier.applyIfStaged(this)
        // Safe one-time PdfBox-Android resource loader initialization before any PDFBox work.
        PdfBoxInitializer.ensureInitialized(this)

        dataGraph = FlexNoteDataGraph.create(this)
        pdfRendererEngine = PdfRendererEngine()
        notesRendererEngine = PdfRendererEngine(cacheSizeBytes = NOTES_CACHE_BYTES)
        notesTextIndex = PdfTextIndex(this)
        pdfVectorFlattener = PdfBoxVectorFlattener(this)
        pdfExcerptExtractor = PdfExcerptExtractor(this)
        pdfTextIndex = PdfTextIndex(this)
        notebookPdfGenerator = NotebookPdfGenerator(this)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_RUNNING_LOW) {
            pdfRendererEngine.trimMemory(aggressive = level >= TRIM_MEMORY_UI_HIDDEN)
            notesRendererEngine.trimMemory(aggressive = level >= TRIM_MEMORY_UI_HIDDEN)
        }
    }

    /**
     * A restored PDF keeps its document id but lives at a new URI, so a known URI wins over the derived id.
     */
    suspend fun resolveDocumentId(uri: Uri): String =
        documentRepository.findIdByUri(uri.toString()) ?: safDocumentManager.deriveDocumentId(uri)

    fun coverFile(documentId: String): File = File(filesDir, "covers/$documentId.png")

    private companion object {
        /** A few half-width pages and their thumbnails. */
        const val NOTES_CACHE_BYTES = 48 * 1024 * 1024
    }
}
