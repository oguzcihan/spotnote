package com.spotnote.ui.notebook

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Link
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.spotnote.core.domain.model.ExcerptBacklink
import com.spotnote.core.domain.model.NoteBlock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private const val SAVE_DEBOUNCE_MS = 400L
private const val MAX_SNAPSHOT_PX = 1_200

/**
 * Study notes shown beside the page: free notes and clipped excerpts with tappable
 * `(documentId, pageIndex, rectPt)` backlinks to their source.
 */
@Composable
fun StudyNotebookPane(
    title: String,
    blocks: List<NoteBlock>,
    onAddNoteBlock: () -> Unit,
    onUpdateCommentary: (blockId: String, commentary: String) -> Unit,
    onDeleteBlock: (blockId: String) -> Unit,
    onBacklinkClick: (ExcerptBacklink) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .imePadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface)
                .padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = when (blocks.size) {
                        0 -> "No notes yet"
                        1 -> "1 note"
                        else -> "${blocks.size} notes"
                    },
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(onClick = onAddNoteBlock) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("Add note", maxLines = 1)
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.secondaryContainer)

        if (blocks.isEmpty()) {
            EmptyNotes()
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(blocks, key = { it.blockId }) { block ->
                    NoteBlockCard(
                        block = block,
                        onUpdateCommentary = { onUpdateCommentary(block.blockId, it) },
                        onDelete = { onDeleteBlock(block.blockId) },
                        onBacklinkClick = onBacklinkClick,
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyNotes() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Collect what matters", fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(6.dp))
        Text(
            text = "Select text with the Text tool or frame an area with Clip. Each note links back to its place on the page.",
            fontSize = 13.sp,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun NoteBlockCard(
    block: NoteBlock,
    onUpdateCommentary: (String) -> Unit,
    onDelete: () -> Unit,
    onBacklinkClick: (ExcerptBacklink) -> Unit,
) {
    var commentary by rememberSaveable(block.blockId) { mutableStateOf(block.commentaryText) }
    var isConfirmingDelete by remember { mutableStateOf(false) }
    val quote = block.quotedPdfText?.takeIf { it.isNotBlank() }

    SaveCommentary(block, commentary, onUpdateCommentary)

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondaryContainer),
    ) {
        Column(modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    val backlink = block.backlink
                    if (backlink != null) {
                        BacklinkBadge(backlink, onClick = { onBacklinkClick(backlink) })
                    } else {
                        Text(
                            text = "Note",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                IconButton(
                    onClick = {
                        val hasContent = commentary.isNotBlank() || quote != null || block.snapshotPath != null
                        if (hasContent) isConfirmingDelete = true else onDelete()
                    },
                    modifier = Modifier.size(44.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Delete,
                        contentDescription = "Delete note",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            block.snapshotPath?.let { ExcerptSnapshot(it) }
            quote?.let { QuoteBox(it) }

            OutlinedTextField(
                value = commentary,
                onValueChange = { commentary = it },
                placeholder = { Text("Add your notes…", fontSize = 14.sp) },
                textStyle = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.fillMaxWidth(),
                minLines = 2,
                maxLines = 10,
            )
        }
    }

    if (isConfirmingDelete) {
        AlertDialog(
            onDismissRequest = { isConfirmingDelete = false },
            title = { Text("Delete this note?") },
            text = { Text("The note and its clipped content will be removed. The document is not changed.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        isConfirmingDelete = false
                        onDelete()
                    },
                ) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { isConfirmingDelete = false }) { Text("Cancel") }
            },
        )
    }
}

/**
 * Saves after a typing pause, and at once when the card leaves the screen or the app stops. The
 * text field owns its text, so a late database echo can never undo newer keystrokes.
 */
@Composable
private fun SaveCommentary(block: NoteBlock, commentary: String, onSave: (String) -> Unit) {
    var lastSaved by remember(block.blockId) { mutableStateOf(block.commentaryText) }
    val currentText by rememberUpdatedState(commentary)
    val currentOnSave by rememberUpdatedState(onSave)

    fun flush() {
        if (currentText != lastSaved) {
            lastSaved = currentText
            currentOnSave(currentText)
        }
    }

    LaunchedEffect(commentary) {
        delay(SAVE_DEBOUNCE_MS)
        flush()
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { flush() }
    DisposableEffect(block.blockId) {
        onDispose { flush() }
    }
}

@Composable
private fun BacklinkBadge(backlink: ExcerptBacklink, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.primary,
        shape = RoundedCornerShape(20.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Default.Link,
                contentDescription = "Go to source",
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(4.dp))
            // Only the title shrinks; the page number always stays readable.
            Text(
                text = backlink.documentTitle,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            Text(
                text = " · p. ${backlink.pageIndex + 1}",
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun ExcerptSnapshot(path: String) {
    val bitmap by produceState<ImageBitmap?>(initialValue = null, path) {
        value = withContext(Dispatchers.IO) { decodeSampled(path) }
    }
    bitmap?.let {
        Surface(
            shape = RoundedCornerShape(8.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            color = Color.White,
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 8.dp),
        ) {
            Image(
                bitmap = it,
                contentDescription = "Clipped area",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 260.dp),
            )
        }
    }
}

@Composable
private fun QuoteBox(quote: String) {
    val context = LocalContext.current
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Text(
                text = quote,
                fontSize = 13.sp,
                fontStyle = FontStyle.Italic,
                maxLines = 8,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 10.dp, top = 10.dp, bottom = 10.dp),
            )
            IconButton(
                onClick = {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("Quote", quote))
                },
                modifier = Modifier.size(44.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.ContentCopy,
                    contentDescription = "Copy quote",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

private fun decodeSampled(path: String): ImageBitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(path, bounds)
    val largest = maxOf(bounds.outWidth, bounds.outHeight)
    if (largest <= 0) return null
    var sample = 1
    while (largest / sample > MAX_SNAPSHOT_PX) sample *= 2
    val options = BitmapFactory.Options().apply { inSampleSize = sample }
    return BitmapFactory.decodeFile(path, options)?.asImageBitmap()
}
