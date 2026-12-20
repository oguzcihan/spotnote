package com.flexnote

import com.flexnote.core.domain.model.DocumentRecord
import com.flexnote.core.domain.model.LibraryFilter
import com.flexnote.core.domain.model.LibrarySort
import com.flexnote.ui.library.allFavourite
import com.flexnote.ui.library.folderSummaries
import com.flexnote.ui.library.metaText
import com.flexnote.ui.library.railDocuments
import com.flexnote.ui.library.selectDocuments
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryModelTest {
    private fun doc(
        id: String,
        name: String = id,
        updated: Long = 0,
        size: Long = 0,
        notebook: Boolean = false,
        fav: Boolean = false,
        folder: String = "",
    ) = DocumentRecord(
        documentId = id, uriString = "file:///$id", displayName = name, pageCount = 10,
        updatedAtEpochMs = updated, isNotebook = notebook, folderName = folder, isFavorite = fav, fileSizeBytes = size,
    )

    private val docs = listOf(
        doc("a", "banana.pdf", updated = 1, size = 500, folder = "Uni"),
        doc("b", "Apple.pdf", updated = 3, size = 100, fav = true),
        doc("c", "cherry", updated = 2, size = 900, notebook = true, folder = "Uni"),
        doc("d", "date.pdf", updated = 4, size = 0, notebook = true, fav = true),
    )

    private fun ids(list: List<DocumentRecord>) = list.map { it.documentId }

    @Test
    fun sortsByRecentNameAndSize() {
        assertEquals(listOf("d", "b", "c", "a"), ids(selectDocuments(docs, "", LibraryFilter.ALL, LibrarySort.RECENT)))
        assertEquals(listOf("b", "a", "c", "d"), ids(selectDocuments(docs, "", LibraryFilter.ALL, LibrarySort.NAME)))
        assertEquals(listOf("c", "a", "b", "d"), ids(selectDocuments(docs, "", LibraryFilter.ALL, LibrarySort.SIZE)))
    }

    @Test
    fun filtersByKindFavouriteFolderAndQuery() {
        assertEquals(setOf("a", "b"), ids(selectDocuments(docs, "", LibraryFilter.PDFS, LibrarySort.NAME)).toSet())
        assertEquals(setOf("c", "d"), ids(selectDocuments(docs, "", LibraryFilter.NOTEBOOKS, LibrarySort.NAME)).toSet())
        assertEquals(setOf("b", "d"), ids(selectDocuments(docs, "", LibraryFilter.FAVORITES, LibrarySort.NAME)).toSet())
        assertEquals(setOf("a", "c"), ids(selectDocuments(docs, "", LibraryFilter.ALL, LibrarySort.NAME, folder = "Uni")).toSet())
        assertEquals(listOf("b"), ids(selectDocuments(docs, "  APP ", LibraryFilter.ALL, LibrarySort.NAME)))
        assertEquals(listOf("c"), ids(selectDocuments(docs, "", LibraryFilter.NOTEBOOKS, LibrarySort.NAME, folder = "Uni")))
    }

    @Test
    fun foldersAreCountedAndSorted() {
        val folders = folderSummaries(docs + doc("e", folder = "alpha", updated = 9))
        assertEquals(listOf("alpha", "Uni"), folders.map { it.name })
        assertEquals(listOf(1, 2), folders.map { it.count })
        assertEquals("c", folders[1].coverDocumentId)
    }

    @Test
    fun railListsNewestAndFavourites() {
        assertEquals(listOf("d", "b"), ids(railDocuments(docs, favouritesOnly = false, limit = 2)))
        assertEquals(listOf("d", "b"), ids(railDocuments(docs, favouritesOnly = true)))
    }

    @Test
    fun metaHidesUnknownSize() {
        val known = metaText(docs[0]) { "$it B" }
        val unknown = metaText(docs[3]) { "$it B" }
        assertTrue(known.startsWith("500 B · 19"))
        assertFalse(unknown.contains("·"))
    }

    @Test
    fun bulkFavouriteClearsOnlyWhenAllAreStarred() {
        assertFalse(allFavourite(docs))
        assertTrue(allFavourite(listOf(docs[1], docs[3])))
        assertFalse(allFavourite(emptyList()))
    }
}
