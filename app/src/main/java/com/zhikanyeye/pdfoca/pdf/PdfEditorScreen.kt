@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.zhikanyeye.pdfoca.pdf

import android.graphics.Bitmap
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import com.zhikanyeye.pdfoca.documents.RecentDocumentStore
import kotlin.math.roundToInt
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.ui.text.style.TextOverflow
import com.zhikanyeye.pdfoca.ui.*
import com.zhikanyeye.pdfoca.documents.writeDocumentCopy
import com.zhikanyeye.pdfoca.documents.choosePdfShareTarget
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.filled.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.CancellationException

@Composable
fun PdfEditorScreen(
    renderer: PdfRendererService,
    engine: PdfPageEngine,
    initialUri: Uri? = null,
    initialTool: String = "read",
    onBack: (() -> Unit)? = null,
    initialPage: Int? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val recents = remember { RecentDocumentStore(context.applicationContext) }
    val readerState = rememberLazyListState()
    var showOcrChoice by remember { mutableStateOf(false) }
    var ocrPages by remember { mutableStateOf<List<PageEdit>>(emptyList()) }
    var showJump by remember { mutableStateOf(false) }
    var jumpInput by remember { mutableStateOf("") }
    var exportSelection by remember { mutableStateOf(false) }
    var session by remember { mutableStateOf(PdfPageEdits(0)) }
    var splitPlans by session::splits
    var pdfUri by remember { mutableStateOf<Uri?>(null) }
    var documentName by remember { mutableStateOf<String?>(null) }
    val edits = session.snapshot()
    val pageCount = edits.size
    var selectedPage by remember { mutableIntStateOf(0) }
    val selectedPageId = edits.getOrNull(selectedPage)?.id ?: 0L
    var splitSelection by remember { mutableStateOf<Set<Long>?>(null) }
    var busy by remember { mutableStateOf(false) }
    var contentEdits by session::content
    var showTextDialog by remember { mutableStateOf(false) }
    var showSignature by remember { mutableStateOf(false) }
    var showNativeText by remember { mutableStateOf(false) }
    var showReplaceImage by remember { mutableStateOf(false) }
    var showSearch by remember { mutableStateOf(false) }
    var showReflow by remember { mutableStateOf(false) }
    var showScanEdit by remember { mutableStateOf(false) }
    var showMoveContent by remember { mutableStateOf(false) }
    var showMarkup by remember { mutableStateOf(false) }
    var showRemoveWatermark by remember { mutableStateOf(false) }
    var showWatermarkDialog by remember { mutableStateOf(false) }
    var styleDraft by remember { mutableStateOf<List<PdfContentEdit>?>(null) }
    var showContentDialog by remember { mutableStateOf(false) }
    var selectedContentIndex by remember { mutableIntStateOf(0) }
    var textInput by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var renderError by remember { mutableStateOf<String?>(null) }
    val readerPrefs = remember { context.getSharedPreferences("reader", android.content.Context.MODE_PRIVATE) }
    var layout by remember { mutableStateOf(ReadingLayout.entries.firstOrNull {
        it.name == readerPrefs.getString("reading-layout", null)
    } ?: ReadingLayout.SCROLL) }
    var showLayout by remember { mutableStateOf(false) }
    var shortcuts by remember { mutableStateOf(readerShortcuts(readerPrefs.getString("shortcuts", null))) }
    var showTools by remember { mutableStateOf(false) }
    var toolGroup by remember { mutableStateOf<ReaderGroup?>(null) }
    var showOrder by remember { mutableStateOf(false) }
    var focused by remember { mutableStateOf(false) }
    var workspace by remember { mutableStateOf<ReaderWorkspace?>(null) }
    var chooseSource by remember { mutableStateOf<ReaderTool?>(null) }
    var afterSave by remember { mutableStateOf<ReaderTool?>(null) }
    var savedCopy by remember { mutableStateOf<SavedPdf?>(null) }
    var showQualityDialog by remember { mutableStateOf(false) }
    var renderQuality by remember { mutableFloatStateOf(1800f) }
    var showOrganizer by remember { mutableStateOf(false) }
    var showMore by remember { mutableStateOf(false) }
    var launchInitialImage by remember { mutableStateOf(false) }
    var showSplit by remember { mutableStateOf(false) }

    var showExitDialog by remember { mutableStateOf(false) }
    var pendingDocument by remember { mutableStateOf<Uri?>(null) }
    var pendingPage by remember { mutableStateOf<Int?>(null) }
    var exportedDocument by remember { mutableStateOf<Uri?>(null) }
    val hasUnsavedChanges = session.isDirty

    var loadJob by remember { mutableStateOf<Job?>(null) }

    suspend fun displayName(uri: Uri) = withContext(Dispatchers.IO) {
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
        }.getOrNull()?.takeIf { it.isNotBlank() }
            ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
            ?: "PDF 文档"
    }

    fun loadPdf(uri: Uri, activateInitialTool: Boolean = false, page: Int? = null) {
        loadJob?.cancel()
        savedCopy = null
        afterSave = null
        focused = false
        message = null
        session = PdfPageEdits(0)
        splitSelection = null
        pdfUri = uri
        documentName = "PDF 文档"
        renderError = null
        selectedPage = 0
        showTools = false
        loadJob = scope.launch {
            busy = true
            documentName = displayName(uri)
            withContext(Dispatchers.IO) { renderer.close() }
            runCatching { renderer.pageCount(uri) }
                .onSuccess {
                    val savedPage = withContext(Dispatchers.IO) {
                        recents.remember(uri, it, documentName)
                    }
                    session = PdfPageEdits(it)
                    val requested = if (activateInitialTool) initialPage else page
                    val start = (requested ?: savedPage).coerceIn(0, (it - 1).coerceAtLeast(0))
                    selectedPage = start
                    readerState.requestScrollToItem(start)
                    if (activateInitialTool) {
                        ReaderTool.entries.firstOrNull { tool -> tool.workshop?.route == initialTool }?.let { tool ->
                            workspace = ReaderWorkspace(tool, uri, documentName ?: "当前 PDF", start)
                        }
                    }
                    showSplit = activateInitialTool && initialTool == "split"
                    showOcrChoice = activateInitialTool && initialTool == "ocr"
                    showOrganizer = activateInitialTool && initialTool == "pages"
                    showSignature = activateInitialTool && initialTool == "signature"
                    showTextDialog = activateInitialTool && initialTool == "text"
                    showWatermarkDialog = activateInitialTool && initialTool == "watermark"
                    showReplaceImage = activateInitialTool && initialTool == "replace-image"
                    showScanEdit = activateInitialTool && initialTool == "scan-edit"
                    showMarkup = activateInitialTool && initialTool == "markup"
                    showNativeText = activateInitialTool && initialTool == "native-text"
                    showRemoveWatermark = activateInitialTool && initialTool == "remove-watermark"
                    launchInitialImage = activateInitialTool && initialTool == "image"
                }
                .onFailure {
                    if (it is CancellationException) throw it
                    renderError = "打开 PDF 失败：${it.message ?: it.javaClass.simpleName}"
                    message = renderError
                }
            busy = false
        }
    }

    // A reordered or duplicated page still belongs to the original document.
    val sourceIndex = edits.getOrNull(selectedPage)?.sourceIndex
    LaunchedEffect(pdfUri, sourceIndex) {
        val uri = pdfUri ?: return@LaunchedEffect
        if (sourceIndex != null) recents.savePosition(uri, sourceIndex)
    }

    fun requestExit() {
        if (busy) { message = "正在处理文件，请稍候"; return }
        pendingDocument = null
        if (hasUnsavedChanges) showExitDialog = true else onBack?.invoke()
    }

    fun requestOpen(uri: Uri, page: Int? = null) {
        if (hasUnsavedChanges) {
            pendingDocument = uri
            pendingPage = page
            showExitDialog = true
        } else loadPdf(uri, page = page)
    }

    BackHandler(enabled = !showSplit && !showOrganizer) {
        when {
            showTools -> showTools = false
            focused -> focused = false
            else -> requestExit()
        }
    }

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                runCatching {
                    withContext(Dispatchers.IO) {
                        com.zhikanyeye.pdfoca.documents.readImageForPdf(context, uri, 2400)
                    }
                }.onSuccess { bytes ->
                    edits.getOrNull(selectedPage)?.let { page ->
                        contentEdits = contentEdits + PdfImageEdit(page.sourceIndex, bytes, .35f, .35f, .3f, .22f, pageId = page.id)
                        showMoveContent = true
                    }
                }.onFailure { message = it.message ?: "图片读取失败" }
            }
        }
    }

    LaunchedEffect(launchInitialImage) {
        if (launchInitialImage) {
            launchInitialImage = false
            imagePicker.launch(arrayOf("image/*"))
        }
    }

    LaunchedEffect(initialUri) {
        val uri = initialUri ?: return@LaunchedEffect
        if (uri != pdfUri) {
            loadPdf(uri, activateInitialTool = true)
        }
    }

    val openPdf = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) requestOpen(uri)
    }

    fun openFileTool(tool: ReaderTool, uri: Uri, name: String) {
        if (tool == ReaderTool.Share) choosePdfShareTarget(context, uri)
        else {
            val page = if (uri == pdfUri) sourceIndex ?: 0 else
                edits.take(selectedPage).sumOf { splitPlans[it.id]?.outputCount ?: 1 }
            workspace = ReaderWorkspace(tool, uri, name, page)
        }
    }

    val savePdf = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { outputUri ->
        val next = afterSave
        afterSave = null
        val input = pdfUri ?: return@rememberLauncherForActivityResult
        if (outputUri != null) {
            scope.launch {
                busy = true
                val wasSelection = exportSelection
                val snapshot = session.current
                runCatching {
                    val revision = if (wasSelection) snapshot.select(setOf(selectedPageId)) else snapshot
                    val job = coroutineContext
                    writeDocumentCopy(context, listOf(input), outputUri) { staged ->
                        engine.exportTo(input, revision, staged) { job.ensureActive() }
                    }
                }.onSuccess {
                    if (wasSelection) {
                        exportedDocument = outputUri
                    } else {
                        val name = displayName(outputUri)
                        session.markSaved(snapshot)
                        savedCopy = SavedPdf(outputUri, name)
                        if (next == null) exportedDocument = outputUri
                        else openFileTool(next, outputUri, name)
                    }
                }.onFailure {
                    if (it is CancellationException) throw it
                    message = it.message ?: "导出失败"
                }
                busy = false
            }
        }
    }

    fun navigateTo(index: Int) {
        if (index !in session.snapshot().indices) return
        selectedPage = index
        readerState.requestScrollToItem(index)
    }

    fun changePages(change: () -> Unit) {
        val focus = selectedPageId
        change()
        val updated = session.snapshot()
        val index = updated.indexOfFirst { it.id == focus }
        navigateTo(if (index >= 0) index else selectedPage.coerceAtMost(updated.lastIndex))
    }

    if (showJump) AlertDialog(
        onDismissRequest = { showJump = false }, title = { Text("跳转页面") },
        text = {
            val target = jumpInput.toIntOrNull()
            Column {
                OutlinedTextField(jumpInput, { jumpInput = it }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    isError = jumpInput.isNotEmpty() && (target == null || target !in 1..pageCount),
                    label = { Text("页码 1–$pageCount") })
                if (pageCount > 1) {
                    Slider(value = (target ?: selectedPage + 1).coerceIn(1, pageCount).toFloat(),
                        onValueChange = { jumpInput = it.roundToInt().toString() },
                        valueRange = 1f..pageCount.toFloat())
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        TextButton({ jumpInput = "1" }) { Text("首页") }
                        TextButton({ jumpInput = pageCount.toString() }) { Text("末页") }
                    }
                }
            }
        },
        confirmButton = { TextButton(enabled = jumpInput.toIntOrNull()?.let { it in 1..edits.size } == true, onClick = {
            navigateTo(jumpInput.toInt() - 1); showJump = false
        }) { Text("跳转") } }, dismissButton = { TextButton(onClick = { showJump = false }) { Text("取消") } }
    )
    if (showOcrChoice && edits.isNotEmpty()) AlertDialog(
        onDismissRequest = { showOcrChoice = false }, title = { Text("识别范围") },
        text = { Text("识别当前编辑结果，保留页面顺序和分割。可校对并导出可搜索 PDF 或 TXT。") },
        confirmButton = { TextButton(enabled = edits.isNotEmpty(), onClick = { ocrPages = edits; showOcrChoice = false }) { Text("全部页面") } },
        dismissButton = { TextButton(enabled = edits.isNotEmpty(), onClick = { ocrPages = listOf(edits[selectedPage]); showOcrChoice = false }) { Text("当前页面") } }
    )
    if (ocrPages.isNotEmpty() && pdfUri != null) {
        OcrEditorDialog(pdfUri!!, ocrPages, engine, session.current, documentName, onOpenPdf = { output ->
            ocrPages = emptyList()
            requestOpen(output)
        }) { ocrPages = emptyList() }
    }

    if (showExitDialog) AlertDialog(
        onDismissRequest = { showExitDialog = false }, title = { Text("有尚未保存的编辑") },
        text = { Text("返回继续编辑，可通过工具面板保存。放弃后，本次未保存的页面与内容修改将丢失。") },
        confirmButton = { TextButton(onClick = { showExitDialog = false }) { Text("继续编辑") } },
        dismissButton = { TextButton(onClick = {
            showExitDialog = false
            val destination = pendingDocument
            pendingDocument = null
            if (destination == null) onBack?.invoke() else loadPdf(destination, page = pendingPage)
        }) { Text("放弃更改") } }
    )
    exportedDocument?.let { output ->
        AlertDialog(onDismissRequest = { exportedDocument = null }, title = { Text("PDF 已导出") },
            text = { Text("可以打开导出结果，检查裁剪、分割和新增内容。") },
            confirmButton = { TextButton(onClick = { exportedDocument = null; requestOpen(output) }) { Text("打开结果") } },
            dismissButton = { TextButton(onClick = { exportedDocument = null }) { Text("继续编辑") } })
    }

    if (showTextDialog) {
        AlertDialog(
            onDismissRequest = { showTextDialog = false },
            title = { Text("添加文字") },
            text = { OutlinedTextField(value = textInput, onValueChange = { textInput = it }, label = { Text("文字内容") }, modifier = Modifier.fillMaxWidth()) },
            confirmButton = {
                TextButton(enabled = textInput.isNotBlank(), onClick = {
                    edits.getOrNull(selectedPage)?.let { page ->
                        selectedContentIndex = contentEdits.count { it.pageSourceIndex == page.sourceIndex && (it.pageId == null || it.pageId == page.id) && (it.canDrag() || it is PdfWatermarkEdit) }
                        contentEdits = contentEdits + PdfTextEdit(page.sourceIndex, textInput, .12f, .18f, pageId = page.id)
                        showContentDialog = true
                        message = "文字已加入，可直接预览和调整样式"
                    }
                    showTextDialog = false
                }) { Text("添加") }
            },
            dismissButton = { TextButton(onClick = { showTextDialog = false }) { Text("取消") } }
        )
    }

    if (showQualityDialog) {
        AlertDialog(
            onDismissRequest = { showQualityDialog = false },
            title = { Text("阅读清晰度") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${renderQuality.toInt()} px · 数值越高越清晰，也会占用更多内存")
                    Slider(
                        value = renderQuality,
                        onValueChange = { renderQuality = it },
                        valueRange = 900f..3000f,
                        steps = 6
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("流畅")
                        Text("高清")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showQualityDialog = false }) { Text("完成") }
            },
            dismissButton = {
                TextButton(onClick = { renderQuality = 1800f }) { Text("恢复默认") }
            }
        )
    }

    if (showContentDialog) {
        var draft by remember { mutableStateOf(contentEdits) }
        SideEffect { styleDraft = draft }
        fun finishStyle() {
            styleDraft = null
            contentEdits = draft
            showContentDialog = false
        }
        val currentPageIndex = edits.getOrNull(selectedPage)?.sourceIndex
        val pageContent = draft.withIndex().filter { it.value.pageSourceIndex == currentPageIndex && (it.value.pageId == null || it.value.pageId == edits.getOrNull(selectedPage)?.id) && (it.value.canDrag() || it.value is PdfWatermarkEdit) }
        val selectedEntry = pageContent.getOrNull(selectedContentIndex)
        AlertDialog(
            onDismissRequest = { finishStyle() },
            title = { Text("编辑文字与图片") },
            text = {
                if (selectedEntry == null) {
                    Text("当前页面还没有添加文字或图片。先使用“添加文字”或“插入图片”，再回来调整位置和大小。")
                } else {
                    val item = selectedEntry.value
                    Column(
                        modifier = Modifier.fillMaxWidth().heightIn(max = 480.dp).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text("对象 ${selectedContentIndex + 1} / ${pageContent.size}")
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(enabled = selectedContentIndex > 0, onClick = { selectedContentIndex-- }) { Text("上一个") }
                            TextButton(enabled = selectedContentIndex < pageContent.lastIndex, onClick = { selectedContentIndex++ }) { Text("下一个") }
                        }
                        when (item) {
                            is PdfTextEdit -> {
                                OutlinedTextField(
                                    value = item.text,
                                    onValueChange = { value -> draft = draft.toMutableList().also { it[selectedEntry.index] = item.copy(text = value) } },
                                    label = { Text("文字内容") },
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Text("字号：${item.fontSize.toInt()}")
                                Row(Modifier.horizontalScroll(rememberScrollState())) {
                                    listOf(8, 10, 12, 14, 16, 18, 24, 36, 48, 72).forEach { size ->
                                        TextButton(onClick = { draft = draft.toMutableList().also { it[selectedEntry.index] = item.copy(fontSize = size.toFloat()) } }) { Text(size.toString()) }
                                    }
                                }
                                Slider(
                                    value = item.fontSize,
                                    onValueChange = { v -> draft = draft.toMutableList().also { it[selectedEntry.index] = item.copy(fontSize = v) } },
                                    valueRange = 4f..160f
                                )
                                Text("字体")
                                Row(Modifier.horizontalScroll(rememberScrollState())) {
                                    listOf("sans-serif" to "默认", "serif" to "衬线", "monospace" to "等宽").forEach { (family, label) ->
                                        TextButton(onClick = { draft = draft.toMutableList().also { it[selectedEntry.index] = item.copy(fontFamily = family) } }) { Text(if (item.fontFamily == family) "✓ $label" else label) }
                                    }
                                }
                                Row {
                                    TextButton(onClick = { draft = draft.toMutableList().also { it[selectedEntry.index] = item.copy(bold = !item.bold) } }) { Text(if (item.bold) "✓ 粗体" else "粗体") }
                                    TextButton(onClick = { draft = draft.toMutableList().also { it[selectedEntry.index] = item.copy(italic = !item.italic) } }) { Text(if (item.italic) "✓ 斜体" else "斜体") }
                                }
                                Text("文字颜色")
                                Row(Modifier.horizontalScroll(rememberScrollState())) {
                                    listOf(0xFF202124, 0xFFD32F2F, 0xFF1565C0, 0xFF2E7D32, 0xFFF57C00, 0xFFFFFFFF).forEach { value ->
                                        val color = value.toInt()
                                        Box(Modifier.padding(4.dp).size(30.dp).background(Color(color), MaterialTheme.shapes.small)
                                            .border(if (item.colorArgb == color) 3.dp else 1.dp, MaterialTheme.colorScheme.primary, MaterialTheme.shapes.small)
                                            .clickable { draft = draft.toMutableList().also { it[selectedEntry.index] = item.copy(colorArgb = color) } })
                                    }
                                }
                                Row {
                                    listOf("left" to "左对齐", "center" to "居中", "right" to "右对齐").forEach { (value, label) ->
                                        TextButton(onClick = { draft = draft.toMutableList().also { it[selectedEntry.index] = item.copy(alignment = value) } }) { Text(if (item.alignment == value) "✓$label" else label) }
                                    }
                                }
                                Text("文本框宽度：${(item.width * 100).toInt()}%")
                                Slider(item.width, { value -> draft = draft.toMutableList().also { it[selectedEntry.index] = item.copy(width = value, x = item.x.coerceAtMost(1f - value)) } }, valueRange = .1f..1f)
                                Text("水平位置：${(item.x * 100).toInt()}%")
                                Slider(
                                    value = item.x,
                                    onValueChange = { v -> draft = draft.toMutableList().also { it[selectedEntry.index] = item.copy(x = v.coerceIn(0f, 1f - item.width)) } },
                                    valueRange = 0f..(1f - item.width).coerceAtLeast(0f)
                                )
                                Text("垂直位置：${(item.y * 100).toInt()}%")
                                Slider(
                                    value = item.y,
                                    onValueChange = { v -> draft = draft.toMutableList().also { it[selectedEntry.index] = item.copy(y = v.coerceIn(0f, .98f)) } },
                                    valueRange = 0f.. .98f
                                )
                            }
                            is PdfImageEdit -> {
                                Text("不透明度：${(item.opacity * 100).toInt()}%")
                                Slider(item.opacity, { value -> draft = draft.toMutableList().also { it[selectedEntry.index] = item.copy(opacity = value) } }, valueRange = .05f..1f)
                                Text("图片大小：${(item.width * 100).toInt()}% × ${(item.height * 100).toInt()}%")
                                Slider(
                                    value = item.width,
                                    onValueChange = { v -> draft = draft.toMutableList().also { it[selectedEntry.index] = item.copy(width = v, x = item.x.coerceIn(0f, 1f-v)) } },
                                    valueRange = .1f.. .8f
                                )
                                Slider(
                                    value = item.height,
                                    onValueChange = { v -> draft = draft.toMutableList().also { it[selectedEntry.index] = item.copy(height = v, y = item.y.coerceIn(0f, 1f-v)) } },
                                    valueRange = .1f.. .8f
                                )
                                Text("水平位置：${(item.x * 100).toInt()}%")
                                Slider(
                                    value = item.x,
                                    onValueChange = { v -> draft = draft.toMutableList().also { it[selectedEntry.index] = item.copy(x = v.coerceIn(0f, 1f-item.width)) } },
                                    valueRange = 0f..(1f-item.width).coerceAtLeast(0f)
                                )
                                Text("垂直位置：${(item.y * 100).toInt()}%")
                                Slider(
                                    value = item.y,
                                    onValueChange = { v -> draft = draft.toMutableList().also { it[selectedEntry.index] = item.copy(y = v.coerceIn(0f, 1f-item.height)) } },
                                    valueRange = 0f..(1f-item.height).coerceAtLeast(0f)
                                )
                            }
                            else -> Text("此对象暂不支持直接调整。")
                        }
                    }
                }
            },
            confirmButton = {
                Row {
                    TextButton(enabled = pageContent.any { it.value.canDrag() }, onClick = { finishStyle(); showMoveContent = true }) { Text("拖动位置") }
                    TextButton(onClick = { finishStyle() }) { Text("完成") }
                }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        if (selectedEntry != null) {
                            draft = draft.filterIndexed { index, _ -> index != selectedEntry.index }
                            selectedContentIndex = (selectedContentIndex - 1).coerceAtLeast(0)
                        }
                    }, enabled = selectedEntry != null) { Text("删除对象") }
                    TextButton(onClick = { finishStyle() }) { Text("关闭") }
                }
            }
        )
    }

    if (showSignature) SignatureDialog(onDismiss = { showSignature = false }) { bytes ->
        edits.getOrNull(selectedPage)?.let { page ->
            selectedContentIndex = contentEdits.count { it.pageSourceIndex == page.sourceIndex && (it.pageId == null || it.pageId == page.id) && (it.canDrag() || it is PdfWatermarkEdit) }
            contentEdits = contentEdits + PdfImageEdit(page.sourceIndex, bytes, .15f, .65f, .35f, .13f, pageId = page.id)
            showSignature = false; showMoveContent = true
        }
    }
    var searchQuery by remember(pdfUri) { mutableStateOf("") }
    val revision = session.current
    var searchSections by remember(pdfUri, revision) { mutableStateOf<List<SearchSection>?>(null) }
    var hits by remember(pdfUri, revision) { mutableStateOf(emptyList<PdfSearchHit>()) }
    var currentHit by remember(pdfUri, revision) { mutableIntStateOf(-1) }
    var location by remember(pdfUri, revision) { mutableStateOf<SearchLocation?>(null) }
    var pendingJump by remember(pdfUri, revision) { mutableStateOf(false) }
    val searchUri = pdfUri
    if (showSearch && searchUri != null && edits.isNotEmpty()) {
        var searchError by remember(searchUri, revision) { mutableStateOf<String?>(null) }
        LaunchedEffect(searchUri, revision) {
            if (searchSections == null) {
                try {
                    searchSections = readSearchSections(context, searchUri, revision, engine)
                } catch (e: CancellationException) { throw e
                } catch (e: Exception) { searchError = e.message ?: "无法读取文档文字" }
            }
        }
        val searchable = remember(searchSections) { searchSections?.map { it.text } }
        PdfSearchDialog(searchable, searchError, searchQuery, {
            searchQuery = it
            currentHit = -1
            hits = emptyList()
        }, contentEdits.any { it is PdfTextEdit },
            onDismiss = { showSearch = false }, sections = searchSections,
            onHit = { matches, index ->
                showSearch = false
                location = null
                hits = matches
                currentHit = index
                pendingJump = true
            }
        )
    }
    LaunchedEffect(currentHit, hits, searchUri, revision, pendingJump) {
        if (!pendingJump && currentHit >= 0) return@LaunchedEffect
        location = null
        val hit = hits.getOrNull(currentHit) ?: return@LaunchedEffect
        val section = searchSections?.getOrNull(hit.page) ?: return@LaunchedEffect
        if (searchUri == null) return@LaunchedEffect
        navigateTo(section.page)
        try {
            var resolved: SearchLocation? = null
            readSearchSections(context, searchUri, revision, engine, section, hit) { resolved = it }
            ensureActive()
            location = resolved
            if (resolved == null) { pendingJump = false; message = "已跳到该页，无法定位文字坐标" }
        } catch (e: CancellationException) { throw e
        } catch (e: Exception) { pendingJump = false; message = e.message ?: "定位失败" }
    }
    if (showReflow && pdfUri != null && edits.isNotEmpty()) {
        ReflowReader(pdfUri!!, session.current, engine, selectedPage) { index ->
            showReflow = false
            navigateTo(index)
        }
    }
    if (showMoveContent && pdfUri != null && edits.isNotEmpty()) {
        val page = edits[selectedPage.coerceIn(edits.indices)]
        val contents = session.current.forPage(page)
        MoveContentDialog(pdfUri!!, page, contents, { showMoveContent = false }) { moved ->
            val iterator = moved.iterator()
            contentEdits = contentEdits.map { item -> if (item.canDrag() && item in contents) iterator.next() else item }
            showMoveContent = false
        }
    }
    if (showScanEdit && pdfUri != null && edits.isNotEmpty()) {
        val page = edits[selectedPage.coerceIn(edits.indices)]
        ScanEditDialog(pdfUri!!, page, session.current.forPage(page),
            { showScanEdit = false }, { showScanEdit = false; showNativeText = true }) { change ->
            contentEdits = contentEdits.filterNot { it.pageId == page.id && it is PdfScanEdit } + change
            showScanEdit = false
            message = "扫描页已更新，可继续编辑或保存 PDF"
        }
    }
    if (showReplaceImage && pdfUri != null && edits.isNotEmpty()) {
        val page = edits[selectedPage.coerceIn(edits.indices)]
        PdfReplaceImageDialog(pdfUri!!, page, session.current.forPage(page),
            onDismiss = { showReplaceImage = false }) { changes ->
            contentEdits = contentEdits.filterNot { it is PdfImageReplacement && it.pageId == page.id } + changes
            showReplaceImage = false
        }
    }
    if (showMarkup && pdfUri != null && edits.isNotEmpty()) {
        val page = edits[selectedPage.coerceIn(edits.indices)]
        PdfMarkupDialog(pdfUri!!, page, session.current.forPage(page),
            onDismiss = { showMarkup = false }) { marks ->
            contentEdits = contentEdits.filterNot { it is PdfAnnotationEdit && it.pageSourceIndex == page.sourceIndex && (it.pageId == page.id || it.pageId == null) } + marks
            showMarkup = false
        }
    }
    if (showNativeText && pdfUri != null && edits.isNotEmpty()) {
        val page = edits[selectedPage]
        if (session.current.forPage(page).any { it is PdfScanEdit }) {
            LaunchedEffect(page.id) { showNativeText = false; showScanEdit = true }
        } else NativeTextDialog(pdfUri!!, page, session.current.forPage(page),
            onDismiss = { showNativeText = false }, onScan = { showNativeText = false; showScanEdit = true }, onApply = { changes ->
                contentEdits = contentEdits.filterNot { it is PdfNativeTextEdit && it.pageId == page.id } + changes
                showNativeText = false
                if (changes.isNotEmpty()) message = "原文修改已应用，点击顶部保存写入 PDF"
            })
    }
    if (showRemoveWatermark && pdfUri != null && edits.isNotEmpty()) {
        val page = edits[selectedPage.coerceIn(edits.indices)]
        WatermarkRemovalDialog(pdfUri!!, page, edits, session.current.forPage(page),
            onDismiss = { showRemoveWatermark = false }, onApply = { removals, removeAdded ->
                contentEdits = contentEdits.filterNot { it.pageSourceIndex == page.sourceIndex && (it.pageId == null || it.pageId == page.id) &&
                    (it is PdfObjectRemovalEdit || (removeAdded && it is PdfWatermarkEdit)) }.let { remaining ->
                    (remaining + removals).distinct()
                }
                showRemoveWatermark = false
            })
    }
    if (showWatermarkDialog) {
        WatermarkDialog(edits.size, selectedPage, onDismiss = { showWatermarkDialog = false }) { text, opacity, angle, fontSize, indices, tiled, color, position, watermarkImage, watermarkWidth ->
            contentEdits = contentEdits + indices.map { index ->
                val page = edits[index]
                PdfWatermarkEdit(page.sourceIndex, text, fontSize = fontSize, rotation = angle, opacity = opacity, pageId = page.id, colorArgb = color, tiled = tiled, position = position, image = watermarkImage, imageWidth = watermarkWidth)
            }
            message = "水印已加入所选页面，保存后写入 PDF"
            showWatermarkDialog = false
        }
    }

    fun saveDocument(selection: Boolean = false, then: ReaderTool? = null) {
        afterSave = then
        exportSelection = selection
        val base = documentName?.substringBeforeLast('.') ?: "PDF-OCA"
        savePdf.launch(if (selection) "$base-第${selectedPage + 1}页.pdf" else "$base-编辑.pdf")
    }

    fun openTools(group: ReaderGroup?) {
        toolGroup = group
        showTools = true
    }

    fun performTool(tool: ReaderTool) {
        showTools = false
        val uri = pdfUri ?: return
        when (tool) {
            ReaderTool.EditMenu -> openTools(ReaderGroup.Edit)
            ReaderTool.Organize -> showOrganizer = true
            ReaderTool.Order -> showOrder = true
            ReaderTool.Split -> showSplit = true
            ReaderTool.Rotate -> changePages { session.rotateById(selectedPageId) }
            ReaderTool.Duplicate -> changePages { session.duplicateSelected(setOf(selectedPageId)) }
            ReaderTool.Extract -> saveDocument(selection = true)
            ReaderTool.Save -> saveDocument()
            ReaderTool.Ocr -> showOcrChoice = true
            ReaderTool.Text -> { textInput = ""; showTextDialog = true }
            ReaderTool.Image -> imagePicker.launch(arrayOf("image/*"))
            ReaderTool.Signature -> showSignature = true
            ReaderTool.Replace -> showReplaceImage = true
            ReaderTool.Scan -> showScanEdit = true
            ReaderTool.Move -> showMoveContent = true
            ReaderTool.Markup -> showMarkup = true
            ReaderTool.NativeText -> showNativeText = true
            ReaderTool.RemoveMark -> showRemoveWatermark = true
            ReaderTool.Style -> {
                selectedContentIndex = 0
                if (revision.forPage(edits[selectedPage]).none { it.canDrag() || it is PdfWatermarkEdit }) {
                    message = "当前页面还没有添加可编辑的文字或图片"
                } else showContentDialog = true
            }
            ReaderTool.Watermark -> showWatermarkDialog = true
            ReaderTool.Search -> showSearch = true
            ReaderTool.Reflow -> showReflow = true
            ReaderTool.Focus -> focused = true
            ReaderTool.Layout -> showLayout = true
            ReaderTool.Quality -> showQualityDialog = true
            ReaderTool.Jump -> { jumpInput = "${selectedPage + 1}"; showJump = true }
            else -> {
                val copy = savedCopy
                when {
                    session.isOriginal -> openFileTool(tool, uri, documentName ?: "当前 PDF")
                    !session.isDirty && copy != null -> openFileTool(tool, copy.uri, copy.name)
                    else -> chooseSource = tool
                }
            }
        }
    }

    chooseSource?.let { tool ->
        AlertDialog(onDismissRequest = { chooseSource = null }, title = { Text(tool.label) },
            text = { Text("当前修改尚未保存。另存后将用新副本继续处理，也可以只处理原文件并保留本次编辑。") },
            confirmButton = { TextButton(onClick = {
                chooseSource = null
                saveDocument(then = tool)
            }) { Text("另存并继续") } },
            dismissButton = {
                TextButton(onClick = { chooseSource = null }) { Text("取消") }
                TextButton(onClick = {
                    chooseSource = null
                    openFileTool(tool, requireNotNull(pdfUri), documentName ?: "当前 PDF")
                }) { Text("使用原文件") }
            })
    }

    workspace?.let { request ->
        ReaderWorkspaceScreen(request, engine, renderer, onBack = { workspace = null }) { uri, page ->
            workspace = null
            if (uri == pdfUri && page != null) {
                val target = edits.indexOfFirst { it.sourceIndex == page }
                if (target >= 0) navigateTo(target) else message = "该书签指向的页面已从当前编辑中移除"
            } else requestOpen(uri, page)
        }
        return
    }

    if (showOrder) PageOrderDialog(pageCount, onDismiss = { showOrder = false }) { indices ->
        changePages { session.reorder(indices) }
        showOrder = false
    }

    if (showOrganizer && pdfUri != null && edits.isNotEmpty()) {
        PageOrganizerWorkspace(pdfUri!!, edits, selectedPageId, renderer,
            engine = engine, revision = session.current,
            onBack = { showOrganizer = false },
            onOrder = { indices -> changePages { session.reorder(indices) } },
            onDelete = { ids -> changePages { session.removeSelected(ids) } },
            onDuplicate = { ids -> changePages { session.duplicateSelected(ids) } },
            onRotate = { ids -> changePages { session.rotateSelected(ids) } },
            onMove = { id, delta -> changePages { session.moveById(id, delta) } },
            onSplit = { ids ->
                splitSelection = ids
                showOrganizer = false
                showSplit = true
            })
        return
    }

    if (showSplit && pdfUri != null && edits.isNotEmpty()) {
        PageSplitWorkspace(pdfUri!!, edits, selectedPageId, renderer, initialSelection = splitSelection ?: setOf(selectedPageId),
            onDismiss = { showSplit = false; splitSelection = null },
            onApply = { requests ->
                splitPlans = splitPlans + requests.associateBy { requireNotNull(it.pageId) }
                showSplit = false
                splitSelection = null
                message = "已应用到 ${requests.size} 页，点击保存导出"
            })
        return
    }

    if (showLayout) ReadingLayoutDialog(layout, { showLayout = false }) { mode ->
        if (mode != layout) {
            layout = mode
            readerPrefs.edit().putString("reading-layout", mode.name).apply()
            navigateTo(selectedPage)
        }
        showLayout = false
    }
    if (showTools) ReaderToolSheet(toolGroup, selectedPage + 1, shortcuts,
        onSaveShortcuts = { updated ->
            shortcuts = updated
            readerPrefs.edit().putString("shortcuts", updated.joinToString(",") { it.name }).apply()
            showTools = false
        }, onDismiss = { showTools = false }, onSelect = ::performTool)
    val rail = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 720
    val showDock = !focused && edits.isNotEmpty()
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            if (showDock && !rail) ReaderDock(false, shortcuts, ::performTool) { openTools(null) }
        },
        topBar = {
            if (!focused) TopAppBar(
                navigationIcon = {
                    IconButton(onClick = { requestExit() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
                    }
                },
                title = {
                    Column(Modifier.clickable(enabled = pageCount > 0, onClickLabel = "跳转页面") {
                        jumpInput = "${selectedPage + 1}"
                        showJump = true
                    }) {
                        Text(documentName ?: "PDF 阅读器", maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                        if (pageCount > 0) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("第 ${selectedPage + 1} 页 · 共 $pageCount 页", style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                                Icon(Icons.Default.ExpandMore, null, Modifier.size(16.dp))
                            }
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.White),
                actions = {
                    IconButton(enabled = edits.isNotEmpty(), onClick = { showSearch = true }) { Icon(Icons.Default.Search, "文档内搜索") }
                    FilledTonalIconButton(enabled = edits.isNotEmpty(), onClick = { saveDocument() },
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = if (hasUnsavedChanges) Coral else Sand,
                            contentColor = if (hasUnsavedChanges) Color.White else Ink)) {
                        Icon(Icons.Default.Save, "保存 PDF", Modifier.size(21.dp))
                    }
                    Box {
                        IconButton(onClick = { showMore = true }) { Icon(Icons.Default.MoreVert, "更多阅读选项") }
                        DropdownMenu(showMore, { showMore = false }) {
                            DropdownMenuItem(text = { Text("打开其他 PDF") }, onClick = {
                                showMore = false
                                openPdf.launch(arrayOf("application/pdf"))
                            })
                            DropdownMenuItem(text = { Text("跳转页面") }, enabled = edits.isNotEmpty(), onClick = { showMore = false; jumpInput = "${selectedPage + 1}"; showJump = true })
                            DropdownMenuItem(text = { Text("翻页方式") }, enabled = edits.isNotEmpty(), onClick = { showMore = false; showLayout = true })
                            DropdownMenuItem(text = { Text("专注阅读") }, enabled = edits.isNotEmpty(), onClick = { showMore = false; focused = true })
                            DropdownMenuItem(text = { Text("目录书签") }, enabled = edits.isNotEmpty(), onClick = { showMore = false; performTool(ReaderTool.Bookmarks) })
                            DropdownMenuItem(text = { Text("分享 PDF") }, enabled = edits.isNotEmpty(), onClick = { showMore = false; performTool(ReaderTool.Share) })
                            DropdownMenuItem(text = { Text("阅读清晰度") }, onClick = { showMore = false; showQualityDialog = true })
                            DropdownMenuItem(text = { Text("舒适阅读") }, enabled = edits.isNotEmpty(), onClick = { showMore = false; showReflow = true })
                            DropdownMenuItem(text = { Text("提取当前页") }, enabled = edits.isNotEmpty(), onClick = { showMore = false; saveDocument(selection = true) })
                        }
                    }
                }
            )
        }
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            Row(Modifier.fillMaxSize()) {
                if (showDock && rail) ReaderDock(true, shortcuts, ::performTool) { openTools(null) }
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    if (!focused && currentHit in hits.indices) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(searchQuery.trim(), Modifier.weight(1f).clickable { showSearch = true }.padding(8.dp),
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${currentHit + 1} / ${hits.size}", style = MaterialTheme.typography.labelMedium)
                            IconButton({ location = null; currentHit = Math.floorMod(currentHit - 1, hits.size); pendingJump = true }) {
                                Icon(Icons.Default.KeyboardArrowUp, "上一个匹配")
                            }
                            IconButton({ location = null; currentHit = (currentHit + 1) % hits.size; pendingJump = true }) {
                                Icon(Icons.Default.KeyboardArrowDown, "下一个匹配")
                            }
                            IconButton({ location = null; currentHit = -1; hits = emptyList(); pendingJump = false; location = null }) {
                                Icon(Icons.Default.Close, "清除搜索高亮")
                            }
                        }
                    }
                    if (!focused && (session.canUndo || session.canRedo)) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(if (hasUnsavedChanges) "更改待保存" else "已保存", Modifier.weight(1f),
                                style = MaterialTheme.typography.labelMedium, color = MutedInk)
                            IconButton(enabled = session.canUndo, onClick = { changePages(session::undo) }) {
                                Icon(Icons.AutoMirrored.Filled.Undo, "撤销编辑")
                            }
                            IconButton(enabled = session.canRedo, onClick = { changePages(session::redo) }) {
                                Icon(Icons.AutoMirrored.Filled.Redo, "重做编辑")
                            }
                        }
                    }
                    if (pdfUri != null && edits.isNotEmpty()) {

                        val pageContent: @Composable (Int, (Float) -> Unit) -> Unit = { index, scroll ->
                            val edit = edits[index]
                            ReaderPage(renderer, engine, pdfUri!!, edit, index + 1, renderQuality.toInt(),
                                (styleDraft ?: contentEdits).filter { it.belongsTo(edit) },
                                splitPlans[edit.id], location?.takeIf { it.page == index }, pendingJump,
                                focused, pageCount, layout.columns, ::navigateTo) { target, y ->
                                if (pendingJump && target === location) {
                                    scroll(y)
                                    pendingJump = false
                                }
                            }
                        }
                        if (layout != ReadingLayout.SCROLL) {
                            key(pdfUri, layout, edits) {
                                HorizontalReader(layout, edits, selectedPage, focused, ::navigateTo,
                                    Modifier.fillMaxWidth().weight(1f), pageContent)
                            }
                        } else {
                            // Keep the list position driven by the user's scroll. Scrolling
                            // updates selectedPage below; scrolling back in response to every
                            // selectedPage update creates a feedback loop and visible jank.
                            LaunchedEffect(readerState, edits) {
                                // A layout pass can move the first item while previews load or
                                // the final page is aligned to the bottom. Keep explicit jumps.
                                snapshotFlow {
                                    if (!readerState.isScrollInProgress) return@snapshotFlow null
                                    val layout = readerState.layoutInfo
                                    layout.visibleItemsInfo.maxByOrNull { item ->
                                        minOf(item.offset + item.size, layout.viewportEndOffset) -
                                            maxOf(item.offset, layout.viewportStartOffset)
                                    }?.index
                                }.collect { index ->
                                    if (index != null && index in edits.indices) selectedPage = index
                                }
                            }
                            LazyColumn(
                                modifier = Modifier.fillMaxWidth().weight(1f).background(Sand),
                                state = readerState,
                                contentPadding = PaddingValues(horizontal = if (focused) 0.dp else 8.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                items(edits.size, key = { edits[it].id }) { index ->
                                    pageContent(index) { y ->
                                        val offset = (y - readerState.layoutInfo.viewportSize.height * .38f).toInt().coerceAtLeast(0)
                                        readerState.requestScrollToItem(index, offset)
                                    }
                                }
                            }
                        }
                    } else {
                        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                            when {
                                busy -> CircularProgressIndicator()
                                renderError != null -> Text(renderError!!, modifier = Modifier.padding(24.dp), color = MaterialTheme.colorScheme.error)
                                else -> Text("打开一个 PDF 开始阅读")
                            }
                        }
                    }
                    if (edits.isEmpty() && !busy) {
                        Button(onClick = { openPdf.launch(arrayOf("application/pdf")) },
                            modifier = Modifier.align(Alignment.CenterHorizontally).navigationBarsPadding().padding(16.dp)) {
                            Text("选择 PDF")
                        }
                    }
                }
            }
            if (focused) {
                FilledIconButton(onClick = { focused = false },
                    modifier = Modifier.align(Alignment.TopEnd).padding(8.dp),
                    colors = IconButtonDefaults.filledIconButtonColors(containerColor = Ink.copy(alpha = .78f))) {
                    Icon(Icons.Default.FullscreenExit, "退出专注阅读")
                }
            }

            if (busy) {
                androidx.compose.ui.window.Dialog(onDismissRequest = {},
                    properties = androidx.compose.ui.window.DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false)) {
                    Surface(shape = MaterialTheme.shapes.large) {
                        Column(Modifier.padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            CircularProgressIndicator()
                            Text("正在处理 PDF…")
                        }
                    }
                }
            }
            message?.let {
                LaunchedEffect(it) { kotlinx.coroutines.delay(1800); message = null }
                Surface(Modifier.align(Alignment.TopCenter).padding(top = 8.dp),
                    shape = MaterialTheme.shapes.extraLarge,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = .86f)) {
                    Text(it, color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun ReaderPage(renderer: PdfRendererService, engine: PdfPageEngine, uri: Uri, page: PageEdit,
    displayNumber: Int, quality: Int, content: List<PdfContentEdit>, split: PageSplitRequest?,
    highlight: SearchLocation?, pendingJump: Boolean, focused: Boolean, pageCount: Int, columns: Int,
    navigateTo: (Int) -> Unit, onLocate: (SearchLocation, Float) -> Unit) {
    val context = LocalContext.current
    var bitmaps by remember(uri, page.id) { mutableStateOf<List<Bitmap>>(emptyList()) }
    var error by remember(uri, page.id) { mutableStateOf<String?>(null) }
    var refreshing by remember { mutableStateOf(false) }
    LaunchedEffect(uri, page, quality, content, split) {
        refreshing = true; error = null
        try {
            kotlinx.coroutines.delay(180)
            bitmaps = if (content.isEmpty() && split == null) listOf(renderer.renderPage(uri, page.sourceIndex, quality, page.rotation))
                else renderLivePdfPage(context, engine, uri, page, content, split, quality)
        } catch (e: CancellationException) { throw e
        } catch (e: Exception) { error = e.message ?: "预览更新失败"
        } finally { refreshing = false }
    }
    Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surface, shadowElevation = 1.dp, shape = MaterialTheme.shapes.small) {
        Column(Modifier.fillMaxWidth().padding(if (focused) 0.dp else 3.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (refreshing) LinearProgressIndicator(Modifier.fillMaxWidth())
            bitmaps.forEachIndexed { index, bitmap ->
                val match = highlight?.takeIf { it.part == index }
                key(uri, page.id, index, match, pendingJump) {
                    var zoom by remember { mutableFloatStateOf(1f) }
                    var pan by remember { mutableStateOf(Offset.Zero) }
                    var viewport by remember { mutableStateOf(IntSize.Zero) }
                    fun bounded(offset: Offset): Offset {
                        val dx = viewport.width * (zoom - 1f) / 2
                        val dy = viewport.height * (zoom - 1f) / 2
                        return Offset(offset.x.coerceIn(-dx, dx), offset.y.coerceIn(-dy, dy))
                    }
                    val transform = rememberTransformableState { scale, offset, _ ->
                        zoom = (zoom * scale).coerceIn(1f, 5f)
                        pan = bounded(pan + offset)
                    }
                    Box(Modifier.fillMaxWidth().clipToBounds().onGloballyPositioned { coords ->
                        if (match != null && pendingJump && !refreshing) {
                            val rect = match.bounds.first()
                            onLocate(match, coords.positionInParent().y + coords.size.height * (rect.top + rect.bottom) * .5f)
                        }
                    }) {
                        Box(Modifier.fillMaxWidth().aspectRatio(bitmap.width.toFloat() / bitmap.height)
                            .onSizeChanged { viewport = it; pan = bounded(pan) }
                            .pointerInput(uri, page.id, displayNumber, columns) {
                                detectTapGestures(onTap = {
                                    if (columns == 2) navigateTo(displayNumber - 1)
                                }, onDoubleTap = { tap ->
                                    if (columns == 2) navigateTo(displayNumber - 1)
                                    zoom = if (zoom > 1f) 1f else 2f
                                    pan = if (zoom == 1f) Offset.Zero
                                        else bounded(Offset(size.width - tap.x * 2, size.height - tap.y * 2))
                                })
                            }
                            .transformable(transform, canPan = { zoom > 1f })
                            .graphicsLayer { scaleX = zoom; scaleY = zoom; translationX = pan.x; translationY = pan.y }) {
                            Image(bitmap.asImageBitmap(), "第 $displayNumber 页预览 ${index + 1}",
                                Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
                            if (match != null) Canvas(Modifier.matchParentSize().semantics {
                                contentDescription = "已高亮第 ${displayNumber} 页匹配文字"
                            }) {
                                for (rect in match.bounds) {
                                    val left = rect.left * size.width
                                    val width = (rect.right - rect.left) * size.width
                                    drawRect(Color(0x88FFCB26), Offset(left, rect.top * size.height - 1.dp.toPx()),
                                        androidx.compose.ui.geometry.Size(width, (rect.bottom - rect.top) * size.height + 2.dp.toPx()))
                                    drawLine(Color(0xFFD26900), Offset(left, rect.bottom * size.height),
                                        Offset(left + width, rect.bottom * size.height), 1.dp.toPx())
                                }
                            }
                        }
                        if (zoom > 1f) TextButton(onClick = { zoom = 1f; pan = Offset.Zero }) { Text("恢复缩放") }
                    }
                }
                if (bitmaps.size > 1) Text("分割区域 ${index + 1} / ${bitmaps.size}", style = MaterialTheme.typography.labelSmall)
            }
            error?.let { Text("预览未更新：$it", Modifier.padding(12.dp), color = MaterialTheme.colorScheme.error) }
            if (bitmaps.isEmpty() && error == null) Box(Modifier.fillMaxWidth().aspectRatio(.707f), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            if (!focused) Row(verticalAlignment = Alignment.CenterVertically) {
                val first = (displayNumber - 1) / columns * columns
                IconButton(enabled = first > 0, onClick = { navigateTo(first - columns) }) {
                    Icon(Icons.Default.ChevronLeft, "上一页")
                }
                Text(if (columns == 2) "$displayNumber" else "$displayNumber / $pageCount" +
                    if (content.isNotEmpty() || split != null) " · 编辑预览" else "",
                    Modifier.padding(horizontal = 6.dp).clickable { navigateTo(displayNumber - 1) }, style = MaterialTheme.typography.labelMedium, color = MutedInk)
                IconButton(enabled = first + columns < pageCount, onClick = { navigateTo(first + columns) }) {
                    Icon(Icons.Default.ChevronRight, "下一页")
                }
            }
        }
    }
}
