package com.zhikanyeye.pdfoca.pdf

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.*

/** Editing workspace: select an original text box directly on the page. */
@Composable
fun NativeTextDialog(uri: Uri, page: PageEdit, existing: List<PdfContentEdit>, onDismiss: () -> Unit,
    onApply: (List<PdfNativeTextEdit>) -> Unit) {
    val context = LocalContext.current
    val engine = remember { PdfPageEngine(context) }
    var inspection by remember { mutableStateOf<PdfOriginalPage?>(null) }
    var values by remember { mutableStateOf<Map<Int, String>>(emptyMap()) }
    var initial by remember { mutableStateOf<Map<Int, String>>(emptyMap()) }
    var undo by remember { mutableStateOf<List<Map<Int, String>>>(emptyList()) }
    var selected by remember { mutableStateOf<Int?>(null) }
    var bitmap by remember { mutableStateOf<Bitmap?>(null) }
    var loading by remember { mutableStateOf(true) }
    var previewing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var confirmExit by remember { mutableStateOf(false) }
    fun changes(): List<PdfNativeTextEdit> = inspection?.text.orEmpty().filter { values[it.tokenIndex] != it.text }
        .map { PdfNativeTextEdit(page.sourceIndex, page.id, it.tokenIndex, values[it.tokenIndex].orEmpty()) }
    fun update(value: String) { selected?.let { index ->
        if (values[index] != value) { undo = (undo + listOf(values)).takeLast(40); values = values + (index to value) }
    } }
    fun close() { if (values != initial) confirmExit = true else onDismiss() }
    LaunchedEffect(uri, page.id) {
        try {
            val found = withContext(Dispatchers.IO) { inspectOriginalPage(context, uri, page) }
            inspection = found
            values = found.text.associate { run -> run.tokenIndex to (existing.filterIsInstance<PdfNativeTextEdit>().lastOrNull { it.tokenIndex == run.tokenIndex }?.text ?: run.text) }
            initial = values
        } catch (e: CancellationException) { throw e
        } catch (e: Exception) { error = e.message ?: "无法读取原文"
        } finally { loading = false }
    }
    LaunchedEffect(inspection, values) {
        if (inspection == null) return@LaunchedEffect
        previewing = true; error = null
        try {
            delay(240)
            val edits = changes()
            withContext(Dispatchers.IO) { validateNativeText(context, uri, page.sourceIndex, edits) }
            bitmap = renderLivePdfPage(context, engine, uri, page, existing.filterNot { it is PdfNativeTextEdit && it.pageId == page.id } + edits, null, 1800).single()
        } catch (e: CancellationException) { throw e
        } catch (e: Exception) { error = e.message ?: "文字预览失败"
        } finally { previewing = false }
    }
    Dialog(onDismissRequest = ::close, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().systemBarsPadding().imePadding()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(::close) { Icon(Icons.Default.Close, "退出原文编辑") }
                    Text("点选原文编辑", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    IconButton(enabled = undo.isNotEmpty(), onClick = { values = undo.last(); undo = undo.dropLast(1) }) { Icon(Icons.Default.Undo, "撤销文字修改") }
                    TextButton(enabled = !loading && !previewing && error == null, onClick = { onApply(changes()) }) { Text("完成") }
                }
                Text("点蓝框增删文字 · 双指放大 · 当前页原字体", Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = MaterialTheme.typography.bodySmall)
                if (loading || previewing) LinearProgressIndicator(Modifier.fillMaxWidth())
                Box(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(12.dp)) {
                    bitmap?.let { image -> OriginalPageCanvas(image, inspection?.objects.orEmpty().filter { it.kind == "text" && existing.none { removal -> removal is PdfObjectRemovalEdit && removal.pageId == page.id && removal.kind == "text" && removal.objectIndex == it.index } },
                        selected?.let { setOf("text:${it + 1}") }.orEmpty()) { selected = it.index - 1 } }
                    if (!loading && inspection?.text?.none { it.bounds != null } == true) Text("当前页没有可定位的原文框。扫描图片需要 OCR，嵌套图形内文字暂不支持。")
                }
                error?.let { Text(it, Modifier.padding(horizontal = 16.dp, vertical = 4.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                val field = selected
                if (field != null) {
                    Surface(tonalElevation = 2.dp) {
                        Column(Modifier.padding(12.dp)) {
                            OutlinedTextField(values[field].orEmpty(), ::update, Modifier.fillMaxWidth(), label = { Text("原位置文字") }, minLines = 1, maxLines = 4)
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text("清空会真正删除文字；其他文字保持原位。", Modifier.weight(1f), style = MaterialTheme.typography.labelSmall)
                                TextButton(onClick = { update("") }) { Text("删除文字") }
                            }
                        }
                    }
                } else Text("选择一个文字框开始编辑。裁剪/分割会在返回后继续应用。", Modifier.padding(16.dp), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
    if (confirmExit) AlertDialog(onDismissRequest = { confirmExit = false }, title = { Text("放弃本次原文修改？") },
        text = { Text("尚未点“完成”的修改将被丢弃。") }, confirmButton = { TextButton(onClick = onDismiss) { Text("放弃") } },
        dismissButton = { TextButton(onClick = { confirmExit = false }) { Text("继续编辑") } })
}
