package com.flexnote.ui.notebook

import android.graphics.BitmapFactory
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Link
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flexnote.core.domain.model.ExcerptBacklink
import com.flexnote.core.domain.model.NoteBlock
import java.io.File

/**
 * Right-hand Split-View Study Notebook pane displaying freeform study blocks and
 * clipped PDF excerpts with tappable `(documentId, pageIndex, rectPt)` backlink badges.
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
            .background(Color(0xFFFAFBFD)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(0xFF0F172A),
                )
                Text(
                    text = "${blocks.size} note block(s) • Offline SQLite",
                    fontSize = 11.sp,
                    color = Color(0xFF64748B),
                )
            }
            TextButton(onClick = onAddNoteBlock) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("Add Note")
            }
        }
        HorizontalDivider(color = Color(0xFFE2E8F0))

        if (blocks.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = "No excerpts or study notes yet",
                    fontWeight = FontWeight.Medium,
                    color = Color(0xFF334155),
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Select the Excerpt tool in the top bar and drag across a PDF paragraph or equation to clip it here with a tappable backlink.",
                    fontSize = 13.sp,
                    color = Color(0xFF64748B),
                )
            }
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
private fun NoteBlockCard(
    block: NoteBlock,
    onUpdateCommentary: (String) -> Unit,
    onDelete: () -> Unit,
    onBacklinkClick: (ExcerptBacklink) -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        border = BorderStroke(1.dp, Color(0xFFE2E8F0)),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                val backlink = block.backlink
                if (backlink != null) {
                    Surface(
                        color = Color(0xFFE8F0FB),
                        shape = RoundedCornerShape(20.dp),
                        modifier = Modifier.clickable { onBacklinkClick(backlink) },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Default.Link,
                                contentDescription = "Jump to source page",
                                tint = Color(0xFF1A56A0),
                                modifier = Modifier.size(14.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = "${backlink.documentTitle} · p. ${backlink.pageIndex + 1}",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                color = Color(0xFF1A56A0),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                } else {
                    Text(
                        text = "Study Note",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color(0xFF64748B),
                    )
                }

                IconButton(onClick = onDelete, modifier = Modifier.size(28.dp)) {
                    Icon(
                        imageVector = Icons.Default.Delete,
                        contentDescription = "Delete block",
                        tint = Color(0xFF94A3B8),
                        modifier = Modifier.size(16.dp),
                    )
                }
            }

            val snapshotBitmap = remember(block.snapshotPath) {
                block.snapshotPath?.let { path ->
                    val file = File(path)
                    if (file.exists()) BitmapFactory.decodeFile(path)?.asImageBitmap() else null
                }
            }
            if (snapshotBitmap != null) {
                Spacer(Modifier.height(8.dp))
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, Color(0xFFCBD5E1)),
                ) {
                    Image(
                        bitmap = snapshotBitmap,
                        contentDescription = "PDF excerpt snapshot",
                        contentScale = ContentScale.FillWidth,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 180.dp)
                            .background(Color.White),
                    )
                }
            }

            val quote = block.quotedPdfText
            if (!quote.isNullOrBlank()) {
                Spacer(Modifier.height(8.dp))
                Surface(
                    color = Color(0xFFF1F5F9),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "“$quote”",
                        fontSize = 12.sp,
                        fontStyle = FontStyle.Italic,
                        color = Color(0xFF334155),
                        maxLines = 5,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(8.dp),
                    )
                }
            }

            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = block.commentaryText,
                onValueChange = onUpdateCommentary,
                placeholder = { Text("Add study notes or summary…", fontSize = 13.sp) },
                textStyle = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                modifier = Modifier.fillMaxWidth(),
                minLines = 2,
                maxLines = 6,
            )
        }
    }
}
