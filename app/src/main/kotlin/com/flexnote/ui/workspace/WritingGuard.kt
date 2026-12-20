package com.flexnote.ui.workspace

import android.view.Window
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.coroutines.delay

/**
 * Hides the navigation bar while the pen is in use, so that a hand resting on the bottom edge does not
 * pull up the dock of the system.
 *
 * Apps cannot claim the strip at the bottom of the screen: gesture exclusion covers only the sides, and
 * the launcher watches that strip in a window of its own. With the bar hidden and transient behavior, the
 * first swipe of the hand only reveals the bar; launchers built on AOSP start no gesture then. That is a
 * reduction, not a block: a second swipe while the bar shows still acts, and launchers of other makers
 * may decide otherwise. The app is never told when the bar is revealed, so [isOn] means requested.
 *
 * Sole owner of the visibility of the system bars, full screen included, so the two never fight. The
 * layout uses insets that ignore visibility, so hiding the bar moves nothing on screen.
 */
@Stable
class WritingGuard internal constructor(window: Window) {
    private val controller = WindowCompat.getInsetsController(window, window.decorView)

    /** True while the protection is requested; shown as the lock in the top bar. */
    var isOn by mutableStateOf(false)
        private set

    private var isFullscreen = false

    fun setFullscreen(fullscreen: Boolean) {
        isFullscreen = fullscreen
        apply()
    }

    internal fun setWriting(writing: Boolean) {
        if (isOn == writing) return
        isOn = writing
        apply()
    }

    /** Dialogs, menus and the keyboard can bring the bars back; called when the window regains focus. */
    fun reassert() = apply()

    /**
     * A swipe of the hand over the hidden bar shows it for about two seconds, and a second swipe then
     * acts. Asking for the bar and hiding it again ends that at once (AOSP: the app asking for visible
     * bars aborts the transient state). Called when the pen touches down, which is the next moment the
     * hand is likely to land again.
     */
    fun onPenDown() {
        if (!isOn || isFullscreen) return
        controller.show(GUARDED_BARS)
        controller.hide(GUARDED_BARS)
    }

    private fun apply() {
        // Transient is required: with the default behavior launchers start gestures over hidden bars.
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        val all = WindowInsetsCompat.Type.systemBars()
        val hidden = when {
            isFullscreen -> all
            isOn -> GUARDED_BARS
            else -> 0
        }
        if (hidden != 0) controller.hide(hidden)
        if (hidden != all) controller.show(all and hidden.inv())
    }

    internal companion object {
        /**
         * Only the bar the hand reaches: the status bar stays, so the top of the screen does not flicker
         * with every approach of the pen. If a device proves that it needs both, use systemBars().
         */
        val GUARDED_BARS = WindowInsetsCompat.Type.navigationBars()
    }
}

/**
 * The guard of [window]: on as soon as the pen is engaged (hover included), off only after
 * [RELEASE_DELAY_MS] without it, so that pauses between words and strokes do not toggle it.
 */
@Composable
fun rememberWritingGuard(window: Window, isPenEngaged: Boolean, isAllowed: Boolean): WritingGuard {
    val guard = remember(window) { WritingGuard(window) }
    LaunchedEffect(guard, isPenEngaged, isAllowed) {
        when {
            !isAllowed -> guard.setWriting(false)
            isPenEngaged -> guard.setWriting(true)
            else -> {
                // Restarted, and so cancelled, when the pen returns.
                delay(RELEASE_DELAY_MS)
                guard.setWriting(false)
            }
        }
    }
    return guard
}

internal const val RELEASE_DELAY_MS = 2_500L
