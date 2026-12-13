package com.zhikanyeye.pdfoca.documents

import android.content.Context
import android.net.Uri
import com.tom_roush.pdfbox.text.PDFTextStripper

internal enum class Change { SAME, ADDED, REMOVED }
internal data class DiffLine(val value: String, val change: Change)
internal data class PdfComparison(val pages: Int, val differences: Map<Int, List<DiffLine>>)

internal fun comparePdfText(context: Context, first: Uri, second: Uri, checkActive: () -> Unit): PdfComparison =
    withPdfDocument(context, first) { left ->
        withPdfDocument(context, second) { right ->
            val count = maxOf(left.numberOfPages, right.numberOfPages)
            val leftStripper = PDFTextStripper().apply { sortByPosition = true }
            val rightStripper = PDFTextStripper().apply { sortByPosition = true }
            val differences = linkedMapOf<Int, List<DiffLine>>()
            var nativeTextFound = false
            for (page in 1..count) {
                checkActive()
                val a = if (page > left.numberOfPages) emptyList() else leftStripper.run {
                    startPage = page; endPage = page
                    getText(left).lineSequence().map(String::trim).filter(String::isNotEmpty).toList()
                }
                val b = if (page > right.numberOfPages) emptyList() else rightStripper.run {
                    startPage = page; endPage = page
                    getText(right).lineSequence().map(String::trim).filter(String::isNotEmpty).toList()
                }
                if (a.isNotEmpty() || b.isNotEmpty()) nativeTextFound = true
                if (a != b) differences[page] = diffTextLines(a, b)
                else if (page > minOf(left.numberOfPages, right.numberOfPages)) {
                    val added = page > left.numberOfPages
                    differences[page] = listOf(DiffLine(if (added) "新增页面（没有可提取文字）" else "删除页面（没有可提取文字）",
                        if (added) Change.ADDED else Change.REMOVED))
                }
            }
            require(nativeTextFound) { "两份 PDF 都没有可提取文字。可先导出为可搜索 PDF。" }
            PdfComparison(count, differences)
        }
    }

/** Keep memory bounded even on unusually dense or damaged PDFs. */
internal fun diffTextLines(first: List<String>, second: List<String>): List<DiffLine> {
    if (first.isEmpty()) return second.map { DiffLine(it, Change.ADDED) }
    if (second.isEmpty()) return first.map { DiffLine(it, Change.REMOVED) }
    val columns = second.size + 1
    val cells = (first.size + 1L) * columns
    if (cells > 750_000) return first.map { DiffLine(it, Change.REMOVED) } + second.map { DiffLine(it, Change.ADDED) }
    val lcs = IntArray(cells.toInt())
    for (i in first.indices.reversed()) for (j in second.indices.reversed()) {
        lcs[i * columns + j] = if (first[i] == second[j]) 1 + lcs[(i + 1) * columns + j + 1]
            else maxOf(lcs[(i + 1) * columns + j], lcs[i * columns + j + 1])
    }
    return buildList {
        var i = 0
        var j = 0
        while (i < first.size || j < second.size) {
            when {
                i < first.size && j < second.size && first[i] == second[j] -> add(DiffLine(first[i++], Change.SAME)).also { j++ }
                i < first.size && (j == second.size || lcs[(i + 1) * columns + j] >= lcs[i * columns + j + 1]) ->
                    add(DiffLine(first[i++], Change.REMOVED))
                else -> add(DiffLine(second[j++], Change.ADDED))
            }
        }
    }
}
