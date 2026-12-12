package com.zhikanyeye.pdfoca.ocr

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*

@Composable
fun OcrModelsDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selected by remember { mutableStateOf(OcrModels.selected(context)) }
    var installed by remember { mutableStateOf(OcrModels.ids.filter { OcrModels.installed(context, it) }.toSet()) }
    var mirror by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf<String?>(null) }
    var fraction by remember { mutableFloatStateOf(0f) }
    var status by remember { mutableStateOf<String?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    AlertDialog(onDismissRequest = { if (busy == null) onDismiss() }, title = { Text("离线识别模型") }, text = {
        Column(Modifier.fillMaxWidth().heightIn(max = 480.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Tiny 已内置。Small 与 Medium 首次下载后可离线使用；Medium 更耗内存和电量。")
            Row {
                Text("优先使用镜像下载", Modifier.weight(1f))
                Switch(mirror, { mirror = it }, enabled = busy == null)
            }
            Text("来源：PaddlePaddle 官方模型；镜像与官方源失败时互相切换，文件通过 SHA-256 校验。", style = MaterialTheme.typography.bodySmall)
            OcrModels.ids.forEach { id ->
                HorizontalDivider()
                Text("PP-OCRv6 ${id.replaceFirstChar { it.uppercase() }} · ${"%.1f".format(OcrModels.bytes(context, id) / 1048576.0)} MB", style = MaterialTheme.typography.titleMedium)
                Text(when (id) { "tiny" -> "轻量 · 内置可用"; "small" -> "均衡 · 更适合日常文档"; else -> "高精度 · 建议性能较强的设备使用" })
                if (busy == id) {
                    LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
                    Text(if (fraction >= 1f) "正在验证模型兼容性…" else "下载中 ${(fraction * 100).toInt()}%")
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (id in installed) {
                        TextButton(enabled = busy == null && id != selected, onClick = {
                            OcrModels.select(context, id); selected = id; status = "已切换，新识别任务将使用该模型"
                        }) { Text(if (id == selected) "使用中" else "使用") }
                        if (id != "tiny") TextButton(enabled = busy == null && id != selected, onClick = {
                            job = scope.launch {
                                busy = id
                                try { OcrModels.delete(context, id); installed = installed - id
                                } catch (e: CancellationException) { throw e
                                } catch (e: Exception) { status = e.message
                                } finally { busy = null }
                            }
                        }) { Text("删除") }
                    } else TextButton(enabled = busy == null, onClick = {
                        job = scope.launch {
                            busy = id; fraction = 0f; status = null
                            try {
                                OcrModels.install(context, id, mirror) { received, total ->
                                    withContext(Dispatchers.Main) { fraction = received.toFloat() / total }
                                }
                                installed = installed + id
                                OcrModels.select(context, id); selected = id
                                status = "下载和兼容性验证完成，已切换模型"
                            } catch (e: CancellationException) { status = "下载已取消，原模型保持可用"
                            } catch (e: Exception) { status = e.message ?: "下载失败，请重试"
                            } finally { busy = null }
                        }
                    }) { Text("下载并使用") }
                }
            }
            status?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
        }
    }, confirmButton = {
        TextButton(onClick = { if (busy != null) job?.cancel() else onDismiss() }) { Text(if (busy != null) "取消任务" else "完成") }
    })
}
