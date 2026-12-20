package com.spotnote.ui.library

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.spotnote.core.domain.model.DocumentRecord
import com.spotnote.core.domain.model.PageTemplate

internal sealed interface LibraryDialog {
    data object NewNotebook : LibraryDialog
    data class Rename(val document: DocumentRecord) : LibraryDialog
    data class Move(val documents: List<DocumentRecord>) : LibraryDialog
    data class Remove(val documents: List<DocumentRecord>) : LibraryDialog
}

@Composable
internal fun NewNotebookDialog(
    onCreate: (title: String, template: PageTemplate) -> Unit,
    onDismiss: () -> Unit,
) {
    var title by rememberSaveable { mutableStateOf("") }
    var template by rememberSaveable { mutableStateOf(PageTemplate.LINED) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New notebook") },
        text = {
            Column {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Title") },
                    placeholder = { Text("Untitled notebook") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(16.dp))
                TemplatePicker(template, onSelect = { template = it })
            }
        },
        confirmButton = { Button(onClick = { onCreate(title.trim(), template) }) { Text("Create") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Row of page previews, also used when a note document is created beside a PDF. */
@Composable
internal fun TemplatePicker(selected: PageTemplate, onSelect: (PageTemplate) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text("Page template", style = MaterialTheme.typography.labelLarge)
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            PageTemplate.entries.forEach { entry ->
                TemplateOption(entry, selected = entry == selected, onSelect = { onSelect(entry) })
            }
        }
    }
}

@Composable
private fun TemplateOption(template: PageTemplate, selected: Boolean, onSelect: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .selectable(selected = selected, role = Role.RadioButton, onClick = onSelect)
            .padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Canvas(
            modifier = Modifier
                .size(width = 66.dp, height = 92.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(Color.White)
                .border(
                    width = if (selected) 2.5.dp else 1.dp,
                    color = if (selected) colors.primary else colors.outline,
                    shape = RoundedCornerShape(6.dp),
                ),
        ) {
            val ink = Color(0xFF94A3B8)
            val stroke = 1.dp.toPx()
            val step = 9.dp.toPx()
            val margin = 8.dp.toPx()
            val w = size.width
            val h = size.height
            fun line(x1: Float, y1: Float, x2: Float, y2: Float) = drawLine(ink, Offset(x1, y1), Offset(x2, y2), stroke)
            fun steps(from: Float, until: Float) = generateSequence(from) { it + step }.takeWhile { it < until }
            when (template) {
                PageTemplate.BLANK -> Unit
                PageTemplate.LINED -> steps(margin * 2, h - margin).forEach { y -> line(margin, y, w - margin, y) }
                PageTemplate.GRID -> {
                    steps(step, w).forEach { x -> line(x, 0f, x, h) }
                    steps(step, h).forEach { y -> line(0f, y, w, y) }
                }
                PageTemplate.DOTTED -> steps(step, w).forEach { x ->
                    steps(step, h).forEach { y -> drawCircle(ink, radius = stroke, center = Offset(x, y)) }
                }
                PageTemplate.CORNELL -> {
                    val cue = w * 0.3f
                    val top = h * 0.14f
                    val summary = h * 0.8f
                    line(margin / 2, top, w - margin / 2, top)
                    line(cue, top, cue, summary)
                    line(margin / 2, summary, w - margin / 2, summary)
                    steps(top + step, summary - step / 2).forEach { y -> line(cue + margin / 2, y, w - margin / 2, y) }
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = template.label,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) colors.primary else colors.onSurfaceVariant,
        )
    }
}

@Composable
internal fun RenameDialog(document: DocumentRecord, onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    var name by rememberSaveable(document.documentId) { mutableStateOf(document.displayName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Rename") },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            Button(onClick = { onConfirm(name.trim()) }, enabled = name.isNotBlank()) { Text("Rename") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
internal fun MoveDialog(
    documents: List<DocumentRecord>,
    folders: List<String>,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val initial = documents.map { it.folderName }.distinct().singleOrNull().orEmpty()
    var folder by rememberSaveable(documents.map { it.documentId }) { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Move to folder") },
        text = {
            Column {
                OutlinedTextField(
                    value = folder,
                    onValueChange = { folder = it },
                    label = { Text("Folder") },
                    supportingText = { Text("Type a new name, or leave empty for no folder.") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (folders.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        folders.forEach { name ->
                            FilterChip(
                                selected = name == folder.trim(),
                                onClick = { folder = name },
                                label = { Text(name, maxLines = 1) },
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { Button(onClick = { onConfirm(folder.trim()) }) { Text("Move") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
internal fun RemoveDialog(documents: List<DocumentRecord>, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val single = documents.singleOrNull()
    val allNotebooks = documents.all { it.isNotebook }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                when {
                    single == null -> "Remove ${documents.size} documents?"
                    single.isNotebook -> "Delete notebook?"
                    else -> "Remove from library?"
                },
            )
        },
        text = {
            Text(
                when {
                    single == null ->
                        "Handwriting, text boxes and bookmarks in these documents are deleted. This cannot be undone. " +
                            "PDF files stay on your device; notebooks are deleted with their pages."
                    single.isNotebook ->
                        "“${single.displayName}” is deleted from this device with all its handwriting, text boxes " +
                            "and bookmarks. This cannot be undone."
                    else ->
                        "Your handwriting, text boxes and bookmarks in “${single.displayName}” are deleted. " +
                            "This cannot be undone. The PDF file itself stays on your device."
                },
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(if (single != null && allNotebooks) "Delete" else "Remove", color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
