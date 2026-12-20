package com.spotnote.core.pdf

import android.content.Context
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader

/**
 * Thread-safe, idempotent bootstrap guard for PdfBox-Android.
 *
 * Ensures [PDFBoxResourceLoader.init] executes exactly once using the application [Context]
 * before any `PDDocument.load`, `PDPageContentStream`, or `PDFTextStripperByArea` call.
 *
 * ## Cold-start font & glyph cache behavior
 * On the first operation that inspects font metrics or glyphs, PdfBox-Android scans available
 * system and bundled fonts and writes a reusable metadata cache to
 * `context.cacheDir/.pdfbox.cache`. Subsequent cold launches load this cache directly instead of
 * re-parsing TTF/OTF tables. If the OS or user clears app cache, `.pdfbox.cache` is rebuilt
 * lazily on the next background PDFBox call (always invoke PDFBox operations off the main thread).
 */
object PdfBoxInitializer {
    @Volatile
    private var initialized: Boolean = false

    private val lock = Any()

    fun isInitialized(): Boolean = initialized && runCatching { PDFBoxResourceLoader.isReady() }.getOrDefault(false)

    fun ensureInitialized(context: Context) {
        if (initialized && PDFBoxResourceLoader.isReady()) return
        synchronized(lock) {
            if (!PDFBoxResourceLoader.isReady()) {
                PDFBoxResourceLoader.init(context.applicationContext)
            }
            initialized = true
        }
    }

    /** Visible for unit tests that simulate process restart or reset state. */
    internal fun resetFlagForTesting() {
        synchronized(lock) {
            initialized = false
        }
    }
}
