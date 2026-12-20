package com.flexnote.ui.settings

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.flexnote.core.data.preferences.ThemeMode
import com.flexnote.core.domain.model.DrawingTool
import com.flexnote.core.domain.model.PageLayout
import com.flexnote.core.domain.model.PageTint
import com.flexnote.core.domain.model.ScrollAxis
import com.flexnote.ui.components.FlexIcons
import com.flexnote.ui.components.ThemeModeMenuItems
import com.flexnote.ui.state.WorkspaceUiState

/** Everything the view-settings popup can change. */
class ViewSettingsActions(
    val onThemeModeChange: (ThemeMode) -> Unit,
    val onScrollAxis: (ScrollAxis) -> Unit,
    val onPageLayout: (PageLayout) -> Unit,
    val onCoverAlone: (Boolean) -> Unit,
    val onPageTint: (PageTint) -> Unit,
    val onPressureWidth: (Boolean) -> Unit,
    val onHoldToSnap: (Boolean) -> Unit,
    val onTapeAnswerPopup: (Boolean) -> Unit,
    val onToolbarTools: (List<DrawingTool>) -> Unit,
    val onToolbarPenSlots: (Int) -> Unit,
)

/** Under the anchor, right edges aligned, kept inside the window. */
private class BelowAnchorEnd(private val gapPx: Int) : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        val x = (anchorBounds.right - popupContentSize.width).coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0))
        return IntOffset(x, anchorBounds.bottom + gapPx)
    }
}

/** Flexcil-style popup below the top-bar button: document view, pen behaviour, appearance. */
@Composable
fun ViewSettingsPopup(state: WorkspaceUiState, actions: ViewSettingsActions, onDismiss: () -> Unit) {
    var isCustomizing by remember { mutableStateOf(false) }
    Popup(
        popupPositionProvider = BelowAnchorEnd(gapPx = 8),
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true),
    ) {
        Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 3.dp,
            shadowElevation = 8.dp,
            modifier = Modifier.width(360.dp),
        ) {
            if (isCustomizing) {
                ToolbarCustomizePage(state.toolbarLayout, actions, onBack = { isCustomizing = false })
            } else {
                SettingsPage(state, actions, onCustomize = { isCustomizing = true })
            }
        }
    }
}

@Composable
private fun SettingsPage(state: WorkspaceUiState, actions: ViewSettingsActions, onCustomize: () -> Unit) {
    val v = state.viewSettings
    Column(Modifier.heightIn(max = 560.dp).verticalScroll(rememberScrollState()).padding(bottom = 12.dp)) {
        SectionTitle("Document")
        LabeledRow("Scroll direction") {
            Segmented(
                options = listOf(ScrollAxis.HORIZONTAL to ("Horizontal" to FlexIcons.ScrollHorizontal), ScrollAxis.VERTICAL to ("Vertical" to FlexIcons.ScrollVertical)),
                selected = v.scrollAxis,
                onSelect = actions.onScrollAxis,
            )
        }
        LabeledRow("Page layout") {
            Segmented(
                options = listOf(PageLayout.SINGLE to ("Single" to FlexIcons.PageSingle), PageLayout.SPREAD to ("Two pages" to FlexIcons.PageSpread)),
                selected = v.pageLayout,
                onSelect = actions.onPageLayout,
            )
        }
        SwitchRow("First page alone", v.coverAlone, actions.onCoverAlone, enabled = v.pageLayout == PageLayout.SPREAD)
        LabeledRow("Page colour") {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                PageTint.entries.forEach { tint -> TintSwatch(tint, tint == v.pageTint) { actions.onPageTint(tint) } }
            }
        }
        Divider()
        SectionTitle("Pen")
        NavigationRow("Customize toolbar", onCustomize)
        SwitchRow("Pressure-sensitive width", v.pressureWidth, actions.onPressureWidth)
        SwitchRow("Hold to straighten lines and shapes", v.holdToSnap, actions.onHoldToSnap)
        SwitchRow("Tape answer popup", v.tapeAnswerPopup, actions.onTapeAnswerPopup)
        Divider()
        SectionTitle("Appearance")
        ThemeModeMenuItems(state.themeMode, showLabel = false, onSelect = actions.onThemeModeChange)
    }
}

@Composable
private fun Divider() = HorizontalDivider(Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
    )
}

@Composable
private fun LabeledRow(label: String, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 6.dp))
        content()
    }
}

@Composable
private fun <T> Segmented(options: List<Pair<T, Pair<String, ImageVector>>>, selected: T, onSelect: (T) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        options.forEachIndexed { index, (value, labelAndIcon) ->
            SegmentedButton(
                selected = value == selected,
                onClick = { onSelect(value) },
                shape = SegmentedButtonDefaults.itemShape(index, options.size),
                icon = { Icon(labelAndIcon.second, contentDescription = null, Modifier.size(18.dp)) },
            ) { Text(labelAndIcon.first, maxLines = 1, style = MaterialTheme.typography.labelMedium) }
        }
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit, enabled: Boolean = true) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodyLarge,
            color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
            modifier = Modifier.weight(1f).padding(end = 12.dp),
        )
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}

@Composable
private fun NavigationRow(label: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Icon(FlexIcons.ChevronNext, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun PageTint.label() = when (this) {
    PageTint.NORMAL -> "Normal"
    PageTint.NIGHT -> "Night"
    PageTint.SEPIA -> "Sepia"
    PageTint.AUTO -> "Auto"
}

private val NORMAL_SWATCH = Color(0xFFFFFFFF)
private val NIGHT_SWATCH = Color(0xFF1C1F26)
private val SEPIA_SWATCH = Color(0xFFF1E4C8)

@Composable
private fun TintSwatch(tint: PageTint, isSelected: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier
            .clip(MaterialTheme.shapes.medium)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .semantics { selected = isSelected; contentDescription = "Page colour ${tint.label()}" }
            .padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(40.dp)
                .clip(CircleShape)
                .border(if (isSelected) 2.dp else 1.dp, if (isSelected) colors.primary else colors.outline, CircleShape),
        ) {
            Canvas(Modifier.size(40.dp)) {
                when (tint) {
                    PageTint.NORMAL -> drawRect(NORMAL_SWATCH)
                    PageTint.NIGHT -> drawRect(NIGHT_SWATCH)
                    PageTint.SEPIA -> drawRect(SEPIA_SWATCH)
                    PageTint.AUTO -> {
                        drawRect(NORMAL_SWATCH, size = Size(size.width / 2, size.height))
                        drawRect(NIGHT_SWATCH, topLeft = Offset(size.width / 2, 0f), size = Size(size.width / 2, size.height))
                    }
                }
            }
        }
        Text(
            tint.label(),
            style = MaterialTheme.typography.labelSmall,
            color = if (isSelected) colors.primary else colors.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}
