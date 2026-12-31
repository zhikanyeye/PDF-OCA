package com.zhikanyeye.pdfoca.documents

import com.zhikanyeye.pdfoca.pdf.ReadingLayout
import org.junit.Assert.*
import org.junit.Test

class PageLayoutTest {
    @Test fun numbersFollowTheSelectionAndSupportNonOneStarts() {
        assertEquals("10 / 12", PageDecoration(10, NumberFormat.FRACTION).label(0, 3))
        assertEquals("第 0 页", PageDecoration(0, NumberFormat.CHINESE).label(0, 1))
        assertEquals("– 7 –", PageDecoration(5, NumberFormat.DASH).label(2, 3))
        assertThrows(IllegalArgumentException::class.java) { PageDecoration(position = 9) }
    }

    @Test fun nineAnchorsRemainInsideTheVisiblePage() {
        val positions = (0..8).map { numberAnchor(it, 620f, 400f, 42f, 12f) }
        assertEquals(9, positions.toSet().size)
        assertTrue(positions.all { it.first in 0f..578f && it.second in 0f..388f })
        assertTrue(positions[0].second > positions[3].second && positions[3].second > positions[6].second)
        assertEquals(289f, positions[4].first, .001f)
    }

    @Test fun layoutUsesReadingOrderAndCentersEachSourceWithinItsCell() {
        val grid = GridLayout(2, 3, false)
        assertEquals(2, grid.sheets(7, false))
        assertEquals(42, grid.sheets(7, true))
        val cells = (0..5).map { grid.placement(it, 650f, 890f, false) }
        assertTrue(cells[0].x < cells[1].x && cells[0].y > cells[2].y)
        cells.forEach {
            assertTrue(it.x >= it.left && it.y >= it.bottom)
            assertTrue(it.x + 650f * it.scale <= it.left + it.width)
            assertTrue(it.y + 890f * it.scale <= it.bottom + it.height)
        }
        assertThrows(IllegalArgumentException::class.java) { grid.sheets(Int.MAX_VALUE, true) }
    }

    @Test fun adjacentPosterTilesShareOnlyTheRequestedOverlap() {
        val grid = GridLayout(2, 2, false, 12)
        val cells = (0..3).map { grid.placement(it, 920f, 520f, true) }
        assertEquals(12f, cells[0].width - (cells[0].x - cells[1].x), .001f)
        assertEquals(12f, cells[0].height - (cells[2].y - cells[0].y), .001f)
        assertEquals(920f * cells[0].scale, 2 * (cells[0].width - 12), .001f)
    }

    @Test fun monochromeThresholdIsAppliedAfterLuminance() {
        assertEquals(0xff4c4c4c.toInt(), grayPixel(0xffff0000.toInt(), null))
        assertEquals(0xff000000.toInt(), grayPixel(0xffff0000.toInt(), 77))
        assertEquals(-1, grayPixel(0xffff0000.toInt(), 76))
    }

    @Test fun finalOddPageRemainsReachableInSpreadMode() {
        assertEquals(3, ReadingLayout.SPREAD.count(5))
        assertEquals(2, ReadingLayout.SPREAD.spread(4))
        assertEquals(1, ReadingLayout.SPREAD.spread(3))
        assertEquals(5, ReadingLayout.HORIZONTAL.count(5))
    }
}
