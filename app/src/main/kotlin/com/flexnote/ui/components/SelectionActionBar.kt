package com.flexnote.ui.components

import android.graphics.RectF
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.NoteAdd
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.BorderColor
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FormatUnderlined
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.StrikethroughS
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flexnote.ui.state.TextMarkup
import kotlin.math.roundToInt

private val LASSO_COLORS = listOf(
    0xFF0F172A.toInt() to "Black",
    0xFF1A56A0.toInt() to "Blue",
    0xFFDC2626.toInt() to "Red",
    0xFF15803D.toInt() to "Green",
    0xFFFDE047.toInt() to "Yellow",
)

/** Floats above the anchor when there is room, otherwise below; always kept inside the parent. */
@Composable
fun SelectionActionBar(
    anchorPx: RectF,
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit,
) {
    // The layout itself has no pointer input, so touches outside the bar reach the page.
    Layout(
        modifier = modifier,
        content = {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(14.dp),
                shadowElevation = 8.dp,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    content = content,
                )
            }
        },
    ) { measurables, constraints ->
        val margin = 8.dp.roundToPx()
        val gap = 10.dp.roundToPx()
        val bar = measurables.first().measure(
            constraints.copy(
                minWidth = 0,
                minHeight = 0,
                maxWidth = (constraints.maxWidth - 2 * margin).coerceAtLeast(0),
            ),
        )
        val maxX = (constraints.maxWidth - bar.width - margin).coerceAtLeast(margin)
        val maxY = (constraints.maxHeight - bar.height - margin).coerceAtLeast(margin)
        val x = (anchorPx.centerX() - bar.width / 2f).roundToInt().coerceIn(margin, maxX)
        val above = (anchorPx.top - bar.height - gap).roundToInt()
        val below = (anchorPx.bottom + gap).roundToInt()
        val y = (if (above >= margin) above else below).coerceIn(margin, maxY)
        layout(constraints.maxWidth, constraints.maxHeight) { bar.place(x, y) }
    }
}

@Composable
fun TextSelectionActions(
    highlightColorArgb: Int,
    onCopy: () -> Unit,
    onMarkUp: (TextMarkup) -> Unit,
    onAddToNotes: () -> Unit,
    /** Null where sticky notes can not be attached. */
    onStickyNote: (() -> Unit)? = null,
    onTranslate: () -> Unit,
    onLookUp: () -> Unit,
    onWebSearch: () -> Unit = {},
    textApps: List<TextApp> = emptyList(),
    onTextApp: (TextApp) -> Unit = {},
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        ActionButton(Icons.Default.ContentCopy, "Copy", onCopy)
        ActionButton(
            icon = Icons.Default.BorderColor,
            label = "Highlight",
            onClick = { onMarkUp(TextMarkup.HIGHLIGHT) },
            swatchArgb = highlightColorArgb,
        )
        ActionButton(Icons.Default.FormatUnderlined, "Underline", { onMarkUp(TextMarkup.UNDERLINE) })
        ActionButton(Icons.Default.StrikethroughS, "Strike", { onMarkUp(TextMarkup.STRIKETHROUGH) })
        ActionButton(Icons.Default.VisibilityOff, "Tape", { onMarkUp(TextMarkup.TAPE) })
        BarDivider()
        ActionButton(Icons.AutoMirrored.Filled.NoteAdd, "To notes", onAddToNotes)
        if (onStickyNote != null) ActionButton(FlexIcons.Sticky, "Sticky note", onStickyNote)
        ActionButton(Icons.Default.Translate, "Translate", onTranslate)
        ActionButton(Icons.AutoMirrored.Filled.MenuBook, "Look up", onLookUp)
        ActionButton(Icons.Default.Search, "Search", onWebSearch)
        if (textApps.isNotEmpty()) TextAppsButton(textApps, onTextApp)
    }
}

/** Every app that acts on selected text, as Android's own selection menu offers them. */
@Composable
private fun TextAppsButton(apps: List<TextApp>, onSelect: (TextApp) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        ActionButton(Icons.Default.MoreHoriz, "More", { expanded = true })
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            for (app in apps) {
                DropdownMenuItem(
                    text = { Text(app.label) },
                    leadingIcon = {
                        val icon = app.icon
                        if (icon != null) {
                            Image(bitmap = icon, contentDescription = null, modifier = Modifier.size(24.dp))
                        } else {
                            Icon(Icons.Default.Apps, contentDescription = null)
                        }
                    },
                    onClick = {
                        expanded = false
                        onSelect(app)
                    },
                )
            }
        }
    }
}

/** What to make of an area framed with Clip. */
@Composable
fun ClipActions(onStickyNote: () -> Unit, onToCards: () -> Unit, onDismiss: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        ActionButton(FlexIcons.Sticky, "Sticky note", onStickyNote)
        ActionButton(Icons.AutoMirrored.Filled.NoteAdd, "To cards", onToCards)
        BarDivider()
        ActionButton(FlexIcons.Close, "Dismiss", onDismiss)
    }
}

@Composable
fun LassoActions(
    onRecolor: (Int) -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        LASSO_COLORS.forEach { (argb, name) ->
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.Button) { onRecolor(argb) }
                    .semantics { contentDescription = "Recolor to $name" },
            ) {
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .background(Color(argb), CircleShape)
                        .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape),
                )
            }
        }
        BarDivider()
        ActionButton(Icons.Default.ContentCopy, "Duplicate", onDuplicate)
        ActionButton(Icons.Default.Delete, "Delete", onDelete, tint = MaterialTheme.colorScheme.error)
    }
}

@Composable
private fun BarDivider() {
    VerticalDivider(
        color = MaterialTheme.colorScheme.outline,
        modifier = Modifier
            .padding(horizontal = 4.dp)
            .height(28.dp),
    )
}

@Composable
private fun ActionButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    swatchArgb: Int? = null,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .widthIn(min = 52.dp)
            .padding(horizontal = 6.dp, vertical = 5.dp),
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
        if (swatchArgb != null) {
            Box(
                modifier = Modifier
                    .size(width = 20.dp, height = 3.dp)
                    .background(Color(swatchArgb)),
            )
        }
        Text(text = label, fontSize = 11.sp, color = tint, maxLines = 1)
    }
}
