package com.zhikanyeye.pdfoca.pdf

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

data class PageEdit(
    val id: Long,
    val sourceIndex: Int,
    val rotation: Int = 0
)

/** All changes to one document travel together through undo, redo and save. */
internal data class PdfRevision(
    val pages: List<PageEdit>,
    val content: List<PdfContentEdit> = emptyList(),
    val splits: Map<Long, PageSplitRequest> = emptyMap()
) {
    fun forPage(page: PageEdit) = content.filter { it.belongsTo(page) }

    fun select(ids: Set<Long>): PdfRevision {
        val kept = pages.filter { it.id in ids }
        require(kept.isNotEmpty()) { "至少保留一页" }
        val sources = kept.mapTo(mutableSetOf()) { it.sourceIndex }
        return PdfRevision(kept, content.filter {
            it.pageSourceIndex in sources && it.pageId?.let(ids::contains) != false
        }, splits.filterKeys { it in ids })
    }
}

internal fun PdfContentEdit.belongsTo(page: PageEdit) =
    pageSourceIndex == page.sourceIndex && (pageId == null || pageId == page.id)

private fun PdfContentEdit.onCopy(id: Long): PdfContentEdit = when (this) {
    is PdfTextEdit -> copy(pageId = id)
    is PdfImageEdit -> copy(pageId = id)
    is PdfWatermarkEdit -> copy(pageId = id)
    is PdfNativeTextEdit -> copy(pageId = id)
    is PdfObjectRemovalEdit -> copy(pageId = id)
    is PdfImageReplacement -> copy(pageId = id)
    is PdfScanEdit -> copy(pageId = id)
    is PdfAnnotationEdit -> copy(pageId = id)
}

class PdfPageEdits(initialCount: Int) {
    private var nextId = initialCount.toLong()
    internal var current by mutableStateOf(PdfRevision(List(initialCount) { PageEdit(it.toLong(), it) }))
        private set
    private val original = current
    val isOriginal get() = current == original
    private var saved by mutableStateOf(current)
    private var past by mutableStateOf<List<PdfRevision>>(emptyList())
    private var future by mutableStateOf<List<PdfRevision>>(emptyList())
    val canUndo get() = past.isNotEmpty()
    val canRedo get() = future.isNotEmpty()
    val isDirty get() = current != saved
    var content: List<PdfContentEdit>
        get() = current.content
        set(value) = commit(current.copy(content = value))
    var splits: Map<Long, PageSplitRequest>
        get() = current.splits
        set(value) = commit(current.copy(splits = value))

    fun snapshot() = current.pages
    internal fun markSaved(revision: PdfRevision) { saved = revision }

    private fun commit(revision: PdfRevision) {
        if (revision == current) return
        past = (past + current).takeLast(20)
        future = emptyList()
        current = revision
    }

    fun undo() {
        if (!canUndo) return
        future = future + current
        current = past.last()
        past = past.dropLast(1)
    }

    fun redo() {
        if (!canRedo) return
        past = past + current
        current = future.last()
        future = future.dropLast(1)
    }

    fun removeSelected(ids: Set<Long>) {
        val keep = current.pages.mapTo(mutableSetOf()) { it.id } - ids
        if (keep.isNotEmpty() && keep.size < current.pages.size) commit(current.select(keep))
    }

    fun duplicateSelected(ids: Set<Long>) {
        if (ids.isEmpty()) return
        reorder(buildList {
            current.pages.forEachIndexed { index, page ->
                add(index)
                if (page.id in ids) add(index)
            }
        })
    }

    /** Keep the identity of each first occurrence. Each copy owns its page-specific changes. */
    fun reorder(indices: List<Int>) {
        val source = current.pages
        require(indices.isNotEmpty() && indices.all { it in source.indices }) { "页序无效" }
        val kept = current.select(indices.mapTo(mutableSetOf()) { source[it].id })
        val seen = mutableSetOf<Long>()
        val copyIds = mutableMapOf<Long, MutableList<Long>>()
        val plans = kept.splits.toMutableMap()
        val pages = indices.map { index ->
            val page = source[index]
            if (seen.add(page.id)) return@map page
            val copy = page.copy(id = nextId++)
            copyIds.getOrPut(page.id) { mutableListOf() }.add(copy.id)
            kept.splits[page.id]?.let { plans[copy.id] = it.copy(pageId = copy.id) }
            copy
        }
        // Copy each layer in place so source-wide watermarks keep their stacking order.
        val layers = buildList {
            kept.content.forEach { edit ->
                add(edit)
                copyIds[edit.pageId]?.forEach { add(edit.onCopy(it)) }
            }
        }
        commit(PdfRevision(pages, layers, plans))
    }

    fun rotateById(id: Long, delta: Int = 90) = rotateSelected(setOf(id), delta)

    fun rotateSelected(ids: Set<Long>, delta: Int = 90) {
        commit(current.copy(pages = current.pages.map { page ->
            if (page.id in ids) page.copy(rotation = Math.floorMod(page.rotation + delta, 360)) else page
        }))
    }

    fun move(from: Int, to: Int) {
        val pages = current.pages.toMutableList()
        if (from !in pages.indices || to !in pages.indices || from == to) return
        pages.add(to, pages.removeAt(from))
        commit(current.copy(pages = pages))
    }

    fun moveById(id: Long, delta: Int): Int {
        val from = current.pages.indexOfFirst { it.id == id }
        if (from < 0) return -1
        val to = (from + delta).coerceIn(current.pages.indices)
        move(from, to)
        return to
    }
}
