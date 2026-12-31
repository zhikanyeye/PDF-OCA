@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.zhikanyeye.pdfoca.pdf

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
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
    val group: ReaderGroup, val shortcut: String, val label: String, val icon: ImageVector,
    val keywords: String = "", val workspace: String? = null, val workshop: PdfTask? = null
) {
    EditMenu(ReaderGroup.Edit, "编辑", "编辑面板", Icons.Default.Edit),
    Markup(ReaderGroup.Edit, "标注", "页面标注", Icons.Default.BorderColor, "高亮 下划线 批注 方框 删除线"),
    NativeText(ReaderGroup.Edit, "原文", "点选原文", Icons.Default.FindReplace, "编辑文字 替换文本"),
    Text(ReaderGroup.Edit, "加字", "添加文字", Icons.Default.TextFields, "文本 打字"),
    Signature(ReaderGroup.Edit, "签名", "手写签名", Icons.Default.Draw, "签字"),
    Image(ReaderGroup.Edit, "插图", "插入图片", Icons.Default.AddPhotoAlternate, "照片"),
    Replace(ReaderGroup.Edit, "换图", "替换图片", Icons.Default.PhotoLibrary, "换图"),
    Scan(ReaderGroup.Edit, "扫描", "编辑扫描页", Icons.Default.DocumentScanner, "OCR 改字"),
    Move(ReaderGroup.Edit, "移动", "拖动对象", Icons.Default.OpenWith, "移动 位置"),
    Style(ReaderGroup.Edit, "样式", "对象样式", Icons.Default.Tune, "文字 图片 字号 颜色"),
    Number(ReaderGroup.Edit, "页码", PdfTask.NUMBER.title, Icons.Default.Numbers, "编号 九宫格", workshop = PdfTask.NUMBER),
    Stationery(ReaderGroup.Edit, "页眉", PdfTask.STATIONERY.title, Icons.Default.ColorLens, "底色 页面颜色", workshop = PdfTask.STATIONERY),
    Watermark(ReaderGroup.Edit, "水印", "添加水印", Icons.Default.WaterDrop),
    RemoveMark(ReaderGroup.Edit, "去印", "删除水印", Icons.Default.LayersClear, "去水印"),
    Form(ReaderGroup.Edit, "表单", "填写表单", Icons.AutoMirrored.Filled.Assignment, workspace = "form"),

    Organize(ReaderGroup.Pages, "页面", "整理页面", Icons.Default.ViewModule, "缩略图 删除 排序 移动"),
    Insert(ReaderGroup.Pages, "插页", PdfTask.INSERT.title, Icons.Default.NoteAdd, "空白页 其他 PDF", workshop = PdfTask.INSERT),
    Clean(ReaderGroup.Pages, "清理", PdfTask.BLANK.title, Icons.Default.AutoFixHigh, "删除空白页", workshop = PdfTask.BLANK),
    Combine(ReaderGroup.Pages, "拼版", PdfTask.COMBINE.title, Icons.Default.GridView, "拼版 打印 N-up", workshop = PdfTask.COMBINE),
    Poster(ReaderGroup.Pages, "海报", PdfTask.POSTER.title, Icons.Default.GridOn, "放大 拼接 打印", workshop = PdfTask.POSTER),
    Order(ReaderGroup.Pages, "页序", "输入页序", Icons.Default.FormatListNumbered, "重排 排序 倒序"),
    Split(ReaderGroup.Pages, "分割", "裁剪与分割", Icons.Default.ContentCut, "切割 拆分"),
    Rotate(ReaderGroup.Pages, "旋转", "旋转当前页", Icons.AutoMirrored.Filled.RotateRight),
    Duplicate(ReaderGroup.Pages, "复制", "复制当前页", Icons.Default.ContentCopy),
    Extract(ReaderGroup.Pages, "提取", "提取当前页", Icons.Default.FileCopy, "导出"),
    ExtractRange(ReaderGroup.Pages, "选页", "提取多页", Icons.AutoMirrored.Filled.LibraryBooks, "拆分 页码", "extract-pages"),
    PaperSize(ReaderGroup.Pages, "纸张", "纸张尺寸", Icons.Default.Crop, "A4 裁白边", "paper"),

    Compress(ReaderGroup.Files, "压缩", "压缩 PDF", Icons.Default.Compress, "减小 瘦身", "compress"),
    Merge(ReaderGroup.Files, "合并", "合并 PDF", Icons.AutoMirrored.Filled.MergeType, "拼接", "merge"),
    Compare(ReaderGroup.Files, "对比", "比较文字", Icons.Default.Compare, "对比 差异", "compare"),
    Lock(ReaderGroup.Files, "加密", "设置密码", Icons.Default.Lock, "加密 保护 权限", "lock"),
    Unlock(ReaderGroup.Files, "解密", "解除保护", Icons.Default.LockOpen, "解密 密码", "unlock"),
    Properties(ReaderGroup.Files, "属性", PdfTask.INFO.title, Icons.Default.Info, "元数据 标题 作者 XMP", workshop = PdfTask.INFO),
    Share(ReaderGroup.Files, "分享", "分享 PDF", Icons.Default.Share, "发送"),
    Save(ReaderGroup.Files, "保存", "另存 PDF", Icons.Default.Save, "保存 导出"),

    Ocr(ReaderGroup.Convert, "识别", "OCR 识别", Icons.Default.DocumentScanner, "扫描 文字"),
    ExtractText(ReaderGroup.Convert, "提字", "提取文字", Icons.AutoMirrored.Filled.TextSnippet, "文本 TXT", "extract-text"),
    Images(ReaderGroup.Convert, "图片", "转为图片", Icons.Default.Image, "导出 PNG JPG ZIP", "pdf-to-images"),
    Embedded(ReaderGroup.Convert, "原图", PdfTask.IMAGES.title, Icons.Default.Collections, "导出原图 ZIP", workshop = PdfTask.IMAGES),
    ColorMode(ReaderGroup.Convert, "灰度", PdfTask.COLOR.title, Icons.Default.Contrast, "黑白 二值化", workshop = PdfTask.COLOR),
    LongImage(ReaderGroup.Convert, "长图", "转为长图", Icons.Default.PanoramaVertical, "拼图 PNG", "long-image"),

    Bookmarks(ReaderGroup.Read, "书签", "目录书签", Icons.Default.Bookmarks, "大纲", "bookmarks"),
    Search(ReaderGroup.Read, "搜索", "搜索文字", Icons.Default.Search, "查找"),
    Layout(ReaderGroup.Read, "翻页", "翻页方式", Icons.Default.ViewCarousel, "双页 横向 单页 纵向"),
    Reflow(ReaderGroup.Read, "重排", "舒适阅读", Icons.AutoMirrored.Filled.MenuBook, "重排 夜间 朗读"),
    Focus(ReaderGroup.Read, "专注", "专注阅读", Icons.Default.Fullscreen, "全屏 隐藏"),
    Jump(ReaderGroup.Read, "跳页", "跳转页面", Icons.Default.Pin, "跳页 页码"),
    Quality(ReaderGroup.Read, "画质", "阅读清晰度", Icons.Default.HighQuality, "画质 分辨率");

    fun matches(query: String) = "$label $shortcut $keywords".contains(query.trim(), ignoreCase = true)
}

internal val defaultReaderShortcuts = listOf(
    ReaderTool.Organize, ReaderTool.Markup, ReaderTool.EditMenu, ReaderTool.Ocr, ReaderTool.Split
)

internal fun readerShortcuts(stored: String?): List<ReaderTool> {
    val names = stored?.split(',') ?: return defaultReaderShortcuts
    if (names.size != defaultReaderShortcuts.size || names.distinct().size != names.size) return defaultReaderShortcuts
    return names.map { name -> ReaderTool.entries.firstOrNull { it.name == name } ?: return defaultReaderShortcuts }
}

internal fun List<ReaderTool>.assignShortcut(slot: Int, tool: ReaderTool): List<ReaderTool> {
    val oldSlot = indexOf(tool)
    return toMutableList().apply {
        if (oldSlot >= 0) this[oldSlot] = this[slot]
        this[slot] = tool
    }
}

@Composable
internal fun ReaderToolSheet(
    initialGroup: ReaderGroup?, page: Int, shortcuts: List<ReaderTool>,
    onSaveShortcuts: (List<ReaderTool>) -> Unit, onDismiss: () -> Unit, onSelect: (ReaderTool) -> Unit
) {
    var group by remember { mutableStateOf(initialGroup) }
    var query by remember { mutableStateOf("") }
    var slot by remember { mutableStateOf<Int?>(null) }
    var draft by remember(shortcuts) { mutableStateOf(shortcuts) }
    val customizing = slot != null
    val grid = rememberLazyGridState()
    val results = remember(group, query, customizing) {
        ReaderTool.entries.filter {
            (customizing || it != ReaderTool.EditMenu) &&
                (if (query.isNotBlank()) it.matches(query) else group == null || it.group == group)
        }.groupBy { it.group }
    }
    LaunchedEffect(group, query, customizing) { grid.scrollToItem(0) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Color.White, dragHandle = null
    ) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(.9f)) {
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, top = 8.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                if (customizing) {
                    Text("编辑快捷栏", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    TextButton(onClick = { draft = defaultReaderShortcuts }) { Text("恢复默认") }
                    TextButton(onClick = { onSaveShortcuts(draft) }) { Text("完成") }
                } else {
                    Text("文档工具", style = MaterialTheme.typography.titleLarge)
                    Text("第 $page 页", Modifier.weight(1f).padding(start = 10.dp),
                        color = MutedInk, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                    TextButton(onClick = { slot = 0; query = ""; group = null }) {
                        Icon(Icons.Default.Tune, null, Modifier.size(18.dp))
                        Text("快捷栏", Modifier.padding(start = 4.dp))
                    }
                }
                IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, "关闭工具") }
            }
            if (customizing) {
                Text("先选位置，再点下方工具替换或交换。", Modifier.padding(horizontal = 20.dp),
                    style = MaterialTheme.typography.bodySmall, color = MutedInk)
                Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    draft.forEachIndexed { index, tool ->
                        val selected = slot == index
                        Box(Modifier.weight(1f).heightIn(min = 48.dp).clip(MaterialTheme.shapes.small)
                            .selectable(selected, role = Role.RadioButton) { slot = index },
                            contentAlignment = Alignment.Center) {
                            Text(tool.shortcut, Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small)
                                .background(if (selected) Ink else Paper).padding(vertical = 8.dp),
                                textAlign = TextAlign.Center, color = if (selected) Color.White else Ink,
                                style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
            if (!customizing) TextField(query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                placeholder = { Text("搜索工具，如压缩、签名", maxLines = 1) },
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
                            .clickable(role = Role.Button) {
                                val target = slot
                                if (target == null) onSelect(tool) else draft = draft.assignShortcut(target, tool)
                            }.padding(vertical = 10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(Modifier.size(44.dp).clip(MaterialTheme.shapes.medium)
                                .background(category.tint.copy(alpha = .10f)), contentAlignment = Alignment.Center) {
                                Icon(tool.icon, null, tint = category.tint)
                                if (customizing && tool in draft) {
                                    Icon(Icons.Default.CheckCircle, "已在快捷栏", Modifier.align(Alignment.TopEnd)
                                        .size(16.dp).background(Color.White, MaterialTheme.shapes.small), tint = Sage)
                                }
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
    rail: Boolean, shortcuts: List<ReaderTool>, onTool: (ReaderTool) -> Unit, onShow: () -> Unit
) {
    val controls: @Composable (Modifier) -> Unit = { modifier ->
        shortcuts.forEach { tool ->
            DockButton(tool.shortcut, tool.icon, modifier) { onTool(tool) }
        }
    }
    Surface(color = Color.White, shadowElevation = 4.dp) {
        if (rail) {
            Column(Modifier.fillMaxHeight().width(76.dp).padding(8.dp)) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)) { controls(Modifier.fillMaxWidth()) }
                DockButton("工具", Icons.Default.Widgets, Modifier.fillMaxWidth(), primary = true, onClick = onShow)
            }
        } else {
            Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(6.dp)) {
                controls(Modifier.weight(1f))
                DockButton("工具", Icons.Default.Widgets, Modifier.weight(1f), primary = true, onClick = onShow)
            }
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

internal data class SavedPdf(val uri: Uri, val name: String)

internal data class ReaderWorkspace(val tool: ReaderTool, val uri: Uri, val name: String, val page: Int = 0)

@Composable
internal fun ReaderWorkspaceScreen(
    request: ReaderWorkspace, engine: PdfPageEngine, renderer: PdfRendererService,
    onBack: () -> Unit, onOpen: (Uri, Int?) -> Unit
) {
    val (tool, uri, name) = request
    val openPdf: (Uri) -> Unit = { onOpen(it, null) }
    if (tool.workshop != null) {
        PdfWorkshopScreen(tool.workshop, uri, name, request.page, renderer, onBack, openPdf)
        return
    }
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
