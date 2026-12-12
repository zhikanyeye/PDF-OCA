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
    private fun sample(pageCount: Int = 1): File {
        PDFBoxResourceLoader.init(context)
        val file = File.createTempFile("editable-", ".pdf", context.cacheDir)
        PDDocument().use { doc ->
            repeat(pageCount) {
            val page = PDPage(PDRectangle.A4); doc.addPage(page)
            PDPageContentStream(doc, page).use { stream ->
                stream.beginText(); stream.setFont(PDType1Font.HELVETICA, 24f)
                stream.newLineAtOffset(60f, 700f); stream.showText("Original 2026"); stream.endText()
            }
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
    @Test fun createsLongImageFromSelectedPages() = runBlocking {
        val file = sample(2)
        val output = File.createTempFile("long-test-", ".png", context.cacheDir)
        try {
            assertEquals(2, com.zhikanyeye.pdfoca.documents.exportLongImage(context, Uri.fromFile(file), "1-2", 720, output))
            val options = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            android.graphics.BitmapFactory.decodeFile(output.absolutePath, options)
            assertEquals(720, options.outWidth); assertTrue(options.outHeight > 1800)
        } finally { file.delete(); output.delete() }
    }
    @Test fun encryptionAndPasswordRemovalRoundTrip() {
        val file = sample()
        val protected = File.createTempFile("protected-", ".pdf", context.cacheDir)
        val unlocked = File.createTempFile("unlocked-", ".pdf", context.cacheDir)
        try {
            com.zhikanyeye.pdfoca.documents.protectPdf(context, Uri.fromFile(file), protected, "Test2026!", false)
            assertThrows(com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException::class.java) { PDDocument.load(protected, "wrong").close() }
            PDDocument.load(protected, "Test2026!").use { assertTrue(it.isEncrypted) }
            com.zhikanyeye.pdfoca.documents.protectPdf(context, Uri.fromFile(protected), unlocked, "Test2026!", true)
            PDDocument.load(unlocked).use { assertFalse(it.isEncrypted); assertTrue(PDFTextStripper().getText(it).contains("Original 2026")) }
        } finally { file.delete(); protected.delete(); unlocked.delete() }
    }
    @Test fun compressionReducesImageSizeAndPreservesNativeText() {
        val file = sample()
        val output = File.createTempFile("compressed-", ".pdf", context.cacheDir)
        try {
            PDDocument.load(file).use { doc ->
                val bitmap = android.graphics.Bitmap.createBitmap(1000, 1000, android.graphics.Bitmap.Config.ARGB_8888)
                bitmap.setHasAlpha(false)
                try {
                    val random = java.util.Random(2026)
                    val pixels = IntArray(1000000) { 0xFF000000.toInt() or random.nextInt(0xFFFFFF) }
                    bitmap.setPixels(pixels, 0, 1000, 0, 0, 1000, 1000)
                    val image = com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory.createFromImage(doc, bitmap)
                    PDPageContentStream(doc, doc.getPage(0), PDPageContentStream.AppendMode.APPEND, true, true).use { it.drawImage(image, 40f, 40f, 200f, 200f) }
                    val saved = java.io.ByteArrayOutputStream()
                    doc.save(saved)
                    file.writeBytes(saved.toByteArray())
                } finally { bitmap.recycle() }
            }
            com.zhikanyeye.pdfoca.documents.compressPdf(context, Uri.fromFile(file), output, 500, .5f)
            assertTrue("Compression should reduce the image-heavy sample", output.length() < file.length())
            PDDocument.load(output).use { assertTrue(PDFTextStripper().getText(it).contains("Original 2026")) }
        } finally { file.delete(); output.delete() }
    }

    @Test fun capturesHomeAndToolsLayout() {
        val device = androidx.test.uiautomator.UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        device.wakeUp(); device.executeShellCommand("wm dismiss-keyguard"); device.pressHome()
        val output = context.getExternalFilesDir("ui-review")!!.apply { mkdirs() }
        androidx.test.core.app.ActivityScenario.launch(MainActivity::class.java).use {
            assertTrue(device.wait(androidx.test.uiautomator.Until.hasObject(androidx.test.uiautomator.By.text("你的文档")), 20000))
            device.waitForIdle(1000); assertTrue(device.takeScreenshot(File(output, "v1.1-home.png")))
            device.findObject(androidx.test.uiautomator.By.text("工具")).click()
            assertTrue(device.wait(androidx.test.uiautomator.Until.hasObject(androidx.test.uiautomator.By.text("所有工具")), 15000))
            device.waitForIdle(1000); assertTrue(device.takeScreenshot(File(output, "v1.1-tools.png")))
        }
    }

    @Test fun transparentSignatureHasItsOwnPageAndOpacity() = runBlocking {
        val file = sample()
        try {
            val image = android.graphics.Bitmap.createBitmap(300, 120, android.graphics.Bitmap.Config.ARGB_8888)
            android.graphics.Canvas(image).drawLine(10f, 100f, 280f, 15f, android.graphics.Paint().apply { color = android.graphics.Color.BLUE; strokeWidth = 8f })
            val bytes = java.io.ByteArrayOutputStream().use { image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it); it.toByteArray() }
            image.recycle()
            val uri = Uri.fromFile(file); val engine = PdfPageEngine(context)
            val signature = PdfImageEdit(0, bytes, .1f, .65f, .4f, .15f, opacity = .5f, pageId = 1)
            val original = renderLivePdfPage(context, engine, uri, PageEdit(0, 0), listOf(signature), null, 900).single()
            val signed = renderLivePdfPage(context, engine, uri, PageEdit(1, 0), listOf(signature), null, 900).single()
            assertFalse(original.sameAs(signed)); original.recycle(); signed.recycle()
        } finally { file.delete() }
    }

}
