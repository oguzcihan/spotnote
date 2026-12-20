package com.flexnote.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.flexnote.core.domain.model.DrawingTool

/**
 * Eraser, last tool, undo and redo for full screen, where the top bar is hidden. Also covers
 * tablets that suppress the hardware buttons of the pen.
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
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
        shape = RoundedCornerShape(24.dp),
        shadowElevation = 6.dp,
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onToggleEraser, modifier = Modifier.size(40.dp)) {
                Icon(
                    imageVector = Icons.Default.AutoFixHigh,
                    contentDescription = "Toggle Eraser",
                    tint = if (activeTool == DrawingTool.ERASER) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
            IconButton(onClick = onSwitchLastTool, modifier = Modifier.size(40.dp)) {
                Icon(
                    imageVector = Icons.Default.SwapHoriz,
                    contentDescription = "Switch to last tool",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = onUndo, enabled = canUndo, modifier = Modifier.size(40.dp)) {
                Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = "Undo")
            }
            IconButton(onClick = onRedo, enabled = canRedo, modifier = Modifier.size(40.dp)) {
                Icon(Icons.AutoMirrored.Filled.Redo, contentDescription = "Redo")
            }
        }
    }
}
