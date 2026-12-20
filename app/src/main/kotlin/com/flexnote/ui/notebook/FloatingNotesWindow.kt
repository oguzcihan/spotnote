package com.flexnote.ui.notebook

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Book
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flexnote.core.domain.layout.FloatRect
import com.flexnote.core.domain.layout.FloatingWindowBounds
import com.flexnote.core.domain.layout.FloatingWindowFractions
import com.flexnote.core.domain.model.DocumentRecord
import kotlin.math.roundToInt

private val HEADER_HEIGHT = 40.dp
private val HEADER_COLOR = Color(0xFF2A2B2E)
private val GRIP_SIZE = 28.dp

/**
 * A card over the workspace: dark header (drag to move), [content] below and a grip in the
 * bottom-right corner (drag to resize). [areaSize] is the workspace the card may not leave.
 *
 * The card swallows every touch inside it, so the reader underneath never sees them. The card is
 * composed after the reader and therefore above it; the wet ink surfaces of the page views are
 * `setZOrderOnTop` surfaces that are ordered among themselves by view order, so the one of this
 * card is above the reader's (see the notes in spec.md).
 */
@Composable
fun FloatingNotesWindow(
    areaSize: IntSize,
    bounds: FloatingWindowFractions,
    onBoundsChange: (FloatingWindowFractions) -> Unit,
    header: @Composable RowScope.() -> Unit,
    modifier: Modifier = Modifier,
    headerColor: Color = HEADER_COLOR,
    pageColor: Color = MaterialColor.page,
    /** The grip was dragged; moving the window only reports [onBoundsChange]. */
    onResized: (FloatRect) -> Unit = {},
    content: @Composable () -> Unit,
) {
    if (areaSize.width <= 0 || areaSize.height <= 0) return
    val density = LocalDensity.current
    val areaW = areaSize.width.toFloat()
    val areaH = areaSize.height.toFloat()
    val minW = with(density) { FloatingWindowBounds.MIN_WIDTH_DP.dp.toPx() }
    val minH = with(density) { FloatingWindowBounds.MIN_HEIGHT_DP.dp.toPx() }
    val stored = remember(bounds, areaW, areaH, minW, minH) { FloatingWindowBounds.toRect(bounds, areaW, areaH, minW, minH) }
    // While a drag runs the rect is kept here: the stored one only changes with the next recomposition.
    var live by remember { mutableStateOf<FloatRect?>(null) }
    val rect = live ?: stored
    val currentRect by rememberUpdatedState(rect)
    val reportResize by rememberUpdatedState(onResized)
    val publish by rememberUpdatedState { r: FloatRect -> onBoundsChange(FloatingWindowBounds.toFractions(r, areaW, areaH)) }

    Surface(
        shape = RoundedCornerShape(12.dp),
        shadowElevation = 12.dp,
        color = pageColor,
        modifier = modifier
            .offset { IntOffset(rect.left.roundToInt(), rect.top.roundToInt()) }
            // A non-clickable Material3 Surface already blocks touches from reaching the reader below.
            // Consuming events here as well would make the header and grip drags cancel at touch slop.
            .size(with(density) { rect.width.toDp() }, with(density) { rect.height.toDp() }),
    ) {
        Box(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize()) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(HEADER_HEIGHT)
                        .background(headerColor)
                        .pointerInput(areaW, areaH) {
                            detectDragGestures(
                                onDragStart = { live = currentRect },
                                onDragEnd = { live = null },
                                onDragCancel = { live = null },
                            ) { change, drag ->
                                change.consume()
                                val moved = FloatingWindowBounds.move(currentRect, drag.x, drag.y, areaW, areaH)
                                live = moved
                                publish(moved)
                            }
                        },
                    verticalAlignment = Alignment.CenterVertically,
                ) { header() }
                Box(Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(bottomStart = 12.dp, bottomEnd = 12.dp))) {
                    content()
                }
            }
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .size(GRIP_SIZE)
                    .pointerInput(areaW, areaH, minW, minH) {
                        detectDragGestures(
                            onDragStart = { live = currentRect },
                            onDragEnd = { live = null },
                            onDragCancel = { live = null },
                        ) { change, drag ->
                            change.consume()
                            val resized = FloatingWindowBounds.resize(currentRect, drag.x, drag.y, areaW, areaH, minW, minH)
                            live = resized
                            publish(resized)
                            reportResize(resized)
                        }
                    },
            ) {
                // Two diagonal ticks, like a window grip.
                androidx.compose.foundation.Canvas(Modifier.fillMaxSize().padding(8.dp)) {
                    val c = Color(0x99000000)
                    val w = 1.5.dp.toPx()
                    drawLine(c, Offset(size.width, size.height * 0.2f), Offset(size.width * 0.2f, size.height), w)
                    drawLine(c, Offset(size.width, size.height * 0.6f), Offset(size.width * 0.6f, size.height), w)
                }
            }
        }
    }
}

private object MaterialColor {
    val page = Color(0xFFFFFFFF)
}

/** Header of the floating notes window: expand, pages, title with notebook menu, close. */
@Composable
fun RowScope.FloatingNotesHeader(
    title: String,
    notebooks: List<DocumentRecord>,
    canShowPages: Boolean,
    onExpand: () -> Unit,
    onPages: () -> Unit,
    onAddPage: () -> Unit,
    onPickNotebook: (documentId: String) -> Unit,
    onNewNotebook: () -> Unit,
    onShowCards: () -> Unit,
    onDetach: (() -> Unit)?,
    onClose: () -> Unit,
) {
    val tint = Color.White
    IconButton(onClick = onExpand, modifier = Modifier.size(HEADER_HEIGHT)) {
        Icon(Icons.Default.OpenInFull, "Dock notes beside the document", tint = tint, modifier = Modifier.size(18.dp))
    }
    IconButton(onClick = onPages, enabled = canShowPages, modifier = Modifier.size(HEADER_HEIGHT)) {
        Icon(
            Icons.Default.GridView,
            "Notebook pages",
            tint = if (canShowPages) tint else tint.copy(alpha = 0.4f),
            modifier = Modifier.size(18.dp),
        )
    }
    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
        var isMenuOpen by remember { mutableStateOf(false) }
        Row(
            Modifier.clip(RoundedCornerShape(8.dp)).clickable { isMenuOpen = true }.padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                title,
                color = tint,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            Icon(Icons.Default.KeyboardArrowDown, "Choose notebook", tint = tint, modifier = Modifier.size(18.dp))
        }
        DropdownMenu(expanded = isMenuOpen, onDismissRequest = { isMenuOpen = false }) {
            notebooks.forEach { notebook ->
                DropdownMenuItem(
                    text = { Text(notebook.displayName, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    leadingIcon = { Icon(Icons.Default.Book, null) },
                    onClick = {
                        isMenuOpen = false
                        onPickNotebook(notebook.documentId)
                    },
                )
            }
            if (notebooks.isNotEmpty()) HorizontalDivider()
            DropdownMenuItem(text = { Text("New notebook…") }, onClick = { isMenuOpen = false; onNewNotebook() })
            DropdownMenuItem(text = { Text("Study cards") }, onClick = { isMenuOpen = false; onShowCards() })
            if (onDetach != null) {
                DropdownMenuItem(text = { Text("Detach from this document") }, onClick = { isMenuOpen = false; onDetach() })
            }
        }
    }
    IconButton(onClick = onAddPage, enabled = canShowPages, modifier = Modifier.size(HEADER_HEIGHT)) {
        Icon(
            Icons.Default.Add,
            "Add notebook page",
            tint = if (canShowPages) tint else tint.copy(alpha = 0.4f),
            modifier = Modifier.size(20.dp),
        )
    }
    IconButton(onClick = onClose, modifier = Modifier.size(HEADER_HEIGHT)) {
        Icon(Icons.Default.Close, "Close notes", tint = tint, modifier = Modifier.size(18.dp))
    }
}
