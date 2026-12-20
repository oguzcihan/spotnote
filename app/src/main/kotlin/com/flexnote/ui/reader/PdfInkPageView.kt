package com.flexnote.ui.reader

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.content.res.Configuration
import android.graphics.Matrix
import android.graphics.Path
import android.graphics.Point
import android.graphics.RectF
import android.os.Build
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.ink.authoring.InProgressStrokeId
import androidx.ink.authoring.InProgressStrokesFinishedListener
import androidx.ink.authoring.InProgressStrokesView
import androidx.ink.strokes.Stroke
import androidx.input.motionprediction.MotionEventPredictor
import com.flexnote.core.domain.geometry.LassoSelector
import com.flexnote.core.domain.geometry.PageFit
import com.flexnote.core.domain.geometry.PageViewportTransform
import com.flexnote.core.domain.geometry.PartialEraser
import com.flexnote.core.domain.geometry.PremiumNib
import com.flexnote.core.domain.geometry.ScribbleEraseDetector
import com.flexnote.core.domain.geometry.ShapeRecognizer
import com.flexnote.core.domain.geometry.StraightStroke
import com.flexnote.core.domain.geometry.StrokeDashing
import com.flexnote.core.domain.input.LineStyle
import com.flexnote.core.domain.input.PenCaptureSettings
import com.flexnote.core.domain.input.StrokeStabilizer
import com.flexnote.core.domain.geometry.StrokeEditing
import com.flexnote.core.domain.geometry.StrokeSpatialHitTester
import com.flexnote.core.domain.input.DisambiguationDecision
import com.flexnote.core.domain.input.HoldToSnapDetector
import com.flexnote.core.domain.input.MultiFingerTapAction
import com.flexnote.core.domain.input.MultiFingerTapDetector
import com.flexnote.core.domain.input.PenInputRouting
import com.flexnote.core.domain.input.PointerAction
import com.flexnote.core.domain.input.PointerPacket
import com.flexnote.core.domain.input.FountainPenInput
import com.flexnote.core.domain.input.FountainPenSettings
import com.flexnote.core.domain.input.PremiumPenInput
import com.flexnote.core.domain.input.PremiumPenSettings
import com.flexnote.core.domain.input.StylusDisambiguator
import com.flexnote.core.domain.input.StylusTelemetrySnapshot
import com.flexnote.core.domain.input.ToolKind
import com.flexnote.core.domain.model.DrawingTool
import com.flexnote.core.domain.model.PageTone
import com.flexnote.core.domain.model.PdfPoint
import com.flexnote.core.domain.model.PdfRect
import com.flexnote.core.domain.model.StrokeStyle
import com.flexnote.core.domain.model.TextBoxRecord
import com.flexnote.core.domain.model.VectorStrokeRecord
import com.flexnote.core.domain.text.TextSelection
import com.flexnote.ui.ink.InkStrokeMapper
import com.flexnote.ui.pen.FocusPenPosture
import com.flexnote.ui.pen.PenCalibration
import com.flexnote.ui.pen.PenDiagnostics
import com.flexnote.ui.pen.PenStabilization
import com.flexnote.ui.pen.constantPressureCopyOf
import com.flexnote.ui.pen.stabilizedCopyOf
import com.flexnote.ui.pen.fountainCopyOf
import com.flexnote.ui.pen.premiumCopyOf
import java.util.UUID
import kotlin.math.hypot
import kotlin.math.max

/**
 * Custom 120Hz tablet PDF + Ink surface layering:
 * 1. [PdfBitmapLayerView] — cached PDF bitmap + backlink pulse highlight
 * 2. [TextBoxLayerView] — typed text boxes
 * 3. [DryStrokesCanvasView] — committed strokes via `androidx.ink` `CanvasStrokeRenderer`
 * 4. [InProgressStrokesView] — front-buffered low-latency wet ink + `MotionEventPredictor`
 * 5. [ExcerptOverlayView] — selections, search hits, marquee, lasso loop, eraser ring and nib preview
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
    val textBoxLayer = TextBoxLayerView(context)
    val dryStrokesLayer = DryStrokesCanvasView(context)
    val excerptOverlay = ExcerptOverlayView(context)

    private val inProgressStrokesView: InProgressStrokesView? = if (!skipNativeInkInit) {
        runCatching {
            InProgressStrokesView(context).apply {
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

    /** Square, so that rotating the device does not resize the wet ink layer either. */
    private val wetInkSize: Point = context.getSystemService(WindowManager::class.java)
        .maximumWindowMetrics.bounds
        .let { max(it.width(), it.height()) }
        .let { Point(it, it) }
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
    private var premiumPenSettings = PremiumPenSettings()
    private var fountainPenSettings = FountainPenSettings()
    private val fountainPenInput = FountainPenInput()

    /** Straight line, line style and stabilization of the pen in hand; only pen ink uses them. */
    private var penCapture = PenCaptureSettings()
    private val stabilizer = StrokeStabilizer()
    private val activeCaptures = HashMap<InProgressStrokeId, PenCaptureSettings>()
    private var isHoverPreviewEnabled = false
    private var isScribbleToEraseEnabled = true
    private var tone = PageTone.NONE

    /** Set when this view is the paper of a sticky note instead of a PDF page. */
    private var paper: PaperStyle? = null
    private var isBehindNote = false
    private var isPressureWidthEnabled = true
    private var isHoldToSnapEnabled = true
    private var isTapeAnswerPopupEnabled = true

    private val holdDetector = HoldToSnapDetector()
    private var isHoldTracked = false
    private var lastHoldXPt = 0f
    private var lastHoldYPt = 0f

    /** Wet strokes that were held still: they are recognised as a shape when the pen lifts. */
    private val snapOnFinish = HashSet<InProgressStrokeId>()
    private val holdCheck = Runnable { checkHold(SystemClock.uptimeMillis()) }

    /** Nib direction at the end of the last premium event, where the next one continues. */
    private var lastNibAngle = 0f
    private var documentId: String = ""
    private var pageIndex: Int = 0
    private var pageWidthPt: Float = 595f
    private var pageHeightPt: Float = 842f
    private var eraserRadiusPt: Float = 10f
    private var isPartialEraser = false

    private var currentStrokes: MutableList<VectorStrokeRecord> = mutableListOf()
    private val activeStrokeStyles = HashMap<InProgressStrokeId, StrokeStyle>()
    private var activeWetStrokeId: InProgressStrokeId? = null
    private var activeWetPointerId: Int = MotionEvent.INVALID_POINTER_ID

    private var lastEraserPdfPoint: PdfPoint? = null
    private val erasedDuringCurrentDrag = LinkedHashMap<String, VectorStrokeRecord>()

    /** Pieces left by the partial eraser; they only exist locally until the drag ends. */
    private val fragmentsOfCurrentDrag = LinkedHashMap<String, VectorStrokeRecord>()
    private val eraserQueryRectF = RectF()
    private val strokeBboxRectF = RectF()

    private var excerptAnchorPt: PdfPoint? = null
    private var activeExcerptRectPt: PdfRect? = null

    private var contactStartPt: PdfPoint? = null
    private val lassoPoints = ArrayList<PdfPoint>()
    private var selectedStrokeIds: Set<String> = emptySet()
    private var selectedTextRects: List<PdfRect> = emptyList()
    private var isDraggingSelection = false
    private var draggedTextBox: TextBoxRecord? = null
    private var revealedMaskIds: Set<String> = emptySet()

    /** A tape was tapped; reveal state lives in the document session. */
    var onTapeToggled: ((String) -> Unit)? = null

    /** The text a tape at [rectPt] covers on this page, when the page has text there. */
    var coveredTextProvider: ((rectPt: PdfRect) -> String?)? = null

    /** A hidden tape with a known answer was tapped (non-null), or the popup should go (null). */
    var onTapeAnswerRequested: ((TapeAnswerRequest?) -> Unit)? = null

    /** Tool latched at stylus contact so a mid-stroke tool switch can never orphan a gesture. */
    private var gestureTool: DrawingTool? = null
    private var lastBoundStrokes: List<VectorStrokeRecord>? = null

    private var lastFingerCentroidX = 0f
    private var lastFingerCentroidY = 0f
    private var isFingerCentroidValid = false
    private var zoomAnimator: ValueAnimator? = null

    private val releaseStylusEngagement = Runnable { publishStylusEngagement() }
    private val flushPendingEditsRunnable = Runnable { flushPendingEdits() }

    /** Last engagement reported upstream, so that only a change is reported. */
    private var lastEngagement: Boolean? = null

    /** Finished pen strokes whose persistence waits for a pause in writing. */
    private val pendingAdded = ArrayList<VectorStrokeRecord>()

    /** Action of the event being handled: a lift flagged as canceled counts as ACTION_CANCEL. */
    private var effectiveAction = MotionEvent.ACTION_DOWN
    private var lastTelemetryMs = Long.MIN_VALUE
    private var lastTelemetryButtons = 0
    private var lastPenSampleMs = Long.MIN_VALUE
    private val requestDetailTile = Runnable { emitDetailRequest() }
    private val reattachWetInkLayer = Runnable { attachWetInkLayer() }
    private var lastOrientation = resources.configuration.orientation

    private var viewportTransform = PageViewportTransform(
        pageWidthPt = pageWidthPt,
        pageHeightPt = pageHeightPt,
        viewportWidthPx = 1f,
        viewportHeightPx = 1f,
    )

    // Callbacks wired by SinglePagePdfPager / WorkspaceViewModel.
    var onStrokesEdited: ((removed: List<VectorStrokeRecord>, added: List<VectorStrokeRecord>) -> Unit)? = null
    var onTextBoxMoved: ((before: TextBoxRecord, after: TextBoxRecord) -> Unit)? = null
    var onTextBoxTapped: ((existing: TextBoxRecord?, at: PdfPoint) -> Unit)? = null

    /** Resolves a pen gesture over printed text; null while page text is loading or absent. */
    var textSelectionProvider: ((start: PdfPoint, end: PdfPoint) -> TextSelection?)? = null
    var onTextSelected: ((TextSelection?) -> Unit)? = null
    var onLassoSelected: ((strokeIds: Set<String>) -> Unit)? = null

    /** View-space bounds of the current text or lasso selection, for anchoring its action bar. */
    var onSelectionAnchorChanged: ((RectF?) -> Unit)? = null
    var onExcerptCaptured: ((pageIndex: Int, rectPt: PdfRect) -> Unit)? = null
    var onUndoRequested: (() -> Unit)? = null
    var onRedoRequested: (() -> Unit)? = null
    var onStylusEngagementChanged: ((Boolean) -> Unit)? = null
    var onZoomStateChanged: ((PageViewportTransform) -> Unit)? = null

    /** Every change of the page position, layout included, so that content above the page can follow it. */
    var onViewportChanged: ((PageViewportTransform) -> Unit)? = null
    var onStylusPacketObserved: ((PointerPacket) -> Unit)? = null
    var onTelemetryUpdated: ((StylusTelemetrySnapshot) -> Unit)? = null

    /** Returns the up-to-date style after a barrel button packet, without waiting for recomposition. */
    var strokeStyleProvider: (() -> StrokeStyle)? = null

    /** Emitted once the viewport settles; null when the base bitmap is already sharp enough. */
    var onDetailRequested: ((DetailTileRequest?) -> Unit)? = null

    private val scaleGestureDetector = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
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
        },
    ).apply { isQuickScaleEnabled = false }

    private val tapGestureDetector = GestureDetector(
        context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean = true

            override fun onDoubleTap(e: MotionEvent): Boolean {
                animateDoubleTapZoom(e.x, e.y)
                return true
            }

            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                handleTap(viewportTransform.viewToPdfPoint(e.x, e.y))
                return true
            }
        },
    ).apply { setIsLongpressEnabled(false) }

    init {
        addView(pdfBitmapLayer, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(textBoxLayer, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(dryStrokesLayer, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(excerptOverlay, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        attachWetInkLayer()
        setWillNotDraw(false)
        isFocusable = true
    }

    /**
     * Turns this view into note paper: it fills the width, scrolls vertically and ignores the tools
     * that need a PDF. Call before [bindPage]; null makes it an ordinary page.
     */
    fun setPaper(style: PaperStyle?) {
        val fitChanged = (paper == null) != (style == null)
        paper = style
        pdfBitmapLayer.setPaper(style)
        if (fitChanged) applyViewportTransformOnFrame(viewportTransform.reset().copy(fit = pageFit))
    }

    private val pageFit: PageFit get() = if (paper != null) PageFit.WIDTH else PageFit.PAGE

    fun bindPage(documentId: String, pageIndex: Int, widthPt: Float, heightPt: Float) {
        if (this.documentId != documentId || this.pageIndex != pageIndex) flushPendingEdits()
        if (paper != null && this.documentId == documentId && this.pageIndex == pageIndex && pageWidthPt == widthPt) {
            setPaperHeight(heightPt)
            return
        }
        val pageChanged = this.documentId != documentId || this.pageIndex != pageIndex ||
            this.pageWidthPt != widthPt || this.pageHeightPt != heightPt
        this.documentId = documentId
        this.pageIndex = pageIndex
        this.pageWidthPt = widthPt.coerceAtLeast(1f)
        this.pageHeightPt = heightPt.coerceAtLeast(1f)
        dryStrokesLayer.setPageSize(this.pageWidthPt, this.pageHeightPt)
        if (pageChanged) {
            lastBoundStrokes = null
            pdfBitmapLayer.setDetailTile(null, null)
            viewportTransform = PageViewportTransform(
                pageWidthPt = this.pageWidthPt,
                pageHeightPt = this.pageHeightPt,
                viewportWidthPx = width.toFloat().coerceAtLeast(1f),
                viewportHeightPx = height.toFloat().coerceAtLeast(1f),
                fit = pageFit,
            )
            applyViewportTransformOnFrame(viewportTransform)
        }
    }

    /** Paper grows while it is being written on: neither the scroll position nor the ink may change. */
    private fun setPaperHeight(heightPt: Float) {
        if (pageHeightPt == heightPt) return
        pageHeightPt = heightPt
        pdfBitmapLayer.setPageBitmap(null, pageWidthPt, heightPt)
        dryStrokesLayer.setPageSize(pageWidthPt, heightPt)
        applyViewportTransformOnFrame(viewportTransform.withPageHeight(heightPt))
    }

    fun setPageBitmap(bitmap: Bitmap?, widthPt: Float, heightPt: Float) {
        pdfBitmapLayer.setPageBitmap(bitmap, widthPt, heightPt)
    }

    fun setFountainPenSettings(settings: FountainPenSettings) {
        fountainPenSettings = settings
    }

    /** Display tone for page, ink and text; storage never sees it. */
    fun setTone(newTone: PageTone) {
        if (tone == newTone) return
        tone = newTone
        pdfBitmapLayer.setTone(newTone)
        dryStrokesLayer.setTone(newTone)
        textBoxLayer.setTone(newTone)
    }

    fun setViewBehaviour(pressureWidth: Boolean, holdToSnap: Boolean, tapeAnswerPopup: Boolean) {
        isPressureWidthEnabled = pressureWidth
        isHoldToSnapEnabled = holdToSnap
        isTapeAnswerPopupEnabled = tapeAnswerPopup
    }

    fun setScribbleToEraseEnabled(enabled: Boolean) {
        isScribbleToEraseEnabled = enabled
    }

    /**
     * A note is open above the page, so a finger on the page is most likely the hand that writes there.
     * Between words the pen is too far away to tell, so only two fingers still move the page.
     */
    fun setBehindNote(behind: Boolean) {
        if (isBehindNote == behind) return
        isBehindNote = behind
        cancelFingerInteractions()
    }

    fun setHoverPreviewEnabled(enabled: Boolean) {
        isHoverPreviewEnabled = enabled
        if (!enabled) excerptOverlay.setNibPreview(null)
    }

    fun setPenCapture(settings: PenCaptureSettings) {
        penCapture = settings
    }

    fun setPremiumPenSettings(settings: PremiumPenSettings) {
        premiumPenSettings = settings
    }

    fun setStrokeStyle(style: StrokeStyle) {
        activeStrokeStyle = style
        if (gestureTool != null) return
        if (style.tool != DrawingTool.ERASER) {
            excerptOverlay.setEraserCursor(null, eraserRadiusPt)
        }
        if (style.tool != DrawingTool.EXCERPT_SELECT && activeExcerptRectPt != null) {
            excerptOverlay.setSelectionRect(null)
            activeExcerptRectPt = null
            excerptAnchorPt = null
        }
    }

    fun setDryStrokes(records: List<VectorStrokeRecord>) {
        if (records === lastBoundStrokes) return
        lastBoundStrokes = records
        // Strokes hit by the eraser drag in progress are only reported upstream on lift.
        val base = if (erasedDuringCurrentDrag.isEmpty()) {
            records
        } else {
            records.filterNot { it.strokeId in erasedDuringCurrentDrag } + fragmentsOfCurrentDrag.values
        }
        // Strokes still waiting to be reported must not vanish when the state catches up.
        val visible = if (pendingAdded.isEmpty()) base else base + pendingAdded.filter { p -> base.none { it.strokeId == p.strokeId } }
        currentStrokes = visible.toMutableList()
        dryStrokesLayer.setStrokes(visible)
    }

    fun setTextBoxes(records: List<TextBoxRecord>) {
        textBoxLayer.setTextBoxes(records)
    }

    fun setEraserOptions(radiusPt: Float, partial: Boolean) {
        eraserRadiusPt = radiusPt
        isPartialEraser = partial
    }

    fun setSearchHighlights(all: List<PdfRect>, active: List<PdfRect>) {
        excerptOverlay.setSearchHighlights(all, active)
    }

    /** Applies the selection owned by the view model. Call after [setDryStrokes]. */
    fun setSelections(textRects: List<PdfRect>, strokeIds: Set<String>) {
        if (gestureTool != null) return
        val hadSelection = selectedTextRects.isNotEmpty() || selectedStrokeIds.isNotEmpty()
        selectedTextRects = textRects
        selectedStrokeIds = strokeIds
        excerptOverlay.setTextSelection(textRects)
        excerptOverlay.setSelectionRect(selectedStrokesBounds())
        if (hadSelection || textRects.isNotEmpty() || strokeIds.isNotEmpty()) publishSelectionAnchor()
    }

    private fun selectedStrokesBounds(): PdfRect? {
        if (selectedStrokeIds.isEmpty()) return null
        return StrokeEditing.unionBounds(currentStrokes.filter { it.strokeId in selectedStrokeIds })
            ?.inflate(SELECTION_MARGIN_PT)
    }

    private fun publishSelectionAnchor() {
        val bounds = selectedStrokesBounds() ?: selectedTextRects.reduceOrNull { a, b ->
            PdfRect(
                minOf(a.leftPt, b.leftPt),
                minOf(a.topPt, b.topPt),
                maxOf(a.rightPt, b.rightPt),
                maxOf(a.bottomPt, b.bottomPt),
            )
        }
        val anchor = bounds?.let { viewportTransform.pdfToViewRect(it) }
        onSelectionAnchorChanged?.invoke(anchor?.let { RectF(it[0], it[1], it[2], it[3]) })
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
        textBoxLayer.applyPdfToViewMatrix(pdfToView)
        dryStrokesLayer.applyPdfToViewMatrix(pdfToView)
        excerptOverlay.applyPdfToViewMatrix(pdfToView)
        // Keep inProgressStrokesView's view transform at identity while supplying the exact
        // viewToPdf inverse as `motionEventToWorldTransform` to startStroke(...).
        inProgressStrokesView?.motionEventToViewTransform = identityMatrix
        // Wet ink must end at the page edge exactly like the committed strokes do.
        inProgressStrokesView?.maskPath = Path().apply {
            fillType = Path.FillType.EVEN_ODD
            addRect(0f, 0f, wetInkSize.x.toFloat(), wetInkSize.y.toFloat(), Path.Direction.CW)
            val page = transform.pdfToViewRect(PdfRect(0f, 0f, pageWidthPt, pageHeightPt))
            if (RectF(page[0], page[1], page[2], page[3]).intersect(0f, 0f, width.toFloat(), height.toFloat())) {
                addRect(
                    page[0].coerceAtLeast(0f),
                    page[1].coerceAtLeast(0f),
                    page[2].coerceAtMost(width.toFloat()),
                    page[3].coerceAtMost(height.toFloat()),
                    Path.Direction.CW,
                )
            }
        }
        // Force immediate synchronized redraw across layers on this vsync frame.
        postInvalidateOnAnimation()
        removeCallbacks(requestDetailTile)
        postDelayed(requestDetailTile, DETAIL_SETTLE_MS)
        onViewportChanged?.invoke(transform)
    }

    private fun emitDetailRequest() {
        val t = viewportTransform
        if (selectedTextRects.isNotEmpty() || selectedStrokeIds.isNotEmpty()) publishSelectionAnchor()
        if (!t.isZoomed || width <= 0 || height <= 0) {
            onDetailRequested?.invoke(null)
            return
        }
        val visible = t.viewToPdfRect(0f, 0f, width.toFloat(), height.toFloat())
        onDetailRequested?.invoke(if (visible.isEmpty) null else DetailTileRequest(visible, t.totalScale))
    }

    fun setDetailTile(bitmap: Bitmap?, rectPt: PdfRect?) {
        pdfBitmapLayer.setDetailTile(bitmap, rectPt)
    }

    private fun animateDoubleTapZoom(focalX: Float, focalY: Float) {
        val start = viewportTransform
        val targetZoom = if (start.isZoomed) 1f else DOUBLE_TAP_ZOOM
        zoomAnimator?.cancel()
        zoomAnimator = ValueAnimator.ofFloat(start.zoomScale, targetZoom).apply {
            duration = DOUBLE_TAP_ZOOM_MS
            addUpdateListener { animator ->
                val zoom = animator.animatedValue as Float
                val next = viewportTransform.zoomAroundViewFocalPoint(focalX, focalY, zoom / viewportTransform.zoomScale)
                applyViewportTransformOnFrame(next)
                onZoomStateChanged?.invoke(next)
            }
            start()
        }
    }

    fun focusOnRect(rectPt: PdfRect, targetZoom: Float = 1.85f) {
        val next = viewportTransform.focusOnPdfRect(rectPt, targetZoom)
        applyViewportTransformOnFrame(next)
        onZoomStateChanged?.invoke(next)
    }

    fun resetZoom() {
        if (viewportTransform.zoomScale == 1f) return
        zoomAnimator?.cancel()
        val next = viewportTransform.reset()
        applyViewportTransformOnFrame(next)
        onZoomStateChanged?.invoke(next)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0) {
            applyViewportTransformOnFrame(viewportTransform.resizedTo(w.toFloat(), h.toFloat()))
        }
    }

    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        val packet = event.toPointerPacket(pointerIndex = 0)
        if (packet.toolType == ToolKind.STYLUS || packet.toolType == ToolKind.ERASER) {
            emitTelemetry(event, packet)
            onStylusPacketObserved?.invoke(packet)
            val decision = disambiguator.classify(packet)
            notifyEngagement(disambiguator.isStylusEngaged(event.eventTime))
            scheduleStylusRelease()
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
            updateNibPreview(event, packet.toolType)
            return true
        }
        return super.onGenericMotionEvent(event)
    }

    private fun updateNibPreview(event: MotionEvent, toolKind: ToolKind) {
        if (!isHoverPreviewEnabled) return
        val style = activeStrokeStyle
        val isInkTool = style.tool.isPenInk || style.tool == DrawingTool.HIGHLIGHTER
        if (!isInkTool || toolKind == ToolKind.ERASER || event.actionMasked == MotionEvent.ACTION_HOVER_EXIT) {
            excerptOverlay.setNibPreview(null)
            return
        }
        val pt = viewportTransform.viewToPdfPoint(event.x, event.y)
        if (!PdfRect(0f, 0f, pageWidthPt, pageHeightPt).contains(pt)) {
            excerptOverlay.setNibPreview(null)
            return
        }
        val isPremium = style.tool == DrawingTool.PREMIUM_PEN
        // The nib is shown as it writes with medium pressure.
        val longAxis = if (isPremium) PremiumNib.LONG_AXIS * PREVIEW_PRESSURE_SCALE else 1f
        val shortAxis = if (isPremium) PremiumNib.SHORT_AXIS * PREVIEW_PRESSURE_SCALE else 1f
        excerptOverlay.setNibPreview(
            NibPreview(
                xPt = pt.xPt,
                yPt = pt.yPt,
                longAxisPt = longAxis * style.sizePt,
                shortAxisPt = shortAxis * style.sizePt,
                angleRadians = if (isPremium) currentNibAngle() else 0f,
                colorArgb = style.colorArgb,
            ),
        )
    }

    private fun currentNibAngle(): Float =
        PremiumPenInput.nibAngle(FocusPenPosture.rotationRadians, premiumPenSettings)

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val actionIndex = resolveActivePointerIndex(event)
        val packet = event.toPointerPacket(pointerIndex = actionIndex)
        val isStylusPacket = packet.toolType == ToolKind.STYLUS || packet.toolType == ToolKind.ERASER

        val canceledLift = isCanceledLift(event, packet.action)

        if (isStylusPacket) {
            // Deliver every digitizer report as it arrives instead of once per frame.
            if (packet.action == PointerAction.DOWN) requestUnbufferedDispatch(event)
            recordPenDiagnostics(event, actionIndex, packet.action, canceledLift)
            emitTelemetry(event, packet)
            onStylusPacketObserved?.invoke(packet)
            if (packet.action == PointerAction.DOWN || packet.action == PointerAction.POINTER_DOWN) {
                removeCallbacks(flushPendingEditsRunnable)
                strokeStyleProvider?.invoke()?.let { fresh ->
                    // A tool that changed since the last contact was switched with a pen button.
                    if (gestureTool == null && fresh.tool != activeStrokeStyle.tool) performToolSwitchHaptic()
                    setStrokeStyle(fresh)
                }
                excerptOverlay.setNibPreview(null)
            }
        }

        return when (val decision = disambiguator.classify(packet)) {
            is DisambiguationDecision.RouteStylus -> {
                notifyEngagement(disambiguator.isStylusEngaged(event.eventTime))
                if (decision.cancelInFlightFingerGesture) {
                    cancelFingerInteractions()
                }
                parent?.requestDisallowInterceptTouchEvent(true)
                handleStylusTouch(event, actionIndex, packet.toolType, canceledLift)
                scheduleStylusRelease()
                if (packet.action == PointerAction.UP || packet.action == PointerAction.CANCEL) schedulePendingFlush()
                true
            }
            is DisambiguationDecision.RejectPalm -> {
                // Consume rejected palm events without triggering ink or pager movement.
                if (PenDiagnostics.isEnabled) PenDiagnostics.accumulator.onPalmRejected(decision.reason)
                cancelFingerInteractions()
                notifyEngagement(disambiguator.isStylusEngaged(event.eventTime))
                parent?.requestDisallowInterceptTouchEvent(true)
                true
            }
            DisambiguationDecision.RouteFinger -> {
                notifyEngagement(false)
                handleFingerTouch(event, packet, canceledLift)
            }
        }
    }

    /** `FLAG_CANCELED` (Android 13+): the system took this lift back, so the gesture did not end. */
    private fun isCanceledLift(event: MotionEvent, action: PointerAction): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            PenInputRouting.isCanceledLift(action, event.flags and MotionEvent.FLAG_CANCELED != 0)

    private fun notifyEngagement(engaged: Boolean) {
        if (lastEngagement == engaged) return
        lastEngagement = engaged
        onStylusEngagementChanged?.invoke(engaged)
    }

    private fun performHaptic() {
        performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
    }

    private fun performToolSwitchHaptic() = performHaptic()

    /** Reports finished strokes after a pause, so that writing is not interrupted by saving. */
    private fun schedulePendingFlush() {
        removeCallbacks(flushPendingEditsRunnable)
        if (pendingAdded.isNotEmpty()) postDelayed(flushPendingEditsRunnable, PENDING_FLUSH_MS)
    }

    /** Reports strokes that still wait for a pause in writing. Call before the view goes away. */
    fun flushPendingEdits() {
        removeCallbacks(flushPendingEditsRunnable)
        if (pendingAdded.isEmpty()) return
        val added = pendingAdded.toList()
        pendingAdded.clear()
        onStrokesEdited?.invoke(emptyList(), added)
    }

    /** Edits that must keep their order behind the strokes still waiting. */
    private fun reportEdit(removed: List<VectorStrokeRecord>, added: List<VectorStrokeRecord>) {
        flushPendingEdits()
        onStrokesEdited?.invoke(removed, added)
    }

    private fun recordPenDiagnostics(event: MotionEvent, index: Int, action: PointerAction, canceledLift: Boolean) {
        if (!PenDiagnostics.isEnabled) return
        val accumulator = PenDiagnostics.accumulator
        val inContact = action == PointerAction.DOWN || action == PointerAction.MOVE
        var previous = if (action == PointerAction.MOVE) lastPenSampleMs else Long.MIN_VALUE
        var maxGap = 0L
        val history = event.historySize
        for (step in 0..history) {
            val time = if (step < history) event.getHistoricalEventTime(step) else event.eventTime
            if (previous != Long.MIN_VALUE && time - previous > maxGap) maxGap = time - previous
            previous = time
            if (inContact) {
                accumulator.onPressureSample(
                    if (step < history) event.getHistoricalPressure(index, step) else event.getPressure(index),
                )
            }
        }
        lastPenSampleMs = previous
        accumulator.onPenEvent(history + 1, maxGap, SystemClock.uptimeMillis() - event.eventTime)
        if (canceledLift) accumulator.onCanceled()
    }

    override fun onStrokesFinished(strokes: Map<InProgressStrokeId, Stroke>) {
        if (strokes.isEmpty()) return
        val idsToRemove = HashSet<InProgressStrokeId>(strokes.size)
        var nextZ = (currentStrokes.maxOfOrNull { it.zIndex } ?: 0L) + 1L

        for ((inProgressId, inkStroke) in strokes) {
            val drawnStyle = activeStrokeStyles.remove(inProgressId) ?: activeStrokeStyle
            val isShape = drawnStyle.tool == DrawingTool.SHAPE
            val isHeld = snapOnFinish.remove(inProgressId)
            val style = if (isShape) drawnStyle.copy(tool = DrawingTool.PEN) else drawnStyle
            val drawn = runCatching {
                InkStrokeMapper.toDomainRecord(
                    inkStroke = inkStroke,
                    documentId = documentId,
                    pageIndex = pageIndex,
                    style = style,
                    zIndex = nextZ++,
                    strokeId = UUID.randomUUID().toString(),
                )
            }.getOrNull()

            val capture = activeCaptures.remove(inProgressId)
            val isStraight = capture?.straightLine == true && drawn != null
            val shape = if (!isStraight && (isShape || isHeld) && drawn != null) ShapeRecognizer.recognize(drawn.samples) else null
            // A held stroke already buzzed when the hold fired.
            if (shape != null && !isHeld) performHaptic()
            val record = when {
                isStraight -> StrokeEditing.withSamples(drawn!!, StraightStroke.from(drawn.samples), drawn.strokeId)
                shape != null && drawn != null -> StrokeEditing.withSamples(drawn, shape.samples, drawn.strokeId)
                else -> drawn
            }
            if (record != null && shape == null && !isStraight && tryScribbleErase(record)) {
                idsToRemove.add(inProgressId)
                continue
            }
            val pieces = if (record != null && capture != null && capture.lineStyle != LineStyle.SOLID) {
                StrokeDashing.split(record.samples, record.style.sizePt, capture.lineStyle)
            } else {
                null
            }
            if (record != null && pieces != null && pieces.size > 1) {
                // One edit for every dash: they are stored together and undone together.
                pieces.forEachIndexed { index, piece ->
                    val dash = StrokeEditing.withSamples(record, piece, UUID.randomUUID().toString())
                        .copy(zIndex = if (index == 0) record.zIndex else nextZ++)
                    val dashStroke = runCatching { InkStrokeMapper.toInkStroke(dash, tone) }.getOrNull()
                    currentStrokes.add(dash)
                    dryStrokesLayer.appendStrokeImmediate(dash, dashStroke)
                    pendingAdded.add(dash)
                }
            } else if (record != null) {
                val dryStroke = if (shape != null || isStraight) {
                    runCatching { InkStrokeMapper.toInkStroke(record, tone) }.getOrNull()
                } else {
                    inkStroke
                }
                currentStrokes.add(record)
                dryStrokesLayer.appendStrokeImmediate(record, dryStroke)
                // Saving, thumbnails and recomposition wait for a pause in writing.
                pendingAdded.add(record)
            }
            idsToRemove.add(inProgressId)
        }

        if (pendingAdded.isNotEmpty()) {
            if (disambiguator.isStylusDown) removeCallbacks(flushPendingEditsRunnable) else schedulePendingFlush()
        }
        // Remove wet ink strokes on the next post-commit draw frame so ink never blinks at 120Hz.
        postOnAnimation {
            inProgressStrokesView?.removeFinishedStrokes(idsToRemove)
        }
    }

    /**
     * Scribble-to-erase: when a finished pen stroke is a dense zig-zag over existing ink, drop it
     * and erase the covered strokes as one undoable edit. Returns true when [scribble] was consumed.
     */
    private fun tryScribbleErase(scribble: VectorStrokeRecord): Boolean {
        if (!isScribbleToEraseEnabled) return false
        val tool = scribble.style.tool
        if (tool != DrawingTool.PEN && tool != DrawingTool.PREMIUM_PEN && tool != DrawingTool.FOUNTAIN_PEN) return false
        if (currentStrokes.isEmpty()) return false

        // Same RectF.intersects bbox broad phase as the eraser and lasso.
        val bbox = scribble.boundingBoxPt
        eraserQueryRectF.set(bbox.leftPt, bbox.topPt, bbox.rightPt, bbox.bottomPt)
        val candidates = ArrayList<VectorStrokeRecord>()
        for (stroke in currentStrokes) {
            val b = stroke.boundingBoxPt
            strokeBboxRectF.set(b.leftPt, b.topPt, b.rightPt, b.bottomPt)
            if (RectF.intersects(eraserQueryRectF, strokeBboxRectF)) candidates.add(stroke)
        }
        if (candidates.isEmpty()) return false

        val coveredIds = ScribbleEraseDetector.findStrokesToErase(scribble.samples, candidates).toSet()
        if (coveredIds.isEmpty()) return false

        val removed = ArrayList<VectorStrokeRecord>(coveredIds.size)
        val iterator = currentStrokes.iterator()
        while (iterator.hasNext()) {
            val stroke = iterator.next()
            if (stroke.strokeId in coveredIds) {
                removed.add(stroke)
                iterator.remove()
            }
        }
        dryStrokesLayer.removeStrokesByIds(coveredIds)
        performHaptic()
        reportEdit(removed, emptyList())
        return true
    }

    private fun handleStylusTouch(event: MotionEvent, actionIndex: Int, toolKind: ToolKind, canceledLift: Boolean) {
        // A canceled lift ends the gesture like ACTION_CANCEL: nothing is committed.
        val action = if (canceledLift) MotionEvent.ACTION_CANCEL else event.actionMasked
        effectiveAction = action
        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN) {
            val contact = viewportTransform.viewToPdfPoint(event.getX(actionIndex), event.getY(actionIndex))
            if (!PdfRect(0f, 0f, pageWidthPt, pageHeightPt).contains(contact)) return
            val tool = if (toolKind == ToolKind.ERASER) DrawingTool.ERASER else activeStrokeStyle.tool
            if (paper != null && !tool.worksOnPaper) return
            gestureTool = tool
        }
        val effectiveTool = gestureTool ?: return
        val pointerId = event.getPointerId(actionIndex)
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP || action == MotionEvent.ACTION_CANCEL) {
            gestureTool = null
        }

        if (effectiveTool in PEN_INK_TOOLS) {
            if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN) stabilizer.reset()
            val strength = penCapture.stabilization
            stabilization = if (strength > 0f) PenStabilization(stabilizer, strength, isLift = action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP || action == MotionEvent.ACTION_CANCEL) else null
        }
        val smoothing = stabilization
        when (effectiveTool) {
            DrawingTool.PEN -> when {
                !isPressureWidthEnabled -> writeResolved(constantPressureCopyOf(event, CONSTANT_PRESSURE, smoothing), pointerId)
                smoothing != null -> writeResolved(stabilizedCopyOf(event, smoothing), pointerId)
                else -> handleWetInkTouch(event, pointerId)
            }
            DrawingTool.HIGHLIGHTER, DrawingTool.SHAPE, DrawingTool.MASK ->
                handleWetInkTouch(event, pointerId)
            DrawingTool.PREMIUM_PEN -> handlePremiumInkTouch(event, pointerId)
            DrawingTool.FOUNTAIN_PEN -> handleFountainInkTouch(event, pointerId)
            DrawingTool.ERASER -> handleEraserTouch(event, actionIndex)
            DrawingTool.EXCERPT_SELECT -> handleExcerptMarqueeTouch(event, actionIndex)
            DrawingTool.TEXT_SELECT -> handleTextSelectTouch(event, actionIndex)
            DrawingTool.LASSO -> handleLassoTouch(event, actionIndex)
            DrawingTool.TEXT_BOX -> handleTextBoxTouch(event, actionIndex)
        }
    }

    /** Set for the gesture in progress by [handleStylusTouch]; null when the pen is not smoothed. */
    private var stabilization: PenStabilization? = null

    private fun handlePremiumInkTouch(event: MotionEvent, pointerId: Int) {
        val nibAngle = currentNibAngle()
        val isStart = effectiveAction == MotionEvent.ACTION_DOWN || effectiveAction == MotionEvent.ACTION_POINTER_DOWN
        val resolved = premiumCopyOf(event, premiumPenSettings, if (isStart) nibAngle else lastNibAngle, nibAngle, PenCalibration.fullPressure, stabilization)
        lastNibAngle = nibAngle
        writeResolved(resolved, pointerId)
    }

    private fun handleFountainInkTouch(event: MotionEvent, pointerId: Int) {
        if (effectiveAction == MotionEvent.ACTION_DOWN || effectiveAction == MotionEvent.ACTION_POINTER_DOWN) {
            fountainPenInput.reset()
        }
        writeResolved(fountainCopyOf(event, fountainPenInput, fountainPenSettings, resources.displayMetrics.density, PenCalibration.fullPressure, stabilization), pointerId)
    }

    private fun writeResolved(resolved: MotionEvent, pointerId: Int) {
        try {
            // Predicting from resolved events keeps the predicted tip in the same shape.
            handleWetInkTouch(resolved, pointerId)
        } finally {
            resolved.recycle()
        }
    }

    private fun handleWetInkTouch(event: MotionEvent, pointerId: Int) {
        val wetView = inProgressStrokesView ?: return
        motionEventPredictor?.record(event)

        when (effectiveAction) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                if (wetView.parent == null) return
                val styleSnapshot = activeStrokeStyle
                contactStartPt = viewportTransform.viewToPdfPoint(event.x, event.y)
                val brush = InkStrokeMapper.toBrush(styleSnapshot, tone)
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
                if (styleSnapshot.tool in PEN_INK_TOOLS) activeCaptures[strokeId] = penCapture
                startHoldTracking(styleSnapshot.tool, event)
            }
            MotionEvent.ACTION_MOVE -> {
                val strokeId = activeWetStrokeId ?: return
                if (pointerId != activeWetPointerId && event.findPointerIndex(activeWetPointerId) == -1) return
                val predicted = motionEventPredictor?.predict()
                if (PenDiagnostics.isEnabled && motionEventPredictor != null) {
                    PenDiagnostics.accumulator.onPrediction(predicted?.let { it.eventTime - event.eventTime })
                }
                try {
                    wetView.addToStroke(event, activeWetPointerId, strokeId, predicted)
                } finally {
                    predicted?.recycle()
                }
                trackHold(event)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val strokeId = activeWetStrokeId ?: return
                if (pointerId == activeWetPointerId) {
                    stopHoldTracking()
                    val start = contactStartPt
                    val index = event.findPointerIndex(pointerId)
                    val end = viewportTransform.viewToPdfPoint(event.getX(index), event.getY(index))
                    val isTapOnMask = activeStrokeStyles[strokeId]?.tool == DrawingTool.MASK &&
                        start != null && isTap(start, end) && toggleMaskAt(end)
                    if (isTapOnMask) {
                        activeStrokeStyles.remove(strokeId)
                        activeCaptures.remove(strokeId)
                        wetView.cancelStroke(strokeId, event)
                    } else {
                        wetView.finishStroke(event, pointerId, strokeId)
                    }
                    activeWetStrokeId = null
                    activeWetPointerId = MotionEvent.INVALID_POINTER_ID
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                stopHoldTracking()
                activeWetStrokeId?.let {
                    snapOnFinish.remove(it)
                    activeStrokeStyles.remove(it)
                    activeCaptures.remove(it)
                    wetView.cancelStroke(it, event)
                }
                activeWetStrokeId = null
                activeWetPointerId = MotionEvent.INVALID_POINTER_ID
            }
        }
    }

    private fun startHoldTracking(tool: DrawingTool, event: MotionEvent) {
        stopHoldTracking()
        isHoldTracked = isHoldToSnapEnabled && tool in HOLD_TO_SNAP_TOOLS
        if (!isHoldTracked) return
        holdDetector.reset()
        feedHold(event.x, event.y, event.eventTime)
    }

    private fun trackHold(event: MotionEvent) {
        if (!isHoldTracked || holdDetector.shouldSnap) return
        feedHold(event.x, event.y, event.eventTime)
        // A pen held perfectly still may send no more events: look again once the hold would be long enough.
        removeCallbacks(holdCheck)
        if (!holdDetector.shouldSnap) postDelayed(holdCheck, HoldToSnapDetector.HOLD_MS + 30L)
    }

    private fun feedHold(xPx: Float, yPx: Float, timeMs: Long) {
        val pt = viewportTransform.viewToPdfPoint(xPx, yPx)
        lastHoldXPt = pt.xPt
        lastHoldYPt = pt.yPt
        if (holdDetector.onSample(pt.xPt, pt.yPt, timeMs)) {
            activeWetStrokeId?.let { snapOnFinish.add(it) }
            performHaptic()
        }
    }

    private fun checkHold(nowMs: Long) {
        if (!isHoldTracked || activeWetStrokeId == null || holdDetector.shouldSnap) return
        if (holdDetector.onSample(lastHoldXPt, lastHoldYPt, nowMs)) {
            activeWetStrokeId?.let { snapOnFinish.add(it) }
            performHaptic()
        }
    }

    private fun stopHoldTracking() {
        isHoldTracked = false
        removeCallbacks(holdCheck)
    }

    private fun handleEraserTouch(event: MotionEvent, actionIndex: Int) {
        val pt = viewportTransform.viewToPdfPoint(event.getX(actionIndex), event.getY(actionIndex))
        when (effectiveAction) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                lastEraserPdfPoint = pt
                erasedDuringCurrentDrag.clear()
                fragmentsOfCurrentDrag.clear()
                excerptOverlay.setEraserCursor(pt.xPt to pt.yPt, eraserRadiusPt)
                eraseAlongSegment(pt, pt)
            }
            MotionEvent.ACTION_MOVE -> {
                val prev = lastEraserPdfPoint ?: pt
                excerptOverlay.setEraserCursor(pt.xPt to pt.yPt, eraserRadiusPt)
                eraseAlongSegment(prev, pt)
                lastEraserPdfPoint = pt
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_CANCEL -> {
                excerptOverlay.setEraserCursor(null, eraserRadiusPt)
                lastEraserPdfPoint = null
                if (erasedDuringCurrentDrag.isNotEmpty()) {
                    val removed = erasedDuringCurrentDrag.values.toList()
                    val fragments = fragmentsOfCurrentDrag.values.toList()
                    erasedDuringCurrentDrag.clear()
                    fragmentsOfCurrentDrag.clear()
                    reportEdit(removed, fragments)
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
        if (isPartialEraser) {
            erasePartially(broadPhaseCandidates, startPt, endPt)
            return
        }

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

    private fun erasePartially(candidates: List<VectorStrokeRecord>, startPt: PdfPoint, endPt: PdfPoint) {
        var changed = false
        for (stroke in candidates) {
            val runs = PartialEraser.erase(stroke, startPt, endPt, eraserRadiusPt) ?: continue
            changed = true
            val pieces = runs.map { StrokeEditing.withSamples(stroke, it, UUID.randomUUID().toString()) }
            // A fragment cut again was never reported upstream, so only originals count as erased.
            if (fragmentsOfCurrentDrag.remove(stroke.strokeId) == null) {
                erasedDuringCurrentDrag[stroke.strokeId] = stroke
            }
            val index = currentStrokes.indexOf(stroke)
            currentStrokes.removeAt(index)
            currentStrokes.addAll(index, pieces)
            pieces.forEach { fragmentsOfCurrentDrag[it.strokeId] = it }
        }
        if (changed) dryStrokesLayer.setStrokes(currentStrokes)
    }

    private fun handleTextSelectTouch(event: MotionEvent, actionIndex: Int) {
        val pt = viewportTransform.viewToPdfPoint(event.getX(actionIndex), event.getY(actionIndex))
        when (effectiveAction) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                contactStartPt = pt
                excerptOverlay.setTextSelection(emptyList())
                onSelectionAnchorChanged?.invoke(null)
            }
            MotionEvent.ACTION_MOVE -> {
                val selection = contactStartPt?.let { textSelectionProvider?.invoke(it, pt) }
                excerptOverlay.setTextSelection(selection?.lineRects.orEmpty())
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val selection = contactStartPt?.let { textSelectionProvider?.invoke(it, pt) }
                contactStartPt = null
                excerptOverlay.setTextSelection(selection?.lineRects.orEmpty())
                onTextSelected?.invoke(selection)
            }
            MotionEvent.ACTION_CANCEL -> {
                contactStartPt = null
                onTextSelected?.invoke(null)
            }
        }
    }

    private fun handleLassoTouch(event: MotionEvent, actionIndex: Int) {
        val pt = viewportTransform.viewToPdfPoint(event.getX(actionIndex), event.getY(actionIndex))
        when (effectiveAction) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                contactStartPt = pt
                isDraggingSelection = selectedStrokesBounds()?.contains(pt) == true
                onSelectionAnchorChanged?.invoke(null)
                if (!isDraggingSelection) {
                    excerptOverlay.setSelectionRect(null)
                    lassoPoints.clear()
                    lassoPoints.add(pt)
                }
            }
            MotionEvent.ACTION_MOVE -> if (isDraggingSelection) {
                val start = contactStartPt ?: return
                val dx = pt.xPt - start.xPt
                val dy = pt.yPt - start.yPt
                dryStrokesLayer.setDrag(selectedStrokeIds, dx, dy)
                excerptOverlay.setSelectionRect(
                    selectedStrokesBounds()?.let {
                        PdfRect(it.leftPt + dx, it.topPt + dy, it.rightPt + dx, it.bottomPt + dy)
                    },
                )
            } else {
                for (h in 0 until event.historySize) {
                    lassoPoints.add(
                        viewportTransform.viewToPdfPoint(
                            event.getHistoricalX(actionIndex, h),
                            event.getHistoricalY(actionIndex, h),
                        ),
                    )
                }
                lassoPoints.add(pt)
                excerptOverlay.setLassoPath(lassoPoints)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> finishLasso(pt)
            MotionEvent.ACTION_CANCEL -> {
                isDraggingSelection = false
                dryStrokesLayer.setDrag(emptySet(), 0f, 0f)
                excerptOverlay.setLassoPath(emptyList())
                excerptOverlay.setSelectionRect(selectedStrokesBounds())
                publishSelectionAnchor()
            }
        }
    }

    private fun finishLasso(pt: PdfPoint) {
        val start = contactStartPt
        contactStartPt = null
        excerptOverlay.setLassoPath(emptyList())
        if (!isDraggingSelection) {
            selectedStrokeIds = LassoSelector.select(currentStrokes, lassoPoints).map { it.strokeId }.toSet()
            lassoPoints.clear()
            performHaptic()
            excerptOverlay.setSelectionRect(selectedStrokesBounds())
            onLassoSelected?.invoke(selectedStrokeIds)
            return
        }
        isDraggingSelection = false
        dryStrokesLayer.setDrag(emptySet(), 0f, 0f)
        if (start == null || isTap(start, pt)) {
            excerptOverlay.setSelectionRect(selectedStrokesBounds())
            publishSelectionAnchor()
            return
        }
        val before = currentStrokes.filter { it.strokeId in selectedStrokeIds }
        val after = before.map { StrokeEditing.translate(it, pt.xPt - start.xPt, pt.yPt - start.yPt) }
        val movedById = after.associateBy { it.strokeId }
        // Show the result right away instead of flashing the old position until recomposition.
        currentStrokes = currentStrokes.map { movedById[it.strokeId] ?: it }.toMutableList()
        dryStrokesLayer.setStrokes(currentStrokes)
        reportEdit(before, after)
    }

    private fun handleTextBoxTouch(event: MotionEvent, actionIndex: Int) {
        val pt = viewportTransform.viewToPdfPoint(event.getX(actionIndex), event.getY(actionIndex))
        when (effectiveAction) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                contactStartPt = pt
                draggedTextBox = textBoxLayer.hitTest(pt)
            }
            MotionEvent.ACTION_MOVE -> {
                val start = contactStartPt ?: return
                draggedTextBox?.let { textBoxLayer.setDrag(it.textBoxId, pt.xPt - start.xPt, pt.yPt - start.yPt) }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val start = contactStartPt ?: return
                val box = draggedTextBox
                contactStartPt = null
                draggedTextBox = null
                textBoxLayer.setDrag(null, 0f, 0f)
                if (isTap(start, pt)) {
                    onTextBoxTapped?.invoke(box, pt)
                } else if (box != null) {
                    onTextBoxMoved?.invoke(
                        box,
                        box.copy(
                            leftPt = (box.leftPt + pt.xPt - start.xPt).coerceIn(0f, pageWidthPt - EDGE_MARGIN_PT),
                            topPt = (box.topPt + pt.yPt - start.yPt).coerceIn(0f, pageHeightPt - EDGE_MARGIN_PT),
                        ),
                    )
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                contactStartPt = null
                draggedTextBox = null
                textBoxLayer.setDrag(null, 0f, 0f)
            }
        }
    }

    /** Finger taps never draw, but they edit text boxes and peek below masking tape. */
    private fun handleTap(pt: PdfPoint) {
        onTapeAnswerRequested?.invoke(null)
        if (activeStrokeStyle.tool == DrawingTool.TEXT_BOX && paper == null) {
            onTextBoxTapped?.invoke(textBoxLayer.hitTest(pt), pt)
        } else if (!toggleMaskAt(pt) && (selectedTextRects.isNotEmpty() || selectedStrokeIds.isNotEmpty())) {
            onTextSelected?.invoke(null)
            onLassoSelected?.invoke(emptySet())
        }
    }

    /** Tapes whose cover is lifted; the others hide what is below them. */
    fun setRevealedTapes(ids: Set<String>) {
        if (revealedMaskIds == ids) return
        revealedMaskIds = ids
        dryStrokesLayer.setRevealedMasks(ids)
    }

    private fun toggleMaskAt(pt: PdfPoint): Boolean {
        val masks = currentStrokes.filter { it.style.tool == DrawingTool.MASK }
        val hit = StrokeSpatialHitTester.findStrokesHitByEraserSegment(masks, pt, pt, eraserRadiusPt = 1f)
            .hitStrokeIds.lastOrNull() ?: return false
        if (hit !in revealedMaskIds && isTapeAnswerPopupEnabled) {
            val tape = masks.first { it.strokeId == hit }.boundingBoxPt
            val answer = coveredTextProvider?.invoke(tape)
            if (answer != null) {
                val box = viewportTransform.pdfToViewRect(tape)
                onTapeAnswerRequested?.invoke(
                    TapeAnswerRequest(hit, answer, RectF(box[0], box[1], box[2], box[3])),
                )
                return true
            }
        }
        // The session owns the state so the study control can count and reset it; the local copy
        // only makes the tap visible before the next recomposition.
        setRevealedTapes(if (hit in revealedMaskIds) revealedMaskIds - hit else revealedMaskIds + hit)
        onTapeToggled?.invoke(hit)
        return true
    }

    private fun isTap(a: PdfPoint, b: PdfPoint): Boolean = hypot(b.xPt - a.xPt, b.yPt - a.yPt) < TAP_SLOP_PT

    private fun handleExcerptMarqueeTouch(event: MotionEvent, actionIndex: Int) {
        val pt = viewportTransform.viewToPdfPoint(event.getX(actionIndex), event.getY(actionIndex))
        when (effectiveAction) {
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
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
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

    private fun handleFingerTouch(event: MotionEvent, packet: PointerPacket, canceledLift: Boolean): Boolean {
        if (isBehindNote) {
            parent?.requestDisallowInterceptTouchEvent(true)
            scaleGestureDetector.onTouchEvent(event)
            if (event.pointerCount >= 2) {
                zoomAnimator?.cancel()
                panWithFingerCentroid(event)
            } else {
                isFingerCentroidValid = false
            }
            return true
        }

        // Disallow pager swipe during multi-touch (pinch-zoom / multi-finger tap) or zoomed pan.
        if (event.pointerCount >= 2 || viewportTransform.canPan) {
            parent?.requestDisallowInterceptTouchEvent(true)
        } else if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            parent?.requestDisallowInterceptTouchEvent(false)
        }

        // A lift the system took back is no tap and no chord: drop the taps in the making.
        if (canceledLift) multiFingerTapDetector.cancel()
        val tapAction = if (canceledLift) {
            null
        } else {
            multiFingerTapDetector.onFingerPointerEvent(
                action = packet.action,
                pointerId = packet.pointerId,
                eventTimeMs = packet.eventTimeMs,
                xPx = packet.xPx,
                yPx = packet.yPx,
            )
        }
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
                flushPendingEdits()
                onUndoRequested?.invoke()
                return true
            }
            MultiFingerTapAction.REDO -> {
                flushPendingEdits()
                onRedoRequested?.invoke()
                return true
            }
            null -> Unit
        }

        if (event.pointerCount >= 2) zoomAnimator?.cancel()
        if (canceledLift) {
            // The detectors learn that the lift is void: no tap, no double tap, no fling.
            val cancel = MotionEvent.obtain(event)
            cancel.action = MotionEvent.ACTION_CANCEL
            tapGestureDetector.onTouchEvent(cancel)
            if (event.actionMasked == MotionEvent.ACTION_UP) scaleGestureDetector.onTouchEvent(cancel)
            cancel.recycle()
            if (event.actionMasked != MotionEvent.ACTION_UP) scaleGestureDetector.onTouchEvent(event)
        } else {
            scaleGestureDetector.onTouchEvent(event)
            tapGestureDetector.onTouchEvent(event)
        }
        panWithFingerCentroid(event)

        return true
    }

    /**
     * Pans by the movement of the finger centroid. Every pointer change re-anchors the centroid to
     * the fingers that remain, so lifting one finger after a pinch never jumps the page.
     */
    private fun panWithFingerCentroid(event: MotionEvent) {
        val liftedIndex = if (event.actionMasked == MotionEvent.ACTION_POINTER_UP) event.actionIndex else -1
        var sumX = 0f
        var sumY = 0f
        var count = 0
        for (i in 0 until event.pointerCount) {
            if (i == liftedIndex) continue
            sumX += event.getX(i)
            sumY += event.getY(i)
            count++
        }
        if (count == 0) return
        val x = sumX / count
        val y = sumY / count
        if (event.actionMasked == MotionEvent.ACTION_MOVE && isFingerCentroidValid && viewportTransform.canPan) {
            val updated = viewportTransform.panBy(x - lastFingerCentroidX, y - lastFingerCentroidY)
            if (updated != viewportTransform) {
                applyViewportTransformOnFrame(updated)
                onZoomStateChanged?.invoke(updated)
            }
        }
        lastFingerCentroidX = x
        lastFingerCentroidY = y
        isFingerCentroidValid = event.actionMasked != MotionEvent.ACTION_UP && event.actionMasked != MotionEvent.ACTION_CANCEL
    }

    private fun cancelFingerInteractions() {
        multiFingerTapDetector.cancel()
        isFingerCentroidValid = false
    }

    /**
     * Picks the pointer an event is about. MOVE and CANCEL always report index 0, which may be a
     * resting palm, so a stylus anywhere in the event takes precedence for those actions.
     */
    private fun resolveActivePointerIndex(event: MotionEvent): Int {
        val action = event.actionMasked
        if (action != MotionEvent.ACTION_POINTER_DOWN && action != MotionEvent.ACTION_POINTER_UP) {
            for (i in 0 until event.pointerCount) {
                val type = event.getToolType(i)
                if (type == MotionEvent.TOOL_TYPE_STYLUS || type == MotionEvent.TOOL_TYPE_ERASER) return i
            }
        }
        return event.actionIndex.coerceIn(0, (event.pointerCount - 1).coerceAtLeast(0))
    }

    /** No event marks the end of the palm cooldown, so re-enable finger paging with a timer. */
    private fun scheduleStylusRelease() {
        removeCallbacks(releaseStylusEngagement)
        if (disambiguator.isStylusDown) return
        val delay = if (disambiguator.isStylusHovering) {
            StylusDisambiguator.HOVER_TIMEOUT_MS
        } else {
            StylusDisambiguator.DEFAULT_PALM_COOLDOWN_MS
        }
        postDelayed(releaseStylusEngagement, delay + 20L)
    }

    private fun publishStylusEngagement() {
        notifyEngagement(disambiguator.isStylusEngaged(SystemClock.uptimeMillis()))
    }

    /** Only while the pen test panel is open, and at most about ten times a second. */
    private fun emitTelemetry(event: MotionEvent, packet: PointerPacket) {
        if (!PenDiagnostics.isEnabled) return
        val callback = onTelemetryUpdated ?: return
        if (event.eventTime - lastTelemetryMs < TELEMETRY_INTERVAL_MS && event.buttonState == lastTelemetryButtons) return
        lastTelemetryMs = event.eventTime
        lastTelemetryButtons = event.buttonState
        val tiltRad = event.getAxisValue(MotionEvent.AXIS_TILT, 0)
        callback(
            StylusTelemetrySnapshot(
                lastToolType = packet.toolType,
                lastButtonStateMask = event.buttonState,
                lastKeyCode = null,
                lastPressure = event.pressure,
                lastTiltDegrees = Math.toDegrees(tiltRad.toDouble()).toFloat(),
                barrelRotationDegrees = FocusPenPosture.rotationRadians?.let { Math.toDegrees(it.toDouble()).toFloat() },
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

    /**
     * Keeps the wet ink layer at the full screen size whatever size the page has.
     *
     * Resizing `InProgressStrokesView` (androidx.ink 1.0.0) rebuilds its front-buffered renderer and
     * intermittently crashes the RenderThread (SIGSEGV in `DrawFrameTask::run`), for example when the
     * notes pane opens. The surplus area is transparent and masked.
     */
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        inProgressStrokesView?.measure(
            MeasureSpec.makeMeasureSpec(wetInkSize.x, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(wetInkSize.y, MeasureSpec.EXACTLY),
        )
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        inProgressStrokesView?.layout(0, 0, wetInkSize.x, wetInkSize.y)
    }

    private fun attachWetInkLayer() {
        val wetView = inProgressStrokesView ?: return
        if (wetView.parent != null) return
        val params = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        addView(wetView, indexOfChild(excerptOverlay), params)
    }

    /**
     * Takes the wet ink layer out while the device rotates. `InProgressStrokesView` otherwise swaps
     * its renderers in the middle of the rotation and may close one that is still drawing, which is
     * a native crash.
     */
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (newConfig.orientation == lastOrientation) return
        lastOrientation = newConfig.orientation
        val wetView = inProgressStrokesView ?: return
        wetView.cancelUnfinishedStrokes()
        activeWetStrokeId = null
        removeView(wetView)
        removeCallbacks(reattachWetInkLayer)
        postDelayed(reattachWetInkLayer, ROTATION_SETTLE_MS)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        attachWetInkLayer()
        lastEngagement = null
        inProgressStrokesView?.addFinishedStrokesListener(this)
    }

    override fun onDetachedFromWindow() {
        flushPendingEdits()
        inProgressStrokesView?.removeFinishedStrokesListener(this)
        removeCallbacks(releaseStylusEngagement)
        removeCallbacks(requestDetailTile)
        removeCallbacks(reattachWetInkLayer)
        zoomAnimator?.cancel()
        super.onDetachedFromWindow()
    }

    private companion object {
        const val DETAIL_SETTLE_MS = 140L
        const val PENDING_FLUSH_MS = 200L
        const val TELEMETRY_INTERVAL_MS = 100L
        const val ROTATION_SETTLE_MS = 500L
        const val TAP_SLOP_PT = 4f
        const val EDGE_MARGIN_PT = 12f
        const val SELECTION_MARGIN_PT = 6f
        const val DOUBLE_TAP_ZOOM = 2f
        const val PREVIEW_PRESSURE_SCALE = 0.6f
        const val DOUBLE_TAP_ZOOM_MS = 180L

        /** Pressure the standard pen records when pressure-sensitive width is off. */
        const val CONSTANT_PRESSURE = 0.5f

        /** Tools that straighten on hold; SHAPE always recognises and MASK is tape. */
        val PEN_INK_TOOLS = setOf(DrawingTool.PEN, DrawingTool.PREMIUM_PEN, DrawingTool.FOUNTAIN_PEN)

        val HOLD_TO_SNAP_TOOLS = setOf(
            DrawingTool.PEN, DrawingTool.PREMIUM_PEN, DrawingTool.FOUNTAIN_PEN, DrawingTool.HIGHLIGHTER,
        )
    }
}

/** False for tools that act on printed content and therefore do nothing on a sticky note. */
val DrawingTool.worksOnPaper: Boolean
    get() = when (this) {
        DrawingTool.EXCERPT_SELECT, DrawingTool.TEXT_SELECT, DrawingTool.TEXT_BOX, DrawingTool.MASK -> false
        else -> true
    }

/** Region of the page that needs a sharper bitmap at [scalePxPerPt] after zooming. */
/** A tape with a known answer was tapped; [anchorPx] is the tape in the page view's pixels. */
data class TapeAnswerRequest(val tapeId: String, val answer: String, val anchorPx: RectF)

data class DetailTileRequest(val rectPt: PdfRect, val scalePxPerPt: Float)
