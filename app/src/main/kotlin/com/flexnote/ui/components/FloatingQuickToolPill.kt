package com.flexnote.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.flexnote.core.domain.model.DrawingTool

/**
 * Edge-docked fallback floating pill providing instant 1-tap access to Eraser toggle,
 * Last Tool swap, Undo, and Redo for Android tablets / ROMs (e.g. HyperOS configurations)
 * that suppress hardware stylus barrel button events.
 */
@Composable
fun FloatingQuickToolPill(
    activeTool: DrawingTool,
    canUndo: Boolean,
    canRedo: Boolean,
    onToggleEraser: () -> Unit,
    onSwitchLastTool: () -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = Color(0xF0FFFFFF),
        shape = RoundedCornerShape(24.dp),
        shadowElevation = 6.dp,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(vertical = 6.dp, horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            IconButton(onClick = onToggleEraser, modifier = Modifier.size(40.dp)) {
                Icon(
                    imageVector = Icons.Default.AutoFixHigh,
                    contentDescription = "Toggle Eraser",
                    tint = if (activeTool == DrawingTool.ERASER) Color(0xFF1A56A0) else Color(0xFF334155),
                )
            }
            IconButton(onClick = onSwitchLastTool, modifier = Modifier.size(40.dp)) {
                Icon(
                    imageVector = Icons.Default.SwapHoriz,
                    contentDescription = "Switch to last tool",
                    tint = Color(0xFF334155),
                )
            }
            HorizontalDivider(modifier = Modifier.padding(horizontal = 8.dp), color = Color(0xFFE2E8F0))
            IconButton(onClick = onUndo, enabled = canUndo, modifier = Modifier.size(40.dp)) {
                Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = "Undo")
            }
            IconButton(onClick = onRedo, enabled = canRedo, modifier = Modifier.size(40.dp)) {
                Icon(Icons.AutoMirrored.Filled.Redo, contentDescription = "Redo")
            }
        }
    }
}
