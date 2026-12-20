package com.spotnote.ui.ink

import android.annotation.SuppressLint
import android.graphics.Color
import androidx.ink.brush.Brush
import androidx.ink.brush.BrushBehavior
import androidx.ink.brush.BrushBehavior.Source
import androidx.ink.brush.BrushBehavior.Target
import androidx.ink.brush.BrushFamily
import androidx.ink.brush.BrushTip
import androidx.ink.brush.ExperimentalInkCustomBrushApi
import androidx.ink.brush.InputToolType
import androidx.ink.brush.SelfOverlap
import androidx.ink.brush.StockBrushes
import androidx.ink.strokes.MutableStrokeInputBatch
import androidx.ink.strokes.Stroke
import androidx.ink.strokes.StrokeInput
import com.spotnote.core.domain.geometry.FountainNib
import com.spotnote.core.domain.geometry.PremiumNib
import com.spotnote.core.domain.model.DrawingTool
import com.spotnote.core.domain.model.PageTone
import com.spotnote.core.domain.model.StrokeSample
import com.spotnote.core.domain.model.StrokeStyle
import com.spotnote.core.domain.model.VectorStrokeRecord
import java.util.UUID
import kotlin.math.PI

/**
 * Android rendering boundary adapter converting pure-Kotlin `:core:domain` stroke records
 * to and from JNI-backed `androidx.ink` 1.0.0 objects.
 */
object InkStrokeMapper {

    private val premiumPen: BrushFamily by lazy { createPremiumPen() }
    private val fountainPen: BrushFamily by lazy { createFountainPen() }

    /**
     * Flat nib described by [PremiumNib]. Pressure and tilt scale it, and the orientation channel,
     * which carries the nib direction for this tool, turns it.
     *
     * Custom brushes are opt-in but still marked library-internal in ink 1.0.0. Compare the line
     * widths with [PremiumNib] on a device again before changing the ink version.
     */
    @SuppressLint("RestrictedApi")
    @OptIn(ExperimentalInkCustomBrushApi::class)
    private fun createPremiumPen(): BrushFamily {
        val fullTurn = (2 * PI).toFloat()
        return BrushFamily(
            tip = BrushTip(
                scaleX = PremiumNib.LONG_AXIS,
                scaleY = PremiumNib.SHORT_AXIS,
                cornerRounding = 1f,
                behaviors = listOf(
                    BrushBehavior(
                        Source.NORMALIZED_PRESSURE, Target.SIZE_MULTIPLIER,
                        sourceValueRangeStart = 0f, sourceValueRangeEnd = 1f,
                        targetModifierRangeStart = PremiumNib.MIN_PRESSURE_SCALE, targetModifierRangeEnd = 1f,
                    ),
                    BrushBehavior(
                        Source.TILT_IN_RADIANS, Target.SIZE_MULTIPLIER,
                        sourceValueRangeStart = PremiumNib.TILT_START_RADIANS,
                        sourceValueRangeEnd = PremiumNib.TILT_END_RADIANS,
                        targetModifierRangeStart = 1f, targetModifierRangeEnd = PremiumNib.MAX_TILT_SCALE,
                    ),
                    BrushBehavior(
                        Source.ORIENTATION_IN_RADIANS, Target.ROTATION_OFFSET_IN_RADIANS,
                        sourceValueRangeStart = 0f, sourceValueRangeEnd = fullTurn,
                        targetModifierRangeStart = 0f, targetModifierRangeEnd = fullTurn,
                    ),
                ),
            ),
        )
    }

    /**
     * Round nib described by [FountainNib]. The tilt channel carries the tip sharpness for this
     * tool and fades both tapers in. See [createPremiumPen] about the library restriction.
     */
    @SuppressLint("RestrictedApi")
    @OptIn(ExperimentalInkCustomBrushApi::class)
    private fun createFountainPen(): BrushFamily {
        fun taper(distance: Source, lengthInSizes: Float, floor: Float): BrushBehavior {
            val sharpness = BrushBehavior.SourceNode(Source.TILT_IN_RADIANS, 0f, FountainNib.FULL_SHARPNESS_TILT)
            val scale = BrushBehavior.InterpolationNode(
                BrushBehavior.Interpolation.LERP,
                paramInput = BrushBehavior.SourceNode(distance, 0f, lengthInSizes),
                startInput = BrushBehavior.ConstantNode(floor),
                endInput = BrushBehavior.ConstantNode(1f),
            )
            val faded = BrushBehavior.InterpolationNode(
                BrushBehavior.Interpolation.LERP,
                paramInput = sharpness,
                startInput = BrushBehavior.ConstantNode(1f),
                endInput = scale,
            )
            return BrushBehavior(listOf(BrushBehavior.TargetNode(Target.SIZE_MULTIPLIER, 0f, 1f, faded)))
        }
        return BrushFamily(
            tip = BrushTip(
                cornerRounding = 1f,
                behaviors = listOf(
                    BrushBehavior(
                        Source.NORMALIZED_PRESSURE, Target.SIZE_MULTIPLIER,
                        sourceValueRangeStart = 0f, sourceValueRangeEnd = 1f,
                        targetModifierRangeStart = FountainNib.MIN_PRESSURE_SCALE,
                        targetModifierRangeEnd = FountainNib.MAX_PRESSURE_SCALE,
                    ),
                    taper(Source.DISTANCE_TRAVELED_IN_MULTIPLES_OF_BRUSH_SIZE, FountainNib.START_TAPER_SIZES, FountainNib.START_TAPER_FLOOR),
                    taper(Source.DISTANCE_REMAINING_IN_MULTIPLES_OF_BRUSH_SIZE, FountainNib.END_TAPER_SIZES, FountainNib.END_TAPER_FLOOR),
                ),
            ),
        )
    }

    /** [tone] only changes the colour the brush draws with; [style] is what gets stored. */
    fun toBrush(style: StrokeStyle, tone: PageTone = PageTone.NONE): Brush {
        val family = when (style.tool) {
            DrawingTool.HIGHLIGHTER -> StockBrushes.highlighter(SelfOverlap.DISCARD)
            DrawingTool.PEN, DrawingTool.SHAPE -> StockBrushes.pressurePen()
            DrawingTool.PREMIUM_PEN -> premiumPen
            DrawingTool.FOUNTAIN_PEN -> fountainPen
            else -> StockBrushes.marker()
        }
        val effectiveAlpha = (style.opacity * 255f).toInt().coerceIn(20, 255)
        val shown = tone.ink(style.colorArgb)
        val argb = Color.argb(effectiveAlpha, Color.red(shown), Color.green(shown), Color.blue(shown))
        return Brush.createWithColorIntArgb(
            family = family,
            colorIntArgb = argb,
            size = style.sizePt.coerceAtLeast(0.5f),
            // In PDF points: fine enough to keep outlines smooth at the maximum zoom.
            epsilon = 0.03f,
        )
    }

    /**
     * Converts a finished `androidx.ink.strokes.Stroke` (already recorded in canonical PDF points
     * via `motionEventToWorldTransform`) into a persistable [VectorStrokeRecord].
     */
    fun toDomainRecord(
        inkStroke: Stroke,
        documentId: String,
        pageIndex: Int,
        style: StrokeStyle,
        zIndex: Long,
        strokeId: String = UUID.randomUUID().toString(),
        createdAtEpochMs: Long = System.currentTimeMillis(),
    ): VectorStrokeRecord {
        val inputs = inkStroke.inputs
        val samples = ArrayList<StrokeSample>(inputs.size)
        val reusable = StrokeInput()
        for (i in 0 until inputs.size) {
            inputs.populate(i, reusable)
            samples.add(
                StrokeSample(
                    xPt = reusable.x,
                    yPt = reusable.y,
                    pressure = if (reusable.hasPressure) reusable.pressure.coerceIn(0f, 1f) else 0.5f,
                    tiltRadians = if (reusable.hasTilt) reusable.tiltRadians else 0f,
                    orientationRadians = if (reusable.hasOrientation) reusable.orientationRadians else 0f,
                    elapsedMillis = reusable.elapsedTimeMillis.coerceAtLeast(0L),
                ),
            )
        }
        require(samples.isNotEmpty()) { "Finished ink stroke contained zero samples" }
        return VectorStrokeRecord(
            strokeId = strokeId,
            documentId = documentId,
            pageIndex = pageIndex,
            style = style,
            boundingBoxPt = VectorStrokeRecord.computeBoundingBox(samples, style.sizePt),
            samples = samples,
            createdAtEpochMs = createdAtEpochMs,
            zIndex = zIndex,
        )
    }

    /**
     * Reconstructs an `androidx.ink.strokes.Stroke` from a persisted [VectorStrokeRecord].
     * Enforces strictly non-decreasing `elapsedTimeMillis` required by `MutableStrokeInputBatch`.
     */
    fun toInkStroke(record: VectorStrokeRecord, tone: PageTone = PageTone.NONE): Stroke {
        val batch = MutableStrokeInputBatch()
        var lastElapsed = 0L
        for (sample in record.samples) {
            val safeElapsed = if (sample.elapsedMillis >= lastElapsed) sample.elapsedMillis else lastElapsed
            lastElapsed = safeElapsed
            batch.add(
                type = InputToolType.STYLUS,
                x = sample.xPt,
                y = sample.yPt,
                elapsedTimeMillis = safeElapsed,
                pressure = sample.pressure.coerceIn(0f, 1f),
                tiltRadians = sample.tiltRadians,
                orientationRadians = sample.orientationRadians,
            )
        }
        return Stroke(
            brush = toBrush(record.style, tone),
            inputs = batch,
        )
    }
}
