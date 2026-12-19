package com.zhikanyeye.pdfoca

import android.net.Uri
import androidx.activity.compose.setContent
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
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
    @Test fun editedCopiesAndSearchUseTheSameRevision() = runBlocking {
        val input = sample(3)
        val output = File.createTempFile("revision-", ".pdf", context.cacheDir)
        try {
            val uri = Uri.fromFile(input)
            val engine = PdfPageEngine(context)
            val session = PdfPageEdits(3)
            val token = readNativeText(context, uri, 1).single().tokenIndex
            session.content = listOf(PdfNativeTextEdit(1, 1, token, "Revised 2027"))
            session.duplicateSelected(setOf(1L))
            session.moveById(3, -2)
            session.removeSelected(setOf(2L))
            session.content = session.content.filterNot { it.pageId == 1L }
            val revision = session.current
            val extracted = loadReaderText(context, uri, revision.pages, revision, engine)
            assertEquals(listOf("Revised 2027", "Original 2026", "Original 2026"), extracted)
            engine.exportTo(uri, revision, output)
            PDDocument.load(output).use { saved ->
                val pages = mutableListOf<String>()
                com.zhikanyeye.pdfoca.documents.readPageText(saved, {}) { _, text -> pages.add(text.trim()) }
                assertEquals(extracted, pages)
            }
            val split = PageSplitRequest(1, engine.presetRegions(SplitPreset.HORIZONTAL_2), 3)
            session.splits = mapOf(3L to split)
            engine.exportTo(uri, session.current, output)
            PDDocument.load(output).use { saved -> assertEquals(4, saved.numberOfPages) }
            assertEquals(listOf(0, 1), session.current.ocrTargets(setOf(3L)).map { it.sourceIndex })
            assertEquals(listOf(3), session.current.ocrTargets(setOf(1L)).map { it.sourceIndex })
        } finally { input.delete(); output.delete() }
    }

    @Test fun failedExportKeepsOriginalAndDestinationAndCleansCache() = runBlocking {
        val source = sample()
        val target = File.createTempFile("previous-", ".pdf", context.cacheDir)
        try {
            val uri = Uri.fromFile(source)
            target.writeText("previous")
            var temporary: File? = null
            val failure = runCatching {
                com.zhikanyeye.pdfoca.documents.writeDocumentCopy(context, listOf(uri), Uri.fromFile(target)) {
                    temporary = it
                    it.writeText("partial")
                    error("interrupted")
                }
            }
            assertTrue(failure.isFailure)
            assertEquals("previous", target.readText())
            assertFalse(requireNotNull(temporary).exists())
            val overwrite = runCatching {
                com.zhikanyeye.pdfoca.documents.writeDocumentCopy(context, listOf(uri), uri) { it.writeText("unsafe") }
            }
            assertTrue(overwrite.isFailure)
            PDDocument.load(source).use { assertEquals(1, it.numberOfPages) }
            com.zhikanyeye.pdfoca.documents.writeDocumentCopy(context, listOf(uri), Uri.fromFile(target)) {
                PdfPageEngine(context).mergeTo(listOf(uri, uri), it)
            }
            PDDocument.load(target).use { assertEquals(2, it.numberOfPages) }
        } finally { source.delete(); target.delete() }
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

    @Test fun changingTextLengthKeepsFollowingTextAtItsOriginalPosition() {
        val file = sample()
        try {
            PDDocument.load(file).use { doc ->
                PDPageContentStream(doc, doc.getPage(0), PDPageContentStream.AppendMode.APPEND, true, true).use { stream ->
                    stream.beginText(); stream.setFont(PDType1Font.HELVETICA, 18f); stream.setCharacterSpacing(1.2f); stream.setWordSpacing(2f)
                    stream.newLineAtOffset(60f, 600f); stream.showText("Change me"); stream.showText("FOLLOWING"); stream.endText()
                }
                val bytes = java.io.ByteArrayOutputStream(); doc.save(bytes); file.writeBytes(bytes.toByteArray())
            }
            val uri = Uri.fromFile(file); val page = PageEdit(0, 0)
            val original = inspectOriginalPage(context, uri, page)
            val changing = original.text.first { it.text == "Change me" }
            val following = original.text.first { it.text == "FOLLOWING" }.bounds!!
            for (replacement in listOf("", "A much longer edit")) {
                val output = File.createTempFile("cursor-test-", ".pdf", context.cacheDir)
                try {
                    output.writeBytes(PdfPageEngine(context).export(uri, listOf(page), contentEdits = listOf(PdfNativeTextEdit(0, 0, changing.tokenIndex, replacement))))
                    val actual = inspectOriginalPage(context, Uri.fromFile(output), page).text.first { it.text == "FOLLOWING" }.bounds!!
                    assertEquals(following.left, actual.left, .001f); assertEquals(following.top, actual.top, .001f)
                    PDDocument.load(output).use { assertFalse(PDFTextStripper().getText(it).contains("Change me")) }
                } finally { output.delete() }
            }
        } finally { file.delete() }
    }

    @Test fun textBoxesFollowRotatedCropBoxes() = runBlocking {
        val file = sample()
        try {
            PDDocument.load(file).use { doc ->
                doc.getPage(0).cropBox = PDRectangle(20f, 30f, 500f, 740f); doc.getPage(0).rotation = 90
                val bytes = java.io.ByteArrayOutputStream(); doc.save(bytes); file.writeBytes(bytes.toByteArray())
            }
            val renderer = PdfRendererService(context)
            try {
                for (rotation in listOf(0, 90, 180, 270)) {
                    val page = PageEdit(0, 0, rotation)
                    val rect = inspectOriginalPage(context, Uri.fromFile(file), page).text.first().bounds!!
                    val bitmap = renderer.renderPage(Uri.fromFile(file), 0, 900, rotation)
                    var dark = 0
                    for (y in ((rect.top * bitmap.height).toInt() - 8).coerceAtLeast(0)..((rect.bottom * bitmap.height).toInt() + 8).coerceAtMost(bitmap.height - 1))
                        for (x in ((rect.left * bitmap.width).toInt() - 8).coerceAtLeast(0)..((rect.right * bitmap.width).toInt() + 8).coerceAtMost(bitmap.width - 1)) {
                            val pixel = bitmap.getPixel(x, y)
                            if (android.graphics.Color.red(pixel) < 180) dark++
                        }
                    assertTrue("Text box should contain rendered text at rotation $rotation", dark > 40)
                }
            } finally { renderer.close() }
        } finally { file.delete() }
    }

    @Test fun removesOriginalWatermarkTextAndOnlyOneSharedImageDrawing() {
        val file = sample()
        try {
            PDDocument.load(file).use { doc ->
                val image = android.graphics.Bitmap.createBitmap(60, 30, android.graphics.Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.BLUE) }
                val objectImage = com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory.createFromImage(doc, image); image.recycle()
                PDPageContentStream(doc, doc.getPage(0), PDPageContentStream.AppendMode.APPEND, true, true).use { stream ->
                    stream.drawImage(objectImage, 40f, 40f, 80f, 30f); stream.drawImage(objectImage, 300f, 400f, 80f, 30f)
                    stream.saveGraphicsState()
                    stream.setGraphicsStateParameters(com.tom_roush.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState().apply { nonStrokingAlphaConstant = .25f })
                    stream.beginText(); stream.setFont(PDType1Font.HELVETICA, 48f)
                    stream.setTextMatrix(com.tom_roush.pdfbox.util.Matrix.getRotateInstance(Math.toRadians(35.0), 160f, 300f))
                    stream.showText("DRAFT"); stream.endText(); stream.restoreGraphicsState()
                }
                val bytes = java.io.ByteArrayOutputStream(); doc.save(bytes); file.writeBytes(bytes.toByteArray())
            }
            val uri = Uri.fromFile(file); val page = PageEdit(1, 0)
            val inspection = inspectOriginalPage(context, uri, page)
            val watermark = inspection.objects.first { it.kind == "text" && it.label == "DRAFT" }
            assertTrue(watermark.likelyWatermark)
            val graphics = inspection.objects.filter { it.kind == "graphic" }; assertEquals(2, graphics.size)
            val output = PdfPageEngine(context).export(uri, listOf(PageEdit(0, 0), page), contentEdits = listOf(watermark.removal(page), graphics.first().removal(page)))
            PDDocument.load(output).use { doc ->
                val stripper = PDFTextStripper().apply { startPage = 1; endPage = 1 }; assertTrue(stripper.getText(doc).contains("DRAFT"))
                val modified = PDFTextStripper().apply { startPage = 2; endPage = 2 }.getText(doc)
                assertFalse(modified.contains("DRAFT")); assertTrue(modified.contains("Original 2026"))
                fun drawings(index: Int) = com.tom_roush.pdfbox.pdfparser.PDFStreamParser(doc.getPage(index)).apply { parse() }.tokens
                    .filterIsInstance<com.tom_roush.pdfbox.contentstream.operator.Operator>().count { it.name == "Do" }
                assertEquals(2, drawings(0)); assertEquals(1, drawings(1))
            }
        } finally { file.delete() }
    }

    @Test fun tapsOriginalPageBoxAndEditsItsText() {
        val file = sample()
        val result = java.util.concurrent.atomic.AtomicReference<List<PdfNativeTextEdit>>()
        val device = androidx.test.uiautomator.UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        try {
            device.wakeUp(); device.executeShellCommand("wm dismiss-keyguard")
            androidx.test.core.app.ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity { activity -> activity.setContent {
                    com.zhikanyeye.pdfoca.ui.DocumentTheme {
                        NativeTextDialog(Uri.fromFile(file), PageEdit(0, 0), emptyList(), {}, { result.set(it) })
                    }
                } }
                val box = device.wait(androidx.test.uiautomator.Until.findObject(androidx.test.uiautomator.By.desc("原文：Original 2026")), 20000)
                assertNotNull("Original text should have a selectable page box", box); box.click()
                val input = device.wait(androidx.test.uiautomator.Until.findObject(androidx.test.uiautomator.By.clazz("android.widget.EditText")), 5000)
                assertNotNull(input); input.click(); input.text = "Edited 2027"
                requireNotNull(device.wait(Until.findObject(By.text("替换文字")), 5000)).click()
                val done = device.wait(androidx.test.uiautomator.Until.findObject(androidx.test.uiautomator.By.text("完成").enabled(true)), 20000)
                assertNotNull(done)
                val directory = context.getExternalFilesDir("ui-review")!!.apply { mkdirs() }
                device.takeScreenshot(File(directory, "v1.1.1-on-page-editor.png")); done.click()
                val deadline = android.os.SystemClock.uptimeMillis() + 5000
                while (result.get() == null && android.os.SystemClock.uptimeMillis() < deadline) android.os.SystemClock.sleep(100)
                assertEquals("Edited 2027", result.get()?.single()?.text)
                val output = PdfPageEngine(context).export(Uri.fromFile(file), listOf(PageEdit(0, 0)), contentEdits = result.get())
                PDDocument.load(output).use { doc ->
                    val text = PDFTextStripper().getText(doc)
                    assertTrue(text.contains("Edited 2027"))
                    assertFalse(text.contains("Original"))
                }
            }
        } finally { file.delete() }
    }

    @Test fun reusesSubsetCodesAndReplacesMissingGlyphsWithSearchableText() {
        PDFBoxResourceLoader.init(context)
        val file = File.createTempFile("subset-edit-", ".pdf", context.cacheDir)
        try {
            PDDocument().use { doc ->
                val page = PDPage(PDRectangle.A4); doc.addPage(page)
                val font = com.tom_roush.pdfbox.pdmodel.font.PDType0Font.load(doc, java.io.FileInputStream("/system/fonts/Roboto-Regular.ttf"), true)
                PDPageContentStream(doc, page).use { stream ->
                    stream.beginText(); stream.setFont(font, 22f); stream.newLineAtOffset(60f, 700f); stream.showText("Original 2026"); stream.endText()
                }
                doc.save(file)
            }
            val uri = Uri.fromFile(file); val run = readNativeText(context, uri, 0).single()
            val output = PdfPageEngine(context).export(uri, listOf(PageEdit(0, 0)), contentEdits = listOf(PdfNativeTextEdit(0, 0, run.tokenIndex, "2026 Original")))
            PDDocument.load(output).use { assertTrue(PDFTextStripper().getText(it).contains("2026 Original")) }
            val replaced = PdfPageEngine(context).export(uri, listOf(PageEdit(0, 0)),
                contentEdits = listOf(PdfNativeTextEdit(0, 0, run.tokenIndex, "中文新字 Z")))
            PDDocument.load(replaced).use {
                val extracted = PDFTextStripper().getText(it)
                assertTrue(extracted, extracted.filterNot(Char::isWhitespace).contains("中文新字Z"))
                assertFalse(extracted.contains("Original"))
            }
            val deleted = PdfPageEngine(context).export(uri, listOf(PageEdit(0, 0)),
                contentEdits = listOf(PdfNativeTextEdit(0, 0, run.tokenIndex, "")))
            PDDocument.load(deleted).use { assertTrue(PDFTextStripper().getText(it).isBlank()) }
        } finally { file.delete() }
    }

    @Test fun doesNotOfferInvisibleOcrTextAsVisibleEditableContent() {
        val file = sample()
        try {
            PDDocument.load(file).use { doc ->
                PDPageContentStream(doc, doc.getPage(0), PDPageContentStream.AppendMode.APPEND, true, true).use { stream ->
                    stream.beginText(); stream.setFont(PDType1Font.HELVETICA, 24f)
                    stream.setRenderingMode(com.tom_roush.pdfbox.pdmodel.graphics.state.RenderingMode.NEITHER)
                    stream.newLineAtOffset(60f, 500f); stream.showText("Hidden OCR layer"); stream.endText()
                }
                val bytes = java.io.ByteArrayOutputStream(); doc.save(bytes); file.writeBytes(bytes.toByteArray())
            }
            val inspection = inspectOriginalPage(context, Uri.fromFile(file), PageEdit(0, 0))
            assertTrue(inspection.text.any { it.text == "Original 2026" })
            assertFalse(inspection.text.any { it.text.contains("Hidden OCR") })
        } finally { file.delete() }
    }

    @Test fun addsChineseSearchLayerWithoutChangingVisiblePixels() = runBlocking {
        val source = sample(2)
        val output = File.createTempFile("ocr-layer-", ".pdf", context.cacheDir)
        try {
            PDDocument.load(source).use { document ->
                document.getPage(1).setContents(com.tom_roush.pdfbox.pdmodel.common.PDStream(document))
                document.save(output)
            }
            output.copyTo(source, overwrite = true)
            val input = Uri.fromFile(source)
            val lines = listOf(com.zhikanyeye.pdfoca.ocr.SearchableLine("文档测试 OCR 2026", .1f, .2f, .7f, .25f))
            val result = com.zhikanyeye.pdfoca.ocr.exportSearchablePdf(context, input,
                listOf(
                    com.zhikanyeye.pdfoca.ocr.SearchablePage(0, 0, listOf(lines.single().copy(text = "Original 2026"))),
                    com.zhikanyeye.pdfoca.ocr.SearchablePage(1, 0, lines)
                ), output)
            assertEquals(1, result.pages)
            assertEquals(1, result.skipped)
            assertEquals(0, result.unsupportedCharacters)
            PDDocument.load(output).use {
                val text = PDFTextStripper().getText(it)
                assertEquals(1, Regex("Original 2026").findAll(text).count())
                assertTrue(text.contains("文档测试 OCR 2026"))
            }
            PdfRendererService(context).use { renderer ->
                val baseline = renderer.renderPage(input, 1, 700)
                val exported = renderer.renderPage(Uri.fromFile(output), 1, 700)
                assertTrue(baseline.sameAs(exported))
            }
        } finally { source.delete(); output.delete() }
    }

    @Test fun exportsImageOcrAsSearchablePdf() = runBlocking {
        val photo = File.createTempFile("ocr-photo-", ".png", context.cacheDir)
        val pdf = File.createTempFile("ocr-photo-", ".pdf", context.cacheDir)
        try {
            val bitmap = android.graphics.Bitmap.createBitmap(300, 160, android.graphics.Bitmap.Config.ARGB_8888)
            try {
                bitmap.eraseColor(android.graphics.Color.WHITE)
                photo.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            } finally { bitmap.recycle() }
            val result = com.zhikanyeye.pdfoca.ocr.exportSearchablePdf(context, Uri.fromFile(photo),
                listOf(com.zhikanyeye.pdfoca.ocr.SearchablePage(0, 0, listOf(
                    com.zhikanyeye.pdfoca.ocr.SearchableLine("图片检索 2026", .1f, .15f, .7f, .3f)
                ))), pdf, imageMode = true)
            assertEquals(1, result.pages)
            PDDocument.load(pdf).use {
                assertEquals(1, it.numberOfPages)
                assertTrue(PDFTextStripper().getText(it).contains("图片检索 2026"))
            }
        } finally { photo.delete(); pdf.delete() }
    }

    @Test fun exportsPermissionOnlyPdfWithoutPassword() {
        val file = sample()
        val protected = File.createTempFile("permission-only-", ".pdf", context.cacheDir)
        val unlocked = File.createTempFile("permission-unlocked-", ".pdf", context.cacheDir)
        try {
            val permissions = com.zhikanyeye.pdfoca.documents.PdfPermissions(print = false, copy = false, edit = false)
            com.zhikanyeye.pdfoca.documents.protectPdf(context, Uri.fromFile(file), protected, "", false, "ownership", permissions)
            val uri = Uri.fromFile(protected)
            assertEquals(com.zhikanyeye.pdfoca.documents.PdfUnlockStatus.OPENS_WITHOUT_PASSWORD,
                com.zhikanyeye.pdfoca.documents.inspectPdfProtection(context, uri))
            com.zhikanyeye.pdfoca.documents.protectPdf(context, uri, unlocked, "", true)
            PDDocument.load(unlocked).use {
                assertFalse(it.isEncrypted)
                assertTrue(it.currentAccessPermission.canPrint())
                assertTrue(PDFTextStripper().getText(it).contains("Original 2026"))
            }
            com.zhikanyeye.pdfoca.documents.protectPdf(context, Uri.fromFile(file), protected, "reading", false)
            assertEquals(com.zhikanyeye.pdfoca.documents.PdfUnlockStatus.PASSWORD_REQUIRED,
                com.zhikanyeye.pdfoca.documents.inspectPdfProtection(context, uri))
            assertThrows(com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException::class.java) {
                com.zhikanyeye.pdfoca.documents.protectPdf(context, uri, unlocked, "", true)
            }
        } finally { file.delete(); protected.delete(); unlocked.delete() }
    }

    @Test fun exportsStandardMarkupsOnOnlyTheEditedPageCopy() {
        val file = sample()
        try {
            val edits = MarkupKind.entries.mapIndexed { index, kind ->
                PdfAnnotationEdit(0, CropRect(.15f, .15f + index * .08f, .55f, .20f + index * .08f), kind.color, pageId = 9, kind = kind)
            }
            val bytes = PdfPageEngine(context).export(Uri.fromFile(file), listOf(PageEdit(0, 0), PageEdit(9, 0)), contentEdits = edits)
            PDDocument.load(bytes).use {
                assertTrue(it.getPage(0).annotations.isEmpty())
                val marks = it.getPage(1).annotations
                assertEquals(listOf("Highlight", "Underline", "StrikeOut", "Square"), marks.map { mark -> mark.subtype })
                assertTrue(marks.all { mark -> mark.normalAppearanceStream != null })
                assertTrue(PDFTextStripper().getText(it).contains("Original 2026"))
            }
        } finally { file.delete() }
    }

    @Test fun permissionsUseSeparateOwnerAndOpeningPasswords() {
        val file = sample()
        val output = File.createTempFile("permission-", ".pdf", context.cacheDir)
        val unlocked = File.createTempFile("permission-open-", ".pdf", context.cacheDir)
        try {
            val permissions = com.zhikanyeye.pdfoca.documents.PdfPermissions(print = false, copy = false, edit = false)
            com.zhikanyeye.pdfoca.documents.protectPdf(context, Uri.fromFile(file), output, "reading", false, "ownership", permissions)
            PDDocument.load(output, "reading").use {
                assertFalse(it.currentAccessPermission.isOwnerPermission)
                assertFalse(it.currentAccessPermission.canPrint())
                assertFalse(it.currentAccessPermission.canExtractContent())
                assertFalse(it.currentAccessPermission.canModify())
            }
            assertThrows(IllegalArgumentException::class.java) {
                com.zhikanyeye.pdfoca.documents.protectPdf(context, Uri.fromFile(output), unlocked, "reading", true)
            }
            com.zhikanyeye.pdfoca.documents.protectPdf(context, Uri.fromFile(output), unlocked, "ownership", true)
            PDDocument.load(unlocked).use { assertFalse(it.isEncrypted) }
            com.zhikanyeye.pdfoca.documents.protectPdf(context, Uri.fromFile(file), output, "reading", false, "ownership")
            assertThrows(IllegalArgumentException::class.java) {
                com.zhikanyeye.pdfoca.documents.protectPdf(context, Uri.fromFile(output), unlocked, "reading", true)
            }
            com.zhikanyeye.pdfoca.documents.protectPdf(context, Uri.fromFile(output), unlocked, "ownership", true)
            PDDocument.load(unlocked).use { assertFalse(it.isEncrypted) }
        } finally { file.delete(); output.delete(); unlocked.delete() }
    }

    @Test fun findsOnlyMatchingRepeatedWatermarkTextInRequestedPages() = runBlocking {
        val file = sample(3)
        try {
            PDDocument.load(file).use { doc ->
                repeat(3) { i ->
                    PDPageContentStream(doc, doc.getPage(i), PDPageContentStream.AppendMode.APPEND, true, true).use { stream ->
                        stream.setGraphicsStateParameters(com.tom_roush.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState().apply { nonStrokingAlphaConstant = .25f })
                        stream.beginText()
                        stream.setFont(PDType1Font.HELVETICA, 40f)
                        stream.newLineAtOffset(if (i == 2) 320f else 160f, 300f)
                        stream.showText("PRIVATE")
                        stream.endText()
                    }
                }
                val updated = java.io.ByteArrayOutputStream()
                doc.save(updated)
                file.writeBytes(updated.toByteArray())
            }
            val uri = Uri.fromFile(file)
            val source = PageEdit(0, 0)
            val candidate = inspectOriginalPage(context, uri, source).objects.single { it.label == "PRIVATE" }
            val matches = findRepeatedWatermarks(context, uri, source, setOf(candidate.key), listOf(source, PageEdit(1, 1), PageEdit(2, 2)))
            assertEquals(listOf(1L), matches.map { it.pageId })
        } finally { file.delete() }
    }

    @Test fun adjustsPaperSizeAndKeepsTextAndBookmarkDestinations() = runBlocking {
        val source = sample(2)
        val output = File.createTempFile("paper-test-", ".pdf", context.cacheDir)
        try {
            val bookmark = com.zhikanyeye.pdfoca.documents.PdfBookmark(-1, "Original page", 0, 0)
            com.zhikanyeye.pdfoca.documents.saveBookmarks(context, Uri.fromFile(source), listOf(bookmark), emptySet(), output)
            output.copyTo(source, overwrite = true)
            assertEquals(1, com.zhikanyeye.pdfoca.documents.exportPaperSize(context, Uri.fromFile(source), output, "1",
                com.zhikanyeye.pdfoca.documents.PaperSize.A5, false))
            PDDocument.load(output).use { document ->
                assertEquals(419.528f, document.getPage(0).mediaBox.width, .1f)
                assertEquals(PDRectangle.A4.width, document.getPage(1).mediaBox.width, .1f)
                assertTrue(PDFTextStripper().getText(document).contains("Original 2026"))
            }
            assertEquals(0, com.zhikanyeye.pdfoca.documents.readBookmarks(context, Uri.fromFile(output)).entries.single().pageIndex)
        } finally { source.delete(); output.delete() }
    }

    @Test fun fillsTextFormAndPreservesEditableFieldAfterMarkup() {
        val source = sample()
        val output = File.createTempFile("form-test-", ".pdf", context.cacheDir)
        try {
            PDDocument.load(source).use { document ->
                val form = com.tom_roush.pdfbox.pdmodel.interactive.form.PDAcroForm(document)
                document.documentCatalog.acroForm = form
                form.defaultResources = PDResources().apply { put(com.tom_roush.pdfbox.cos.COSName.getPDFName("Helv"), PDType1Font.HELVETICA) }
                form.defaultAppearance = "/Helv 12 Tf 0 g"
                val field = com.tom_roush.pdfbox.pdmodel.interactive.form.PDTextField(form)
                field.partialName = "Name"
                form.fields = listOf(field)
                val page = document.getPage(0)
                val widget = field.widgets.single()
                widget.rectangle = PDRectangle(45f, 500f, 180f, 34f)
                widget.page = page
                page.annotations = listOf(widget)
                document.save(output)
            }
            output.copyTo(source, overwrite = true)
            val uri = Uri.fromFile(source)
            assertEquals("Name", com.zhikanyeye.pdfoca.documents.readPdfForm(context, uri).single().id)
            com.zhikanyeye.pdfoca.documents.fillPdfForm(context, uri, mapOf("Name" to "PDF OCA"), output)
            val edited = PdfPageEngine(context).export(Uri.fromFile(output), listOf(PageEdit(0, 0)),
                contentEdits = listOf(PdfAnnotationEdit(0, CropRect(.1f, .1f, .4f, .15f), kind = MarkupKind.BOX)))
            PDDocument.load(edited).use { document ->
                assertEquals("PDF OCA", document.documentCatalog.acroForm.getField("Name").valueAsString)
                assertEquals(listOf("Widget", "Square"), document.getPage(0).annotations.map { it.subtype })
            }
        } finally { source.delete(); output.delete() }
    }

    @Test fun reconstructsScanWithVisibleSelectableChineseTextAndSeparateImage() = runBlocking {
        val file = sample()
        val png = android.graphics.Bitmap.createBitmap(500, 710, android.graphics.Bitmap.Config.ARGB_8888)
        val picture = android.graphics.Bitmap.createBitmap(30, 20, android.graphics.Bitmap.Config.ARGB_8888)
        try {
            png.eraseColor(android.graphics.Color.WHITE)
            picture.eraseColor(android.graphics.Color.BLUE)
            android.graphics.Canvas(png).drawRect(55f, 78f, 260f, 105f, android.graphics.Paint())
            fun encode(bitmap: android.graphics.Bitmap) = java.io.ByteArrayOutputStream().use {
                bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
                it.toByteArray()
            }
            PDDocument().use { doc ->
                val page = PDPage(PDRectangle.A4); doc.addPage(page)
                val image = com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject.createFromByteArray(doc, encode(png), "original")
                PDPageContentStream(doc, page).use { it.drawImage(image, 0f, 0f, page.mediaBox.width, page.mediaBox.height) }
                doc.save(file)
            }
            val page = PageEdit(0, 0)
            val edit = buildScanEdit(png, page, listOf(ScanTextPlacement(CropRect(.10f, .10f, .55f, .16f), "扫描改字 ABC")),
                listOf(ScanImagePlacement(CropRect(.12f, .50f, .45f, .70f), encode(picture))))
            val bytes = PdfPageEngine(context).export(Uri.fromFile(file), listOf(page), contentEdits = listOf(edit))
            PDDocument.load(bytes).use { doc ->
                assertTrue(PDFTextStripper().getText(doc).contains("扫描改字 ABC"))
                val edited = doc.getPage(0)
                assertEquals(2, edited.resources.xObjectNames.count())
                assertTrue(edited.resources.fontNames.any())
            }
            val cleaned = android.graphics.BitmapFactory.decodeByteArray(edit.background, 0, edit.background.size)
            try { assertEquals(android.graphics.Color.WHITE, cleaned.getPixel(120, 85)) } finally { cleaned.recycle() }
        } finally { png.recycle(); picture.recycle(); file.delete() }
    }

    @Test fun opensReflowAtSelectedPageAndExposesReadingSettings() {
        val source = sample(24)
        val returned = java.util.concurrent.atomic.AtomicInteger(-1)
        val device = androidx.test.uiautomator.UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        try {
            device.wakeUp()
            device.executeShellCommand("wm dismiss-keyguard")
            androidx.test.core.app.ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity { activity -> activity.setContent {
                    com.zhikanyeye.pdfoca.ui.DocumentTheme {
                        ReflowReader(Uri.fromFile(source), PdfPageEdits(24).current, PdfPageEngine(context), 9) { returned.set(it) }
                    }
                } }
                val page = device.wait(androidx.test.uiautomator.Until.findObject(androidx.test.uiautomator.By.text("第 10 页")), 20000)
                assertNotNull(page)
                device.findObject(androidx.test.uiautomator.By.text("字号与纸张")).click()
                val settings = device.wait(androidx.test.uiautomator.Until.findObject(androidx.test.uiautomator.By.text("阅读外观")), 5000)
                assertNotNull(settings)
                assertNotNull(device.findObject(androidx.test.uiautomator.By.textStartsWith("行距")))
                device.findObject(androidx.test.uiautomator.By.text("完成")).click()
                device.findObject(androidx.test.uiautomator.By.text("返回原版")).click()
                val deadline = android.os.SystemClock.uptimeMillis() + 5000
                while (returned.get() < 0 && android.os.SystemClock.uptimeMillis() < deadline) android.os.SystemClock.sleep(100)
                assertEquals(9, returned.get())
            }
        } finally { source.delete() }
    }

    @Test fun draggingAnInsertedObjectChangesTheSavedPositions() {
        val source = sample()
        val result = java.util.concurrent.atomic.AtomicReference<List<PdfContentEdit>>()
        val device = androidx.test.uiautomator.UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        try {
            device.wakeUp()
            device.executeShellCommand("wm dismiss-keyguard")
            androidx.test.core.app.ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity { activity -> activity.setContent {
                    com.zhikanyeye.pdfoca.ui.DocumentTheme {
                        MoveContentDialog(Uri.fromFile(source), PageEdit(0, 0),
                            listOf(PdfTextEdit(0, "Drag this", .10f, .15f, pageId = 0)), {}, { result.set(it) })
                    }
                } }
                val objectBox = device.wait(androidx.test.uiautomator.Until.findObject(androidx.test.uiautomator.By.desc("可拖动对象 1")), 20000)
                assertNotNull(objectBox)
                val bounds = objectBox.visibleBounds
                assertTrue(device.swipe(bounds.centerX(), bounds.centerY(), bounds.centerX() + 32, bounds.centerY() + 28, 24))
                device.findObject(androidx.test.uiautomator.By.text("应用位置")).click()
                val deadline = android.os.SystemClock.uptimeMillis() + 5000
                while (result.get() == null && android.os.SystemClock.uptimeMillis() < deadline) android.os.SystemClock.sleep(100)
                val moved = result.get()?.single() as? PdfTextEdit
                assertNotNull(moved)
                assertTrue(requireNotNull(moved).x > .15f)
                assertTrue(moved.y > .18f)
            }
        } finally { source.delete() }
    }


    @Test fun searchLocatesSecondOccurrenceInTallPageAndShowsHighlight() {
        PDFBoxResourceLoader.init(context)
        val file = File.createTempFile("search-ui-", ".pdf", context.cacheDir)
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        val uri = Uri.fromFile(file)
        val engine = PdfPageEngine(context)
        val renderer = PdfRendererService(context)
        try {
            PDDocument().use { doc ->
                doc.addPage(PDPage(PDRectangle.A4))
                val page = PDPage(PDRectangle(420f, 1800f))
                doc.addPage(page)
                PDPageContentStream(doc, page).use { stream ->
                    for (y in listOf(1650f, 200f)) {
                        stream.beginText(); stream.setFont(PDType1Font.HELVETICA, 30f)
                        stream.newLineAtOffset(50f, y); stream.showText("Target"); stream.endText()
                    }
                }
                doc.save(file)
            }
            runBlocking {
                val revision = PdfPageEdits(2).current
                val parts = readSearchSections(context, uri, revision, engine)
                val found = searchPdfText(parts.map { it.text }, "target")
                assertEquals(2, found.count)
                var selected: SearchLocation? = null
                readSearchSections(context, uri, revision, engine, parts[1], found.hits[1]) { selected = it }
                assertTrue(requireNotNull(selected).bounds.first().top > .8f)
                val rotated = revision.copy(pages = listOf(PageEdit(2, 1, 90)))
                val section = readSearchSections(context, uri, rotated, engine).single()
                val hits = searchPdfText(listOf(section.text), "Target")
                readSearchSections(context, uri, rotated, engine, section, hits.hits.last()) { selected = it }
                assertTrue(requireNotNull(selected).bounds.first().left < .2f)
            }
            device.wakeUp(); device.executeShellCommand("wm dismiss-keyguard")
            androidx.test.core.app.ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity { activity -> activity.setContent {
                    com.zhikanyeye.pdfoca.ui.DocumentTheme { PdfEditorScreen(renderer, engine, initialUri = uri) }
                } }
                requireNotNull(device.wait(Until.findObject(By.desc("文档内搜索").enabled(true)), 15000)).click()
                val input = requireNotNull(device.wait(Until.findObject(By.clazz("android.widget.EditText")), 5000))
                input.text = "target"
                requireNotNull(device.wait(Until.findObject(By.text("第 2 页 · 第 2 处")), 12000)).click()
                assertTrue(device.wait(Until.hasObject(By.desc("已高亮第 2 页匹配文字")), 18000))
                device.waitForIdle(1500)
                val folder = context.getExternalFilesDir("ui-review")!!.apply { mkdirs() }
                val image = File(folder, "search-target.png")
                assertTrue(device.takeScreenshot(image))
                val screen = android.graphics.BitmapFactory.decodeFile(image.path)
                try {
                    var pixels = 0
                    for (y in screen.height / 5 until screen.height * 9 / 10)
                        for (x in 0 until screen.width) {
                            val rgb = screen.getPixel(x, y)
                            if (android.graphics.Color.red(rgb) > 230 && android.graphics.Color.green(rgb) in 155..240 &&
                                android.graphics.Color.blue(rgb) < 165) pixels++
                        }
                    assertTrue("Target highlight must be on screen: $pixels", pixels > 25)
                } finally { screen.recycle() }
                requireNotNull(device.findObject(By.desc("上一个匹配"))).click()
                assertTrue(device.wait(Until.hasObject(By.text("1 / 2")), 5000))
            }
        } finally { renderer.close(); file.delete() }
    }

    @Test fun scanTapReplaceAndReopenWithUntouchedSearchLayer() {
        PDFBoxResourceLoader.init(context)
        println("Scan test heap limit: ${Runtime.getRuntime().maxMemory()} bytes")
        val file = File.createTempFile("scan-ui-", ".pdf", context.cacheDir)
        val uri = Uri.fromFile(file)
        val result = java.util.concurrent.atomic.AtomicReference<PdfScanEdit>()
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        val image = android.graphics.Bitmap.createBitmap(1200, 480, android.graphics.Bitmap.Config.ARGB_8888)
        try {
            val canvas = android.graphics.Canvas(image)
            canvas.drawColor(android.graphics.Color.WHITE)
            val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { textSize = 80f; color = android.graphics.Color.BLACK }
            canvas.drawText("Original 2026", 100f, 145f, paint)
            canvas.drawText("Document 2027", 100f, 345f, paint)
            PDDocument().use { doc ->
                val page = PDPage(PDRectangle.A4); doc.addPage(page)
                val scan = com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory.createFromImage(doc, image)
                PDPageContentStream(doc, page).use { it.drawImage(scan, 0f, 560f, 595f, 238f) }
                doc.save(file)
            }
            device.wakeUp(); device.executeShellCommand("wm dismiss-keyguard")
            androidx.test.core.app.ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity { activity -> activity.setContent {
                    com.zhikanyeye.pdfoca.ui.DocumentTheme {
                        ScanEditDialog(uri, PageEdit(0, 0), emptyList(), {}, {}, { result.set(it) })
                    }
                } }
                val box = device.wait(Until.findObject(By.descContains("2026")), 45000)
                if (box == null) device.takeScreenshot(File(context.getExternalFilesDir("ui-review"), "scan-detection-failure.png"))
                assertNotNull("OCR should locate a line even on a partially scanned page", box)
                box.click()
                val field = requireNotNull(device.wait(Until.findObject(By.clazz("android.widget.EditText")), 5000))
                field.text = "Updated 2028"
                requireNotNull(device.wait(Until.findObject(By.text("替换文字")), 5000)).click()
                val done = device.wait(Until.findObject(By.text("完成").enabled(true)), 30000)
                val directory = context.getExternalFilesDir("ui-review")!!.apply { mkdirs() }
                device.waitForIdle(1500)
                device.takeScreenshot(File(directory, "scan-edited.png"))
                assertNotNull("Preview must be ready before applying the edit", done)
                assertTrue(device.hasObject(By.desc("扫描文字：Updated 2028")))
                done.click()
                val deadline = android.os.SystemClock.uptimeMillis() + 5000
                while (result.get() == null && android.os.SystemClock.uptimeMillis() < deadline) android.os.SystemClock.sleep(100)
            }
            val edit = requireNotNull(result.get())
            val bytes = PdfPageEngine(context).export(uri, listOf(PageEdit(0, 0)), contentEdits = listOf(edit))
            PDDocument.load(bytes).use {
                val text = PDFTextStripper().getText(it)
                assertTrue(text, text.contains("Updated 2028") && text.contains("2027"))
                assertFalse(text.contains("2026"))
            }
        } finally { image.recycle(); file.delete() }
    }
}
