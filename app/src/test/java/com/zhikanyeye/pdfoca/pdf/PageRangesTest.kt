package com.zhikanyeye.pdfoca.pdf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class PageRangesTest {
    @Test fun blankSelectsAll() { assertEquals(listOf(0, 1, 2), parsePageRanges("", 3)) }
    @Test fun rangesAreDeduplicatedInDocumentOrder() {
        assertEquals(listOf(0, 1, 2, 4), parsePageRanges("5, 1-3，2", 6))
    }
    @Test fun invalidSelectionsAreRejected() {
        listOf("0", "4", "3-1", "1,", "a", "1-999999999999").forEach {
            assertThrows(IllegalArgumentException::class.java) { parsePageRanges(it, 3) }
        }
    }
}
