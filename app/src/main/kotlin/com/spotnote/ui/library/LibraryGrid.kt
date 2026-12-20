package com.spotnote.ui.library

import android.graphics.BitmapFactory
import android.text.format.Formatter
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.spotnote.core.domain.model.DocumentRecord
import com.spotnote.ui.components.FlexIcons
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** What a card or row can do; every callback receives its document. */
internal class DocumentActions(
    val coverFile: (String) -> File,
    val onOpen: (DocumentRecord) -> Unit,
    val onToggleFavorite: (DocumentRecord) -> Unit,
    val onRename: (DocumentRecord) -> Unit,
    val onMove: (DocumentRecord) -> Unit,
    val onRemove: (DocumentRecord) -> Unit,
)

/** Multi-select state: while [isActive], taps toggle membership instead of opening. */
internal class SelectionState(
    val isActive: Boolean,
    val selectedIds: Set<String>,
    val onToggle: (String) -> Unit,
    val onStart: (String) -> Unit,
)

@Composable
private fun rememberCover(document: DocumentRecord, coverFile: (String) -> File): ImageBitmap? {
    // The cover is written shortly after a document is opened, so reload when the record changes.
    val cover by produceState<ImageBitmap?>(null, document.documentId, document.updatedAtEpochMs) {
        value = withContext(Dispatchers.IO) {
            val file = coverFile(document.documentId)
            if (file.exists()) BitmapFactory.decodeFile(file.path)?.asImageBitmap() else null
        }
    }
    return cover
}

/** Cover bitmap, or a thin-line placeholder icon, filling its parent. */
@Composable
internal fun CoverImage(document: DocumentRecord, coverFile: (String) -> File, modifier: Modifier = Modifier, iconSize: Dp = 40.dp) {
    val image = rememberCover(document, coverFile)
    Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
        if (image != null) {
            Image(
                bitmap = image,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alignment = Alignment.TopCenter,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Icon(
                imageVector = if (document.isNotebook) FlexIcons.Notebook else FlexIcons.Pdf,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(iconSize),
            )
        }
    }
}

@Composable
private fun rememberMeta(document: DocumentRecord): String {
    val context = LocalContext.current
    return remember(document.fileSizeBytes, document.updatedAtEpochMs) {
        metaText(document) { Formatter.formatShortFileSize(context, it) }
    }
}

@Composable
private fun FavouriteToggle(document: DocumentRecord, onToggle: () -> Unit, modifier: Modifier = Modifier, overlay: Boolean = false) {
    IconToggleButton(
        checked = document.isFavorite,
        onCheckedChange = { onToggle() },
        modifier = modifier
            .size(36.dp)
            .then(if (overlay) Modifier.background(MaterialTheme.colorScheme.surface.copy(alpha = 0.78f), CircleShape) else Modifier),
    ) {
        Icon(
            imageVector = if (document.isFavorite) FlexIcons.StarFilled else FlexIcons.Star,
            contentDescription = if (document.isFavorite) "Remove ${document.displayName} from favourites" else "Add ${document.displayName} to favourites",
            tint = if (document.isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
private fun DocumentMenu(document: DocumentRecord, actions: DocumentActions) {
    var isOpen by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { isOpen = true }, modifier = Modifier.size(36.dp)) {
            Icon(
                imageVector = FlexIcons.Chevron,
                contentDescription = "Options for ${document.displayName}",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
        DropdownMenu(expanded = isOpen, onDismissRequest = { isOpen = false }) {
            @Composable fun entry(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, run: () -> Unit) =
                DropdownMenuItem(
                    text = { Text(label) },
                    leadingIcon = { Icon(icon, contentDescription = null, Modifier.size(20.dp)) },
                    onClick = {
                        isOpen = false
                        run()
                    },
                )
            entry(if (document.isFavorite) "Unfavourite" else "Favourite", if (document.isFavorite) FlexIcons.Star else FlexIcons.StarFilled) {
                actions.onToggleFavorite(document)
            }
            entry("Rename", FlexIcons.Rename) { actions.onRename(document) }
            entry("Move to folder", FlexIcons.FolderMove) { actions.onMove(document) }
            entry("Remove", FlexIcons.Delete) { actions.onRemove(document) }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
private fun Modifier.openOrSelect(document: DocumentRecord, actions: DocumentActions, selection: SelectionState): Modifier =
    combinedClickable(
        onClick = { if (selection.isActive) selection.onToggle(document.documentId) else actions.onOpen(document) },
        onLongClick = { if (!selection.isActive) selection.onStart(document.documentId) },
    )

@Composable
internal fun DocumentGrid(
    documents: List<DocumentRecord>,
    actions: DocumentActions,
    selection: SelectionState,
    modifier: Modifier = Modifier,
) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 190.dp),
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 96.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        items(documents, key = { it.documentId }) { document ->
            DocumentCard(document, actions, selection)
        }
    }
}

@Composable
private fun DocumentCard(document: DocumentRecord, actions: DocumentActions, selection: SelectionState) {
    val isSelected = document.documentId in selection.selectedIds
    val meta = rememberMeta(document)
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = if (isSelected) {
            BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
        } else {
            BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        },
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .openOrSelect(document, actions, selection),
    ) {
        Box {
            CoverImage(document, actions.coverFile, Modifier.fillMaxWidth().aspectRatio(0.78f), iconSize = 44.dp)
            if (selection.isActive) {
                Checkbox(
                    checked = isSelected,
                    onCheckedChange = { selection.onToggle(document.documentId) },
                    modifier = Modifier.align(Alignment.TopStart).padding(2.dp),
                )
            } else {
                FavouriteToggle(
                    document = document,
                    onToggle = { actions.onToggleFavorite(document) },
                    modifier = Modifier.align(Alignment.TopEnd).padding(6.dp),
                    overlay = true,
                )
            }
        }
        if (document.pageCount > 0) {
            LinearProgressIndicator(
                progress = { ((document.lastPageIndex + 1).toFloat() / document.pageCount).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(3.dp),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
                drawStopIndicator = {},
            )
        }
        Row(modifier = Modifier.padding(start = 12.dp, top = 6.dp, bottom = 8.dp), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f).padding(top = 4.dp)) {
                Text(
                    text = document.title(),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    minLines = 2,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = meta,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = progressText(document),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            if (!selection.isActive) DocumentMenu(document, actions)
        }
    }
}

@Composable
internal fun DocumentList(
    documents: List<DocumentRecord>,
    actions: DocumentActions,
    selection: SelectionState,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 96.dp),
    ) {
        items(documents, key = { it.documentId }) { document ->
            DocumentRow(document, actions, selection)
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
        }
    }
}

@Composable
private fun DocumentRow(document: DocumentRecord, actions: DocumentActions, selection: SelectionState) {
    val isSelected = document.documentId in selection.selectedIds
    val meta = rememberMeta(document)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (isSelected) MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f) else androidx.compose.ui.graphics.Color.Transparent)
            .openOrSelect(document, actions, selection)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (selection.isActive) {
            Checkbox(checked = isSelected, onCheckedChange = { selection.onToggle(document.documentId) })
        }
        CoverImage(
            document,
            actions.coverFile,
            Modifier.size(width = 44.dp, height = 56.dp).clip(RoundedCornerShape(6.dp)),
            iconSize = 22.dp,
        )
        Column(Modifier.weight(1f)) {
            Text(
                text = document.title(),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "$meta · ${progressText(document)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (!selection.isActive) {
            FavouriteToggle(document, onToggle = { actions.onToggleFavorite(document) })
            DocumentMenu(document, actions)
        }
    }
}

@Composable
internal fun FolderGrid(
    folders: List<FolderSummary>,
    documents: List<DocumentRecord>,
    coverFile: (String) -> File,
    onOpenFolder: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 170.dp),
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 96.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        items(folders, key = { it.name }) { folder ->
            Card(
                onClick = { onOpenFolder(folder.name) },
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                val cover = documents.firstOrNull { it.documentId == folder.coverDocumentId }
                Box(Modifier.fillMaxWidth().aspectRatio(1.5f).background(MaterialTheme.colorScheme.surfaceVariant), Alignment.Center) {
                    if (cover != null) {
                        CoverImage(cover, coverFile, Modifier.fillMaxSize().padding(horizontal = 40.dp, vertical = 10.dp).clip(RoundedCornerShape(6.dp)))
                    }
                    Icon(
                        FlexIcons.Folder,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.align(Alignment.BottomStart).padding(8.dp).size(24.dp),
                    )
                }
                Column(Modifier.padding(12.dp)) {
                    Text(
                        text = folder.name,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = if (folder.count == 1) "1 document" else "${folder.count} documents",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
internal fun EmptyMessage(title: String, body: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(text = title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onBackground)
        Spacer(Modifier.height(8.dp))
        Text(
            text = body,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 380.dp),
        )
    }
}
