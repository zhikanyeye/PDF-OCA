@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package com.zhikanyeye.pdfoca.home

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zhikanyeye.pdfoca.documents.*
import com.zhikanyeye.pdfoca.ui.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Locale

private data class DocumentTool(val id: String, val title: String, val detail: String, val icon: ImageVector, val color: Color)
private val tools = listOf(
    DocumentTool("read", "阅读 PDF", "阅读与页面跳转", Icons.Outlined.MenuBook, Color(0xFF53745E)),
    DocumentTool("pages", "整理页面", "排序、提取与旋转", Icons.Outlined.Dashboard, Color(0xFF6C6DA6)),
    DocumentTool("split", "裁剪与分割", "按比例或自由画线", Icons.Outlined.ContentCut, Color(0xFFBF6248)),
    DocumentTool("merge", "合并 PDF", "多个文档按序合并", Icons.Outlined.MergeType, Color(0xFF50758B)),
    DocumentTool("ocr", "PDF 文字识别", "离线识别扫描文档", Icons.Outlined.DocumentScanner, Color(0xFFBB553C)),
    DocumentTool("image-ocr", "图片文字识别", "从相册图片识别", Icons.Outlined.TextFields, Color(0xFF9B7546)),
    DocumentTool("extract-text", "提取 PDF 文本", "导出已有文字", Icons.Outlined.Article, Color(0xFF637E72)),
    DocumentTool("images-to-pdf", "图片转 PDF", "图片排序与创建文档", Icons.Outlined.AddPhotoAlternate, Color(0xFF5C7E95)),
    DocumentTool("pdf-to-images", "PDF 转图片", "指定页码导出 PNG / JPG", Icons.Outlined.Image, Color(0xFF8A74A1)),
    DocumentTool("text", "添加文字", "文字排版与位置调整", Icons.Outlined.Edit, Color(0xFFAD6F46)),
    DocumentTool("image", "插入图片", "在 PDF 上添加图像", Icons.Outlined.PhotoLibrary, Color(0xFF668A87)),
    DocumentTool("watermark", "添加水印", "自定义文字水印", Icons.Outlined.Layers, Color(0xFF7C7F9A)),
    DocumentTool("extract-pages", "提取 PDF 页面", "指定页码另存文档", Icons.Outlined.ContentCopy, Color(0xFF50758B)),
    DocumentTool("ai", "AI 助手", "文字总结与提问", Icons.Outlined.AutoAwesome, Color(0xFF8F7655))
)

@Composable
fun PdfOcaHome(onOpenPdf: (Uri, String) -> Unit, onOpenModule: (String) -> Unit, onSettings: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember { RecentDocumentStore(context.applicationContext) }
    var recents by remember { mutableStateOf<List<RecentDocument>>(emptyList()) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var query by rememberSaveable { mutableStateOf("") }
    var starredOnly by rememberSaveable { mutableStateOf(false) }
    var pendingTool by remember { mutableStateOf("read") }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) onOpenPdf(uri, pendingTool)
    }
    LaunchedEffect(Unit) { recents = withContext(Dispatchers.IO) { store.list() } }
    fun activate(id: String) {
        if (id in setOf("merge", "image-ocr", "extract-text", "images-to-pdf", "pdf-to-images", "extract-pages", "ocr", "ai")) onOpenModule(id)
        else { pendingTool = id; picker.launch(arrayOf("application/pdf")) }
    }
    val navigation = listOf("首页" to Icons.Outlined.Home, "文件" to Icons.Outlined.Folder, "工具" to Icons.Outlined.GridView)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 720.dp
        Row(Modifier.fillMaxSize()) {
            if (wide) NavigationRail(containerColor = Color.White, modifier = Modifier.fillMaxHeight().width(96.dp), header = {
                Icon(Icons.Outlined.Description, null, Modifier.padding(vertical = 24.dp).size(30.dp), tint = Coral)
            }) {
                navigation.forEachIndexed { index, item -> NavigationRailItem(tab == index, { tab = index; query = "" },
                    icon = { Icon(item.second, null) }, label = { Text(item.first) }, modifier = Modifier.padding(vertical = 8.dp)) }
            }
            Scaffold(modifier = Modifier.weight(1f), containerColor = Paper,
                topBar = {
                    Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 24.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.Description, null, tint = Coral, modifier = Modifier.size(28.dp))
                            Text("PDF OCA", modifier = Modifier.padding(start = 9.dp), style = MaterialTheme.typography.titleLarge, letterSpacing = (-.5).sp)
                        }
                        IconButton(onClick = { tab = 1 }) { Icon(Icons.Outlined.Search, "搜索文件", tint = Ink) }
                        FilledTonalIconButton(onClick = onSettings, shape = CircleShape,
                            colors = IconButtonDefaults.filledTonalIconButtonColors(containerColor = Sand)) { Icon(Icons.Outlined.Settings, "设置", tint = Ink) }
                    }
                },
                bottomBar = { if (!wide) NavigationBar(containerColor = Color.White, tonalElevation = 0.dp) {
                    navigation.forEachIndexed { index, item -> NavigationBarItem(tab == index, { tab = index; query = "" },
                        icon = { Icon(item.second, null) }, label = { Text(item.first) },
                        colors = NavigationBarItemDefaults.colors(indicatorColor = Color(0xFFF8E4DA), selectedIconColor = Coral, selectedTextColor = Coral)) }
                } },
                floatingActionButton = { if (tab != 2) ExtendedFloatingActionButton(onClick = { activate("read") },
                    icon = { Icon(Icons.Outlined.Add, null) }, text = { Text("打开文档") }, containerColor = Ink, contentColor = Color.White) }
            ) { padding ->
                Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
                    Crossfade(tab, label = "workspace-tab", modifier = Modifier.widthIn(max = 1100.dp).fillMaxSize()) { selectedTab ->
                        if (selectedTab == 2) {
                            LazyVerticalGrid(columns = GridCells.Adaptive(120.dp), contentPadding = PaddingValues(24.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                item(span = { GridItemSpan(maxLineSpan) }) {
                                    Column(Modifier.padding(bottom = 12.dp)) {
                                        Text("所有工具", style = MaterialTheme.typography.headlineLarge)
                                        Text("为每一种文档任务找到入口", style = MaterialTheme.typography.bodyMedium, color = MutedInk, modifier = Modifier.padding(top = 6.dp))
                                    }
                                }
                                listOf("页面管理" to tools.take(4), "识别与转换" to tools.slice(4..8), "编辑与标记" to tools.drop(9)).forEach { section ->
                                    item(span = { GridItemSpan(maxLineSpan) }) { Text(section.first, Modifier.padding(top = 16.dp, bottom = 4.dp), style = MaterialTheme.typography.titleMedium) }
                                    items(section.second, key = { it.id }) { tool -> ToolTile(tool) { activate(tool.id) } }
                                }
                            }
                        } else {
                            val visible = recents.filter { (!starredOnly || it.starred) && it.name.contains(query, true) }
                            LazyColumn(contentPadding = PaddingValues(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                item { Text(if (selectedTab == 0) "你的文档" else "文件", style = MaterialTheme.typography.headlineLarge) }
                                if (selectedTab == 0) {
                                    item {
                                        Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                                            tools.take(4).forEach { tool ->
                                                Column(Modifier.weight(1f).clickable { activate(tool.id) }.padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                                    Box(Modifier.size(54.dp).clip(MaterialTheme.shapes.medium).background(tool.color.copy(alpha = .1f)), contentAlignment = Alignment.Center) {
                                                        Icon(tool.icon, null, Modifier.size(25.dp), tint = tool.color)
                                                    }
                                                    Text(when(tool.id) { "read" -> "阅读"; "pages" -> "整理"; "split" -> "分割"; else -> "合并" }, Modifier.padding(top = 10.dp), style = MaterialTheme.typography.labelLarge)
                                                }
                                            }
                                        }
                                    }
                                    item {
                                        Card(onClick = { activate("ocr") }, colors = CardDefaults.cardColors(containerColor = Ink), modifier = Modifier.fillMaxWidth()) {
                                            Row(Modifier.padding(22.dp), verticalAlignment = Alignment.CenterVertically) {
                                                Column(Modifier.weight(1f)) {
                                                    Text("识别文档中的文字", style = MaterialTheme.typography.titleLarge, color = Color.White)
                                                    Text("离线识别 · 校对编辑 · 文本导出", color = Color(0xFFC5CEC6), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 8.dp))
                                                    Row(Modifier.padding(top = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                                                        Text("开始识别", color = Color(0xFFFFB49C), style = MaterialTheme.typography.labelLarge)
                                                        Icon(Icons.Outlined.ArrowForward, null, tint = Color(0xFFFFB49C), modifier = Modifier.padding(start = 8.dp).size(18.dp))
                                                    }
                                                }
                                                Icon(Icons.Outlined.DocumentScanner, null, tint = Color(0xFFBFD4C0), modifier = Modifier.size(58.dp).padding(start = 8.dp))
                                     …7456 tokens truncated….fontSize.toInt()}")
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
        WatermarkDialog(edits.size, selectedPage, onDismiss = { showWatermarkDialog = false }) { text, opacity, angle, fontSize, indices ->
            contentEdits = contentEdits + indices.map { index ->
                val page = edits[index]
                PdfWatermarkEdit(page.sourceIndex, text, fontSize = fontSize, rotation = angle, opacity = opacity, pageId = page.id)
            }
            message = "水印已加入所选页面，保存后写入 PDF"
            showWatermarkDialog = false
        }
    }

    if (showOrganizer && pdfUri != null && edits.isNotEmpty()) {
        PageOrganizerWorkspace(pdfUri!!, edits, selectedPageId, renderer,
            onBack = { showOrganizer = false },
            onDelete = { ids -> deleteSelected(ids) },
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
                    LaunchedEffect(readerState, edits) {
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
                    { showTools = false; showSplit = true })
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
private fun ReaderAction(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, modifier: Modifier, onClick: () -> Unit) {
    Column(modifier.clickable(onClick = onClick).padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, label, tint = Ink, modifier = Modifier.size(23.dp))
        Text(label, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.labelSmall, color = MutedInk)
    }
}
