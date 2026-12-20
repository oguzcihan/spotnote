package com.flexnote.ui.reader

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flexnote.core.domain.model.DocumentRecord
import com.flexnote.core.domain.model.OutlineEntry
import com.flexnote.core.domain.model.StickyNote
import com.flexnote.ui.components.FlexIcons
import com.flexnote.ui.state.AnnotatedPage
import com.flexnote.ui.state.SearchState
import com.flexnote.ui.state.SidePanelTab

private const val THUMBNAIL_WIDTH_PX = 320
private const val A4_ASPECT_RATIO = 0.707f
private const val MIN_QUERY_LENGTH = 2

private fun SidePanelTab.icon(): ImageVector = when (this) {
    SidePanelTab.SEARCH -> FlexIcons.Search
    SidePanelTab.PAGES -> FlexIcons.Pages
    SidePanelTab.OUTLINE -> FlexIcons.Outline
    SidePanelTab.BOOKMARKS -> FlexIcons.Bookmark
    SidePanelTab.ANNOTATED -> FlexIcons.Annotated
    SidePanelTab.STICKIES -> FlexIcons.Sticky
}

/**
 * Flexcil-style page navigator docked on the right: search, page thumbnails with a page field,
 * outline, bookmarks, the pages carrying the reader's own marks and the sticky notes.
 */
@Composable
fun ReaderSidePanel(
    document: DocumentRecord,
    selectedTab: SidePanelTab,
    currentPageIndex: Int,
    bookmarkedPages: List<Int>,
    outline: List<OutlineEntry>?,
    search: SearchState?,
    annotatedPages: List<AnnotatedPage>,
    /** In page order; null hides the tab in a pane without sticky notes. */
    stickyNotes: List<StickyNote>?,
    focusRequested: Boolean,
    loadThumbnail: suspend (documentId: String, pageIndex: Int, widthPx: Int) -> Bitmap?,
    onSelectTab: (SidePanelTab) -> Unit,
    onJumpToPage: (Int) -> Unit,
    onSetBookmarked: (pageIndex: Int, bookmarked: Boolean) -> Unit,
    onAddPage: () -> Unit,
    onConsumeFocus: () -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onSearchStep: (delta: Int) -> Unit,
    onSelectHit: (index: Int) -> Unit,
    onGoToSearchedPage: () -> Unit,
    onOpenSticky: (stickyId: String) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = 4.dp,
        modifier = modifier,
    ) {
        Column {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
            ) {
                Text(
                    text = "Page navigator",
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                )
                IconButton(onClick = onClose, modifier = Modifier.align(Alignment.CenterEnd)) {
                    Icon(FlexIcons.Close, contentDescription = "Close page navigator", modifier = Modifier.size(22.dp))
                }
            }
            Row(modifier = Modifier.fillMaxWidth()) {
                SidePanelTab.entries.filter { it != SidePanelTab.STICKIES || stickyNotes != null }.forEach { tab ->
                    PanelTabButton(tab, selected = tab == selectedTab, onClick = { onSelectTab(tab) }, modifier = Modifier.weight(1f))
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                when (selectedTab) {
                    SidePanelTab.SEARCH -> key(document.documentId) {
                        SearchTab(
                            state = search ?: SearchState(),
                            pageCount = document.pageCount,
                            focusRequested = focusRequested,
                            onConsumeFocus = onConsumeFocus,
                            onQueryChange = onSearchQueryChange,
                            onStep = onSearchStep,
                            onSelectHit = onSelectHit,
                            onGoToPage = onGoToSearchedPage,
                        )
                    }
                    SidePanelTab.PAGES -> key(document.documentId) {
                        PagesTab(
                            document, currentPageIndex, bookmarkedPages, focusRequested, loadThumbnail,
                            onJumpToPage, onSetBookmarked, onConsumeFocus,
                        )
                    }
                    SidePanelTab.OUTLINE -> OutlineList(outline, currentPageIndex, onJumpToPage)
                    SidePanelTab.BOOKMARKS -> BookmarkList(bookmarkedPages, currentPageIndex, onJumpToPage)
                    SidePanelTab.ANNOTATED -> key(document.documentId) {
                        AnnotatedList(document, annotatedPages, currentPageIndex, loadThumbnail, onJumpToPage)
                    }
                    SidePanelTab.STICKIES -> StickyList(stickyNotes.orEmpty(), currentPageIndex, onOpenSticky)
                }
            }
            if (selectedTab == SidePanelTab.PAGES && document.isNotebook) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                TextButton(
                    onClick = onAddPage,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Add page")
                }
            }
        }
    }
}

@Composable
private fun PanelTabButton(tab: SidePanelTab, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .height(48.dp)
            .selectable(selected = selected, role = Role.Tab, onClick = onClick)
            .semantics { contentDescription = tab.label },
    ) {
        Icon(tab.icon(), contentDescription = null, tint = tint, modifier = Modifier.size(24.dp))
        if (selected) {
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth(0.7f)
                    .height(3.dp)
                    .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(topStart = 2.dp, topEnd = 2.dp)),
            )
        }
    }
}

/** Focuses [requester] once when the panel was opened for typing. */
@Composable
private fun FocusOnRequest(requested: Boolean, requester: FocusRequester, onConsume: () -> Unit) {
    LaunchedEffect(requested) {
        if (requested) {
            requester.requestFocus()
            onConsume()
        }
    }
}

@Composable
private fun PanelTextField(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    placeholder: String,
    description: String,
    keyboardOptions: KeyboardOptions,
    keyboardActions: KeyboardActions,
    focusRequester: FocusRequester,
    modifier: Modifier = Modifier,
    leading: ImageVector? = null,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .height(44.dp)
            .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(10.dp))
            .padding(horizontal = 12.dp),
    ) {
        if (leading != null) {
            Icon(leading, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
        }
        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (value.text.isEmpty()) {
                Text(placeholder, style = MaterialTheme.typography.bodyMedium, maxLines = 1, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = LocalTextStyle.current.copy(fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurface),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                keyboardOptions = keyboardOptions,
                keyboardActions = keyboardActions,
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focusRequester)
                    .semantics { contentDescription = description },
            )
        }
    }
}

@Composable
private fun SearchTab(
    state: SearchState,
    pageCount: Int,
    focusRequested: Boolean,
    onConsumeFocus: () -> Unit,
    onQueryChange: (String) -> Unit,
    onStep: (Int) -> Unit,
    onSelectHit: (Int) -> Unit,
    onGoToPage: () -> Unit,
) {
    // Local text keeps typing independent of search progress updates.
    var field by remember { mutableStateOf(TextFieldValue(state.query, TextRange(state.query.length))) }
    val focusRequester = remember { FocusRequester() }
    FocusOnRequest(focusRequested, focusRequester, onConsumeFocus)
    val keyboard = LocalSoftwareKeyboardController.current
    // The keyboard would cover half of the page just opened. The field keeps the focus: cleared, it
    // moves to the first toolbar button, where a space typed next would press it.
    val goToPage: () -> Unit = {
        onGoToPage()
        keyboard?.hide()
    }
    val hasHits = state.hits.isNotEmpty()
    Column(Modifier.fillMaxSize()) {
        PanelTextField(
            value = field,
            onValueChange = { next ->
                val textChanged = next.text != field.text
                field = next
                if (textChanged) onQueryChange(next.text)
            },
            placeholder = "Search in document",
            description = "Search in document",
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { if (state.pageJumpIndex != null) goToPage() else onStep(1) }),
            focusRequester = focusRequester,
            leading = FlexIcons.Search,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 4.dp),
        ) {
            if (state.isRunning) {
                CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(8.dp))
            }
            val status = when {
                hasHits -> "${state.activeIndex + 1} / ${state.hits.size}"
                !state.isRunning && state.query.trim().length >= MIN_QUERY_LENGTH -> "No results"
                else -> ""
            }
            Text(status, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            IconButton(onClick = { onStep(-1) }, enabled = hasHits) {
                Icon(FlexIcons.ChevronUp, contentDescription = "Previous result", modifier = Modifier.size(22.dp))
            }
            IconButton(onClick = { onStep(1) }, enabled = hasHits) {
                Icon(FlexIcons.Chevron, contentDescription = "Next result", modifier = Modifier.size(22.dp))
            }
        }
        val pageNumber = state.pageNumber
        if (pageNumber != null) {
            PageJumpRow(pageNumber, pageCount, state.pageJumpIndex != null, goToPage)
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
        val listState = rememberLazyListState()
        LaunchedEffect(state.activeIndex, hasHits) {
            val visible = listState.layoutInfo.visibleItemsInfo
            if (hasHits && visible.none { it.index == state.activeIndex }) listState.animateScrollToItem(state.activeIndex)
        }
        val query = state.query.trim()
        LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
            itemsIndexed(state.hits) { index, hit ->
                PanelRow(
                    title = highlightMatch(hit.snippet.ifBlank { "Page ${hit.pageIndex + 1}" }, query, MaterialTheme.colorScheme.primary),
                    pageIndex = hit.pageIndex,
                    isCurrent = index == state.activeIndex,
                    indentLevel = 0,
                    onClick = { onSelectHit(index) },
                )
            }
        }
    }
}

private fun highlightMatch(text: String, query: String, color: Color): AnnotatedString {
    val start = if (query.isEmpty()) -1 else text.indexOf(query, ignoreCase = true)
    if (start < 0) return AnnotatedString(text)
    return buildAnnotatedString {
        append(text.substring(0, start))
        withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = color)) { append(text.substring(start, start + query.length)) }
        append(text.substring(start + query.length))
    }
}

@Composable
private fun PageJumpRow(pageNumber: Int, pageCount: Int, isValid: Boolean, onGoToPage: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .height(44.dp)
            .clickable(enabled = isValid, onClick = onGoToPage)
            .padding(horizontal = 14.dp),
    ) {
        Icon(
            imageVector = FlexIcons.Pages,
            contentDescription = null,
            tint = if (isValid) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = if (isValid) "Go to page $pageNumber" else "No page $pageNumber",
            style = MaterialTheme.typography.bodyMedium,
            color = if (isValid) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
            maxLines = 1,
        )
        Text(
            text = if (pageCount > 0) "of $pageCount" else "",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun PagesTab(
    document: DocumentRecord,
    currentPageIndex: Int,
    bookmarkedPages: List<Int>,
    focusRequested: Boolean,
    loadThumbnail: suspend (documentId: String, pageIndex: Int, widthPx: Int) -> Bitmap?,
    onJumpToPage: (Int) -> Unit,
    onSetBookmarked: (Int, Boolean) -> Unit,
    onConsumeFocus: () -> Unit,
) {
    var field by remember { mutableStateOf(TextFieldValue("")) }
    val focusRequester = remember { FocusRequester() }
    FocusOnRequest(focusRequested, focusRequester, onConsumeFocus)
    val keyboard = LocalSoftwareKeyboardController.current
    val target = field.text.trim().toIntOrNull()?.takeIf { it in 1..document.pageCount }
    val go: () -> Unit = {
        if (target != null) {
            onJumpToPage(target - 1)
            // Hide the keyboard, keep the focus: see SearchTab.
            keyboard?.hide()
        }
    }
    Column(Modifier.fillMaxSize()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            PanelTextField(
                value = field,
                onValueChange = { next -> field = next.copy(text = next.text.filter { it.isDigit() }.take(6)) },
                placeholder = "1 – ${document.pageCount}",
                description = "Page number",
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { go() }),
                focusRequester = focusRequester,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            Button(
                onClick = go,
                enabled = target != null,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.height(44.dp),
            ) { Text("Go") }
        }
        PageThumbnails(document, currentPageIndex, bookmarkedPages, loadThumbnail, onJumpToPage, onSetBookmarked)
    }
}

@Composable
private fun PageThumbnails(
    document: DocumentRecord,
    currentPageIndex: Int,
    bookmarkedPages: List<Int>,
    loadThumbnail: suspend (documentId: String, pageIndex: Int, widthPx: Int) -> Bitmap?,
    onJumpToPage: (Int) -> Unit,
    onSetBookmarked: (Int, Boolean) -> Unit,
) {
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = currentPageIndex.coerceAtLeast(0))
    LaunchedEffect(currentPageIndex) {
        val visible = listState.layoutInfo.visibleItemsInfo
        if (visible.isNotEmpty() && visible.none { it.index == currentPageIndex }) {
            listState.animateScrollToItem(currentPageIndex)
        }
    }
    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.fillMaxSize(),
    ) {
        items(count = document.pageCount, key = { it }) { pageIndex ->
            val isBookmarked = pageIndex in bookmarkedPages
            PageThumbnail(
                document = document,
                pageIndex = pageIndex,
                isCurrent = pageIndex == currentPageIndex,
                isBookmarked = isBookmarked,
                loadThumbnail = loadThumbnail,
                onClick = { onJumpToPage(pageIndex) },
                onToggleBookmark = { onSetBookmarked(pageIndex, !isBookmarked) },
            )
        }
    }
}

@Composable
private fun PageThumbnail(
    document: DocumentRecord,
    pageIndex: Int,
    isCurrent: Boolean,
    isBookmarked: Boolean,
    loadThumbnail: suspend (documentId: String, pageIndex: Int, widthPx: Int) -> Bitmap?,
    onClick: () -> Unit,
    onToggleBookmark: () -> Unit,
) {
    var bitmap by remember(document.documentId, document.pageCount) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(document.documentId, document.pageCount, pageIndex) {
        bitmap = loadThumbnail(document.documentId, pageIndex, THUMBNAIL_WIDTH_PX)
    }
    var menuOpen by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(6.dp)
    val image = bitmap
    val ratio = if (image != null) image.width.toFloat() / image.height else A4_ASPECT_RATIO
    Box(
        modifier = Modifier
            .width(150.dp)
            .aspectRatio(ratio)
            .background(Color.White, shape)
            .border(
                width = if (isCurrent) 3.dp else 1.dp,
                color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                shape = shape,
            )
            .clip(shape)
            .clickable(onClickLabel = "Go to page ${pageIndex + 1}", onClick = onClick),
    ) {
        if (image != null) {
            Image(
                bitmap = remember(image) { image.asImageBitmap() },
                contentDescription = null,
                contentScale = ContentScale.FillBounds,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(2.dp),
            )
        }
        if (isBookmarked) {
            Icon(
                imageVector = FlexIcons.BookmarkFilled,
                contentDescription = "Bookmarked",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(end = 6.dp)
                    .size(22.dp),
            )
        }
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .background(Color(0xB3000000), RoundedCornerShape(14.dp))
                    .clip(RoundedCornerShape(14.dp))
                    .clickable(onClickLabel = "Page ${pageIndex + 1} menu") { menuOpen = true }
                    .semantics { contentDescription = "Page ${pageIndex + 1} menu" }
                    .padding(start = 12.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
            ) {
                Text("${pageIndex + 1}", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                Icon(FlexIcons.Chevron, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
            }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                DropdownMenuItem(
                    text = { Text(if (isBookmarked) "Remove bookmark" else "Add bookmark") },
                    leadingIcon = {
                        Icon(
                            if (isBookmarked) FlexIcons.BookmarkFilled else FlexIcons.Bookmark,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                        )
                    },
                    onClick = {
                        menuOpen = false
                        onToggleBookmark()
                    },
                )
            }
        }
    }
}

@Composable
private fun AnnotatedList(
    document: DocumentRecord,
    pages: List<AnnotatedPage>,
    currentPageIndex: Int,
    loadThumbnail: suspend (documentId: String, pageIndex: Int, widthPx: Int) -> Bitmap?,
    onJumpToPage: (Int) -> Unit,
) {
    if (pages.isEmpty()) {
        EmptyPanelMessage("No annotated pages", "Pages with ink, highlights or text boxes will be listed here.")
        return
    }
    LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 6.dp)) {
        items(pages, key = { it.pageIndex }) { page ->
            var bitmap by remember(document.documentId, page.pageIndex) { mutableStateOf<Bitmap?>(null) }
            LaunchedEffect(document.documentId, document.pageCount, page.pageIndex) {
                bitmap = loadThumbnail(document.documentId, page.pageIndex, 160)
            }
            val isCurrent = page.pageIndex == currentPageIndex
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(if (isCurrent) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                    .clickable { onJumpToPage(page.pageIndex) }
                    .padding(horizontal = 14.dp, vertical = 6.dp),
            ) {
                val image = bitmap
                Box(
                    modifier = Modifier
                        .width(44.dp)
                        .aspectRatio(if (image != null) image.width.toFloat() / image.height else A4_ASPECT_RATIO)
                        .background(Color.White, RoundedCornerShape(3.dp))
                        .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(3.dp)),
                ) {
                    if (image != null) {
                        Image(
                            bitmap = remember(image) { image.asImageBitmap() },
                            contentDescription = null,
                            contentScale = ContentScale.FillBounds,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Page ${page.pageIndex + 1}", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface)
                    val parts = buildList {
                        if (page.strokeCount > 0) add("${page.strokeCount} ${if (page.strokeCount == 1) "mark" else "marks"}")
                        if (page.textBoxCount > 0) add("${page.textBoxCount} text ${if (page.textBoxCount == 1) "box" else "boxes"}")
                    }
                    Text(parts.joinToString(" · "), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text("${page.pageIndex + 1}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun OutlineList(
    outline: List<OutlineEntry>?,
    currentPageIndex: Int,
    onJumpToPage: (Int) -> Unit,
) {
    if (outline == null) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(modifier = Modifier.size(28.dp))
        }
        return
    }
    if (outline.isEmpty()) {
        EmptyPanelMessage("No outline", "This PDF does not include a table of contents.")
        return
    }
    val currentEntry = outline.indexOfLast { it.pageIndex <= currentPageIndex }
    LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 6.dp)) {
        itemsIndexed(outline) { index, entry ->
            PanelRow(
                title = AnnotatedString(entry.title.ifBlank { "Untitled section" }),
                pageIndex = entry.pageIndex,
                isCurrent = index == currentEntry,
                indentLevel = entry.depth,
                onClick = { onJumpToPage(entry.pageIndex) },
            )
        }
    }
}

@Composable
private fun BookmarkList(
    bookmarkedPages: List<Int>,
    currentPageIndex: Int,
    onJumpToPage: (Int) -> Unit,
) {
    if (bookmarkedPages.isEmpty()) {
        EmptyPanelMessage("No bookmarks yet", "Tap the bookmark button in the toolbar to mark the page you are reading.")
        return
    }
    LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 6.dp)) {
        items(bookmarkedPages, key = { it }) { pageIndex ->
            PanelRow(
                title = AnnotatedString("Page ${pageIndex + 1}"),
                pageIndex = null,
                isCurrent = pageIndex == currentPageIndex,
                indentLevel = 0,
                onClick = { onJumpToPage(pageIndex) },
                showBookmark = true,
            )
        }
    }
}

@Composable
private fun StickyList(notes: List<StickyNote>, currentPageIndex: Int, onOpen: (stickyId: String) -> Unit) {
    if (notes.isEmpty()) {
        EmptyPanelMessage("No sticky notes yet", "Frame a part of the page with Clip, then choose Sticky note.")
        return
    }
    LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 6.dp)) {
        items(notes, key = { it.stickyId }) { note ->
            PanelRow(
                title = AnnotatedString(note.title),
                pageIndex = note.pageIndex,
                isCurrent = note.pageIndex == currentPageIndex,
                indentLevel = 0,
                onClick = { onOpen(note.stickyId) },
                swatch = Color(note.color.markerArgb),
            )
        }
    }
}

@Composable
private fun PanelRow(
    title: AnnotatedString,
    pageIndex: Int?,
    isCurrent: Boolean,
    indentLevel: Int,
    onClick: () -> Unit,
    showBookmark: Boolean = false,
    swatch: Color? = null,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .background(if (isCurrent) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
            .clickable(onClick = onClick)
            .heightIn(min = 44.dp)
            .padding(start = (14 + indentLevel.coerceAtMost(6) * 14).dp, end = 14.dp, top = 6.dp, bottom = 6.dp),
    ) {
        if (showBookmark) {
            Icon(
                imageVector = Icons.Default.Bookmark,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(10.dp))
        }
        if (swatch != null) {
            Box(Modifier.size(14.dp).background(swatch, RoundedCornerShape(4.dp)))
            Spacer(Modifier.width(10.dp))
        }
        Text(
            text = title,
            fontSize = 13.sp,
            fontWeight = if (isCurrent || indentLevel == 0) FontWeight.Medium else FontWeight.Normal,
            color = if (isCurrent) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (pageIndex != null) {
            Spacer(Modifier.width(8.dp))
            Text(
                text = "${pageIndex + 1}",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun EmptyPanelMessage(title: String, body: String) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(title, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface)
        Text(
            text = body,
            fontSize = 12.sp,
            lineHeight = 17.sp,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 6.dp),
        )
    }
}
