package com.zhikanyeye.pdfoca.documents

import android.content.Context
import android.net.Uri
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.*
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream.AppendMode
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.graphics.form.PDFormXObject
import com.tom_roush.pdfbox.util.Matrix
import com.zhikanyeye.pdfoca.pdf.documentFont
import com.zhikanyeye.pdfoca.pdf.parsePageRanges
import java.io.File

/** Map the visible, upright crop rectangle to and from the PDF's unrotated space. */
internal class VisiblePage(page: PDPage) {
    private val box = page.cropBox
    private val angle = Math.floorMod(page.rotation, 360)
    private val x = box.lowerLeftX
    private val y = box.lowerLeftY
    val width = if (angle % 180 == 0) box.width else box.height
    val height = if (angle % 180 == 0) box.height else box.width
    val toPage = when (angle) {
        90 -> Matrix(0f, 1f, -1f, 0f, x + box.width, y)
        180 -> Matrix(-1f, 0f, 0f, -1f, x + box.width, y + box.height)
        270 -> Matrix(0f, -1f, 1f, 0f, x, y + box.height)
        else -> Matrix(1f, 0f, 0f, 1f, x, y)
    }
    val fromPage = when (angle) {
        90 -> Matrix(0f, -1f, 1f, 0f, -y, x + box.width)
        180 -> Matrix(-1f, 0f, 0f, -1f, x + box.width, y + box.height)
        270 -> Matrix(0f, 1f, -1f, 0f, y + box.height, -x)
        else -> Matrix(1f, 0f, 0f, 1f, -x, -y)
    }
}

internal fun decoratePages(context: Context, doc: PDDocument, indices: List<Int>, settings: PageDecoration,
    numbering: Boolean, checkActive: () -> Unit) {
    val text = if (numbering) sequenceOf("0123456789", settings.label(0, indices.size))
        else sequenceOf(settings.header, settings.footer).filter { it.isNotBlank() }
    val font = if (text.any()) documentFont(context, doc, text) else null
    indices.forEachIndexed { offset, index ->
        checkActive()
        val page = doc.getPage(index)
        val view = VisiblePage(page)
        if (!numbering) settings.background?.let { color ->
            PDPageContentStream(doc, page, AppendMode.PREPEND, true, false).use { stream ->
                stream.saveGraphicsState()
                stream.transform(view.toPage)
                stream.setNonStrokingColor((color shr 16) and 255, (color shr 8) and 255, color and 255)
                stream.addRect(0f, 0f, view.width, view.height)
                stream.fill()
                stream.restoreGraphicsState()
            }
        }
        if (font != null) PDPageContentStream(doc, page, AppendMode.APPEND, true, true).use { stream ->
            stream.saveGraphicsState()
            stream.transform(view.toPage)
            stream.setNonStrokingColor(40, 48, 58)
            fun write(value: String, position: Int) {
                if (value.isBlank()) return
                val units = font.getStringWidth(value) / 1000f
                val size = minOf(settings.size.toFloat(), view.width * .86f / units.coerceAtLeast(.01f), view.height * .15f)
                val (x, y) = numberAnchor(position, view.width, view.height, size * units, size)
                stream.beginText()
                stream.setFont(font, size)
                stream.newLineAtOffset(x, y)
                stream.showText(value)
                stream.endText()
            }
            if (numbering) write(settings.label(offset, indices.size), settings.position)
            else {
                write(settings.header, settings.position % 3)
                write(settings.footer, 6 + settings.position % 3)
            }
            stream.restoreGraphicsState()
        }
    }
}

/** Insert before a fixed page, or at EOF. Save while both source streams are still open. */
internal fun insertPages(context: Context, document: PDDocument, before: Int, blankCount: Int,
    other: Uri?, range: String, output: File, checkActive: () -> Unit): Int {
    require(before in 0..document.numberOfPages) { "插入位置超出页数" }
    val anchor = if (before == document.numberOfPages) null else document.getPage(before)
    if (other == null) {
        require(blankCount in 1..100) { "一次可插入 1–100 张空白页" }
        val size = VisiblePage(document.getPage((before - 1).coerceAtLeast(0)))
        repeat(blankCount) {
            checkActive()
            val blank = PDPage(PDRectangle(size.width, size.height))
            if (anchor == null) document.addPage(blank) else document.pages.insertBefore(blank, anchor)
        }
        document.save(output)
        return blankCount
    }
    return withPdfDocument(context, other) { source ->
        val indices = parsePageRanges(range, source.numberOfPages)
        for (index in indices) {
            checkActive()
            val original = source.getPage(index)
            val imported = document.importPage(original)
            imported.resources = original.resources
            imported.rotation = original.rotation
            if (anchor != null) {
                document.pages.remove(imported)
                document.pages.insertBefore(imported, anchor)
            }
            imported.annotations.forEach { it.page = imported }
        }
        document.save(output)
        indices.size
    }
}

// Bake the normal appearance into the printable artwork, keeping vectors and text.
private fun printableForm(document: PDDocument, page: PDPage): PDFormXObject {
    for (annotation in page.annotations) {
        if (annotation.isHidden || annotation.isInvisible || annotation.isNoView) continue
        val appearance = annotation.normalAppearanceStream ?: continue
        val rect = annotation.rectangle ?: continue
        val box = appearance.bBox ?: continue
        val corners = listOf(box.lowerLeftX, box.upperRightX).flatMap { x ->
            listOf(box.lowerLeftY, box.upperRightY).map { y -> appearance.matrix.transformPoint(x, y) }
        }
        val left = corners.minOf { it.x }
        val bottom = corners.minOf { it.y }
        val w = corners.maxOf { it.x } - left
        val h = corners.maxOf { it.y } - bottom
        if (w <= 0 || h <= 0) continue
        val sx = rect.width / w
        val sy = rect.height / h
        PDPageContentStream(document, page, AppendMode.APPEND, true, true).use {
            it.saveGraphicsState()
            it.transform(Matrix(sx, 0f, 0f, sy, rect.lowerLeftX - sx * left, rect.lowerLeftY - sy * bottom))
            it.drawForm(appearance)
            it.restoreGraphicsState()
        }
    }
    return PDFormXObject(document).apply {
        bBox = page.cropBox
        resources = page.resources ?: PDResources()
        cosObject.createOutputStream(COSName.FLATE_DECODE).use { out -> page.contents.use { it.copyTo(out) } }
    }
}

internal fun printSheets(context: Context, source: PDDocument, indices: List<Int>, grid: GridLayout,
    poster: Boolean, output: File, checkActive: () -> Unit): Int {
    val count = grid.sheets(indices.size, poster)
    PDDocument(pdfMemory(context)).use { dest ->
        fun sheet() = PDPage(PDRectangle(grid.width, grid.height)).also(dest::addPage)
        indices.forEachIndexed { order, index ->
            checkActive()
            val page = source.getPage(index)
            val view = VisiblePage(page)
            val form = printableForm(source, page)
            for (part in 0 until if (poster) grid.cells else 1) {
                checkActive()
                val slot = if (poster) part else order % grid.cells
                val target = if (poster || slot == 0) sheet() else dest.getPage(dest.numberOfPages - 1)
                val p = grid.placement(slot, view.width, view.height, poster)
                PDPageContentStream(dest, target, AppendMode.APPEND, true, true).use {
                    it.saveGraphicsState()
                    it.addRect(p.left, p.bottom, p.width, p.height)
                    it.clip()
                    it.transform(Matrix(p.scale, 0f, 0f, p.scale, p.x, p.y))
                    it.transform(view.fromPage)
                    it.drawForm(form)
                    it.restoreGraphicsState()
                }
            }
        }
        dest.save(output)
    }
    return count
}
