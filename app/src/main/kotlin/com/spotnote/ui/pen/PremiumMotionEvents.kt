package com.spotnote.ui.pen

import android.view.MotionEvent
import com.spotnote.core.domain.geometry.FountainNib
import com.spotnote.core.domain.input.FountainPenInput
import com.spotnote.core.domain.input.FountainPenSettings
import com.spotnote.core.domain.input.PremiumPenInput
import com.spotnote.core.domain.input.PremiumPenSettings
import com.spotnote.core.domain.input.StrokeStabilizer
import kotlin.math.PI

/**
 * Smooths the positions of a stroke while its events are copied. [isLift] marks the event that ends the
 * stroke: its last sample is kept where the pen really lifted.
 */
internal class PenStabilization(val stabilizer: StrokeStabilizer, val strength: Float, val isLift: Boolean) {
    fun apply(pointer: MotionEvent.PointerCoords, timeMs: Long, isLastSample: Boolean) {
        if (isLift && isLastSample) stabilizer.finish(pointer.x, pointer.y) else stabilizer.filter(pointer.x, pointer.y, timeMs, strength)
        pointer.x = stabilizer.x
        pointer.y = stabilizer.y
    }
}

/**
 * Copies [source] with the premium pen axes resolved: curve-corrected pressure, optional tilt, and
 * the nib direction in place of the pen's azimuth. The nib turns evenly from [fromNibAngle] to
 * [toNibAngle] over the batched samples. [calibratedFull] is the writer's measured full pressure.
 * The caller recycles the copy.
 */
internal fun premiumCopyOf(
    source: MotionEvent,
    settings: PremiumPenSettings,
    fromNibAngle: Float,
    toNibAngle: Float,
    calibratedFull: Float? = null,
    stabilization: PenStabilization? = null,
): MotionEvent {
    val lastStep = source.historySize
    return copyResolvingPen(source) { pointer, step, time ->
        stabilization?.apply(pointer, time, step == lastStep)
        val nibAngle = PremiumPenInput.lerpAngle(fromNibAngle, toNibAngle, (step + 1f) / (lastStep + 1f))
        pointer.pressure = PremiumPenInput.pressure(pointer.pressure, settings, calibratedFull)
        pointer.setAxisValue(
            MotionEvent.AXIS_TILT,
            PremiumPenInput.tilt(pointer.getAxisValue(MotionEvent.AXIS_TILT), settings),
        )
        pointer.orientation = toMotionEventOrientation(nibAngle)
    }
}

/**
 * Copies [source] with the fountain pen axes resolved: pressure with speed and sensitivity applied,
 * and the tip sharpness in place of the tilt. The caller recycles the copy.
 */
internal fun fountainCopyOf(
    source: MotionEvent,
    input: FountainPenInput,
    settings: FountainPenSettings,
    density: Float,
    calibratedFull: Float? = null,
    stabilization: PenStabilization? = null,
): MotionEvent = copyResolvingPen(source) { pointer, step, timeMs ->
    stabilization?.apply(pointer, timeMs, step == source.historySize)
    pointer.pressure = input.pressure(pointer.pressure, pointer.x / density, pointer.y / density, timeMs, settings, calibratedFull)
    pointer.setAxisValue(MotionEvent.AXIS_TILT, FountainNib.sharpnessToTilt(settings.tipSharpness))
    pointer.orientation = 0f
}

/** Copies [source] with every pen sample's pressure set to [pressure]. The caller recycles the copy. */
internal fun constantPressureCopyOf(source: MotionEvent, pressure: Float, stabilization: PenStabilization? = null): MotionEvent =
    copyResolvingPen(source) { pointer, step, time ->
        stabilization?.apply(pointer, time, step == source.historySize)
        pointer.pressure = pressure
    }

/** Copies [source] with only the positions of its pen samples smoothed. The caller recycles the copy. */
internal fun stabilizedCopyOf(source: MotionEvent, stabilization: PenStabilization): MotionEvent =
    copyResolvingPen(source) { pointer, step, time -> stabilization.apply(pointer, time, step == source.historySize) }

/**
 * Pointer arrays reused by every copy: `MotionEvent.obtain` and `addBatch` copy what they are given,
 * so nothing here outlives a call. Main thread only.
 */
private object PointerScratch {
    var properties: Array<MotionEvent.PointerProperties> = emptyArray()
    var coords: Array<MotionEvent.PointerCoords> = emptyArray()

    fun ensure(count: Int) {
        if (properties.size >= count) return
        properties = Array(count) { properties.getOrNull(it) ?: MotionEvent.PointerProperties() }
        coords = Array(count) { coords.getOrNull(it) ?: MotionEvent.PointerCoords() }
    }
}

/** Copies [source] after passing every pen sample, in order of time, through [resolve]. */
private inline fun copyResolvingPen(
    source: MotionEvent,
    resolve: (pointer: MotionEvent.PointerCoords, step: Int, timeMs: Long) -> Unit,
): MotionEvent {
    val pointerCount = source.pointerCount
    PointerScratch.ensure(pointerCount)
    val properties = PointerScratch.properties
    val coords = PointerScratch.coords
    for (index in 0 until pointerCount) source.getPointerProperties(index, properties[index])
    val lastStep = source.historySize

    var copy: MotionEvent? = null
    for (step in 0..lastStep) {
        val time = if (step < lastStep) source.getHistoricalEventTime(step) else source.eventTime
        for (index in 0 until pointerCount) {
            val pointer = coords[index]
            if (step < lastStep) source.getHistoricalPointerCoords(index, step, pointer) else source.getPointerCoords(index, pointer)
            val toolType = properties[index].toolType
            if (toolType == MotionEvent.TOOL_TYPE_STYLUS || toolType == MotionEvent.TOOL_TYPE_ERASER) {
                resolve(pointer, step, time)
            }
        }
        if (copy == null) {
            copy = MotionEvent.obtain(
                source.downTime, time, source.action, pointerCount, properties, coords,
                source.metaState, source.buttonState, source.xPrecision, source.yPrecision,
                source.deviceId, source.edgeFlags, source.source, source.flags,
            )
        } else {
            copy.addBatch(time, coords, source.metaState)
        }
    }
    return copy!!
}

/** `MotionEvent` measures orientation from straight up in -PI..PI, ink from the positive x axis. */
private fun toMotionEventOrientation(inkRadians: Float): Float {
    val pi = PI.toFloat()
    val shifted = inkRadians - pi / 2
    return if (shifted > pi) shifted - 2 * pi else shifted
}
