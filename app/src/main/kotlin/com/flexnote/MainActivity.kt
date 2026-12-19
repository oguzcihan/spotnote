package com.flexnote

import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.flexnote.ui.state.WorkspaceViewModel
import com.flexnote.ui.theme.FlexNoteTheme
import com.flexnote.ui.workspace.WorkspaceSplitScreen

/**
 * Single-activity host forwarding hardware stylus `KeyEvent`s (for OEM/HyperOS active pens)
 * and SAF document/export launchers into [WorkspaceViewModel].
 */
class MainActivity : ComponentActivity() {

    private val viewModel: WorkspaceViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestHighRefreshRateIfAvailable()

        setContent {
            FlexNoteTheme {
                val uiState by viewModel.uiState.collectAsStateWithLifecycle()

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

                WorkspaceSplitScreen(
                    uiState = uiState,
                    viewModel = viewModel,
                    onRequestOpenPdf = { openPdfLauncher.launch(arrayOf("application/pdf")) },
                    onRequestExportPdf = {
                        val baseName = uiState.activeDocument?.displayName
                            ?.removeSuffix(".pdf")
                            ?: "flexnote_export"
                        exportPdfLauncher.launch("${baseName}_annotated.pdf")
                    },
                )
            }
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (viewModel.onHardwareKeyDown(keyCode, event.repeatCount, event.eventTime)) {
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (viewModel.onHardwareKeyUp(keyCode, event.eventTime)) {
            return true
        }
        return super.onKeyUp(keyCode, event)
    }

    private fun requestHighRefreshRateIfAvailable() {
        val currentDisplay = display ?: return
        val maxMode = currentDisplay.supportedModes.maxByOrNull { it.refreshRate } ?: return
        if (maxMode.refreshRate >= 90f) {
            window.attributes = window.attributes.apply {
                preferredDisplayModeId = maxMode.modeId
            }
        }
    }
}
