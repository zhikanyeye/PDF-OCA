package com.zhikanyeye.pdfoca.pdf

internal data class PdfSearchHit(val page: Int, val excerpt: String, val matchStart: Int, val matchEnd: Int,
    val offset: Int, val occurrence: Int)

internal data class PdfSearchResults(val hits: List<PdfSearchHit>, val matchingPages: Int,
    val pagesWithoutText: Int, val count: Int)

internal fun searchPdfText(pages: List<String>, query: String, checkActive: () -> Unit = {}): PdfSearchResults {
    val hits = mutableListOf<PdfSearchHit>()
    var matchingPages = 0
    var pagesWithoutText = 0
    var count = 0
    for ((index, text) in pages.withIndex()) {
        checkActive()
        if (text.isBlank()) { pagesWithoutText++; continue }
        if (query.isBlank()) continue
        var start = 0
        var occurrence = 0
        while (start < text.length) {
            val match = text.indexOf(query, start, ignoreCase = true)
            if (match < 0) break
            start = match + query.length
            if (occurrence++ == 0) matchingPages++
            if (++count % 512 == 0) checkActive()
            if (hits.size >= 300) continue
            val from = (match - 18).coerceAtLeast(0)
            val to = (start + 62).coerceAtMost(text.length)
            val prefix = if (from > 0) "…" else ""
            val suffix = if (to < text.length) "…" else ""
            val excerpt = prefix + text.substring(from, to).replace('\n', ' ') + suffix
            hits += PdfSearchHit(index, excerpt, match - from + prefix.length, start - from + prefix.length, match, occurrence)
        }
    }
    return PdfSearchResults(hits, matchingPages, pagesWithoutText, count)
}
