package com.flexnote.ui.pen

import android.os.SystemClock
import android.view.InputDevice
import com.flexnote.core.domain.input.PenDiagnosticsAccumulator
import com.flexnote.core.domain.input.PenDiagnosticsSnapshot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Pen input diagnostics shared by every page view. Collecting only runs while the stylus settings
 * panel is open ([isEnabled]); otherwise the pen path does no bookkeeping at all. Main thread only.
 */
object PenDiagnostics {

    @Volatile
    var isEnabled: Boolean = false
        private set

    val accumulator = PenDiagnosticsAccumulator()

    private val _snapshot = MutableStateFlow(PenDiagnosticsSnapshot())
    val snapshot: StateFlow<PenDiagnosticsSnapshot> = _snapshot.asStateFlow()

    /** Refresh rate the display runs at, in Hz; 0 while unknown. Set by the activity. */
    @Volatile
    var refreshRateHz: Float = 0f

    fun setEnabled(enabled: Boolean) {
        if (isEnabled == enabled) return
        isEnabled = enabled
        if (enabled) accumulator.reset(SystemClock.uptimeMillis())
    }

    /** Called by the panel at about 2 Hz. */
    fun publish() {
        _snapshot.value = accumulator.snapshot(SystemClock.uptimeMillis())
    }

    /** Battery of the first connected stylus in percent, when the system reports one (Android 12+). */
    fun stylusBatteryPercent(): Int? {
        for (id in InputDevice.getDeviceIds()) {
            val device = InputDevice.getDevice(id) ?: continue
            if (device.sources and InputDevice.SOURCE_STYLUS != InputDevice.SOURCE_STYLUS || device.isVirtual) continue
            val battery = device.batteryState
            if (battery.isPresent && !battery.capacity.isNaN()) return (battery.capacity * 100f).toInt()
        }
        return null
    }
}

/** The pen pressure that the writer's calibration maps to full line weight; null = not calibrated. */
object PenCalibration {
    @Volatile
    var fullPressure: Float? = null
}
