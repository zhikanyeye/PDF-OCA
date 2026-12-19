@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package com.zhikanyeye.pdfoca.ocr

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.zhikanyeye.pdfoca.pdf.*
import com.zhikanyeye.pdfoca.documents.loadDocumentImage
import com.zhikanyeye.pdfoca.documents.writeDocumentCopy
import com.zhikanyeye.pdfoca.ui.*
import kotlinx.coroutines.*

@Composable
fun OcrWorkspace(renderer: PdfRendererService, imageMode: Boolean = false, extractOnly: Boolean = false,
    initialUri: Uri? = null, initialPages: List<PageEdit>? = null, initialName: String? = null,
    onOpenPdf: ((Uri) -> Unit)? = null, onBack: () -> Unit) {
    var showReadAloud by remember { mutableStateOf(false) }
    var showModels by remember { mutableStateOf(false) }
    if (showModels) OcrModelsDialog { showModels = false }
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    var uri by remember { mutableStateOf(initialUri) }
    var name by remember { mutableStateOf("选择要处理的文档") }
    var pages by remember { mutableStateOf(initialPages.orEmpty()) }
    var preview by remember { mutableStateOf<Bitmap?>(null) }
    var result by remember { mutableStateOf("") }
    var tab by remember { mutableIntStateOf(0) }
    var detailed by remember { mutableStateOf(context.getSharedPreferences("app-settings", 0).getBoolean("detailed-ocr", true)) }
    var currentPageOnly by remember { mutableStateOf(initialPages?.size == 1) }
    var running by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    var status by remember { mutableStateOf<String?>(null) }
    var confidence by remember { mutableStateOf<Float?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    var discardAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    var savedText by remember { mutableStateOf("") }
    var searchablePages by remember { mutableStateOf<List<SearchablePage>>(emptyList()) }
    var exporting by remember { mutableStateOf(false) }
    var exportedPdf by remember { mutableStateOf<Uri?>(null) }
    var confirmOriginalOcr by remember { mutableStateOf(false) }
    var preparedPages by remember { mutableStateOf<List<SearchablePage>>(emptyList()) }
    val title = if (extractOnly) "提取 PDF 文本" else if (imageMode) "图片文字识别" else "文档文字识别"
    var preparedText by remember { mutableStateOf<String?>(null) }
    fun protectResult(action: () -> Unit) {
        if (result.isNotBlank() && result != savedText) discardAction = action else action()
    }
    fun leave() {
        if (exporting) return
        protectResult(onBack)
    }
    BackHandler { leave() }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { selected ->
        if (selected != null && selected != uri) protectResult {
            uri = selected
            result = ""
            savedText = ""
            searchablePages = emptyList()
            preparedPages = emptyList()
            preparedText = null
            confidence = null
            currentPageOnly = false
            pages = emptyList()
            tab = 0
        }
    }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { output ->
        if (output != null) {
            val text = result
            scope.launch {
                try {
                    exporting = true
                    writeDocumentCopy(context, listOfNotNull(uri), output) { file ->
                        file.writeText(text, Charsets.UTF_8)
                    }
                    savedText = text
                    status = "文本已保存"
                } catch (e: CancellationException) { throw e
                } catch (e: Exception) { status = e.message ?: "保存失败" }
                finally { exporting = false }
            }
        }
    }
    val saveSearchable = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { output ->
        val source = uri
        if (output != null && source != null) {
            val pagesToExport = preparedPages
            scope.launch {
                exporting = true
                try {
                    val summary = writeDocumentCopy(context, listOf(source), output) { file ->
                        exportSearchablePdf(context, source, pagesToExport, file, imageMode) { index, total ->
                            withContext(Dispatchers.Main) { status = "正在写入文字层 $index / $total" }
                        }
                    }
                    val omitted = if (summary.unsupportedCharacters > 0) "，忽略 ${summary.unsupportedCharacters} 个不支持的字符" else ""
                    status = if (summary.pages == 0) "已保存可搜索 PDF · 识别出的文字已在原文档中"
                        else "已保存可搜索 PDF · 新增文字层 ${summary.pages} 页，跳过 ${summary.skipped} 页$omitted"
                    if (summary.unsupportedCharacters == 0) preparedText?.let { savedText = it }
                    exportedPdf = output
                } catch (e: CancellationException) { throw e
                } catch (e: Exception) { status = e.message ?: "可搜索 PDF 导出失败" }
                finally { preparedPages = emptyList(); preparedText = null; exporting = false }
            }
        }
    }
    fun launchSearchableExport() {
        val edited = result.lineSequence().filter { it.isNotBlank() }.toList()
        if (edited.size != searchablePages.sumOf { it.lines.size }) {
            confirmOriginalOcr = true
            return
        }
        preparedText = result
        var lineIndex = 0
        preparedPages = searchablePages.map { page ->
            page.copy(lines = page.lines.map { line -> line.copy(text = edited[lineIndex++]) })
        }
        saveSearchable.launch(name.substringBeforeLast('.') + "-searchable.pdf")
    }
    LaunchedEffect(uri) {
        val source = uri ?: return@LaunchedEffect
        loading = true
        preview = null
        status = null
        try {
            name = if (source == initialUri && initialName != null) initialName else withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.query(source, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } }.getOrNull() ?: "文档"
            }
            if (imageMode) {
                preview = withContext(Dispatchers.IO) { loadDocumentImage(context, source, 1800) }
            } else {
                if (initialPages == null || source != initialUri) pages = (0 until renderer.pageCount(source)).map { PageEdit(it.toLong(), it) }
                val first = pages.firstOrNull()
                if (first != null) preview = renderer.renderPage(source, first.sourceIndex, 1400, first.rotation)
            }
        } catch (e: CancellationException) { throw e
        } catch (e: Exception) { status = e.message ?: "打开文件失败"
        } finally { loading = false }
    }
    fun recognize() {
        val source = uri ?: return
        job = scope.launch {
            running = true
            result = ""
            savedText = ""
            searchablePages = emptyList()
            progress = 0f
            confidence = null
            tab = 1
            var engine: OfflineOcr? = null
            try {
                if (extractOnly) {
                    status = "正在读取文档文字"
                    result = withContext(Dispatchers.IO) {
                        context.contentResolver.openInputStream(source).use { input ->
                            requireNotNull(input) { "无法打开 PDF" }
                            PDDocument.load(input).use { PDFTextStripper().getText(it) }
                        }
                    }
                    progress = 1f
                } else {
                    status = "正在载入离线识别模型"
                    engine = OfflineOcr.create(context, detailed)
                    val targets = if (currentPageOnly) pages.take(1) else pages
                    val total = if (imageMode) 1 else targets.size
                    require(total > 0) { "文档没有可识别页面" }
                    val scores = mutableListOf<Float>()
                    val textPages = mutableListOf<String>()
                    for (index in 0 until total) {
                        ensureActive()
                        status = "正在识别 ${index + 1} / $total 页"
                        val bitmap = if (imageMode) withContext(Dispatchers.IO) { loadDocumentImage(context, source, if (detailed) 3000 else 1800) }
                            else renderer.renderPage(source, targets[index].sourceIndex, if (detailed) 3000 else 1800, targets[index].rotation)
                        val imageWidth = bitmap.width
                        val imageHeight = bitmap.height
                        val recognized = try { engine.recognize(bitmap) } finally { if (imageMode) bitmap.recycle() }
                        val detected = recognized.results.filter { it.text.isNotBlank() }
                        val target = if (imageMode) PageEdit(0, 0) else targets[index]
                        searchablePages = searchablePages + SearchablePage(target.sourceIndex, target.rotation,
                            detected.map { it.searchableLine(imageWidth, imageHeight) })
                        textPages += detected.joinToString("\n") { it.text }
                        scores += recognized.results.map { it.confidence }
                        result = textPages.joinToString("\n\n")
                        progress = (index + 1f) / total
                    }
                    confidence = scores.takeIf { it.isNotEmpty() }?.average()?.toFloat()
                }
                status = if (result.isBlank()) "没有发现文字。可调整方向、清晰度后重试。" else "处理完成，可直接校对文字"
            } catch (e: CancellationException) {
                status = "已停止，已完成的识别结果保留在下方"
            } catch (e: Exception) {
                status = "处理未完成，已保留现有结果。${e.message.orEmpty()}"
            } finally {
                engine?.close()
                running = false
            }
        }
    }
    val canExportPdf = searchablePages.any { it.lines.isNotEmpty() }
    Scaffold(containerColor = Paper, topBar = {
        TopAppBar(title = { Text(title, style = MaterialTheme.typography.titleLarge) }, navigationIcon = {
            IconButton(onClick = { leave() }) { Icon(Icons.Outlined.ArrowBack, "返回") }
        }, actions = {
            TextButton(enabled = !running && !exporting, onClick = { showModels = true }) { Text("模型") }
            IconButton(enabled = !running && !exporting, onClick = { pick.launch(arrayOf(if (imageMode) "image/*" else "application/pdf")) }) { Icon(Icons.Outlined.FolderOpen, "选择文件") }
        }, colors = TopAppBarDefaults.topAppBarColors(containerColor = Paper))
    }, bottomBar = {
        Surface(color = Color.White, tonalElevation = 0.dp) {
            Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (exporting) { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                else if (running) OutlinedButton(onClick = { job?.cancel() }, modifier = Modifier.weight(1f)) { Text("停止识别") }
                else if (canExportPdf && tab == 1) {
                    OutlinedButton(onClick = { save.launch(name.substringBeforeLast('.') + ".txt") }) { Text("保存 TXT") }
                    Button(onClick = ::launchSearchableExport, modifier = Modifier.weight(1f)) { Text("导出可搜索 PDF") }
                }
                else if (result.isNotBlank() && tab == 1) {
                    OutlinedButton(onClick = { clipboard.setText(AnnotatedString(result)); status = "已复制" }) { Icon(Icons.Outlined.ContentCopy, null); Text("复制", Modifier.padding(start = 6.dp)) }
                    Button(onClick = { save.launch(name.substringBeforeLast('.') + ".txt") }, modifier = Modifier.weight(1f)) { Icon(Icons.Outlined.FileDownload, null); Text("保存文本", Modifier.padding(start = 6.dp)) }
                } else Button(onClick = { if (uri == null) pick.launch(arrayOf(if (imageMode) "image/*" else "application/pdf")) else protectResult { recognize() } },
                    enabled = !loading, modifier = Modifier.weight(1f), contentPadding = PaddingValues(16.dp)) {
                    Icon(if (uri == null) Icons.Outlined.Add else Icons.Outlined.DocumentScanner, null)
                    Text(if (uri == null) "选择文件" else if (extractOnly) "提取文字" else "开始识别", Modifier.padding(start = 8.dp))
                }
            }
        }
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 20.dp)) {
            if (uri == null) {
                Column(Modifier.weight(1f).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Surface(shape = MaterialTheme.shapes.extraLarge, color = Color(0xFFE8ECE5)) {
                        Icon(if (imageMode) Icons.Outlined.Image else Icons.Outlined.DocumentScanner, null, Modifier.padding(26.dp).size(58.dp), tint = Sage)
                    }
                    Text(if (extractOnly) "保留文字，轻松整理" else "让扫描文字变得可编辑", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(top = 26.dp))
                    Text(if (extractOnly) "提取 PDF 中原有的文本并保存" else "导入文档或图片，离线识别后校对导出", color = MutedInk, modifier = Modifier.padding(top = 10.dp))
                    if (!extractOnly) Surface(color = Sand, shape = MaterialTheme.shapes.large, modifier = Modifier.padding(top = 32.dp)) {
                        Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.WifiOff, null, Modifier.size(16.dp), tint = Sage)
                            Text("设备端识别 · 无需上传文档", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(start = 8.dp))
                        }
                    }
                }
            } else {
                Text(name, style = MaterialTheme.typography.titleMedium, maxLines = 1, modifier = Modifier.padding(vertical = 12.dp))
                TabRow(tab, containerColor = Paper, contentColor = Coral) {
                    Tab(tab == 0, { tab = 0 }, text = { Text("文档预览") })
                    Tab(tab == 1, { tab = 1 }, text = { Text("识别文字") })
                }
                if (running) {
                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth().padding(top = 16.dp))
                }
                status?.let { Text(it, color = if (running) Coral else MutedInk, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 10.dp)) }
                if (tab == 0) {
                    Box(Modifier.weight(1f).fillMaxWidth().padding(vertical = 16.dp).background(Sand, MaterialTheme.shapes.large), contentAlignment = Alignment.Center) {
                        preview?.let { Image(it.asImageBitmap(), "文档预览", Modifier.fillMaxSize().padding(16.dp), contentScale = ContentScale.Fit) }
                            ?: if (loading) CircularProgressIndicator() else Text("暂无预览", color = MutedInk)
                    }
                    if (!extractOnly) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) { Text("精细识别", style = MaterialTheme.typography.titleMedium); Text("适合小字与复杂版面", color = MutedInk, style = MaterialTheme.typography.bodySmall) }
                        Switch(detailed, { detailed = it }, enabled = !running)
                    }
                    if (!imageMode && !extractOnly) Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("仅识别预览页", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        Switch(currentPageOnly, { currentPageOnly = it }, enabled = !running)
                    }
                } else {
                    confidence?.let { Text("平均置信度 ${(it * 100).toInt()}% · 请校对姓名、数字与专业词汇", color = MutedInk, style = MaterialTheme.typography.bodySmall) }
                    OutlinedTextField(result, { result = it }, enabled = !running && !exporting, modifier = Modifier.weight(1f).fillMaxWidth().padding(vertical = 12.dp),
                        placeholder = { Text(if (running) "识别文字会逐页显示在这里…" else "处理后的文字会显示在这里") }, shape = MaterialTheme.shapes.medium)
                    if (!running && !exporting && result.isNotBlank()) {
                        Row {
                            if (canExportPdf) TextButton(onClick = { clipboard.setText(AnnotatedString(result)); status = "已复制" }) { Text("复制") }
                            TextButton(onClick = { showReadAloud = true }) { Text("朗读文字") }
                        }
                    }
                    if (!running && !exporting && uri != null) TextButton(onClick = { tab = 0 }) { Text("调整设置并重新识别") }
                }
            }
        }
    }
    if (confirmOriginalOcr) AlertDialog(
        onDismissRequest = { confirmOriginalOcr = false },
        title = { Text("识别文字的行数已改变") },
        text = { Text("可搜索 PDF 需要每行对应原图位置。可使用未改行数的原始识别结果导出 PDF，校对文本仍可另存为 TXT。") },
        confirmButton = { TextButton(onClick = {
            confirmOriginalOcr = false
            preparedText = null
            preparedPages = searchablePages
            saveSearchable.launch(name.substringBeforeLast('.') + "-searchable.pdf")
        }) { Text("导出原识别结果") } },
        dismissButton = { TextButton(onClick = { confirmOriginalOcr = false }) { Text("继续校对") } }
    )
    exportedPdf?.let { pdf ->
        AlertDialog(
            onDismissRequest = { exportedPdf = null },
            title = { Text("可搜索 PDF 已保存") },
            text = { Text(status.orEmpty()) },
            confirmButton = { TextButton(onClick = {
                exportedPdf = null
                protectResult { onOpenPdf?.invoke(pdf) }
            }) { Text(if (onOpenPdf == null) "完成" else "打开结果") } },
            dismissButton = if (onOpenPdf != null) {
                { TextButton(onClick = { exportedPdf = null }) { Text("继续校对") } }
            } else null
        )
    }
    if (showReadAloud) ReadAloud(result) { showReadAloud = false }
    discardAction?.let { action ->
        AlertDialog(
            onDismissRequest = { discardAction = null }, title = { Text("保留识别结果") },
            text = { Text("当前校对文字尚未完整保存。继续操作会丢失未保存的内容。") },
            confirmButton = { TextButton(onClick = { discardAction = null; tab = 1 }) { Text("返回保存") } },
            dismissButton = { TextButton(onClick = { discardAction = null; action() }) { Text("放弃并继续") } }
        )
    }
}
