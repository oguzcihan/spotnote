package com.spotnote.core.domain.input

import kotlin.math.ceil

/**
 * Fixed-size histogram of pen pressures (0..1). Adding a sample never allocates, so it can follow
 * every pen sample while diagnostics or calibration run.
 */
class PressureHistogram(private val buckets: Int = DEFAULT_BUCKETS) {

    private val counts = IntArray(buckets + 1)

    var total: Int = 0
        private set

    var max: Float = 0f
        private set

    fun add(pressure: Float) {
        if (!pressure.isFinite() || pressure < 0f) return
        val clamped = pressure.coerceAtMost(1f)
        counts[(clamped * buckets).toInt()]++
        total++
        if (clamped > max) max = clamped
    }

    /** Pressure below which a share [fraction] (0..1) of the samples lies; 0 without samples. */
    fun percentile(fraction: Float): Float {
        if (total == 0) return 0f
        val target = ceil(fraction.coerceIn(0f, 1f) * total).toInt().coerceAtLeast(1)
        var seen = 0
        for (index in counts.indices) {
            seen += counts[index]
            if (seen >= target) return ((index + 0.5f) / buckets).coerceAtMost(max)
        }
        return max
    }

    fun clear() {
        counts.fill(0)
        total = 0
        max = 0f
    }

    private companion object {
        const val DEFAULT_BUCKETS = 400
    }
}

/** What a calibration run measured. [fullPressure] is the raw pressure the pen curve maps to 1. */
data class PressureCalibration(
    val p5: Float,
    val p95: Float,
    val fullPressure: Float,
    val sampleCount: Int,
)

/**
 * Derives the pressure at which the writer's own pen reaches full line weight. The Focus Pen Pro
 * reports only about 0.13 (median) to 0.25 (95%) while writing, so a fixed curve wastes most of the
 * range; the 95th percentile of a normal writing sample is used instead.
 */
object PressureCalibrator {

    const val MIN_SAMPLES = 60
    const val MIN_FULL_PRESSURE = 0.15f
    const val MAX_FULL_PRESSURE = 1f

    fun clampFullPressure(value: Float): Float = value.coerceIn(MIN_FULL_PRESSURE, MAX_FULL_PRESSURE)

    /** Null while there are too few samples to say anything. */
    fun calibrate(histogram: PressureHistogram): PressureCalibration? {
        if (histogram.total < MIN_SAMPLES) return null
        val p5 = histogram.percentile(0.05f)
        val p95 = histogram.percentile(0.95f)
        return PressureCalibration(p5, p95, clampFullPressure(p95), histogram.total)
    }
}
