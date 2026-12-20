package com.spotnote.ui.library

import com.spotnote.core.domain.model.DocumentRecord
import com.spotnote.core.domain.model.LibraryFilter
import com.spotnote.core.domain.model.LibrarySort
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Number of documents listed in the rail's Recent / Favourites tab. */
internal const val RAIL_LIST_SIZE = 8

internal fun LibraryFilter.matches(document: DocumentRecord): Boolean = when (this) {
    LibraryFilter.ALL -> true
    LibraryFilter.PDFS -> !document.isNotebook
    LibraryFilter.NOTEBOOKS -> document.isNotebook
    LibraryFilter.FAVORITES -> document.isFavorite
}

/** Filters by kind, folder ("" = every folder) and name, then orders: Recent and Size descend, Name is A–Z. */
internal fun selectDocuments(
    documents: List<DocumentRecord>,
    query: String,
    filter: LibraryFilter,
    sort: LibrarySort,
    folder: String = "",
): List<DocumentRecord> {
    val needle = query.trim()
    val matching = documents.filter {
        filter.matches(it) &&
            (folder.isEmpty() || it.folderName == folder) &&
            it.displayName.contains(needle, ignoreCase = true)
    }
    return when (sort) {
        LibrarySort.RECENT -> matching.sortedByDescending { it.updatedAtEpochMs }
        LibrarySort.NAME -> matching.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.displayName })
        LibrarySort.SIZE -> matching.sortedWith(
            compareByDescending<DocumentRecord> { it.fileSizeBytes }.thenByDescending { it.updatedAtEpochMs },
        )
    }
}

internal data class FolderSummary(val name: String, val count: Int, val coverDocumentId: String)

/** One entry per non-blank virtual folder name, A–Z; the cover is the most recently updated document inside. */
internal fun folderSummaries(documents: List<DocumentRecord>): List<FolderSummary> =
    documents.filter { it.folderName.isNotBlank() }
        .groupBy { it.folderName }
        .map { (name, docs) -> FolderSummary(name, docs.size, docs.maxBy { it.updatedAtEpochMs }.documentId) }
        .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })

/** The newest [limit] documents, or the newest favourites. */
internal fun railDocuments(
    documents: List<DocumentRecord>,
    favouritesOnly: Boolean,
    limit: Int = RAIL_LIST_SIZE,
): List<DocumentRecord> =
    documents.filter { !favouritesOnly || it.isFavorite }.sortedByDescending { it.updatedAtEpochMs }.take(limit)

internal fun DocumentRecord.title(): String = displayName.removeSuffix(".pdf")

/** "82.9 MB · 2026-12-19"; the size is left out while unknown (0). */
internal fun metaText(document: DocumentRecord, formatSize: (Long) -> String): String {
    val date = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(document.updatedAtEpochMs))
    return if (document.fileSizeBytes > 0) "${formatSize(document.fileSizeBytes)} · $date" else date
}

internal fun progressText(document: DocumentRecord): String {
    val page = document.lastPageIndex + 1
    return if (document.pageCount > 0) "p. $page / ${document.pageCount}" else "p. $page"
}

/** True when every selected document is already a favourite, so the bulk action should clear the star. */
internal fun allFavourite(documents: List<DocumentRecord>): Boolean = documents.isNotEmpty() && documents.all { it.isFavorite }
