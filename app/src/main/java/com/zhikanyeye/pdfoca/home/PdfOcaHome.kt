@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package com.zhikanyeye.pdfoca.home

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.zhikanyeye.pdfoca.pdf.PdfPageEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class MergeFile(val uri: Uri, val name: String)

@Composable
fun PdfOcaHome(onOpenPdf: (Uri, String) -> Unit, engine: PdfPageEngine, onMessage: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var tool by remember { mutableStateOf("read") }
    var files by remember { mutableStateOf<List<MergeFile>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var showMerge by remember { mutableStateOf(false) }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) onOpenPdf(uri, tool)
    }
    val chooseMerge = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) {
            scope.launch {
                busy = true
                try {
                    files = withContext(Dispatchers.IO) {
                        uris.distinct().map { uri ->
                            val name = runCatching {
                                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                                    if (it.moveToFirst()) it.getString(0) else null
                                }
                            }.getOrNull() ?: "PDF 文件"
                            MergeFile(uri, name)
                        }
                    }
                    showMerge = true
                } finally { busy = false }
            }
        }
    }
    val saveMerge = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { output ->
        if (output != null) {
            val inputs = files.map { it.uri }
            scope.launch {
                busy = true
                try {
                    require(output !in inputs) { "请另存为新文件，避免覆盖来源 PDF" }
                    withContext(Dispatchers.IO) {
                        val bytes = engine.merge(inputs)
                        requireNotNull(context.contentResolver.openOutputStream(output, "wt")) { "无法保存合并文件" }.use { it.write(bytes) }
                    }
                    showMerge = false
                    onOpenPdf(output, "read")
                } catch (e: CancellationException) { throw e
                } catch (e: Exception) { onMessage("合并失败：${e.message}")
                } finally { busy = false }
            }
        }
    }
    Scaffold(
        topBar = { TopAppBar(title = { Text("PDF-OCA") }) },
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = { tool = "read"; open.launch(arrayOf("application/pdf")) },
                icon = { Icon(Icons.Default.FolderOpen, null) }, text = { Text("打开 PDF") })
        }
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            item {
                Text("文档工作台", style = MaterialTheme.typography.headlineLarge)
                Text("阅读、识别与整理 PDF", color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp, bottom = 12.dp))
            }
            item {
                ElevatedCard(onClick = { tool = "read"; open.launch(arrayOf("application/pdf")) }, modifier = Modifier.fillMaxWidth()) {
                    ListItem(headlineContent = { Text("阅读与页面管理") }, supportingContent = { Text("缩放阅读 · 跳转页面 · 旋转与排序") },
                        leadingContent = { Icon(Icons.Default.MenuBook, null, tint = MaterialTheme.colorScheme.primary) })
                }
            }
            item {
                ElevatedCard(onClick = { tool = "ocr"; open.launch(arrayOf("application/pdf")) }, modifier = Modifier.fillMaxWidth()) {
                    ListItem(headlineContent = { Text("OCR 识别与文字编辑") }, supportingContent = { Text("识别中英文 · 修改文字 · 复制与导出 TXT") },
                        leadingContent = { Icon(Icons.Default.DocumentScanner, null, tint = MaterialTheme.colorScheme.primary) })
                }
            }
            item {
                ElevatedCard(onClick = { tool = "split"; open.launch(arrayOf("application/pdf")) }, modifier = Modifier.fillMaxWidth()) {
                    ListItem(headlineContent = { Text("裁剪与拆分") }, supportingContent = { Text("自定义裁剪 · 多区域拆分 · 选页导出") },
                        leadingContent = { Icon(Icons.Default.ContentCut, null, tint = MaterialTheme.colorScheme.primary) })
                }
            }
            item {
                ElevatedCard(enabled = !busy, onClick = { chooseMerge.launch(arrayOf("application/pdf")) }, modifier = Modifier.fillMaxWidth()) {
                    ListItem(headlineContent = { Text("合并 PDF") }, supportingContent = { Text("选择多个文件，调整顺序后合并") },
                        leadingContent = { Icon(Icons.Default.MergeType, null, tint = MaterialTheme.colorScheme.primary) })
                }
            }
            if (busy) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            item { Spacer(Modifier.height(88.dp)) }
        }
    }
    if (showMerge) AlertDialog(
        onDismissRequest = { if (!busy) showMerge = false },
        title = { Text("合并顺序") },
        text = {
            Column {
                Text("按下列顺序合并全部页面，可移动或移除文件")
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    itemsIndexed(files, key = { _, file -> file.uri.toString() }) { index, file ->
                        Row(Modifier.fillMaxWidth()) {
                            Text(file.name, Modifier.weight(1f).padding(vertical = 14.dp), maxLines = 2)
                            IconButton(enabled = !busy && index > 0, onClick = {
                                files = files.toMutableList().apply { add(index - 1, removeAt(index)) }
                            }) { Icon(Icons.Default.ArrowUpward, "上移") }
                            IconButton(enabled = !busy && index < files.lastIndex, onClick = {
                                files = files.toMutableList().apply { add(index + 1, removeAt(index)) }
                            }) { Icon(Icons.Default.ArrowDownward, "下移") }
                            IconButton(enabled = !busy, onClick = { files = files.filter { it.uri != file.uri } }) { Icon(Icons.Default.Close, "移除") }
                        }
                    }
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        },
        confirmButton = { TextButton(enabled = !busy && files.size >= 2, onClick = { saveMerge.launch("PDF-OCA-merged.pdf") }) { Text("合并并保存") } },
        dismissButton = { TextButton(enabled = !busy, onClick = { showMerge = false }) { Text("取消") } }
    )
}
