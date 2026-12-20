package com.flexnote.ui.reader

import android.graphics.Bitmap
import android.graphics.RectF
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateMapOf
import com.flexnote.core.domain.layout.SpreadLayout
import com.flexnote.core.domain.layout.SpreadPolicy
import com.flexnote.core.domain.model.PageLayout
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.material3.TextButton
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.foundation.pager.PagerSnapDistance
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.doOnLayout
import com.flexnote.core.domain.geometry.PageViewportTransform
import com.flexnote.core.domain.input.PointerPacket
import com.flexnote.core.domain.input.FountainPenSettings
import com.flexnote.core.domain.input.PenCaptureSettings
import com.flexnote.core.domain.input.PremiumPenSettings
import com.flexnote.core.domain.input.StylusTelemetrySnapshot
import com.flexnote.core.domain.model.PageTone
import com.flexnote.core.domain.model.PdfRect
import com.flexnote.core.domain.model.ScrollAxis
import com.flexnote.core.domain.model.ViewSettings
import com.flexnote.core.domain.model.StrokeStyle
import com.flexnote.ui.state.DocumentPaneState
import com.flexnote.ui.state.DocumentSession
import com.flexnote.ui.state.PageFocusRequest
import com.flexnote.ui.sticky.StickyPageCallbacks
import com.flexnote.ui.sticky.StickyPageModel
import com.flexnote.ui.sticky.StickyPageOverlay
import kotlinx.coroutines.delay
import kotlin.math.abs

/** Toolbar settings a page needs. A data class, so unrelated state changes skip recomposition. */
data class PagerTools(
    val strokeStyle: StrokeStyle,
    val premiumPen: PremiumPenSettings,
    val fountainPen: FountainPenSettings,
    val penCapture: PenCaptureSettings = PenCaptureSettings(),
    val eraserRadiusPt: Float,
    val isPartialEraser: Boolean,
    val showHoverPreview: Boolean,
    val scribbleToErase: Boolean,
    val view: ViewSettings = ViewSettings(),
    /** The resolved app theme, which AUTO page colour follows. */
    val systemDark: Boolean = false,
) {
    val tone: PageTone get() = PageTone(view.pageTint, systemDark)
}

/** Pen and workspace events that do not belong to a single document. */
class PagerCallbacks(
    val currentStrokeStyle: () -> StrokeStyle,
    val onExcerptCaptured: (pageIndex: Int, rectPt: PdfRect) -> Unit,
    val onStylusPacket: (PointerPacket) -> Unit,
    val onTelemetry: (StylusTelemetrySnapshot) -> Unit,
    /** The page indicator was tapped: ask for a page number to go to. */
    val onOpenPageSearch: () -> Unit = {},
)

/**
 * Single-page horizontal snapping PDF pager (Flexcil-style ergonomics: no accidental wide
 * double-page spreads in landscape or Split-View).
 *
 * Shows the document of one [session]; [callbacks] reach the workspace around it.
 * [isPagingLocked] is set while the pen writes in either pane, so a resting hand turns no pages.
 * [isBehindNote] is set while a sticky note is open: one finger then neither turns nor moves a page.
 * [preloadedPages] live on each side of the current page. Each one costs a screen-sized ink layer.
 * [selectionActions] is shown next to the current text or lasso selection.
 */
@Composable
fun SinglePagePdfPager(
    pane: DocumentPaneState,
    session: DocumentSession,
    tools: PagerTools,
    callbacks: PagerCallbacks,
    isPagingLocked: Boolean,
    modifier: Modifier = Modifier,
    isBehindNote: Boolean = false,
    preloadedPages: Int = 1,
    /** Only the full-width MAIN pane may show two pages at once (never in split view). */
    allowSpread: Boolean = false,
    /** Sticky notes of the document; null in a pane that does not show them. */
    stickies: StickyPageModel? = null,
    stickyCallbacks: StickyPageCallbacks? = null,
    selectionActions: @Composable BoxScope.(anchorPx: RectF) -> Unit,
) {
    val document = pane.document
    if (document == null || document.pageCount <= 0) {
        Box(modifier.background(MaterialTheme.colorScheme.background), contentAlignment = Alignment.Center) {
            if (document != null) Text("This document has no pages", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }
    BoxWithConstraints(modifier) {
        val layout = SpreadPolicy.effectiveLayout(
            requested = tools.view.pageLayout,
            isMainPane = allowSpread,
            splitViewEnabled = false, // the caller folds split view into allowSpread
            paneWidthDp = maxWidth.value,
            paneHeightDp = maxHeight.value,
        )
        val spread = if (layout == PageLayout.SPREAD) SpreadLayout(document.pageCount, tools.view.coverAlone) else null
        // Pager position, page views and bitmaps all belong to one document and one layout.
        key(document.documentId, spread != null, tools.view.coverAlone) {
            DocumentPager(
                document.documentId, document.pageCount, spread, pane, session, tools, callbacks,
                isPagingLocked, isBehindNote, preloadedPages, Modifier.fillMaxSize(), constraints.maxWidth, stickies, stickyCallbacks, selectionActions,
            )
        }
    }
}

@Composable
private fun DocumentPager(
    documentId: String,
    pageCount: Int,
    spread: SpreadLayout?,
    pane: DocumentPaneState,
    session: DocumentSession,
    tools: PagerTools,
    callbacks: PagerCallbacks,
    isPagingLocked: Boolean,
    isBehindNote: Boolean,
    preloadedPages: Int,
    modifier: Modifier,
    /** The pane width known from constraints, so pages render at once instead of after the first layout. */
    initialWidthPx: Int,
    stickies: StickyPageModel?,
    stickyCallbacks: StickyPageCallbacks?,
    selectionActions: @Composable BoxScope.(anchorPx: RectF) -> Unit,
) {
    // Pager items are pages, or spreads in spread mode (then the session's page is the spread's left page).
    fun itemOfPage(page: Int) = spread?.spreadOfPage(page) ?: page
    fun pagesOfItem(item: Int): List<Int> = spread?.pagesOfSpread(item) ?: listOf(item)
    val pagerState = rememberPagerState(
        initialPage = itemOfPage(pane.currentPageIndex.coerceIn(0, pageCount - 1)),
        pageCount = { spread?.spreadCount ?: pageCount },
    )
    val visiblePages = pagesOfItem(pagerState.currentPage)
    val isPagerSettled = remember(pagerState) { { !pagerState.isScrollInProgress } }
    // Zoom is per page view; the pager may only swipe while none of the visible pages is zoomed.
    val zoomedPages = remember { mutableStateMapOf<Int, Boolean>() }
    var selectionAnchor by remember { mutableStateOf<RectF?>(null) }
    var readerWidthPx by remember { mutableIntStateOf(initialWidthPx) }
    var tapeAnswer by remember { mutableStateOf<TapeAnswerRequest?>(null) }

    // Strict single-page horizontal snapping.
    val flingBehavior = PagerDefaults.flingBehavior(
        state = pagerState,
        pagerSnapDistance = PagerSnapDistance.atMost(1),
    )

    LaunchedEffect(pagerState.currentPage) {
        zoomedPages.keys.toList().filter { it !in visiblePages }.forEach { zoomedPages.remove(it) }
        session.onPageChanged(SpreadPolicy.representativePage(visiblePages))
    }

    LaunchedEffect(pane.pageFocusRequest?.requestId) {
        val request = pane.pageFocusRequest ?: return@LaunchedEffect
        val target = itemOfPage(request.pageIndex.coerceIn(0, pageCount - 1))
        if (pagerState.currentPage != target) {
            if (abs(pagerState.currentPage - target) <= 2) {
                pagerState.animateScrollToPage(target)
            } else {
                pagerState.scrollToPage(target)
            }
        }
        // Requests with a region are consumed by their page after the highlight pulse.
        if (request.rectPt == null) session.clearPageFocusRequest(request.requestId)
    }

    Box(
        modifier
            .background(MaterialTheme.colorScheme.secondaryContainer)
    ) {
        val userScrollEnabled = !isPagingLocked && !isBehindNote && !pane.isCurrentPageZoomed
        val pageContent: @Composable (Int) -> Unit = { pageIndex ->
            if (spread == null) {
                DocumentPage(
                    documentId = documentId,
                    pageIndex = pageIndex,
                    isCurrentPage = pagerState.currentPage == pageIndex,
                    readerWidthPx = readerWidthPx,
                    pane = pane,
                    session = session,
                    tools = tools,
                    callbacks = callbacks,
                    isBehindNote = isBehindNote,
                    stickies = stickies,
                    stickyCallbacks = stickyCallbacks,
                    isPagerSettled = isPagerSettled,
                    onSelectionAnchorChanged = { selectionAnchor = it },
                    onTapeAnswer = { tapeAnswer = it },
                    onZoomChanged = { session.setCurrentPageZoomed(it) },
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                // One item = a Row of two independent page views; a lone page (cover, last odd page) is centred.
                val pages = spread.pagesOfSpread(pageIndex)
                val isCurrentSpread = pagerState.currentPage == pageIndex
                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.Center) {
                    for (page in pages) {
                        key(page) {
                            DisposableEffect(page) { onDispose { zoomedPages.remove(page) } }
                            DocumentPage(
                                documentId = documentId,
                                pageIndex = page,
                                isCurrentPage = isCurrentSpread,
                                readerWidthPx = readerWidthPx / 2,
                                pane = pane,
                                session = session,
                                tools = tools,
                                callbacks = callbacks,
                                isBehindNote = isBehindNote,
                                stickies = stickies,
                                stickyCallbacks = stickyCallbacks,
                                isPagerSettled = isPagerSettled,
                                onSelectionAnchorChanged = { selectionAnchor = it },
                                onTapeAnswer = { tapeAnswer = it },
                                onZoomChanged = { zoomed ->
                                    if (zoomed) zoomedPages[page] = true else zoomedPages.remove(page)
                                    session.setCurrentPageZoomed(zoomedPages.values.any { it })
                                },
                                // A fraction is taken of the space the page before it left over, so a pair shares by weight.
                                modifier = Modifier.fillMaxHeight()
                                    .then(if (pages.size > 1) Modifier.weight(1f) else Modifier.fillMaxWidth(0.5f)),
                            )
                        }
                    }
                }
            }
        }
        // One page per snap either way; true continuous scrolling is deferred (D008).
        if (tools.view.scrollAxis == ScrollAxis.VERTICAL) {
            VerticalPager(
                state = pagerState,
                flingBehavior = flingBehavior,
                userScrollEnabled = userScrollEnabled,
                beyondViewportPageCount = if (spread != null) 0 else preloadedPages,
                key = { it },
                modifier = Modifier.fillMaxSize(),
            ) { pageIndex -> pageContent(pageIndex) }
        } else {
            HorizontalPager(
                state = pagerState,
                flingBehavior = flingBehavior,
                userScrollEnabled = userScrollEnabled,
                beyondViewportPageCount = if (spread != null) 0 else preloadedPages,
                key = { it },
                modifier = Modifier.fillMaxSize(),
            ) { pageIndex -> pageContent(pageIndex) }
        }

        tapeAnswer?.let { request ->
            TapeAnswerPopup(
                request = request,
                onReveal = {
                    session.toggleTape(request.tapeId)
                    tapeAnswer = null
                },
                onDismiss = { tapeAnswer = null },
            )
        }
        LaunchedEffect(pagerState.currentPage) { tapeAnswer = null }

        val hasSelection = pane.textSelection?.pageIndex in visiblePages ||
            pane.lassoSelection?.pageIndex in visiblePages
        val anchor = selectionAnchor
        if (hasSelection && anchor != null && !pagerState.isScrollInProgress) selectionActions(anchor)

        // The pill fades out 1.5 s after the last page change and returns on the next one.
        var isPillVisible by remember { mutableStateOf(true) }
        LaunchedEffect(pagerState.currentPage) {
            isPillVisible = true
            delay(1_500)
            isPillVisible = false
        }
        val pillAlpha by animateFloatAsState(if (isPillVisible) 1f else 0f, label = "pageIndicatorAlpha")
        Surface(
            color = Color(0xCC0F172A),
            shape = RoundedCornerShape(16.dp),
            // As in Flexcil, tapping the page number asks for the page to go to.
            onClick = callbacks.onOpenPageSearch,
            enabled = isPillVisible,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(14.dp)
                .graphicsLayer { alpha = pillAlpha }
                .semantics { contentDescription = "Go to page" },
        ) {
            Text(
                text = SpreadPolicy.badgeText(visiblePages, pageCount),
                color = Color.White,
                fontSize = 12.sp,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
            )
        }
    }
}

@Composable
private fun DocumentPage(
    documentId: String,
    pageIndex: Int,
    isCurrentPage: Boolean,
    readerWidthPx: Int,
    pane: DocumentPaneState,
    session: DocumentSession,
    tools: PagerTools,
    callbacks: PagerCallbacks,
    isBehindNote: Boolean,
    stickies: StickyPageModel?,
    stickyCallbacks: StickyPageCallbacks?,
    isPagerSettled: () -> Boolean,
    onSelectionAnchorChanged: (RectF?) -> Unit,
    onTapeAnswer: (TapeAnswerRequest?) -> Unit,
    onZoomChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val metrics = pane.pageMetricsMap[pageIndex]
    var bitmap by remember { mutableStateOf<Bitmap?>(null) }
    var detailRequest by remember { mutableStateOf<DetailTileRequest?>(null) }
    var detailTile by remember { mutableStateOf<Pair<Bitmap, PdfRect>?>(null) }
    var highlightRect by remember { mutableStateOf<PdfRect?>(null) }
    var highlightAlpha by remember { mutableFloatStateOf(0f) }
    var pendingFocus by remember { mutableStateOf<PageFocusRequest?>(null) }

    // Coarse width steps avoid re-rendering on every frame of a split divider drag.
    val renderWidthPx = (readerWidthPx + RENDER_WIDTH_STEP_PX - 1) / RENDER_WIDTH_STEP_PX * RENDER_WIDTH_STEP_PX
    LaunchedEffect(renderWidthPx) {
        if (renderWidthPx > 0) session.loadPageBitmap(documentId, pageIndex, renderWidthPx)?.let { bitmap = it }
    }
    LaunchedEffect(detailRequest) {
        val request = detailRequest
        detailTile = if (request == null) {
            null
        } else {
            session.loadDetailTile(documentId, pageIndex, request.rectPt, request.scalePxPerPt)
                ?.let { it to request.rectPt } ?: detailTile
        }
    }

    // Pulse the target region when jumping from a Study Notebook backlink.
    val focusRequest = pane.pageFocusRequest?.takeIf { it.pageIndex == pageIndex && it.rectPt != null }
    LaunchedEffect(focusRequest?.requestId) {
        val request = focusRequest ?: return@LaunchedEffect
        pendingFocus = request
        highlightRect = request.rectPt
        val steps = 20
        for (s in 0..steps) {
            val t = s.toFloat() / steps
            highlightAlpha = if (t < 0.25f) t / 0.25f else (1f - (t - 0.25f) / 0.75f)
            delay(80L)
        }
        highlightRect = null
        session.clearPageFocusRequest(request.requestId)
    }

    // Drawing before the page size is known would store ink at wrong coordinates.
    if (metrics == null) return

    val revealedTapes = remember(pane.revealedTapeIds) { pane.revealedTapeIds.toSet() }
    val isPageCurrent by rememberUpdatedState(isCurrentPage)
    val zoomCallback by rememberUpdatedState(onZoomChanged)
    val viewport = remember { mutableStateOf<PageViewportTransform?>(null) }
    Box(modifier) {
        IsolatedTouchView(
            factory = { ctx ->
                PdfInkPageView(ctx).apply {
                    strokeStyleProvider = callbacks.currentStrokeStyle
                    onStrokesEdited = { removed, added -> session.onStrokesEdited(pageIndex, removed, added) }
                    onTextBoxMoved = session::onTextBoxMoved
                    onTextBoxTapped = { existing, at -> session.onTextBoxTapped(pageIndex, existing, at) }
                    textSelectionProvider = { start, end -> session.resolveTextSelection(pageIndex, start, end) }
                    onTextSelected = { session.onTextSelected(pageIndex, it) }
                    onLassoSelected = { session.onLassoSelected(pageIndex, it) }
                    this.onSelectionAnchorChanged = onSelectionAnchorChanged
                    onExcerptCaptured = callbacks.onExcerptCaptured
                    onUndoRequested = session::undo
                    onRedoRequested = session::redo
                    onStylusEngagementChanged = session::setStylusEngaged
                    onStylusPacketObserved = callbacks.onStylusPacket
                    onTelemetryUpdated = callbacks.onTelemetry
                    onDetailRequested = { detailRequest = it }
                    onTapeToggled = session::toggleTape
                    coveredTextProvider = { rect -> session.coveredText(pageIndex, rect) }
                    onTapeAnswerRequested = { onTapeAnswer(it) }
                    onViewportChanged = { viewport.value = it }
                    onZoomStateChanged = { if (isPageCurrent) zoomCallback(it.isZoomed) }
                }
            },
            update = { view ->
                view.bindPage(documentId, pageIndex, metrics.widthPt, metrics.heightPt)
                view.setPageBitmap(bitmap, metrics.widthPt, metrics.heightPt)
                view.setDetailTile(detailTile?.first, detailTile?.second)
                view.setTone(tools.tone)
                view.setBehindNote(isBehindNote)
                view.setViewBehaviour(tools.view.pressureWidth, tools.view.holdToSnap, tools.view.tapeAnswerPopup)
                view.setStrokeStyle(tools.strokeStyle)
                view.setPremiumPenSettings(tools.premiumPen)
                view.setFountainPenSettings(tools.fountainPen)
                view.setPenCapture(tools.penCapture)
                view.setHoverPreviewEnabled(tools.showHoverPreview)
                view.setScribbleToEraseEnabled(tools.scribbleToErase)
                view.setEraserOptions(tools.eraserRadiusPt, tools.isPartialEraser)
                view.setDryStrokes(pane.pageStrokesMap[pageIndex] ?: emptyList())
                view.setTextBoxes(pane.pageTextBoxesMap[pageIndex] ?: emptyList())
                view.setSelections(
                    textRects = pane.textSelection?.takeIf { it.pageIndex == pageIndex }?.selection?.lineRects.orEmpty(),
                    strokeIds = pane.lassoSelection?.takeIf { it.pageIndex == pageIndex }?.strokeIds.orEmpty(),
                )
                val search = pane.search
                view.setSearchHighlights(
                    all = search?.hits.orEmpty().filter { it.pageIndex == pageIndex }.flatMap { it.lineRects },
                    active = search?.activeHit?.takeIf { it.pageIndex == pageIndex }?.lineRects.orEmpty(),
                )
                view.setRevealedTapes(revealedTapes)
                view.setBacklinkHighlight(highlightRect, highlightAlpha)
                if (!isCurrentPage) view.resetZoom()
                pendingFocus?.takeIf { it.zoomToRect }?.rectPt?.let { rect ->
                    view.doOnLayout { view.focusOnRect(rect) }
                    pendingFocus = null
                }
                if (pendingFocus?.zoomToRect == false) pendingFocus = null
            },
            modifier = Modifier.fillMaxSize(),
        )
        if (stickies != null && stickyCallbacks != null) {
            StickyPageOverlay(
                pageIndex = pageIndex,
                transform = { viewport.value },
                isSettled = isPagerSettled,
                model = stickies,
                callbacks = stickyCallbacks,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

private const val RENDER_WIDTH_STEP_PX = 400

/** Small card above a tape that shows what it covers; the answer stays one tap from being revealed. */
@Composable
private fun BoxScope.TapeAnswerPopup(request: TapeAnswerRequest, onReveal: () -> Unit, onDismiss: () -> Unit) {
    val density = LocalDensity.current
    val gapPx = with(density) { 56.dp.roundToPx() }
    val marginPx = with(density) { 8.dp.roundToPx() }
    LaunchedEffect(request) {
        delay(TAPE_ANSWER_TIMEOUT_MS)
        onDismiss()
    }
    Surface(
        color = MaterialTheme.colorScheme.inverseSurface,
        contentColor = MaterialTheme.colorScheme.inverseOnSurface,
        shape = RoundedCornerShape(12.dp),
        shadowElevation = 6.dp,
        modifier = Modifier
            .align(Alignment.TopStart)
            .offset {
                IntOffset(
                    request.anchorPx.left.toInt().coerceAtLeast(marginPx),
                    (request.anchorPx.top.toInt() - gapPx).coerceAtLeast(marginPx),
                )
            }
            .semantics { contentDescription = "Tape answer" },
    ) {
        Row(Modifier.padding(start = 14.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "Answer: ${request.answer}",
                maxLines = 2,
                fontSize = 14.sp,
                modifier = Modifier.padding(vertical = 8.dp).widthIn(max = 280.dp),
            )
            TextButton(onClick = onReveal) { Text("Reveal") }
        }
    }
}

private const val TAPE_ANSWER_TIMEOUT_MS = 6_000L
