package com.flexnote

import android.app.ActivityManager
import android.content.Context
import androidx.activity.compose.setContent
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import com.flexnote.ui.state.WorkspaceUiState
import com.flexnote.ui.state.WorkspaceViewModel
import com.flexnote.ui.theme.FlexNoteTheme
import com.flexnote.ui.workspace.WorkspaceSplitScreen
import com.flexnote.ui.workspace.rememberWritingLock
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

private const val LOCK = "Lock for writing"
private const val UNLOCK = "Unlock"

/** The button that pins the app, so that the hand cannot pull up the system's dock. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], shadows = [FakePdfRenderer::class], qualifiers = "w1280dp-h800dp-mdpi")
class WritingLockRobolectricTest {
    private val app = ApplicationProvider.getApplicationContext<Context>() as FlexNoteApplication
    private val viewModel = WorkspaceViewModel(app)
    private val state: WorkspaceUiState get() = viewModel.uiState.value

    @After
    fun tearDown() {
        viewModel.viewModelScope.cancel()
        app.resetStoredState()
    }

    @Test
    fun buttonPinsTheAppAndFollowsTheSystem() {
        val screen = ComposeScreen()
        val manager = screen.activity.getSystemService(ActivityManager::class.java)
        fun isPinned() = manager.lockTaskModeState != ActivityManager.LOCK_TASK_MODE_NONE
        screen.activity.setContent {
            val s by viewModel.uiState.collectAsState()
            val lock = rememberWritingLock(screen.activity, s.isLibraryOpen) { viewModel.showStatus(it) }
            FlexNoteTheme { WorkspaceSplitScreen(s, viewModel, {}, {}, writingLock = lock) }
        }
        screen.until("the sample is open") { state.activeDocument != null && !state.isLoadingDocument }

        screen.click(LOCK)
        screen.until("the app is pinned") { isPinned() && screen.nodes(UNLOCK).isNotEmpty() }
        screen.click(UNLOCK)
        screen.until("the app is free") { !isPinned() && screen.nodes(LOCK).isNotEmpty() }

        // Unpinned with the gesture of the system.
        screen.click(LOCK)
        screen.until("the app is pinned") { isPinned() && screen.nodes(UNLOCK).isNotEmpty() }
        shadowOf(manager).setLockTaskModeState(ActivityManager.LOCK_TASK_MODE_NONE)
        screen.until("the button follows") { screen.nodes(LOCK).isNotEmpty() }

        // The library has no such button, so going there ends the lock.
        screen.click(LOCK)
        screen.until("the app is pinned") { isPinned() && screen.nodes(UNLOCK).isNotEmpty() }
        viewModel.openLibrary()
        screen.until("the app is free") { !isPinned() }
        assertEquals(null, state.statusMessage)
    }
}
