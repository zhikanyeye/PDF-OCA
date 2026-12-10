package com.zhikanyeye.pdfoca.pdf

import org.junit.Assert.*
import org.junit.Test

class SplitGeometryTest {
    private val vertical = SplitLine(SplitPoint(.5f, .1f), SplitPoint(.5f, .9f))

    @Test fun crossingCutsPreserveArea() {
        val pieces = SplitGeometry.split(listOf(vertical, SplitLine(SplitPoint(.1f, .5f), SplitPoint(.9f, .5f))))
        assertEquals(4, pieces.size)
        assertEquals(1f, pieces.sumOf { SplitGeometry.area(it).toDouble() }.toFloat(), .00001f)
    }

    @Test fun diagonalCutsCreateTwoTriangles() {
        val pieces = SplitGeometry.split(listOf(SplitLine(SplitPoint(0f, 0f), SplitPoint(1f, 1f))))
        assertEquals(2, pieces.size)
        pieces.forEach { assertEquals(.5f, SplitGeometry.area(it), .00001f) }
    }

    @Test fun repeatedAndBoundaryCutsDoNotDuplicateOutput() {
        val boundary = SplitLine(SplitPoint(0f, 0f), SplitPoint(0f, 1f))
        assertEquals(2, SplitGeometry.split(listOf(vertical, vertical, boundary)).size)
    }

    @Test fun gridAndObliqueCutsHaveNoMissingArea() {
        assertEquals(24, SplitGeometry.grid(6, 4).size)
        val lines = listOf(SplitLine(SplitPoint(.1f, .2f), SplitPoint(.8f, .7f)), vertical)
        val pieces = SplitGeometry.split(lines)
        assertEquals(1f, pieces.sumOf { SplitGeometry.area(it).toDouble() }.toFloat(), .00001f)
        pieces.flatten().forEach { assertTrue(it.x in 0f..1f && it.y in 0f..1f) }
    }

    @Test(expected = IllegalArgumentException::class)
    fun zeroLengthCutIsRejected() { SplitGeometry.split(listOf(SplitLine(SplitPoint(.5f, .5f), SplitPoint(.5f, .5f)))) }
}
