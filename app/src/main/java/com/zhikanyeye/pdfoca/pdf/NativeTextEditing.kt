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

data class NativeTextRun(val tokenIndex: Int, val text: String)

private fun textOperands(page: PDPage, tokens: List<Any>): Map<Int, Pair<PDFont, String>> {
    var font: PDFont? = null
    val stack = mutableListOf<PDFont?>()
    val result = mutableMapOf<Int, Pair<PDFont, String>>()
    fun decode(value: COSString, current: PDFont): String = ByteArrayInputStream(value.bytes).use { input ->
        buildString {
            while (input.available() > 0) {
                val code = current.readCode(input)
                append(current.toUnicode(code) ?: throw IllegalArgumentException("缺少字符映射"))
            }
        }
    }
    tokens.forEachIndexed { index, token ->
        if (token is Operator) when (token.name) {
            "q" -> stack.add(font)
            "Q" -> if (stack.isNotEmpty()) font = stack.removeAt(stack.lastIndex)
            "Tf" -> { font = (tokens.getOrNull(index - 2) as? COSName)?.let { runCatching { page.resources.getFont(it) }.getOrNull() } }
            "Tj", "TJ", "'", "\"" -> {
                val current = font ?: return@forEachIndexed
                val operand = tokens.getOrNull(index - 1)
                val text = runCatching {
                    when (operand) {
                        is COSString -> decode(operand, current)
                        is COSArray -> buildString { for (item in operand) if (item is COSString) append(decode(item, current)) }
                        else -> ""
                    }
                }.getOrDefault("")
                if (text.isNotBlank()) result[index - 1] = current to text
            }
        }
    }
    return result
}

fun readNativeText(context: Context, uri: Uri, sourceIndex: Int): List<NativeTextRun> {
    context.contentResolver.openInputStream(uri).use { input ->
        PDDocument.load(requireNotNull(input)).use { doc ->
            val page = doc.getPage(sourceIndex)
            val parser = PDFStreamParser(page).apply { parse() }
            return textOperands(page, parser.tokens).map { (index, value) -> NativeTextRun(index, value.second) }
        }
    }
}

/** Rewrite text drawing operands. Unsupported/missing glyphs are rejected by the original font. */
fun applyNativeTextEdits(doc: PDDocument, page: PDPage, edits: List<PdfNativeTextEdit>) {
    if (edits.isEmpty()) return
    val parser = PDFStreamParser(page).apply { parse() }
    val tokens = parser.tokens.toMutableList()
    val operands = textOperands(page, tokens)
    for (edit in edits) {
        val font = operands[edit.tokenIndex]?.first ?: error("原文字段已变化，请重新打开文档")
        val bytes = try { font.encode(edit.text) } catch (e: Exception) {
            throw IllegalArgumentException("原字体不包含输入字符，无法直接替换。可使用新增文字工具。", e)
        }
        tokens[edit.tokenIndex] = if (tokens[edit.tokenIndex] is COSArray) COSArray().apply { add(COSString(bytes)) } else COSString(bytes)
    }
    val stream = PDStream(doc)
    stream.createOutputStream(COSName.FLATE_DECODE).use { ContentStreamWriter(it).writeTokens(tokens) }
    page.setContents(stream)
}

fun validateNativeText(context: Context, uri: Uri, sourceIndex: Int, edits: List<PdfNativeTextEdit>) {
    context.contentResolver.openInputStream(uri).use { input ->
        PDDocument.load(requireNotNull(input)).use { doc -> applyNativeTextEdits(doc, doc.getPage(sourceIndex), edits) }
    }
}
