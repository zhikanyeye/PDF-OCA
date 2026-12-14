package com.zhikanyeye.pdfoca.ocr

import android.content.Context
import android.net.Uri
import com.paddle.ocr.model.OCRResult
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType0Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.zhikanyeye.pdfoca.documents.loadDocumentImage
import com.tom_roush.pdfbox.pdmodel.graphics.state.RenderingMode
import com.zhikanyeye.pdfoca.documents.readPageText
import com.tom_roush.pdfbox.util.Matrix
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal data class SearchableLine(val text: String, val left: Float, val top: Float, val right: Float, val bottom: Float)
internal data class SearchablePage(val sourceIndex: Int, val extraRotation: Int, val lines: List<SearchableLine>)
internal data class SearchableExport(val pages: Int, val skipped: Int, val unsupportedCharacters: Int)

internal fun OCRResult.searchableLine(width: Int, height: Int): SearchableLine {
    val points = box.points
    return SearchableLine(text, points.minOf { it.x } / width, points.minOf { it.y } / height,
        points.maxOf { it.x } / width, points.maxOf { it.y } / height)
}

internal suspend fun exportSearchablePdf(context: Context, source: Uri, recognized: List<SearchablePage>,
    file: File, imageMode: Boolean = false, onProgress: suspend (Int, Int) -> Unit = { _, _ -> }): SearchableExport =
    withContext(Dispatchers.IO) {
        PDFBoxResourceLoader.init(context)
        val memory = MemoryUsageSetting.setupMixed(32L * 1024 * 1024).setTempDir(context.cacheDir)
        val document = if (imageMode) PDDocument(memory) else context.contentResolver.openInputStream(source).use { input ->
            PDDocument.load(requireNotNull(input) { "无法打开 PDF" }, memory)
        }
        document.use {
            check(!document.isEncrypted) { "请先解除 PDF 保护" }
            if (imageMode) {
                val bitmap = loadDocumentImage(context, source, 3000)
                try {
                    val page = PDPage(PDRectangle(bitmap.width * .5f, bitmap.height * .5f))
                    document.addPage(page)
                    val image = JPEGFactory.createFromImage(document, bitmap, .94f)
                    PDPageContentStream(document, page).use { stream ->
                        stream.drawImage(image, 0f, 0f, page.mediaBox.width, page.mediaBox.height)
                    }
                } finally { bitmap.recycle() }
            }
            val targetPages = recognized.distinctBy { it.sourceIndex }
            val wanted = targetPages.mapTo(mutableSetOf()) { it.sourceIndex }
            val existing = mutableMapOf<Int, String>()
            if (!imageMode) readPageText(document, { ensureActive() }) { page, text ->
                if (page - 1 in wanted) existing[page - 1] = searchableComparison(text)
            }
            val font by lazy {
                val asset = try { context.assets.open("fonts/ocr-text.ttf") }
                    catch (_: java.io.FileNotFoundException) {
                        java.util.zip.GZIPInputStream(context.assets.open("fonts/ocr-text.ttf.gz"))
                    }
                asset.use { PDType0Font.load(document, it, true) }
            }
            var written = 0
            var skipped = 0
            var unsupported = 0
            var covered = 0
            for ((index, result) in targetPages.withIndex()) {
                ensureActive()
                onProgress(index + 1, targetPages.size)
                val alreadyPresent = existing[result.sourceIndex].orEmpty()
                val lines = result.lines.filter { line ->
                    val text = searchableComparison(line.text)
                    text.isNotEmpty() && text !in alreadyPresent
                }
                if (lines.isEmpty()) {
                    skipped++
                    if (result.lines.any { searchableComparison(it.text).isNotEmpty() }) covered++
                    continue
                }
                val added = addSearchableLines(document, document.getPage(result.sourceIndex), font, result.extraRotation, lines)
                if (added.first > 0) written++ else skipped++
                unsupported += added.second
            }
            require(written > 0 || covered > 0) { "未能生成可搜索文字，请检查识别结果和字符支持" }
            ensureActive()
            document.save(file)
            SearchableExport(written, skipped, unsupported)
        }
    }

private fun searchableComparison(text: String) = text.filterNot(Char::isWhitespace).lowercase()

private fun addSearchableLines(document: PDDocument, page: PDPage, font: PDType0Font, extraRotation: Int,
    lines: List<SearchableLine>): Pair<Int, Int> {
    val crop = page.cropBox
    val rotation = Math.floorMod(page.rotation + extraRotation, 360)
    val sideways = rotation == 90 || rotation == 270
    val width = if (sideways) crop.height else crop.width
    val height = if (sideways) crop.width else crop.height
    val left = crop.lowerLeftX
    val bottom = crop.lowerLeftY
    val transform = when (rotation) {
        90 -> Matrix(0f, 1f, -1f, 0f, left + crop.width, bottom)
        180 -> Matrix(-1f, 0f, 0f, -1f, left + crop.width, bottom + crop.height)
        270 -> Matrix(0f, -1f, 1f, 0f, left, bottom + crop.height)
        else -> Matrix.getTranslateInstance(left, bottom)
    }
    var count = 0
    var unsupported = 0
    // Test encoding once per distinct character, then reuse it for every line on this page.
    val supported = mutableMapOf<Int, Boolean>()
    PDPageContentStream(document, page, PDPageContentStream.AppendMode.APPEND, true, true).use { stream ->
        stream.saveGraphicsState()
        stream.transform(transform)
        for (line in lines) {
            val text = buildString {
                line.text.codePoints().forEach { code ->
                    val symbol = String(Character.toChars(code))
                    if (supported.getOrPut(code) { runCatching { font.encode(symbol) }.isSuccess }) append(symbol)
                    else { append(' '); unsupported++ }
                }
            }.trim()
            if (text.isBlank()) continue
            val boxWidth = (line.right.coerceIn(0f, 1f) - line.left.coerceIn(0f, 1f)) * width
            val boxHeight = (line.bottom.coerceIn(0f, 1f) - line.top.coerceIn(0f, 1f)) * height
            if (!boxWidth.isFinite() || !boxHeight.isFinite() || boxWidth <= 0f || boxHeight <= 0f) continue
            val nominalWidth = font.getStringWidth(text) * boxHeight / 1000f
            if (nominalWidth <= 0f) continue
            stream.beginText()
            stream.setFont(font, boxHeight)
            stream.setRenderingMode(RenderingMode.NEITHER)
            stream.setHorizontalScaling((100f * boxWidth / nominalWidth).coerceIn(1f, 1000f))
            stream.newLineAtOffset(line.left.coerceIn(0f, 1f) * width, (1f - line.bottom.coerceIn(0f, 1f)) * height + boxHeight * .15f)
            stream.showText(text)
            stream.endText()
            count++
        }
        stream.restoreGraphicsState()
    }
    return count to unsupported
}
