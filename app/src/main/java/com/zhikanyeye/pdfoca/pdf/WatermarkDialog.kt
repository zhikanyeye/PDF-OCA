package com.zhikanyeye.pdfoca.pdf

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import com.zhikanyeye.pdfoca.documents.readImageForPdf
import kotlinx.coroutines.*

@Composable
fun WatermarkDialog(pageCount: Int, currentPage: Int, onDismiss: () -> Unit, allPagesOnly: Boolean = false,
    onApply: (String, Float, Float, Float, List<Int>, Boolean, Int, String, ByteArray?, Float) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var imageMode by remember { mutableStateOf(false) }
    var image by remember { mutableStateOf<ByteArray?>(null) }
    var imageWidth by remember { mutableFloatStateOf(.35f) }
    var loading by remember { mutableStateOf(false) }
    var imageError by remember { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            loading = true
            imageError = null
            try { image = withContext(Dispatchers.IO) { readImageForPdf(context, uri, 1024) } }
            catch (e: CancellationException) { throw e
            } catch (e: Exception) { imageError = e.message ?: "无法读取图片" }
            finally { loading = false }
        }
    }
    var tiled by remember { mutableStateOf(false) }
    var color by remember { mutableIntStateOf(0xFF333333.toInt()) }
    var position by remember { mutableStateOf("center") }
    var text by remember { mutableStateOf("") }
    var opacity by remember { mutableFloatStateOf(.3f) }
    var angle by remember { mutableFloatStateOf(-35f) }
    var fontSize by remember { mutableFloatStateOf(28f) }
    var range by remember { mutableStateOf((currentPage + 1).toString()) }
    val selection = remember(range, pageCount) { runCatching { parsePageRanges(range, pageCount) } }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("添加水印") }, text = {
        Column(Modifier.fillMaxWidth().heightIn(max = 440.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(!imageMode, { imageMode = false }, label = { Text("文字") })
                FilterChip(imageMode, { imageMode = true }, label = { Text("图片") })
            }
            if (imageMode) {
                OutlinedButton(enabled = !loading, onClick = { picker.launch(arrayOf("image/*")) }) {
                    Text(if (image != null) "更换水印图片" else "选择水印图片")
                }
                if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                imageError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                Text("图片宽度：${(imageWidth * 100).toInt()}%")
                Slider(imageWidth, { imageWidth = it }, valueRange = .10f..0.85f)
            } else OutlinedTextField(text, { text = it }, label = { Text("水印文字") }, modifier = Modifier.fillMaxWidth())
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
            if (!imageMode) Row {
                listOf(0xFF333333 to "灰", 0xFFC62828 to "红", 0xFF1565C0 to "蓝").forEach { (value, label) ->
                    TextButton(onClick = { color = value.toInt() }) { Text(if (color == value.toInt()) "✓ $label" else label) }
                }
            }
            if (!imageMode) {
                Text("字号：${fontSize.toInt()}")
                Slider(fontSize, { fontSize = it }, valueRange = 12f..72f)
            }
            if (!allPagesOnly) {
                OutlinedTextField(range, { range = it }, label = { Text("作用页码") },
                    supportingText = { Text(selection.exceptionOrNull()?.message ?: "留空为全部页面，例如 1-3,5") },
                    isError = selection.isFailure, modifier = Modifier.fillMaxWidth(), singleLine = true)
                Row {
                    TextButton(onClick = { range = (currentPage + 1).toString() }) { Text("当前页") }
                    TextButton(onClick = { range = "" }) { Text("全部页面") }
                }
            }
        }
    }, confirmButton = {
        TextButton(enabled = !loading && (if (imageMode) image != null else text.isNotBlank()) && selection.isSuccess, onClick = {
            onApply(text, opacity, angle, fontSize, selection.getOrThrow(), tiled, color, position, image.takeIf { imageMode }, imageWidth)
        }) { Text("添加") }
    }, dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } })
}
