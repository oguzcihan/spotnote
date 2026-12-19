package com.flexnote.ui.reader

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerSnapDistance
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.flexnote.core.domain.input.PointerPacket
import com.flexnote.core.domain.input.StylusTelemetrySnapshot
import com.flexnote.core.domain.model.DrawingTool
import com.flexnote.core.domain.model.PdfPageMetrics
import com.flexnote.core.domain.model.PdfRect
import com.flexnote.core.domain.model.StrokeStyle
import com.flexnote.core.domain.model.VectorStrokeRecord
import com.flexnote.ui.state.BacklinkFocusRequest
import kotlinx.coroutines.delay

/**
 * Single-page horizontal snapping PDF pager (Flexcil-style ergonomics: no accidental wide
 * double-page spreads in landscape or Split-View).
 */
@Composable
fun SinglePagePdfPager(
    documentId: String,
    pageCount: Int,
    currentPageIndex: Int,
    activeStrokeStyle: StrokeStyle,
    pageStrokesMap: Map<Int, List<VectorStrokeRecord>>,
    isStylusEngaged: Boolean,
    isCurrentPageZoomed: Boolean,
    backlinkFocusRequest: BacklinkFocusRequest?,
    loadPageBitmap: suspend (pageIndex: Int, targetWidthPx: Int) -> Bitmap?,
    getPageMetrics: (pageIndex: Int) -> PdfPageMetrics,
    onPageChanged: (Int) -> Unit,
    onStrokeCommitted: (VectorStrokeRecord) -> Unit,
    onStrokesErased: (pageIndex: Int, List<VectorStrokeRecord>) -> Unit,
    onExcerptCaptured: (pageIndex: Int, PdfRect) -> Unit,
    onUndoRequested: () -> Unit,
    onRedoRequested: () -> Unit,
    onStylusEngagementChanged: (Boolean) -> Unit,
    onCurrentPageZoomChanged: (Boolean) -> Unit,
    onStylusPacketObserved: (PointerPacket) -> Unit,
    onTelemetryUpdated: (StylusTelemetrySnapshot) -> Unit,
    onBacklinkFocusConsumed: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (pageCount <= 0) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(Color(0xFFEEF1F5)),
            contentAlignment = Alignment.Center,
        ) {
            Text("No PDF loaded", color = Color(0xFF475569))
        }
        return
    }

    val safeInitial = currentPageIndex.coerceIn(0, pageCount - 1)
    val pagerState = rememberPagerState(initialPage = safeInitial, pageCount = { pageCount })

    // Strict single-page horizontal snapping.
    val flingBehavior = PagerDefaults.flingBehavior(
        state = pagerState,
        pagerSnapDistance = PagerSnapDistance.atMost(1),
    )

    LaunchedEffect(pagerState.currentPage) {
        onPageChanged(pagerState.currentPage)
    }

    LaunchedEffect(backlinkFocusRequest?.requestId) {
        val req = backlinkFocusRequest ?: return@LaunchedEffect
        val target = req.pageIndex.coerceIn(0, pageCount - 1)
        if (pagerState.currentPage != target) {
            pagerState.animateScrollToPage(target)
        }
    }

    val allowFingerPageSwipe = !isStylusEngaged &&
        activeStrokeStyle.tool != DrawingTool.EXCERPT_SELECT &&
        !isCurrentPageZoomed

    Box(modifier = modifier.background(Color(0xFFE2E8F0))) {
        HorizontalPager(
            state = pagerState,
            flingBehavior = flingBehavior,
            userScrollEnabled = allowFingerPageSwipe,
            beyondViewportPageCount = 1,
            modifier = Modifier.fillMaxSize(),
        ) { pageIndex ->
            val metrics = getPageMetrics(pageIndex)
            val strokes = pageStrokesMap[pageIndex].orEmpty()
            var bitmap by remember(documentId, pageIndex) { mutableStateOf<Bitmap?>(null) }
            var highlightRect by remember(documentId, pageIndex) { mutableStateOf<PdfRect?>(null) }
            var highlightAlpha by remember(documentId, pageIndex) { mutableFloatStateOf(0f) }

            LaunchedEffect(documentId, pageIndex) {
                bitmap = loadPageBitmap(pageIndex, 1600)
            }

            // Animate a 1.6s pulse highlight when jumping from a Study Notebook backlink.
            val activeReqForPage = backlinkFocusRequest?.takeIf { it.pageIndex == pageIndex }
            var pendingFocusToApply by remember(documentId, pageIndex) { mutableStateOf<BacklinkFocusRequest?>(null) }
            LaunchedEffect(activeReqForPage?.requestId) {
                val req = activeReqForPage ?: return@LaunchedEffect
                pendingFocusToApply = req
                highlightRect = req.rectPt
                val steps = 20
                for (s in 0..steps) {
                    val t = s.toFloat() / steps
                    highlightAlpha = if (t < 0.25f) t / 0.25f else (1f - (t - 0.25f) / 0.75f)
                    delay(80L)
                }
                highlightAlpha = 0f
                highlightRect = null
                onBacklinkFocusConsumed(req.requestId)
            }

            AndroidView(
                factory = { ctx ->
                    PdfInkPageView(ctx).apply {
                        bindPage(documentId, pageIndex, metrics.widthPt, metrics.heightPt)
                        this.onStrokeCommitted = onStrokeCommitted
                        this.onStrokesErased = onStrokesErased
                        this.onExcerptCaptured = onExcerptCaptured
                        this.onUndoRequested = onUndoRequested
                        this.onRedoRequested = onRedoRequested
                        this.onStylusEngagementChanged = onStylusEngagementChanged
                        this.onStylusPacketObserved = onStylusPacketObserved
                        this.onTelemetryUpdated = onTelemetryUpdated
                        this.onZoomStateChanged = { transform ->
                            if (pageIndex == pagerState.currentPage) {
                                onCurrentPageZoomChanged(transform.isZoomed)
                            }
                        }
                    }
                },
                update = { pageView ->
                    pageView.bindPage(documentId, pageIndex, metrics.widthPt, metrics.heightPt)
                    pageView.setPageBitmap(bitmap, metrics.widthPt, metrics.heightPt)
                    pageView.setStrokeStyle(activeStrokeStyle)
                    pageView.setDryStrokes(strokes)
                    pageView.setBacklinkHighlight(highlightRect, highlightAlpha)
                    val focusReq = pendingFocusToApply
                    if (focusReq != null) {
                        pageView.focusOnRect(focusReq.rectPt, targetZoom = 1.85f)
                        pendingFocusToApply = null
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
        }

        // Subtle floating page counter badge in the bottom-left corner.
        Surface(
            color = Color(0xCC0F172A),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(14.dp),
        ) {
            Text(
                text = "Page ${pagerState.currentPage + 1} / $pageCount" + if (isCurrentPageZoomed) "  •  Zoomed" else "",
                color = Color.White,
                fontSize = 12.sp,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
            )
        }
    }
}
