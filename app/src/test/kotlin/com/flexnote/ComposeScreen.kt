package com.flexnote

import android.os.Looper
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inspector.WindowInspector
import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import com.flexnote.ui.reader.PdfInkPageView
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.shadows.ShadowChoreographer
import java.time.Duration

/**
 * Drives a real Compose screen in Robolectric. Compose binds its frame dispatcher to the looper of the
 * first test in a JVM, so a test class may start only one of these: put its steps into one test.
 */
internal class ComposeScreen {
    init {
        // Frames follow the clock, as on a device. Otherwise each frame runs the moment it is asked for,
        // and an open menu, which asks for one after another, never lets the looper go idle.
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
    }

    val controller: ActivityController<ComponentActivity> = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    val activity: ComponentActivity get() = controller.get()
    private var ticks = 0

    /** Robolectric never draws, so every few ticks the layout pass of the next frame is asked for. */
    fun tick() {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
        if (++ticks % 5 == 0) composeRoots().forEach { it.measureAndLayoutForTest() }
        Thread.sleep(2)
    }

    fun settle() = repeat(40) { tick() }

    fun until(what: String, condition: () -> Boolean) {
        val deadline = System.nanoTime() + 10_000_000_000L
        while (!condition()) {
            check(System.nanoTime() < deadline) { "Timed out waiting until $what. On screen: ${labels()}" }
            tick()
        }
    }

    fun pages(): List<PdfInkPageView> = activity.window.decorView.descendants().filterIsInstance<PdfInkPageView>().toList()

    fun page(documentId: String): PdfInkPageView? = pages().firstOrNull { it.privateField("documentId") == documentId }

    /** Nodes of every window, dialogs and menus included, by text or content description. */
    fun nodes(label: String): List<SemanticsNode> = allNodes().filter { label in it.labels() }

    fun bounds(label: String): Rect = nodes(label).first().boundsInWindow

    fun click(label: String) {
        until("'$label' can be clicked") { clickable(label) != null }
        clickable(label)!!.config[SemanticsActions.OnClick].action!!.invoke()
        tick()
    }

    /** A real tap, through the window, so that whatever lies on top gets it. */
    fun tap(x: Float, y: Float, tool: Int, holdTicks: Int = 1) {
        val down = SystemClock.uptimeMillis()
        send(down, MotionEvent.ACTION_DOWN, x, y, tool)
        repeat(holdTicks) { tick() }
        send(down, MotionEvent.ACTION_UP, x, y, tool)
        tick()
    }

    /** Presses, keeps still when [isHeld], and moves to ([toX], [toY]). [onTheWay] runs before the last step. */
    fun drag(x: Float, y: Float, toX: Float, toY: Float, tool: Int, isHeld: Boolean = true, onTheWay: () -> Unit = {}) {
        val down = SystemClock.uptimeMillis()
        send(down, MotionEvent.ACTION_DOWN, x, y, tool)
        // Compose measures a long press on the real clock, not on that of Robolectric.
        val heldUntil = System.nanoTime() + if (isHeld) 700_000_000L else 0L
        do tick() while (System.nanoTime() < heldUntil)
        for (step in 1..6) {
            if (step == 6) onTheWay()
            send(down, MotionEvent.ACTION_MOVE, x + (toX - x) * step / 6f, y + (toY - y) * step / 6f, tool)
            // A swipe has to be quick, or the pager takes the finger for one that has stopped.
            repeat(if (isHeld) 5 else 1) { tick() }
        }
        send(down, MotionEvent.ACTION_UP, toX, toY, tool)
        settle()
    }

    private fun send(down: Long, action: Int, x: Float, y: Float, tool: Int) {
        val properties = MotionEvent.PointerProperties().apply { id = 0; toolType = tool }
        val coords = MotionEvent.PointerCoords().apply { this.x = x; this.y = y; pressure = 0.5f; size = 0.01f }
        val event = MotionEvent.obtain(
            down, SystemClock.uptimeMillis(), action, 1, arrayOf(properties), arrayOf(coords), 0, 0, 1f, 1f, 0, 0,
            InputDevice.SOURCE_TOUCHSCREEN, 0,
        )
        activity.window.decorView.dispatchTouchEvent(event)
        event.recycle()
    }

    private fun clickable(label: String): SemanticsNode? = nodes(label).firstNotNullOfOrNull { node ->
        generateSequence(node) { it.parent }.firstOrNull { it.config.getOrNull(SemanticsActions.OnClick) != null }
    }?.takeIf { it.config.getOrNull(SemanticsProperties.Disabled) == null }

    private fun labels(): List<String> = allNodes().flatMap { it.labels() }

    private fun SemanticsNode.labels(): List<String> =
        config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() +
            config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }

    private fun allNodes(): List<SemanticsNode> =
        composeRoots().flatMap { it.semanticsOwner.getAllSemanticsNodes(mergingEnabled = false) }
            // What a layout leaves out is neither drawn nor touchable, but stays in the tree.
            .filter { it.layoutInfo.isPlaced }

    private fun composeRoots(): List<ViewRootForTest> =
        WindowInspector.getGlobalWindowViews().flatMap { it.descendants().filterIsInstance<ViewRootForTest>().toList() }
}

internal fun View.descendants(): Sequence<View> = sequence {
    yield(this@descendants)
    if (this@descendants is ViewGroup) for (i in 0 until childCount) yieldAll(getChildAt(i).descendants())
}

internal fun PdfInkPageView.privateField(name: String): Any? =
    PdfInkPageView::class.java.getDeclaredField(name).apply { isAccessible = true }.get(this)
