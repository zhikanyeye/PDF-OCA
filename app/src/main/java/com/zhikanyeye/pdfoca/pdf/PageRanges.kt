package com.zhikanyeye.pdfoca.pdf

/** One-based input; output is zero-based in document order. Blank means all pages. */
fun parsePageRanges(input: String, pageCount: Int): List<Int> {
    require(pageCount > 0) { "文档没有页面" }
    if (input.isBlank()) return (0 until pageCount).toList()
    val selected = sortedSetOf<Int>()
    for (token in input.replace('，', ',').split(',')) {
        val match = Regex("\\s*(\\d+)\\s*(?:-\\s*(\\d+)\\s*)?").matchEntire(token)
            ?: throw IllegalArgumentException("页码格式有误，请使用 1-3,5")
        val start = match.groupValues[1].toIntOrNull() ?: throw IllegalArgumentException("页码过大")
        val end = match.groupValues[2].takeIf { it.isNotEmpty() }?.toIntOrNull()
            ?: if (match.groupValues[2].isEmpty()) start else throw IllegalArgumentException("页码过大")
        require(start in 1..pageCount && end in start..pageCount) { "页码必须在 1–$pageCount 内，起始页不能大于结束页" }
        selected.addAll((start - 1) until end)
    }
    return selected.toList()
}
