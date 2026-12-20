package com.flexnote.core.domain.input

/** One published reading of the pen diagnostics; rates and delays cover the last window. */
data class PenDiagnosticsSnapshot(
    val eventsPerSecond: Float = 0f,
    val samplesPerSecond: Float = 0f,
    /** Longest gap between two consecutive pen samples in the window. */
    val maxSampleGapMs: Long = 0L,
    val dispatchDelayP50Ms: Int = 0,
    val dispatchDelayP95Ms: Int = 0,
    /** Mean of (predicted time - event time) over the predictions made. */
    val predictionHorizonMs: Float = 0f,
    val nullPredictionRate: Float = 0f,
    val pressureP50: Float = 0f,
    val pressureP95: Float = 0f,
    val pressureMax: Float = 0f,
    val canceledCount: Int = 0,
    val palmRejections: Map<String, Int> = emptyMap(),
)

/**
 * Collects pen input statistics without allocating per event. Main thread only. Rates, gaps,
 * delays and prediction numbers cover the window since the last [snapshot]; pressure, cancel and
 * palm counters cover the session since [reset].
 */
class PenDiagnosticsAccumulator {

    private val delayCounts = IntArray(DELAY_BUCKETS + 1)
    private var delayTotal = 0
    private var events = 0
    private var samples = 0
    private var maxGapMs = 0L
    private var predictions = 0
    private var nullPredictions = 0
    private var horizonSumMs = 0L
    private var windowStartMs = Long.MIN_VALUE

    private val pressure = PressureHistogram()
    private var canceled = 0
    private val palmRejections = HashMap<String, Int>()

    /** [dispatchDelayMs] is how long the event waited between the digitizer and the view. */
    fun onPenEvent(sampleCount: Int, maxGapMs: Long, dispatchDelayMs: Long) {
        events++
        samples += sampleCount
        if (maxGapMs > this.maxGapMs) this.maxGapMs = maxGapMs
        val bucket = dispatchDelayMs.coerceIn(0L, DELAY_BUCKETS.toLong()).toInt()
        delayCounts[bucket]++
        delayTotal++
    }

    fun onPressureSample(value: Float) = pressure.add(value)

    /** [horizonMs] null means the predictor returned nothing. */
    fun onPrediction(horizonMs: Long?) {
        predictions++
        if (horizonMs == null) nullPredictions++ else horizonSumMs += horizonMs
    }

    fun onCanceled() {
        canceled++
    }

    fun onPalmRejected(reason: String) {
        palmRejections[reason] = (palmRejections[reason] ?: 0) + 1
    }

    /** Reads the window ending at [nowMs] and starts the next one. */
    fun snapshot(nowMs: Long): PenDiagnosticsSnapshot {
        val seconds = if (windowStartMs == Long.MIN_VALUE) 0f else ((nowMs - windowStartMs) / 1000f)
        val perSecond = if (seconds > 0.05f) 1f / seconds else 0f
        val answered = predictions - nullPredictions
        val result = PenDiagnosticsSnapshot(
            eventsPerSecond = events * perSecond,
            samplesPerSecond = samples * perSecond,
            maxSampleGapMs = maxGapMs,
            dispatchDelayP50Ms = delayPercentile(0.5f),
            dispatchDelayP95Ms = delayPercentile(0.95f),
            predictionHorizonMs = if (answered > 0) horizonSumMs.toFloat() / answered else 0f,
            nullPredictionRate = if (predictions > 0) nullPredictions.toFloat() / predictions else 0f,
            pressureP50 = pressure.percentile(0.5f),
            pressureP95 = pressure.percentile(0.95f),
            pressureMax = pressure.max,
            canceledCount = canceled,
            palmRejections = HashMap(palmRejections),
        )
        startWindow(nowMs)
        return result
    }

    /** Forgets everything, also the session counters. */
    fun reset(nowMs: Long) {
        startWindow(nowMs)
        pressure.clear()
        canceled = 0
        palmRejections.clear()
    }

    private fun startWindow(nowMs: Long) {
        delayCounts.fill(0)
        delayTotal = 0
        events = 0
        samples = 0
        maxGapMs = 0L
        predictions = 0
        nullPredictions = 0
        horizonSumMs = 0L
        windowStartMs = nowMs
    }

    private fun delayPercentile(fraction: Float): Int {
        if (delayTotal == 0) return 0
        val target = kotlin.math.ceil(fraction * delayTotal).toInt().coerceAtLeast(1)
        var seen = 0
        for (bucket in delayCounts.indices) {
            seen += delayCounts[bucket]
            if (seen >= target) return bucket
        }
        return DELAY_BUCKETS
    }

    private companion object {
        /** Delays of this many milliseconds or more share the last bucket. */
        const val DELAY_BUCKETS = 100
    }
}
