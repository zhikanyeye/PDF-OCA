package com.zhikanyeye.pdfoca.pdf

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.font.PDType0Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.util.Matrix
import java.io.ByteArrayOutputStream
import kotlin.math.ceil
import kotlin.math.floor

internal fun buildScanEdit(bitmap: Bitmap, page: PageEdit, lines: List<ScanTextPlacement>,
    images: List<ScanImagePlacement>): PdfScanEdit {
    val background = bitmap.copy(Bitmap.Config.ARGB_8888, true) ?: error("无法复制扫描页")
    fun bounds(rect: CropRect) = RectF(rect.left * bitmap.width, rect.top * bitmap.height,
        rect.right * bitmap.width, rect.bottom * bitmap.height)
    fun backgroundColor(rect: RectF): Int {
        val points = listOf(
            rect.left - 2 to rect.top - 2, rect.right + 2 to rect.top - 2,
            rect.left - 2 to rect.bottom + 2, rect.right + 2 to rect.bottom + 2,
            rect.centerX() to rect.top - 2, rect.centerX() to rect.bottom + 2
        )
        return points.map { (x, y) ->
            bitmap.getPixel(x.toInt().coerceIn(0, bitmap.width - 1), y.toInt().coerceIn(0, bitmap.height - 1))
        }.sortedBy { color -> ((color shr 16) and 255) + ((color shr 8) and 255) + (color and 255) }[3]
    }
    try {
        val canvas = Canvas(background)
        val paint = Paint()
        for (rect in lines.map { it.rect } + images.map { it.rect }) {
            val area = bounds(rect)
            paint.color = backgroundColor(area)
            canvas.drawRect(floor(area.left) - 1, floor(area.top) - 1, ceil(area.right) + 1, ceil(area.bottom) + 1, paint)
        }
        val bytes = ByteArrayOutputStream().use { output ->
            check(background.compress(Bitmap.CompressFormat.PNG, 100, output)) { "无法编码扫描页" }
            output.toByteArray()
        }
        return PdfScanEdit(page.sourceIndex, page.id, bytes, lines, images, sourceRotation = page.rotation)
    } finally { background.recycle() }
}

internal fun writeEditedScan(document: PDDocument, page: PDPage,
    edit: PdfScanEdit, textFont: () -> PDType0Font) {
    val box = page.cropBox
    val angle = Math.floorMod(page.rotation + edit.sourceRotation, 360)
    val sideways = angle == 90 || angle == 270
    val width = if (sideways) box.height else box.width
    val height = if (sideways) box.width else box.height
    val x = box.lowerLeftX
    val y = box.lowerLeftY
    val transform = when (angle) {
        90 -> Matrix(0f, 1f, -1f, 0f, x + box.width, y)
        180 -> Matrix(-1f, 0f, 0f, -1f, x + box.width, y + box.height)
        270 -> Matrix(0f, -1f, 1f, 0f, x, y + box.height)
        else -> Matrix.getTranslateInstance(x, y)
    }
    require(page.annotations.all { it.subtype == "Link" }) { "请先移除该扫描页的现有注释或表单，再重建页面" }
    // The original full-page scan is no longer drawn or retained as a page resource.
    page.resources = com.tom_roush.pdfbox.pdmodel.PDResources()
    page.cosObject.setBoolean(com.tom_roush.pdfbox.cos.COSName.getPDFName("PDFOCAScanEdit"), true)
    PDPageContentStream(document, page, PDPageContentStream.AppendMode.OVERWRITE, true, false).use { stream ->
        stream.transform(transform)
        stream.drawImage(PDImageXObject.createFromByteArray(document, edit.background, "scan-background"), 0f, 0f, width, height)
        for ((rect, bytes) in edit.pictures) {
            val image = PDImageXObject.createFromByteArray(document, bytes, "scan-picture")
            val targetWidth = (rect.right - rect.left) * width
            val targetHeight = (rect.bottom - rect.top) * height
            val ratio = minOf(targetWidth / image.width, targetHeight / image.height)
            val fittedWidth = image.width * ratio
            val fittedHeight = image.height * ratio
            stream.drawImage(image, rect.left * width + (targetWidth - fittedWidth) / 2,
                (1 - rect.bottom) * height + (targetHeight - fittedHeight) / 2, fittedWidth, fittedHeight)
        }
        // Preserve the original pixels of untouched OCR lines and make them searchable.
        for ((index, line) in (edit.lines + edit.searchable).withIndex()) {
            val (rect, raw, color) = line
            val hidden = index >= edit.lines.size
            val text = raw.trim()
            if (text.isEmpty()) continue
            val font = textFont()
            val textWidth = try { font.getStringWidth(text) / 1000f }
                catch (e: IllegalArgumentException) { if (hidden) continue else throw IllegalArgumentException("文字包含当前扫描编辑字体不支持的字符：$text", e) }
            val boxHeight = (rect.bottom - rect.top) * height
            val boxWidth = (rect.right - rect.left) * width
            val size = boxHeight * .9f
            stream.setNonStrokingColor((color shr 16) and 255, (color shr 8) and 255, color and 255)
            stream.beginText()
            stream.setFont(font, size)
            if (hidden) stream.setRenderingMode(com.tom_roush.pdfbox.pdmodel.graphics.state.RenderingMode.NEITHER)
            val scale = 100f * boxWidth / (textWidth * size).coerceAtLeast(.001f)
            stream.setHorizontalScaling(if (hidden) scale else minOf(100f, scale))
            stream.newLineAtOffset(rect.left * width, (1 - rect.bottom) * height + boxHeight * .12f)
            stream.showText(text)
            stream.endText()
        }
    }
}
