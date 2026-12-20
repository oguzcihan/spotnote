package com.spotnote

import android.annotation.SuppressLint
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.util.Log
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.spotnote.core.data.preferences.ThemeMode
import com.spotnote.core.domain.backup.BackupFormat
import com.spotnote.ui.pen.FocusPenBridge
import com.spotnote.ui.pen.FocusPenPosture
import com.spotnote.ui.pen.PenCalibration
import com.spotnote.ui.pen.PenDiagnostics
import com.spotnote.ui.state.WorkspaceViewModel
import com.spotnote.ui.theme.SpotnoteTheme
import com.spotnote.ui.theme.isDark
import com.spotnote.ui.theme.windowBackgroundArgb
import com.spotnote.ui.workspace.WorkspaceSplitScreen
import com.spotnote.ui.workspace.WritingGuard
import com.spotnote.ui.workspace.rememberWritingGuard
import kotlinx.coroutines.launch

/**
 * Single-activity host forwarding hardware stylus `KeyEvent`s (for OEM/HyperOS active pens)
 * and SAF document/export launchers into [WorkspaceViewModel].
 */
class MainActivity : ComponentActivity() {

    private val viewModel: WorkspaceViewModel by viewModels()
    private val focusPenBridge by lazy { FocusPenBridge(this) }
    private var writingGuard: WritingGuard? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        applyWindowTheme(isDarkOutsideCompose(viewModel.uiState.value.themeMode))
        requestHighRefreshRateIfAvailable()
        lifecycleScope.launch {
            (application as SpotnoteApplication).stylusPreferencesRepository.calibratedFullPressure.collect {
                PenCalibration.fullPressure = it
            }
        }

        setContent {
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()
            val isDark = uiState.themeMode.isDark()
            DisposableEffect(isDark) {
                applyWindowTheme(isDark)
                onDispose {}
            }
            SpotnoteTheme(darkTheme = isDark) {
                val writingGuard = rememberWritingGuard(
                    window = window,
                    isPenEngaged = uiState.isStylusEngaged,
                    isAllowed = !uiState.isLibraryOpen,
                )
                DisposableEffect(writingGuard) {
                    this@MainActivity.writingGuard = writingGuard
                    onDispose { this@MainActivity.writingGuard = null }
                }
                LaunchedEffect(writingGuard, uiState.isFullscreen) { writingGuard.setFullscreen(uiState.isFullscreen) }

                val openPdfLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.OpenDocument(),
                ) { uri ->
                    if (uri != null) viewModel.openSafDocument(uri)
                }

                val exportPdfLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.CreateDocument("application/pdf"),
                ) { uri ->
                    if (uri != null) viewModel.exportFlattenedPdf(uri)
                }

                val backupLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.CreateDocument("application/zip"),
                ) { uri ->
                    if (uri != null) viewModel.backupLibrary(uri)
                }

                val restoreLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.OpenDocument(),
                ) { uri ->
                    if (uri != null) viewModel.prepareRestore(uri)
                }

                WorkspaceSplitScreen(
                    uiState = uiState,
                    viewModel = viewModel,
                    onRequestOpenPdf = { openPdfLauncher.launch(arrayOf("application/pdf")) },
                    onRequestExportPdf = {
                        val baseName = uiState.activeDocument?.displayName
                            ?.removeSuffix(".pdf")
                            ?: "spotnote_export"
                        exportPdfLauncher.launch("${baseName}_annotated.pdf")
                    },
                    onRequestBackup = { backupLauncher.launch(BackupFormat.defaultFileName(System.currentTimeMillis())) },
                    onRequestRestore = { restoreLauncher.launch(arrayOf("application/zip", "application/octet-stream")) },
                    isWritingGuarded = writingGuard.isOn,
                )
            }
        }
    }

    /** Status bar icons and the window behind Compose follow the app theme, not only the system's. */
    private fun applyWindowTheme(isDark: Boolean) {
        val bars = if (isDark) {
            SystemBarStyle.dark(Color.TRANSPARENT)
        } else {
            SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        }
        enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
        window.setBackgroundDrawable(ColorDrawable(windowBackgroundArgb(isDark)))
    }

    private fun isDarkOutsideCompose(mode: ThemeMode): Boolean = when (mode) {
        ThemeMode.SYSTEM ->
            resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    // Started rather than resumed: in multi-window another window taking focus pauses this one,
    // and the pen gestures must keep working while it stays visible.
    override fun onStart() {
        super.onStart()
        focusPenBridge.connect()
    }

    override fun onStop() {
        focusPenBridge.disconnect()
        super.onStop()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) {
            viewModel.onHardwareKeysInterrupted()
        } else {
            publishRefreshRate()
            writingGuard?.reassert()
        }
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean =
        FocusPenPosture.onMotionEvent(event) || super.dispatchGenericMotionEvent(event)

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN && event.getToolType(0) == MotionEvent.TOOL_TYPE_STYLUS) {
            writingGuard?.onPenDown()
        }
        return FocusPenPosture.onMotionEvent(event) || super.dispatchTouchEvent(event)
    }

    /** Pen buttons arrive as key events and must win over whichever view has focus. */
    @SuppressLint("RestrictedApi") // Public Activity API; androidx only restricts its own override.
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val handled = when (event.action) {
            KeyEvent.ACTION_DOWN -> viewModel.onHardwareKeyDown(event.keyCode, event.repeatCount, event.eventTime)
            KeyEvent.ACTION_UP -> viewModel.onHardwareKeyUp(event.keyCode, event.eventTime)
            else -> false
        }
        // A pen gesture that was acted on (tool switch and the like) is confirmed in the hand.
        if (handled && event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            window.decorView.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
        }
        // A focused text field gets the first chance at Ctrl shortcuts such as its own undo.
        return handled || super.dispatchKeyEvent(event) || handleKeyboardShortcut(event)
    }

    private fun handleKeyboardShortcut(event: KeyEvent): Boolean {
        if (event.action != KeyEvent.ACTION_DOWN || !event.isCtrlPressed) return false
        if (viewModel.uiState.value.isLibraryOpen) return false
        when (event.keyCode) {
            KeyEvent.KEYCODE_Z -> if (event.isShiftPressed) viewModel.redo() else viewModel.undo()
            KeyEvent.KEYCODE_Y -> viewModel.redo()
            KeyEvent.KEYCODE_F -> viewModel.openSearch()
            else -> return false
        }
        return true
    }

    /**
     * Asks for the fastest mode that keeps the current resolution: another resolution would make
     * the whole UI re-layout and the pen coordinates change meaning.
     */
    private fun requestHighRefreshRateIfAvailable() {
        val currentDisplay = display ?: return
        val current = currentDisplay.mode
        val best = currentDisplay.supportedModes
            .filter { it.physicalWidth == current.physicalWidth && it.physicalHeight == current.physicalHeight }
            .maxByOrNull { it.refreshRate } ?: return
        if (best.refreshRate >= 90f) {
            window.attributes = window.attributes.apply {
                preferredDisplayModeId = best.modeId
            }
        }
        Log.i("SpotnoteDisplay", "Requested mode ${best.modeId} at ${best.refreshRate} Hz (current ${current.refreshRate} Hz)")
        window.decorView.postDelayed({ publishRefreshRate() }, 1000L)
    }

    /** The rate the system actually granted, shown in the pen test panel. */
    private fun publishRefreshRate() {
        val rate = display?.refreshRate ?: return
        if (rate != PenDiagnostics.refreshRateHz) Log.i("SpotnoteDisplay", "Display runs at $rate Hz")
        PenDiagnostics.refreshRateHz = rate
    }
}
