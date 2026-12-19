package com.zhikanyeye.pdfoca.pdf

import android.content.Context
import android.net.Uri
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import com.zhikanyeye.pdfoca.documents.withPdfDocument
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.Writer
import kotlin.math.*

internal data class SearchLocation(val page: Int, val part: Int, val bounds: List<CropRect>)
internal data class SearchSection(val page: Int, val part: Int, val text: String)

// Keep the index text-only. Resolve glyph boxes for the selected occurrence on demand,
// using exactly the same whitespace and UTF-16 offsets as the indexing pass.
private class SearchStripper(
    val checkActive: () -> Unit, val wanted: IntRange?, val emit: (Int, String, List<CropRect>) -> Unit
) : PDFTextStripper() {
    private val text = StringBuilder()
    private val boxes = mutableListOf<CropRect>()
    private lateinit var sheet: PDPage
    private var gap = false

    init { sortByPosition = true }

    override fun startPage(page: PDPage) {
        checkActive()
        sheet = page
        text.setLength(0)
        boxes.clear()
        gap = false
        super.startPage(page)
    }

    override fun writeWordSeparator() { gap = true }
    override fun writeLineSeparator() { gap = true }
    override fun writeString(value: String, positions: MutableList<TextPosition>) {
        val crop = sheet.cropBox
        for (p in positions) {
            val raw = p.unicode ?: continue
            if (raw.isBlank()) {
                if (text.isNotEmpty() && text.last() != ' ') text.append(' ')
                gap = false
                continue
            }
            val m = p.textMatrix
            val x = m.translateX
            val y = m.translateY
            val angle = atan2(m.shearY, m.scaleX)
            val height = max(p.height, 1f)
            val dx = -sin(angle) * height
            val dy = cos(angle) * height
            val cx = (x + p.endX) / 2 + dx * .35f
            val cy = (y + p.endY) / 2 + dy * .35f
            if (cx !in 0f..crop.width || cy !in 0f..crop.height) continue
            if (gap && text.isNotEmpty() && text.last() != ' ' && !(text.last().code >= 0x2e80 && raw.first().code >= 0x2e80)) text.append(' ')
            gap = false
            val from = text.length
            text.append(raw)
            require(text.length <= 1_000_000) { "单页文字量过大" }
            if (wanted == null || from > wanted.last || text.length <= wanted.first) continue
            val rect = originalBounds(listOf((x + dx) to (y + dy), (p.endX + dx) to (p.endY + dy),
                (x - dx * .3f) to (y - dy * .3f), (p.endX - dx * .3f) to (p.endY - dy * .3f)),
                crop.width, crop.height, sheet.rotation) ?: continue
            boxes.add(rect)
        }
    }

    override fun endPage(page: PDPage) {
        super.endPage(page)
        emit(currentPageNo - 1, text.toString(), boxes.toList())
    }
}

internal suspend fun readSearchSections(context: Context, uri: Uri, revision: PdfRevision, engine: PdfPageEngine,
    target: SearchSection? = null, hit: PdfSearchHit? = null, locate: (SearchLocation) -> Unit = {}): List<SearchSection> =
    withContext(Dispatchers.IO) {
        val edits = revision.content.filter { it is PdfScanEdit || it is PdfNativeTextEdit ||
            it is PdfObjectRemovalEdit && it.kind == "text" }
        val editedIds = edits.mapTo(mutableSetOf()) { it.pageId }
        val indices = if (target == null) revision.pages.indices.toList() else listOf(target.page)
        val (modified, plain) = indices.partition {
            val page = revision.pages[it]
            page.id in editedIds || page.id in revision.splits || page.rotation != 0
        }
        val sections = indices.flatMap { index ->
            List(revision.splits[revision.pages[index].id]?.outputCount ?: 1) { part -> SearchSection(index, part, "") }
        }
        val byPage = sections.groupBy { it.page }
        val results = mutableMapOf<SearchSection, String>()
        var total = 0
        fun extract(input: Uri, map: Map<Int, List<SearchSection>>) {
            if (map.isEmpty()) return
            withPdfDocument(context, input) { doc ->
                val range = hit?.let { it.offset until it.offset + it.matchEnd - it.matchStart }
                val stripper = SearchStripper({ ensureActive() }, range) { index, value, boxes ->
                    map[index]?.forEach { section ->
                        total += value.length
                        require(total <= 8_000_000) { "文字量过大，请拆分文档后搜索" }
                        results[section] = value
                        if (target != null && section.part == target.part && value == target.text && boxes.isNotEmpty())
                            locate(SearchLocation(section.page, section.part, boxes))
                    }
                }
                if (map.size == 1) {
                    stripper.startPage = map.keys.first() + 1
                    stripper.endPage = stripper.startPage
                }
                stripper.writeText(doc, object : Writer() {
                    override fun write(cbuf: CharArray, off: Int, len: Int) = Unit
                    override fun flush() = Unit
                    override fun close() = Unit
                })
            }
        }
        extract(uri, plain.groupBy { revision.pages[it].sourceIndex }.mapValues { (_, list) -> list.flatMap { byPage.getValue(it) } })
        if (modified.isNotEmpty()) {
            val file = File.createTempFile("search-edited-", ".pdf", context.cacheDir)
            try {
                val subset = revision.copy(content = edits).select(modified.mapTo(mutableSetOf()) { revision.pages[it].id })
                engine.exportTo(uri, subset, file) { ensureActive() }
                val parts = modified.flatMap { byPage.getValue(it) }
                extract(Uri.fromFile(file), parts.indices.associateWith { listOf(parts[it]) })
            } finally { file.delete() }
        }
        sections.map { it.copy(text = results[it].orEmpty()) }
    }
