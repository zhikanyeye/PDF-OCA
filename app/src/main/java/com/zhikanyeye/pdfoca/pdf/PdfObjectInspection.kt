package com.zhikanyeye.pdfoca.pdf

import android.content.Context
import android.net.Uri
import com.tom_roush.pdfbox.contentstream.operator.Operator
import com.tom_roush.pdfbox.cos.*
import com.tom_roush.pdfbox.pdfparser.PDFStreamParser
import com.tom_roush.pdfbox.pdmodel.*
import com.tom_roush.pdfbox.pdmodel.graphics.form.PDFormXObject
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import kotlin.math.*
import kotlinx.coroutines.ensureActive

/** Bounds refer to the visible, rotated original crop box, normalized from the top left. */
data class PdfOriginalObject(val index: Int, val kind: String, val label: String,
    val bounds: CropRect, val likelyWatermark: Boolean, val reason: String, val signature: String,
    val resourceIdentity: Int? = null, val isImage: Boolean = false) {
    val key: String get() = "$kind:$index"
    fun removal(page: PageEdit) = PdfObjectRemovalEdit(page.sourceIndex, page.id, index, kind, signature)
}
data class PdfOriginalPage(val text: List<NativeTextRun>, val objects: List<PdfOriginalObject>)

internal fun originalBounds(points: List<Pair<Float, Float>>, width: Float, height: Float, rotation: Int): CropRect? {
    val normalized = points.map { (x, y) ->
        val a = x / width; val b = 1f - y / height
        when ((rotation % 360 + 360) % 360) {
            90 -> (1f - b) to a
            180 -> (1f - a) to (1f - b)
            270 -> b to (1f - a)
            else -> a to b
        }
    }
    if (normalized.any { !it.first.isFinite() || !it.second.isFinite() }) return null
    val left = normalized.minOf { it.first }.coerceIn(0f, 1f)
    val right = normalized.maxOf { it.first }.coerceIn(0f, 1f)
    val top = normalized.minOf { it.second }.coerceIn(0f, 1f)
    val bottom = normalized.maxOf { it.second }.coerceIn(0f, 1f)
    return if (right > left && bottom > top) CropRect(left, top, right, bottom) else null
}

/** One page only. No raster OCR or document-wide rescanning when selecting a text box. */
fun inspectOriginalPage(context: Context, uri: Uri, page: PageEdit): PdfOriginalPage {
    return context.contentResolver.openInputStream(uri).use { input ->
        PDDocument.load(requireNotNull(input)).use { inspectOriginalPage(it, page) }
    }
}

private fun inspectOriginalPage(doc: PDDocument, page: PageEdit,
    resources: java.util.IdentityHashMap<COSStream, Int>? = null): PdfOriginalPage {
    val source = doc.getPage(page.sourceIndex)
    val tokens = PDFStreamParser(source).apply { parse() }.tokens
    val operatorIndices = tokens.indices.filter { tokens[it] is Operator }
    val text = readNativeTextOperands(source, tokens)
    val boxes = mutableMapOf<Int, MutableList<Pair<Float, Float>>>()
    val flags = mutableMapOf<Int, Pair<Boolean, String>>()
    val objects = mutableListOf<PdfOriginalObject>()
    val box = source.cropBox
    val rotation = source.rotation + page.rotation
    val stripper = object : PDFTextStripper() {
        var cursor = 0
        var depth = 0
        var active: Int? = null
        val marked = mutableListOf<Boolean>()
        override fun processOperator(operator: Operator, operands: MutableList<COSBase>) {
            val root = depth == 0
            if (root) {
                val index = operatorIndices.getOrNull(cursor++) ?: error("页面对象索引不匹配")
                if (operator.name == "BMC" || operator.name == "BDC") {
                    val tag = (operands.firstOrNull() as? COSName)?.name.orEmpty()
                    marked.add(tag == "Artifact" || operands.toString().contains("Watermark", true))
                }
                if (operator.name == "EMC" && marked.isNotEmpty()) marked.removeAt(marked.lastIndex)
                active = if (text.containsKey(index - 1)) index - 1 else null
                active?.let { token ->
                    val alpha = graphicsState.nonStrokeAlphaConstant
                    flags[token] = (marked.any { it } || alpha < .75) to
                        when { marked.any { it } -> "PDF 标记的背景/装饰内容"; alpha < .75 -> "半透明文字"; else -> "原有文字" }
                }
                if (operator.name == "Do") {
                    val name = operands.lastOrNull() as? COSName
                    val graphic = name?.let { source.resources.getXObject(it) }
                    if (graphic is PDFormXObject || graphic is PDImageXObject) {
                        val matrix = graphicsState.currentTransformationMatrix
                        val local = if (graphic is PDFormXObject) graphic.bBox else com.tom_roush.pdfbox.pdmodel.common.PDRectangle(1f, 1f)
                        val corners = listOf(local.lowerLeftX to local.lowerLeftY, local.upperRightX to local.lowerLeftY,
                            local.upperRightX to local.upperRightY, local.lowerLeftX to local.upperRightY).map { (x, y) ->
                            val point = if (graphic is PDFormXObject) graphic.matrix.transformPoint(x, y) else android.graphics.PointF(x, y)
                            matrix.transformPoint(point.x, point.y).let { (it.x - box.lowerLeftX) to (it.y - box.lowerLeftY) }
                        }
                        originalBounds(corners, box.width, box.height, rotation)?.let { rect ->
                            val alpha = graphicsState.nonStrokeAlphaConstant
                            val angle = abs(Math.toDegrees(atan2(matrix.shearY.toDouble(), matrix.scaleX.toDouble()))) % 180
                            val tilted = angle in 15.0..165.0 && abs(angle - 90) > 10
                            val tagged = marked.any { it } || graphic.cosObject.getDictionaryObject(COSName.getPDFName("OC"))?.toString().orEmpty().contains("Watermark", true)
                            val likely = tagged || alpha < .75 || tilted
                            objects.add(PdfOriginalObject(index, "graphic", if (graphic is PDImageXObject) "图片对象 ${name.name}" else "图形对象 ${name.name}", rect,
                                likely, when { tagged -> "PDF 标记的背景/水印"; alpha < .75 -> "半透明图形"; tilted -> "倾斜图形"; else -> "原有图形（手动选择）" }, name.name,
                            resources?.let { identities -> identities.getOrPut(graphic.cosObject) { identities.size } }, graphic is PDImageXObject))
                        }
                    }
                }
            }
            depth++
            try { super.processOperator(operator, operands) } finally { depth--; if (root) active = null }
        }
        override fun processTextPosition(position: TextPosition) {
            val token = active ?: return
            val matrix = position.textMatrix
            val angle = atan2(matrix.shearY, matrix.scaleX)
            val h = max(position.height, 1f)
            val nx = -sin(angle) * h; val ny = cos(angle) * h
            val points = boxes.getOrPut(token) { mutableListOf() }
            val x = matrix.translateX; val y = matrix.translateY
            points.add((x + nx) to (y + ny)); points.add((position.endX + nx) to (position.endY + ny))
            points.add((x - nx * .3f) to (y - ny * .3f)); points.add((position.endX - nx * .3f) to (position.endY - ny * .3f))
            val degrees = abs(Math.toDegrees(angle.toDouble())) % 180
            if (degrees in 15.0..165.0 && abs(degrees - 90) > 10) flags[token] = true to "倾斜文字"
        }
    }
    stripper.startPage = page.sourceIndex + 1; stripper.endPage = page.sourceIndex + 1
    stripper.getText(doc)
    val runs = text.map { (index, operand) ->
        val bounds = boxes[index]?.let { originalBounds(it, box.width, box.height, rotation) }
        if (bounds != null) {
            val flag = flags[index] ?: (false to "原有文字")
            objects.add(PdfOriginalObject(index + 1, "text", operand.text, bounds, flag.first, flag.second, operand.text))
        }
        NativeTextRun(index, operand.text, bounds)
    }
    source.annotations.forEachIndexed { index, annotation ->
        if (annotation.subtype == "Watermark") {
            val r = annotation.rectangle
            originalBounds(listOf((r.lowerLeftX - box.lowerLeftX) to (r.lowerLeftY - box.lowerLeftY),
                (r.upperRightX - box.lowerLeftX) to (r.upperRightY - box.lowerLeftY)), box.width, box.height, rotation)?.let { rect ->
                val signature = annotation.subtype + ":" + annotation.contents.orEmpty()
                objects.add(PdfOriginalObject(index, "annotation", annotation.contents ?: "水印批注", rect, true, "PDF 水印批注", signature))
            }
        }
    }
    return PdfOriginalPage(runs, objects)
}


/** Match a selected object conservatively across pages in the same document. */
internal suspend fun findRepeatedWatermarks(context: Context, uri: Uri, reference: PageEdit,
    selectedKeys: Set<String>, pages: List<PageEdit>): List<PdfObjectRemovalEdit> =
    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        if (selectedKeys.isEmpty() || pages.isEmpty()) return@withContext emptyList()
        context.contentResolver.openInputStream(uri).use { input ->
            PDDocument.load(requireNotNull(input),
                com.tom_roush.pdfbox.io.MemoryUsageSetting.setupMixed(32L * 1024 * 1024).setTempDir(context.cacheDir)
            ).use document@{ document ->
                require(!document.isEncrypted) { "请先使用所有者密码解密 PDF" }
                val resources = java.util.IdentityHashMap<COSStream, Int>()
                val samples = inspectOriginalPage(document, reference, resources).objects
                    .filter { it.key in selectedKeys && it.likelyWatermark }
                if (samples.isEmpty()) return@document emptyList()
                val roots = mutableMapOf<Pair<Int, Int>, List<PdfOriginalObject>>()
                buildList {
                    for (page in pages) {
                        coroutineContext.ensureActive()
                        if (page.id == reference.id) continue
                        val objects = roots.getOrPut(page.sourceIndex to page.rotation) {
                            inspectOriginalPage(document, page, resources).objects.filter { it.likelyWatermark }
                        }
                        for (candidate in objects) {
                            if (samples.any { it.matchesRepeatedWatermark(candidate) }) add(candidate.removal(page))
                        }
                    }
                }
            }
        }
    }

private fun PdfOriginalObject.matchesRepeatedWatermark(other: PdfOriginalObject): Boolean {
    if (kind != other.kind) return false
    if (kind == "graphic") {
        if (resourceIdentity == null || resourceIdentity != other.resourceIdentity) return false
    } else if (signature != other.signature || reason != other.reason) return false
    val a = bounds
    val b = other.bounds
    return abs(a.left - b.left) <= .035f && abs(a.top - b.top) <= .035f &&
        abs(a.right - b.right) <= .035f && abs(a.bottom - b.bottom) <= .035f
}
