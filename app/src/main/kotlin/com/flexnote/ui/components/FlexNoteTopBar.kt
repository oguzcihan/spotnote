package com.flexnote.ui.components

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.flexnote.core.data.preferences.ThemeMode
import com.flexnote.core.domain.input.FountainPenSettings
import com.flexnote.core.domain.layout.NotesPresentation
import com.flexnote.core.domain.input.PenPreset
import com.flexnote.core.domain.input.PenType
import com.flexnote.core.domain.input.PremiumPenSettings
import com.flexnote.core.domain.model.DrawingTool
import com.flexnote.ui.settings.ViewSettingsActions
import com.flexnote.ui.settings.ViewSettingsPopup
import com.flexnote.ui.state.WorkspaceUiState
import com.flexnote.ui.workspace.TabDragState
import com.flexnote.ui.workspace.draggableTab

internal class ToolSpec(val tool: DrawingTool, val label: String, val icon: ImageVector)

/** Erasing, selecting and adding, separated by hairlines so each group is found at a glance. */
private val TOOL_GROUPS = listOf(
    listOf(ToolSpec(DrawingTool.ERASER, "Eraser", FlexIcons.Eraser)),
    listOf(
        ToolSpec(DrawingTool.TEXT_SELECT, "Select", FlexIcons.Select),
        ToolSpec(DrawingTool.EXCERPT_SELECT, "Clip", FlexIcons.Clip),
        ToolSpec(DrawingTool.LASSO, "Lasso", FlexIcons.Lasso),
    ),
    listOf(
        ToolSpec(DrawingTool.SHAPE, "Shape", FlexIcons.Shape),
        ToolSpec(DrawingTool.MASK, "Tape", FlexIcons.Tape),
        ToolSpec(DrawingTool.TEXT_BOX, "Text", FlexIcons.TextBox),
    ),
)

/** Every configurable tool with its label and icon, for the bar and the "Customize toolbar" page. */
internal val TOOL_SPECS: Map<DrawingTool, ToolSpec> =
    (TOOL_GROUPS.flatten() + ToolSpec(DrawingTool.HIGHLIGHTER, "Marker", FlexIcons.Marker)).associateBy { it.tool }

private fun toolGroupIndex(tool: DrawingTool): Int =
    if (tool == DrawingTool.HIGHLIGHTER) -1 else TOOL_GROUPS.indexOfFirst { g -> g.any { it.tool == tool } }

/** Tools whose second tap opens colour, size or mode options instead of switching back. */
private val TOOLS_WITH_OPTIONS = setOf(DrawingTool.ERASER, DrawingTool.SHAPE, DrawingTool.TEXT_BOX, DrawingTool.HIGHLIGHTER, DrawingTool.MASK)

private val TAB_MIN_WIDTH = 120.dp
private val TAB_MAX_WIDTH = 240.dp

/** Everything the top bar can trigger, grouped to keep the composable signatures readable. */
class TopBarActions(
    val onOpenLibrary: () -> Unit,
    val onSelectTab: (String) -> Unit,
    val onCloseTab: (String) -> Unit,
    val onTogglePanel: () -> Unit,
    val onToggleBookmark: () -> Unit,
    val onToggleNotes: () -> Unit,
    val onToggleQuickNotes: () -> Unit,
    val onExport: () -> Unit,
    val onBackup: () -> Unit,
    val onRestore: () -> Unit,
    val onFullscreen: () -> Unit,
    val onOpenSettings: () -> Unit,
    val onThemeModeChange: (ThemeMode) -> Unit,
    val onSelectTool: (DrawingTool) -> Unit,
    val onSwitchLastTool: () -> Unit,
    val onSelectColor: (Int) -> Unit,
    val onSelectSize: (Float) -> Unit,
    val onPartialEraserChange: (Boolean) -> Unit,
    val onSelectPen: (String) -> Unit,
    val onAddPen: (PenType) -> Unit,
    val onRemovePen: (String) -> Unit,
    val onPremiumPenChange: (PremiumPenSettings) -> Unit,
    val onFountainPenChange: (FountainPenSettings) -> Unit,
    /** Changes the pen in hand: its type, line style, straight line or stabilization. */
    val onUpdateActivePen: ((PenPreset) -> PenPreset) -> Unit,
    val onUndo: () -> Unit,
    val onRedo: () -> Unit,
    val onHideAllTapes: () -> Unit,
    val onRevealAllTapes: () -> Unit,
    val onStudyTapes: () -> Unit,
    val onSetViewSettingsOpen: (Boolean) -> Unit,
    val viewSettings: ViewSettingsActions,
)

/** Two compact rows: tools on top, document tabs and view actions below. Hairlines instead of shadows. */
@Composable
fun FlexNoteTopBar(
    state: WorkspaceUiState,
    actions: TopBarActions,
    tabDrag: TabDragState,
    modifier: Modifier = Modifier,
    isWritingGuarded: Boolean = false,
) {
    Surface(color = MaterialTheme.colorScheme.surface, modifier = modifier.fillMaxWidth()) {
        Column {
            ToolRow(state, actions, isWritingGuarded)
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            TabRow(state, actions, tabDrag)
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
    }
}

@Composable
private fun ToolRow(state: WorkspaceUiState, actions: TopBarActions, isWritingGuarded: Boolean) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp)
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BarButton(FlexIcons.Back, "Library", actions.onOpenLibrary)
        BarButton(FlexIcons.Pages, "Page navigator", actions.onTogglePanel, active = state.sidePanel != null)
        BarButton(
            FlexIcons.QuickNote,
            "Quick notes",
            actions.onToggleQuickNotes,
            active = state.isSplitViewEnabled && state.effectiveNotesPresentation == NotesPresentation.FLOATING,
        )
        // The tools sit in the middle; they only scroll when many pens push them past the edges.
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            val toolScroll = rememberScrollState()
            Row(
                modifier = Modifier
                    .horizontalFadingEdge(toolScroll)
                    .horizontalScroll(toolScroll),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GroupDivider()
                val isPenTool = state.activeTool in PEN_TOOLS
                PenCase(state.pens, state.activePen.id, isPenTool, actions.onSelectPen, actions.onAddPen, slots = state.toolbarLayout.penSlots) { pen, dismiss ->
                    PenOptionsCard(
                        pen = pen,
                        recentColors = state.recentColors,
                        canDelete = state.pens.size > 1,
                        actions = actions,
                        onOpenStylusSettings = {
                            dismiss()
                            if (!state.isShortcutSettingsOpen) actions.onOpenSettings()
                        },
                        onDelete = {
                            dismiss()
                            actions.onRemovePen(pen.id)
                        },
                    )
                }
                var previousGroup = Int.MIN_VALUE
                state.toolbarLayout.tools.forEach { tool ->
                    val group = toolGroupIndex(tool)
                    if (group != previousGroup) GroupDivider()
                    previousGroup = group
                    key(tool) {
                        if (tool == DrawingTool.HIGHLIGHTER) MarkerButton(state, actions)
                        else TOOL_SPECS[tool]?.let { ToolButton(it, state, actions) }
                    }
                }
                GroupDivider()
            }
        }
        BarButton(FlexIcons.Undo, "Undo", actions.onUndo, enabled = state.undoRedoState.canUndo)
        BarButton(FlexIcons.Redo, "Redo", actions.onRedo, enabled = state.undoRedoState.canRedo)
        WritingGuardMark(isWritingGuarded)
        MoreMenu(state, actions)
    }
}

private val PEN_TOOLS = setOf(DrawingTool.PEN, DrawingTool.PREMIUM_PEN, DrawingTool.FOUNTAIN_PEN)

/**
 * A red lock while the pen keeps the system bars away. Not a button: the pen turns it on and off.
 * Its room is kept when it is off, so that the buttons do not shift while writing.
 */
@Composable
private fun WritingGuardMark(isOn: Boolean) {
    Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
        if (isOn) {
            Icon(FlexIcons.Lock, "Writing protection on", tint = WRITING_GUARD_RED, modifier = Modifier.size(18.dp))
        }
    }
}

private val WRITING_GUARD_RED = Color(0xFFD32F2F)

/** The highlighter is a coloured chisel tip like the pens; a second tap opens colour and size. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MarkerButton(state: WorkspaceUiState, actions: TopBarActions) {
    var isMenuOpen by remember { mutableStateOf(false) }
    val isActive = state.activeTool == DrawingTool.HIGHLIGHTER
    Box {
        TooltipBox(
            positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(spacingBetweenTooltipAndAnchor = 12.dp),
            tooltip = { PlainTooltip { Text("Marker") } },
            state = rememberTooltipState(),
        ) {
            InkTipButton(
                kind = TipKind.CHISEL,
                colorArgb = state.highlighterColorArgb,
                sizePt = state.highlighterSizePt,
                isActive = isActive,
                description = "Marker",
                onClickLabel = if (isActive) "Open marker options" else "Use marker",
            ) { if (isActive) isMenuOpen = true else actions.onSelectTool(DrawingTool.HIGHLIGHTER) }
        }
        ToolOptionsMenu(DrawingTool.HIGHLIGHTER, state, actions, isMenuOpen && isActive) { isMenuOpen = false }
    }
}

@Composable
private fun ToolButton(spec: ToolSpec, state: WorkspaceUiState, actions: TopBarActions) {
    var isMenuOpen by remember { mutableStateOf(false) }
    val isSelected = state.activeTool == spec.tool
    Box {
        BarButton(spec.icon, spec.label, onClick = {
            when {
                !isSelected -> actions.onSelectTool(spec.tool)
                spec.tool in TOOLS_WITH_OPTIONS -> isMenuOpen = true
                // Tapping the tool in hand goes back to the previous one.
                else -> actions.onSwitchLastTool()
            }
        }, active = isSelected, size = 40.dp)
        ToolOptionsMenu(spec.tool, state, actions, isMenuOpen && isSelected) { isMenuOpen = false }
    }
}

/** Colour, size or mode of a tool, opened by a second tap on it. */
@Composable
private fun ToolOptionsMenu(tool: DrawingTool, state: WorkspaceUiState, actions: TopBarActions, expanded: Boolean, onDismiss: () -> Unit) {
    if (tool !in TOOLS_WITH_OPTIONS) return
    if (tool == DrawingTool.MASK) {
        TapeMenu(expanded, onDismiss, actions)
        return
    }
    if (tool == DrawingTool.ERASER) {
        DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp).width(240.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    FilterChip(!state.isPartialEraser, { actions.onPartialEraserChange(false) }, { Text("Stroke") })
                    FilterChip(state.isPartialEraser, { actions.onPartialEraserChange(true) }, { Text("Partial") })
                }
                Slider(
                    value = state.eraserRadiusPt,
                    onValueChange = actions.onSelectSize,
                    valueRange = WorkspaceUiState.ERASER_SIZES,
                    modifier = Modifier.semantics { contentDescription = "Eraser size" },
                )
            }
        }
        return
    }
    if (!expanded) return
    OptionsPopup(onDismiss) {
        when (tool) {
            DrawingTool.HIGHLIGHTER ->
                ToolOptionsCard("Marker", state.highlighterColorArgb, state.highlighterSizePt, WorkspaceUiState.HIGHLIGHTER_SIZES, true, state.recentColors, actions)
            DrawingTool.SHAPE ->
                ToolOptionsCard("Shapes", state.shapeColorArgb, state.shapeSizePt, WorkspaceUiState.PEN_SIZES, false, state.recentColors, actions)
            DrawingTool.TEXT_BOX ->
                ToolOptionsCard("Text box", state.shapeColorArgb, state.shapeSizePt, WorkspaceUiState.PEN_SIZES, false, state.recentColors, actions)
            else -> Unit
        }
    }
}

/** Cover, uncover or quiz yourself on every tape of the focused document. */
@Composable
private fun TapeMenu(expanded: Boolean, onDismiss: () -> Unit, actions: TopBarActions) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        DropdownMenuItem(
            text = { Text("Hide all tapes") },
            leadingIcon = { Icon(FlexIcons.Tape, contentDescription = null) },
            onClick = { onDismiss(); actions.onHideAllTapes() },
        )
        DropdownMenuItem(
            text = { Text("Reveal all tapes") },
            leadingIcon = { Icon(FlexIcons.Eye, contentDescription = null) },
            onClick = { onDismiss(); actions.onRevealAllTapes() },
        )
        HorizontalDivider(Modifier.padding(vertical = 4.dp))
        DropdownMenuItem(
            text = { Text("Study tapes…") },
            leadingIcon = { Icon(FlexIcons.ChevronNext, contentDescription = null) },
            onClick = { onDismiss(); actions.onStudyTapes() },
        )
    }
}

/** Less frequent actions, with their names spelled out instead of icons to guess. */
@Composable
private fun MoreMenu(state: WorkspaceUiState, actions: TopBarActions) {
    var isOpen by remember { mutableStateOf(false) }
    Box {
        BarButton(
            FlexIcons.More,
            "More options",
            { isOpen = true },
            active = isOpen || state.isShortcutSettingsOpen || state.isViewSettingsOpen,
        )
        // Opened from this menu, so the popup is anchored to the ⋮ button.
        if (state.isViewSettingsOpen) {
            ViewSettingsPopup(state, actions.viewSettings, onDismiss = { actions.onSetViewSettingsOpen(false) })
        }
        DropdownMenu(expanded = isOpen, onDismissRequest = { isOpen = false }) {
            val isBookmarked = state.currentPageIndex in state.bookmarkedPages
            DropdownMenuItem(
                text = { Text(if (isBookmarked) "Remove bookmark" else "Bookmark this page") },
                leadingIcon = { Icon(if (isBookmarked) FlexIcons.BookmarkFilled else FlexIcons.Bookmark, contentDescription = null) },
                onClick = {
                    isOpen = false
                    actions.onToggleBookmark()
                },
            )
            DropdownMenuItem(
                text = { Text(if (state.isNotesDocked) "Hide notes side by side" else "Notes side by side") },
                leadingIcon = { Icon(FlexIcons.Notes, contentDescription = null) },
                onClick = {
                    isOpen = false
                    actions.onToggleNotes()
                },
            )
            DropdownMenuItem(
                text = { Text("Full screen") },
                leadingIcon = { Icon(FlexIcons.Fullscreen, contentDescription = null) },
                onClick = {
                    isOpen = false
                    actions.onFullscreen()
                },
            )
            DropdownMenuItem(
                text = { Text("View settings") },
                leadingIcon = { Icon(FlexIcons.ViewSettings, contentDescription = null) },
                onClick = {
                    isOpen = false
                    actions.onSetViewSettingsOpen(true)
                },
            )
            HorizontalDivider(Modifier.padding(vertical = 4.dp))
            DropdownMenuItem(
                text = { Text(if (state.isExporting) "Exporting…" else "Export annotated PDF") },
                leadingIcon = { Icon(FlexIcons.Export, contentDescription = null) },
                enabled = !state.isExporting,
                onClick = {
                    isOpen = false
                    actions.onExport()
                },
            )
            DropdownMenuItem(
                text = { Text("Study tapes") },
                leadingIcon = { Icon(FlexIcons.Tape, contentDescription = null) },
                onClick = {
                    isOpen = false
                    actions.onStudyTapes()
                },
            )
            DropdownMenuItem(
                text = { Text("Pen and stylus settings") },
                leadingIcon = { Icon(FlexIcons.Settings, contentDescription = null) },
                onClick = {
                    isOpen = false
                    actions.onOpenSettings()
                },
            )
            HorizontalDivider(Modifier.padding(vertical = 4.dp))
            DropdownMenuItem(
                text = { Text("Back up library…") },
                leadingIcon = { Icon(FlexIcons.Backup, contentDescription = null) },
                enabled = state.backupProgress == null,
                onClick = {
                    isOpen = false
                    actions.onBackup()
                },
            )
            DropdownMenuItem(
                text = { Text("Restore from backup…") },
                leadingIcon = { Icon(FlexIcons.Restore, contentDescription = null) },
                enabled = state.backupProgress == null,
                onClick = {
                    isOpen = false
                    actions.onRestore()
                },
            )
        }
    }
}

@Composable
private fun GroupDivider() {
    VerticalDivider(
        color = MaterialTheme.colorScheme.outlineVariant,
        modifier = Modifier
            .height(24.dp)
            .padding(horizontal = 3.dp),
    )
}

@Composable
private fun TabRow(state: WorkspaceUiState, actions: TopBarActions, tabDrag: TabDragState) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(36.dp)
            .padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxHeight()) {
            val count = state.openTabs.size.coerceAtLeast(1)
            val tabWidth = (maxWidth / count).coerceIn(TAB_MIN_WIDTH, TAB_MAX_WIDTH)
            val scroll = rememberScrollState()
            Row(Modifier.fillMaxHeight().horizontalScroll(scroll)) {
                state.openTabs.forEachIndexed { index, doc ->
                    key(doc.documentId) {
                        if (index > 0) {
                            VerticalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant,
                                modifier = Modifier.align(Alignment.CenterVertically).height(16.dp),
                            )
                        }
                        DocumentTab(
                            title = doc.displayName.removeSuffix(".pdf"),
                            selected = doc.documentId == state.activeDocument?.documentId,
                            onSelect = { actions.onSelectTab(doc.documentId) },
                            onClose = { actions.onCloseTab(doc.documentId) },
                            tabDrag = tabDrag,
                            documentId = doc.documentId,
                            modifier = Modifier.width(tabWidth),
                        )
                    }
                }
            }
        }
        TabListButton(state, actions)
    }
}

/** "8 ⌄": the number of open tabs, opening a list of all of them. */
@Composable
private fun TabListButton(state: WorkspaceUiState, actions: TopBarActions) {
    var isOpen by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    Box {
        Row(
            modifier = Modifier
                .height(32.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(if (isOpen) colors.secondaryContainer else Color.Transparent)
                .clickable(role = Role.Button, onClickLabel = "Show all tabs") { isOpen = true }
                .semantics { contentDescription = "Open tabs: ${state.openTabs.size}" }
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(state.openTabs.size.toString(), style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
            Icon(FlexIcons.Chevron, contentDescription = null, tint = colors.onSurfaceVariant, modifier = Modifier.size(18.dp))
        }
        DropdownMenu(expanded = isOpen, onDismissRequest = { isOpen = false }) {
            state.openTabs.forEach { doc ->
                val isCurrent = doc.documentId == state.activeDocument?.documentId
                val title = doc.displayName.removeSuffix(".pdf")
                DropdownMenuItem(
                    text = {
                        Text(
                            title,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (isCurrent) colors.primary else colors.onSurface,
                            modifier = Modifier.widthIn(max = 260.dp),
                        )
                    },
                    trailingIcon = {
                        IconButton(onClick = { actions.onCloseTab(doc.documentId) }, modifier = Modifier.size(32.dp)) {
                            Icon(FlexIcons.Close, "Close $title", Modifier.size(16.dp), tint = colors.onSurfaceVariant)
                        }
                    },
                    onClick = {
                        isOpen = false
                        actions.onSelectTab(doc.documentId)
                    },
                )
            }
        }
    }
}

/** Plain text tab: the active one reads in full contrast over a rounded primary underline. */
@Composable
private fun DocumentTab(
    title: String,
    selected: Boolean,
    onSelect: () -> Unit,
    onClose: () -> Unit,
    tabDrag: TabDragState,
    documentId: String,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val content = if (selected) colors.onSurface else colors.onSurfaceVariant
    var isMenuOpen by remember { mutableStateOf(false) }
    Box(modifier.fillMaxHeight()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight()
                .clickable(role = Role.Tab, onClick = onSelect)
                // Inside the click handler, so that a drag consumes the release first. A long press released in
                // place offers "Close tab" instead of dragging.
                .draggableTab(tabDrag, documentId, title, onLongPressTap = { isMenuOpen = true })
                .semantics { this.selected = selected }
                .padding(start = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = content,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onClose, modifier = Modifier.size(32.dp)) {
                Icon(FlexIcons.Close, "Close $title", Modifier.size(16.dp), tint = colors.onSurfaceVariant)
            }
        }
        if (selected) {
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 12.dp)
                    .fillMaxWidth()
                    .height(3.dp)
                    .background(colors.primary, RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp)),
            )
        }
        DropdownMenu(expanded = isMenuOpen, onDismissRequest = { isMenuOpen = false }) {
            DropdownMenuItem(
                text = { Text("Close tab") },
                leadingIcon = { Icon(FlexIcons.Close, contentDescription = null, modifier = Modifier.size(20.dp)) },
                onClick = {
                    isMenuOpen = false
                    onClose()
                },
            )
        }
    }
}

/** Fades the edges of a horizontally scrolling row that still has content beyond them. */
private fun Modifier.horizontalFadingEdge(scroll: ScrollState, width: Dp = 16.dp): Modifier =
    this
        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            val fade = width.toPx()
            if (scroll.canScrollBackward) {
                drawRect(
                    Brush.horizontalGradient(listOf(Color.Transparent, Color.Black), startX = 0f, endX = fade),
                    size = Size(fade, size.height),
                    blendMode = BlendMode.DstIn,
                )
            }
            if (scroll.canScrollForward) {
                drawRect(
                    Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), startX = size.width - fade, endX = size.width),
                    topLeft = Offset(size.width - fade, 0f),
                    size = Size(fade, size.height),
                    blendMode = BlendMode.DstIn,
                )
            }
        }

/** Icon button whose name shows on a long press or pen hover; an active one sits on a tinted rounded square. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BarButton(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
    active: Boolean = false,
    enabled: Boolean = true,
    // 38 dp keeps the full default tool set on one row in portrait next to the quick-notes button.
    size: Dp = 38.dp,
) {
    val colors = MaterialTheme.colorScheme
    TooltipBox(
        positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(spacingBetweenTooltipAndAnchor = 12.dp),
        tooltip = { PlainTooltip { Text(description) } },
        state = rememberTooltipState(),
    ) {
        val tint = when {
            !enabled -> colors.onSurface.copy(alpha = 0.38f)
            active -> colors.onSecondaryContainer
            else -> colors.onSurfaceVariant
        }
        Box(
            modifier = Modifier
                .size(size)
                .clip(RoundedCornerShape(10.dp))
                .background(if (active) colors.secondaryContainer else Color.Transparent)
                .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(imageVector = icon, contentDescription = description, tint = tint, modifier = Modifier.size(24.dp))
        }
    }
}
