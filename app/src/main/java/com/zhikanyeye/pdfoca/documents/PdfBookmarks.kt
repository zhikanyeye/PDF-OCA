package com.zhikanyeye.pdfoca.documents

import android.content.Context
import android.net.Uri
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDDocumentOutline
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineNode
import java.io.File
import java.util.Collections
import java.util.IdentityHashMap

internal data class PdfBookmark(val id: Int, val title: String, val pageIndex: Int?, val depth: Int)
internal data class BookmarkPage(val count: Int, val entries: List<PdfBookmark>)

private fun outlineEntries(root: PDDocumentOutline?): List<Pair<PDOutlineItem, Int>> {
    val visited = Collections.newSetFromMap(IdentityHashMap<COSDictionary, Boolean>())
    val entries = mutableListOf<Pair<PDOutlineItem, Int>>()
    fun visit(parent: PDOutlineNode, depth: Int) {
        require(depth <= 48) { "书签层级过深" }
        var item = parent.firstChild
        while (item != null) {
            require(visited.add(item.cosObject) && entries.size < 5000) { "书签结构损坏或项目过多" }
            entries.add(item to depth)
            if (item.firstChild != null) visit(item, depth + 1)
            item = item.nextSibling
        }
    }
    root?.let { visit(it, 0) }
    return entries
}

internal fun readBookmarks(context: Context, source: Uri): BookmarkPage = withPdfDocument(context, source) { doc ->
    val pages = IdentityHashMap<COSDictionary, Int>()
    doc.pages.forEachIndexed { i, page -> pages[page.cosObject] = i }
    BookmarkPage(doc.numberOfPages, outlineEntries(doc.documentCatalog.documentOutline).mapIndexed { id, (item, depth) ->
        val page = runCatching { item.findDestinationPage(doc) }.getOrNull()
        PdfBookmark(id, item.title.orEmpty().ifBlank { "未命名书签" }, page?.let { pages[it.cosObject] }, depth)
    })
}

private fun unlink(item: PDOutlineItem) {
    val objectData = item.cosObject
    val parent = objectData.getDictionaryObject(COSName.PARENT) as? COSDictionary ?: return
    val previous = item.previousSibling?.cosObject
    val next = item.nextSibling?.cosObject
    if (previous != null) previous.setItem(COSName.NEXT, next) else parent.setItem(COSName.FIRST, next)
    if (next != null) next.setItem(COSName.PREV, previous) else parent.setItem(COSName.LAST, previous)
}

private fun updateCounts(node: PDOutlineNode, root: Boolean = false): Int {
    var visible = 0
    var child = node.firstChild
    while (child != null) {
        val open = child.isNodeOpen
        val children = updateCounts(child)
        visible += 1 + if (open) children else 0
        child = child.nextSibling
    }
    val open = root || node.isNodeOpen
    if (visible == 0) node.cosObject.removeItem(COSName.COUNT)
    else node.cosObject.setInt(COSName.COUNT, if (open) visible else -visible)
    return visible
}

internal fun saveBookmarks(context: Context, source: Uri, additions: List<PdfBookmark>, deleted: Set<Int>, output: File) =
    withPdfDocument(context, source) { doc ->
        val outline = doc.documentCatalog.documentOutline ?: PDDocumentOutline().also { doc.documentCatalog.documentOutline = it }
        val existing = outlineEntries(outline)
        for ((index, entry) in existing.withIndex().reversed()) if (index in deleted) unlink(entry.first)
        val parents = mutableListOf<PDOutlineNode>(outline)
        for (entry in additions) {
            val pageIndex = requireNotNull(entry.pageIndex)
            require(pageIndex in 0 until doc.numberOfPages)
            val depth = entry.depth.coerceIn(0, parents.lastIndex)
            val item = PDOutlineItem().apply { title = entry.title; setDestination(doc.getPage(pageIndex)) }
            parents[depth].addLast(item)
            while (parents.size > depth + 1) parents.removeAt(parents.lastIndex)
            parents.add(item)
        }
        updateCounts(outline, root = true)
        doc.save(output)
    }


internal fun suggestBookmarks(context: Context, source: Uri, checkActive: () -> Unit): List<PdfBookmark> =
    withPdfDocument(context, source) { document ->
        val chapter = Regex("^(第[一二三四五六七八九十百零〇0-9]+[章节篇部]\\s*\\S.*|Chapter\\s+\\d+\\b.*|Appendix\\s+[A-Z0-9]\\b.*)$", RegexOption.IGNORE_CASE)
        val numbered = Regex("^(\\d+(?:\\.\\d+){0,4})(?:[.、)]\\s*|\\s+)\\D.{1,72}$")
        val entries = mutableListOf<PdfBookmark>()
        var previousDepth = -1
        readPageText(document, checkActive) { page, text ->
            for (line in text.lineSequence().map(String::trim).filter(String::isNotEmpty).take(24)) {
                if (entries.size >= 200 || line.length !in 3..84) continue
                val number = numbered.matchEntire(line)?.groupValues?.get(1)
                val depth = when {
                    chapter.matches(line) -> 0
                    number != null -> number.count { it == '.' }.coerceAtMost(previousDepth + 1)
                    else -> continue
                }
                if (entries.any { it.title == line }) continue
                entries += PdfBookmark(-(entries.size + 1), line, page - 1, depth)
                previousDepth = depth
            }
        }
        entries
    }
