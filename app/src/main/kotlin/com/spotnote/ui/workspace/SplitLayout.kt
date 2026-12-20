package com.spotnote.ui.workspace

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.spotnote.core.domain.layout.SplitSide
import kotlin.math.roundToInt

private val DIVIDER_SIZE = 18.dp

/**
 * Shows [main] alone, or with [second] on the given [side].
 *
 * One layout covers all four sides on purpose: switching between a row and a column would recreate
 * the page views, and with them the native wet ink surfaces, on every change.
 */
@Composable
internal fun SplitLayout(
    side: SplitSide?,
    mainFraction: Float,
    onMainResized: (deltaPx: Float) -> Unit,
    modifier: Modifier = Modifier,
    main: @Composable () -> Unit,
    second: @Composable () -> Unit,
) {
    Layout(
        modifier = modifier,
        content = {
            Box(Modifier.fillMaxSize()) { main() }
            if (side != null) {
                SplitDivider(side, onMainResized)
                Box(Modifier.fillMaxSize()) { second() }
            }
        },
    ) { measurables, constraints ->
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        if (side == null) {
            val only = measurables[0].measure(Constraints.fixed(width, height))
            return@Layout layout(width, height) { only.place(0, 0) }
        }
        val divider = DIVIDER_SIZE.roundToPx()
        val total = if (side.isHorizontal) width else height
        val mainSize = ((total - divider) * mainFraction).roundToInt()
        val secondSize = total - divider - mainSize
        fun fixed(size: Int) =
            if (side.isHorizontal) Constraints.fixed(size, height) else Constraints.fixed(width, size)
        val mainPlaceable = measurables[0].measure(fixed(mainSize))
        val dividerPlaceable = measurables[1].measure(fixed(divider))
        val secondPlaceable = measurables[2].measure(fixed(secondSize))
        layout(width, height) {
            var position = 0
            val order = listOf(mainPlaceable to mainSize, dividerPlaceable to divider, secondPlaceable to secondSize)
            (if (side.isLeading) order.reversed() else order).forEach { (placeable, size) ->
                if (side.isHorizontal) placeable.place(position, 0) else placeable.place(0, position)
                position += size
            }
        }
    }
}

@Composable
private fun SplitDivider(side: SplitSide, onMainResized: (deltaPx: Float) -> Unit) {
    // The gesture must survive the recompositions it causes, hence only the side restarts it.
    val currentOnChange by rememberUpdatedState(onMainResized)
    Box(
        modifier = Modifier
            .background(MaterialTheme.colorScheme.secondaryContainer)
            .pointerInput(side) {
                detectDragGestures { change, drag ->
                    change.consume()
                    val along = if (side.isHorizontal) drag.x else drag.y
                    currentOnChange(if (side.isLeading) -along else along)
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            (if (side.isHorizontal) Modifier.size(4.dp, 48.dp) else Modifier.size(48.dp, 4.dp))
                .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f), RoundedCornerShape(2.dp)),
        )
    }
}
