package com.zhikanyeye.pdfoca

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.*
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.zhikanyeye.pdfoca.pdf.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class EditorExportTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private fun sample(): File {
        PDFBoxResourceLoader.init(context)
        val file = File.createTempFile("editable-", ".pdf", context.cacheDir)
        PDDocument().use { doc ->
            val page = PDPage(PDRectangle.A4); doc.addPage(page)
            PDPageContentStream(doc, page).use { stream ->
                stream.beginText(); stream.setFont(PDType1Font.HELVETICA, 24f)
                stream.newLineAtOffset(60f, 700f); stream.showText("Original 2026"); stream.endText()
            }
            doc.save(file)
        }
        return file
    }
    @Test fun rewritesOriginalTextRatherThanCoveringIt() {
        val file = sample()
        try {
            val uri = Uri.fromFile(file)
            val run = readNativeText(context, uri, 0).first()
            val bytes = PdfPageEngine(context).export(uri, listOf(PageEdit(0, 0)), contentEdits = listOf(PdfNativeTextEdit(0, 0, run.tokenIndex, "Updated 2027")))
            PDDocument.load(bytes).use { doc ->
                val text = PDFTextStripper().getText(doc)
                assertTrue(text.contains("Updated 2027")); assertFalse(text.contains("Original"))
            }
        } finally { file.delete() }
    }
    @Test fun modifiedPagesPreviewWithoutSavingAndCopiedPagesKeepOwnWatermark() = runBlocking {
        val file = sample()
        try {
            val uri = Uri.fromFile(file)
            val engine = PdfPageEngine(context)
            val originalRenderer = PdfRendererService(context)
            val original = try { originalRenderer.renderPage(uri, 0, 900) } finally { originalRenderer.close() }
            val overlay = PdfTextEdit(0, "LIVE PREVIEW", .1f, .4f, fontSize = 40f, colorArgb = 0xFFD32F2F.toInt(), bold = true)
            val preview = renderLivePdfPage(context, engine, uri, PageEdit(0, 0), listOf(overlay), null, 900).single()
            assertEquals(original.width, preview.width)
            assertEquals(original.height, preview.height)
            assertFalse(original.sameAs(preview))
            val watermark = PdfWatermarkEdit(0, "COPY ONLY", pageId = 1, tiled = true)
            val first = renderLivePdfPage(context, engine, uri, PageEdit(0, 0), listOf(watermark), null, 900).single()
            val second = renderLivePdfPage(context, engine, uri, PageEdit(1, 0), listOf(watermark), null, 900).single()
            assertTrue(original.sameAs(first)); assertFalse(first.sameAs(second))
            original.recycle(); preview.recycle(); first.recycle(); second.recycle()
        } finally { file.delete() }
    }
}
