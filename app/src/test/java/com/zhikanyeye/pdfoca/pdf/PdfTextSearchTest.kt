package com.zhikanyeye.pdfoca.pdf

import org.junit.Assert.assertEquals
import org.junit.Test

class PdfTextSearchTest {
    @Test fun matchesChineseAndLatinWithCorrectPageAndExcerpt() {
        val pages = listOf("开头\n新版 PDF工具", " ", "旧版 PDFTOOL", "大纲\npdf工具")
        val result = searchPdfText(pages, "PDF工具")
        assertEquals(listOf(0, 3), result.hits.map { it.page })
        assertEquals(2, result.matchingPages)
        assertEquals(1, result.pagesWithoutText)
        assertEquals(listOf("PDF工具", "pdf工具"), result.hits.map {
            it.excerpt.substring(it.matchStart, it.matchEnd)
        })
    }

    @Test fun keepsHighlightOffsetsWhenExcerptIsTruncated() {
        val result = searchPdfText(listOf("前".repeat(120) + "目标" + "后".repeat(100)), "目标")
        val hit = result.hits.single()
        assertEquals("目标", hit.excerpt.substring(hit.matchStart, hit.matchEnd))
        assertEquals('…', hit.excerpt.first())
        assertEquals('…', hit.excerpt.last())
    }

    @Test fun limitsDisplayedPagesWhileCountingAllMatches() {
        val result = searchPdfText(List(310) { "匹配" }, "匹配")
        assertEquals(300, result.hits.size)
        assertEquals(310, result.matchingPages)
        assertEquals(0, result.pagesWithoutText)
    }

    @Test fun repeatsOnSamePageHaveIndependentOffsets() {
        val matches = searchPdfText(listOf("PDF 和 pdf", "pdf"), "Pdf")
        assertEquals(3, matches.count)
        assertEquals(2, matches.matchingPages)
        assertEquals(listOf(0, 6, 0), matches.hits.map { it.offset })
        assertEquals(listOf(1, 2, 1), matches.hits.map { it.occurrence })
    }
}
