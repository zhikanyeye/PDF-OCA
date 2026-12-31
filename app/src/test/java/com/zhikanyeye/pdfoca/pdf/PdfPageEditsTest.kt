package com.zhikanyeye.pdfoca.pdf

import org.junit.Assert.*
import org.junit.Test

class PdfPageEditsTest {
    @Test fun duplicatesOwnTheirSplitsAndContentAndDeletionIsUndoable() {
        val editor = PdfPageEdits(2)
        editor.splits = mapOf(0L to PageSplitRequest(0, emptyList(), 0, SplitGeometry.grid(2, 1)))
        editor.content = listOf(PdfTextEdit(0, "正文", .1f, .2f, pageId = 0))
        editor.duplicateSelected(setOf(0L))
        val copied = editor.current
        assertEquals(listOf(0L, 2L, 1L), copied.pages.map { it.id })
        assertEquals(2L, copied.splits.getValue(2L).pageId)
        assertEquals(2L, copied.forPage(copied.pages[1]).single().pageId)
        editor.removeSelected(setOf(0L))
        assertEquals(setOf(2L), editor.splits.keys)
        assertEquals(2L, editor.content.single().pageId)
        editor.undo()
        assertEquals(copied, editor.current)
        editor.redo()
        assertEquals(listOf(2L, 1L), editor.snapshot().map { it.id })
    }

    @Test fun batchChangesCreateOneUndoStepAndTrackTheSavedRevision() {
        val editor = PdfPageEdits(3)
        editor.rotateSelected(setOf(0L, 2L))
        editor.markSaved(editor.current)
        assertFalse(editor.isDirty)
        editor.undo()
        assertTrue(editor.isDirty)
        assertEquals(listOf(0, 0, 0), editor.snapshot().map { it.rotation })
        editor.redo()
        assertFalse(editor.isDirty)
        editor.undo()
        editor.moveById(2, -2)
        assertFalse(editor.canRedo)
        assertEquals(listOf(2, 0, 1), editor.snapshot().map { it.sourceIndex })
        editor.removeSelected(setOf(0L, 1L, 2L))
        assertEquals(3, editor.snapshot().size)
    }

    @Test fun explicitOrderCopiesOnlyRetainedEditsAndCanBeUndoneAsAUnit() {
        val editor = PdfPageEdits(3)
        editor.rotateById(2)
        editor.splits = listOf(0L, 2L).associateWith {
            PageSplitRequest(it.toInt(), emptyList(), it, SplitGeometry.grid(2, 1))
        }
        editor.content = listOf(
            PdfTextEdit(2, "正文", .1f, .2f, pageId = 2L),
            PdfWatermarkEdit(2, "共享"),
            PdfTextEdit(0, "删除", .1f, .2f, pageId = 0L),
            PdfWatermarkEdit(0, "删除")
        )
        val before = editor.current
        editor.reorder(parsePageOrder("3,2,3", 3))
        val after = editor.current
        assertEquals(listOf(2L, 1L, 3L), after.pages.map { it.id })
        assertEquals(listOf(90, 0, 90), after.pages.map { it.rotation })
        assertEquals(setOf(2L, 3L), after.splits.keys)
        assertEquals(3L, after.splits.getValue(3L).pageId)
        assertEquals(3, after.content.size)
        assertEquals(setOf(null, 3L), after.forPage(after.pages.last()).map { it.pageId }.toSet())
        editor.undo()
        assertEquals(before, editor.current)
        editor.redo()
        assertEquals(after, editor.current)
    }

    @Test fun originalFileAndLastSavedCopyAreDistinct() {
        val editor = PdfPageEdits(3)
        assertThrows(IllegalArgumentException::class.java) { editor.reorder(listOf(1, -1)) }
        assertThrows(IllegalArgumentException::class.java) { editor.reorder(emptyList()) }
        assertFalse(editor.canUndo)
        assertTrue(editor.isOriginal)
        editor.reorder(listOf(2, 0))
        editor.markSaved(editor.current)
        assertFalse(editor.isOriginal)
        assertFalse(editor.isDirty)
        editor.undo()
        assertTrue(editor.isOriginal)
        assertTrue(editor.isDirty)
    }
}
