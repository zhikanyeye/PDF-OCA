package com.zhikanyeye.pdfoca.pdf

import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*

@Composable
fun NativeTextDialog(uri: Uri, page: PageEdit, existing: List<PdfNativeTextEdit>, onDismiss: () -> Unit,
    onApply: (List<PdfNativeTextEdit>) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var runs by remember { mutableStateOf<List<NativeTextRun>>(emptyList()) }
    var values by remember { mutableStateOf<Map<Int, String>>(emptyMap()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(uri, page.id) {
        try {
            runs = withContext(Dispatchers.IO) { readNativeText(context, uri, page.sourceIndex) }
            values = runs.associate { run -> run.tokenIndex to (existing.lastOrNull { it.tokenIndex == run.tokenIndex }?.text ?: run.text) }
        } catch (e: CancellationException) { throw e
        } catch (e: Exception) { error = e.message ?: "无法读取原文"
        } finally { loading = false }
    }
    AlertDialog(onDismissRequest = { if (!loading) onDismiss() }, title = { Text("修改原有文字") }, text = {
        Column(Modifier.fillMaxWidth().heightIn(max = 460.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("按 PDF 原文字段修改并保留原字体。暂不支持段落重排、图片中的文字或嵌套图形内的文字；修改后请检查实时预览。", style = MaterialTheme.typography.bodySmall)
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (!loading && runs.isEmpty()) Text("当前页没有可直接编辑的文字。扫描件可先 OCR 提取文本。")
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(runs, key = { it.tokenIndex }) { run ->
                    OutlinedTextField(values[run.tokenIndex].orEmpty(), { values = values + (run.tokenIndex to it) },
                        enabled = !loading, label = { Text("文字段 ${runs.indexOf(run) + 1}") }, modifier = Modifier.fillMaxWidth())
                }
            }
        }
    }, confirmButton = { TextButton(enabled = !loading && runs.isNotEmpty(), onClick = {
        scope.launch {
            loading = true; error = null
            try {
                val changes = runs.filter { values[it.tokenIndex] != it.text }.map { PdfNativeTextEdit(page.sourceIndex, page.id, it.tokenIndex, values[it.tokenIndex].orEmpty()) }
                withContext(Dispatchers.IO) { validateNativeText(context, uri, page.sourceIndex, changes) }
                onApply(changes)
            } catch (e: CancellationException) { throw e
            } catch (e: Exception) { error = e.message ?: "原文修改失败"
            } finally { loading = false }
        }
    }) { Text("应用并预览") } }, dismissButton = { TextButton(enabled = !loading, onClick = onDismiss) { Text("取消") } })
}
