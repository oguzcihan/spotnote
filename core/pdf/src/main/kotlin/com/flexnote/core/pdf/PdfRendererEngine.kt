package com.flexnote.core.pdf

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.LruCache
import com.flexnote.core.domain.model.PdfPageMetrics
import com.flexnote.core.domain.model.PdfRect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.Closeable
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Thread-safe wrapper around Android's framework [PdfRenderer].
 *
 * Enforces strictly one open [PdfRenderer.Page] at a time via a coroutine [Mutex],
 * caches rendered page bitmaps in a memory-bounded [LruCache], responds to OS memory trim
 * callbacks, and clamps oversized bitmaps to avoid `OutOfMemoryError` on architectural/high-res PDFs.
 */
class PdfRendererEngine(
    private val cacheSizeBytes: Int = defaultCacheSizeBytes(),
) : Closeable {

    private val mutex = Mutex()
    private var fileDescriptor: ParcelFileDescriptor? = null
    private var renderer: PdfRenderer? = null
    private var activeDocumentId: String? = null
    private val pageMetricsCache = HashMap<Int, PdfPageMetrics>()

    private val bitmapCache = object : LruCache<String, Bitmap>(max(4 * 1024 * 1024, cacheSizeBytes)) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    var pageCount: Int = 0
        private set

    suspend fun open(documentId: String, pfd: ParcelFileDescriptor): Int = withContext(Dispatchers.IO) {
        mutex.withLock {
            // Validate the new file first: a corrupt PDF must not close the document being read.
            val newRenderer = try {
                PdfRenderer(pfd)
            } catch (e: Exception) {
                runCatching { pfd.close() }
                throw e
            }
            closeInternal()
            fileDescriptor = pfd
            renderer = newRenderer
            activeDocumentId = documentId
            pageCount = newRenderer.pageCount
            pageCount
        }
    }

    suspend fun getPageMetrics(documentId: String, pageIndex: Int): PdfPageMetrics = withContext(Dispatchers.IO) {
        mutex.withLock {
            val pdf = requireRenderer(documentId)
            pageMetricsCache[pageIndex]?.let { return@withLock it }
            require(pageIndex in 0 until pdf.pageCount) { "pageIndex $pageIndex out of bounds (${pdf.pageCount})" }
            pdf.openPage(pageIndex).use { page ->
                val metrics = PdfPageMetrics(
                    pageIndex = pageIndex,
                    widthPt = page.width.toFloat(),
                    heightPt = page.height.toFloat(),
                    rotationDeg = 0,
                )
                pageMetricsCache[pageIndex] = metrics
                metrics
            }
        }
    }

    /**
     * Renders a full page at the requested pixel width (clamped to [MAX_BITMAP_DIM_PX]).
     */
    suspend fun renderPage(documentId: String, pageIndex: Int, targetWidthPx: Int): Bitmap = withContext(Dispatchers.IO) {
        val clampedWidth = targetWidthPx.coerceIn(MIN_BITMAP_DIM_PX, MAX_BITMAP_DIM_PX)
        val cacheKey = "$documentId:$pageIndex:$clampedWidth"
        bitmapCache.get(cacheKey)?.takeIf { !it.isRecycled }?.let { return@withContext it }

        mutex.withLock {
            bitmapCache.get(cacheKey)?.takeIf { !it.isRecycled }?.let { return@withLock it }
            val pdf = requireRenderer(documentId)
            pdf.openPage(pageIndex).use { page ->
                val aspect = page.height.toFloat() / max(1, page.width).toFloat()
                val rawHeight = (clampedWidth * aspect).roundToInt()
                val finalWidth: Int
                val finalHeight: Int
                if (rawHeight > MAX_BITMAP_DIM_PX) {
                    val scale = MAX_BITMAP_DIM_PX.toFloat() / rawHeight
                    finalWidth = max(1, (clampedWidth * scale).roundToInt())
                    finalHeight = MAX_BITMAP_DIM_PX
                } else {
                    finalWidth = clampedWidth
                    finalHeight = max(1, rawHeight)
                }

                val bitmap = Bitmap.createBitmap(finalWidth, finalHeight, Bitmap.Config.ARGB_8888)
                Canvas(bitmap).drawColor(Color.WHITE)
                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                pageMetricsCache.putIfAbsent(
                    pageIndex,
                    PdfPageMetrics(pageIndex, page.width.toFloat(), page.height.toFloat(), 0),
                )
                bitmapCache.put(cacheKey, bitmap)
                bitmap
            }
        }
    }

    /**
     * Renders a crisp high-DPI crop of [regionPt] (in canonical 72-DPI PDF points).
     * Used for excerpt thumbnail snapshots and high-zoom tile patches.
     * [drawAnnotations] paints on top with a canvas already transformed to page points.
     */
    suspend fun renderRegionBitmap(
        documentId: String,
        pageIndex: Int,
        regionPt: PdfRect,
        scaleFactor: Float = 2.0f,
        maxDimensionPx: Int = MAX_REGION_DIM_PX,
        drawAnnotations: ((Canvas) -> Unit)? = null,
    ): Bitmap = withContext(Dispatchers.IO) {
        mutex.withLock {
            val pdf = requireRenderer(documentId)
            pdf.openPage(pageIndex).use { page ->
                val clamped = regionPt.clampToPage(page.width.toFloat(), page.height.toFloat())
                val rawW = max(16f, clamped.widthPt * scaleFactor)
                val rawH = max(16f, clamped.heightPt * scaleFactor)
                val downscale = min(1f, maxDimensionPx.toFloat() / max(rawW, rawH))
                val effectiveScale = scaleFactor * downscale
                val bmpW = max(1, ceil(clamped.widthPt * effectiveScale).toInt())
                val bmpH = max(1, ceil(clamped.heightPt * effectiveScale).toInt())

                val bitmap = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
                Canvas(bitmap).drawColor(Color.WHITE)
                val transform = Matrix().apply {
                    setTranslate(-clamped.leftPt, -clamped.topPt)
                    postScale(effectiveScale, effectiveScale)
                }
                page.render(
                    bitmap,
                    Rect(0, 0, bmpW, bmpH),
                    transform,
                    PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY,
                )
                drawAnnotations?.invoke(Canvas(bitmap).apply { concat(transform) })
                bitmap
            }
        }
    }

    /** Evicts cached bitmaps under memory pressure (wired from `ComponentCallbacks2.onTrimMemory`). */
    fun trimMemory(aggressive: Boolean) {
        if (aggressive) {
            bitmapCache.evictAll()
        } else {
            bitmapCache.trimToSize(bitmapCache.maxSize() / 2)
        }
    }

    override fun close() {
        closeInternal()
    }

    /** Late requests from a page of the previously open document must never hit the new one. */
    private fun requireRenderer(documentId: String): PdfRenderer {
        check(activeDocumentId == documentId) { "Document $documentId is not open" }
        return requireNotNull(renderer)
    }

    private fun closeInternal() {
        runCatching { renderer?.close() }
        runCatching { fileDescriptor?.close() }
        renderer = null
        fileDescriptor = null
        activeDocumentId = null
        pageCount = 0
        pageMetricsCache.clear()
        bitmapCache.evictAll()
    }

    companion object {
        const val MAX_BITMAP_DIM_PX = 2400
        const val MIN_BITMAP_DIM_PX = 160
        const val MAX_REGION_DIM_PX = 1600

        private fun defaultCacheSizeBytes(): Int {
            val maxMem = Runtime.getRuntime().maxMemory().coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            return (maxMem / 4).coerceIn(8 * 1024 * 1024, 192 * 1024 * 1024)
        }
    }
}
