package com.spotnote.core.domain.text

/**
 * Recognizes a search query that names a page, such as `12`, `p12`, `p. 12`, `page 12` or `sayfa 12`.
 *
 * Numbers are the 1-based page numbers shown in the page indicator, not printed page labels.
 */
object PageNumberQuery {

    private val pattern = Regex("""^(?:(?:p|pg|page|s|sayfa)\.?\s*)?(\d{1,6})$""", RegexOption.IGNORE_CASE)

    /** The 1-based page number the query names, or null when it is not a page query. */
    fun pageNumber(query: String): Int? = pattern.matchEntire(query.trim())?.groupValues?.get(1)?.toIntOrNull()

    /** The 0-based index of the named page, or null when the query names no page of the document. */
    fun pageIndex(query: String, pageCount: Int): Int? =
        pageNumber(query)?.takeIf { it in 1..pageCount }?.minus(1)
}
