package com.spotnote.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.spotnote.core.domain.model.TextBoxRecord
import com.spotnote.ui.state.TextBoxDraft
import kotlin.math.abs

private val FONT_SIZES_PT = listOf(10f, 12f, 14f, 18f, 22f, 28f)

private val TEXT_COLORS = listOf(
    0xFF0F172A.toInt() to "Black",
    0xFF1A56A0.toInt() to "Blue",
    0xFFDC2626.toInt() to "Red",
    0xFF15803D.toInt() to "Green",
    0xFF7C3AED.toInt() to "Purple",
    0xFFEA580C.toInt() to "Orange",
)

/** Creates or edits a typed text box. Finishes with null when the edit is discarded. */
@Composable
fun TextBoxEditorDialog(
    draft: TextBoxDraft,
    onFinish: (TextBoxRecord?) -> Unit,
) {
    val record = draft.record
    var field by remember(record.textBoxId) {
        mutableStateOf(TextFieldValue(record.text, TextRange(record.text.length)))
    }
    var fontSizePt by remember(record.textBoxId) { mutableFloatStateOf(record.fontSizePt) }
    var colorArgb by remember(record.textBoxId) { mutableIntStateOf(record.colorArgb) }
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(record.textBoxId) { focusRequester.requestFocus() }

    // A palm resting beside the dialog must not throw away typed text.
    AlertDialog(
        onDismissRequest = { onFinish(null) },
        properties = DialogProperties(dismissOnClickOutside = false),
        title = { Text(if (draft.isNew) "Add text" else "Edit text") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = field,
                    onValueChange = { field = it },
                    placeholder = { Text("Type here") },
                    minLines = 3,
                    maxLines = 8,
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester),
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                ) {
                    FONT_SIZES_PT.forEach { size ->
                        FilterChip(
                            selected = abs(size - fontSizePt) < 0.01f,
                            onClick = { fontSizePt = size },
                            label = { Text("${size.toInt()} pt") },
                        )
                    }
                }
                Row(modifier = Modifier.horizontalScroll(rememberScrollState())) {
                    TEXT_COLORS.forEach { (argb, name) ->
                        ColorChoice(argb, name, isSelected = argb == colorArgb, onClick = { colorArgb = argb })
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onFinish(record.copy(text = field.text.trimEnd(), fontSizePt = fontSizePt, colorArgb = colorArgb))
                },
                enabled = !draft.isNew || field.text.isNotBlank(),
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            Row {
                if (!draft.isNew) {
                    TextButton(onClick = { onFinish(record.copy(text = "")) }) {
                        Text("Delete", color = MaterialTheme.colorScheme.error)
                    }
                }
                TextButton(onClick = { onFinish(null) }) { Text("Cancel") }
            }
        },
    )
}

@Composable
private fun ColorChoice(argb: Int, name: String, isSelected: Boolean, onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(44.dp)
            .clip(CircleShape)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .semantics {
                contentDescription = "$name text"
                selected = isSelected
            },
    ) {
        Box(
            modifier = Modifier
                .size(if (isSelected) 32.dp else 26.dp)
                .border(
                    width = if (isSelected) 3.dp else 1.dp,
                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                    shape = CircleShape,
                )
                .background(Color(argb).copy(alpha = 1f), CircleShape),
        )
    }
}
