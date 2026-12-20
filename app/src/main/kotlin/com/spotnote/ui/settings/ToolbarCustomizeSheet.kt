package com.spotnote.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.spotnote.core.domain.model.DrawingTool
import com.spotnote.core.domain.model.ToolbarLayout
import com.spotnote.ui.components.FlexIcons
import com.spotnote.ui.components.TOOL_SPECS

private val RemoveRed = Color(0xFFD93025)
private val AddGreen = Color(0xFF1E8E3E)

/** Page of the view-settings popup: pen slots, tool order and visibility. */
@Composable
internal fun ToolbarCustomizePage(
    layout: ToolbarLayout,
    actions: ViewSettingsActions,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        Row(Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(FlexIcons.Back, contentDescription = "Back") }
            Text("Customize toolbar", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            TextButton(onClick = {
                actions.onToolbarTools(ToolbarLayout.DEFAULT_TOOLS)
                actions.onToolbarPenSlots(ToolbarLayout.DEFAULT_PEN_SLOTS)
            }) { Text("Reset to default") }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        PenSlotsRow(layout.penSlots, actions.onToolbarPenSlots)
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        ToolList(layout.tools, actions.onToolbarTools, Modifier.heightIn(max = 440.dp))
    }
}

@Composable
private fun PenSlotsRow(slots: Int, onChange: (Int) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Pen slots", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            IconButton(onClick = { onChange(slots - 1) }, enabled = slots > ToolbarLayout.MIN_PEN_SLOTS) {
                Icon(FlexIcons.Minus, contentDescription = "Fewer pen slots")
            }
            Text("$slots", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 8.dp))
            IconButton(onClick = { onChange(slots + 1) }, enabled = slots < ToolbarLayout.MAX_PEN_SLOTS) {
                Icon(FlexIcons.Add, contentDescription = "More pen slots")
            }
        }
        Text(
            "Pens shown in the toolbar; extra pens scroll",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private val ROW_HEIGHT = 52.dp

@Composable
private fun ToolList(tools: List<DrawingTool>, onChange: (List<DrawingTool>) -> Unit, modifier: Modifier) {
    val listState = rememberLazyListState()
    // The order being dragged; committed to preferences only when the finger lifts.
    var draft by remember { mutableStateOf<List<DrawingTool>?>(null) }
    var dragging by remember { mutableStateOf<DrawingTool?>(null) }
    var dragDelta by remember { mutableFloatStateOf(0f) }
    var startOffset by remember { mutableFloatStateOf(0f) }
    val shown = draft ?: tools
    val hidden = ToolbarEdit.hidden(tools)

    LazyColumn(modifier, state = listState) {
        item(key = "header-shown") { SectionLabel("Shown in toolbar") }
        itemsIndexed(shown, key = { _, tool -> tool }) { index, tool ->
            val isDragged = dragging == tool
            val dragModifier = if (isDragged) {
                val info = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == tool }
                val shift = dragDelta + startOffset - (info?.offset ?: startOffset.toInt())
                Modifier.zIndex(1f).graphicsLayer { translationY = shift }
            } else {
                Modifier
            }
            ToolRow(
                tool = tool,
                isDragged = isDragged,
                leading = {
                    if (ToolbarEdit.canHide(tool)) {
                        CircleButton(RemoveRed, FlexIcons.Minus, "Hide ${TOOL_SPECS[tool]?.label}") {
                            onChange(ToolbarEdit.hide(tools, tool))
                        }
                    } else {
                        Box(Modifier.size(24.dp))
                    }
                },
                handle = Modifier.pointerInput(tool) {
                    detectDragGesturesAfterLongPress(
                        onDragStart = {
                            dragging = tool
                            dragDelta = 0f
                            startOffset = (listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == tool }?.offset ?: 0).toFloat()
                            draft = tools
                        },
                        onDrag = { change, amount ->
                            change.consume()
                            dragDelta += amount.y
                            val items = listState.layoutInfo.visibleItemsInfo
                            val current = items.firstOrNull { it.key == tool } ?: return@detectDragGesturesAfterLongPress
                            val center = startOffset + dragDelta + current.size / 2f
                            val target = items.firstOrNull { it.key != "header-shown" && it.key is DrawingTool && center >= it.offset && center < it.offset + it.size }
                            val order = draft ?: tools
                            val to = target?.let { order.indexOf(it.key) } ?: -1
                            val from = order.indexOf(tool)
                            if (to >= 0 && to != from) draft = ToolbarEdit.move(order, from, to)
                        },
                        onDragEnd = {
                            draft?.let { if (it != tools) onChange(it) }
                            dragging = null
                            draft = null
                        },
                        onDragCancel = {
                            dragging = null
                            draft = null
                        },
                    )
                },
                modifier = if (isDragged) dragModifier else Modifier.animateItem().then(dragModifier),
            )
        }
        if (hidden.isNotEmpty()) {
            item(key = "header-hidden") { SectionLabel("Hidden tools") }
            items(hidden, key = { "hidden-$it" }) { tool ->
                ToolRow(
                    tool = tool,
                    isDragged = false,
                    leading = {
                        CircleButton(AddGreen, FlexIcons.Add, "Show ${TOOL_SPECS[tool]?.label}") {
                            onChange(ToolbarEdit.show(tools, tool))
                        }
                    },
                    handle = null,
                    modifier = Modifier.animateItem(),
                )
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp),
    )
}

@Composable
private fun ToolRow(
    tool: DrawingTool,
    isDragged: Boolean,
    leading: @Composable () -> Unit,
    handle: Modifier?,
    modifier: Modifier,
) {
    val spec = TOOL_SPECS[tool] ?: return
    Row(
        modifier
            .fillMaxWidth()
            .height(ROW_HEIGHT)
            .background(if (isDragged) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surface)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        leading()
        Icon(spec.icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(24.dp))
        Text(spec.label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        if (handle != null) {
            Box(
                handle.size(40.dp).semantics { contentDescription = "Reorder ${spec.label}, long-press and drag" },
                contentAlignment = Alignment.Center,
            ) {
                Icon(FlexIcons.DragHandle, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun CircleButton(color: Color, icon: androidx.compose.ui.graphics.vector.ImageVector, description: String, onClick: () -> Unit) {
    Box(
        Modifier
            .size(24.dp)
            .clip(CircleShape)
            .background(color)
            .clickable(onClickLabel = description, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
    }
}
