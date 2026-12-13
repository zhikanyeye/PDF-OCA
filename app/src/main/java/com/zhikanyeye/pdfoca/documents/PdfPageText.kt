package com.zhikanyeye.pdfoca.documents

import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.Writer

/** Read every page in one traversal. Missing entries are blank pages. */
internal fun readPageText(document: PDDocument, checkActive: () -> Unit,
    emit: (page: Int, text: String) -> Unit) {
    val buffer = StringBuilder()
    val writer = object : Writer() {
        override fun write(cbuf: CharArray, off: Int, len: Int) {
            require(buffer.length.toLong() + len <= 1_000_000) { "单页文字量过大" }
            buffer.append(cbuf, off, len)
        }
        override fun flush() = Unit
        override fun close() = Unit
    }
    val stripper = object : PDFTextStripper() {
        override fun startPage(page: PDPage) {
            checkActive()
            buffer.setLength(0)
            super.startPage(page)
        }
        override fun endPage(page: PDPage) {
            super.endPage(page)
            emit(currentPageNo, buffer.toString())
            buffer.setLength(0)
        }
    }
    stripper.sortByPosition = true
    stripper.writeText(document, writer)
}
