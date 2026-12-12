@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package com.zhikanyeye.pdfoca.documents

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tom_roush.pdfbox.pdmodel.*
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.zhikanyeye.pdfoca.pdf.*
import com.zhikanyeye.pdfoca.ui.*
import kotlinx.coroutines.*
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

private data class TaskFile(val uri: Uri, val name: String)

@Composable
fun DocumentTaskWorkspace(kind: String, engine: PdfPageEngine, renderer: PdfRendererService, onBack: () -> Unit, onOpenPdf: (Uri) -> Unit) {
    val extracting = kind == "extract-pages"
    val images = kind == "images-to-pdf"
    val exportingImages = kind == "pdf-to-images"
    val title = when { extracting -> "提取 PDF 页面"; images -> "图片转 PDF"; exportingImages -> "PDF 转图片"; else -> "合并 PDF" }
    val icon = when { extracting -> Icons.Outlined.ContentCopy; images -> Icons.Outlined.AddPhotoAlternate; exportingImages -> Icons.Outlined.Image; else -> Icons.Outlined.MergeType }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var files by remember { mutableStateOf<List<TaskFile>>(emptyList()) }
    var pageRange by remember { mutableStateOf("") }
    var jpeg by remember { mutableStateOf(false) }
    var imageQuality by remember { mutableFloatStateOf(.9f) }
    var resolution by remember { mutableFloatStateOf(2400f) }
    var busy by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var success by remember { mutableStateOf<Uri?>(null) }
    BackHandler(enabled = !busy, onBack = onBack)
    fun addFiles(selected: List<Uri>) {
        if (selected.isEmpty()) return
        scope.launch {
            busy = true
            try {
                val added = withContext(Dispatchers.IO) { selected.map { uri ->
                    val name = runCatching { context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } }.getOrNull() ?: "文档"
                    TaskFile(uri, name)
                } }
                files = if (extracting) added.take(1) else (files + added).distinctBy { it.uri }
            } finally { busy = false }
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { addFiles(it) }
    val singlePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { addFiles(listOf(it)) } }
    fun pickFiles() {
        if (extracting) singlePicker.launch(arrayOf("application/pdf"))
        else picker.launch(arrayOf(if (images) "image/*" else "application/pdf"))
    }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(if (exportingImages) "application/zip" else "application/pdf")) { output ->
        if (output != null) {
            val selection = files.toList()
            val rangeSnapshot = pageRange
            val jpegSnapshot = jpeg
            val qualitySnapshot = (imageQuality * 100).toInt()
            val resolutionSnapshot = resolution.toInt()
            scope.launch {
                busy = true
                error = null
                val staging = java.io.File.createTempFile("pdfoca-export-", ".tmp", context.cacheDir)
                try {
                    withContext(Dispatchers.IO) {
                        require(output !in selection.map { it.uri }) { "请保存为新文件" }
                        if (extracting) {
                            val source = selection.single().uri
                            val pages = parsePageRanges(rangeSnapshot, renderer.pageCount(source))
                            staging.writeBytes(engine.export(source, pages.map { PageEdit(it.toLong(), it) }))
                        } else if (exportingImages) {
                            ZipOutputStream(staging.outputStream().buffered()).use { zip ->
                                selection.forEachIndexed { fileIndex, file ->
                                    val count = renderer.pageCount(file.uri)
                                    val selectedPages = parsePageRanges(rangeSnapshot, count)
                                    selectedPages.forEach { page ->
                                        ensureActive()
                                        withContext(Dispatchers.Main) { progress = "正在导出 ${fileIndex + 1}/${selection.size} 份文档 · 第 ${page + 1}/$count 页" }
                                        val bitmap = renderer.renderPage(file.uri, page, resolutionSnapshot)
                                        val safeName = file.name.substringBeforeLast('.').replace(Regex("[^\\p{L}\\p{N}_. -]"), "_").trim('.', ' ').take(80).ifBlank { "document" }
                                        zip.putNextEntry(ZipEntry("${fileIndex + 1}-$safeName/page-${page + 1}.${if (jpegSnapshot) "jpg" else "png"}"))
                                        check(bitmap.compress(if (jpegSnapshot) Bitmap.CompressFormat.JPEG else Bitmap.CompressFormat.PNG, qualitySnapshot, zip)) { "图片导出失败" }
                                        zip.closeEntry()
                                    }
                                }
                            }
                        } else if (images) {
                            PDDocument().use { doc ->
                                selection.forEachIndexed { index, file ->
                                    ensureActive()
                                    withContext(Dispatchers.Main) { progress = "正在转换 ${index + 1}/${selection.size} 张图片" }
                                    val original = loadDocumentImage(context, file.uri, 2400)
                                    val bitmap = Bitmap.createBitmap(original.width, original.height, Bitmap.Config.ARGB_8888)
                                    try {
                                        Canvas(bitmap).apply { drawColor(AndroidColor.WHITE); drawBitmap(original, 0f, 0f, null) }
                                        val width = 595f
                                        val height = width * bitmap.height / bitmap.width
                                        val page = PDPage(PDRectangle(width, height))
                                        doc.addPage(page)
                                        val image = JPEGFactory.createFromImage(doc, bitmap, .9f)
                                        PDPageContentStream(doc, page).use { it.drawImage(image, 0f, 0f, width, height) }
                                    } finally { original.recycle(); bitmap.recycle() }
                                }
                                doc.save(staging)
                            }
                        } else {
                            withContext(Dispatchers.Main) { progress = "正在按顺序合并 ${selection.size} 份 PDF" }
                            staging.writeBytes(engine.merge(selection.map { it.uri }))
                        }
                        requireNotNull(context.contentResolver.openOutputStream(output, "wt")) { "无法创建输出文件" }.use { target -> staging.inputStream().use { it.copyTo(target) } }
                    }
                    success = output
                    progress = "已完成"
                } catch (e: CancellationException) { throw e
                } catch (e: Exception) { error = e.message ?: "处理失败"
                } finally { staging.delete(); busy = false }
            }
        }
    }
    Scaffold(containerColor = Paper, topBar = {
        TopAppBar(title = { Text(title, style = MaterialTheme.typography.titleLarge) }, navigationIcon = {
            IconButton(enabled = !busy, onClick = onBack) { Icon(Icons.Outlined.ArrowBack, "返回") }
        }, actions = { IconButton(enabled = !busy, onClick = { pickFiles() }) { Icon(Icons.Outlined.Add, "添加文件") } },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = Paper))
    }, bottomBar = {
        Surface(color = Color.White) {
            Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (busy) { LinearProgressIndicator(Modifier.fillMaxWidth()); Text(progress.ifBlank { "正在读取文件" }, style = MaterialTheme.typography.bodySmall, color = MutedInk) }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                Button(enabled = !busy && (files.isEmpty() || extracting || exportingImages || images || files.size >= 2), onClick = {
                    if (files.isEmpty()) pickFiles()
                    else scope.launch {
                        busy = true
                        error = null
                        try {
                            if (extracting || exportingImages) withContext(Dispatchers.IO) {
                                files.forEach { parsePageRanges(pageRange, renderer.pageCount(it.uri)) }
                            }
                            save.launch(when { extracting -> "extracted-pages.pdf"; images -> "images.pdf"; exportingImages -> "pdf-images.zip"; else -> "merged.pdf" })
                        } catch (e: CancellationException) { throw e
                        } catch (e: Exception) { error = e.message ?: "页码检查失败"
                        } finally { busy = false }
                    }
                }, modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(16.dp)) {
                    Icon(if (files.isEmpty()) Icons.Outlined.Add else Icons.Outlined.FileDownload, null)
                    Text(if (files.isEmpty()) "选择${if (images) "图片" else "文件"}" else if (extracting) "提取并保存" else if (exportingImages) "导出图片 ZIP" else if (images) "创建 PDF" else "合并并保存", Modifier.padding(start = 8.dp))
                }
            }
        }
    }) { padding ->
        if (files.isEmpty()) Column(Modifier.fillMaxSize().padding(padding).padding(30.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Surface(color = Color(0xFFE8ECE5), shape = MaterialTheme.shapes.extraLarge) { Icon(icon, null, Modifier.padding(30.dp).size(60.dp), tint = Sage) }
            Text(when { extracting -> "把需要的页面单独保存"; images -> "把图片整理成一份文档"; exportingImages -> "每一页，都能保存为图片"; else -> "把多份文档合为一份" }, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(top = 26.dp))
            Text(when { extracting -> "选择一份 PDF，再指定需要保留的页码"; images -> "选择相册图片，调整顺序后创建 PDF"; exportingImages -> "选择页码与图片格式，按文档分组打包保存"; else -> "添加 PDF，按需要调整合并顺序" }, color = MutedInk, modifier = Modifier.padding(top = 10.dp))
        } else LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Text("${files.size} ${if (images) "张图片" else "份文档"}", style = MaterialTheme.typography.headlineMedium)
                Text("上移、下移调整顺序，移除按钮仅作用于此列表", color = MutedInk, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 6.dp, bottom = 12.dp))
            }
            if (extracting || exportingImages) item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(pageRange, { pageRange = it }, enabled = !busy,
                        label = { Text("页码范围") }, placeholder = { Text("留空表示全部，例如 1-3,5") },
                        supportingText = { Text("按原文档顺序输出；多份 PDF 分别应用相同范围") },
                        modifier = Modifier.fillMaxWidth(), singleLine = true)
                    if (exportingImages) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("JPG 格式（关闭为 PNG）", Modifier.weight(1f))
                            Switch(jpeg, { jpeg = it }, enabled = !busy)
                        }
                        Text("图片最长边：${resolution.toInt()} 像素")
                        Slider(resolution, { resolution = it }, enabled = !busy, valueRange = 1200f..3600f, steps = 3)
                        if (jpeg) {
                            Text("JPG 质量：${(imageQuality * 100).toInt()}%")
                            Slider(imageQuality, { imageQuality = it }, enabled = !busy, valueRange = .5f..1f)
                        }
                    }
                }
            }
            itemsIndexed(files, key = { _, f -> f.uri.toString() }) { index, file ->
                Surface(shape = MaterialTheme.shapes.medium, color = Color.White) {
                    Column(Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(if (images) Icons.Outlined.Image else Icons.Outlined.PictureAsPdf, null, tint = Coral, modifier = Modifier.size(30.dp))
                            Text(file.name, Modifier.weight(1f).padding(start = 14.dp), maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                            IconButton(enabled = !busy, onClick = { files = files.filter { it.uri != file.uri } }) { Icon(Icons.Outlined.Close, "移除文件", tint = MutedInk) }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            TextButton(enabled = !busy && index > 0, onClick = { files = files.toMutableList().apply { add(index - 1, removeAt(index)) } }) { Icon(Icons.Outlined.ArrowUpward, null, Modifier.size(16.dp)); Text("上移") }
                            TextButton(enabled = !busy && index < files.lastIndex, onClick = { files = files.toMutableList().apply { add(index + 1, removeAt(index)) } }) { Icon(Icons.Outlined.ArrowDownward, null, Modifier.size(16.dp)); Text("下移") }
                        }
                    }
                }
            }
        }
    }
    success?.let { output -> AlertDialog(onDismissRequest = { success = null }, title = { Text("处理完成") },
        text = { Text(if (exportingImages) "图片已打包保存，可使用文件管理器解压查看。" else "新 PDF 已保存，可打开检查结果。") },
        confirmButton = { TextButton(onClick = { success = null; if (!exportingImages) onOpenPdf(output) }) { Text(if (exportingImages) "完成" else "打开 PDF") } },
        dismissButton = { if (!exportingImages) TextButton(onClick = { success = null }) { Text("继续整理") } }) }
}
