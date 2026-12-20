package com.spotnote

import android.content.Context
import android.os.SystemClock
import androidx.activity.compose.setContent
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import com.spotnote.ui.state.WorkspaceUiState
import com.spotnote.ui.state.WorkspaceViewModel
import com.spotnote.ui.theme.SpotnoteTheme
import com.spotnote.ui.workspace.RELEASE_DELAY_MS
import com.spotnote.ui.workspace.WritingGuard
import com.spotnote.ui.workspace.WorkspaceSplitScreen
import com.spotnote.ui.workspace.rememberWritingGuard
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private const val MARK = "Writing protection on"

/** The pen keeps the system bars away by itself, and the lock in the top bar shows it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], shadows = [FakePdfRenderer::class], qualifiers = "w1280dp-h800dp-mdpi")
class WritingGuardRobolectricTest {
    private val app = ApplicationProvider.getApplicationContext<Context>() as SpotnoteApplication
    private val viewModel = WorkspaceViewModel(app)
    private val state: WorkspaceUiState get() = viewModel.uiState.value

    @After
    fun tearDown() {
        viewModel.viewModelScope.cancel()
        app.resetStoredState()
    }

    @Test
    fun penTurnsTheGuardOnAndAPauseDoesNotTurnItOff() {
        val screen = ComposeScreen()
        var guard: WritingGuard? = null
        screen.activity.setContent {
            val s by viewModel.uiState.collectAsState()
            val g = rememberWritingGuard(screen.activity.window, s.isStylusEngaged, !s.isLibraryOpen)
            guard = g
            SpotnoteTheme { WorkspaceSplitScreen(s, viewModel, {}, {}, isWritingGuarded = g.isOn) }
        }
        screen.until("the sample is open") { state.activeDocument != null && !state.isLoadingDocument }
        assertTrue(screen.nodes(MARK).isEmpty())

        viewModel.main.setStylusEngaged(true)
        screen.until("the lock shows") { screen.nodes(MARK).isNotEmpty() }

        // A short pause, and the pen is back: the lock stays all along.
        viewModel.main.setStylusEngaged(false)
        val pauseEnds = SystemClock.uptimeMillis() + RELEASE_DELAY_MS / 2
        while (SystemClock.uptimeMillis() < pauseEnds) {
            screen.tick()
            assertTrue("The lock went off during a pause", screen.nodes(MARK).isNotEmpty())
        }
        viewModel.main.setStylusEngaged(true)
        screen.settle()

        // The pen leaves for good: the lock follows after the delay, not before.
        viewModel.main.setStylusEngaged(false)
        val releasedAt = SystemClock.uptimeMillis()
        screen.until("the lock goes off") { screen.nodes(MARK).isEmpty() }
        assertTrue(SystemClock.uptimeMillis() - releasedAt >= RELEASE_DELAY_MS)

        // The library never has it, though the pen may still count as engaged there.
        viewModel.main.setStylusEngaged(true)
        screen.until("the lock shows") { screen.nodes(MARK).isNotEmpty() }
        viewModel.openLibrary()
        screen.until("the guard ends in the library") { guard?.isOn == false }
    }
}
