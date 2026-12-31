@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package com.zhikanyeye.pdfoca.documents

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*

@Composable
internal fun PdfCompareWorkspace(initialUri: Uri? = null, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var first by remember(initialUri) { mutableStateOf(initialUri) }
    var second by remember { mutableStateOf<Uri?>(null) }
    var result by remember { mutableStateOf<PdfComparison?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    var busy by remember { mutableStateOf(false) }
    var changedIndex by remember { mutableIntStateOf(0) }
    BackHandler(onBack = onBack)
    val pickOld = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { if (it != null) { first = it; result = null } }
    val pickNew = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { if (it != null) { second = it; result = null } }
    val pages = result?.differences?.keys?.toList().orEmpty()
    val selected = pages.getOrNull(changedIndex)
    Scaffold(topBar = {
        TopAppBar(title = { Text("比较 PDF 文字") }, navigationIcon = {
            IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回") }
        })
    }) { pad ->
        Column(Modifier.fillMaxSize().padding(pad).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("按页码比较现有文字。扫描图片请先 OCR。", style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(enabled = !busy, onClick = { pickOld.launch(arrayOf("application/pdf")) }, modifier = Modifier.weight(1f)) {
                    Text(if (first == null) "选原版" else "更换原版")
                }
                OutlinedButton(enabled = !busy, onClick = { pickNew.launch(arrayOf("application/pdf")) }, modifier = Modifier.weight(1f)) {
                    Text(if (second == null) "选新版" else "更换新版")
                }
            }
            Button(enabled = busy || first != null && second != null, onClick = {
                if (busy) job?.cancel()
                else {
                    val a = requireNotNull(first)
                    val b = requireNotNull(second)
                    job = scope.launch {
                        busy = true; result = null; message = null; changedIndex = 0
                        try {
                            result = withContext(Dispatchers.IO) {
                                comparePdfText(context, a, b) { coroutineContext.ensureActive() }
                            }
                        } catch (e: CancellationException) { throw e
                        } catch (e: Exception) { message = e.message ?: "比较失败" }
                        finally { busy = false }
                    }
                }
            }, modifier = Modifier.fillMaxWidth()) { Text(if (busy) "停止比较" else "开始比较") }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            result?.let { Text("已比较 ${it.pages} 页 · 文字有差异 ${pages.size} 页", style = MaterialTheme.typography.titleSmall) }
            if (selected != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(enabled = changedIndex > 0, onClick = { changedIndex-- }) { Text("上一处") }
                    TextButton(enabled = changedIndex < pages.lastIndex, onClick = { changedIndex++ }) { Text("下一处") }
                    Text("第 $selected 页", Modifier.padding(top = 12.dp))
                }
                LazyColumn(Modifier.weight(1f)) {
                    items(result?.differences?.get(selected).orEmpty()) { line ->
                        val color = when (line.change) {
                            Change.SAME -> Color.Transparent
                            Change.ADDED -> Color(0xFFDDF2DF)
                            Change.REMOVED -> Color(0xFFFBE2DE)
                        }
                        val prefix = when (line.change) { Change.SAME -> ""; Change.ADDED -> "＋ "; Change.REMOVED -> "－ " }
                        Text(prefix + line.value, Modifier.fillMaxWidth().background(color).padding(6.dp),
                            color = if (line.change == Change.SAME) MaterialTheme.colorScheme.onSurface else Color(0xFF202124))
                    }
                }
            }
        }
    }
}
