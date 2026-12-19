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
}
