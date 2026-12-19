package com.flexnote.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.BorderColor
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.Draw
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VerticalSplit
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flexnote.core.domain.model.DrawingTool

private val PEN_COLORS = listOf(
    0xFF0F172A.toInt(),
    0xFF1A56A0.toInt(),
    0xFFDC2626.toInt(),
    0xFF15803D.toInt(),
)

private val HIGHLIGHTER_COLORS = listOf(
    0xFFFDE047.toInt(),
    0xFF86EFAC.toInt(),
    0xFF93C5FD.toInt(),
    0xFFFDA4AF.toInt(),
)

/**
 * Tablet-first top annotation and workspace bar designed for single-row rapid switching.
 */
@Composable
fun FlexNoteTopBar(
    documentTitle: String,
    activeTool: DrawingTool,
    penColorArgb: Int,
    highlighterColorArgb: Int,
    canUndo: Boolean,
    canRedo: Boolean,
    isSplitViewEnabled: Boolean,
    isExporting: Boolean,
    onOpenPdfClick: () -> Unit,
    onSelectTool: (DrawingTool) -> Unit,
    onSelectPenColor: (Int) -> Unit,
    onSelectHighlighterColor: (Int) -> Unit,
    onUndoClick: () -> Unit,
    onRedoClick: () -> Unit,
    onToggleSplitView: () -> Unit,
    onExportPdfClick: () -> Unit,
    onOpenStylusSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = Color.White,
        shadowElevation = 2.dp,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(58.dp)
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            IconButton(onClick = onOpenPdfClick) {
                Icon(Icons.Default.FolderOpen, contentDescription = "Open PDF via SAF")
            }
            Text(
                text = documentTitle,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color(0xFF0F172A),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.width(148.dp),
            )

            VerticalDivider(modifier = Modifier.height(28.dp), color = Color(0xFFE2E8F0))

            ToolChip(
                selected = activeTool == DrawingTool.PEN,
                icon = Icons.Default.Draw,
                label = "Pen",
                onClick = { onSelectTool(DrawingTool.PEN) },
            )
            ToolChip(
                selected = activeTool == DrawingTool.HIGHLIGHTER,
                icon = Icons.Default.BorderColor,
                label = "Highlight",
                onClick = { onSelectTool(DrawingTool.HIGHLIGHTER) },
            )
            ToolChip(
                selected = activeTool == DrawingTool.ERASER,
                icon = Icons.Default.AutoFixHigh,
                label = "Eraser",
                onClick = { onSelectTool(DrawingTool.ERASER) },
            )
            ToolChip(
                selected = activeTool == DrawingTool.EXCERPT_SELECT,
                icon = Icons.Default.Crop,
                label = "Excerpt",
                onClick = { onSelectTool(DrawingTool.EXCERPT_SELECT) },
            )

            VerticalDivider(modifier = Modifier.height(28.dp), color = Color(0xFFE2E8F0))

            val palette = if (activeTool == DrawingTool.HIGHLIGHTER) HIGHLIGHTER_COLORS else PEN_COLORS
            val activeColor = if (activeTool == DrawingTool.HIGHLIGHTER) highlighterColorArgb else penColorArgb
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                palette.forEach { argb ->
                    ColorSwatchDot(
                        colorArgb = argb,
                        selected = activeColor == argb,
                        onClick = {
                            if (activeTool == DrawingTool.HIGHLIGHTER) {
                                onSelectHighlighterColor(argb)
                            } else {
                                onSelectPenColor(argb)
                            }
                        },
                    )
                }
            }

            VerticalDivider(modifier = Modifier.height(28.dp), color = Color(0xFFE2E8F0))

            IconButton(onClick = onUndoClick, enabled = canUndo) {
                Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = "Undo")
            }
            IconButton(onClick = onRedoClick, enabled = canRedo) {
                Icon(Icons.AutoMirrored.Filled.Redo, contentDescription = "Redo")
            }

            Spacer(Modifier.width(4.dp))

            FilterChip(
                selected = isSplitViewEnabled,
                onClick = onToggleSplitView,
                label = { Text("Notebook", fontSize = 12.sp) },
                leadingIcon = {
                    Icon(Icons.Default.VerticalSplit, contentDescription = null, modifier = Modifier.size(16.dp))
                },
            )

            IconButton(onClick = onExportPdfClick, enabled = !isExporting) {
                Icon(Icons.Default.Save, contentDescription = "Export flattened vector PDF")
            }
            IconButton(onClick = onOpenStylusSettings) {
                Icon(Icons.Default.Settings, contentDescription = "Stylus shortcuts and diagnostics")
            }
        }
    }
}

@Composable
private fun ToolChip(
    selected: Boolean,
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    Surface(
        color = if (selected) Color(0xFFD6E4F7) else Color(0xFFF8FAFC),
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier
            .clickable(onClick = onClick)
            .border(
                width = 1.dp,
                color = if (selected) Color(0xFF1A56A0) else Color(0xFFE2E8F0),
                shape = RoundedCornerShape(10.dp),
            ),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (selected) Color(0xFF0A2A52) else Color(0xFF475569),
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(4.dp))
            Text(
                text = label,
                fontSize = 12.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = if (selected) Color(0xFF0A2A52) else Color(0xFF334155),
            )
        }
    }
}

@Composable
private fun ColorSwatchDot(
    colorArgb: Int,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(if (selected) 26.dp else 22.dp)
            .clip(CircleShape)
            .background(Color(colorArgb))
            .border(
                width = if (selected) 2.5.dp else 1.dp,
                color = if (selected) Color(0xFF1A56A0) else Color(0xFF94A3B8),
                shape = CircleShape,
            )
            .clickable(onClick = onClick),
    )
}
