package com.zhikanyeye.pdfoca.pdf

import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDColor
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDDeviceRGB
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotation
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationSquareCircle
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationTextMarkup
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDBorderStyleDictionary

enum class MarkupKind(val title: String, val color: Int) {
    HIGHLIGHT("高亮", 0xFFFFC83D.toInt()),
    UNDERLINE("下划线", 0xFF167BA6.toInt()),
    STRIKEOUT("删除线", 0xFFCB3630.toInt()),
    BOX("方框", 0xFFCB3630.toInt())
}

internal fun applyMarkup(document: PDDocument, page: PDPage, rotation: Int, marks: List<PdfAnnotationEdit>) {
    if (marks.isEmpty()) return
    val crop = page.cropBox
    fun point(x: Float, y: Float): Pair<Float, Float> {
        val (left, top) = when (Math.floorMod(rotation, 360)) {
            90 -> y to (1f - x)
            180 -> (1f - x) to (1f - y)
            270 -> (1f - y) to x
            else -> x to y
        }
        return (crop.lowerLeftX + left * crop.width) to (crop.upperRightY - top * crop.height)
    }

    val additions = marks.map { mark ->
        val rect = mark.rect
        val points = listOf(point(rect.left, rect.top), point(rect.right, rect.top),
            point(rect.left, rect.bottom), point(rect.right, rect.bottom))
        val minX = points.minOf { it.first }
        val minY = points.minOf { it.second }
        val bounds = PDRectangle(minX, minY, points.maxOf { it.first } - minX, points.maxOf { it.second } - minY)
        val color = PDColor(floatArrayOf(
            ((mark.colorArgb shr 16) and 255) / 255f,
            ((mark.colorArgb shr 8) and 255) / 255f,
            (mark.colorArgb and 255) / 255f), PDDeviceRGB.INSTANCE)

        val annotation: PDAnnotation = if (mark.kind == MarkupKind.BOX) {
            PDAnnotationSquareCircle(PDAnnotationSquareCircle.SUB_TYPE_SQUARE).apply {
                rectangle = bounds
                this.color = color
                borderStyle = PDBorderStyleDictionary().apply { width = 1.6f }
                constructAppearances(document)
            }
        } else {
            val subtype = when (mark.kind) {
                MarkupKind.HIGHLIGHT -> PDAnnotationTextMarkup.SUB_TYPE_HIGHLIGHT
                MarkupKind.UNDERLINE -> PDAnnotationTextMarkup.SUB_TYPE_UNDERLINE
                else -> PDAnnotationTextMarkup.SUB_TYPE_STRIKEOUT
            }
            PDAnnotationTextMarkup(subtype).apply {
                rectangle = bounds
                this.color = color
                constantOpacity = if (mark.kind == MarkupKind.HIGHLIGHT) mark.opacity else 1f
                quadPoints = points.flatMap { listOf(it.first, it.second) }.toFloatArray()
                constructAppearances(document)
            }
        }
        annotation.setPrinted(true)
        annotation.page = page
        annotation
    }
    // The imported page can share its annotation array with other copies of the source.
    page.annotations = page.annotations + additions
}
