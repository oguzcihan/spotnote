package com.flexnote.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flexnote.core.domain.input.EraserActivationMode
import com.flexnote.core.domain.input.StylusShortcutAction
import com.flexnote.core.domain.input.StylusShortcutConfig
import com.flexnote.core.domain.input.StylusTelemetrySnapshot

/**
 * Settings sheet for configuring hardware stylus button shortcuts, custom OEM `KeyEvent` bindings
 * (for Xiaomi Focus Pen / Smart Pen HyperOS quirks), live telemetry diagnostics, and the floating
 * quick-tool fallback pill.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StylusShortcutSettingsSheet(
    config: StylusShortcutConfig,
    telemetry: StylusTelemetrySnapshot,
    isListeningForCustomKey: Boolean,
    onUpdateConfig: (StylusShortcutConfig) -> Unit,
    onToggleListenForCustomKey: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "Stylus Shortcuts & Diagnostics",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = "Map active stylus barrel buttons or OEM KeyEvents. If your ROM suppresses button events, keep the Floating Quick-Tool Pill enabled.",
                fontSize = 13.sp,
                color = Color(0xFF475569),
            )

            ActionDropdownRow(
                label = "Primary Stylus Button",
                selected = config.primaryButtonAction,
                onSelected = { onUpdateConfig(config.copy(primaryButtonAction = it)) },
            )
            ActionDropdownRow(
                label = "Secondary Stylus Button",
                selected = config.secondaryButtonAction,
                onSelected = { onUpdateConfig(config.copy(secondaryButtonAction = it)) },
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Eraser Button Behavior", fontWeight = FontWeight.Medium, fontSize = 14.sp)
                    Text(config.eraserMode.label, fontSize = 12.sp, color = Color(0xFF64748B))
                }
                OutlinedButton(
                    onClick = {
                        val next = if (config.eraserMode == EraserActivationMode.HOLD_MOMENTARY_OR_HOVER_TOGGLE) {
                            EraserActivationMode.TOGGLE_ONLY
                        } else {
                            EraserActivationMode.HOLD_MOMENTARY_OR_HOVER_TOGGLE
                        }
                        onUpdateConfig(config.copy(eraserMode = next))
                    },
                ) {
                    Text("Switch")
                }
            }

            HorizontalDivider(color = Color(0xFFE2E8F0))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("OEM Stylus KeyCode Binding", fontWeight = FontWeight.Medium, fontSize = 14.sp)
                    Text(
                        text = if (isListeningForCustomKey) {
                            "Press your stylus hardware button now…"
                        } else {
                            config.customKeyCode?.let { "Bound to keyCode=$it (${config.customKeyAction.label})" }
                                ?: "Not bound (tap Capture to learn)"
                        },
                        fontSize = 12.sp,
                        color = if (isListeningForCustomKey) Color(0xFF1A56A0) else Color(0xFF64748B),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (config.customKeyCode != null) {
                        TextButton(onClick = { onUpdateConfig(config.copy(customKeyCode = null)) }) {
                            Text("Clear")
                        }
                    }
                    Button(onClick = onToggleListenForCustomKey) {
                        Text(if (isListeningForCustomKey) "Cancel" else "Capture")
                    }
                }
            }
            if (config.customKeyCode != null) {
                ActionDropdownRow(
                    label = "Custom KeyCode Action",
                    selected = config.customKeyAction,
                    onSelected = { onUpdateConfig(config.copy(customKeyAction = it)) },
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Floating Quick-Tool Pill (ROM Fallback)", fontWeight = FontWeight.Medium, fontSize = 14.sp)
                    Text("Dock a compact Eraser / Last Tool / Undo pill on screen", fontSize = 12.sp, color = Color(0xFF64748B))
                }
                Switch(
                    checked = config.showFloatingFallbackPill,
                    onCheckedChange = { onUpdateConfig(config.copy(showFloatingFallbackPill = it)) },
                )
            }

            HorizontalDivider(color = Color(0xFFE2E8F0))

            Surface(
                color = Color(0xFFF1F5F9),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Live Stylus Telemetry", fontWeight = FontWeight.SemiBold, fontSize = 12.sp, color = Color(0xFF334155))
                    Text(
                        text = "toolType=${telemetry.lastToolType}  buttonState=0x${telemetry.lastButtonStateMask.toString(16)}  keyCode=${telemetry.lastKeyCode ?: "—"}",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        color = Color(0xFF0F172A),
                    )
                    Text(
                        text = "pressure=${"%.2f".format(telemetry.lastPressure)}  tilt=${"%.1f".format(telemetry.lastTiltDegrees)}°",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        color = Color(0xFF0F172A),
                    )
                }
            }

            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun ActionDropdownRow(
    label: String,
    selected: StylusShortcutAction,
    onSelected: (StylusShortcutAction) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, fontWeight = FontWeight.Medium, fontSize = 14.sp)
        Column {
            OutlinedButton(onClick = { expanded = true }) {
                Text(selected.label, fontSize = 12.sp)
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
