@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package com.zhikanyeye.pdfoca.home

import android.net.Uri
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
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
    DocumentTool("replace-image", "替换原有图片", "点选并沿用原图位置与大小", Icons.Outlined.PhotoLibrary, Color(0xFF668A87)),
    DocumentTool("image", "插入图片", "在 PDF 上添加图像", Icons.Outlined.PhotoLibrary, Color(0xFF668A87)),
    DocumentTool("signature", "手写签名", "手写、调整与保存签名", Icons.Outlined.Draw, Color(0xFF6C6DA6)),
    DocumentTool("form", "填写表单", "填写 PDF 文本框、复选框和选项", Icons.Outlined.EditNote, Color(0xFF668A87)),
    DocumentTool("paper", "纸张尺寸", "统一纸张或自动裁白边", Icons.Outlined.Crop, Color(0xFF50758B)),
    DocumentTool("compare", "比较 PDF", "按页高亮文字增删", Icons.Outlined.Compare, Color(0xFF6C6DA6)),
    DocumentTool("bookmarks", "PDF 书签", "目录查看、跳页与书签编辑", Icons.Outlined.BookmarkBorder, Color(0xFF50758B)),
    DocumentTool("markup", "页面标注", "高亮、下划线、删除线和方框", Icons.Outlined.BorderColor, Color(0xFFAD6F46)),
    DocumentTool("scan-edit", "编辑扫描页", "OCR 原位改字，也可框选换图", Icons.Outlined.DocumentScanner, Color(0xFF50758B)),
    DocumentTool("native-text", "点选原文编辑", "点击文字框增删原文", Icons.Outlined.FindReplace, Color(0xFFAD6F46)),
    DocumentTool("remove-watermark", "删除已有水印", "选择原有对象并预览", Icons.Outlined.LayersClear, Color(0xFF7C7F9A)),
    DocumentTool("watermark", "添加水印", "文字或图片水印", Icons.Outlined.Layers, Color(0xFF7C7F9A)),
    DocumentTool("extract-pages", "提取 PDF 页面", "指定页码另存文档", Icons.Outlined.ContentCopy, Color(0xFF50758B)),
    DocumentTool("long-image", "PDF 转长图", "选页合成纵向长图片", Icons.Outlined.PanoramaVertical, Color(0xFF50758B)),
    DocumentTool("batch", "批量处理", "多份 PDF 压缩或统一加水印", Icons.Outlined.FolderCopy, Color(0xFF6C6DA6)),
    DocumentTool("compress", "压缩 PDF", "三档压缩与图片优化", Icons.Outlined.Compress, Color(0xFF6C6DA6)),
    DocumentTool("lock", "设置密码", "保护文档打开权限", Icons.Outlined.Lock, Color(0xFF637E72)),
    DocumentTool("unlock", "移除密码", "使用正确密码解除保护", Icons.Outlined.LockOpen, Color(0xFF637E72)),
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
    var toolQuery by rememberSaveable { mutableStateOf("") }
    var category by rememberSaveable { mutableStateOf("全部") }
    var pendingTool by rememberSaveable { mutableStateOf("read") }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) onOpenPdf(uri, pendingTool)
    }
    LaunchedEffect(Unit) { recents = withContext(Dispatchers.IO) { store.list() } }
    fun activate(id: String) {
        if (id in setOf("merge", "image-ocr", "extract-text", "images-to-pdf", "pdf-to-images", "extract-pages", "long-image", "compress", "lock", "unlock", "ocr", "ai", "form", "bookmarks", "compare", "batch", "paper")) onOpenModule(id)
        else { pendingTool = id; picker.launch(arrayOf("application/pdf")) }
    }
    val navigation = listOf("首页" to Icons.Outlined.Home, "文件" to Icons.Outlined.Folder, "工具" to Icons.Outlined.GridView)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 720.dp
        val compact = maxHeight < 760.dp || maxWidth < 380.dp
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
                floatingActionButton = { if (tab != 2 && !compact) ExtendedFloatingActionButton(onClick = { activate("read") },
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
                                        Text("阅读、整理、转换，一处完成", style = MaterialTheme.typography.bodyMedium, color = MutedInk, modifier = Modifier.padding(top = 6.dp))
                                        OutlinedTextField(toolQuery, { toolQuery = it }, modifier = Modifier.fillMaxWidth().padding(top = 18.dp),
                                            placeholder = { Text("查找工具，例如：压缩、提取、OCR") }, singleLine = true,
                                            leadingIcon = { Icon(Icons.Outlined.Search, null) }, shape = MaterialTheme.shapes.medium)
                                        Row(Modifier.padding(top = 12.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            listOf("全部", "页面管理", "识别与转换", "编辑与保护").forEach { label ->
                                                FilterChip(category == label, { category = label }, label = { Text(label) })
                                            }
                                        }
                                    }
                                }
                                val groups = listOf(
                                    "页面管理" to setOf("read", "pages", "split", "merge", "extract-pages", "bookmarks", "compare", "paper"),
                                    "识别与转换" to setOf("ocr", "image-ocr", "extract-text", "images-to-pdf", "pdf-to-images", "long-image"),
                                    "编辑与保护" to setOf("text", "image", "signature", "watermark", "markup", "scan-edit", "form", "native-text", "remove-watermark", "replace-image", "compress", "batch", "lock", "unlock", "ai"))
                                var matches = 0
                                groups.forEach { (label, ids) ->
                                    val visible = tools.filter { it.id in ids && (category == "全部" || category == label) && (it.title + it.detail + it.id).contains(toolQuery.trim(), ignoreCase = true) }
                                    if (visible.isNotEmpty()) {
                                        matches += visible.size
                                        item(span = { GridItemSpan(maxLineSpan) }) { Text(label, Modifier.padding(top = 8.dp, bottom = 4.dp), style = MaterialTheme.typography.titleMedium) }
                                        items(visible, key = { it.id }) { tool -> ToolTile(tool) { activate(tool.id) } }
                                    }
                                }
                                if (matches == 0) item(span = { GridItemSpan(maxLineSpan) }) { Text("没有找到工具，试试其他关键词", Modifier.padding(vertical = 24.dp), color = MutedInk) }
                            }
                        } else {
                            val visible = recents.filter { (!starredOnly || it.starred) && it.name.contains(query, true) }
                            LazyColumn(contentPadding = PaddingValues(if (compact) 16.dp else 24.dp), verticalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 12.dp)) {
                                item {
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                        Text(if (selectedTab == 0) "你的文档" else "文件", Modifier.weight(1f),
                                            style = if (compact) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.headlineLarge)
                                        if (compact) Button(onClick = { activate("read") }, contentPadding = PaddingValues(horizontal = 14.dp)) {
                                            Icon(Icons.Outlined.Add, null, Modifier.size(18.dp))
                                            Text("打开文档", Modifier.padding(start = 4.dp))
                                        }
                                    }
                                }
                                if (selectedTab == 0) {
                                    item {
                                        Row(Modifier.fillMaxWidth().padding(vertical = if (compact) 0.dp else 12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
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
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                            listOf("ocr" to "文字识别", "signature" to "手写签名").forEach { (id, title) ->
                                                val tool = tools.first { it.id == id }
                                                Surface(onClick = { activate(id) }, modifier = Modifier.weight(1f),
                                                    shape = MaterialTheme.shapes.medium,
                                                    color = if (id == "ocr") Ink else MaterialTheme.colorScheme.primaryContainer,
                                                    contentColor = if (id == "ocr") Color.White else MaterialTheme.colorScheme.onPrimaryContainer) {
                                                    Row(Modifier.padding(vertical = 15.dp, horizontal = 8.dp),
                                                        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                                                        Icon(tool.icon, null, Modifier.size(20.dp))
                                                        Text(title, Modifier.padding(start = 8.dp), style = MaterialTheme.typography.labelLarge)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                } else item {
                                    OutlinedTextField(query, { query = it }, leadingIcon = { Icon(Icons.Outlined.Search, null) },
                                        placeholder = { Text("搜索已打开的文档") }, modifier = Modifier.fillMaxWidth(), singleLine = true, shape = MaterialTheme.shapes.medium)
                                }
                                item {
                                    Row(Modifier.fillMaxWidth().padding(top = if (compact) 0.dp else 18.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                        Text(if (selectedTab == 0) "最近打开" else "我的文档", style = MaterialTheme.typography.titleLarge)
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            FilterChip(!starredOnly, { starredOnly = false }, label = { Text("全部") })
                                            FilterChip(starredOnly, { starredOnly = true }, label = { Text("收藏") })
                                        }
                                    }
                                }
                                if (visible.isEmpty()) item {
                                    Column(Modifier.fillMaxWidth().padding(vertical = 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                        Icon(Icons.Outlined.FolderOpen, null, Modifier.size(44.dp), tint = Color(0xFFB8BEB4))
                                        Text(if (query.isNotBlank()) "没有匹配的文档" else if (starredOnly) "收藏的文档会显示在这里" else "打开第一份 PDF", Modifier.padding(top = 16.dp), style = MaterialTheme.typography.titleMedium)
                                        Text("文件保留在你的设备中", color = MutedInk, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 5.dp))
                                    }
                                }
                                items(visible, key = { it.uri.toString() }) { document ->
                                    DocumentRow(document, onOpen = { onOpenPdf(document.uri, it) }, onStar = {
                                        scope.launch { withContext(Dispatchers.IO) { store.star(document.uri) }; recents = store.list() }
                                    }, onRemove = {
                                        scope.launch { withContext(Dispatchers.IO) { store.remove(document.uri) }; recents = store.list() }
                                    })
                                }
                                item { Spacer(Modifier.height(88.dp)) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ToolTile(tool: DocumentTool, onClick: () -> Unit) {
    Card(onClick = onClick, colors = CardDefaults.cardColors(containerColor = Color.White), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant), modifier = Modifier.fillMaxWidth().heightIn(min = 140.dp)) {
        Column(Modifier.padding(16.dp)) {
            Box(Modifier.size(42.dp).background(tool.color.copy(alpha = .1f), MaterialTheme.shapes.small), contentAlignment = Alignment.Center) {
                Icon(tool.icon, null, Modifier.size(25.dp), tint = tool.color)
            }
            Text(tool.title, Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleMedium)
            Text(tool.detail, Modifier.padding(top = 5.dp), color = MutedInk, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun DocumentRow(document: RecentDocument, onOpen: (String) -> Unit, onStar: () -> Unit, onRemove: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val context = LocalContext.current
    Surface(shape = MaterialTheme.shapes.medium, color = Color.White) {
        Row(Modifier.fillMaxWidth().clickable { onOpen("read") }.padding(start = 16.dp, top = 10.dp, bottom = 10.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(46.dp).clip(MaterialTheme.shapes.small).background(Color(0xFFFAEAE5)), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.PictureAsPdf, null, tint = Coral)
            }
            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                Text(document.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                val time = SimpleDateFormat("MM月dd日 · HH:mm", Locale.getDefault()).format(document.openedAt)
                if (document.pageCount > 1) {
                    val page = document.pageIndex + 1
                    Text("第 $page / ${document.pageCount} 页  ·  $time", style = MaterialTheme.typography.bodySmall,
                        color = MutedInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    LinearProgressIndicator(progress = { page.toFloat() / document.pageCount },
                        modifier = Modifier.padding(top = 6.dp).fillMaxWidth().height(3.dp),
                        color = Sage, trackColor = Sand)
                } else Text(time, style = MaterialTheme.typography.bodySmall, color = MutedInk)
            }
            IconToggleButton(checked = document.starred, onCheckedChange = { onStar() }) {
                if (document.starred) Icon(Icons.Filled.Star, "取消收藏", tint = Color(0xFFB18D4C))
                else Icon(Icons.Outlined.StarBorder, "收藏", tint = MutedInk)
            }
            IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, "文件操作", tint = MutedInk) }
        }
    }
    if (menu) ModalBottomSheet(onDismissRequest = { menu = false }, containerColor = Color.White) {
        LazyColumn(Modifier.fillMaxWidth().navigationBarsPadding(), contentPadding = PaddingValues(bottom = 16.dp)) {
            item {
                Text(document.name, Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            items(listOf("markup", "signature", "native-text", "ocr", "pages", "split")) { id ->
                val tool = tools.first { it.id == id }
                ListItem(headlineContent = { Text(tool.title) }, leadingContent = { Icon(tool.icon, null, tint = tool.color) },
                    modifier = Modifier.clickable { menu = false; onOpen(id) })
            }
            item {
                HorizontalDivider()
                ListItem(headlineContent = { Text("分享原文件") }, leadingContent = { Icon(Icons.Outlined.Share, null) },
                    modifier = Modifier.clickable {
                        menu = false
                        val send = Intent(Intent.ACTION_SEND).apply {
                            type = "application/pdf"
                            putExtra(Intent.EXTRA_STREAM, document.uri)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        runCatching { context.startActivity(Intent.createChooser(send, "分享 PDF")) }
                            .onFailure { Toast.makeText(context, "无法分享，请重新打开文件", Toast.LENGTH_SHORT).show() }
                    })
                ListItem(headlineContent = { Text("从最近列表移除") }, leadingContent = { Icon(Icons.Outlined.History, null) },
                    modifier = Modifier.clickable { menu = false; onRemove() })
            }
        }
    }
}
