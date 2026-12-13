package com.zhikanyeye.pdfoca.pdf

import android.content.Context
import android.net.Uri
import com.tom_roush.pdfbox.contentstream.operator.Operator
import com.tom_roush.pdfbox.cos.*
import com.tom_roush.pdfbox.pdfparser.PDFStreamParser
import com.tom_roush.pdfbox.pdfwriter.ContentStreamWriter
import com.tom_roush.pdfbox.pdmodel.*
import com.tom_roush.pdfbox.pdmodel.common.PDStream
import com.tom_roush.pdfbox.pdmodel.font.PDFont
import java.io.ByteArrayInputStream

data class NativeTextRun(val tokenIndex: Int, val text: String, val bounds: CropRect? = null)
internal data class NativeTextOperand(val font: PDFont, val text: String, val fontSize: Float,
    val characterSpacing: Float, val wordSpacing: Float, val width: Float, val glyphs: Int, val spaces: Int, val adjustment: Float)
private data class TextState(val font: PDFont? = null, val size: Float = 12f, val characterSpacing: Float = 0f, val wordSpacing: Float = 0f, val renderingMode: Int = 0)
private data class DecodedText(val text: String, val width: Float, val glyphs: Int, val spaces: Int)
private fun decode(value: COSString, font: PDFont): DecodedText = ByteArrayInputStream(value.bytes).use { input ->
    var width = 0f; var glyphs = 0; var spaces = 0
    val text = buildString {
        while (input.available() > 0) {
            val before = input.available()
            val code = font.readCode(input)
            append(font.toUnicode(code) ?: throw IllegalArgumentException("缺少字符映射"))
            width += font.getWidth(code); glyphs++
            if (code == 32 && before - input.available() == 1) spaces++
        }
    }
    DecodedText(text, width, glyphs, spaces)
}
internal fun readNativeTextOperands(page: PDPage, tokens: List<Any>): Map<Int, NativeTextOperand> {
    var state = TextState()
    val stack = mutableListOf<TextState>()
    val result = linkedMapOf<Int, NativeTextOperand>()
    tokens.forEachIndexed { index, token ->
        if (token is Operator) when (token.name) {
            "q" -> stack.add(state)
            "Q" -> if (stack.isNotEmpty()) state = stack.removeAt(stack.lastIndex)
            "Tf" -> state = state.copy(font = (tokens.getOrNull(index - 2) as? COSName)?.let { runCatching { page.resources.getFont(it) }.getOrNull() }, size = (tokens.getOrNull(index - 1) as? COSNumber)?.floatValue() ?: 12f)
            "Tc" -> state = state.copy(characterSpacing = (tokens.getOrNull(index - 1) as? COSNumber)?.floatValue() ?: 0f)
            "Tw" -> state = state.copy(wordSpacing = (tokens.getOrNull(index - 1) as? COSNumber)?.floatValue() ?: 0f)
            "Tr" -> state = state.copy(renderingMode = (tokens.getOrNull(index - 1) as? COSNumber)?.intValue() ?: 0)
            "gs" -> (tokens.getOrNull(index - 1) as? COSName)?.let { name ->
                runCatching { page.resources.getExtGState(name)?.fontSetting }.getOrNull()?.let { setting ->
                    state = state.copy(font = setting.font, size = setting.fontSize)
                }
            }
            "Tj", "TJ", "'", "\"" -> {
                if (token.name == "\"") state = state.copy(wordSpacing = (tokens.getOrNull(index - 3) as? COSNumber)?.floatValue() ?: 0f,
                    characterSpacing = (tokens.getOrNull(index - 2) as? COSNumber)?.floatValue() ?: 0f)
                val current = state.font ?: return@forEachIndexed
                // Editing an invisible OCR layer would leave the scanned picture unchanged.
                if (current.isVertical || state.renderingMode == 3 || state.renderingMode == 7) return@forEachIndexed
                val operand = tokens.getOrNull(index - 1)
                runCatching {
                    val strings = when (operand) { is COSString -> listOf(operand); is COSArray -> operand.filterIsInstance<COSString>(); else -> emptyList() }
                    val decoded = strings.map { decode(it, current) }
                    val text = decoded.joinToString("") { it.text }
                    val adjustment = if (operand is COSArray) operand.filterIsInstance<COSNumber>().sumOf { it.floatValue().toDouble() }.toFloat() else 0f
                    if (text.isNotBlank()) result[index - 1] = NativeTextOperand(current, text, state.size, state.characterSpacing, state.wordSpacing,
                        decoded.sumOf { it.width.toDouble() }.toFloat(), decoded.sumOf { it.glyphs }, decoded.sumOf { it.spaces }, adjustment)
                }
            }
        }
    }
    return result
}

/** Loaded subset fonts often cannot encode again. Reuse their existing character codes. */
private fun encodeNativeText(font: PDFont, text: String, tokens: List<Any>, operands: Map<Int, NativeTextOperand>): ByteArray {
    runCatching { font.encode(text) }.getOrNull()?.let { bytes ->
        if (runCatching { decode(COSString(bytes), font).text == text }.getOrDefault(false)) return bytes
    }
    val dictionary = linkedMapOf<String, ByteArray>()
    operands.filterValues { it.font.cosObject === font.cosObject }.keys.forEach { index ->
        val strings = when (val value = tokens[index]) { is COSString -> listOf(value); is COSArray -> value.filterIsInstance<COSString>(); else -> emptyList() }
        strings.forEach { string ->
            val bytes = string.bytes
            ByteArrayInputStream(bytes).use { input ->
                while (input.available() > 0) {
                    val start = bytes.size - input.available()
                    val code = font.readCode(input)
                    val unicode = font.toUnicode(code)
                    if (!unicode.isNullOrEmpty()) dictionary.putIfAbsent(unicode, bytes.copyOfRange(start, bytes.size - input.available()))
                }
            }
        }
    }
    val choices = dictionary.keys.sortedByDescending { it.length }
    return java.io.ByteArrayOutputStream().use { output ->
        var index = 0
        while (index < text.length) {
            val key = choices.firstOrNull { text.startsWith(it, index) }
                ?: throw IllegalArgumentException("原字体不包含输入字符，无法直接替换。可使用新增文字工具。")
            output.write(dictionary.getValue(key)); index += key.length
        }
        output.toByteArray()
    }
}

fun readNativeText(context: Context, uri: Uri, sourceIndex: Int): List<NativeTextRun> {
    context.contentResolver.openInputStream(uri).use { input ->
        PDDocument.load(requireNotNull(input)).use { doc ->
            val page = doc.getPage(sourceIndex)
            val parser = PDFStreamParser(page).apply { parse() }
            return readNativeTextOperands(page, parser.tokens).map { (index, value) -> NativeTextRun(index, value.text) }
        }
    }
}

/** Replace real operands, retaining the next text object's original cursor position. */
fun applyNativeTextEdits(doc: PDDocument, page: PDPage, edits: List<PdfNativeTextEdit>, removals: List<PdfObjectRemovalEdit> = emptyList(),
    images: List<PdfImageReplacement> = emptyList()) {
    if (edits.isEmpty() && removals.isEmpty() && images.isEmpty()) return
    val parser = PDFStreamParser(page).apply { parse() }
    val tokens = parser.tokens.toMutableList()
    val operands = readNativeTextOperands(page, tokens)
    val deleted = mutableSetOf<Int>()
    val insertAfter = mutableMapOf<Int, List<Any>>()
    val replacements = edits.associateBy { it.tokenIndex }.toMutableMap()
    for (removal in removals) when (removal.kind) {
        "text" -> {
            val operand = operands[removal.objectIndex - 1] ?: error("水印文字对象已变化，请重新打开")
            require(operand.text == removal.signature) { "水印文字对象已变化" }
            replacements[removal.objectIndex - 1] = PdfNativeTextEdit(removal.pageSourceIndex, removal.pageId, removal.objectIndex - 1, "")
        }
        "graphic" -> {
            val index = removal.objectIndex
            require((tokens.getOrNull(index) as? Operator)?.name == "Do" && (tokens.getOrNull(index - 1) as? COSName)?.name == removal.signature) { "图形对象已变化，请重新选择" }
            deleted.add(index - 1); deleted.add(index)
        }
        "annotation" -> Unit
        else -> error("不支持的对象类型")
    }
    for (edit in replacements.values) {
        val operand = operands[edit.tokenIndex] ?: error("原文字段已变化，请重新打开文档")
        val bytes = try { encodeNativeText(operand.font, edit.text, parser.tokens, operands) } catch (e: Exception) {
            throw IllegalArgumentException("原字体不包含输入字符，无法直接替换。可使用新增文字工具。", e)
        }
        val replacement = decode(COSString(bytes), operand.font)
        require(operand.fontSize != 0f) { "原文字号无效" }
        val correction = replacement.width - operand.width + operand.adjustment +
            ((replacement.glyphs - operand.glyphs) * operand.characterSpacing + (replacement.spaces - operand.spaces) * operand.wordSpacing) * 1000f / operand.fontSize
        val operatorIndex = edit.tokenIndex + 1
        val operator = tokens[operatorIndex] as Operator
        if (operator.name == "Tj" || operator.name == "TJ") {
            tokens[edit.tokenIndex] = COSArray().apply { add(COSString(bytes)); add(COSFloat(correction)) }
            tokens[operatorIndex] = Operator.getOperator("TJ")
        } else {
            // Keep quote operators' line movement and spacing changes.
            tokens[edit.tokenIndex] = COSString(bytes)
            insertAfter[operatorIndex] = listOf(COSArray().apply { add(COSFloat(correction)) }, Operator.getOperator("TJ"))
        }
    }
    if (images.isNotEmpty()) {
        val original = requireNotNull(page.resources)
        val copy = COSDictionary(original.cosObject)
        (copy.getDictionaryObject(COSName.XOBJECT) as? COSDictionary)?.let { copy.setItem(COSName.XOBJECT, COSDictionary(it)) }
        val exclusive = PDResources(copy)
        page.resources = exclusive
        for (image in images) {
            val index = image.objectIndex
            if (index in deleted) continue
            val name = tokens.getOrNull(index - 1) as? COSName
            require((tokens.getOrNull(index) as? Operator)?.name == "Do" && name?.name == image.resourceName &&
                original.getXObject(name) is com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject) { "原图片对象已变化，请重新选择" }
            val replacement = com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject.createFromByteArray(doc, image.bytes, "pdfoca-replacement")
            tokens[index - 1] = exclusive.add(replacement)
        }
    }
    val rewritten = buildList<Any> { tokens.forEachIndexed { index, token -> if (index !in deleted) add(token); insertAfter[index]?.let { addAll(it) } } }
    val stream = PDStream(doc)
    stream.createOutputStream(COSName.FLATE_DECODE).use { ContentStreamWriter(it).writeTokens(rewritten) }
    page.setContents(stream)
    val annotationRemovals = removals.filter { it.kind == "annotation" }.associateBy { it.objectIndex }
    if (annotationRemovals.isNotEmpty()) page.annotations = page.annotations.filterIndexed { index, annotation ->
        val removal = annotationRemovals[index]
        if (removal != null) require(annotation.subtype + ":" + annotation.contents.orEmpty() == removal.signature) { "水印批注已变化" }
        removal == null
    }
}

fun validateNativeText(context: Context, uri: Uri, sourceIndex: Int, edits: List<PdfNativeTextEdit>) {
    context.contentResolver.openInputStream(uri).use { input ->
        PDDocument.load(requireNotNull(input)).use { doc -> applyNativeTextEdits(doc, doc.getPage(sourceIndex), edits) }
    }
}
