@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package com.zhikanyeye.pdfoca.pdf

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlin.math.hypot

private enum class SplitMode(val label: String) { GRID("固定等分"), RATIO("比例分割"), LINE("自由画线"), CROP("裁剪") }

@Composable
fun PageSplitWorkspace(uri: Uri, pages: List<PageEdit>, initialPageId: Long, renderer: PdfRendererService,
    initialSelection: Set<Long> = setOf(initialPageId),
    onDismiss: () -> Unit, onApply: (List<PageSplitRequest>) -> Unit) {
    BackHandler(onBack = onDismiss)
    var previewIndex by remember { mutableIntStateOf(pages.indexOfFirst { it.id == initialPageId && it.id in initialSelection }.takeIf { it >= 0 }
        ?: pages.indexOfFirst { it.id in initialSelection }.coerceAtLeast(0)) }
    var selected by remember { mutableStateOf(initialSelection.intersect(pages.map { it.id }.toSet())) }
    var choosePages by remember { mutableStateOf(false) }
    var mode by remember { mutableStateOf(SplitMode.GRID) }
    var columns by remember { mutableIntStateOf(2) }
    var rows by remember { mutableIntStateOf(1) }
    var leftRight by remember { mutableStateOf(true) }
    var ratio by remember { mutableFloatStateOf(.5f) }
    var cuts by remember { mutableStateOf<List<SplitLine>>(emptyList()) }
    var redo by remember { mutableStateOf<List<SplitLine>>(emptyList()) }
    var crop by remember { mutableStateOf(CropRect(.05f, .05f, .95f, .95f)) }
    var bitmap by remember { mutableStateOf<Bitmap?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var draft by remember { mutableStateOf<SplitLine?>(null) }
    var draggedEndpoint by remember { mutableIntStateOf(-1) }
    val page = pages[previewIndex]
    LaunchedEffect(uri, page.sourceIndex, page.rotation) {
        bitmap = null
        error = null
        try { bitmap = renderer.renderPage(uri, page.sourceIndex, 1500, page.rotation)
        } catch (e: CancellationException) { throw e
        } catch (e: Exception) { error = e.message ?: "页面加载失败" }
    }
    val computed = remember(mode, columns, rows, ratio, leftRight, cuts, crop) {
        runCatching {
            when (mode) {
                SplitMode.GRID -> SplitGeometry.grid(columns, rows)
                SplitMode.RATIO -> if (leftRight) listOf(SplitGeometry.rectangle(0f, 0f, ratio, 1f), SplitGeometry.rectangle(ratio, 0f, 1f, 1f))
                    else listOf(SplitGeometry.rectangle(0f, 0f, 1f, ratio), SplitGeometry.rectangle(0f, ratio, 1f, 1f))
                SplitMode.LINE -> SplitGeometry.split(cuts)
                SplitMode.CROP -> listOf(SplitGeometry.rectangle(crop.left, crop.top, crop.right, crop.bottom))
            }
        }
    }
    val regions = computed.getOrDefault(emptyList())
    val valid = selected.isNotEmpty() && regions.isNotEmpty() && (mode != SplitMode.LINE || cuts.isNotEmpty())
    Scaffold(topBar = {
        TopAppBar(title = { Text("裁剪与分割") }, navigationIcon = {
            IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, "取消") }
        }, actions = { TextButton(enabled = valid, onClick = {
            onApply(pages.filter { it.id in selected }.map { PageSplitRequest(it.sourceIndex, emptyList(), it.id, regions) })
        }) { Text("应用 ${selected.size} 页") } })
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { choosePages = true }) { Text("选择页面 · 已选 ${selected.size}/${pages.size}") }
                Spacer(Modifier.weight(1f))
                IconButton(enabled = previewIndex > 0, onClick = { previewIndex-- }) { Icon(Icons.Default.ChevronLeft, "预览上一页") }
                Text("${previewIndex + 1}")
                IconButton(enabled = previewIndex < pages.lastIndex, onClick = { previewIndex++ }) { Icon(Icons.Default.ChevronRight, "预览下一页") }
            }
            Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = page.id in selected, onCheckedChange = { checked -> selected = if (checked) selected + page.id else selected - page.id })
                Text("将第 ${previewIndex + 1} 页加入分割")
            }
            BoxWithConstraints(Modifier.fillMaxWidth().weight(1f).background(MaterialTheme.colorScheme.surfaceVariant).padding(12.dp), contentAlignment = Alignment.Center) {
                val image = bitmap
                if (image != null) {
                    val aspect = image.width.toFloat() / image.height
                    val width = minOf(maxWidth.value, maxHeight.value * aspect).dp
                    val height = width / aspect
                    Box(Modifier.size(width, height).clipToBounds()) {
                        Image(image.asImageBitmap(), "分割预览", Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                        regions.forEachIndexed { index, polygon ->
                            val centerX = polygon.map { it.x }.average().toFloat()
                            val centerY = polygon.map { it.y }.average().toFloat()
                            Surface(Modifier.offset(width * centerX - 12.dp, height * centerY - 12.dp),
                                shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.primary) {
                                Text("${index + 1}", Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                                    style = MaterialTheme.typography.labelMedium)
                            }
                        }
                        Canvas(Modifier.fillMaxSize().pointerInput(mode, cuts, crop) {
                            fun point(offset: Offset) = SplitPoint((offset.x / size.width).coerceIn(0f, 1f), (offset.y / size.height).coerceIn(0f, 1f))
                            detectDragGestures(
                                onDragStart = { offset ->
                                    if (mode == SplitMode.LINE) {
                                        draggedEndpoint = cuts.flatMap { listOf(it.start, it.end) }.indexOfFirst {
                                            hypot(it.x * size.width - offset.x, it.y * size.height - offset.y) < 24.dp.toPx()
                                        }
                                        draft = if (draggedEndpoint >= 0) cuts[draggedEndpoint / 2] else SplitLine(point(offset), point(offset))
                                    } else if (mode == SplitMode.CROP) draft = SplitLine(point(offset), point(offset))
                                },
                                onDragEnd = {
                                    draft?.let { line ->
                                        if (mode == SplitMode.LINE && hypot(line.start.x - line.end.x, line.start.y - line.end.y) > .02f) {
                                            val next = if (draggedEndpoint >= 0) cuts.toMutableList().apply { set(draggedEndpoint / 2, line) } else cuts + line
                                            if (next.size <= 12 && runCatching { SplitGeometry.split(next) }.isSuccess) { cuts = next; redo = emptyList() }
                                            else error = "最多 12 条线、64 个区域，请撤销后重试"
                                        } else if (mode == SplitMode.CROP) {
                                            val l = minOf(line.start.x, line.end.x); val t = minOf(line.start.y, line.end.y)
                                            val r = maxOf(line.start.x, line.end.x); val b = maxOf(line.start.y, line.end.y)
                                            if (r - l > .02f && b - t > .02f) crop = CropRect(l, t, r, b)
                                        }
                                    }
                                    draft = null; draggedEndpoint = -1
                                }, onDragCancel = { draft = null; draggedEndpoint = -1 }
                            ) { change, _ ->
                                if (mode == SplitMode.LINE || mode == SplitMode.CROP) {
                                    change.consume()
                                    draft = draft?.let { line ->
                                        if (draggedEndpoint >= 0 && draggedEndpoint % 2 == 0) line.copy(start = point(change.position)) else line.copy(end = point(change.position))
                                    }
                                }
                            }
                        }) {
                            regions.forEachIndexed { index, polygon ->
                                val path = Path().apply {
                                    polygon.forEachIndexed { i, p -> if (i == 0) moveTo(p.x * size.width, p.y * size.height) else lineTo(p.x * size.width, p.y * size.height) }; close()
                                }
                                val color = listOf(Color(0xFF315C9B), Color(0xFF008577), Color(0xFFB36636))[index % 3]
                                drawPath(path, color.copy(alpha = .1f)); drawPath(path, color, style = Stroke(1.5.dp.toPx()))
                            }
                            fun drawCut(line: SplitLine, active: Boolean) {
                                val start = Offset(line.start.x * size.width, line.start.y * size.height)
                                val end = Offset(line.end.x * size.width, line.end.y * size.height)
                                val direction = end - start
                                drawLine(if (active) Color(0xFFF07855) else Color(0xFF315C9B), start - direction * 100f, end + direction * 100f, 2.dp.toPx())
                                drawCircle(Color.White, 6.dp.toPx(), start); drawCircle(Color(0xFFF07855), 4.dp.toPx(), start)
                                drawCircle(Color.White, 6.dp.toPx(), end); drawCircle(Color(0xFFF07855), 4.dp.toPx(), end)
                            }
                            if (mode == SplitMode.LINE) cuts.forEachIndexed { i, cut -> if (draggedEndpoint / 2 != i || draggedEndpoint < 0) drawCut(cut, false) }
                            draft?.let { if (mode == SplitMode.LINE) drawCut(it, true) }
                        }
                    }
                } else if (error != null) Text(error!!) else CircularProgressIndicator()
            }
            Surface(tonalElevation = 3.dp) {
                Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp).animateContentSize()) {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SplitMode.entries.forEach { item -> FilterChip(mode == item, { mode = item; draft = null }, label = { Text(item.label) }) }
                    }
                    when (mode) {
                        SplitMode.GRID -> {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("列 $columns")
                                IconButton(enabled = columns > 1, onClick = { columns-- }) { Icon(Icons.Default.Remove, "减少列") }
                                IconButton(enabled = columns < 8, onClick = { columns++ }) { Icon(Icons.Default.Add, "增加列") }
                                Spacer(Modifier.weight(1f)); Text("行 $rows")
                                IconButton(enabled = rows > 1, onClick = { rows-- }) { Icon(Icons.Default.Remove, "减少行") }
                                IconButton(enabled = rows < 8, onClick = { rows++ }) { Icon(Icons.Default.Add, "增加行") }
                            }
                        }
                        SplitMode.RATIO -> {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(leftRight, { leftRight = true }, label = { Text("左右") })
                                FilterChip(!leftRight, { leftRight = false }, label = { Text("上下") })
                                TextButton(onClick = { ratio = 1f / 3f }) { Text("1∶2") }
                                TextButton(onClick = { ratio = .5f }) { Text("1∶1") }
                                TextButton(onClick = { ratio = 2f / 3f }) { Text("2∶1") }
                            }
                            Slider(ratio, { ratio = it }, valueRange = .05f.. .95f)
                            Text("${(ratio * 100).toInt()}% / ${(100 - ratio * 100).toInt()}%")
                        }
                        SplitMode.LINE -> {
                            Text("任意角度连续画线，直线延伸至页边。拖动端点可调整方向。", style = MaterialTheme.typography.bodySmall)
                            Row {
                                TextButton(enabled = cuts.isNotEmpty(), onClick = { redo = redo + cuts.last(); cuts = cuts.dropLast(1) }) { Text("撤销") }
                                TextButton(enabled = redo.isNotEmpty(), onClick = { cuts = cuts + redo.last(); redo = redo.dropLast(1) }) { Text("重做") }
                                TextButton(enabled = cuts.isNotEmpty(), onClick = { cuts = emptyList(); redo = emptyList() }) { Text("清空") }
                            }
                        }
                        SplitMode.CROP -> Text("在页面上拖出保留区域，可重新拖动调整。", style = MaterialTheme.typography.bodySmall)
                    }
                    Text(computed.exceptionOrNull()?.message ?: "选中页每页分成 ${regions.size} 份 · 选中部分输出 ${regions.size * selected.size} 页", style = MaterialTheme.typography.labelMedium)
                    if (error != null && bitmap != null) Text(error!!, color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
    if (choosePages) AlertDialog(onDismissRequest = { choosePages = false }, title = { Text("选择分割页面") }, text = {
        Column {
            Row {
                TextButton(onClick = { selected = pages.map { it.id }.toSet() }) { Text("全选") }
                TextButton(onClick = { selected = emptySet() }) { Text("全不选") }
                TextButton(onClick = { selected = pages.map { it.id }.filter { it !in selected }.toSet() }) { Text("反选") }
            }
            LazyColumn(Modifier.heightIn(max = 360.dp)) {
                itemsIndexed(pages, key = { _, p -> p.id }) { index, p ->
                    Row(Modifier.fillMaxWidth().clickable { selected = if (p.id in selected) selected - p.id else selected + p.id }, verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(p.id in selected, onCheckedChange = null)
                        Text("第 ${index + 1} 页", Modifier.weight(1f))
                        TextButton(onClick = { previewIndex = index; choosePages = false }) { Text("预览") }
                    }
                }
            }
        }
    }, confirmButton = { TextButton(onClick = { choosePages = false }) { Text("完成 · ${selected.size} 页") } })
}
