package com.flexnote.ui.components

import kotlin.math.abs
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flexnote.core.domain.input.PenPreset
import com.flexnote.core.domain.input.PenType
import java.util.Locale

/** Tip shapes drawn in the bar; the ink area carries the colour of the pen. */
internal enum class TipKind { STANDARD, FOUNTAIN, PREMIUM, CHISEL }

private val PenType.tipKind: TipKind
    get() = when (this) {
        PenType.STANDARD -> TipKind.STANDARD
        PenType.FOUNTAIN -> TipKind.FOUNTAIN
        PenType.PREMIUM -> TipKind.PREMIUM
    }

/** 0.5, 1, 2.5: the stored width without a trailing ".0". */
internal fun formatWidth(sizePt: Float): String {
    val rounded = Math.round(sizePt * 10f) / 10f
    return if (rounded == rounded.toInt().toFloat()) rounded.toInt().toString() else String.format(Locale.ROOT, "%.1f", rounded)
}

private const val MIN_TIP_CONTRAST = 0.08f

/** An upright tip on an 18 x 28 grid: a thin outlined body above, the ink in the lower part. */
@Composable
internal fun PenTip(kind: TipKind, colorArgb: Int, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val outline = colors.onSurfaceVariant
    val accent = colors.primary
    // Black ink on the dark bar (or white on the light one) would read as an empty tip: lift it towards the text colour.
    val inkColor = Color(colorArgb).let { ink ->
        if (abs(ink.luminance() - colors.surface.luminance()) < MIN_TIP_CONTRAST) lerp(ink, colors.onSurface, 0.35f) else ink
    }
    Canvas(modifier.size(width = 18.dp, height = 28.dp)) {
        val u = size.width / 18f
        val line = Stroke(width = 1.2f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val ink = inkColor
        fun poly(vararg p: Float): Path = Path().apply {
            moveTo(p[0] * u, p[1] * u)
            for (i in 2 until p.size step 2) lineTo(p[i] * u, p[i + 1] * u)
            close()
        }
        fun DrawScope.inkShape(path: Path) {
            drawPath(path, ink)
            drawPath(path, outline, style = line)
        }
        when (kind) {
            TipKind.STANDARD -> {
                drawPath(poly(5f, 1f, 13f, 1f, 13f, 12f, 5f, 12f), outline, style = line)
                inkShape(poly(5f, 12f, 13f, 12f, 10f, 26f, 8f, 26f))
            }
            TipKind.FOUNTAIN, TipKind.PREMIUM -> {
                drawPath(poly(6f, 1f, 12f, 1f, 12f, 9f, 6f, 9f), outline, style = line)
                inkShape(poly(5f, 9f, 13f, 9f, 15f, 16f, 9f, 27f, 3f, 16f))
                drawLine(outline, Offset(9f * u, 18f * u), Offset(9f * u, 26f * u), strokeWidth = 1f * u, cap = StrokeCap.Round)
                drawCircle(outline, radius = 1.2f * u, center = Offset(9f * u, 14.5f * u), style = Stroke(width = 1f * u))
                if (kind == TipKind.PREMIUM) {
                    // A spark in the free corner tells the premium nib apart.
                    drawPath(
                        poly(15f, 1f, 15.9f, 3.1f, 18f, 4f, 15.9f, 4.9f, 15f, 7f, 14.1f, 4.9f, 12f, 4f, 14.1f, 3.1f),
                        accent,
                    )
                }
            }
            TipKind.CHISEL -> {
                drawPath(poly(5f, 1f, 13f, 1f, 13f, 10f, 5f, 10f), outline, style = line)
                inkShape(poly(3f, 10f, 15f, 10f, 15f, 19f, 11f, 27f, 7f, 27f, 3f, 19f))
            }
        }
    }
}

/**
 * A tip with its width below. The active one is raised on a tinted background; [onClick] decides what a
 * second tap does.
 */
@Composable
internal fun InkTipButton(
    kind: TipKind,
    colorArgb: Int,
    sizePt: Float,
    isActive: Boolean,
    description: String,
    onClickLabel: String,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .padding(horizontal = 1.dp)
            .size(width = 34.dp, height = 46.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (isActive) colors.secondaryContainer else Color.Transparent)
            .clickable(role = Role.RadioButton, onClickLabel = onClickLabel, onClick = onClick)
            .semantics {
                contentDescription = description
                selected = isActive
            },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier.offset(y = if (isActive) (-3).dp else 0.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            PenTip(kind, colorArgb)
            Text(
                text = formatWidth(sizePt),
                fontSize = 9.sp,
                lineHeight = 11.sp,
                maxLines = 1,
                color = if (isActive) colors.onSurface else colors.onSurfaceVariant,
            )
        }
    }
}

/**
 * All pens side by side. A tap takes a pen; a tap on the pen in hand opens its [options].
 */
@Composable
internal fun PenCase(
    pens: List<PenPreset>,
    activePenId: String,
    isPenToolActive: Boolean,
    onSelect: (String) -> Unit,
    onAdd: (PenType) -> Unit,
    slots: Int = Int.MAX_VALUE,
    options: @Composable ColumnScope.(PenPreset, dismiss: () -> Unit) -> Unit,
) {
    // The pen in hand always stays visible; the rest wait behind a "+N" chip.
    val activeIndex = pens.indexOfFirst { it.id == activePenId }
    val shown = pens.filterIndexed { i, _ -> i < slots || i == activeIndex }
    val overflow = pens.filterNot { it in shown }
    Row(verticalAlignment = Alignment.CenterVertically) {
        shown.forEach { pen ->
            key(pen.id) {
                var isMenuOpen by remember { mutableStateOf(false) }
                val isActive = isPenToolActive && pen.id == activePenId
                Box {
                    InkTipButton(
                        kind = pen.type.tipKind,
                        colorArgb = pen.colorArgb,
                        sizePt = pen.sizePt,
                        isActive = isActive,
                        description = "%s, #%06X, %.1f pt".format(pen.type.label, pen.colorArgb and 0xFFFFFF, pen.sizePt),
                        onClickLabel = if (isActive) "Open pen options" else "Use this pen",
                    ) { if (isActive) isMenuOpen = true else onSelect(pen.id) }
                    if (isMenuOpen && isActive) {
                        OptionsPopup(onDismiss = { isMenuOpen = false }) { options(pen) { isMenuOpen = false } }
                    }
                }
            }
        }
        if (overflow.isNotEmpty()) OverflowPensButton(overflow, onSelect)
        if (pens.size < PenPreset.MAX_PENS) AddPenButton(onAdd)
    }
}

@Composable
private fun OverflowPensButton(pens: List<PenPreset>, onSelect: (String) -> Unit) {
    var isMenuOpen by remember { mutableStateOf(false) }
    Box {
        Box(
            Modifier
                .size(width = 40.dp, height = 34.dp)
                .clip(RoundedCornerShape(10.dp))
                .clickable(role = Role.Button, onClickLabel = "Show more pens") { isMenuOpen = true }
                .semantics { contentDescription = "${pens.size} more pens" },
            contentAlignment = Alignment.Center,
        ) {
            Text("+${pens.size}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        DropdownMenu(expanded = isMenuOpen, onDismissRequest = { isMenuOpen = false }) {
            pens.forEach { pen ->
                DropdownMenuItem(
                    text = { Text("%s, %.1f pt".format(pen.type.label, pen.sizePt)) },
                    leadingIcon = { PenTip(pen.type.tipKind, pen.colorArgb, Modifier.size(width = 18.dp, height = 28.dp)) },
                    onClick = {
                        isMenuOpen = false
                        onSelect(pen.id)
                    },
                )
            }
        }
    }
}

@Composable
private fun AddPenButton(onAdd: (PenType) -> Unit) {
    var isMenuOpen by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { isMenuOpen = true }, modifier = Modifier.size(34.dp)) {
            Icon(FlexIcons.Add, contentDescription = "Add pen", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(22.dp))
        }
        DropdownMenu(expanded = isMenuOpen, onDismissRequest = { isMenuOpen = false }) {
            PenType.entries.forEach { type ->
                DropdownMenuItem(
                    text = { Text(type.label) },
                    leadingIcon = { PenTip(type.tipKind, 0xFF64748B.toInt(), Modifier.size(width = 18.dp, height = 28.dp)) },
                    onClick = {
                        isMenuOpen = false
                        onAdd(type)
                    },
                )
            }
        }
    }
}
