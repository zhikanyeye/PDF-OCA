@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.zhikanyeye.pdfoca.documents

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zhikanyeye.pdfoca.pdf.PdfRendererService
import com.zhikanyeye.pdfoca.pdf.parsePageRanges
import com.zhikanyeye.pdfoca.ui.*
import kotlinx.coroutines.*

@Composable
internal fun PdfWorkshopScreen(task: PdfTask, uri: Uri, name: String, currentPage: Int,
    renderer: PdfRendererService, onBack: () -> Unit, onOpen: (Uri) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var count by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var saving by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var success by remember { mutableStateOf<Uri?>(null) }
    var range by remember { mutableStateOf("") }
    var decoration by remember { mutableStateOf(PageDecoration()) }
    var start by remember { mutableStateOf("1") }
    var grid by remember { mutableStateOf(if (task == PdfTask.POSTER) GridLayout(2, 2, false) else GridLayout()) }
    var after by remember { mutableStateOf("") }
    var blanks by remember { mutableStateOf("1") }
    var external by remember { mutableStateOf(false) }
    var extra by remember { mutableStateOf<Uri?>(null) }
    var extraCount by remember { mutableIntStateOf(0) }
    var threshold by remember { mutableStateOf<Int?>(null) }
    var info by remember { mutableStateOf(PdfInfo()) }
    var candidates by remember { mutableStateOf(emptyList<Int>()) }
    var remove by remember { mutableStateOf(emptySet<Int>()) }
    var confirmRemoval by remember { mutableStateOf(false) }
    val zip = task == PdfTask.IMAGES
    BackHandler { if (!saving) onBack() }

    LaunchedEffect(uri, task) {
        try {
            val total = renderer.pageCount(uri)
            after = (currentPage + 1).coerceIn(0, total).toString()
            when (task) {
                PdfTask.INFO -> info = withContext(Dispatchers.IO) { readPdfInfo(context, uri) }
                PdfTask.BLANK -> {
                    candidates = findBlankPages(context, uri)
                    remove = candidates.toSet()
                }
                else -> Unit
            }
            count = total
        } catch (e: CancellationException) { throw e
        } catch (e: Exception) { message = e.message ?: "无法读取 PDF" }
        finally { loading = false }
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { picked ->
        if (picked != null) scope.launch {
            loading = true
            extra = null
            extraCount = 0
            message = null
            try {
                extraCount = renderer.pageCount(picked)
                extra = picked
                range = ""
            } catch (e: CancellationException) { throw e
            } catch (e: Exception) { message = e.message ?: "无法读取插入文件" }
            finally { loading = false }
        }
    }

    val insert = task == PdfTask.INSERT
    val rangeVisible = when (task) {
        PdfTask.INSERT -> external && extra != null
        PdfTask.BLANK, PdfTask.INFO -> false
        else -> true
    }
    val available = if (insert) extraCount else count
    val selection = remember(rangeVisible, range, available) {
        runCatching { if (rangeVisible) parsePageRanges(range, available) else emptyList() }
    }
    val selected = selection.getOrNull()?.size ?: 0
    val error = when {
        loading || count == 0 -> null
        selection.isFailure -> selection.exceptionOrNull()?.message
        insert && after.toIntOrNull() !in 0..count -> "插入位置应在 0–$count 之间"
        insert && external && extra == null -> "请选择要插入的 PDF"
        insert && !external && blanks.toIntOrNull() !in 1..100 -> "空白页数应在 1–100 之间"
        task == PdfTask.NUMBER && start.toIntOrNull() !in 0..999999 -> "请输入 0–999999 之间的起始编号"
        task == PdfTask.STATIONERY && decoration.header.isBlank() && decoration.footer.isBlank() &&
            decoration.background == null -> "请填写页眉、页脚或设置背景"
        task == PdfTask.BLANK && remove.size == count -> "请至少保留一页"
        task == PdfTask.BLANK && remove.isEmpty() -> if (candidates.isEmpty()) "未发现空白页" else "请选择要移除的页面"
        task == PdfTask.COMBINE || task == PdfTask.POSTER ->
            runCatching { grid.sheets(selected, task == PdfTask.POSTER) }.exceptionOrNull()?.message
        else -> null
    }

    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(
        if (zip) "application/zip" else "application/pdf"
    )) { output ->
        if (output != null) {
            val options = WorkshopOptions(if (rangeVisible) range else "",
                decoration.copy(start = start.toIntOrNull()?.takeIf { it in 0..999999 } ?: 1),
                grid, after.toIntOrNull() ?: 0, blanks.toIntOrNull() ?: 1,
                extra.takeIf { external }, remove, threshold, info)
            scope.launch {
                saving = true
                message = null
                try {
                    message = writeDocumentCopy(context, listOfNotNull(uri, options.other), output) { staged ->
                        runWorkshop(context, uri, staged, task, options)
                    }
                    success = output
                } catch (e: CancellationException) { throw e
                } catch (e: Exception) { message = e.message ?: "处理失败，请重试" }
                finally { saving = false }
            }
        }
    }
    fun launchSave() {
        val extension = if (zip) "zip" else "pdf"
        save.launch(name.substringBeforeLast('.') + "-" + task.title + "." + extension)
    }
    Scaffold(containerColor = Paper, topBar = {
        TopAppBar(title = { Text(task.title, style = MaterialTheme.typography.titleLarge) },
            navigationIcon = { IconButton(onBack, enabled = !saving) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回") } })
    }, bottomBar = {
        Surface(color = Color.White, shadowElevation = 4.dp) {
            Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (loading || saving) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (loading && task == PdfTask.BLANK) Text("正在逐页检查，可返回取消")
                if (success == null) (message ?: error)?.let { Text(it, color = MutedInk, style = MaterialTheme.typography.bodySmall) }
                Button(enabled = !saving && !loading && count > 0 && error == null,
                    onClick = { if (task == PdfTask.BLANK) confirmRemoval = true else launchSave() },
                    modifier = Modifier.fillMaxWidth()) {
                    Text(when {
                        saving -> "正在生成文件…"
                        zip -> "提取并保存 ZIP"
                        task == PdfTask.BLANK -> "移除 ${remove.size} 页并另存"
                        else -> "另存为 PDF"
                    })
                }
            }
        }
    }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding).imePadding(), contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            item {
                Column(Modifier.widthIn(max = 640.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.PictureAsPdf, null, tint = Coral)
                        Text(name, Modifier.weight(1f).padding(horizontal = 8.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (count > 0) Text("$count 页", color = MutedInk)
                    }
                    Text(task.hint, color = MutedInk, style = MaterialTheme.typography.bodyMedium)
                }
            }
            if (!loading && count > 0 && !saving) item {
                Surface(Modifier.widthIn(max = 640.dp).fillMaxWidth(), shape = MaterialTheme.shapes.large) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (rangeVisible) {
                            OutlinedTextField(range, { range = it; message = null }, singleLine = true,
                                label = { Text(if (insert) "插入文件页码 · 共 $available 页" else "处理范围 · 已选 $selected 页") },
                                placeholder = { Text("留空选全部，例如 1-3,5") }, isError = selection.isFailure,
                                modifier = Modifier.fillMaxWidth())
                        }
                        when (task) {
                            PdfTask.NUMBER, PdfTask.STATIONERY -> DecorationSettings(task == PdfTask.NUMBER,
                                decoration, { decoration = it }, start, { start = it }, selected)
                            PdfTask.INSERT -> {
                                Choices(listOf("空白页", "其他 PDF"), if (external) 1 else 0) { external = it == 1 }
                                NumericField("插在第几页之后 · 0 表示开头", after) { after = it }
                                Choices(listOf("开头", "当前页后", "末尾"), -1) {
                                    after = listOf(0, (currentPage + 1).coerceIn(1, count), count)[it].toString()
                                }
                                if (external) {
                                    OutlinedButton(onClick = { pick.launch(arrayOf("application/pdf")) }) {
                                        Text(if (extra == null) "选择其他 PDF" else "更换 PDF")
                                    }
                                    extra?.let { Text(it.lastPathSegment?.substringAfterLast('/') ?: "已选择 PDF", color = MutedInk) }
                                    Text("插入页面内容，来源文件的书签和交互表单不会合并。", style = MaterialTheme.typography.bodySmall)
                                } else NumericField("空白页数 · 跟随相邻页尺寸", blanks) { blanks = it }
                            }
                            PdfTask.COMBINE, PdfTask.POSTER -> LayoutSettings(grid, { grid = it }, task == PdfTask.POSTER, selected)
                            PdfTask.COLOR -> {
                                Choices(listOf("灰度", "纯黑白"), if (threshold == null) 0 else 1) { threshold = if (it == 0) null else 160 }
                                threshold?.let {
                                    Text("黑白阈值 · $it")
                                    Slider(it.toFloat(), { v -> threshold = v.toInt() }, valueRange = 1f..254f)
                                }
                            }
                            PdfTask.INFO -> InfoSettings(info) { info = it }
                            PdfTask.BLANK -> {
                                Text("疑似空白 ${candidates.size} 页 · 保留 ${count - remove.size} 页")
                                if (candidates.isNotEmpty()) TextButton(onClick = {
                                    remove = if (remove.isEmpty()) candidates.toSet() else emptySet()
                                }) { Text(if (remove.isEmpty()) "选择全部候选页" else "取消全选") }
                            }
                            PdfTask.IMAGES -> Text("按原始尺寸导出，按页码和图片编号命名。", color = Sage)
                        }
                    }
                }
            }
            if (!saving && task == PdfTask.BLANK) items(candidates, key = { it }) { index ->
                val image by produceState<android.graphics.Bitmap?>(null, index) {
                    try { value = renderer.renderPage(uri, index, 280) }
                    catch (e: CancellationException) { throw e }
                    catch (_: Exception) { remove = remove - index }
                }
                ListItem(headlineContent = { Text("第 ${index + 1} 页") },
                    leadingContent = { image?.let { Image(it.asImageBitmap(), null, Modifier.size(76.dp).background(Sand).padding(2.dp)) } },
                    trailingContent = { Checkbox(index in remove, null) },
                    modifier = Modifier.widthIn(max = 640.dp).clickable {
                        remove = if (index in remove) remove - index else remove + index
                    })
            }
        }
    }
    if (confirmRemoval) AlertDialog(onDismissRequest = { confirmRemoval = false },
        title = { Text("移除 ${remove.size} 页？") },
        text = { Text("仅在副本中移除第 " + remove.sorted().joinToString("、", limit = 20) { (it + 1).toString() } + " 页。") },
        confirmButton = { TextButton({ confirmRemoval = false; launchSave() }) { Text("确认另存") } },
        dismissButton = { TextButton({ confirmRemoval = false }) { Text("取消") } })
    success?.let { target ->
        fun dismiss() { success = null; message = null }
        AlertDialog(onDismissRequest = ::dismiss, title = { Text("保存完成") },
            text = { Text(message.orEmpty()) },
            confirmButton = { TextButton({ dismiss(); if (!zip) onOpen(target) else onBack() }) {
                Text(if (zip) "完成" else "打开结果")
            } }, dismissButton = { TextButton(::dismiss) { Text("继续处理") } })
    }
}

@Composable
private fun Choices(labels: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        labels.forEachIndexed { i, label ->
            FilterChip(selected == i, { onSelect(i) }, label = { Text(label) })
        }
    }
}

@Composable
private fun NumericField(title: String, value: String, onValue: (String) -> Unit) {
    OutlinedTextField(value, { if (it.length <= 9 && it.all(Char::isDigit)) onValue(it) },
        label = { Text(title) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = Modifier.fillMaxWidth(), singleLine = true)
}

@Composable
private fun TextInput(title: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(value, onChange, label = { Text(title) }, singleLine = true, modifier = Modifier.fillMaxWidth())
}

@Composable
private fun DecorationSettings(numbering: Boolean, settings: PageDecoration, update: (PageDecoration) -> Unit,
    start: String, onStart: (String) -> Unit, selected: Int) {
    if (numbering) {
        NumericField("起始编号", start, onStart)
        Choices(NumberFormat.entries.map { it.label }, settings.format.ordinal) {
            update(settings.copy(format = NumberFormat.entries[it]))
        }
        val first = start.toIntOrNull()?.takeIf { it in 0..999999 } ?: 1
        val sample = settings.format.text(first, first + selected.coerceAtLeast(1) - 1)
        Text("点选页码位置 · $sample", style = MaterialTheme.typography.titleMedium)
        val labels = listOf("左上", "上中", "右上", "左中", "居中", "右中", "左下", "下中", "右下")
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            repeat(3) { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    repeat(3) { column ->
                        val id = row * 3 + column
                        val active = settings.position == id
                        Box(Modifier.weight(1f).heightIn(min = 48.dp).clip(MaterialTheme.shapes.small)
                            .background(if (active) Ink else Paper).clickable { update(settings.copy(position = id)) },
                            contentAlignment = Alignment.Center) {
                            Text(labels[id], color = if (active) Color.White else MutedInk)
                        }
                    }
                }
            }
        }
    } else {
        TextInput("页眉", settings.header) { update(settings.copy(header = it)) }
        TextInput("页脚", settings.footer) { update(settings.copy(footer = it)) }
        Choices(listOf("左对齐", "居中", "右对齐"), settings.position % 3) { update(settings.copy(position = it)) }
        Text("页面背景")
        val colors = listOf(null, 0xfff7edcf.toInt(), 0xffe5f2e4.toInt(), 0xffe7f1fb.toInt(), 0xffededed.toInt())
        Choices(listOf("不添加", "米黄", "浅绿", "淡蓝", "浅灰"), colors.indexOf(settings.background)) {
            update(settings.copy(background = colors[it]))
        }
        settings.background?.let { Box(Modifier.fillMaxWidth().height(24.dp).background(Color(it))) }
    }
    Text("字号 · ${settings.size} pt")
    Slider(settings.size.toFloat(), { update(settings.copy(size = it.toInt())) }, valueRange = 8f..32f, steps = 23)
}

@Composable
private fun LayoutSettings(grid: GridLayout, update: (GridLayout) -> Unit, poster: Boolean, selected: Int) {
    val sizes = listOf(2 to 1, 1 to 2, 2 to 2, 2 to 3, 3 to 3, 4 to 4)
    Text("列 × 行", style = MaterialTheme.typography.titleMedium)
    Choices(sizes.map { "${it.first} × ${it.second}" }, sizes.indexOf(grid.columns to grid.rows)) {
        update(grid.copy(columns = sizes[it].first, rows = sizes[it].second))
    }
    Choices(listOf("A4 竖向", "A4 横向"), if (grid.landscape) 1 else 0) { update(grid.copy(landscape = it == 1)) }
    if (poster) {
        Text("拼接重叠 · ${grid.overlap} pt")
        Slider(grid.overlap.toFloat(), { update(grid.copy(overlap = it.toInt())) }, valueRange = 0f..36f)
    }
    val sheets = runCatching { grid.sheets(selected, poster) }.getOrNull()
    val ratio = grid.width / grid.height * if (poster) grid.columns.toFloat() / grid.rows else 1f
    Box(Modifier.fillMaxWidth().height(180.dp).background(Paper, MaterialTheme.shapes.medium), contentAlignment = Alignment.Center) {
        Column(Modifier.padding(10.dp).aspectRatio(ratio), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            repeat(grid.rows) { r ->
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    repeat(grid.columns) { c ->
                        val slot = r * grid.columns + c + 1
                        val used = poster || slot <= selected
                        Box(Modifier.weight(1f).fillMaxHeight().background(if (used) Color.White else Sand),
                            contentAlignment = Alignment.Center) {
                            if (used) Text(slot.toString(), color = Sage, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        }
    }
    if (sheets != null) Text("$selected 页 → $sheets 张 A4", color = Sage)
    Text("用于打印，保留矢量内容和已有外观的标注。表单、链接和书签不再交互。", color = MutedInk,
        style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun InfoSettings(info: PdfInfo, update: (PdfInfo) -> Unit) {
    TextInput("标题", info.title) { update(info.copy(title = it)) }
    TextInput("作者", info.author) { update(info.copy(author = it)) }
    TextInput("主题", info.subject) { update(info.copy(subject = it)) }
    TextInput("关键词", info.keywords) { update(info.copy(keywords = it)) }
    TextInput("创建工具", info.creator) { update(info.copy(creator = it)) }
    TextInput("生成程序", info.producer) { update(info.copy(producer = it)) }
    if (info.hasXmp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(info.removeXmp, { update(info.copy(removeXmp = it)) })
            Text("同时移除原有 XMP 元数据")
        }
        Text("保留 XMP 时，部分阅读器可能仍会显示其中的旧信息。", color = MutedInk, style = MaterialTheme.typography.bodySmall)
    }
    OutlinedButton(onClick = { update(PdfInfo(hasXmp = info.hasXmp, removeXmp = info.removeXmp)) }) { Text("清空以上字段") }
}
