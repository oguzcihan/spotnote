package com.flexnote.ui.settings

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.flexnote.FlexNoteApplication
import com.flexnote.core.domain.input.EraserActivationMode
import com.flexnote.core.domain.input.PressureCalibrator
import com.flexnote.core.domain.input.PressureHistogram
import com.flexnote.ui.pen.FocusPenPosture
import com.flexnote.ui.pen.PenBridgeStatus
import com.flexnote.ui.pen.PenDiagnostics
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.flexnote.core.domain.input.FocusPenGesture
import com.flexnote.core.domain.input.StylusShortcutAction
import com.flexnote.core.domain.input.StylusShortcutConfig
import com.flexnote.core.domain.input.StylusTelemetrySnapshot
import kotlinx.coroutines.flow.StateFlow
import java.util.Locale

/**
 * Pen button settings, live diagnostics and gesture help.
 *
 * Deliberately part of the activity window rather than a dialog or sheet: pen `KeyEvent`s only
 * reach the activity while its own window has focus, and the pen stays usable on the page.
 */
@Composable
fun StylusSettingsPanel(
    config: StylusShortcutConfig,
    telemetry: StateFlow<StylusTelemetrySnapshot>,
    isListeningForCustomKey: Boolean,
    onUpdateConfig: (StylusShortcutConfig) -> Unit,
    onToggleListenForCustomKey: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = 8.dp,
        modifier = modifier.width(360.dp),
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Pen & gestures",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "Close settings")
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.secondaryContainer)

            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                SectionTitle("Xiaomi Focus Pen Pro")
                SupportingText(
                    "Gestures on the pen body. If squeezing opens the system ring instead, " +
                        "choose another squeeze action for it in the tablet's stylus settings.",
                )
                ActionDropdown(
                    label = FocusPenGesture.SQUEEZE.label,
                    selected = config.squeezeAction,
                    onSelected = { onUpdateConfig(config.copy(squeezeAction = it)) },
                )
                ActionDropdown(
                    label = FocusPenGesture.DOUBLE_TAP.label,
                    selected = config.doubleTapAction,
                    onSelected = { onUpdateConfig(config.copy(doubleTapAction = it)) },
                )
                ActionDropdown(
                    label = FocusPenGesture.SLIDE_UP.label,
                    selected = config.slideUpAction,
                    onSelected = { onUpdateConfig(config.copy(slideUpAction = it)) },
                )
                ActionDropdown(
                    label = FocusPenGesture.SLIDE_DOWN.label,
                    selected = config.slideDownAction,
                    onSelected = { onUpdateConfig(config.copy(slideDownAction = it)) },
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.secondaryContainer)
                SectionTitle("Pen buttons")
                ActionDropdown(
                    label = "Primary button",
                    selected = config.primaryButtonAction,
                    onSelected = { onUpdateConfig(config.copy(primaryButtonAction = it)) },
                )
                ActionDropdown(
                    label = "Secondary button",
                    selected = config.secondaryButtonAction,
                    onSelected = { onUpdateConfig(config.copy(secondaryButtonAction = it)) },
                )
                EraserModeChoice(
                    selected = config.eraserMode,
                    onSelected = { onUpdateConfig(config.copy(eraserMode = it)) },
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.secondaryContainer)
                CustomKeySection(config, isListeningForCustomKey, onUpdateConfig, onToggleListenForCustomKey)

                HorizontalDivider(color = MaterialTheme.colorScheme.secondaryContainer)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Floating quick tools", fontWeight = FontWeight.Medium, fontSize = 14.sp)
                        SupportingText("Eraser, last tool, undo and redo in the corner while the top bar is hidden in full screen.")
                    }
                    Switch(
                        checked = config.showFloatingFallbackPill,
                        onCheckedChange = { onUpdateConfig(config.copy(showFloatingFallbackPill = it)) },
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Pen tip preview", fontWeight = FontWeight.Medium, fontSize = 14.sp)
                        SupportingText("Shows a dot where the pen will write while it is held above the page.")
                    }
                    Switch(
                        checked = config.showHoverPreview,
                        onCheckedChange = { onUpdateConfig(config.copy(showHoverPreview = it)) },
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Scribble to erase", fontWeight = FontWeight.Medium, fontSize = 14.sp)
                        SupportingText("Scribble back and forth over your ink with a pen to erase it.")
                    }
                    Switch(
                        checked = config.scribbleToErase,
                        onCheckedChange = { onUpdateConfig(config.copy(scribbleToErase = it)) },
                    )
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.secondaryContainer)
                SectionTitle("Gestures")
                GestureRow("Two-finger tap", "Undo")
                GestureRow("Three-finger tap", "Redo")
                GestureRow("Double tap", "Zoom in or out")
                GestureRow("Tap tape", "Peek underneath")

                HorizontalDivider(color = MaterialTheme.colorScheme.secondaryContainer)
                PressureCalibrationCard()
                TelemetryCard(telemetry)
            }
        }
    }
}

@Composable
private fun CustomKeySection(
    config: StylusShortcutConfig,
    isListening: Boolean,
    onUpdateConfig: (StylusShortcutConfig) -> Unit,
    onToggleListen: () -> Unit,
) {
    val boundKey = config.customKeyCode
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Other pen button", fontWeight = FontWeight.Medium, fontSize = 14.sp)
        Text(
            text = when {
                isListening -> "Press the pen button now…"
                boundKey != null -> "Captured key $boundKey"
                else -> "Some pens send key presses instead of button events. Capture one to assign it."
            },
            fontSize = 12.sp,
            color = if (isListening) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onToggleListen) {
                Text(if (isListening) "Cancel" else "Capture")
            }
            if (boundKey != null && !isListening) {
                TextButton(onClick = { onUpdateConfig(config.copy(customKeyCode = null)) }) {
                    Text("Clear")
                }
            }
        }
        if (boundKey != null) {
            ActionDropdown(
                label = "Captured button",
                selected = config.customKeyAction,
                onSelected = { onUpdateConfig(config.copy(customKeyAction = it)) },
            )
        }
    }
}

@Composable
private fun EraserModeChoice(
    selected: EraserActivationMode,
    onSelected: (EraserActivationMode) -> Unit,
) {
    Column(modifier = Modifier.selectableGroup()) {
        Text("Eraser button", fontWeight = FontWeight.Medium, fontSize = 14.sp)
        EraserActivationMode.entries.forEach { mode ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .selectable(
                        selected = mode == selected,
                        role = Role.RadioButton,
                        onClick = { onSelected(mode) },
                    )
                    .padding(vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = mode == selected, onClick = null)
                Text(mode.label, fontSize = 13.sp)
            }
        }
    }
}

@Composable
private fun ActionDropdown(
    label: String,
    selected: StylusShortcutAction,
    onSelected: (StylusShortcutAction) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, fontWeight = FontWeight.Medium, fontSize = 14.sp, modifier = Modifier.weight(1f))
        Box {
            OutlinedButton(onClick = { expanded = true }) {
                Text(selected.label, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Icon(Icons.Default.ArrowDropDown, contentDescription = null)
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                StylusShortcutAction.entries.forEach { action ->
                    DropdownMenuItem(
                        text = { Text(action.label) },
                        onClick = {
                            onSelected(action)
                            expanded = false
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun TelemetryCard(telemetry: StateFlow<StylusTelemetrySnapshot>) {
    // Collected here only: the values change with every pen packet.
    val snapshot by telemetry.collectAsStateWithLifecycle()
    val diagnostics by PenDiagnostics.snapshot.collectAsStateWithLifecycle()
    val bridge by FocusPenPosture.bridgeStatus.collectAsStateWithLifecycle()
    var battery by remember { mutableStateOf<Int?>(null) }
    var refreshRate by remember { mutableStateOf(0f) }

    // Collecting costs the pen path a little, so it only runs while this card is on screen.
    DisposableEffect(Unit) {
        PenDiagnostics.setEnabled(true)
        onDispose { PenDiagnostics.setEnabled(false) }
    }
    LaunchedEffect(Unit) {
        while (true) {
            delay(DIAGNOSTICS_INTERVAL_MS)
            PenDiagnostics.publish()
            battery = PenDiagnostics.stylusBatteryPercent()
            refreshRate = PenDiagnostics.refreshRateHz
        }
    }
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Pen test", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            SupportingText("Hover or write on the page and press the pen buttons.")
            TelemetryRow("Tool", snapshot.lastToolType.name.lowercase(Locale.ROOT))
            TelemetryRow("Pressure", String.format(Locale.ROOT, "%.2f", snapshot.lastPressure))
            TelemetryRow("Tilt", String.format(Locale.ROOT, "%.0f°", snapshot.lastTiltDegrees))
            TelemetryRow("Buttons", "0x${snapshot.lastButtonStateMask.toString(16)}")
            TelemetryRow(
                "Rotation",
                snapshot.barrelRotationDegrees?.let { String.format(Locale.ROOT, "%.0f°", it) } ?: "not reported",
            )
            TelemetryRow(
                "Last key",
                snapshot.lastKeyCode?.let { FocusPenGesture.fromKeyCode(it)?.label ?: it.toString() } ?: "none",
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            TelemetryRow("Pen service", bridgeText(bridge))
            TelemetryRow("Display", if (refreshRate > 0f) String.format(Locale.ROOT, "%.0f Hz", refreshRate) else "unknown")
            TelemetryRow("Pen battery", battery?.let { "$it %" } ?: "not reported")
            TelemetryRow("Events / samples per s", String.format(Locale.ROOT, "%.0f / %.0f", diagnostics.eventsPerSecond, diagnostics.samplesPerSecond))
            TelemetryRow("Longest sample gap", "${diagnostics.maxSampleGapMs} ms")
            TelemetryRow("Dispatch delay p50 / p95", "${diagnostics.dispatchDelayP50Ms} / ${diagnostics.dispatchDelayP95Ms} ms")
            TelemetryRow(
                "Prediction",
                String.format(
                    Locale.ROOT, "%.1f ms, %.0f%% empty",
                    diagnostics.predictionHorizonMs, diagnostics.nullPredictionRate * 100f,
                ),
            )
            TelemetryRow(
                "Pressure p50 / p95 / max",
                String.format(Locale.ROOT, "%.2f / %.2f / %.2f", diagnostics.pressureP50, diagnostics.pressureP95, diagnostics.pressureMax),
            )
            TelemetryRow("Canceled lifts", diagnostics.canceledCount.toString())
            TelemetryRow(
                "Palm rejections",
                diagnostics.palmRejections.entries.sortedBy { it.key }.joinToString { "${it.key} ${it.value}" }.ifEmpty { "none" },
            )
        }
    }
}

private fun bridgeText(status: PenBridgeStatus): String = when (status.state) {
    PenBridgeStatus.State.INACTIVE -> "inactive"
    PenBridgeStatus.State.ACTIVE -> "active (${status.detail})"
    PenBridgeStatus.State.FAILED -> "failed (${status.detail})"
}

/**
 * Lets the writer write a few lines normally and measures their own pressure range, so that the
 * pressure curve of the premium and fountain pens uses the whole range the pen really delivers.
 */
@Composable
private fun PressureCalibrationCard() {
    val repository = (LocalContext.current.applicationContext as FlexNoteApplication).stylusPreferencesRepository
    val scope = rememberCoroutineScope()
    val stored by repository.calibratedFullPressure.collectAsStateWithLifecycle(initialValue = null)
    val histogram = remember { PressureHistogram() }
    val points = remember { mutableStateListOf<Offset?>() }
    var version by remember { mutableIntStateOf(0) }
    val result = remember(version) { PressureCalibrator.calibrate(histogram) }
    val lineColor = MaterialTheme.colorScheme.onSurface

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle("Pressure calibration")
        SupportingText(
            "Write a few words or lines with the pen as you normally do. Pressure then fills the " +
                "pen's line weight across your own range.",
        )
        SupportingText(
            stored?.let { String.format(Locale.ROOT, "Calibrated: full weight at pressure %.2f", it) } ?: "Not calibrated: default curve.",
        )
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(120.dp)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(10.dp))
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent()
                            for (change in event.changes) {
                                if (change.type != PointerType.Stylus && change.type != PointerType.Eraser) continue
                                if (change.pressed) {
                                    if (change.pressure > 0f) histogram.add(change.pressure)
                                    points.add(change.position)
                                    change.consume()
                                    version++
                                }
                                if (change.changedToUp()) points.add(null)
                            }
                        }
                    }
                },
        ) {
            var previous: Offset? = null
            @Suppress("UNUSED_EXPRESSION") version
            for (point in points) {
                val from = previous
                if (point != null && from != null) {
                    drawLine(lineColor, from, point, strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round)
                }
                previous = point
            }
        }
        val summary = result?.let {
            String.format(Locale.ROOT, "p5 %.2f, p95 %.2f, %d samples", it.p5, it.p95, it.sampleCount)
        } ?: "Keep writing: ${histogram.total} of ${PressureCalibrator.MIN_SAMPLES} samples."
        SupportingText(summary)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                enabled = result != null,
                onClick = {
                    val full = result?.fullPressure ?: return@Button
                    scope.launch { repository.setCalibratedFullPressure(full) }
                },
            ) { Text("Apply") }
            TextButton(onClick = {
                histogram.clear()
                points.clear()
                version++
            }) { Text("Clear") }
            if (stored != null) {
                TextButton(onClick = { scope.launch { repository.setCalibratedFullPressure(null) } }) {
                    Text("Reset calibration")
                }
            }
        }
    }
}

private const val DIAGNOSTICS_INTERVAL_MS = 500L

@Composable
private fun TelemetryRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth()) {
        Text(
            label,
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Text(value, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
    }
}

@Composable
private fun GestureRow(gesture: String, effect: String) {
    Row(modifier = Modifier.fillMaxWidth()) {
        Text(gesture, fontSize = 13.sp, modifier = Modifier.weight(1f))
        Text(effect, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
}

@Composable
private fun SupportingText(text: String) {
    Text(text, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
