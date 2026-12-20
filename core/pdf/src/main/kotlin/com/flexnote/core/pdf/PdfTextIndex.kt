package com.flexnote.core.pdf

import android.content.Context
import com.flexnote.core.domain.model.OutlineEntry
import com.flexnote.core.domain.model.PdfRect
import com.flexnote.core.domain.text.PdfWord
import com.flexnote.core.domain.text.TextSearchHit
import com.flexnote.core.domain.text.TextSearcher
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.io.StringWriter
import kotlin.math.max
import kotlin.math.min

/**
 * Word geometry, full-text search and outline of the open document.
 *
 * The parsed [PDDocument] is kept between calls and is only opened on first use, so documents
 * that are merely read or drawn on never pay for it.
 */
class PdfTextIndex(private val context: Context) {

    private val mutex = Mutex()
    private var documentId: String? = null
    private var document: PDDocument? = null
    private val wordsByPage = HashMap<Int, List<PdfWord>>()

    suspend fun pageWords(documentId: String, pageIndex: Int, open: () -> InputStream): List<PdfWord> =
        withContext(Dispatchers.IO) {
            mutex.withLock { wordsOf(load(documentId, open), pageIndex) }
        }

    /** Searches page by page, reporting partial results so long documents feel responsive. */
    suspend fun search(
        documentId: String,
        query: String,
        open: () -> InputStream,
        onProgress: (List<TextSearchHit>) -> Unit,
    ): List<TextSearchHit> = withContext(Dispatchers.IO) {
        val hits = ArrayList<TextSearchHit>()
        val pageCount = mutex.withLock { load(documentId, open).numberOfPages }
        for (page in 0 until pageCount) {
            ensureActive()
            val found = mutex.withLock { TextSearcher.search(page, wordsOf(load(documentId, open), page), query) }
            if (found.isNotEmpty()) {
                hits.addAll(found)
                onProgress(hits.toList())
            }
            if (hits.size >= MAX_HITS) break
        }
        hits
    }

    suspend fun outline(documentId: String, open: () -> InputStream): List<OutlineEntry> =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val doc = load(documentId, open)
                val entries = ArrayList<OutlineEntry>()
                fun visit(first: PDOutlineItem?, depth: Int) {
                    var item = first
                    while (item != null && entries.size < MAX_OUTLINE_ENTRIES) {
                        val current = item
                        val page = runCatching { current.findDestinationPage(doc) }.getOrNull()
                        val index = page?.let { doc.pages.indexOf(it) } ?: -1
                        if (index >= 0) entries.add(OutlineEntry(current.title.orEmpty().trim(), index, depth))
                        if (depth < MAX_OUTLINE_DEPTH) visit(current.firstChild, depth + 1)
                        item = current.nextSibling
                    }
                }
                visit(doc.documentCatalog.documentOutline?.firstChild, 0)
                entries
            }
        }

    suspend fun close() = withContext(Dispatchers.IO) {
        mutex.withLock { closeInternal() }
    }

    private fun load(id: String, open: () -> InputStream): PDDocument {
        document?.takeIf { documentId == id }?.let { return it }
        closeInternal()
        PdfBoxInitializer.ensureInitialized(context)
        val memory = MemoryUsageSetting.setupMixed(MAX_MAIN_MEMORY_BYTES).setTempDir(context.cacheDir)
        val loaded = open().use { PDDocument.load(it, memory) }
        document = loaded
        documentId = id
        return loaded
    }

    private fun wordsOf(doc: PDDocument, pageIndex: Int): List<PdfWord> {
        if (pageIndex !in 0 until doc.numberOfPages) return emptyList()
        return wordsByPage.getOrPut(pageIndex) {
            val collector = WordCollector()
            collector.startPage = pageIndex + 1
            collector.endPage = pageIndex + 1
            collector.writeText(doc, StringWriter())
            collector.words
        }
    }

    private fun closeInternal() {
        runCatching { document?.close() }
        document = null
        documentId = null
        wordsByPage.clear()
    }

    /** Collects word rectangles in display coordinates (top-left origin, page rotation applied). */
    private class WordCollector : PDFTextStripper() {
        val words = ArrayList<PdfWord>()
        private var line = 0

        init {
            sortByPosition = true
        }

        override fun writeString(text: String, textPositions: List<TextPosition>) {
            val current = StringBuilder()
            var left = Float.MAX_VALUE
            var top = Float.MAX_VALUE
            var right = -Float.MAX_VALUE
            var bottom = -Float.MAX_VALUE
            fun flush() {
                if (current.isNotEmpty()) words.add(PdfWord(current.toString(), PdfRect(left, top, right, bottom), line))
                current.setLength(0)
                left = Float.MAX_VALUE
                top = Float.MAX_VALUE
                right = -Float.MAX_VALUE
                bottom = -Float.MAX_VALUE
            }
            for (position in textPositions) {
                val glyph = position.unicode ?: continue
                if (glyph.isBlank()) {
                    flush()
                    continue
                }
                current.append(glyph)
                // heightDir is roughly the cap height; extend it to cover ascenders and descenders.
                val height = max(position.heightDir, position.fontSizeInPt * 0.5f)
                left = min(left, position.x)
                right = max(right, position.x + position.width)
                top = min(top, position.y - height * 1.25f)
                bottom = max(bottom, position.y + height * 0.35f)
            }
            flush()
        }

        override fun writeLineSeparator() {
            line++
        }

        override fun writeParagraphSeparator() {
            line++
        }
    }

    private companion object {
        const val MAX_HITS = 500
        const val MAX_OUTLINE_ENTRIES = 2_000
        const val MAX_OUTLINE_DEPTH = 6
        const val MAX_MAIN_MEMORY_BYTES = 48L * 1024L * 1024L
    }
}
