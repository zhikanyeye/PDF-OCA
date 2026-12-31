package com.zhikanyeye.pdfoca

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.*
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.zhikanyeye.pdfoca.documents.*
import com.zhikanyeye.pdfoca.pdf.PdfRendererService
import java.io.File
import java.util.zip.ZipFile
import org.junit.Assert.*

internal suspend fun checkWorkshopExports(context: Context, folder: File, nativeRendering: Boolean) {
    PDFBoxResourceLoader.init(context)
    folder.mkdirs()
    val file = File(folder, "source.pdf")
    val source = Uri.fromFile(file)
    val red = Bitmap.createBitmap(40, 50, Bitmap.Config.ARGB_8888).apply { setHasAlpha(false); eraseColor(0xffff0000.toInt()) }
    PDDocument().use { doc ->
        val graphic = JPEGFactory.createFromImage(doc, red)
        repeat(3) { index ->
            val page = PDPage(PDRectangle(360f, 480f))
            doc.addPage(page)
            if (index == 1) return@repeat
            if (index == 2) page.rotation = 90
            PDPageContentStream(doc, page).use {
                it.drawImage(graphic, 10f, 20f, 220f, 250f)
            }
        }
        doc.save(file)
    }
    red.recycle()
    suspend fun output(task: PdfTask, options: WorkshopOptions, input: Uri = source): File {
        val out = File(folder, task.route + if (task == PdfTask.IMAGES) ".zip" else ".pdf")
        runWorkshop(context, input, out, task, options)
        assertTrue(out.length() > 0)
        return out
    }

    val numbered = output(PdfTask.NUMBER, WorkshopOptions(range = "1,3",
        decoration = PageDecoration(11, NumberFormat.CHINESE, 8)))
    PDDocument.load(numbered).use {
        val text = PDFTextStripper().getText(it).replace(" ", "")
        assertTrue(text, "第11页" in text && "第12页" in text && "第13页" !in text)
        assertEquals(90, it.getPage(2).rotation)
    }
    val decorated = output(PdfTask.STATIONERY, WorkshopOptions(
        decoration = PageDecoration(header = "项目", footer = "附件", background = 0xffe7f1fb.toInt())))
    PDDocument.load(decorated).use {
        val text = PDFTextStripper().getText(it)
        assertTrue(text, text.contains("项目") && text.contains("附件"))
    }
    val info = PdfInfo("阅读", "作者", "主题", "文档", "工具", "输出")
    assertEquals(info, readPdfInfo(context, Uri.fromFile(output(PdfTask.INFO, WorkshopOptions(info = info)))))
    val blank = output(PdfTask.INSERT, WorkshopOptions(before = 0, blanks = 2))
    PDDocument.load(blank).use {
        assertEquals(5, it.numberOfPages)
        assertFalse(it.getPage(0).hasContents())
        assertTrue(it.getPage(2).hasContents())
    }
    val inserted = output(PdfTask.INSERT, WorkshopOptions(before = 1, other = Uri.fromFile(numbered), range = "3"))
    PDDocument.load(inserted).use {
        assertEquals(4, it.numberOfPages)
        assertEquals(90, it.getPage(1).rotation)
        assertTrue(PDFTextStripper().getText(it).contains("12"))
    }
    val combined = output(PdfTask.COMBINE, WorkshopOptions(), Uri.fromFile(numbered))
    PDDocument.load(combined).use {
        assertEquals(2, it.numberOfPages)
        val text = PDFTextStripper().getText(it)
        assertTrue(text, text.contains("11") && text.contains("12"))
    }
    val poster = output(PdfTask.POSTER, WorkshopOptions(range = "3", grid = GridLayout(2, 2, false, 10)))
    PDDocument.load(poster).use { assertEquals(4, it.numberOfPages) }
    val images = output(PdfTask.IMAGES, WorkshopOptions(), Uri.fromFile(combined))
    ZipFile(images).use { zip ->
        assertEquals(1, zip.size())
        val entry = zip.entries().nextElement()
        assertTrue(entry.name.endsWith(".jpg"))
        zip.getInputStream(entry).use { assertEquals(255, it.read()); assertEquals(216, it.read()) }
    }
    if (nativeRendering) {
        assertEquals(listOf(1), findBlankPages(context, source))
        val mono = output(PdfTask.COLOR, WorkshopOptions(range = "1", threshold = 140))
        PdfRendererService(context).use { renderer ->
            val image = renderer.renderPage(Uri.fromFile(mono), 0, 480)
            assertEquals(0xff000000.toInt(), image.getPixel(100, 330))
            val sheet = renderer.renderPage(Uri.fromFile(combined), 0, 800)
            assertTrue((sheet.getPixel(160, 320) and 255) < 100)
        }
    }
    val cleaned = output(PdfTask.BLANK, WorkshopOptions(remove = setOf(1)))
    PDDocument.load(cleaned).use { assertEquals(2, it.numberOfPages) }
    PDDocument.load(file).use { assertEquals(3, it.numberOfPages) }
}
