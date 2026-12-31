@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.zhikanyeye.pdfoca.pdf

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.automirrored.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.zhikanyeye.pdfoca.documents.*
import com.zhikanyeye.pdfoca.ocr.OcrWorkspace
import com.zhikanyeye.pdfoca.ui.*

internal enum class ReaderGroup(val title: String, val tint: Color) {
    Edit("编辑", Coral), Pages("页面", Color(0xFF3466AB)),
    Files("文档", Sage), Convert("转换", Color(0xFF7653A0)), Read("阅读", Color(0xFF38667A))
}

internal enum class ReaderTool(
    val group: ReaderGroup, val label: String, val icon: ImageVector,
    val keywords: String = "", val workspace: String? = null
) {
    Markup(ReaderGroup.Edit, "页面标注", Icons.Default.BorderColor, "高亮 下划线 批注 方框 删除线"),
    NativeText(ReaderGroup.Edit, "点选原文", Icons.Default.FindReplace, "编辑文字 替换文本"),
    Text(ReaderGroup.Edit, "添加文字", Icons.Default.TextFields, "文本 打字"),
    Signature(ReaderGroup.Edit, "手写签名", Icons.Default.Draw, "签字"),
    Image(ReaderGroup.Edit, "插入图片", Icons.Default.AddPhotoAlternate, "照片"),
    Replace(ReaderGroup.Edit, "替换图片", Icons.Default.PhotoLibrary, "换图"),
    Scan(ReaderGroup.Edit, "编辑扫描页", Icons.Default.DocumentScanner, "OCR 改字"),
    Move(ReaderGroup.Edit, "拖动对象", Icons.Default.OpenWith, "移动 位置"),
    Style(ReaderGroup.Edit, "对象样式", Icons.Default.Tune, "文字 图片 字号 颜色"),
    Watermark(ReaderGroup.Edit, "添加水印", Icons.Default.WaterDrop),
    RemoveMark(ReaderGroup.Edit, "删除水印", Icons.Default.LayersClear, "去水印"),
    Form(ReaderGroup.Edit, "填写表单", Icons.AutoMirrored.Filled.Assignment, workspace = "form"),

    Organize(ReaderGroup.Pages, "整理页面", Icons.Default.ViewModule, "缩略图 删除 排序 移动"),
    Order(ReaderGroup.Pages, "输入页序", Icons.Default.FormatListNumbered, "重排 排序 倒序"),
    Split(ReaderGroup.Pages, "裁剪与分割", Icons.Default.ContentCut, "切割 拆分"),
    Rotate(ReaderGroup.Pages, "旋转当前页", Icons.AutoMirrored.Filled.RotateRight),
    Duplicate(ReaderGroup.Pages, "复制当前页", Icons.Default.ContentCopy),
    Extract(ReaderGroup.Pages, "提取当前页", Icons.Default.FileCopy, "导出"),
    ExtractRange(ReaderGroup.Pages, "提取多页", Icons.AutoMirrored.Filled.LibraryBooks, "拆分 页码", "extract-pages"),
    PaperSize(ReaderGroup.Pages, "纸张尺寸", Icons.Default.Crop, "A4 裁白边", "paper"),

    Compress(ReaderGroup.Files, "压缩 PDF", Icons.Default.Compress, "减小 瘦身", "compress"),
    Merge(ReaderGroup.Files, "合并 PDF", Icons.AutoMirrored.Filled.MergeType, "拼接", "merge"),
    Compare(ReaderGroup.Files, "比较文字", Icons.Default.Compare, "对比 差异", "compare"),
    Lock(ReaderGroup.Files, "设置密码", Icons.Default.Lock, "加密 保护 权限", "lock"),
    Unlock(ReaderGroup.Files, "解除保护", Icons.Default.LockOpen, "解密 密码", "unlock"),
    Save(ReaderGroup.Files, "另存 PDF", Icons.Default.Save, "保存 导出"),

    Ocr(ReaderGroup.Convert, "OCR 识别", Icons.Default.DocumentScanner, "扫描 文字"),
    ExtractText(ReaderGroup.Convert, "提取文字", Icons.AutoMirrored.Filled.TextSnippet, "文本 TXT", "extract-text"),
    Images(ReaderGroup.Convert, "转为图片", Icons.Default.Image, "导出 PNG JPG ZIP", "pdf-to-images"),
    LongImage(ReaderGroup.Convert, "转为长图", Icons.Default.PanoramaVertical, "拼图 PNG", "long-image"),

    Bookmarks(ReaderGroup.Read, "目录书签", Icons.Default.Bookmarks, "大纲", "bookmarks"),
    Search(ReaderGroup.Read, "搜索文字", Icons.Default.Search, "查找"),
    Reflow(ReaderGroup.Read, "舒适阅读", Icons.AutoMirrored.Filled.MenuBook, "重排 夜间 朗读"),
    Focus(ReaderGroup.Read, "专注阅读", Icons.Default.Fullscreen, "全屏 隐藏"),
    Jump(ReaderGroup.Read, "跳转页面", Icons.Default.Pin, "跳页 页码"),
    Quality(ReaderGroup.Read, "阅读清晰度", Icons.Default.HighQuality, "画质 分辨率");

    fun matches(query: String) = "$label $keywords".contains(query.trim(), ignoreCase = true)
}

@Composable
internal fun ReaderToolSheet(
    initialGroup: ReaderGroup?, page: Int, onDismiss: () -> Unit, onSelect: (ReaderTool) -> Unit
) {
    var group by remember { mutableStateOf(initialGroup) }
    var query by remember { mutableStateOf("") }
    val grid = rememberLazyGridState()
    val results = remember(group, query) {
        ReaderTool.entries.filter {
            if (query.isNotBlank()) it.matches(query) else group == null || it.group == group
        }.groupBy { it.group }
    }
    LaunchedEffect(group, query) { grid.scrollToItem(0) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Color.White, dragHandle = null
    ) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(.9f)) {
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, top = 8.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text("文档工具", style = MaterialTheme.typography.titleLarge)
                Text("第 $page 页", Modifier.weight(1f).padding(start = 12.dp),
                    color = MutedInk, style = MaterialTheme.typography.bodyMedium)
                IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, "关闭工具") }
            }
            TextField(query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                placeholder = { Text("搜索工具，如压缩、签名、长图") },
                leadingIcon = { Icon(Icons.Default.Search, null) },
                trailingIcon = if (query.isNotEmpty()) {
                    { IconButton(onClick = { query = "" }) { Icon(Icons.Default.Clear, "清除关键词") } }
                } else null,
                shape = MaterialTheme.shapes.medium, singleLine = true,
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Paper, unfocusedContainerColor = Paper,
                    focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent))
            if (query.isBlank()) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    (listOf(null) + ReaderGroup.entries).forEach { tab ->
                        val active = group == tab
                        Box(Modifier.heightIn(min = 48.dp).clip(MaterialTheme.shapes.small)
                            .clickable(role = Role.Tab) { group = tab }, contentAlignment = Alignment.Center) {
                            Text(tab?.title ?: "全部", Modifier.clip(MaterialTheme.shapes.medium)
                                .background(if (active) Ink else Color.Transparent).padding(horizontal = 10.dp, vertical = 6.dp),
                                color = if (active) Color.White else MutedInk, style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
            if (results.isEmpty()) {
                Text("没有匹配的工具，试试其他关键词", Modifier.padding(24.dp), color = MutedInk)
            }
            LazyVerticalGrid(GridCells.Adaptive(82.dp), state = grid,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 20.dp)) {
                results.forEach { (category, tools) ->
                    if (group == null || query.isNotBlank()) item(span = { GridItemSpan(maxLineSpan) }) {
                        Text(category.title, Modifier.padding(start = 8.dp, top = 12.dp, bottom = 4.dp),
                            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    }
                    items(tools, key = { it.name }) { tool ->
                        Column(Modifier.clip(MaterialTheme.shapes.medium)
                            .clickable(role = Role.Button) { onSelect(tool) }.padding(vertical = 10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(Modifier.size(44.dp).clip(MaterialTheme.shapes.medium)
                                .background(category.tint.copy(alpha = .10f)), contentAlignment = Alignment.Center) {
                                Icon(tool.icon, null, tint = category.tint)
                            }
                            Text(tool.label, Modifier.padding(top = 6.dp), textAlign = TextAlign.Center,
                                style = MaterialTheme.typography.labelMedium, color = Ink)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun ReaderDock(
    rail: Boolean, onTool: (ReaderTool) -> Unit, onShow: (ReaderGroup?) -> Unit
) {
    val controls: @Composable (Modifier) -> Unit = { modifier ->
        DockButton("页面", ReaderTool.Organize.icon, modifier) { onTool(ReaderTool.Organize) }
        DockButton("标注", ReaderTool.Markup.icon, modifier) { onTool(ReaderTool.Markup) }
        DockButton("编辑", Icons.Default.Edit, modifier) { onShow(ReaderGroup.Edit) }
        DockButton("识别", ReaderTool.Ocr.icon, modifier) { onTool(ReaderTool.Ocr) }
        DockButton("分割", ReaderTool.Split.icon, modifier) { onTool(ReaderTool.Split) }
        DockButton("工具", Icons.Default.Widgets, modifier, primary = true) { onShow(null) }
    }
    Surface(color = Color.White, shadowElevation = 4.dp) {
        if (rail) {
            Column(Modifier.fillMaxHeight().width(76.dp).verticalScroll(rememberScrollState()).padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) { controls(Modifier.fillMaxWidth()) }
        } else {
            Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(6.dp)) { controls(Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun DockButton(label: String, icon: ImageVector, modifier: Modifier, primary: Boolean = false, onClick: () -> Unit) {
    Column(modifier.clip(MaterialTheme.shapes.medium).background(if (primary) Coral else Color.Transparent)
        .clickable(role = Role.Button, onClick = onClick).padding(vertical = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, null, Modifier.size(23.dp), tint = if (primary) Color.White else Ink)
        Text(label, Modifier.padding(top = 3.dp), color = if (primary) Color.White else Ink,
            style = MaterialTheme.typography.labelMedium)
    }
}

internal data class ReaderWorkspace(val tool: ReaderTool, val uri: Uri, val name: String)

@Composable
internal fun ReaderWorkspaceScreen(
    request: ReaderWorkspace, engine: PdfPageEngine, renderer: PdfRendererService,
    onBack: () -> Unit, onOpen: (Uri, Int?) -> Unit
) {
    val (tool, uri, name) = request
    val openPdf: (Uri) -> Unit = { onOpen(it, null) }
    when (val route = requireNotNull(tool.workspace)) {
        "merge", "extract-pages", "pdf-to-images" ->
            DocumentTaskWorkspace(route, engine, renderer, onBack, openPdf, uri, name)
        "compress", "long-image", "paper", "lock", "unlock" ->
            PdfUtilityWorkspace(route, uri, name, openPdf, onBack)
        "extract-text" -> OcrWorkspace(renderer, extractOnly = true, initialUri = uri,
            initialName = name, onOpenPdf = openPdf, onBack = onBack)
        "form" -> PdfFormWorkspace(onBack, openPdf, uri)
        "bookmarks" -> PdfBookmarkWorkspace(onBack, onOpen, uri)
        "compare" -> PdfCompareWorkspace(uri, onBack)
        else -> error("Unknown reader workspace: $route")
    }
}
