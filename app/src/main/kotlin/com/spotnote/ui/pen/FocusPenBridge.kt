package com.spotnote.ui.pen

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Binder
import android.os.IBinder
import android.os.Parcel
import android.util.Log

/**
 * Client for the on-device HyperOS "Pencil Engine" service of the Xiaomi Focus Pen Pro.
 *
 * Registering makes the system deliver barrel double taps, slides and rotation to this app; plain
 * writing, pressure and tilt work without it. The only data handed over is the package name.
 *
 * The interface is not part of the public Android API and may change with a system update. Every
 * failure therefore just leaves the extra pen features off. Main thread only.
 */
class FocusPenBridge(private val context: Context) {

    private var service: IBinder? = null
    private var isBound = false

    /** The service only needs a live object; events arrive through the window instead. */
    private val callback = object : Binder() {
        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            if (code == INTERFACE_TRANSACTION) {
                reply?.writeString(CALLBACK_DESCRIPTOR)
                return true
            }
            if (code != FIRST_CALL_TRANSACTION) return super.onTransact(code, data, reply, flags)
            reply?.writeNoException()
            return true
        }
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            register(binder)
        }

        override fun onServiceDisconnected(name: ComponentName) {
            // The binding stays alive, so a restarted service reconnects and registers again.
            service = null
            FocusPenPosture.setBridgeActive(false)
        }
    }

    fun connect() {
        if (isBound) return
        val intent = Intent().setComponent(ComponentName(SERVICE_PACKAGE, SERVICE_CLASS))
        isBound = try {
            context.bindService(intent, connection, Context.BIND_AUTO_CREATE)
        } catch (e: SecurityException) {
            Log.i(TAG, "Pencil Engine refused the connection", e)
            false
        }
        // Even a refused bind keeps the connection registered until it is unbound.
        if (!isBound) {
            runCatching { context.unbindService(connection) }
            FocusPenPosture.setBridgeStatus(PenBridgeStatus(PenBridgeStatus.State.FAILED, "bind refused"))
        }
    }

    fun disconnect() {
        service?.let { binder ->
            runCatching {
                binder.command(COMMAND_GESTURES, 0)
                binder.command(COMMAND_POSTURE, 0)
                binder.call(TRANSACTION_UNREGISTER)
            }.onFailure { Log.i(TAG, "Pencil Engine was not released cleanly", it) }
        }
        service = null
        FocusPenPosture.setBridgeActive(false)
        FocusPenPosture.setBridgeStatus(PenBridgeStatus())
        if (isBound) {
            isBound = false
            runCatching { context.unbindService(connection) }
        }
    }

    private fun register(binder: IBinder) {
        runCatching {
            // The service answers with 0 on success; older builds send nothing, which counts as 0.
            val registration = binder.call(TRANSACTION_REGISTER_WITH_PACKAGE, readReply = { if (dataAvail() > 0) readInt() else 0 }) {
                writeStrongBinder(callback)
                writeString(context.packageName)
            }
            // Kept even when a later step fails, so that disconnect() still unregisters.
            service = binder
            val posture = binder.command(COMMAND_POSTURE, 1)
            val gestures = binder.command(COMMAND_GESTURES, 1)
            Triple(registration, posture, gestures)
        }.onSuccess { (registration, posture, gestures) ->
            val detail = "register=$registration posture=$posture gestures=$gestures"
            Log.i(TAG, "Pencil Engine connected ($detail)")
            if (registration == 0 && posture == 0 && gestures == 0) {
                FocusPenPosture.setBridgeStatus(PenBridgeStatus(PenBridgeStatus.State.ACTIVE, detail))
                FocusPenPosture.setBridgeActive(true)
            } else {
                FocusPenPosture.setBridgeActive(false)
                FocusPenPosture.setBridgeStatus(PenBridgeStatus(PenBridgeStatus.State.FAILED, detail))
            }
        }.onFailure {
            Log.i(TAG, "Pencil Engine is not available", it)
            FocusPenPosture.setBridgeActive(false)
            FocusPenPosture.setBridgeStatus(PenBridgeStatus(PenBridgeStatus.State.FAILED, it.javaClass.simpleName))
        }
    }

    private fun IBinder.command(operation: Int, value: Int): Int =
        call(TRANSACTION_SEND_COMMAND, readReply = { readInt() }) {
            writeInt(operation)
            writeInt(value)
        }

    private fun IBinder.call(code: Int, writeArgs: Parcel.() -> Unit = {}) =
        call(code, readReply = {}, writeArgs = writeArgs)

    private fun <T> IBinder.call(code: Int, readReply: Parcel.() -> T, writeArgs: Parcel.() -> Unit): T {
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        try {
            data.writeInterfaceToken(SERVICE_DESCRIPTOR)
            data.writeArgs()
            check(transact(code, data, reply, 0)) { "Unknown transaction $code" }
            reply.readException()
            return reply.readReply()
        } finally {
            reply.recycle()
            data.recycle()
        }
    }

    private companion object {
        const val TAG = "FocusPenBridge"
        const val SERVICE_PACKAGE = "com.xiaomi.touchservice"
        const val SERVICE_CLASS = "com.xiaomi.touchservice.pencilengine.PencilEngineManagerService"
        const val SERVICE_DESCRIPTOR = "com.xiaomi.touchservice.pencilengine.IPencilEngine"
        const val CALLBACK_DESCRIPTOR = "com.xiaomi.touchservice.pencilengine.IPencilEngineCallback"

        const val TRANSACTION_UNREGISTER = IBinder.FIRST_CALL_TRANSACTION + 1
        const val TRANSACTION_SEND_COMMAND = IBinder.FIRST_CALL_TRANSACTION + 2
        const val TRANSACTION_REGISTER_WITH_PACKAGE = IBinder.FIRST_CALL_TRANSACTION + 3

        const val COMMAND_POSTURE = 1
        const val COMMAND_GESTURES = 2
    }
}
