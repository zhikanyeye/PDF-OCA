package com.zhikanyeye.pdfoca.documents

import android.content.Context
import android.net.Uri
import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSFloat
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.cos.COSNumber
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.util.Matrix
import com.zhikanyeye.pdfoca.pdf.PdfRendererService
import com.zhikanyeye.pdfoca.pdf.parsePageRanges
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal enum class PaperSize(val label: String, val width: Float, val height: Float) {
    A4("A4", 595.276f, 841.89f), A5("A5", 419.528f, 595.276f), LETTER("Letter", 612f, 792f)
}

/** Crop white borders conservatively, then scale the selected page's vector content as a unit. */
internal suspend fun exportPaperSize(context: Context, input: Uri, output: File, range: String,
    paper: PaperSize?, trim: Boolean): Int = withContext(Dispatchers.IO) {
    require(paper != null || trim) { "请选择纸张尺寸或自动裁白边" }
    val renderer = PdfRendererService(context)
    try {
        val count = renderer.pageCount(input)
        val indices = parsePageRanges(range, count)
        val crops = if (trim) indices.mapNotNull { index ->
            ensureActive()
            val document = renderer.renderPage(input, index, 1000)
            detectPaperContent(document)?.let { index to it }
        }.toMap() else emptyMap()
        withPdfDocument(context, input) { document ->
            var processed = 0
            for (index in indices) {
                ensureActive()
                val page = document.getPage(index)
                val crop = crops[index]?.takeIf { page.annotations.isEmpty() }
                crop?.let { trimPage(page, it) }
                if (paper != null) fitPaper(document, page, paper)
                if (crop != null || paper != null) processed++
            }
            document.save(output)
            processed
        }
    } finally { renderer.close() }
}

private fun detectPaperContent(bitmap: android.graphics.Bitmap): FloatArray? {
    val width = bitmap.width
    val height = bitmap.height
    val row = IntArray(width)
    var left = width
    var top = height
    var right = 0
    var bottom = 0
    for (y in 0 until height) {
        bitmap.getPixels(row, 0, width, 0, y, width, 1)
        for (x in row.indices) {
            val pixel = row[x]
            val red = (pixel shr 16) and 255
            val green = (pixel shr 8) and 255
            val blue = pixel and 255
            if (minOf(red, green, blue) >= 246) continue
            left = minOf(left, x)
            right = maxOf(right, x + 1)
            top = minOf(top, y)
            bottom = maxOf(bottom, y + 1)
        }
    }
    if (right <= left || bottom <= top) return null
    val margin = 12
    return floatArrayOf((left - margin).coerceAtLeast(0).toFloat() / width,
        (top - margin).coerceAtLeast(0).toFloat() / height, (right + margin).coerceAtMost(width).toFloat() / width,
        (bottom + margin).coerceAtMost(height).toFloat() / height)
}

private fun trimPage(page: PDPage, bounds: FloatArray) {
    val (left, top, right, bottom) = bounds
    val (a, b, c, d) = when (Math.floorMod(page.rotation, 360)) {
        90 -> floatArrayOf(top, 1f - right, bottom, 1f - left)
        180 -> floatArrayOf(1f - right, 1f - bottom, 1f - left, 1f - top)
        270 -> floatArrayOf(1f - bottom, left, 1f - top, right)
        else -> bounds
    }
    val box = page.cropBox
    page.cropBox = PDRectangle(box.lowerLeftX + a * box.width, box.upperRightY - d * box.height,
        (c - a) * box.width, (d - b) * box.height)
}

private fun fitPaper(document: PDDocument, page: PDPage, paper: PaperSize) {
    val original = page.cropBox
    val landscape = original.width > original.height
    val targetWidth = if (landscape) paper.height else paper.width
    val targetHeight = if (landscape) paper.width else paper.height
    require(original.width > 0f && original.height > 0f) { "页面尺寸无效" }
    val scale = minOf(targetWidth / original.width, targetHeight / original.height)
    val x = (targetWidth - scale * original.width) / 2f - original.lowerLeftX * scale
    val y = (targetHeight - scale * original.height) / 2f - original.lowerLeftY * scale
    val newBox = PDRectangle(targetWidth, targetHeight)
    PDPageContentStream(document, page, PDPageContentStream.AppendMode.PREPEND, true, false).use {
        it.saveGraphicsState()
        it.transform(Matrix(scale, 0f, 0f, scale, x, y))
        it.addRect(original.lowerLeftX, original.lowerLeftY, original.width, original.height)
        it.clip()
    }
    PDPageContentStream(document, page, PDPageContentStream.AppendMode.APPEND, true, false).use { it.restoreGraphicsState() }
    for (annotation in page.annotations) {
        annotation.rectangle?.let { rect ->
            annotation.rectangle = PDRectangle(rect.lowerLeftX * scale + x, rect.lowerLeftY * scale + y,
                rect.width * scale, rect.height * scale)
        }
        for (key in listOf("QuadPoints", "Vertices", "L", "CL")) {
            (annotation.cosObject.getDictionaryObject(COSName.getPDFName(key)) as? COSArray)?.let { transformCoordinates(it, scale, x, y) }
        }
        (annotation.cosObject.getDictionaryObject(COSName.getPDFName("InkList")) as? COSArray)?.let { strokes ->
            for (index in 0 until strokes.size()) (strokes.getObject(index) as? COSArray)?.let { transformCoordinates(it, scale, x, y) }
        }
    }
    page.mediaBox = newBox
    page.cropBox = newBox
    page.trimBox = newBox
    page.bleedBox = newBox
    page.artBox = newBox
}

private fun transformCoordinates(array: COSArray, scale: Float, x: Float, y: Float) {
    for (index in 0 until array.size()) {
        val value = array.getObject(index) as? COSNumber ?: continue
        array.set(index, COSFloat(value.floatValue() * scale + if (index % 2 == 0) x else y))
    }
}
