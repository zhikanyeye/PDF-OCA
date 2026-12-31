package com.zhikanyeye.pdfoca.documents

import kotlin.math.max
import kotlin.math.min

internal enum class NumberFormat(val label: String) {
    SIMPLE("1"), DASH("– 1 –"), FRACTION("1 / 10"), CHINESE("第 1 页");

    fun text(number: Int, last: Int) = when (this) {
        SIMPLE -> number.toString()
        DASH -> "– $number –"
        FRACTION -> "$number / $last"
        CHINESE -> "第 $number 页"
    }
}

internal data class PageDecoration(
    val start: Int = 1, val format: NumberFormat = NumberFormat.SIMPLE, val position: Int = 7,
    val size: Int = 12, val header: String = "", val footer: String = "", val background: Int? = null
) {
    init {
        require(start in 0..999999 && position in 0..8 && size in 6..48)
    }
    fun label(index: Int, count: Int) = format.text(start + index, start + count - 1)
}

internal data class GridLayout(
    val columns: Int = 2, val rows: Int = 1, val landscape: Boolean = true, val overlap: Int = 0
) {
    init {
        require(columns in 1..5 && rows in 1..5 && columns * rows > 1)
        require(overlap in 0..36)
    }
    val width get() = if (landscape) PaperSize.A4.height else PaperSize.A4.width
    val height get() = if (landscape) PaperSize.A4.width else PaperSize.A4.height
    val cells get() = columns * rows
    fun sheets(count: Int, poster: Boolean): Int {
        require(count > 0)
        val total = if (poster) count.toLong() * cells else (count.toLong() + cells - 1) / cells
        require(total <= 10_000) { "输出超过 10000 页，请缩小范围" }
        return total.toInt()
    }

    // Position in output PDF points, with the origin at the sheet's bottom left.
    fun placement(index: Int, w: Float, h: Float, poster: Boolean): Placement {
        require(index in 0 until cells && w > 0 && h > 0)
        val col = index % columns
        val fromBottom = rows - 1 - index / columns
        val margin = 18f
        val cw = if (poster) width - margin * 2 else (width - margin * 2) / columns
        val ch = if (poster) height - margin * 2 else (height - margin * 2) / rows
        if (poster) {
            // Each tile shows the same fraction of the source, with extra image for gluing.
            val scale = min((cw - overlap) * columns / w, (ch - overlap) * rows / h)
            val dx = w * scale / columns
            val dy = h * scale / rows
            val x = (width - dx) / 2f
            val y = (height - dy) / 2f
            return Placement(scale, x - col * dx, y - fromBottom * dy,
                x - overlap / 2f, y - overlap / 2f, dx + overlap, dy + overlap)
        }
        val scale = min((cw - 8f) / w, (ch - 8f) / h)
        val x = margin + col * cw
        val y = margin + fromBottom * ch
        return Placement(scale, x + (cw - w * scale) / 2, y + (ch - h * scale) / 2, x, y, cw, ch)
    }
}

internal data class Placement(val scale: Float, val x: Float, val y: Float,
    val left: Float, val bottom: Float, val width: Float, val height: Float)

internal fun numberAnchor(position: Int, width: Float, height: Float, textWidth: Float, fontSize: Float): Pair<Float, Float> {
    val margin = min(24f, min(width, height) * .06f)
    val x = when (position % 3) {
        0 -> margin
        1 -> (width - textWidth) / 2
        else -> width - textWidth - margin
    }
    val y = when (position / 3) {
        0 -> height - margin - fontSize
        1 -> (height - fontSize * .7f) / 2
        else -> margin + fontSize * .2f
    }
    return max(0f, x) to max(0f, y)
}

internal fun grayPixel(pixel: Int, threshold: Int?): Int {
    val value = (((pixel shr 16) and 255) * 299 + ((pixel shr 8) and 255) * 587 + (pixel and 255) * 114 + 500) / 1000
    val tone = if (threshold == null) value else if (value < threshold) 0 else 255
    return 0xff000000.toInt() or (tone * 0x010101)
}
