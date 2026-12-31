@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package com.zhikanyeye.pdfoca.pdf

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.zIndex
import kotlinx.coroutines.delay
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import com.zhikanyeye.pdfoca.ui.*
import kotlinx.coroutines.CancellationException

@Composable
internal fun PageOrganizerWorkspace(uri: Uri, pages: List<PageEdit>, initialPageId: Long, renderer: PdfRendererService,
    engine: PdfPageEngine, revision: PdfRevision,
    onBack: () -> Unit, onDelete: (Set<Long>) -> Unit, onDuplicate: (Set<Long>) -> Unit,
    onOrder: (List<Int>) -> Unit, onRotate: (Set<Long>) -> Unit, onMove: (Long, Int) -> Unit, onSplit: (Set<Long>) -> Unit) {
    val context = LocalContext.current
    var selected by remember { mutableStateOf(setOf(initialPageId)) }
    var showDelete by remember { mutableStateOf(false) }
    val grid = rememberLazyGridState()
    var origin by remember { mutableIntStateOf(-1) }
    var target by remember { mutableIntStateOf(-1) }
    var finger by remember { mutableStateOf(Offset.Zero) }
    var grip by remember { mutableStateOf(Offset.Zero) }
    val move by rememberUpdatedState(onMove)

    fun nearest(point: Offset): LazyGridItemInfo? {
        val info = grid.layoutInfo
        val y = point.y - info.beforeContentPadding
        return info.visibleItemsInfo.minByOrNull {
            val dx = it.offset.x + it.size.width / 2f - point.x
            val dy = it.offset.y + it.size.height / 2f - y
            dx * dx + dy * dy
        }
    }
    fun endDrag() { origin = -1; target = -1 }
    LaunchedEffect(origin) {
        if (origin < 0) return@LaunchedEffect
        while (true) {
            val height = grid.layoutInfo.viewportSize.height.toFloat()
            val edge = height * .14f
            val distance = when {
                finger.y < edge -> finger.y - edge
                finger.y > height - edge -> finger.y - (height - edge)
                else -> 0f
            }
            if (distance != 0f) {
                grid.scrollBy(distance.coerceIn(-edge, edge) * .2f)
                target = nearest(finger)?.index ?: target
            }
            delay(20)
        }
    }
    var showOrder by remember { mutableStateOf(false) }
    BackHandler(onBack = onBack)
    if (showOrder) PageOrderDialog(pages.size, onDismiss = { showOrder = false }) {
        onOrder(it)
        showOrder = false
    }
    LaunchedEffect(pages) { selected = selected.intersect(pages.map { it.id }.toSet()) }
    Scaffold(containerColor = Paper, topBar = {
        TopAppBar(title = { Text("整理页面", style = MaterialTheme.typography.titleLarge) }, navigationIcon = {
            IconButton(onClick = onBack) { Icon(Icons.Outlined.ArrowBack, "返回") }
        }, actions = {
            TextButton(onClick = { showOrder = true }) { Text("输入页序") }
            TextButton(onClick = { selected = if (selected.size == pages.size) emptySet() else pages.map { it.id }.toSet() }) { Text(if (selected.size == pages.size) "全不选" else "全选") } },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = Paper))
    }, bottomBar = {
        Surface(color = Color.White) {
            Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if (origin >= 0) "松开将第 ${origin + 1} 页移至第 ${target + 1} 页"
                    else "${pages.size} 页 · 已选 ${selected.size} 页 · 长按拖动排序", style = MaterialTheme.typography.labelLarge, color = MutedInk)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    OrganizerAction("旋转", Icons.Outlined.RotateRight, selected.isNotEmpty()) { onRotate(selected) }
                    OrganizerAction("复制", Icons.Outlined.ContentCopy, selected.isNotEmpty()) { onDuplicate(selected) }
                    OrganizerAction("分割", Icons.Outlined.ContentCut, selected.isNotEmpty()) { onSplit(selected) }
                    OrganizerAction("删除", Icons.Outlined.DeleteOutline, selected.isNotEmpty() && selected.size < pages.size) { showDelete = true }
                }
                if (selected.size == 1) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    val id = selected.first()
                    val index = pages.indexOfFirst { it.id == id }
                    TextButton(enabled = index > 0, onClick = { onMove(id, -1) }) { Icon(Icons.Outlined.ArrowUpward, null, Modifier.size(16.dp)); Text("向前移动") }
                    TextButton(enabled = index < pages.lastIndex, onClick = { onMove(id, 1) }) { Icon(Icons.Outlined.ArrowDownward, null, Modifier.size(16.dp)); Text("向后移动") }
                }
            }
        }
    }) { padding ->
        LazyVerticalGrid(columns = GridCells.Adaptive(128.dp), state = grid,
            modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp)
                .pointerInput(pages) {
                    detectDragGesturesAfterLongPress(
                        onDragStart = { point ->
                            val item = nearest(point)
                            if (item != null) {
                                val relative = point - Offset(item.offset.x.toFloat(),
                                    (item.offset.y + grid.layoutInfo.beforeContentPadding).toFloat())
                                if (relative.x in 0f..item.size.width.toFloat() && relative.y in 0f..item.size.height.toFloat()) {
                                    origin = item.index
                                    target = origin
                                    finger = point
                                    grip = relative
                                    selected = setOf(pages[origin].id)
                                }
                            }
                        },
                        onDrag = { change, _ ->
                            if (origin >= 0) {
                                change.consume()
                                finger = change.position
                                target = nearest(finger)?.index ?: target
                            }
                        },
                        onDragCancel = { endDrag() },
                        onDragEnd = {
                            if (origin >= 0 && target >= 0 && target != origin) move(pages[origin].id, target - origin)
                            endDrag()
                        })
                }, contentPadding = PaddingValues(vertical = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            itemsIndexed(pages, key = { _, page -> page.id }) { index, page ->
                val content = revision.forPage(page)
                val split = revision.splits[page.id]
                var bitmap by remember(uri, page, content, split) { mutableStateOf<Bitmap?>(null) }
                var error by remember(uri, page, content, split) { mutableStateOf(false) }
                LaunchedEffect(uri, page, content, split) {
                    try {
                        bitmap = if (content.isEmpty() && split == null) {
                            renderer.renderPage(uri, page.sourceIndex, 460, page.rotation)
                        } else {
                            renderLivePdfPage(context, engine, uri, page, content, split, 460, firstOnly = true).first()
                        }
                    } catch (e: CancellationException) { throw e
                    } catch (e: Exception) { error = true }
                }
                val moving = origin == index
                Column(modifier = Modifier.zIndex(if (moving) 1f else 0f).graphicsLayer {
                    if (moving) {
                        grid.layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }?.let { item ->
                            translationX = finger.x - grip.x - item.offset.x
                            translationY = finger.y - grip.y - item.offset.y - grid.layoutInfo.beforeContentPadding
                        }
                        alpha = .72f
                        scaleX = .92f
                        scaleY = .92f
                    }
                }, horizontalAlignment = Alignment.CenterHorizontally) {
                    Surface(shape = MaterialTheme.shapes.medium, color = Color.White,
                        border = if (index == target && !moving) androidx.compose.foundation.BorderStroke(3.dp, Sage)
                        else androidx.compose.foundation.BorderStroke(if (page.id in selected) 2.dp else 1.dp,
                            if (page.id in selected) Coral else Color(0xFFE2E4DA)),
                        modifier = Modifier.fillMaxWidth().aspectRatio(.72f).clickable { selected = if (page.id in selected) selected - page.id else selected + page.id }) {
                        Box(Modifier.padding(8.dp), contentAlignment = Alignment.Center) {
                            bitmap?.let { Image(it.asImageBitmap(), "第 ${index + 1} 页", Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
                                ?: if (error) Icon(Icons.Outlined.BrokenImage, "预览失败", tint = MutedInk) else CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                            Checkbox(page.id in selected, onCheckedChange = null, modifier = Modifier.align(Alignment.TopEnd))
                        }
                    }
                    val parts = split?.outputCount ?: 1
                    val label = if (parts > 1) "${index + 1} · 分为 $parts 页" else "${index + 1}"
                    Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp), color = if (page.id in selected) Coral else Ink)
                }
            }
        }
    }
    if (showDelete) AlertDialog(onDismissRequest = { showDelete = false }, title = { Text("删除 ${selected.size} 页？") },
        text = { Text("修改会在保存导出后写入新 PDF。") },
        confirmButton = { TextButton(onClick = { showDelete = false; onDelete(selected) }) { Text("删除页面") } },
        dismissButton = { TextButton(onClick = { showDelete = false }) { Text("取消") } })
}

@Composable
private fun OrganizerAction(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, enabled: Boolean, action: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        FilledTonalIconButton(onClick = action, enabled = enabled, shape = MaterialTheme.shapes.medium) { Icon(icon, label) }
        Text(label, style = MaterialTheme.typography.labelMedium, color = if (enabled) Ink else MutedInk)
    }
}

@Composable
internal fun PageOrderDialog(pageCount: Int, onDismiss: () -> Unit, onApply: (List<Int>) -> Unit) {
    var input by remember { mutableStateOf("") }
    val order = remember(input, pageCount) { runCatching { parsePageOrder(input, pageCount) } }
    val pages = order.getOrNull()
    val distinct = remember(pages) { pages?.toSet()?.size ?: 0 }
    val omitted = pageCount - distinct
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("输入页序") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("按当前页码排列，重复的页会复制，未列出的页会移除。可用 3-1 倒序排列。")
                OutlinedTextField(input, { input = it }, label = { Text("新页序 · 当前共 $pageCount 页") },
                    placeholder = { Text("例如 3,1,1,2") }, maxLines = 3, modifier = Modifier.fillMaxWidth(),
                    isError = input.isNotBlank() && pages == null)
                if (pages != null) {
                    Text(pages.joinToString("  →  ", limit = 10, truncated = "…") { (it + 1).toString() }, color = Ink)
                    Text("结果 ${pages.size} 页 · 复制 ${pages.size - distinct} 页 · 移除 $omitted 页",
                        color = if (omitted > 0) MaterialTheme.colorScheme.error else Sage)
                } else if (input.isNotBlank()) {
                    Text(order.exceptionOrNull()?.message.orEmpty(), color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(enabled = pages != null, onClick = { pages?.let(onApply) }) {
                Text(if (pages != null && omitted > 0) "移除 $omitted 页并应用" else "应用页序")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}
