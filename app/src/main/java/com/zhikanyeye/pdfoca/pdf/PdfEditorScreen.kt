@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.zhikanyeye.pdfoca.pdf

import android.graphics.Bitmap
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.clickable
import androidx.compose.ui.text.style.TextOverflow
import com.zhikanyeye.pdfoca.ui.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.CancellationException
import kotlin.math.abs

@Composable
fun PdfEditorScreen(
    renderer: PdfRendererService,
    engine: PdfPageEngine,
    initialUri: Uri? = null,
    initialTool: String = "read",
    onBack: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val readerState = rememberLazyListState()
    var showOcrChoice by remember { mutableStateOf(false) }
    var ocrPages by remember { mutableStateOf<List<PageEdit>>(emptyList()) }
    var showJump by remember { mutableStateOf(false) }
    var jumpInput by remember { mutableStateOf("") }
    var exportSelection by remember { mutableStateOf(false) }
    var splitPlans by remember { mutableStateOf<Map<Long, PageSplitRequest>>(emptyMap()) }
    var pdfUri by remember { mutableStateOf<Uri?>(null) }
    var documentName by remember { mutableStateOf<String?>(null) }
    var pageCount by remember { mutableIntStateOf(0) }
    var selectedPage by remember { mutableIntStateOf(0) }
    var selectedPageId by remember { mutableLongStateOf(0L) }
    var selectedPages by remember { mutableStateOf(setOf<Long>()) }
    var pageEdits by remember { mutableStateOf<PdfPageEdits?>(null) }
    var busy by remember { mutableStateOf(false) }
    var contentEdits by remember { mutableStateOf<List<PdfContentEdit>>(emptyList()) }
    var showTextDialog by remember { mutableStateOf(false) }
    var showWatermarkDialog by remember { mutableStateOf(false) }
    var showContentDialog by remember { mutableStateOf(false) }
    var selectedContentIndex by remember { mutableIntStateOf(0) }
    var textInput by remember { mutableStateOf("") }
    var watermarkInput by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var renderError by remember { mutableStateOf<String?>(null) }
    var showTools by remember { mutableStateOf(false) }
    var showPageTools by remember { mutableStateOf(false) }
    var showQualityDialog by remember { mutableStateOf(false) }
    var renderQuality by remember { mutableFloatStateOf(1800f) }
    var showOrganizer by remember { mutableStateOf(false) }
    var showMore by remember { mutableStateOf(false) }
    var launchInitialImage by remember { mutableStateOf(false) }
    var showSplit by remember { mutableStateOf(false) }

    val edits = pageEdits?.snapshot().orEmpty()
    var savedPages by remember { mutableStateOf<List<PageEdit>>(emptyList()) }
    var savedContent by remember { mutableStateOf<List<PdfContentEdit>>(emptyList()) }
    var savedSplits by remember { mutableStateOf<Map<Long, PageSplitRequest>>(emptyMap()) }
    var showExitDialog by remember { mutableStateOf(false) }
    var pendingDocument by remember { mutableStateOf<Uri?>(null) }
    var exportedDocument by remember { mutableStateOf<Uri?>(null) }
    val hasUnsavedChanges = edits != savedPages || contentEdits != savedContent || splitPlans != savedSplits

    var loadJob by remember { mutableStateOf<Job?>(null) }

    fun loadPdf(uri: Uri, activateInitialTool: Boolean = false) {
        loadJob?.cancel()
        pageEdits = null
        pageCount = 0
        contentEdits = emptyList()
        splitPlans = emptyMap()
        pdfUri = uri
        documentName = "PDF 文档"
        savedPages = emptyList()
        savedContent = emptyList()
        savedSplits = emptyMap()
        renderError = null
        selectedPage = 0
        selectedPageId = 0L
        selectedPages = emptySet()
        loadJob = scope.launch {
            busy = true
            documentName = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                        ?.use { cursor ->
                            if (cursor.moveToFirst()) cursor.getString(0) else null
                        }
                }.getOrNull()?.takeIf { it.isNotBlank() }
                    ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
                    ?: "PDF 文档"
            }
            withContext(Dispatchers.IO) { renderer.close() }
            runCatching { renderer.pageCount(uri) }
                .onSuccess {
                    pageCount = it
                    pageEdits = PdfPageEdits(it)
                    savedPages = pageEdits!!.snapshot()
                    selectedPages = if (it > 0) setOf(0L) else emptySet()
                    readerState.scrollToItem(0)
                    showSplit = activateInitialTool && initialTool == "split"
                    showOcrChoice = activateInitialTool && initialTool == "ocr"
                    showOrganizer = activateInitialTool && initialTool == "pages"
                    showTextDialog = activateInitialTool && initialTool == "text"
                    showWatermarkDialog = activateInitialTool && initialTool == "watermark"
                    launchInitialImage = activateInitialTool && initialTool == "image"
                    message = "已打开 PDF，共 $it 页"
                }
                .onFailure {
                    if (it is CancellationException) throw it
                    renderError = "打开 PDF 失败：${it.message ?: it.javaClass.simpleName}"
                    message = renderError
                }
            busy = false
        }
    }

    fun requestExit() {
        if (busy) { message = "正在处理文件，请稍候"; return }
        pendingDocument = null
        if (hasUnsavedChanges) showExitDialog = true else onBack?.invoke()
    }

    fun requestOpen(uri: Uri) {
        if (hasUnsavedChanges) { pendingDocument = uri; showExitDialog = true }
        else loadPdf(uri)
    }

    BackHandler(enabled = !showSplit && !showOrganizer) { requestExit() }

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                runCatching {
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: error("无法读取图片")
                    }
                }.onSuccess { bytes ->
                    edits.getOrNull(selectedPage)?.let { page ->
                        contentEdits = contentEdits + PdfImageEdit(page.sourceIndex, bytes, .35f, .35f, .3f, .22f)
                        message = "图片已加入当前页面，保存后写入 PDF"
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
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            loadPdf(uri, activateInitialTool = true)
        }
    }

    val openPdf = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) requestOpen(uri)
    }

    val savePdf = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { outputUri ->
        val input = pdfUri ?: return@rememberLauncherForActivityResult
        if (outputUri != null) {
            scope.launch {
                busy = true
                val wasSelection = exportSelection
                val snapshotPages = edits.toList()
                val snapshotContent = contentEdits.toList()
                val snapshotSplits = splitPlans.toMap()
                runCatching {
                    val exportEdits = if (wasSelection) snapshotPages.filter { it.id in selectedPages } else snapshotPages
                    require(exportEdits.isNotEmpty()) { "请至少选择一页" }
                    val requests = exportEdits.mapNotNull { edit ->
                        snapshotSplits[edit.id]
                    }
                    val exportContentEdits = snapshotContent
                    withContext(Dispatchers.IO) {
                        val bytes = engine.export(
                            input = input,
                            edits = exportEdits,
                            splitRequests = requests,
                            contentEdits = exportContentEdits
                        )
                        context.contentResolver.openOutputStream(outputUri, "wt").use { out ->
                            requireNotNull(out) { "无法创建输出文件" }
                            out.write(bytes)
                        }
                    }
                }.onSuccess {
                    if (!wasSelection) {
                        savedPages = snapshotPages
                        savedContent = snapshotContent
                        savedSplits = snapshotSplits
                    }
                    exportedDocument = outputUri
                    message = "导出完成"
                }.onFailure {
                    if (it is CancellationException) throw it
                    message = it.message ?: "导出失败"
                }
                busy = false
            }
        }
    }

    fun selectPage(index: Int, id: Long) {
        selectedPage = index
        selectedPageId = id
        selectedPages = setOf(id)
    }

    fun moveSelected(delta: Int) {
        val newIndex = pageEdits?.moveById(selectedPageId, delta) ?: -1
        if (newIndex >= 0) selectedPage = newIndex
    }

    fun deleteSelected() {
        if (edits.isNotEmpty() && edits.all { it.id in selectedPages }) {
            message = "至少保留一页"
            return
        }
        pageEdits?.removeSelected(selectedPages)
        val remaining = pageEdits?.snapshot().orEmpty()
        pageCount = remaining.size
        if (remaining.isEmpty()) {
            selectedPage = 0
            selectedPageId = 0L
            selectedPages = emptySet()
        } else {
            selectedPage = selectedPage.coerceAtMost(remaining.lastIndex)
            selectedPageId = remaining[selectedPage].id
            selectedPages = setOf(selectedPageId)
        }
        message = "已删除选中页面"
    }

    fun navigateTo(index: Int) {
        val page = edits.getOrNull(index) ?: return
        selectPage(index, page.id)
        scope.launch { readerState.scrollToItem(index) }
    }

    if (showJump) AlertDialog(
        onDismissRequest = { showJump = false }, title = { Text("跳转页面") },
        text = { OutlinedTextField(jumpInput, { jumpInput = it }, label = { Text("页码 1–${edits.size}") }) },
        confirmButton = { TextButton(enabled = jumpInput.toIntOrNull()?.let { it in 1..edits.size } == true, onClick = {
            navigateTo(jumpInput.toInt() - 1); showJump = false
        }) { Text("跳转") } }, dismissButton = { TextButton(onClick = { showJump = false }) { Text("取消") } }
    )
    if (showOcrChoice) AlertDialog(
        onDismissRequest = { showOcrChoice = false }, title = { Text("识别范围") },
        text = { Text("识别中英文扫描文字。可编辑结果并导出 TXT，多页识别按当前页面顺序进行。") },
        confirmButton = { TextButton(enabled = edits.isNotEmpty(), onClick = { ocrPages = edits; showOcrChoice = false }) { Text("全部页面") } },
        dismissButton = { TextButton(enabled = edits.isNotEmpty(), onClick = { ocrPages = listOf(edits[selectedPage]); showOcrChoice = false }) { Text("当前页面") } }
    )
    if (ocrPages.isNotEmpty() && pdfUri != null) {
        OcrEditorDialog(pdfUri!!, ocrPages, renderer) { ocrPages = emptyList() }
    }

    if (showExitDialog) AlertDialog(
        onDismissRequest = { showExitDialog = false }, title = { Text("有尚未保存的编辑") },
        text = { Text("返回继续编辑，可通过工具面板保存。放弃后，本次未保存的页面与内容修改将丢失。") },
        confirmButton = { TextButton(onClick = { showExitDialog = false }) { Text("继续编辑") } },
        dismissButton = { TextButton(onClick = {
            showExitDialog = false
            val destination = pendingDocument
            pendingDocument = null
            if (destination == null) onBack?.invoke() else loadPdf(destination)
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
                        contentEdits = contentEdits + PdfTextEdit(page.sourceIndex, textInput, .12f, .18f)
                        message = "文字已加入当前页面，保存后写入 PDF"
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
        val currentPageIndex = edits.getOrNull(selectedPage)?.sourceIndex
        val pageContent = contentEdits.withIndex().filter { it.value.pageSourceIndex == currentPageIndex }
        val selectedEntry = pageContent.getOrNull(selectedContentIndex)
        AlertDialog(
            onDismissRequest = { showContentDialog = false },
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
                                    onValueChange = { value -> contentEdits = contentEdits.toMutableList().also { it[selectedEntry.index] = item.copy(text = value) } },
                                    label = { Text("文字内容") },
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Text("字号：${item.fontSize.toInt()}")
                                Slider(
                                    value = item.fontSize,
                                    onValueChange = { v -> contentEdits = contentEdits.toMutableList().also { it[selectedEntry.index] = item.copy(fontSize = v) } },
                                    valueRange = 8f..48f
                                )
                                Text("水平位置：${(item.x * 100).toInt()}%")
                                Slider(
                                    value = item.x,
                                    onValueChange = { v -> contentEdits = contentEdits.toMutableList().also { it[selectedEntry.index] = item.copy(x = v.coerceIn(0f, 1f - item.width)) } },
                                    valueRange = 0f..(1f - item.width).coerceAtLeast(0f)
                                )
                                Text("垂直位置：${(item.y * 100).toInt()}%")
                                Slider(
                                    value = item.y,
                                    onValueChange = { v -> contentEdits = contentEdits.toMutableList().also { it[selectedEntry.index] = item.copy(y = v.coerceIn(0f, .98f)) } },
                                    valueRange = 0f.. .98f
                                )
                            }
                            is PdfImageEdit -> {
                                Text("图片大小：${(item.width * 100).toInt()}% × ${(item.height * 100).toInt()}%")
                                Slider(
                                    value = item.width,
                                    onValueChange = { v -> contentEdits = contentEdits.toMutableList().also { it[selectedEntry.index] = item.copy(width = v, x = item.x.coerceIn(0f, 1f-v)) } },
                                    valueRange = .1f.. .8f
                                )
                                Slider(
                                    value = item.height,
                                    onValueChange = { v -> contentEdits = contentEdits.toMutableList().also { it[selectedEntry.index] = item.copy(height = v, y = item.y.coerceIn(0f, 1f-v)) } },
                                    valueRange = .1f.. .8f
                                )
                                Text("水平位置：${(item.x * 100).toInt()}%")
                                Slider(
                                    value = item.x,
                                    onValueChange = { v -> contentEdits = contentEdits.toMutableList().also { it[selectedEntry.index] = item.copy(x = v.coerceIn(0f, 1f-item.width)) } },
                                    valueRange = 0f..(1f-item.width).coerceAtLeast(0f)
                                )
                                Text("垂直位置：${(item.y * 100).toInt()}%")
                                Slider(
                                    value = item.y,
                                    onValueChange = { v -> contentEdits = contentEdits.toMutableList().also { it[selectedEntry.index] = item.copy(y = v.coerceIn(0f, 1f-item.height)) } },
                                    valueRange = 0f..(1f-item.height).coerceAtLeast(0f)
                                )
                            }
                            else -> Text("此对象暂不支持直接调整。")
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showContentDialog = false }) { Text("完成") } },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        if (selectedEntry != null) {
                            contentEdits = contentEdits.filterIndexed { index, _ -> index != selectedEntry.index }
                            selectedContentIndex = (selectedContentIndex - 1).coerceAtLeast(0)
                        }
                    }, enabled = selectedEntry != null) { Text("删除对象") }
                    TextButton(onClick = { showContentDialog = false }) { Text("关闭") }
                }
            }
        )
    }

    if (showWatermarkDialog) {
        AlertDialog(
            onDismissRequest = { showWatermarkDialog = false },
            title = { Text("添加水印") },
            text = { OutlinedTextField(value = watermarkInput, onValueChange = { watermarkInput = it }, label = { Text("水印文字") }, modifier = Modifier.fillMaxWidth()) },
            confirmButton = {
                TextButton(enabled = watermarkInput.isNotBlank(), onClick = {
                    edits.getOrNull(selectedPage)?.let { page ->
                        contentEdits = contentEdits + PdfWatermarkEdit(page.sourceIndex, watermarkInput)
                        message = "水印已加入当前页面，保存后写入 PDF"
                    }
                    showWatermarkDialog = false
                }) { Text("添加") }
            },
            dismissButton = { TextButton(onClick = { showWatermarkDialog = false }) { Text("取消") } }
        )
    }

    if (showOrganizer && pdfUri != null && edits.isNotEmpty()) {
        PageOrganizerWorkspace(pdfUri!!, edits, selectedPageId, renderer,
            onBack = { showOrganizer = false },
            onDelete = { ids -> selectedPages = ids; deleteSelected() },
            onDuplicate = { ids -> pageEdits?.duplicateSelected(ids); pageCount = pageEdits?.snapshot()?.size ?: 0 },
            onRotate = { ids -> ids.forEach { pageEdits?.rotateById(it) } },
            onMove = { id, delta -> pageEdits?.moveById(id, delta) },
            onSplit = { ids -> selectedPages = ids; showOrganizer = false; showSplit = true })
        return
    }

    if (showSplit && pdfUri != null && edits.isNotEmpty()) {
        PageSplitWorkspace(pdfUri!!, edits, selectedPageId, renderer, initialSelection = selectedPages,
            onDismiss = { showSplit = false },
            onApply = { requests ->
                splitPlans = splitPlans + requests.associateBy { requireNotNull(it.pageId) }
                showSplit = false
                message = "已应用到 ${requests.size} 页，点击保存导出"
            })
        return
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = { requestExit() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
                    }
                },
                title = {
                    Column {
                        Text(documentName ?: "PDF 阅读器", maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                        if (pageCount > 0) {
                            Text("第 ${selectedPage + 1} 页 · 共 $pageCount 页", style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Paper),
                actions = {
                    IconButton(enabled = edits.isNotEmpty(), onClick = { exportSelection = false; savePdf.launch("PDF-OCA-edited.pdf") }) { Icon(Icons.Default.Save, "保存 PDF") }
                    Box {
                        IconButton(onClick = { showMore = true }) { Icon(Icons.Default.MoreVert, "更多阅读选项") }
                        DropdownMenu(showMore, { showMore = false }) {
                            DropdownMenuItem(text = { Text("跳转页面") }, enabled = edits.isNotEmpty(), onClick = { showMore = false; jumpInput = "${selectedPage + 1}"; showJump = true })
                            DropdownMenuItem(text = { Text("阅读清晰度") }, onClick = { showMore = false; showQualityDialog = true })
                            DropdownMenuItem(text = { Text("提取当前页") }, enabled = edits.isNotEmpty(), onClick = { showMore = false; exportSelection = true; savePdf.launch("PDF-OCA-selected.pdf") })
                        }
                    }
                }
            )
        }
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            Column(Modifier.fillMaxSize()) {
                if (hasUnsavedChanges) {
                    Text("待保存 · 页面、裁剪或内容已有更改",
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp), style = MaterialTheme.typography.labelMedium)
                }
                if (pdfUri != null && edits.isNotEmpty()) {

                    // Keep the list position driven by the user's scroll. Scrolling
                    // updates selectedPage below; scrolling back in response to every
                    // selectedPage update creates a feedback loop and visible jank.
                    LaunchedEffect(readerState, showPageTools, edits) {
                        if (!showPageTools) {
                            snapshotFlow { readerState.firstVisibleItemIndex }
                                .distinctUntilChanged()
                                .collect { visibleIndex ->
                                    if (visibleIndex in edits.indices) {
                                        selectedPage = visibleIndex
                                        selectedPageId = edits[visibleIndex].id
                                        selectedPages = setOf(selectedPageId)
                                    }
                                }
                        }
                    }
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().weight(1f).background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .24f)),
                        state = readerState,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(edits.size, key = { edits[it].id }) { index ->
                            val edit = edits[index]
                            ReaderPage(renderer, pdfUri!!, edit.sourceIndex, edit.rotation, index + 1, renderQuality.toInt())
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
                if (showPageTools) Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surface, tonalElevation = 2.dp) {
                    LazyRow(Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(edits, key = { it.id }) { edit ->
                            val index = edits.indexOfFirst { it.id == edit.id }
                            PageThumbnail(renderer, pdfUri ?: return@items, edit.sourceIndex, edit.rotation, index,
                                index == selectedPage, edit.id in selectedPages,
                                { navigateTo(index) },
                                { delta ->
                                    val n = pageEdits?.moveById(edit.id, delta) ?: -1
                                    if (n >= 0) { selectedPage = n; selectedPageId = edit.id }
                                })
                        }
                    }
                }
                Surface(Modifier.fillMaxWidth(), color = Color.White) {
                    Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 4.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(enabled = selectedPage > 0, onClick = { navigateTo(selectedPage - 1) }) { Icon(Icons.Default.ChevronLeft, "上一页") }
                        ReaderAction("页面", Icons.Default.ViewModule, Modifier.weight(1f)) { showOrganizer = true }
                        ReaderAction("识别", Icons.Default.DocumentScanner, Modifier.weight(1f)) { showOcrChoice = true }
                        ReaderAction("分割", Icons.Default.ContentCut, Modifier.weight(1f)) { showTools = false; showSplit = true }
                        ReaderAction("编辑", Icons.Default.Edit, Modifier.weight(1f)) { showTools = !showTools }
                        IconButton(enabled = selectedPage < pageCount - 1, onClick = { navigateTo(selectedPage + 1) }) { Icon(Icons.Default.ChevronRight, "下一页") }
                    }
                }
            }


            AnimatedVisibility(showTools, Modifier.align(Alignment.BottomCenter),
                enter = slideInVertically { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut()) {
                ToolPanel(Modifier, { showTools = false },
                    { showTools = false; exportSelection = false; savePdf.launch("PDF-OCA-edited.pdf") },
                    { action ->
                        when (action) {
                            "ocr" -> { showTools = false; showOcrChoice = true }
                            "extract" -> { showTools = false; exportSelection = true; savePdf.launch("PDF-OCA-selected.pdf") }
                            "text" -> { textInput = ""; showTextDialog = true }
                            "image" -> imagePicker.launch(arrayOf("image/*"))
                            "adjust" -> {
                                selectedContentIndex = 0
                                if (contentEdits.none { it.pageSourceIndex == edits.getOrNull(selectedPage)?.sourceIndex }) {
                                    message = "当前页面还没有添加可编辑的文字或图片"
                                } else showContentDialog = true
                            }
                            "watermark" -> { watermarkInput = ""; showWatermarkDialog = true }
                            else -> message = action
                        }
                    },
                    { showTools = false; showPageTools = false; showSplit = true })
            }

            AnimatedVisibility(showPageTools, Modifier.align(Alignment.BottomCenter),
                enter = slideInVertically { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut()) {
                PageToolsPanel(Modifier, { showPageTools = false },
                    { deleteSelected(); showPageTools = false },
                    { pageEdits?.duplicateSelected(selectedPages); pageCount = pageEdits?.snapshot()?.size ?: 0; showPageTools = false },
                    { selectedPages.forEach { pageEdits?.rotateById(it) }; showPageTools = false },
                    { moveSelected(-1); showPageTools = false },
                    { moveSelected(1); showPageTools = false },
                    { showPageTools = false; showTools = false; showSplit = true })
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
private fun ToolPanel(
    modifier: Modifier,
    onDismiss: () -> Unit,
    onSave: () -> Unit,
    onAction: (String) -> Unit,
    onOpenSplit: () -> Unit
) {
    Surface(modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge, tonalElevation = 8.dp, shadowElevation = 8.dp) {
        Column(Modifier.padding(16.dp)) {
            PanelHeader("编辑工具", onDismiss)
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ToolAction("OCR 识别", Icons.Default.DocumentScanner) { onAction("ocr") }
                ToolAction("提取当前页", Icons.Default.FileCopy) { onAction("extract") }
                ToolAction("添加文字", Icons.Default.Edit) { onAction("text") }
                ToolAction("插入图片", Icons.Default.Image) { onAction("image") }
                ToolAction("调整内容", Icons.Default.Tune) { onAction("adjust") }
                ToolAction("水印", Icons.Default.WaterDrop) { onAction("watermark") }
                ToolAction("保存", Icons.Default.Save) { onSave() }
                ToolAction("分割", Icons.Default.ContentCut) { onOpenSplit() }
            }
        }
    }
}

@Composable
private fun PageToolsPanel(
    modifier: Modifier,
    onDismiss: () -> Unit,
    onDelete: () -> Unit,
    onDuplicate: () -> Unit,
    onRotate: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onSplit: () -> Unit
) {
    Surface(modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge, tonalElevation = 8.dp, shadowElevation = 8.dp) {
        Column(Modifier.padding(16.dp)) {
            PanelHeader("页面管理", onDismiss)
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ToolAction("删除", Icons.Default.Delete, onDelete)
                ToolAction("复制", Icons.Default.ContentCopy, onDuplicate)
                ToolAction("旋转", Icons.Default.RotateRight, onRotate)
                ToolAction("上移", Icons.Default.ArrowUpward, onMoveUp)
                ToolAction("下移", Icons.Default.ArrowDownward, onMoveDown)
                ToolAction("分割", Icons.Default.ContentCut, onSplit)
            }
        }
    }
}

@Composable
private fun PanelHeader(title: String, onDismiss: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.weight(1f))
        IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, "关闭") }
    }
    Spacer(Modifier.height(8.dp))
}

@Composable
private fun ToolAction(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        FilledTonalIconButton(onClick = onClick, modifier = Modifier.size(52.dp)) { Icon(icon, contentDescription = label) }
        Spacer(Modifier.height(4.dp))
        Text(label, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun MoreAction(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    TextButton(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Icon(icon, null); Spacer(Modifier.width(12.dp)); Text(label, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun ReaderPage(renderer: PdfRendererService, uri: Uri, pageIndex: Int, rotation: Int, displayNumber: Int, quality: Int) {
    var zoom by remember(uri, pageIndex, rotation) { mutableFloatStateOf(1f) }
    var pan by remember(uri, pageIndex, rotation) { mutableStateOf(Offset.Zero) }
    val transform = rememberTransformableState { scale, offset, _ ->
        zoom = (zoom * scale).coerceIn(1f, 5f)
        pan = if (zoom == 1f) Offset.Zero else pan + offset
    }
    var bitmap by remember(uri, pageIndex, rotation, quality) { mutableStateOf<Bitmap?>(null) }
    var error by remember(uri, pageIndex, rotation, quality) { mutableStateOf<String?>(null) }
    LaunchedEffect(uri, pageIndex, rotation, quality) {
        bitmap = null
        error = null
        runCatching { renderer.renderPage(uri, pageIndex, quality, rotation) }
            .onSuccess { bitmap = it }
            .onFailure { error = it.message ?: "页面渲染失败" }
    }
    Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surface, shadowElevation = 1.dp, shape = MaterialTheme.shapes.small) {
        Column(Modifier.fillMaxWidth().padding(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            when {
                bitmap != null -> Box(Modifier.fillMaxWidth().clipToBounds()) {
                    Image(bitmap!!.asImageBitmap(), contentDescription = "第 ${displayNumber} 页",
                        modifier = Modifier.fillMaxWidth()
                            .graphicsLayer { scaleX = zoom; scaleY = zoom; translationX = pan.x; translationY = pan.y }
                            .transformable(transform, canPan = { zoom > 1f }), contentScale = ContentScale.FillWidth)
                    if (zoom > 1f) TextButton(onClick = { zoom = 1f; pan = Offset.Zero }) { Text("恢复缩放") }
                }
                error != null -> Text("第 ${displayNumber} 页加载失败：$error", Modifier.padding(24.dp), color = MaterialTheme.colorScheme.error)
                else -> Box(Modifier.fillMaxWidth().height(180.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            }
            Text("$displayNumber", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
@Composable
private fun PageThumbnail(
    renderer: PdfRendererService,
    pdfUri: Uri,
    pageIndex: Int,
    rotation: Int,
    position: Int,
    selected: Boolean,
    marked: Boolean,
    onClick: () -> Unit,
    onMove: (Int) -> Unit
) {
    var bitmap by remember(pdfUri, pageIndex, rotation) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(pdfUri, pageIndex, rotation) {
        runCatching { renderer.renderPage(pdfUri, pageIndex, 300, rotation) }
            .onSuccess { bitmap = it }
    }

    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.width(92.dp).height(118.dp)
                .clip(MaterialTheme.shapes.small)
                .border(
                    if (selected) 2.dp else 1.dp,
                    if (selected) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.outline
                )
                .pointerInput(position) {
                    var accumulatedX = 0f
                    detectDragGesturesAfterLongPress(
                        onDragStart = { accumulatedX = 0f },
                        onDragCancel = { accumulatedX = 0f },
                        onDragEnd = { accumulatedX = 0f }
                    ) { change, dragAmount ->
                        change.consume()
                        accumulatedX += dragAmount.x
                        if (abs(accumulatedX) >= 42f) {
                            val direction = if (accumulatedX > 0f) 1 else -1
                            onMove(direction)
                            accumulatedX = 0f
                        }
                    }
                }
                .padding(2.dp)
        ) {
            bitmap?.let {
                Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
            } ?: CircularProgressIndicator(Modifier.align(Alignment.Center))

            if (marked) {
                Box(
                    Modifier.align(Alignment.TopEnd)
                        .padding(4.dp).size(10.dp)
                        .clip(MaterialTheme.shapes.small)
                        .background(MaterialTheme.colorScheme.primary)
                )
            }
        }
        Text("${position + 1}", style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun ReaderAction(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, modifier: Modifier, onClick: () -> Unit) {
    Column(modifier.clickable(onClick = onClick).padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, label, tint = Ink, modifier = Modifier.size(23.dp))
        Text(label, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.labelSmall, color = MutedInk)
    }
}
