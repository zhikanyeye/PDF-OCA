package com.zhikanyeye.pdfoca.pdf

import android.content.Context
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.zhikanyeye.pdfoca.documents.readPageText
import com.zhikanyeye.pdfoca.documents.withPdfDocument
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal suspend fun loadReaderText(context: Context, uri: Uri, order: List<PageEdit>,
    revision: PdfRevision, engine: PdfPageEngine): List<String> =
    withContext(Dispatchers.IO) {
        val source = mutableMapOf<Int, String>()
        val sourcePages = order.mapTo(mutableSetOf()) { it.sourceIndex }
        var characters = 0
        withPdfDocument(context, uri) { document ->
            readPageText(document, { ensureActive() }) { index, value ->
                if (index - 1 in sourcePages) {
                    characters += value.length
                    require(characters <= 8_000_000) { "文字量过大，请拆分文档后重试" }
                    source[index - 1] = reflowParagraphs(value)
                }
            }
        }
        val edited = revision.content.filter {
            it is PdfScanEdit || it is PdfNativeTextEdit || it is PdfObjectRemovalEdit && it.kind == "text"
        }
        val ids = edited.mapNotNullTo(mutableSetOf()) { it.pageId }
        val changedPages = order.filter { it.id in ids }
        val replacements = mutableMapOf<Long, String>()
        if (changedPages.isNotEmpty()) {
            val file = java.io.File.createTempFile("reader-edits-", ".pdf", context.cacheDir)
            try {
                engine.exportTo(uri, PdfRevision(changedPages, edited), file) { ensureActive() }
                withPdfDocument(context, Uri.fromFile(file)) { doc ->
                    readPageText(doc, { ensureActive() }) { index, text ->
                        replacements[changedPages[index - 1].id] = reflowParagraphs(text)
                    }
                }
            } finally { file.delete() }
        }
        order.map { if (it.id in ids) replacements[it.id].orEmpty() else source[it.sourceIndex].orEmpty() }
    }

@Composable
internal fun PdfSearchDialog(
    pages: List<String>?,
    error: String?,
    query: String,
    onQueryChange: (String) -> Unit,
    hasPendingEdits: Boolean,
    onDismiss: () -> Unit,
    sections: List<SearchSection>? = null,
    onHit: (List<PdfSearchHit>, Int) -> Unit
) {
    val keyword = query.trim()
    val list = key(keyword, pages) { rememberLazyListState() }
    val results by key(keyword, pages) {
        produceState<PdfSearchResults?>(null) {
            if (pages != null && keyword.isNotEmpty()) {
                delay(150)
                val found = withContext(Dispatchers.Default) {
                    searchPdfText(pages, keyword) { ensureActive() }
                }
                value = found
            }
        }
    }
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = MaterialTheme.shapes.extraLarge, tonalElevation = 6.dp) {
            Column(Modifier.fillMaxWidth().heightIn(max = 540.dp).padding(16.dp)) {
                Text("文档内搜索", style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = query,
                    onValueChange = { onQueryChange(it.take(160)) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("关键词") },
                    singleLine = true,
                    trailingIcon = {
                        if (query.isNotEmpty()) TextButton(onClick = { onQueryChange("") }) { Text("清空") }
                    }
                )
                Spacer(Modifier.height(8.dp))
                val found = results
                val status = when {
                    error != null -> error
                    pages == null -> "正在读取文档文字…"
                    keyword.isEmpty() -> "输入关键词，搜索可提取的文字"
                    found == null -> "正在搜索…"
                    found.pagesWithoutText == pages.size -> "未找到文字层，请先离线识别扫描页"
                    found.matchingPages == 0 -> "没有找到匹配的文字"
                    found.hits.size < found.count -> "共 ${found.count} 处，显示前 ${found.hits.size} 处"
                    else -> "共 ${found.count} 处匹配"
                }
                Text(status, style = MaterialTheme.typography.bodyMedium)
                if (found != null && found.pagesWithoutText in 1 until (pages?.size ?: 0)) {
                    Text("${found.pagesWithoutText} 页没有可搜索文字，可先运行 OCR", style = MaterialTheme.typography.bodySmall)
                }
                if (hasPendingEdits) {
                    Text("图片形式的新增文字需通过 OCR 识别后搜索。", style = MaterialTheme.typography.bodySmall)
                }
                if (error == null && (pages == null || (keyword.isNotEmpty() && found == null))) {
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                if (found != null && found.hits.isNotEmpty()) {
                    val matchStyle = SpanStyle(
                        fontWeight = FontWeight.Bold,
                        background = MaterialTheme.colorScheme.tertiaryContainer,
                        color = MaterialTheme.colorScheme.onTertiaryContainer
                    )
                    LazyColumn(state = list, modifier = Modifier.weight(1f, fill = false)) {
                        items(found.hits.size) { index ->
                            val hit = found.hits[index]
                            val section = sections?.getOrNull(hit.page)
                            val part = if (section != null && section.part > 0) " · 分区 ${section.part + 1}" else ""
                            Column(Modifier.fillMaxWidth().clickable { onHit(found.hits, index) }.padding(vertical = 10.dp)) {
                                Text("第 ${(section?.page ?: hit.page) + 1} 页$part · 第 ${hit.occurrence} 处", style = MaterialTheme.typography.labelLarge)
                                Text(buildAnnotatedString {
                                    append(hit.excerpt)
                                    addStyle(matchStyle, hit.matchStart, hit.matchEnd)
                                }, maxLines = 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                            }
                            HorizontalDivider()
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text("关闭") }
                }
            }
        }
    }
}
