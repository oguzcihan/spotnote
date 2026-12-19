package com.flexnote.ui.reader

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.RectF
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.widget.FrameLayout
import androidx.ink.authoring.InProgressStrokeId
import androidx.ink.authoring.InProgressStrokesFinishedListener
import androidx.ink.authoring.InProgressStrokesView
import androidx.ink.strokes.Stroke
import androidx.input.motionprediction.MotionEventPredictor
import com.flexnote.core.domain.geometry.PageViewportTransform
import com.flexnote.core.domain.geometry.StrokeSpatialHitTester
import com.flexnote.core.domain.input.DisambiguationDecision
import com.flexnote.core.domain.input.MultiFingerTapAction
import com.flexnote.core.domain.input.MultiFingerTapDetector
import com.flexnote.core.domain.input.PointerAction
import com.flexnote.core.domain.input.PointerPacket
import com.flexnote.core.domain.input.StylusDisambiguator
import com.flexnote.core.domain.input.StylusTelemetrySnapshot
import com.flexnote.core.domain.input.ToolKind
import com.flexnote.core.domain.model.DrawingTool
import com.flexnote.core.domain.model.PdfPoint
import com.flexnote.core.domain.model.PdfRect
import com.flexnote.core.domain.model.StrokeStyle
import com.flexnote.core.domain.model.VectorStrokeRecord
import com.flexnote.ui.ink.InkStrokeMapper
import java.util.UUID
import kotlin.math.abs

/**
 * Custom 120Hz tablet PDF + Ink surface layering:
 * 1. [PdfBitmapLayerView] — cached PDF bitmap + backlink pulse highlight
 * 2. [DryStrokesCanvasView] — committed strokes via `androidx.ink` `CanvasStrokeRenderer`
 * 3. [InProgressStrokesView] — front-buffered low-latency wet ink + `MotionEventPredictor`
 * 4. [ExcerptOverlayView] — excerpt marquee selection + eraser cursor ring
 *
 * Frame-locked zoom/ink invariant: [applyViewportTransformOnFrame] updates every layer's
 * forward (`pdfToView`) and inverse (`viewToPdf` / `motionEventToWorldTransform`) matrix
 * synchronously in the same UI frame so stylus tip alignment never drifts when zoomed.
 */
@SuppressLint("ViewConstructor")
class PdfInkPageView(
    context: Context,
    private val skipNativeInkInit: Boolean = false,
) : FrameLayout(context), InProgressStrokesFinishedListener {

    val pdfBitmapLayer = PdfBitmapLayerView(context)
    val dryStrokesLayer = DryStrokesCanvasView(context)
    val excerptOverlay = ExcerptOverlayView(context)

    private val inProgressStrokesView: InProgressStrokesView? = if (!skipNativeInkInit) {
        runCatching {
            InProgressStrokesView(context).apply {
                addFinishedStrokesListener(this@PdfInkPageView)
                eagerInit()
            }
        }.getOrNull()
    } else {
        null
    }

    private val motionEventPredictor: MotionEventPredictor? = if (!skipNativeInkInit) {
        runCatching { MotionEventPredictor.newInstance(this) }.getOrNull()
    } else {
        null
    }

    private val identityMatrix = Matrix()
    private val currentPdfToViewMatrix = Matrix()
    private val currentMotionEventToWorldMatrix = Matrix()

    private val disambiguator = StylusDisambiguator(
        palmTouchMajorThresholdPx = 38f * resources.displayMetrics.density,
    )
    private val multiFingerTapDetector = MultiFingerTapDetector(
        touchSlopPx = 16f * resources.displayMetrics.density,
    )

    private var activeStrokeStyle = StrokeStyle(
        tool = DrawingTool.PEN,
        colorArgb = 0xFF0F172A.toInt(),
        sizePt = 2.4f,
        opacity = 1.0f,
    )
    private var documentId: String = ""
    private var pageIndex: Int = 0
    private var pageWidthPt: Float = 595f
    private var pageHeightPt: Float = 842f
    private var eraserRadiusPt: Float = 14f

    private var currentStrokes: MutableList<VectorStrokeRecord> = mutableListOf()
    private val activeStrokeStyles = HashMap<InProgressStrokeId, StrokeStyle>()
    private var activeWetStrokeId: InProgressStrokeId? = null
    private var activeWetPointerId: Int = MotionEvent.INVALID_POINTER_ID

    private var lastEraserPdfPoint: PdfPoint? = null
    private val erasedDuringCurrentDrag = LinkedHashMap<String, VectorStrokeRecord>()
    private val eraserQueryRectF = RectF()
    private val strokeBboxRectF = RectF()

    private var excerptAnchorPt: PdfPoint? = null
    private var activeExcerptRectPt: PdfRect? = null

    private var lastFingerPanX = 0f
    private var lastFingerPanY = 0f
    private var isScaling = false

    private var viewportTransform = PageViewportTransform(
        pageWidthPt = pageWidthPt,
        pageHeightPt = pageHeightPt,
        viewportWidthPx = 1f,
        viewportHeightPx = 1f,
    )

    // Callbacks wired by SinglePagePdfPager / WorkspaceViewModel.
    var onStrokeCommitted: ((VectorStrokeRecord) -> Unit)? = null
    var onStrokesErased: ((pageIndex: Int, erased: List<VectorStrokeRecord>) -> Unit)? = null
    var onExcerptCaptured: ((pageIndex: Int, rectPt: PdfRect) -> Unit)? = null
    var onUndoRequested: (() -> Unit)? = null
    var onRedoRequested: (() -> Unit)? = null
    var onStylusEngagementChanged: ((Boolean) -> Unit)? = null
    var onZoomStateChanged: ((PageViewportTransform) -> Unit)? = null
    var onStylusPacketObserved: ((PointerPacket) -> Unit)? = null
    var onTelemetryUpdated: ((StylusTelemetrySnapshot) -> Unit)? = null

    private val scaleGestureDetector = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
                isScaling = true
                parent?.requestDisallowInterceptTouchEvent(true)
                return true
            }

            override fun onScale(detector: ScaleGestureDetector): Boolean {
                val updated = viewportTransform.zoomAroundViewFocalPoint(
                    focalXPx = detector.focusX,
                    focalYPx = detector.focusY,
                    scaleFactor = detector.scaleFactor,
                )
                applyViewportTransformOnFrame(updated)
                onZoomStateChanged?.invoke(updated)
                return true
            }

            override fun onScaleEnd(detector: ScaleGestureDetector) {
                isScaling = false
            }
        },
    )

    init {
        addView(pdfBitmapLayer, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(dryStrokesLayer, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        inProgressStrokesView?.let {
            addView(it, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        }
        addView(excerptOverlay, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        setWillNotDraw(false)
        isFocusable = true
    }

    fun bindPage(documentId: String, pageIndex: Int, widthPt: Float, heightPt: Float) {
        val pageChanged = this.documentId != documentId || this.pageIndex != pageIndex ||
            this.pageWidthPt != widthPt || this.pageHeightPt != heightPt
        this.documentId = documentId
        this.pageIndex = pageIndex
        this.pageWidthPt = widthPt.coerceAtLeast(1f)
        this.pageHeightPt = heightPt.coerceAtLeast(1f)
        if (pageChanged) {
            viewportTransform = PageViewportTransform(
                pageWidthPt = this.pageWidthPt,
                pageHeightPt = this.pageHeightPt,
                viewportWidthPx = width.toFloat().coerceAtLeast(1f),
                viewportHeightPx = height.toFloat().coerceAtLeast(1f),
            )
            applyViewportTransformOnFrame(viewportTransform)
        }
    }

    fun setPageBitmap(bitmap: Bitmap?, widthPt: Float, heightPt: Float) {
        pdfBitmapLayer.setPageBitmap(bitmap, widthPt, heightPt)
    }

    fun setStrokeStyle(style: StrokeStyle) {
        activeStrokeStyle = style
        if (style.tool != DrawingTool.ERASER) {
            excerptOverlay.setEraserCursor(null, eraserRadiusPt)
        }
        if (style.tool != DrawingTool.EXCERPT_SELECT) {
            excerptOverlay.setSelectionRect(null)
            activeExcerptRectPt = null
            excerptAnchorPt = null
        }
    }

    fun setDryStrokes(records: List<VectorStrokeRecord>) {
        currentStrokes = records.toMutableList()
        dryStrokesLayer.setStrokes(records)
    }

    fun setBacklinkHighlight(rectPt: PdfRect?, alpha: Float) {
        pdfBitmapLayer.setBacklinkHighlight(rectPt, alpha)
    }

    fun getViewportTransform(): PageViewportTransform = viewportTransform

    /**
     * Copies the active inverse transform (`MotionEvent` view pixels -> canonical PDF points).
     * Exposed so tests verify same-frame alignment between all layers.
     */
    fun copyMotionEventToWorldMatrix(out: Matrix) {
        out.set(currentMotionEventToWorldMatrix)
    }

    /**
     * Synchronously updates the PDF bitmap layer, dry strokes canvas, excerpt overlay,
     * and the `InProgressStrokesView` `motionEventToWorldTransform` matrix on the same UI frame.
     */
    fun applyViewportTransformOnFrame(transform: PageViewportTransform) {
        viewportTransform = transform
        val pdfToView = transform.toPdfToViewMatrixValues()
        val viewToPdf = transform.toViewToPdfMatrixValues()

        currentPdfToViewMatrix.setValues(pdfToView)
        currentMotionEventToWorldMatrix.setValues(viewToPdf)

        pdfBitmapLayer.applyPdfToViewMatrix(pdfToView)
        dryStrokesLayer.applyPdfToViewMatrix(pdfToView)
        excerptOverlay.applyPdfToViewMatrix(pdfToView)
        // Keep inProgressStrokesView's view transform at identity while supplying the exact
        // viewToPdf inverse as `motionEventToWorldTransform` to startStroke(...).
        inProgressStrokesView?.motionEventToViewTransform = identityMatrix
        // Force immediate synchronized redraw across layers on this vsync frame.
        postInvalidateOnAnimation()
    }

    fun focusOnRect(rectPt: PdfRect, targetZoom: Float = 1.85f) {
        val next = viewportTransform.focusOnPdfRect(rectPt, targetZoom)
        applyViewportTransformOnFrame(next)
        onZoomStateChanged?.invoke(next)
    }

    fun resetZoom() {
        val next = viewportTransform.reset()
        applyViewportTransformOnFrame(next)
        onZoomStateChanged?.invoke(next)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0) {
            val next = viewportTransform.copy(
                viewportWidthPx = w.toFloat(),
                viewportHeightPx = h.toFloat(),
            )
            applyViewportTransformOnFrame(next)
        }
    }

    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        val packet = event.toPointerPacket(pointerIndex = 0)
        if (packet.toolType == ToolKind.STYLUS || packet.toolType == ToolKind.ERASER) {
            emitTelemetry(event, packet)
            onStylusPacketObserved?.invoke(packet)
            val decision = disambiguator.classify(packet)
            onStylusEngagementChanged?.invoke(disambiguator.isStylusEngaged(event.eventTime))
            if (decision is DisambiguationDecision.RouteStylus && decision.cancelInFlightFingerGesture) {
                cancelFingerInteractions()
            }
            if (activeStrokeStyle.tool == DrawingTool.ERASER || packet.toolType == ToolKind.ERASER) {
                if (event.actionMasked == MotionEvent.ACTION_HOVER_EXIT) {
                    excerptOverlay.setEraserCursor(null, eraserRadiusPt)
                } else {
                    val pt = viewportTransform.viewToPdfPoint(event.x, event.y)
                    excerptOverlay.setEraserCursor(pt.xPt to pt.yPt, eraserRadiusPt)
                }
            }
            return true
        }
        return super.onGenericMotionEvent(event)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val actionIndex = event.actionIndex.coerceIn(0, (event.pointerCount - 1).coerceAtLeast(0))
        val packet = event.toPointerPacket(pointerIndex = actionIndex)
        val isStylusPacket = packet.toolType == ToolKind.STYLUS || packet.toolType == ToolKind.ERASER

        if (isStylusPacket) {
            emitTelemetry(event, packet)
            onStylusPacketObserved?.invoke(packet)
        }

        return when (val decision = disambiguator.classify(packet)) {
            is DisambiguationDecision.RouteStylus -> {
                onStylusEngagementChanged?.invoke(disambiguator.isStylusEngaged(event.eventTime))
                if (decision.cancelInFlightFingerGesture) {
                    cancelFingerInteractions()
                }
                parent?.requestDisallowInterceptTouchEvent(true)
                handleStylusTouch(event, actionIndex, packet.toolType)
                true
            }
            is DisambiguationDecision.RejectPalm -> {
                // Consume rejected palm events without triggering ink or pager movement.
                onStylusEngagementChanged?.invoke(disambiguator.isStylusEngaged(event.eventTime))
                parent?.requestDisallowInterceptTouchEvent(true)
                true
            }
            DisambiguationDecision.RouteFinger -> {
                onStylusEngagementChanged?.invoke(false)
                handleFingerTouch(event, actionIndex, packet)
            }
        }
    }

    override fun onStrokesFinished(strokes: Map<InProgressStrokeId, Stroke>) {
        if (strokes.isEmpty()) return
        val idsToRemove = HashSet<InProgressStrokeId>(strokes.size)
        var nextZ = (currentStrokes.maxOfOrNull { it.zIndex } ?: 0L) + 1L

        for ((inProgressId, inkStroke) in strokes) {
            val style = activeStrokeStyles.remove(inProgressId) ?: activeStrokeStyle
            val record = runCatching {
                InkStrokeMapper.toDomainRecord(
                    inkStroke = inkStroke,
                    documentId = documentId,
                    pageIndex = pageIndex,
                    style = style,
                    zIndex = nextZ++,
                    strokeId = UUID.randomUUID().toString(),
                )
            }.getOrNull()

            if (record != null) {
                currentStrokes.add(record)
                dryStrokesLayer.appendStrokeImmediate(record, inkStroke)
                onStrokeCommitted?.invoke(record)
            }
            idsToRemove.add(inProgressId)
        }

        // Remove wet ink strokes on the next post-commit draw frame so ink never blinks at 120Hz.
        postOnAnimation {
            inProgressStrokesView?.removeFinishedStrokes(idsToRemove)
        }
    }

    private fun handleStylusTouch(event: MotionEvent, actionIndex: Int, toolKind: ToolKind) {
        val effectiveTool = if (toolKind == ToolKind.ERASER) DrawingTool.ERASER else activeStrokeStyle.tool
        val pointerId = event.getPointerId(actionIndex)

        when (effectiveTool) {
            DrawingTool.PEN, DrawingTool.HIGHLIGHTER -> handleWetInkTouch(event, actionIndex, pointerId)
            DrawingTool.ERASER -> handleEraserTouch(event, actionIndex)
            DrawingTool.EXCERPT_SELECT -> handleExcerptMarqueeTouch(event, actionIndex)
        }
    }

    private fun handleWetInkTouch(event: MotionEvent, actionIndex: Int, pointerId: Int) {
        val wetView = inProgressStrokesView ?: return
        motionEventPredictor?.record(event)

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val styleSnapshot = activeStrokeStyle
                val brush = InkStrokeMapper.toBrush(styleSnapshot)
                val strokeId = wetView.startStroke(
                    event = event,
                    pointerId = pointerId,
                    brush = brush,
                    motionEventToWorldTransform = currentMotionEventToWorldMatrix,
                    strokeToWorldTransform = identityMatrix,
                )
                activeWetStrokeId = strokeId
                activeWetPointerId = pointerId
                activeStrokeStyles[strokeId] = styleSnapshot
            }
            MotionEvent.ACTION_MOVE -> {
                val strokeId = activeWetStrokeId ?: return
                if (pointerId != activeWetPointerId && event.findPointerIndex(activeWetPointerId) == -1) return
                val predicted = motionEventPredictor?.predict()
                try {
                    wetView.addToStroke(event, activeWetPointerId, strokeId, predicted)
                } finally {
                    predicted?.recycle()
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val strokeId = activeWetStrokeId ?: return
                if (pointerId == activeWetPointerId) {
                    wetView.finishStroke(event, pointerId, strokeId)
                    activeWetStrokeId = null
                    activeWetPointerId = MotionEvent.INVALID_POINTER_ID
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                activeWetStrokeId?.let { wetView.cancelStroke(it, event) }
                activeWetStrokeId = null
                activeWetPointerId = MotionEvent.INVALID_POINTER_ID
            }
        }
    }

    private fun handleEraserTouch(event: MotionEvent, actionIndex: Int) {
        val pt = viewportTransform.viewToPdfPoint(event.getX(actionIndex), event.getY(actionIndex))
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                lastEraserPdfPoint = pt
                erasedDuringCurrentDrag.clear()
                excerptOverlay.setEraserCursor(pt.xPt to pt.yPt, eraserRadiusPt)
                eraseAlongSegment(pt, pt)
            }
            MotionEvent.ACTION_MOVE -> {
                val prev = lastEraserPdfPoint ?: pt
                excerptOverlay.setEraserCursor(pt.xPt to pt.yPt, eraserRadiusPt)
                eraseAlongSegment(prev, pt)
                lastEraserPdfPoint = pt
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                excerptOverlay.setEraserCursor(null, eraserRadiusPt)
                lastEraserPdfPoint = null
                if (erasedDuringCurrentDrag.isNotEmpty()) {
                    val removedList = erasedDuringCurrentDrag.values.toList()
                    erasedDuringCurrentDrag.clear()
                    onStrokesErased?.invoke(pageIndex, removedList)
                }
            }
        }
    }

    private fun eraseAlongSegment(startPt: PdfPoint, endPt: PdfPoint) {
        val queryAabb = PdfRect.fromPoints(startPt, endPt).inflate(eraserRadiusPt)
        eraserQueryRectF.set(queryAabb.leftPt, queryAabb.topPt, queryAabb.rightPt, queryAabb.bottomPt)
        val broadPhaseCandidates = ArrayList<VectorStrokeRecord>()
        for (stroke in currentStrokes) {
            val bbox = stroke.boundingBoxPt
            strokeBboxRectF.set(bbox.leftPt, bbox.topPt, bbox.rightPt, bbox.bottomPt)
            if (RectF.intersects(eraserQueryRectF, strokeBboxRectF)) {
                broadPhaseCandidates.add(stroke)
            }
        }
        if (broadPhaseCandidates.isEmpty()) return

        val result = StrokeSpatialHitTester.findStrokesHitByEraserSegment(
            strokes = broadPhaseCandidates,
            startPt = startPt,
            endPt = endPt,
            eraserRadiusPt = eraserRadiusPt,
        )
        if (result.hitStrokeIds.isEmpty()) return

        val hitSet = result.hitStrokeIds.toSet()
        val iterator = currentStrokes.iterator()
        while (iterator.hasNext()) {
            val stroke = iterator.next()
            if (stroke.strokeId in hitSet) {
                erasedDuringCurrentDrag[stroke.strokeId] = stroke
                iterator.remove()
            }
        }
        dryStrokesLayer.removeStrokesByIds(hitSet)
    }

    private fun handleExcerptMarqueeTouch(event: MotionEvent, actionIndex: Int) {
        val pt = viewportTransform.viewToPdfPoint(event.getX(actionIndex), event.getY(actionIndex))
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                excerptAnchorPt = pt
                activeExcerptRectPt = PdfRect.fromPoints(pt, pt)
                excerptOverlay.setSelectionRect(activeExcerptRectPt)
            }
            MotionEvent.ACTION_MOVE -> {
                val anchor = excerptAnchorPt ?: return
                val rect = PdfRect.fromPoints(anchor, pt).clampToPage(pageWidthPt, pageHeightPt)
                activeExcerptRectPt = rect
                excerptOverlay.setSelectionRect(rect)
            }
            MotionEvent.ACTION_UP -> {
                val captured = activeExcerptRectPt?.normalized()
                excerptOverlay.setSelectionRect(null)
                excerptAnchorPt = null
                activeExcerptRectPt = null
                if (captured != null && captured.widthPt >= 16f && captured.heightPt >= 16f) {
                    onExcerptCaptured?.invoke(pageIndex, captured)
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                excerptOverlay.setSelectionRect(null)
                excerptAnchorPt = null
                activeExcerptRectPt = null
            }
        }
    }

    private fun handleFingerTouch(
        event: MotionEvent,
        actionIndex: Int,
        packet: PointerPacket,
    ): Boolean {
        // Disallow pager swipe during multi-touch (pinch-zoom / multi-finger tap) or zoomed pan.
        if (event.pointerCount >= 2 || viewportTransform.isZoomed) {
            parent?.requestDisallowInterceptTouchEvent(true)
        } else if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            parent?.requestDisallowInterceptTouchEvent(false)
        }

        val tapAction = multiFingerTapDetector.onFingerPointerEvent(
            action = packet.action,
            pointerId = packet.pointerId,
            eventTimeMs = packet.eventTimeMs,
            xPx = packet.xPx,
            yPx = packet.yPx,
        )
        if (event.actionMasked == MotionEvent.ACTION_MOVE) {
            for (i in 0 until event.pointerCount) {
                multiFingerTapDetector.onFingerMoveSample(
                    pointerId = event.getPointerId(i),
                    xPx = event.getX(i),
                    yPx = event.getY(i),
                )
            }
        }
        when (tapAction) {
            MultiFingerTapAction.UNDO -> {
                onUndoRequested?.invoke()
                return true
            }
            MultiFingerTapAction.REDO -> {
                onRedoRequested?.invoke()
                return true
            }
            null -> Unit
        }

        scaleGestureDetector.onTouchEvent(event)

        // Handle zoomed single-finger panning (when pager swipe is disabled).
        if (viewportTransform.isZoomed && !isScaling && event.pointerCount == 1) {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    lastFingerPanX = event.x
                    lastFingerPanY = event.y
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.x - lastFingerPanX
                    val dy = event.y - lastFingerPanY
                    if (abs(dx) > 0.5f || abs(dy) > 0.5f) {
                        val updated = viewportTransform.panBy(dx, dy)
                        applyViewportTransformOnFrame(updated)
                        onZoomStateChanged?.invoke(updated)
                        lastFingerPanX = event.x
                        lastFingerPanY = event.y
                    }
                }
            }
        } else if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            lastFingerPanX = event.x
            lastFingerPanY = event.y
        }

        return true
    }

    private fun cancelFingerInteractions() {
        multiFingerTapDetector.cancel()
        isScaling = false
    }

    private fun emitTelemetry(event: MotionEvent, packet: PointerPacket) {
        val tiltRad = event.getAxisValue(MotionEvent.AXIS_TILT, 0)
        onTelemetryUpdated?.invoke(
            StylusTelemetrySnapshot(
                lastToolType = packet.toolType,
                lastButtonStateMask = event.buttonState,
                lastKeyCode = null,
                lastPressure = event.pressure,
                lastTiltDegrees = Math.toDegrees(tiltRad.toDouble()).toFloat(),
                timestampMs = event.eventTime,
            ),
        )
    }

    private fun MotionEvent.toPointerPacket(pointerIndex: Int): PointerPacket {
        val idx = pointerIndex.coerceIn(0, (pointerCount - 1).coerceAtLeast(0))
        val action = when (actionMasked) {
            MotionEvent.ACTION_DOWN -> PointerAction.DOWN
            MotionEvent.ACTION_POINTER_DOWN -> PointerAction.POINTER_DOWN
            MotionEvent.ACTION_MOVE -> PointerAction.MOVE
            MotionEvent.ACTION_POINTER_UP -> PointerAction.POINTER_UP
            MotionEvent.ACTION_UP -> PointerAction.UP
            MotionEvent.ACTION_CANCEL -> PointerAction.CANCEL
            MotionEvent.ACTION_HOVER_ENTER -> PointerAction.HOVER_ENTER
            MotionEvent.ACTION_HOVER_MOVE -> PointerAction.HOVER_MOVE
            MotionEvent.ACTION_HOVER_EXIT -> PointerAction.HOVER_EXIT
            else -> PointerAction.MOVE
        }
        val tool = when (getToolType(idx)) {
            MotionEvent.TOOL_TYPE_STYLUS -> ToolKind.STYLUS
            MotionEvent.TOOL_TYPE_ERASER -> ToolKind.ERASER
            MotionEvent.TOOL_TYPE_FINGER -> ToolKind.FINGER
            MotionEvent.TOOL_TYPE_MOUSE -> ToolKind.MOUSE
            else -> ToolKind.UNKNOWN
        }
        return PointerPacket(
            action = action,
            toolType = tool,
            pointerId = getPointerId(idx),
            eventTimeMs = eventTime,
            xPx = getX(idx),
            yPx = getY(idx),
            touchMajorPx = getTouchMajor(idx),
            buttonState = buttonState,
            pointerCount = pointerCount,
        )
    }

    override fun onDetachedFromWindow() {
        inProgressStrokesView?.removeFinishedStrokesListener(this)
        super.onDetachedFromWindow()
    }
}
