package com.zhikanyeye.pdfoca.documents

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.cos.COSStream
import com.tom_roush.pdfbox.pdmodel.*
import com.tom_roush.pdfbox.pdmodel.graphics.form.PDFormXObject
import com.tom_roush.pdfbox.pdmodel.graphics.image.*
import com.zhikanyeye.pdfoca.pdf.PdfRendererService
import com.zhikanyeye.pdfoca.pdf.parsePageRanges
import java.io.File
import java.util.Collections
import java.util.IdentityHashMap
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.*

internal enum class PdfTask(val route: String, val title: String, val hint: String) {
    NUMBER("number", "添加页码", "按选定页的顺序连续编号，原文保留。"),
    STATIONERY("stationery", "页眉页脚与背景", "背景绘制在原文下方。扫描图或白色底图可能遮住背景。"),
    INSERT("insert-pages", "插入页面", "添加空白页或其他 PDF 中的页面。"),
    COMBINE("n-up", "多页合一", "按从左到右、从上到下的顺序拼到 A4 纸上。"),
    POSTER("poster", "海报分割", "将每一页放大并分成多张 A4，打印后按行拼接。"),
    IMAGES("embedded", "提取内嵌图片", "提取图片对象，重复引用只保存一次。普通 JPEG 保留原始数据，其他图片解码为 PNG。"),
    BLANK("blank", "清理空白页", "检查页面、文字层和批注。请复核候选页，再另存副本。"),
    COLOR("monochrome", "灰度与黑白", "所选页面会转换为图片，原文字层将无法搜索。未选页面保持原样。"),
    INFO("properties", "文档属性", "编辑 PDF 文档信息。清空字段会移除对应属性。")
}

internal data class PdfInfo(val title: String = "", val author: String = "", val subject: String = "",
    val keywords: String = "", val creator: String = "", val producer: String = "",
    val hasXmp: Boolean = false, val removeXmp: Boolean = false)

internal fun readPdfInfo(context: Context, uri: Uri) = withPdfDocument(context, uri) { doc ->
    with(doc.documentInformation) {
        PdfInfo(title.orEmpty(), author.orEmpty(), subject.orEmpty(), keywords.orEmpty(),
            creator.orEmpty(), producer.orEmpty(), doc.documentCatalog.metadata != null)
    }
}

internal data class WorkshopOptions(
    val range: String = "", val decoration: PageDecoration = PageDecoration(),
    val grid: GridLayout = GridLayout(), val before: Int = 0, val blanks: Int = 1,
    val other: Uri? = null, val remove: Set<Int> = emptySet(), val threshold: Int? = null,
    val info: PdfInfo = PdfInfo()
)

internal suspend fun runWorkshop(context: Context, input: Uri, output: File, task: PdfTask, options: WorkshopOptions): String =
    withContext(Dispatchers.IO) {
        val job = coroutineContext
        val check = { job.ensureActive() }
        if (task == PdfTask.COLOR) {
            val count = convertColors(context, input, output, options.range, options.threshold)
            return@withContext "已转换 $count 页"
        }
        withPdfDocument(context, input) { doc ->
            val indices = if (task == PdfTask.INSERT) emptyList() else parsePageRanges(options.range, doc.numberOfPages)
            when (task) {
                PdfTask.NUMBER, PdfTask.STATIONERY -> {
                    decoratePages(context, doc, indices, options.decoration, task == PdfTask.NUMBER, check)
                    doc.save(output)
                    "已处理 ${indices.size} 页"
                }
                PdfTask.INSERT -> {
                    val added = insertPages(context, doc, options.before, options.blanks, options.other, options.range, output, check)
                    "已插入 $added 页"
                }
                PdfTask.COMBINE, PdfTask.POSTER -> {
                    val count = printSheets(context, doc, indices, options.grid, task == PdfTask.POSTER, output, check)
                    "已生成 $count 张 A4"
                }
                PdfTask.IMAGES -> extractImages(doc, indices, output, check)
                PdfTask.INFO -> {
                    val fields = options.info
                    with(doc.documentInformation) {
                        title = fields.title.ifBlank { null }
                        author = fields.author.ifBlank { null }
                        subject = fields.subject.ifBlank { null }
                        keywords = fields.keywords.ifBlank { null }
                        creator = fields.creator.ifBlank { null }
                        producer = fields.producer.ifBlank { null }
                    }
                    if (fields.removeXmp) doc.documentCatalog.metadata = null
                    doc.save(output)
                    "已更新文档属性"
                }
                PdfTask.BLANK -> {
                    val remove = options.remove
                    require(remove.isNotEmpty() && remove.size < doc.numberOfPages) { "请至少保留一页" }
                    require(remove.all { it in 0 until doc.numberOfPages }) { "无效页码" }
                    remove.sortedDescending().forEach { index ->
                        check()
                        require(doc.getPage(index).annotations.isEmpty()) { "请重新检查含批注的页面" }
                        doc.removePage(index)
                    }
                    doc.save(output)
                    "已移除 ${remove.size} 页"
                }
                PdfTask.COLOR -> error("颜色转换单独处理")
            }
        }
    }

internal suspend fun findBlankPages(context: Context, uri: Uri): List<Int> = withContext(Dispatchers.IO) {
    val job = coroutineContext
    val candidates = withPdfDocument(context, uri) { doc ->
        val pages = doc.pages.withIndex().filter { it.value.annotations.isEmpty() }.mapTo(mutableSetOf()) { it.index }
        readPageText(doc, { job.ensureActive() }) { index, text ->
            if (text.isNotBlank()) pages.remove(index)
        }
        pages
    }
    PdfRendererService(context, cachePages = false).use { renderer ->
        candidates.filter { index ->
            ensureActive()
            val image = renderer.renderPage(uri, index, 1400)
            try {
                val row = IntArray(image.width)
                (0 until image.height).all { y ->
                    image.getPixels(row, 0, row.size, 0, y, row.size, 1)
                    row.all { pixel -> (pixel and 255) >= 250 && ((pixel ushr 8) and 255) >= 250 &&
                        ((pixel ushr 16) and 255) >= 250 }
                }
            } finally { image.recycle() }
        }
    }
}

private fun extractImages(doc: PDDocument, pages: List<Int>, output: File, checkActive: () -> Unit): String {
    val seen = Collections.newSetFromMap(IdentityHashMap<COSStream, Boolean>())
    var count = 0
    var skipped = 0
    ZipOutputStream(output.outputStream().buffered()).use { zip ->
        fun visit(resources: PDResources?, page: Int, depth: Int) {
            if (resources == null || depth > 50) return
            for (name in resources.xObjectNames) {
                checkActive()
                val obj = resources.getXObject(name) ?: continue
                if (!seen.add(obj.cosObject)) continue
                if (obj is PDFormXObject) visit(obj.resources, page, depth + 1)
                if (obj !is PDImageXObject || obj.isStencil) continue
                val jpeg = obj.cosObject.filters == COSName.DCT_DECODE &&
                    !obj.cosObject.containsKey(COSName.SMASK) && !obj.cosObject.containsKey(COSName.MASK)
                val prefix = "page-${page + 1}-image-${count + 1}"
                if (jpeg) {
                    zip.putNextEntry(ZipEntry("$prefix.jpg"))
                    obj.cosObject.createRawInputStream().use { it.copyTo(zip) }
                } else {
                    if (obj.width.toLong() * obj.height > 16_000_000) { skipped++; continue }
                    val bitmap = try { obj.image } catch (_: java.io.IOException) { null }
                    if (bitmap == null) { skipped++; continue }
                    try {
                        zip.putNextEntry(ZipEntry("$prefix.png"))
                        check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, zip)) { "图片编码失败" }
                    } finally { bitmap.recycle() }
                }
                zip.closeEntry()
                count++
            }
        }
        pages.forEach { visit(doc.getPage(it).resources, it, 0) }
    }
    require(count > 0) { if (skipped > 0) "图片过大或无法解码" else "所选页没有可提取的图片对象" }
    return "已保存 $count 张图片到 ZIP" + if (skipped == 0) "" else "，跳过 $skipped 张过大或无法解码的图片"
}

internal suspend fun convertColors(context: Context, source: Uri, output: File, range: String, threshold: Int?): Int =
    withContext(Dispatchers.IO) {
        PdfRendererService(context, cachePages = false).use { renderer ->
            val indices = parsePageRanges(range, renderer.pageCount(source))
            val job = coroutineContext
            // Process a single bitmap at a time, keeping original physical dimensions and rotation.
            withPdfDocument(context, source) { doc ->
                for (index in indices) {
                    job.ensureActive()
                    val bitmap = renderer.renderPage(source, index, 2200)
                    try {
                        val row = IntArray(bitmap.width)
                        for (y in 0 until bitmap.height) {
                            job.ensureActive()
                            bitmap.getPixels(row, 0, row.size, 0, y, row.size, 1)
                            for (x in row.indices) row[x] = grayPixel(row[x], threshold)
                            bitmap.setPixels(row, 0, row.size, 0, y, row.size, 1)
                        }
                        val page = doc.getPage(index)
                        val view = VisiblePage(page)
                        val image = LosslessFactory.createFromImage(doc, bitmap)
                        page.resources = PDResources()
                        PDPageContentStream(doc, page).use {
                            it.transform(view.toPage)
                            it.drawImage(image, 0f, 0f, view.width, view.height)
                        }
                    } finally { bitmap.recycle() }
                }
                doc.save(output)
            }
            indices.size
        }
    }
