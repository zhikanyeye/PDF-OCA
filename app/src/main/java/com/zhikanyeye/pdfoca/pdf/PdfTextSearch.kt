package com.zhikanyeye.pdfoca.pdf

internal data class PdfSearchHit(val page: Int, val excerpt: String, val matchStart: Int, val matchEnd: Int)

internal data class PdfSearchResults(val hits: List<PdfSearchHit>, val matchingPages: Int, val pagesWithoutText: Int)

internal fun searchPdfText(
    pages: List<String>,
    query: String,
    checkActive: () -> Unit = {}
): PdfSearchResults {
    val hits = mutableListOf<PdfSearchHit>()
    var matchingPages = 0
    var pagesWithoutText = 0
    for ((index, text) in pages.withIndex()) {
        checkActive()
        if (text.isBlank()) {
            pagesWithoutText++
            continue
        }
        if (query.isBlank()) continue
        val match = text.indexOf(query, ignoreCase = true)
        if (match < 0) continue
        matchingPages++
        if (hits.size >= 300) continue
        val end = match + query.length
        val from = (match - 36).coerceAtLeast(0)
        val to = (end + 72).coerceAtMost(text.length)
        val prefix = if (from > 0) "…" else ""
        val suffix = if (to < text.length) "…" else ""
        val excerpt = prefix + text.substring(from, to).replace('\n', ' ') + suffix
        hits += PdfSearchHit(index, excerpt, match - from + prefix.length, end - from + prefix.length)
    }
    return PdfSearchResults(hits, matchingPages, pagesWithoutText)
}
