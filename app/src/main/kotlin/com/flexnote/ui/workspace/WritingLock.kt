package com.flexnote.ui.workspace

import android.app.Activity
import android.app.ActivityManager
import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlinx.coroutines.delay

/**
 * Pins the app with Android's screen pinning. Apps cannot claim the strip at the bottom of the screen,
 * so a hand that writes there pulls up the dock of the system; only a pinned app is left alone.
 *
 * The system asks the user first and lets them unpin with a gesture, and reports neither.
 */
@Stable
class WritingLock internal constructor(private val activity: Activity, private val onError: (String) -> Unit) {
    private val manager = activity.getSystemService(ActivityManager::class.java)

    var isOn by mutableStateOf(false)
        private set

    /** Counts requests, so that each one is followed up. */
    internal var requests by mutableStateOf(0)
        private set

    fun toggle() {
        refresh()
        if (isOn) {
            release()
        } else if (runCatching { activity.startLockTask() }.isSuccess) {
            requests++
        } else {
            onError("The app cannot be locked right now")
        }
    }

    fun release() {
        refresh()
        // Throws when the pin was not set by this app; then the gesture of the system ends it.
        if (isOn) runCatching { activity.stopLockTask() }
        refresh()
    }

    internal fun refresh() {
        isOn = manager.lockTaskModeState != ActivityManager.LOCK_TASK_MODE_NONE
    }
}

/** The lock of [activity]. It ends in the library, which has no button for it. */
@Composable
fun rememberWritingLock(activity: Activity, isLibraryOpen: Boolean, onError: (String) -> Unit): WritingLock {
    val report by rememberUpdatedState(onError)
    val lock = remember(activity) { WritingLock(activity) { report(it) } }
    LaunchedEffect(lock, isLibraryOpen) { if (isLibraryOpen) lock.release() }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { lock.refresh() }
    LaunchedEffect(lock, lock.isOn, lock.requests) {
        val answerBy = SystemClock.uptimeMillis() + ANSWER_TIMEOUT_MS
        while (lock.isOn || (lock.requests > 0 && SystemClock.uptimeMillis() < answerBy)) {
            delay(POLL_MS)
            lock.refresh()
        }
    }
    return lock
}

private const val POLL_MS = 500L
private const val ANSWER_TIMEOUT_MS = 60_000L
