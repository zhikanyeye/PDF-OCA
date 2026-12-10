package com.zhikanyeye.pdfoca.pdf

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

@Composable
fun OcrEditorDialog(uri: Uri, pages: List<PageEdit>, renderer: PdfRendererService, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("识别完成后可修改、复制或导出文字") }
    var busy by remember { mutableStateOf(false) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { output ->
        if (output != null) {
            val savedText = text
            scope.launch {
                busy = true
                try {
                    withContext(Dispatchers.IO) {
                        requireNotNull(context.contentResolver.openOutputStream(output, "wt")) { "无法保存文件" }
                            .bufferedWriter(Charsets.UTF_8).use { it.write(savedText) }
                    }
                    status = "文字已导出"
                } catch (e: CancellationException) { throw e
                } catch (e: Exception) { status = e.message ?: "保存失败"
                } finally { busy = false }
            }
        }
    }
    LaunchedEffect(uri, pages) {
        busy = true
        val recognizer = TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
        var completedPages = 0
        try {
            val results = mutableListOf<String>()
            pages.forEachIndexed { index, page ->
                status = "正在识别 ${index + 1} / ${pages.size} 页"
                val bitmap = renderer.renderPage(uri, page.sourceIndex, 2200, page.rotation)
                val result = recognizer.process(InputImage.fromBitmap(bitmap, 0)).await()
                results += result.text
                completedPages++
                text = results.joinToString("\n\n")
            }
            text = results.joinToString("\n\n")
            status = if (text.isBlank()) "未识别到文字，可关闭后调整页面方向再试" else "识别完成，可直接编辑下方文字"
        } catch (e: CancellationException) { throw e
        } catch (e: Exception) { status = "识别在第 ${completedPages + 1} 页中断，已保留 $completedPages 页结果：${e.message ?: "请重试"}"
        } finally {
            recognizer.close()
            busy = false
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("OCR 文字识别与编辑") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(status)
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                OutlinedTextField(text, { text = it }, enabled = !busy,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 200.dp, max = 400.dp),
                    label = { Text("识别结果") })
                Text("修改后的文字可导出为 TXT。原 PDF 中的扫描图像需通过内容工具另行编辑。",
                    style = MaterialTheme.typography.bodySmall)
                Row {
                    TextButton(enabled = !busy && text.isNotBlank(), onClick = {
                        clipboard.setText(AnnotatedString(text)); status = "已复制"
                    }) { Text("复制") }
                    TextButton(enabled = !busy && text.isNotBlank(), onClick = { save.launch("PDF-OCA-OCR.txt") }) { Text("导出 TXT") }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(if (busy) "取消" else "完成") } }
    )
}
