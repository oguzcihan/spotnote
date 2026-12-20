package com.flexnote.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.flexnote.core.domain.input.FountainPenSettings
import com.flexnote.core.domain.input.LineStyle
import com.flexnote.core.domain.input.PenPreset
import com.flexnote.core.domain.input.PenType
import com.flexnote.core.domain.input.PremiumPenSettings
import com.flexnote.ui.state.WorkspaceUiState
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

private val CARD_WIDTH = 390.dp
private val CARD_PADDING = 16.dp
private val CARET_HEIGHT = 9.dp
private val CARET_HALF_WIDTH = 10.dp

/** Steps of the thickness buttons for pens; other tools are wider and step by half a point. */
private const val PEN_STEP = 0.1f
private const val TOOL_STEP = 0.5f

private val BASIC_COLORS = listOf(0xFF0F172A, 0xFF1A56A0, 0xFFDC2626, 0xFF15803D).map { it.toInt() }
private val MARKER_COLORS = listOf(0xFFFDE047, 0xFF86EFAC, 0xFF93C5FD, 0xFFFDA4AF).map { it.toInt() }
private val MORE_COLORS = listOf(
    0xFF475569, 0xFF94A3B8, 0xFF7C3AED, 0xFFDB2777, 0xFFEA580C, 0xFFD97706,
    0xFF0D9488, 0xFF0EA5E9, 0xFF78350F, 0xFFFFFFFF, 0xFFD8B4FE, 0xFFFDBA74,
).map { it.toInt() }

/**
 * A white card under the tool that opened it, with a caret pointing at the tool. It is a popup of its own
 * (not a menu) so the caret can follow the tool even where the card is pushed in from the screen edge.
 */
@Composable
internal fun OptionsPopup(onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    var caretCenterPx by remember { mutableIntStateOf(0) }
    val provider = remember {
        object : PopupPositionProvider {
            override fun calculatePosition(
                anchorBounds: IntRect,
                windowSize: IntSize,
                layoutDirection: LayoutDirection,
                popupContentSize: IntSize,
            ): IntOffset {
                val x = (anchorBounds.center.x - popupContentSize.width / 2).coerceIn(0, max(0, windowSize.width - popupContentSize.width))
                caretCenterPx = anchorBounds.center.x - x
                return IntOffset(x, anchorBounds.bottom)
            }
        }
    }
    val surface = MaterialTheme.colorScheme.surface
    val maxHeight = (LocalConfiguration.current.screenHeightDp - 110).dp
    Popup(popupPositionProvider = provider, onDismissRequest = onDismiss, properties = PopupProperties(focusable = true)) {
        // The margin around the card holds its shadow, which a popup window would otherwise cut off.
        Column(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 20.dp)) {
            Canvas(Modifier.width(CARD_WIDTH).height(CARET_HEIGHT)) {
                val half = CARET_HALF_WIDTH.toPx()
                val cx = (caretCenterPx - 14.dp.toPx()).coerceIn(half + 12.dp.toPx(), size.width - half - 12.dp.toPx())
                drawPath(
                    Path().apply {
                        moveTo(cx - half, size.height + 1f)
                        lineTo(cx, 0f)
                        lineTo(cx + half, size.height + 1f)
                        close()
                    },
                    surface,
                )
            }
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = surface,
                shadowElevation = 12.dp,
                tonalElevation = 0.dp,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.width(CARD_WIDTH),
            ) {
                Column(
                    Modifier
                        .heightIn(max = maxHeight)
                        .verticalScroll(rememberScrollState())
                        .padding(CARD_PADDING),
                    content = content,
                )
            }
        }
    }
}

/** Everything the pen in hand can be set to. */
@Composable
internal fun PenOptionsCard(
    pen: PenPreset,
    recentColors: List<Int>,
    canDelete: Boolean,
    actions: TopBarActions,
    onOpenStylusSettings: () -> Unit,
    onDelete: () -> Unit,
) {
    PenTypeRow(pen) { type -> actions.onUpdateActivePen { it.copy(type = type) } }
    CardDivider(top = 4.dp)
    ThicknessSection("Pen thickness", pen.sizePt, WorkspaceUiState.PEN_SIZES, PEN_STEP, pen.colorArgb, actions.onSelectSize)
    CardDivider()
    SwitchRow(FlexIcons.Ruler, "Straight line", pen.straightLine) { on -> actions.onUpdateActivePen { it.copy(straightLine = on) } }
    Spacer(Modifier.height(12.dp))
    SectionLabel("Line type")
    Spacer(Modifier.height(6.dp))
    LineTypeRow(pen.lineStyle) { style -> actions.onUpdateActivePen { it.copy(lineStyle = style) } }
    CardDivider()
    StabilizationSection(pen.stabilization) { value -> actions.onUpdateActivePen { it.copy(stabilization = value) } }
    when (pen.type) {
        PenType.STANDARD -> Unit
        PenType.FOUNTAIN -> AdvancedSection { FountainPenOptions(pen.fountain, actions.onFountainPenChange) }
        PenType.PREMIUM -> AdvancedSection { PremiumPenOptions(pen.premium, actions.onPremiumPenChange) }
    }
    CardDivider()
    ColorSection(BASIC_COLORS, MORE_COLORS, pen.colorArgb, recentColors, actions.onSelectColor)
    Spacer(Modifier.height(16.dp))
    OutlinedButton(
        onClick = onDelete,
        enabled = canDelete,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, if (canDelete) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outlineVariant),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
        modifier = Modifier.fillMaxWidth().height(48.dp),
    ) {
        Icon(FlexIcons.Delete, contentDescription = null, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text("Delete")
    }
    Spacer(Modifier.height(10.dp))
    Button(
        onClick = onOpenStylusSettings,
        shape = RoundedCornerShape(12.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.onSurface,
            contentColor = MaterialTheme.colorScheme.surface,
        ),
        modifier = Modifier.fillMaxWidth().height(48.dp),
    ) { Text("Pen and stylus settings") }
}

/** Marker, shapes and text: thickness and colours, in the same card. */
@Composable
internal fun ToolOptionsCard(
    title: String,
    color: Int,
    size: Float,
    sizeRange: ClosedFloatingPointRange<Float>,
    isMarker: Boolean,
    recentColors: List<Int>,
    actions: TopBarActions,
) {
    Text(title, style = MaterialTheme.typography.titleSmall)
    Spacer(Modifier.height(10.dp))
    ThicknessSection("Thickness", size, sizeRange, TOOL_STEP, color, actions.onSelectSize)
    CardDivider()
    ColorSection(if (isMarker) MARKER_COLORS else BASIC_COLORS, MORE_COLORS, color, recentColors, actions.onSelectColor)
}

@Composable
private fun CardDivider(top: Dp = 14.dp) {
    Spacer(Modifier.height(top))
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    Spacer(Modifier.height(14.dp))
}

@Composable
private fun SectionLabel(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
}

private fun PenType.shortLabel(): String = when (this) {
    PenType.STANDARD -> "Standard"
    PenType.FOUNTAIN -> "Fountain"
    PenType.PREMIUM -> "Premium"
}

/** The three nibs, drawn large: the chosen one in the colour of the pen and raised, the others grey. */
@Composable
private fun PenTypeRow(pen: PenPreset, onSelect: (PenType) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
        PenType.entries.forEach { type ->
            val isSelected = type == pen.type
            Column(
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(role = Role.RadioButton, onClickLabel = "Use ${type.label}") { onSelect(type) }
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .semantics {
                        contentDescription = type.label
                        selected = isSelected
                    },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(Modifier.height(92.dp), contentAlignment = Alignment.BottomCenter) {
                    PenTip(
                        kind = type.tipKindForCard(),
                        colorArgb = if (isSelected) pen.colorArgb else colors.outlineVariant.toArgb(),
                        modifier = Modifier
                            .size(width = 44.dp, height = 68.dp)
                            .offset(y = if (isSelected) (-14).dp else 0.dp),
                    )
                }
                Text(
                    type.shortLabel(),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (isSelected) colors.onSurface else colors.onSurfaceVariant,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                )
            }
        }
    }
}

private fun PenType.tipKindForCard(): TipKind = when (this) {
    PenType.STANDARD -> TipKind.STANDARD
    PenType.FOUNTAIN -> TipKind.FOUNTAIN
    PenType.PREMIUM -> TipKind.PREMIUM
}

/** Label, a minus/plus stepper, a slider and a live preview of the stroke. */
@Composable
private fun ThicknessSection(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    step: Float,
    colorArgb: Int,
    onChange: (Float) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    fun snapped(raw: Float) = ((raw / step).roundToInt() * step).coerceIn(range.start, range.endInclusive)
    SectionLabel(label)
    Spacer(Modifier.height(6.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StepButton(FlexIcons.Minus, "Thinner", enabled = value > range.start + 1e-3f) { onChange(snapped(value - step)) }
                Box(
                    Modifier
                        .weight(1f)
                        .height(40.dp)
                        .padding(horizontal = 8.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.surfaceVariant),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "%.1f pt".format(value),
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.semantics { contentDescription = "$label %.1f points".format(value) },
                    )
                }
                StepButton(FlexIcons.Add, "Thicker", enabled = value < range.endInclusive - 1e-3f) { onChange(snapped(value + step)) }
            }
            Slider(
                value = value.coerceIn(range),
                onValueChange = { onChange(snapped(it)) },
                valueRange = range,
                modifier = Modifier.semantics { contentDescription = label },
            )
        }
        Spacer(Modifier.width(8.dp))
        StrokePreview(value, colorArgb)
    }
}

@Composable
private fun StepButton(icon: ImageVector, description: String, enabled: Boolean, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(40.dp)) {
        Icon(icon, contentDescription = description, modifier = Modifier.size(20.dp))
    }
}

/** A short stroke at the real width and colour; a light colour gets an outline so it never vanishes. */
@Composable
private fun StrokePreview(sizePt: Float, colorArgb: Int) {
    val outline = MaterialTheme.colorScheme.outlineVariant
    Box(
        Modifier
            .size(64.dp)
            .clip(RoundedCornerShape(12.dp))
            .border(1.dp, outline, RoundedCornerShape(12.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val width = min(sizePt.dp.toPx(), size.height - 8.dp.toPx()).coerceAtLeast(1f)
            val y = size.height / 2f
            val inset = 16.dp.toPx() + width / 2f
            drawLine(outline, Offset(inset, y), Offset(size.width - inset, y), strokeWidth = width + 1.5f.dp.toPx(), cap = StrokeCap.Round)
            drawLine(Color(colorArgb), Offset(inset, y), Offset(size.width - inset, y), strokeWidth = width, cap = StrokeCap.Round)
        }
    }
}

@Composable
private fun SwitchRow(icon: ImageVector, label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(10.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = null)
    }
}

/** Three boxes with a small wavy line each: solid, dashed, dotted. */
@Composable
private fun LineTypeRow(selected: LineStyle, onSelect: (LineStyle) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        LineStyle.entries.forEach { style ->
            val isSelected = style == selected
            Box(
                Modifier
                    .weight(1f)
                    .height(52.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .border(if (isSelected) 2.dp else 1.dp, if (isSelected) colors.primary else colors.outlineVariant, RoundedCornerShape(12.dp))
                    .clickable(role = Role.RadioButton, onClickLabel = "Use ${style.name.lowercase()} line") { onSelect(style) }
                    .semantics {
                        contentDescription = "${style.name.lowercase()} line"
                        this.selected = isSelected
                    },
                contentAlignment = Alignment.Center,
            ) {
                val ink = if (isSelected) colors.onSurface else colors.onSurfaceVariant
                Canvas(Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 12.dp)) {
                    val stroke = 3.dp.toPx()
                    val wave = Path().apply {
                        val steps = 48
                        for (i in 0..steps) {
                            val t = i / steps.toFloat()
                            val x = t * size.width
                            val y = size.height / 2f + sin(t * 2f * PI.toFloat()) * size.height * 0.38f
                            if (i == 0) moveTo(x, y) else lineTo(x, y)
                        }
                    }
                    val effect = when (style) {
                        LineStyle.SOLID -> null
                        LineStyle.DASHED -> PathEffect.dashPathEffect(floatArrayOf(stroke * 3f, stroke * 2f))
                        LineStyle.DOTTED -> PathEffect.dashPathEffect(floatArrayOf(0.01f, stroke * 2f))
                    }
                    drawPath(wave, ink, style = Stroke(stroke, cap = StrokeCap.Round, join = StrokeJoin.Round, pathEffect = effect))
                }
            }
        }
    }
}

@Composable
private fun StabilizationSection(value: Float, onChange: (Float) -> Unit) {
    val percent = (value * 100f).roundToInt()
    Row(verticalAlignment = Alignment.CenterVertically) {
        SectionLabel("Stabilization")
        Spacer(Modifier.weight(1f))
        Text("$percent%", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Slider(
        value = value,
        onValueChange = { onChange((it * 10f).roundToInt() / 10f) },
        steps = 9,
        modifier = Modifier.semantics { contentDescription = "Stabilization" },
    )
}

/** Pressure, nib and sharpness settings of the fountain and premium pens, folded away by default. */
@Composable
private fun AdvancedSection(content: @Composable ColumnScope.() -> Unit) {
    var isOpen by remember { mutableStateOf(false) }
    Spacer(Modifier.height(6.dp))
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(role = Role.Button, onClickLabel = if (isOpen) "Hide advanced settings" else "Show advanced settings") { isOpen = !isOpen }
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SectionLabel("Advanced")
        Spacer(Modifier.weight(1f))
        Icon(FlexIcons.Chevron, contentDescription = null, modifier = Modifier.size(20.dp).rotate(if (isOpen) 180f else 0f))
    }
    if (isOpen) Column(content = content)
}

/** Basic colours, more colours and a small picker on swipeable pages, with the recent colours below. */
@Composable
private fun ColorSection(
    basic: List<Int>,
    more: List<Int>,
    selected: Int,
    recent: List<Int>,
    onSelect: (Int) -> Unit,
) {
    val pager = rememberPagerState(pageCount = { 3 })
    SectionLabel(listOf("Basic colors", "More colors", "Custom color")[pager.currentPage])
    Spacer(Modifier.height(8.dp))
    HorizontalPager(state = pager, modifier = Modifier.fillMaxWidth().height(76.dp)) { page ->
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            when (page) {
                0 -> SwatchRow(basic, selected, onSelect, Arrangement.spacedBy(14.dp, Alignment.Start))
                1 -> SwatchRow(more, selected, onSelect, Arrangement.SpaceBetween)
                else -> CustomColorPicker(selected, onSelect)
            }
        }
    }
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.Center) {
        repeat(3) { index ->
            Box(
                Modifier
                    .padding(horizontal = 3.dp)
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(if (index == pager.currentPage) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outlineVariant),
            )
        }
    }
    Spacer(Modifier.height(14.dp))
    SectionLabel("Recent colors")
    Spacer(Modifier.height(8.dp))
    Box(Modifier.fillMaxWidth().height(38.dp), contentAlignment = Alignment.CenterStart) {
        if (recent.isEmpty()) {
            Text("Colors you use appear here", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            SwatchRow(recent, selected, onSelect, Arrangement.spacedBy(14.dp, Alignment.Start))
        }
    }
}

@Composable
private fun SwatchRow(colors: List<Int>, selected: Int, onSelect: (Int) -> Unit, arrangement: Arrangement.Horizontal) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = arrangement, verticalAlignment = Alignment.CenterVertically) {
        colors.forEach { argb -> Swatch(argb, argb == selected) { onSelect(argb) } }
    }
}

/** A round colour sample; the chosen one is larger, ringed and lifted. */
@Composable
private fun Swatch(colorArgb: Int, isSelected: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .size(width = 28.dp, height = 34.dp)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .semantics {
                contentDescription = "Color #%06X".format(colorArgb and 0xFFFFFF)
                selected = isSelected
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .offset(y = if (isSelected) (-3).dp else 0.dp)
                .size(if (isSelected) 30.dp else 24.dp)
                .border(if (isSelected) 2.5.dp else 1.dp, if (isSelected) colors.primary else colors.outline, CircleShape)
                .padding(if (isSelected) 3.5.dp else 0.dp)
                .clip(CircleShape)
                .background(Color(colorArgb)),
        )
    }
}

private val SHADES = listOf(0.25f to 1f, 0.5f to 1f, 0.75f to 1f, 1f to 1f, 1f to 0.8f, 1f to 0.6f, 1f to 0.4f, 0.6f to 0.3f)

/** A hue strip and, below it, shades of that hue; a tap on a shade uses it and adds it to the recent colours. */
@Composable
private fun CustomColorPicker(selected: Int, onSelect: (Int) -> Unit) {
    var hue by remember { mutableFloatStateOf(hueOf(selected)) }
    val rainbow = remember { Brush.horizontalGradient((0..6).map { Color.hsv(it * 60f, 1f, 1f) }) }
    var widthPx by remember { mutableIntStateOf(1) }
    val thumb = MaterialTheme.colorScheme.surface
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(26.dp)
                .clip(RoundedCornerShape(13.dp))
                .background(rainbow)
                .semantics { contentDescription = "Hue" }
                .pointerInput(Unit) { detectTapGestures { hue = (it.x / widthPx * 360f).coerceIn(0f, 360f) } }
                .pointerInput(Unit) {
                    detectDragGestures { change, _ ->
                        change.consume()
                        hue = (change.position.x / widthPx * 360f).coerceIn(0f, 360f)
                    }
                },
        ) {
            Canvas(Modifier.fillMaxSize()) {
                widthPx = max(1, size.width.toInt())
                val x = hue / 360f * size.width
                drawCircle(thumb, radius = 11.dp.toPx(), center = Offset(x.coerceIn(11.dp.toPx(), size.width - 11.dp.toPx()), size.height / 2f))
                drawCircle(Color.hsv(hue, 1f, 1f), radius = 8.dp.toPx(), center = Offset(x.coerceIn(11.dp.toPx(), size.width - 11.dp.toPx()), size.height / 2f))
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            SHADES.forEach { (s, v) ->
                val argb = Color.hsv(hue, s, v).toArgb()
                Swatch(argb, argb == selected) { onSelect(argb) }
            }
        }
    }
}

private fun hueOf(argb: Int): Float {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(argb, hsv)
    return hsv[0]
}

@Composable
internal fun FountainPenOptions(settings: FountainPenSettings, onChange: (FountainPenSettings) -> Unit) {
    SectionLabel("Pressure sensitivity")
    Slider(
        value = settings.pressureSensitivity,
        onValueChange = { onChange(settings.copy(pressureSensitivity = it)) },
        modifier = Modifier.semantics { contentDescription = "Pressure sensitivity" },
    )
    SectionLabel("Tip sharpness")
    Slider(
        value = settings.tipSharpness,
        onValueChange = { onChange(settings.copy(tipSharpness = it)) },
        modifier = Modifier.semantics { contentDescription = "Tip sharpness" },
    )
}

@Composable
internal fun PremiumPenOptions(settings: PremiumPenSettings, onChange: (PremiumPenSettings) -> Unit) {
    SectionLabel("Pressure sensitivity")
    Slider(
        value = settings.pressureSensitivity,
        onValueChange = { onChange(settings.copy(pressureSensitivity = it)) },
        modifier = Modifier.semantics { contentDescription = "Pressure sensitivity" },
    )
    SectionLabel("Nib angle  %.0f°".format(settings.nibAngleDegrees))
    Slider(
        value = settings.nibAngleDegrees,
        onValueChange = { onChange(settings.copy(nibAngleDegrees = it)) },
        valueRange = 0f..180f,
        modifier = Modifier.semantics { contentDescription = "Nib angle" },
    )
    OptionSwitchRow("Turn nib with the pen", settings.followBarrelRotation) { onChange(settings.copy(followBarrelRotation = it)) }
    OptionSwitchRow("Broader when tilted", settings.tiltShading) { onChange(settings.copy(tiltShading = it)) }
}

@Composable
private fun OptionSwitchRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = null)
    }
}
