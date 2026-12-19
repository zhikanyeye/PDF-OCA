package com.zhikanyeye.pdfoca.pdf

import android.content.Context
import android.net.Uri
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.util.Matrix
import com.zhikanyeye.pdfoca.documents.pdfMemory
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import kotlin.math.max
import kotlin.math.min

class PdfPageEngine(private val context: Context) {
    init { PDFBoxResourceLoader.init(context) }

    fun presetRegions(preset: SplitPreset): List<CropRect> = when (preset) {
        SplitPreset.NONE -> listOf(CropRect(0f,0f,1f,1f))
        SplitPreset.HORIZONTAL_2 -> listOf(CropRect(0f,0f,.5f,1f), CropRect(.5f,0f,1f,1f))
        SplitPreset.VERTICAL_2 -> listOf(CropRect(0f,0f,1f,.5f), CropRect(0f,.5f,1f,1f))
        SplitPreset.GRID_2X2 -> grid(2,2)
        SplitPreset.GRID_3X3 -> grid(3,3)
        SplitPreset.CUSTOM, SplitPreset.LINE -> emptyList()
    }

    private fun grid(c: Int, r: Int) = buildList {
        for (row in 0 until r) for (col in 0 until c)
            add(CropRect(col.toFloat()/c,row.toFloat()/r,(col+1f)/c,(row+1f)/r))
    }

    /**
     * Exports the current page order/splits and persists content-level edits.
     * This is intentionally separate from the renderer: rendering is read-only,
     * while this method creates a new PDF document.
     */
    fun export(
        input: Uri,
        edits: List<PageEdit>,
        splitRequests: List<PageSplitRequest> = emptyList(),
        contentEdits: List<PdfContentEdit> = emptyList(),
        output: ByteArrayOutputStream = ByteArrayOutputStream()
    ): ByteArray {
        writePdf(input, edits, splitRequests, contentEdits, output)
        return output.toByteArray()
    }

    internal fun exportTo(input: Uri, revision: PdfRevision, file: File, checkActive: () -> Unit = {}) {
        require(revision.pages.isNotEmpty()) { "至少保留一页" }
        file.outputStream().buffered().use { output ->
            writePdf(input, revision.pages, revision.splits.values.toList(), revision.content, output, checkActive)
        }
    }

    private fun writePdf(
        input: Uri,
        edits: List<PageEdit>,
        splitRequests: List<PageSplitRequest>,
        contentEdits: List<PdfContentEdit>,
        output: OutputStream,
        checkActive: () -> Unit = {}
    ) {
        val bySource = contentEdits.groupBy { it.pageSourceIndex }
        fun editsFor(page: PageEdit) = bySource[page.sourceIndex].orEmpty().filter { it.belongsTo(page) }
        checkActive()
        context.contentResolver.openInputStream(input).use { source ->
            requireNotNull(source) { "无法打开 PDF" }
            PDDocument.load(source, pdfMemory(context)).use { sourceDoc ->
                val scanFonts = java.util.IdentityHashMap<PDDocument, com.tom_roush.pdfbox.pdmodel.font.PDType0Font>()
                val nativeFonts = java.util.IdentityHashMap<PDDocument, com.tom_roush.pdfbox.pdmodel.font.PDType0Font>()
                fun scanFont(document: PDDocument) = scanFonts.getOrPut(document) {
                    documentFont(context, document, contentEdits.asSequence().filterIsInstance<PdfScanEdit>()
                        .flatMap { it.lines.asSequence() + it.searchable.asSequence() }.map { it.text })
                }
                fun nativeFont(document: PDDocument) = nativeFonts.getOrPut(document) {
                    documentFont(context, document, contentEdits.asSequence().filterIsInstance<PdfNativeTextEdit>().map { it.text })
                }
                fun finishNativeFont(document: PDDocument) {
                    // Rewritten text operands bypass PDPageContentStream.setFont and its subset registration.
                    nativeFonts.remove(document)?.subset()
                }
                require(!sourceDoc.isEncrypted) { "请先使用所有者密码解密 PDF" }
                val order = edits.ifEmpty { (0 until sourceDoc.numberOfPages).map { PageEdit(it.toLong(), it) } }
                // Content-only edits can keep the catalog, document outline and form fields intact.
                if (order.isNotEmpty() && splitRequests.isEmpty() && order.size == sourceDoc.numberOfPages &&
                    order.withIndex().all { (index, edit) -> edit.sourceIndex == index }) {
                    for (edit in order) {
                        checkActive()
                        val page = sourceDoc.getPage(edit.sourceIndex)
                        val rotation = Math.floorMod(page.rotation + edit.rotation, 360)
                        applyContentEdits(sourceDoc, page, rotation,
                            editsFor(edit),
                            { scanFont(sourceDoc) }, { nativeFont(sourceDoc) })
                        if (edit.rotation != 0) page.rotation = rotation
                    }
                    finishNativeFont(sourceDoc)
                    sourceDoc.save(output)
                    return
                }
                PDDocument(pdfMemory(context)).use { result ->
                    val requestByPage = splitRequests.filter { it.pageId == null }.associateBy { it.pageIndex }
                    val requestById = splitRequests.filter { it.pageId != null }.associateBy { it.pageId }

                    for (edit in order) {
                        checkActive()
                        val sourcePage = sourceDoc.getPage(edit.sourceIndex)
                        val request = requestById[edit.id] ?: requestByPage[edit.sourceIndex]
                        val polygons = request?.polygons?.takeIf { it.isNotEmpty() }
                            ?: request?.regions?.takeIf { it.isNotEmpty() }?.map {
                                SplitGeometry.rectangle(it.left, it.top, it.right, it.bottom)
                            } ?: listOf(SplitGeometry.fullPage)
                        for (visiblePolygon in polygons) {
                            val polygon = visiblePolygon.map { unrotatePoint(it, sourcePage.rotation + edit.rotation) }
                            val region = CropRect(polygon.minOf { it.x }, polygon.minOf { it.y },
                                polygon.maxOf { it.x }, polygon.maxOf { it.y })
                            checkActive()
                            val page = result.importPage(sourcePage)
                            // importPage omits resources inherited from the source page tree.
                            if (page.resources == null) page.resources = sourcePage.resources
                            applyContentEdits(
                                result,
                                page,
                                sourcePage.rotation + edit.rotation,
                                editsFor(edit),
                                { scanFont(result) }, { nativeFont(result) }
                            )
                            if (request?.polygons?.isNotEmpty() == true) clipPolygon(result, page, polygon)
                            applyCrop(page, region)
                            if (edit.rotation != 0) {
                                page.rotation = ((sourcePage.rotation + edit.rotation) % 360 + 360) % 360
                            }
                        }
                    }
                    require(result.numberOfPages > 0) { "至少保留一页" }
                    finishNativeFont(result)
                    result.save(output)
                }
            }
        }
    }

    fun merge(inputs: List<Uri>): ByteArray = ByteArrayOutputStream().use { output ->
        writeMerged(inputs, output)
        output.toByteArray()
    }

    internal fun mergeTo(inputs: List<Uri>, file: File, checkActive: () -> Unit = {}) {
        file.outputStream().buffered().use { writeMerged(inputs, it, checkActive) }
    }

    private fun writeMerged(inputs: List<Uri>, output: OutputStream, checkActive: () -> Unit = {}) {
        require(inputs.size >= 2) { "请选择至少两个 PDF" }
        PDDocument(pdfMemory(context)).use { result ->
            val merger = com.tom_roush.pdfbox.multipdf.PDFMergerUtility()
            inputs.forEach { uri ->
                checkActive()
                context.contentResolver.openInputStream(uri).use { input ->
                    requireNotNull(input) { "无法打开待合并文件" }
                    PDDocument.load(input, pdfMemory(context)).use { source ->
                        require(!source.isEncrypted) { "请先使用所有者密码解密待合并文档" }
                        merger.appendDocument(result, source)
                    }
                }
            }
            require(result.numberOfPages > 0) { "文件中没有可合并页面" }
            checkActive()
            result.save(output)
        }
    }

    fun split(
        input: Uri,
        requests: List<PageSplitRequest>,
        edits: List<PageEdit> = emptyList(),
        output: ByteArrayOutputStream = ByteArrayOutputStream()
    ): ByteArray = export(input, edits, requests, emptyList(), output)

    internal fun addWatermark(doc: PDDocument, page: PDPage, mark: PdfWatermarkEdit) {
        applyContentEdits(doc, page, page.rotation, listOf(mark))
    }

    private fun applyContentEdits(
        doc: PDDocument,
        page: PDPage,
        rotation: Int,
        edits: List<PdfContentEdit>,
        scanFont: () -> com.tom_roush.pdfbox.pdmodel.font.PDType0Font = { error("缺少扫描编辑字体") },
        nativeFont: () -> com.tom_roush.pdfbox.pdmodel.font.PDType0Font = { error("缺少原文替代字体") }
    ) {
        if (edits.isEmpty()) return
        val scan = edits.filterIsInstance<PdfScanEdit>().lastOrNull()
        if (scan != null) writeEditedScan(doc, page, scan, scanFont)
        else
        applyNativeTextEdits(doc, page, edits.filterIsInstance<PdfNativeTextEdit>(), edits.filterIsInstance<PdfObjectRemovalEdit>(), edits.filterIsInstance<PdfImageReplacement>(), nativeFont)
        applyMarkup(doc, page, rotation, edits.filterIsInstance<PdfAnnotationEdit>())
        val box = page.cropBox
        val angle = (rotation % 360 + 360) % 360
        val sideways = angle == 90 || angle == 270
        val width = if (sideways) box.height else box.width
        val height = if (sideways) box.width else box.height
        val x = box.lowerLeftX
        val y = box.lowerLeftY
        val transform = when (angle) {
            90 -> Matrix(0f, 1f, -1f, 0f, x + box.width, y)
            180 -> Matrix(-1f, 0f, 0f, -1f, x + box.width, y + box.height)
            270 -> Matrix(0f, -1f, 1f, 0f, x, y + box.height)
            else -> Matrix(1f, 0f, 0f, 1f, x, y)
        }
        PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true).use { stream ->
            stream.saveGraphicsState()
            stream.transform(transform)
            edits.forEach { edit ->
                when (edit) {
                    is PdfNativeTextEdit, is PdfObjectRemovalEdit, is PdfImageReplacement, is PdfScanEdit -> Unit
                    is PdfTextEdit -> drawText(doc, stream, edit.text, edit.fontSize, edit.colorArgb,
                        width * edit.x, height * (1f - edit.y), width * edit.width, height * (1f - edit.y),
                        edit.fontFamily, edit.bold, edit.italic, edit.alignment)
                    is PdfImageEdit -> {
                        stream.saveGraphicsState()
                        stream.setGraphicsStateParameters(com.tom_roush.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState().apply { nonStrokingAlphaConstant = edit.opacity.coerceIn(0f, 1f) })
                        val image = PDImageXObject.createFromByteArray(doc, edit.bytes, "pdfoca-image")
                        stream.drawImage(image, width * edit.x, height * (1f - edit.y - edit.height),
                            width * edit.width, height * edit.height)
                        stream.restoreGraphicsState()
                    }
                    is PdfWatermarkEdit -> {
                        stream.saveGraphicsState()
                        val centerY = when (edit.position) { "top" -> height * .85f; "bottom" -> height * .15f; else -> height / 2f }
                        stream.transform(Matrix.getRotateInstance(Math.toRadians(edit.rotation.toDouble()), width / 2f, if (edit.tiled) height / 2f else centerY))
                        val imageBytes = edit.image
                        if (imageBytes != null) {
                            val image = PDImageXObject.createFromByteArray(doc, imageBytes, "pdfoca-image-watermark")
                            val ratio = image.width.toFloat() / image.height
                            val drawWidth = minOf(width * edit.imageWidth, height * .32f * ratio)
                            val drawHeight = drawWidth / ratio
                            stream.setGraphicsStateParameters(com.tom_roush.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState().apply {
                                nonStrokingAlphaConstant = edit.opacity
                            })
                            if (edit.tiled) {
                                for (row in -2..2) for (column in -1..1) {
                                    stream.drawImage(image, column * width * .50f - drawWidth / 2, row * height * .28f - drawHeight / 2, drawWidth, drawHeight)
                                }
                            } else stream.drawImage(image, -drawWidth / 2, -drawHeight / 2, drawWidth, drawHeight)
                        } else {
                            val color = (edit.colorArgb and 0x00FFFFFF) or ((edit.opacity.coerceIn(0f, 1f) * 255).toInt() shl 24)
                            if (edit.tiled) {
                                for (row in -2..2) for (column in -1..1) {
                                    drawText(doc, stream, edit.text, edit.fontSize, color,
                                        column * width * .55f - width * .22f, row * height * .28f + edit.fontSize,
                                        width * .44f, height, alignment = "center")
                                }
                            } else drawText(doc, stream, edit.text, edit.fontSize, color, -width * .4f, edit.fontSize / 2f, width * .8f, height, alignment = "center")
                        }
                        stream.restoreGraphicsState()
                    }
                    is PdfAnnotationEdit -> Unit
                }
            }
            stream.restoreGraphicsState()
        }
    }

    // Android text shaping supports Chinese and multiline text without relying on
    // the PDF base fonts. The transparent overlay preserves the original page.
    private fun drawText(doc: PDDocument, stream: PDPageContentStream, text: String,
        fontSize: Float, color: Int, x: Float, top: Float, width: Float, maxHeight: Float,
        fontFamily: String = "sans-serif", bold: Boolean = false, italic: Boolean = false, alignment: String = "left") {
        if (text.isBlank() || width <= 0f || maxHeight <= 0f) return
        val scale = min(3f, 4096f / width)
        val paint = android.text.TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            textSize = fontSize.coerceIn(4f, 160f) * scale
            this.color = color
            typeface = android.graphics.Typeface.create(fontFamily,
                (if (bold) android.graphics.Typeface.BOLD else 0) or (if (italic) android.graphics.Typeface.ITALIC else 0))
        }
        val layout = android.text.StaticLayout.Builder.obtain(text, 0, text.length, paint,
            (width * scale).toInt().coerceAtLeast(1)).setIncludePad(false)
            .setAlignment(when (alignment) { "center" -> android.text.Layout.Alignment.ALIGN_CENTER; "right" -> android.text.Layout.Alignment.ALIGN_OPPOSITE; else -> android.text.Layout.Alignment.ALIGN_NORMAL }).build()
        val pixelHeight = min(layout.height, (maxHeight * scale).toInt().coerceIn(1, 4096))
        val bitmap = android.graphics.Bitmap.createBitmap(layout.width, pixelHeight, android.graphics.Bitmap.Config.ARGB_8888)
        try {
            layout.draw(android.graphics.Canvas(bitmap))
            val image = com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory.createFromImage(doc, bitmap)
            stream.drawImage(image, x, top - pixelHeight / scale, layout.width / scale, pixelHeight / scale)
        } finally { bitmap.recycle() }
    }

    private fun unrotatePoint(p: SplitPoint, rotation: Int): SplitPoint = when ((rotation % 360 + 360) % 360) {
        90 -> SplitPoint(p.y, 1f - p.x)
        180 -> SplitPoint(1f - p.x, 1f - p.y)
        270 -> SplitPoint(1f - p.y, p.x)
        else -> p
    }

    private fun clipPolygon(doc: PDDocument, page: PDPage, polygon: List<SplitPoint>) {
        val box = page.cropBox
        PDPageContentStream(doc, page, PDPageContentStream.AppendMode.PREPEND, true, false).use { stream ->
            stream.saveGraphicsState()
            polygon.forEachIndexed { index, point ->
                val x = box.lowerLeftX + point.x * box.width
                val y = box.upperRightY - point.y * box.height
                if (index == 0) stream.moveTo(x, y) else stream.lineTo(x, y)
            }
            stream.closePath()
            stream.clip()
        }
        PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, false).use { it.restoreGraphicsState() }
    }

    private fun applyCrop(page: PDPage, region: CropRect) {
        val box = page.cropBox
        val width = box.width
        val height = box.height
        val left = box.lowerLeftX + width * region.left
        val right = box.lowerLeftX + width * region.right
        val top = box.upperRightY - height * region.top
        val bottom = box.upperRightY - height * region.bottom
        val crop = PDRectangle(left, bottom, max(1f, right - left), max(1f, top - bottom))
        page.cropBox = crop
    }
}
