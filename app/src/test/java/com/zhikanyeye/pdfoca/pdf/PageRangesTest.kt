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

    @Test fun pageOrderAcceptsRangesInBothDirectionsAndKeepsCopies() {
        assertEquals(listOf(4, 1, 1, 2, 1, 0, 3, 4), parsePageOrder("5，2 2, 3 - 1\n4-5", 5))
        assertEquals(listOf(0), parsePageOrder("1", 1))
    }

    @Test fun malformedOrUnboundedSequencesDoNotDropOrExpandPages() {
        listOf("", " ", ",", "1,", "1,,2", "1, ,2", "1-0", "4", "2-", "-1", "2--1", "2-1-3",
            "1.5", "1-999999999999", "1,a").forEach {
            assertThrows(IllegalArgumentException::class.java) { parsePageOrder(it, 3) }
        }
        assertEquals(10_000, parsePageOrder("10000-1", 10000).size)
        assertThrows(IllegalArgumentException::class.java) { parsePageOrder("1-10000,1", 10000) }
        assertThrows(IllegalArgumentException::class.java) { parsePageOrder("1-2147483647", Int.MAX_VALUE) }
    }
}
