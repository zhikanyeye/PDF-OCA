package com.zhikanyeye.pdfoca.pdf

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun WatermarkDialog(pageCount: Int, currentPage: Int, onDismiss: () -> Unit,
    onApply: (String, Float, Float, Float, List<Int>) -> Unit) {
    var text by remember { mutableStateOf("") }
    var opacity by remember { mutableFloatStateOf(.3f) }
    var angle by remember { mutableFloatStateOf(-35f) }
    var fontSize by remember { mutableFloatStateOf(28f) }
    var range by remember { mutableStateOf((currentPage + 1).toString()) }
    val selection = remember(range, pageCount) { runCatching { parsePageRanges(range, pageCount) } }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("添加文字水印") }, text = {
        Column(Modifier.fillMaxWidth().heightIn(max = 440.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(text, { text = it }, label = { Text("水印文字") }, modifier = Modifier.fillMaxWidth())
            Text("不透明度：${(opacity * 100).toInt()}%")
            Slider(opacity, { opacity = it }, valueRange = .05f..1f)
            Text("旋转角度：${angle.toInt()}°")
            Slider(angle, { angle = it }, valueRange = -90f..90f)
            Text("字号：${fontSize.toInt()}")
            Slider(fontSize, { fontSize = it }, valueRange = 12f..72f)
            OutlinedTextField(range, { range = it }, label = { Text("作用页码") },
                supportingText = { Text(selection.exceptionOrNull()?.message ?: "留空为全部页面，例如 1-3,5") },
                isError = selection.isFailure, modifier = Modifier.fillMaxWidth(), singleLine = true)
            Row {
                TextButton(onClick = { range = (currentPage + 1).toString() }) { Text("当前页") }
                TextButton(onClick = { range = "" }) { Text("全部页面") }
            }
        }
    }, confirmButton = {
        TextButton(enabled = text.isNotBlank() && selection.isSuccess, onClick = {
            onApply(text, opacity, angle, fontSize, selection.getOrThrow())
        }) { Text("添加") }
    }, dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } })
}
