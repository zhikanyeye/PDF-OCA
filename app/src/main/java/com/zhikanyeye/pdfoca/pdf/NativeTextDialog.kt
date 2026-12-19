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

@Composable
fun NativeTextDialog(uri: Uri, page: PageEdit, existing: List<PdfContentEdit>, onDismiss: () -> Unit,
    onApply: (List<PdfNativeTextEdit>) -> Unit, onScan: (() -> Unit)? = null) {
    val context = LocalContext.current
    val engine = remember { PdfPageEngine(context) }
    var inspection by remember { mutableStateOf<PdfOriginalPage?>(null) }
    val initial = remember(existing) { existing.filterIsInstance<PdfNativeTextEdit>().associate { it.tokenIndex to it.text } }
    var values by remember { mutableStateOf(initial) }
    var undo by remember { mutableStateOf<List<Map<Int, String>>>(emptyList()) }
    var selected by remember { mutableStateOf<Int?>(null) }
    var draft by remember { mutableStateOf("") }
    var bitmap by remember { mutableStateOf<Bitmap?>(null) }
    var loading by remember { mutableStateOf(true) }
    var verified by remember { mutableStateOf<Map<Int, String>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var confirmExit by remember { mutableStateOf(false) }
    val runs = remember(inspection) { inspection?.text.orEmpty().associateBy { it.tokenIndex } }
    val boxes = remember(inspection, existing) {
        inspection?.objects.orEmpty().filter { box -> box.kind == "text" && existing.none {
            it is PdfObjectRemovalEdit && it.kind == "text" && it.objectIndex == box.index
        } }
    }
    fun changed(index: Int, text: String) =
        if (text == runs[index]?.text) values - index else values + (index to text)
    val pending = selected?.let { changed(it, draft) } ?: values
    fun changes() = pending.map { (index, text) -> PdfNativeTextEdit(page.sourceIndex, page.id, index, text) }
    fun close() { if (pending != initial) confirmExit = true else onDismiss() }
    LaunchedEffect(uri, page) {
        try { inspection = withContext(Dispatchers.IO) { inspectOriginalPage(context, uri, page) } }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) { error = e.message ?: "无法读取原文" }
        finally { loading = false }
    }
    LaunchedEffect(inspection, pending) {
        if (inspection == null) return@LaunchedEffect
        error = null
        verified = null
        try {
            if (bitmap != null) delay(200)
            val updates = existing.filterNot { it is PdfNativeTextEdit } + changes()
            bitmap = renderLivePdfPage(context, engine, uri, page, updates, null, 1800).single()
            verified = pending
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { error = e.message ?: "无法预览，请检查替换文字" }
    }
    Dialog(onDismissRequest = ::close, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().systemBarsPadding().imePadding()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(::close) { Icon(Icons.Default.Close, "退出原文编辑") }
                    Text("点选原文编辑", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    IconButton(enabled = undo.isNotEmpty() || selected != null, onClick = {
                        if (selected != null) selected = null
                        else { values = undo.last(); undo = undo.dropLast(1) }
                    }) { Icon(Icons.Default.Undo, "撤销文字修改") }
                    if (verified == pending && error == null && (selected == null || draft.isNotBlank())) {
                        TextButton(onClick = { onApply(changes()) }) { Text("完成") }
                    } else if (error == null && verified != pending) {
                        CircularProgressIndicator(Modifier.padding(12.dp).size(22.dp), strokeWidth = 2.dp)
                    }
                }
                if (loading || (verified != pending && error == null)) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (selected == null && boxes.isNotEmpty())
                    Text("点蓝框替换文字，双指可放大。红框表示已修改。", Modifier.padding(horizontal = 12.dp), style = MaterialTheme.typography.bodySmall)
                Box(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(12.dp)) {
                    bitmap?.let { image ->
                        OriginalPageCanvas(image, boxes.map { box ->
                            val index = box.index - 1
                            box.copy(label = values[index]?.ifEmpty { "已删除，点按恢复" } ?: box.label)
                        }, (values.keys + listOfNotNull(selected)).mapTo(mutableSetOf()) { "text:${it + 1}" }) { box ->
                            if (selected == null) {
                                val index = box.index - 1
                                draft = values[index] ?: runs[index]?.text.orEmpty()
                                selected = index
                            }
                        }
                    }
                }
                error?.let { Text(it, Modifier.padding(12.dp), color = MaterialTheme.colorScheme.error) }
                val index = selected
                if (index != null) key(index) {
                    ReplacementPanel(runs[index]?.text.orEmpty(), draft, { draft = it }, { selected = null }) { replacement ->
                        val next = changed(index, replacement)
                        if (values != next) {
                            undo = (undo + listOf(values)).takeLast(30)
                            values = next
                        }
                        selected = null
                    }
                } else if (!loading && boxes.isEmpty()) {
                    Text("这一页没有可直接改写的文字框。可用 OCR 定位扫描文字或手动画框。", Modifier.padding(12.dp))
                    if (onScan != null) Button(onClick = onScan, modifier = Modifier.padding(12.dp).fillMaxWidth()) { Text("编辑扫描页") }
                }
            }
        }
    }
    if (confirmExit) AlertDialog(onDismissRequest = { confirmExit = false }, title = { Text("放弃本次原文修改？") },
        text = { Text("尚未点“完成”的修改将被丢弃。") }, confirmButton = { TextButton(onClick = onDismiss) { Text("放弃") } },
        dismissButton = { TextButton(onClick = { confirmExit = false }) { Text("继续编辑") } })
}
