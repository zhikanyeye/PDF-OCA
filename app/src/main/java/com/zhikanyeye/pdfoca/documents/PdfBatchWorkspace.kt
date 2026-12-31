@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package com.zhikanyeye.pdfoca.documents

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.zhikanyeye.pdfoca.pdf.PdfPageEngine
import com.zhikanyeye.pdfoca.pdf.PdfWatermarkEdit
import com.zhikanyeye.pdfoca.pdf.WatermarkDialog
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.*

private data class BatchSource(val uri: Uri, val name: String)

private enum class BatchMode(val label: String, val suffix: String) {
    COMPRESS("压缩", "compressed"), WATERMARK("添加水印", "watermarked"),
    GRAY("灰度", "gray"), BINARY("纯黑白", "bw")
}

@Composable
internal fun PdfBatchWorkspace(engine: PdfPageEngine, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var inputs by remember { mutableStateOf<List<BatchSource>>(emptyList()) }
    var mode by remember { mutableStateOf(BatchMode.COMPRESS) }
    var threshold by remember { mutableIntStateOf(160) }
    var quality by remember { mutableIntStateOf(1) }
    var watermark by remember { mutableStateOf<PdfWatermarkEdit?>(null) }
    var showWatermark by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    BackHandler { if (!busy) onBack() }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) scope.launch {
            busy = true
            try {
                val added = withContext(Dispatchers.IO) {
                    uris.map { uri ->
                        val name = runCatching {
                            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                                if (c.moveToFirst()) c.getString(0) else null
                            }
                        }.getOrNull()
                        BatchSource(uri, name ?: "文档.pdf")
                    }
                }
                inputs = (inputs + added).distinctBy { it.uri }
                message = null
            } finally { busy = false }
        }
    }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { target ->
        if (target != null) {
            val sources = inputs.toList()
            val operation = mode
            val level = quality
            val selectedMark = watermark
            scope.launch {
                busy = true
                try {
                    require(sources.none { it.uri == target }) { "请另存为新文件" }
                    val summary = withContext(Dispatchers.IO) {
                        val zipFile = File.createTempFile("pdf-batch-", ".zip", context.cacheDir)
                        val staging = File.createTempFile("pdf-batch-item-", ".pdf", context.cacheDir)
                        try {
                            var complete = 0
                            val errors = mutableListOf<String>()
                            ZipOutputStream(zipFile.outputStream().buffered()).use { zip ->
                                for ((index, source) in sources.withIndex()) {
                                    ensureActive()
                                    withContext(Dispatchers.Main) { message = "正在处理 ${index + 1} / ${sources.size}" }
                                    try {
                                        if (operation == BatchMode.GRAY || operation == BatchMode.BINARY) {
                                            convertColors(context, source.uri, staging, "",
                                                threshold.takeIf { operation == BatchMode.BINARY })
                                        } else if (operation == BatchMode.COMPRESS) {
                                            compressPdf(context, source.uri, staging, listOf(2400, 1600, 1024)[level], listOf(.9f, .75f, .55f)[level])
                                            val originalSize = context.contentResolver.openAssetFileDescriptor(source.uri, "r")?.use { it.length } ?: -1
                                            if (originalSize > 0 && staging.length() >= originalSize) {
                                                requireNotNull(context.contentResolver.openInputStream(source.uri)).use { input ->
                                                    staging.outputStream().use { input.copyTo(it) }
                                                }
                                            }
                                        } else {
                                            val mark = requireNotNull(selectedMark)
                                            withPdfDocument(context, source.uri) { document ->
                                                for (page in document.pages) engine.addWatermark(document, page, mark)
                                                document.save(staging)
                                            }
                                        }
                                    } catch (e: CancellationException) { throw e
                                    } catch (e: Exception) {
                                        errors += "${index + 1}. ${source.name} · ${e.message ?: "处理失败"}"
                                        continue
                                    }
                                    val name = source.name.substringBeforeLast('.').replace(Regex("[^\\p{L}\\p{N}_. -]"), "_")
                                        .trim('.', ' ').take(80).ifBlank { "document" }
                                    val suffix = operation.suffix
                                    zip.putNextEntry(ZipEntry("${index + 1}-$name-$suffix.pdf"))
                                    staging.inputStream().use { it.copyTo(zip) }
                                    zip.closeEntry()
                                    complete++
                                }
                                if (errors.isNotEmpty()) {
                                    zip.putNextEntry(ZipEntry("results.txt"))
                                    zip.write(errors.joinToString("\n").toByteArray(Charsets.UTF_8))
                                    zip.closeEntry()
                                }
                            }
                            require(complete > 0) { errors.firstOrNull() ?: "没有可导出的文档" }
                            requireNotNull(context.contentResolver.openOutputStream(target, "wt")).use { output ->
                                zipFile.inputStream().use { it.copyTo(output) }
                            }
                            "已保存 $complete 份 PDF" + if (errors.isEmpty()) "" else "，${errors.size} 份失败，见 ZIP 中的 results.txt"
                        } finally { staging.delete(); zipFile.delete() }
                    }
                    message = summary
                } catch (e: CancellationException) { throw e
                } catch (e: Exception) { message = e.message ?: "批量处理失败" }
                finally { busy = false }
            }
        }
    }

    Scaffold(topBar = {
        TopAppBar(title = { Text("批量处理 PDF") }, navigationIcon = {
            IconButton(onBack, enabled = !busy) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回") }
        }, actions = { TextButton(enabled = !busy, onClick = { open.launch(arrayOf("application/pdf")) }) { Text("添加文件") } })
    }, bottomBar = {
        Button(enabled = !busy && inputs.isNotEmpty() && (mode != BatchMode.WATERMARK || watermark != null),
            onClick = { save.launch("PDF-OCA-batch.zip") }, modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp)) {
            Text("处理并保存 ZIP")
        }
    }) { pad ->
        LazyColumn(Modifier.fillMaxSize().padding(pad), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BatchMode.entries.forEach { option ->
                        FilterChip(mode == option, { mode = option; message = null }, label = { Text(option.label) }, enabled = !busy)
                    }
                }
                if (mode == BatchMode.GRAY || mode == BatchMode.BINARY) {
                    Text("整份文档转成图片页，原文字层将无法搜索。", style = MaterialTheme.typography.bodySmall)
                    if (mode == BatchMode.BINARY) {
                        Text("黑白阈值 · $threshold")
                        Slider(threshold.toFloat(), { threshold = it.toInt() }, enabled = !busy, valueRange = 1f..254f)
                    }
                } else if (mode == BatchMode.COMPRESS) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("轻度", "均衡", "强力").forEachIndexed { i, text ->
                        FilterChip(quality == i, { quality = i }, label = { Text(text) }, enabled = !busy)
                    }
                } else OutlinedButton(enabled = !busy, onClick = { showWatermark = true }) {
                    Text(if (watermark == null) "设置全部页面的水印" else "修改水印")
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                message?.let { Text(it) }
            }
            itemsIndexed(inputs, key = { _, source -> source.uri.toString() }) { _, source ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(source.name, Modifier.weight(1f), maxLines = 2)
                    IconButton(enabled = !busy, onClick = { inputs = inputs.filterNot { it.uri == source.uri } }) { Icon(Icons.Default.Close, "移除文件") }
                }
            }
        }
    }
    if (showWatermark) WatermarkDialog(1, 0, { showWatermark = false }, allPagesOnly = true) { text, opacity, angle, size, _, tiled, color, position, image, width ->
        watermark = PdfWatermarkEdit(0, text, size, color, angle, opacity, tiled = tiled, position = position, image = image, imageWidth = width)
        showWatermark = false
    }
}
