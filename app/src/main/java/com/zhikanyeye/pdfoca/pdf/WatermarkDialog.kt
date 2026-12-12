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
    onApply: (String, Float, Float, Float, List<Int>, Boolean, Int, String) -> Unit) {
    var tiled by remember { mutableStateOf(false) }
    var color by remember { mutableIntStateOf(0xFF333333.toInt()) }
    var position by remember { mutableStateOf("center") }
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
            Row {
                Text("平铺水印", Modifier.weight(1f))
                Switch(tiled, { tiled = it })
            }
            Row {
                listOf("top" to "顶部", "center" to "居中", "bottom" to "底部").forEach { (value, label) ->
                    TextButton(enabled = !tiled, onClick = { position = value }) { Text(if (position == value) "✓ $label" else label) }
                }
            }
            Row {
                listOf(0xFF333333 to "灰", 0xFFC62828 to "红", 0xFF1565C0 to "蓝").forEach { (value, label) ->
                    TextButton(onClick = { color = value.toInt() }) { Text(if (color == value.toInt()) "✓ $label" else label) }
                }
            }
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
            onApply(text, opacity, angle, fontSize, selection.getOrThrow(), tiled, color, position)
        }) { Text("添加") }
    }, dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } })
}
