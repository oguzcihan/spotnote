package com.flexnote.ui.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.flexnote.core.data.preferences.ThemeMode
import com.flexnote.core.domain.model.DocumentRecord
import com.flexnote.ui.components.FlexIcons
import com.flexnote.ui.components.ThemeModeMenuItems
import java.io.File

internal enum class LibraryPage { DOCUMENTS, FOLDERS }

internal val RAIL_WIDTH = 280.dp

/** Search, Documents / Folders, a Recent / Favourites quick list and the settings menu. */
@Composable
internal fun LibraryRail(
    query: String,
    onQueryChange: (String) -> Unit,
    page: LibraryPage,
    onPageChange: (LibraryPage) -> Unit,
    documents: List<DocumentRecord>,
    coverFile: (String) -> File,
    onOpenDocument: (String) -> Unit,
    onBackup: () -> Unit,
    onRestore: () -> Unit,
    isBackupBusy: Boolean,
    themeMode: ThemeMode,
    onThemeModeChange: (ThemeMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    var showFavourites by rememberSaveable { mutableStateOf(false) }
    val quickList = remember(documents, showFavourites) { railDocuments(documents, showFavourites) }
    Column(modifier.fillMaxHeight().width(RAIL_WIDTH).padding(top = 12.dp)) {
        OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            placeholder = { Text("Search", maxLines = 1) },
            leadingIcon = { Icon(FlexIcons.Search, contentDescription = null, Modifier.size(20.dp)) },
            trailingIcon = if (query.isEmpty()) {
                null
            } else {
                {
                    IconButton(onClick = { onQueryChange("") }) {
                        Icon(FlexIcons.Close, contentDescription = "Clear search", Modifier.size(18.dp))
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
        )
        Column(Modifier.padding(horizontal = 8.dp, vertical = 8.dp)) {
            RailItem("Documents", FlexIcons.Documents, selected = page == LibraryPage.DOCUMENTS) { onPageChange(LibraryPage.DOCUMENTS) }
            RailItem("Folders", FlexIcons.Folder, selected = page == LibraryPage.FOLDERS) { onPageChange(LibraryPage.FOLDERS) }
        }
        HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp)) {
            listOf("Recent" to false, "Favourites" to true).forEachIndexed { index, (label, favourites) ->
                SegmentedButton(
                    selected = showFavourites == favourites,
                    onClick = { showFavourites = favourites },
                    shape = SegmentedButtonDefaults.itemShape(index, 2),
                    icon = {},
                ) { Text(label, maxLines = 1, style = MaterialTheme.typography.labelLarge) }
            }
        }
        if (quickList.isEmpty()) {
            Text(
                text = if (showFavourites) "Star a document to find it here." else "Nothing opened yet.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f).padding(horizontal = 20.dp, vertical = 8.dp),
            )
        } else {
            LazyColumn(Modifier.weight(1f), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp)) {
                items(quickList, key = { it.documentId }) { document ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onOpenDocument(document.documentId) }
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CoverImage(document, coverFile, Modifier.size(width = 30.dp, height = 40.dp).clip(RoundedCornerShape(4.dp)), iconSize = 16.dp)
                        Text(
                            text = document.title(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
        HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
        RailSettings(onBackup, onRestore, isBackupBusy, themeMode, onThemeModeChange)
    }
}

@Composable
private fun RailItem(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, selected: Boolean, onClick: () -> Unit) {
    NavigationDrawerItem(
        label = { Text(label) },
        icon = { Icon(icon, contentDescription = null, Modifier.size(22.dp)) },
        selected = selected,
        onClick = onClick,
        modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding),
    )
}

@Composable
private fun RailSettings(
    onBackup: () -> Unit,
    onRestore: () -> Unit,
    isBackupBusy: Boolean,
    themeMode: ThemeMode,
    onThemeModeChange: (ThemeMode) -> Unit,
) {
    var isOpen by remember { mutableStateOf(false) }
    Box(Modifier.padding(8.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .clickable { isOpen = true }
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(FlexIcons.Settings, contentDescription = null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("Settings", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        DropdownMenu(expanded = isOpen, onDismissRequest = { isOpen = false }) {
            DropdownMenuItem(
                text = { Text("Back up library…") },
                leadingIcon = { Icon(FlexIcons.Backup, contentDescription = null, Modifier.size(20.dp)) },
                enabled = !isBackupBusy,
                onClick = {
                    isOpen = false
                    onBackup()
                },
            )
            DropdownMenuItem(
                text = { Text("Restore from backup…") },
                leadingIcon = { Icon(FlexIcons.Restore, contentDescription = null, Modifier.size(20.dp)) },
                enabled = !isBackupBusy,
                onClick = {
                    isOpen = false
                    onRestore()
                },
            )
            HorizontalDivider(Modifier.padding(vertical = 4.dp))
            ThemeModeMenuItems(themeMode) {
                isOpen = false
                onThemeModeChange(it)
            }
        }
    }
}
