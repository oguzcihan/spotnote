package com.flexnote.ui.pen

import android.util.Log
import android.view.InputDevice
import android.view.MotionEvent
import com.flexnote.core.domain.input.BarrelRotationTracker
import com.flexnote.core.domain.input.PenInputRouting
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Where the connection to the Xiaomi pen service stands; [detail] carries the return codes. */
data class PenBridgeStatus(val state: State = State.INACTIVE, val detail: String = "") {
    enum class State { INACTIVE, ACTIVE, FAILED }
}

/**
 * Live barrel rotation of the Focus Pen Pro, shared by every open page because there is one pen.
 *
 * Once [FocusPenBridge] has registered the app, HyperOS sends the rotation as joystick move events
 * with the turns in `AXIS_LTRIGGER`, both while hovering and while writing. They reach the activity
 * through either of its motion dispatch methods, so both have to pass their events here.
 * Only joystick events of the pen's own device are taken; a game controller is left alone.
 * Main thread only.
 */
object FocusPenPosture {

    private const val TAG = "FocusPenBridge"

    private val tracker = BarrelRotationTracker()

    /** Only then are joystick events the pen's; otherwise they belong to a game controller. */
    private var isBridgeActive = false

    private val deviceIsPen = HashMap<Int, Boolean>()

    private val _bridgeStatus = MutableStateFlow(PenBridgeStatus())
    val bridgeStatus: StateFlow<PenBridgeStatus> = _bridgeStatus.asStateFlow()

    val rotationRadians: Float? get() = tracker.rotationRadians

    /** Returns true when [event] only carried rotation and needs no further dispatching. */
    fun onMotionEvent(event: MotionEvent): Boolean {
        if (!isBridgeActive || event.actionMasked != MotionEvent.ACTION_MOVE) return false
        if (!event.isFromSource(InputDevice.SOURCE_JOYSTICK)) return false
        if (!isPenDevice(event)) return false
        tracker.onTurns(event.getAxisValue(MotionEvent.AXIS_LTRIGGER))
        return true
    }

    private fun isPenDevice(event: MotionEvent): Boolean = deviceIsPen.getOrPut(event.deviceId) {
        val device = event.device
        val isGamepad = device != null && device.sources and InputDevice.SOURCE_GAMEPAD == InputDevice.SOURCE_GAMEPAD
        // A device that cannot be looked up cannot be shown to be a controller either.
        val accepted = device == null || !isGamepad &&
            (PenInputRouting.isPenDeviceName(device.name) || device.isVirtual ||
                device.sources and InputDevice.SOURCE_STYLUS == InputDevice.SOURCE_STYLUS)
        Log.i(TAG, "Joystick device ${event.deviceId} '${device?.name}' sources=0x${device?.sources?.toString(16)} -> pen=$accepted")
        accepted
    }

    internal fun setBridgeActive(active: Boolean) {
        isBridgeActive = active
        if (!active) tracker.reset()
        if (active) deviceIsPen.clear()
        // Failed stays visible until the next attempt; only a clean stop returns to inactive.
        if (active) {
            _bridgeStatus.value = PenBridgeStatus(PenBridgeStatus.State.ACTIVE, _bridgeStatus.value.detail)
        } else if (_bridgeStatus.value.state == PenBridgeStatus.State.ACTIVE) {
            _bridgeStatus.value = PenBridgeStatus(PenBridgeStatus.State.INACTIVE, "")
        }
    }

    internal fun setBridgeStatus(status: PenBridgeStatus) {
        _bridgeStatus.value = status
    }
}
