package com.flexnote.ui.components

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/** Step-through control of Study tapes mode: reveal the next tape, hide it again, reveal all, exit. */
@Composable
fun TapeStudyBar(
    revealed: Int,
    total: Int,
    onRevealNext: () -> Unit,
    onHideAgain: () -> Unit,
    onRevealAll: () -> Unit,
    onExit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = 3.dp,
        shadowElevation = 4.dp,
        modifier = modifier,
    ) {
        Row(Modifier.padding(horizontal = 6.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            StudyButton(FlexIcons.EyeOff, "Hide again", onHideAgain, enabled = revealed > 0)
            Text(
                text = "$revealed / $total",
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier
                    .padding(horizontal = 8.dp)
                    .semantics { contentDescription = "$revealed of $total tapes revealed" },
            )
            StudyButton(FlexIcons.Eye, "Reveal next", onRevealNext, enabled = revealed < total, primary = true)
            TextButton(onClick = onRevealAll, enabled = revealed < total) { Text("Reveal all") }
            StudyButton(FlexIcons.Close, "Exit study mode", onExit)
        }
    }
}

@Composable
private fun StudyButton(icon: ImageVector, label: String, onClick: () -> Unit, enabled: Boolean = true, primary: Boolean = false) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(44.dp)) {
        Icon(
            icon,
            contentDescription = label,
            tint = if (primary && enabled) MaterialTheme.colorScheme.primary else androidx.compose.ui.graphics.Color.Unspecified,
        )
    }
}
