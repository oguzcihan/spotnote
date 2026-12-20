package com.flexnote.ui.notebook

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.NoteAdd
import androidx.compose.material.icons.filled.Book
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.flexnote.core.domain.model.DocumentRecord
import com.flexnote.core.domain.model.PageTemplate
import com.flexnote.ui.library.TemplatePicker
import com.flexnote.ui.state.NotesMode
import kotlinx.coroutines.delay

private const val FAILURE_NOTICE_DELAY_MS = 600L

/** Switch between study cards and the note document, with the actions of the open note document. */
@Composable
fun NotesPaneHeader(
    mode: NotesMode,
    noteDocument: DocumentRecord?,
    onSelectMode: (NotesMode) -> Unit,
    onAddPage: () -> Unit,
    onChangeDocument: () -> Unit,
    onDetachDocument: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    /** Moves the notes into a floating window; null where the workspace is too narrow. */
    onFloat: (() -> Unit)? = null,
) {
    Column(modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)) {
        Row(
            modifier = Modifier.fillMaxWidth().height(52.dp).padding(start = 10.dp, end = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SingleChoiceSegmentedButtonRow(Modifier.width(128.dp).height(36.dp)) {
                NotesMode.entries.forEachIndexed { index, entry ->
                    SegmentedButton(
                        selected = entry == mode,
                        onClick = { onSelectMode(entry) },
                        shape = SegmentedButtonDefaults.itemShape(index, NotesMode.entries.size),
                        icon = {},
                    ) {
                        Text(entry.label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
                    }
                }
            }
            if (mode == NotesMode.DOCUMENT && noteDocument != null) {
                Text(
                    text = noteDocument.displayName,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                )
                if (noteDocument.isNotebook) {
                    IconButton(onClick = onAddPage, modifier = Modifier.size(40.dp)) {
                        Icon(Icons.AutoMirrored.Filled.NoteAdd, contentDescription = "Add page to note document")
                    }
                }
                Box {
                    var isMenuOpen by remember { mutableStateOf(false) }
                    IconButton(onClick = { isMenuOpen = true }, modifier = Modifier.size(40.dp)) {
                        Icon(Icons.Default.MoreVert, contentDescription = "Note document options")
                    }
                    DropdownMenu(expanded = isMenuOpen, onDismissRequest = { isMenuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text("Use another note document") },
                            onClick = {
                                isMenuOpen = false
                                onChangeDocument()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Detach from this document") },
                            onClick = {
                                isMenuOpen = false
                                onDetachDocument()
                            },
                        )
                    }
                }
            } else {
                Spacer(Modifier.weight(1f))
            }
            if (onFloat != null) {
                IconButton(onClick = onFloat, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.Default.PictureInPictureAlt, contentDescription = "Float notes over the document")
                }
            }
            IconButton(onClick = onClose, modifier = Modifier.size(40.dp)) {
                Icon(Icons.Default.Close, contentDescription = "Close split view")
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.secondaryContainer)
    }
}

/** Creates a note document for [owner] or attaches one of the existing [notebooks]. */
@Composable
fun NoteDocumentChooser(
    owner: DocumentRecord,
    notebooks: List<DocumentRecord>,
    isBusy: Boolean,
    onCreate: (title: String, template: PageTemplate) -> Unit,
    onPick: (documentId: String) -> Unit,
    onCancel: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    var title by rememberSaveable(owner.documentId) { mutableStateOf(defaultNoteTitle(owner.displayName)) }
    var template by rememberSaveable(owner.documentId) { mutableStateOf(PageTemplate.LINED) }
    LazyColumn(
        modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).imePadding(),
        contentPadding = PaddingValues(16.dp),
    ) {
        item {
            // The actions come first: a low pane, as in landscape, would hide them below the templates.
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("New note document", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                if (onCancel != null) TextButton(onClick = onCancel) { Text("Cancel") }
                Button(onClick = { onCreate(title, template) }, enabled = !isBusy) { Text("Create") }
            }
            Text(
                "Write beside this document. It opens together with it from now on.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("Title") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(16.dp))
            TemplatePicker(template, onSelect = { template = it })
        }
        if (notebooks.isNotEmpty()) {
            item {
                Spacer(Modifier.height(20.dp))
                Text("Or use an existing notebook", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(4.dp))
            }
            items(notebooks, key = { it.documentId }) { notebook ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = !isBusy) { onPick(notebook.documentId) }
                        .padding(vertical = 12.dp),
                ) {
                    Icon(Icons.Default.Book, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(12.dp))
                    Text(notebook.displayName, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Text(
                        "${notebook.pageCount} p.",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/** Shown while the attached note document opens, and when its file can not be read. */
@Composable
fun NoteDocumentUnavailable(isLoading: Boolean, onRetry: () -> Unit, onChoose: () -> Unit, modifier: Modifier = Modifier) {
    // Opening starts a moment after this appears; do not flash an error in between.
    val hasFailed by produceState(false, isLoading) {
        value = false
        if (!isLoading) {
            delay(FAILURE_NOTICE_DELAY_MS)
            value = true
        }
    }
    Box(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background), contentAlignment = Alignment.Center) {
        if (hasFailed) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                Text("The note document could not be opened.", textAlign = TextAlign.Center)
                TextButton(onClick = onRetry) { Text("Try again") }
                TextButton(onClick = onChoose) { Text("Use another note document") }
            }
        }
    }
}

internal fun defaultNoteTitle(documentName: String): String =
    documentName.trim().replace(Regex("\\.pdf$", RegexOption.IGNORE_CASE), "") + " notes"
