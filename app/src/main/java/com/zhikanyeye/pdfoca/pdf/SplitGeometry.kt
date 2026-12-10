package com.zhikanyeye.pdfoca.pdf

import kotlin.math.abs

data class SplitPoint(val x: Float, val y: Float)
data class SplitLine(val start: SplitPoint, val end: SplitPoint)

object SplitGeometry {
    val fullPage = listOf(SplitPoint(0f, 0f), SplitPoint(1f, 0f), SplitPoint(1f, 1f), SplitPoint(0f, 1f))

    fun grid(columns: Int, rows: Int): List<List<SplitPoint>> {
        require(columns in 1..8 && rows in 1..8)
        return (0 until rows).flatMap { row -> (0 until columns).map { col ->
            rectangle(col.toFloat() / columns, row.toFloat() / rows, (col + 1f) / columns, (row + 1f) / rows)
        } }
    }

    fun rectangle(left: Float, top: Float, right: Float, bottom: Float) = listOf(
        SplitPoint(left, top), SplitPoint(right, top), SplitPoint(right, bottom), SplitPoint(left, bottom))

    fun split(lines: List<SplitLine>): List<List<SplitPoint>> = lines.fold(listOf(fullPage)) { regions, line ->
        require(abs(line.start.x - line.end.x) + abs(line.start.y - line.end.y) > .005f) { "分割线太短" }
        regions.flatMap { polygon ->
            val halves = listOf(clip(polygon, line, 1f), clip(polygon, line, -1f)).filter { area(it) > .00001f }
            if (halves.size == 2) halves else listOf(polygon)
        }.also { require(it.size <= 64) { "最多生成 64 个区域，请减少分割线" } }
    }

    fun area(points: List<SplitPoint>): Float {
        if (points.size < 3) return 0f
        return abs(points.indices.sumOf { i ->
            val a = points[i]; val b = points[(i + 1) % points.size]
            (a.x * b.y - b.x * a.y).toDouble()
        }.toFloat()) / 2f
    }

    private fun clip(polygon: List<SplitPoint>, line: SplitLine, side: Float): List<SplitPoint> {
        fun distance(p: SplitPoint) = side * ((line.end.x - line.start.x) * (p.y - line.start.y) -
            (line.end.y - line.start.y) * (p.x - line.start.x))
        return buildList {
            polygon.indices.forEach { index ->
                val a = polygon[index]; val b = polygon[(index + 1) % polygon.size]
                val da = distance(a); val db = distance(b)
                if (da >= 0f) add(a)
                if ((da < 0f) != (db < 0f)) {
                    val t = da / (da - db)
                    add(SplitPoint((a.x + (b.x - a.x) * t).coerceIn(0f, 1f), (a.y + (b.y - a.y) * t).coerceIn(0f, 1f)))
                }
            }
        }
    }
}
