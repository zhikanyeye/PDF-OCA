package com.zhikanyeye.pdfoca.pdf

import org.junit.Assert.*
import org.junit.Test

class ReaderShortcutsTest {
    @Test fun customShortcutsReplaceOrSwapWithoutLosingAnotherSlot() {
        val defaults = defaultReaderShortcuts
        val changed = defaults.assignShortcut(0, ReaderTool.Compress)
        assertEquals(ReaderTool.Organize, defaults.first())
        assertEquals(ReaderTool.Compress, changed.first())
        val swapped = changed.assignShortcut(1, ReaderTool.Compress)
        assertEquals(ReaderTool.Markup, swapped[0])
        assertEquals(ReaderTool.Compress, swapped[1])
        assertEquals(swapped, readerShortcuts(swapped.joinToString(",") { it.name }))
    }

    @Test fun missingOrInvalidPreferencesUseDefaults() {
        listOf(null, "", "Order,Split", "Order,Split,Ocr,Markup,Order", "Order,Split,Ocr,Markup,Unknown").forEach {
            assertEquals(defaultReaderShortcuts, readerShortcuts(it))
        }
    }

    @Test fun localizedToolSearchIncludesKeywordsAndShortNames() {
        assertTrue(ReaderTool.RemoveMark.matches(" 去水印 "))
        assertTrue(ReaderTool.Images.matches("jpg"))
        assertTrue(ReaderTool.Lock.matches("加密"))
        assertFalse(ReaderTool.Organize.matches("签名"))
    }
}
