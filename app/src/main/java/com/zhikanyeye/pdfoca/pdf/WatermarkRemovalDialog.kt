package com.zhikanyeye.pdfoca.pdf

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.*

@Composable
fun WatermarkRemovalDialog(uri: Uri, page: PageEdit, pages: List<PageEdit>, existing: List<PdfContentEdit>, onDismiss: () -> Unit,
    onApply: (List<PdfObjectRemovalEdit>, Boolean) -> Unit) {
    val context = LocalContext.current
    val engine = remember { PdfPageEngine(context) }
    var inspection by remember { mutableStateOf<PdfOriginalPage?>(null) }
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var allObjects by remember { mutableStateOf(false) }
    var removeAdded by remember { mutableStateOf(false) }
    var before by remember { mutableStateOf(false) }
    var bitmap by remember { mutableStateOf<Bitmap?>(null) }
    var loading by remember { mutableStateOf(true) }
    var previewing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    var range by remember { mutableStateOf("") }
    var checkingCopies by remember { mutableStateOf(false) }
    var repeated by remember { mutableStateOf<List<PdfObjectRemovalEdit>?>(null) }
    var repeatError by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(selected, range) {
        repeated = null
        repeatError = null
    }
    fun removals() = inspection?.objects.orEmpty().filter { it.key in selected }.map { it.removal(page) }
    LaunchedEffect(uri, page.id) {
        try {
            inspection = withContext(Dispatchers.IO) { inspectOriginalPage(context, uri, page) }
            selected = existing.filterIsInstance<PdfObjectRemovalEdit>().map { "${it.kind}:${it.objectIndex}" }.toSet()
        } catch (e: CancellationException) { throw e
        } catch (e: Exception) { error = e.message ?: "无法检查水印对象"
        } finally { loading = false }
    }
    LaunchedEffect(inspection, selected, before, removeAdded) {
        if (inspection == null) return@LaunchedEffect
        previewing = true; error = null
        try {
            delay(180)
            val content = existing.filterNot { it is PdfObjectRemovalEdit && it.pageId == page.id ||
                (!before && removeAdded && it is PdfWatermarkEdit) }
            bitmap = renderLivePdfPage(context, engine, uri, page, content + if (before) emptyList() else removals(), null, 1500).single()
        } catch (e: CancellationException) { throw e
        } catch (e: Exception) { error = e.message ?: "删除水印预览失败"
        } finally { previewing = false }
    }
    val candidates = inspection?.objects.orEmpty().filter { allObjects || it.likelyWatermark || it.key in selected }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().systemBarsPadding()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onDismiss) { Icon(Icons.Default.Close, "取消删除水印") }
                    Text("删除已有水印", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    TextButton(enabled = !loading && !previewing && !checkingCopies && error == null, onClick = { onApply(removals() + repeated.orEmpty(), removeAdded) }) { Text("应用") }
                }
                Text("点选水印框，核对预览后应用", Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = MaterialTheme.typography.bodySmall)
                if (loading || previewing) LinearProgressIndicator(Modifier.fillMaxWidth())
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    bitmap?.let { OriginalPageCanvas(it, candidates, selected) { item -> if (!checkingCopies) { selected = if (item.key in selected) selected - item.key else selected + item.key; before = false } } }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(allObjects, { allObjects = it }); Text("显示所有原有文字与图形", style = MaterialTheme.typography.bodySmall)
                    }
                    if (!loading && candidates.isEmpty()) Text("未发现明显的独立水印，可显示所有对象后手动选择。图片像素里的水印暂不能无损删除。")
                    if (existing.any { it is PdfWatermarkEdit }) Row(Modifier.clickable { removeAdded = !removeAdded }, verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(removeAdded, { removeAdded = it }); Text("同时删除本页新增水印")
                    }
                    candidates.forEach { item ->
                        Row(Modifier.fillMaxWidth().clickable { if (!checkingCopies) { selected = if (item.key in selected) selected - item.key else selected + item.key; before = false } }, verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(item.key in selected, null)
                            Column(Modifier.weight(1f)) {
                                Text(item.label.take(100), maxLines = 2, style = MaterialTheme.typography.bodyMedium)
                                Text(item.reason, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    if (pages.size > 1) {
                        HorizontalDivider()
                        Text("查找其他页的同类水印", style = MaterialTheme.typography.titleSmall)
                        OutlinedTextField(range, { range = it }, Modifier.fillMaxWidth(), enabled = !checkingCopies,
                            label = { Text("页码范围") }, supportingText = { Text("留空检查全部页。先选择本页已识别的候选水印。") }, singleLine = true)
                        OutlinedButton(enabled = !checkingCopies && candidates.any { it.key in selected && it.likelyWatermark }, onClick = {
                            val chosen = selected.toSet()
                            val requested = range
                            scope.launch {
                                checkingCopies = true
                                repeatError = null
                                repeated = null
                                try {
                                    val target = parsePageRanges(requested, pages.size).map(pages::get)
                                    repeated = findRepeatedWatermarks(context, uri, page, chosen, target)
                                } catch (e: CancellationException) { throw e
                                } catch (e: Exception) { repeatError = e.message ?: "查找未完成" }
                                finally { checkingCopies = false }
                            }
                        }) { Text(if (checkingCopies) "正在查找…" else "查找同类水印") }
                        repeated?.let { matches ->
                            val pageNumbers = pages.mapIndexedNotNull { index, candidate ->
                                (index + 1).takeIf { matches.any { it.pageId == candidate.id } }
                            }
                            Text(if (matches.isEmpty()) "其他页没有匹配对象"
                                else "其他页匹配 ${matches.size} 个对象 · 第 ${pageNumbers.take(24).joinToString("、")} 页" +
                                    if (pageNumbers.size > 24) "等共 ${pageNumbers.size} 页" else "")
                            if (matches.isNotEmpty()) TextButton(onClick = { repeated = null }) { Text("只处理当前页") }
                        }
                        repeatError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    }
                    Text("倾斜、半透明和背景标记只用于发现候选。正文、印章与扫描整页也可能符合特征，请按页面预览确认。", style = MaterialTheme.typography.bodySmall)
                }
                error?.let { Text(it, Modifier.padding(12.dp), color = MaterialTheme.colorScheme.error) }
                Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("选中 ${selected.size} 个原有对象", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    OutlinedButton(onClick = { before = !before }, enabled = !loading) { Text(if (before) "查看删除后" else "查看删除前") }
                }
            }
        }
    }
}
