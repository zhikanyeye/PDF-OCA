package com.zhikanyeye.pdfoca.pdf

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.zhikanyeye.pdfoca.documents.readImageForPdf
import com.zhikanyeye.pdfoca.documents.withPdfDocument
import com.zhikanyeye.pdfoca.ocr.OfflineOcr
import com.zhikanyeye.pdfoca.ocr.searchableLine
import kotlinx.coroutines.*

@Composable
internal fun ScanEditDialog(uri: Uri, page: PageEdit, prior: PdfScanEdit?, onDismiss: () -> Unit,
    onApply: (PdfScanEdit) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val renderer = remember { PdfRendererService(context) }
    val engine = remember { PdfPageEngine(context) }
    DisposableEffect(renderer) { onDispose { renderer.close() } }
    var original by remember { mutableStateOf<Bitmap?>(null) }
    var preview by remember { mutableStateOf<Bitmap?>(null) }
    var lines by remember { mutableStateOf<List<ScanTextPlacement>>(emptyList()) }
    var values by remember { mutableStateOf<Map<Int, String>>(emptyMap()) }
    var pictures by remember { mutableStateOf(prior?.pictures.orEmpty()) }
    var selected by remember { mutableStateOf<Int?>(null) }
    var pictureMode by remember { mutableStateOf(false) }
    var pictureArea by remember { mutableStateOf<CropRect?>(null) }
    var start by remember { mutableStateOf<Offset?>(null) }
    var end by remember { mutableStateOf<Offset?>(null) }
    var allText by remember { mutableStateOf(false) }
    var mode by remember { mutableStateOf("正在读取扫描页…") }
    var busy by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var staged by remember { mutableStateOf<PdfScanEdit?>(null) }

    fun edits() = lines.mapIndexedNotNull { index, line ->
        val value = values[index]
        if (pictures.any { image -> line.rect.left < image.rect.right && line.rect.right > image.rect.left &&
                line.rect.top < image.rect.bottom && line.rect.bottom > image.rect.top }) null
        else if (value != null || allText) line.copy(text = value ?: line.text) else null
    }

    LaunchedEffect(uri, page) {
        try {
            withContext(Dispatchers.IO) {
                withPdfDocument(context, uri) { doc ->
                    val source = doc.getPage(page.sourceIndex)
                    require(source.annotations.isEmpty()) { "含表单或批注的页暂不能重建为扫描编辑页" }
                }
                val analysis = inspectOriginalPage(context, uri, page)
                require(analysis.objects.any { it.isImage && (it.bounds.right - it.bounds.left) * (it.bounds.bottom - it.bounds.top) >= .40f } &&
                    analysis.text.none { it.bounds != null }) { "请使用扫描页或图片 PDF。已有原生文字的页面请用「点选原文」。" }
            }
            val bitmap = renderer.renderPage(uri, page.sourceIndex, 2600, page.rotation)
            original = bitmap
            mode = "正在定位扫描文字…"
            val ocr = OfflineOcr.create(context, true)
            try {
                lines = ocr.recognize(bitmap).results.mapNotNull { result ->
                    val line = result.searchableLine(bitmap.width, bitmap.height)
                    val l = line.left.coerceIn(0f, 1f)
                    val t = line.top.coerceIn(0f, 1f)
                    val r = line.right.coerceIn(0f, 1f)
                    val b = line.bottom.coerceIn(0f, 1f)
                    if (l < r && t < b && result.text.isNotBlank()) ScanTextPlacement(CropRect(l, t, r, b), result.text) else null
                }
            } finally { ocr.close() }
            if (prior != null) values = lines.mapIndexedNotNull { index, line ->
                prior.lines.firstOrNull { it.rect == line.rect }?.let { index to it.text }
            }.toMap()
        } catch (e: CancellationException) { throw e
        } catch (e: Exception) { error = e.message ?: "无法识别扫描页" }
        finally { busy = false }
    }
    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { picked ->
        val rect = pictureArea
        if (picked != null && rect != null) scope.launch {
            busy = true; mode = "正在读取替换图片…"; error = null
            try {
                val bytes = withContext(Dispatchers.IO) { readImageForPdf(context, picked, 2400) }
                pictures = pictures.filterNot { it.rect == rect } + ScanImagePlacement(rect, bytes)
                preview = null
                staged = null
            } catch (e: CancellationException) { throw e
            } catch (e: Exception) { error = e.message ?: "无法读取图片" }
            finally { busy = false }
        }
    }
    fun area(): CropRect? {
        val a = start ?: return null
        val b = end ?: return null
        val left = minOf(a.x, b.x); val right = maxOf(a.x, b.x)
        val top = minOf(a.y, b.y); val bottom = maxOf(a.y, b.y)
        return if (right - left >= .012f && bottom - top >= .012f) CropRect(left, top, right, bottom) else null
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().systemBarsPadding().imePadding().padding(horizontal = 14.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(onClick = onDismiss) { Text("关闭") }
                    TextButton(enabled = !busy && (values.isNotEmpty() || pictures.isNotEmpty() || allText) && original != null, onClick = {
                        scope.launch {
                            busy = true; mode = "正在重建 PDF 页面…"; error = null
                            try {
                                val edit = staged ?: withContext(Dispatchers.IO) {
                                    buildScanEdit(requireNotNull(original), page, edits(), pictures)
                                }
                                if (staged != null) onApply(edit)
                                else {
                                    preview = renderLivePdfPage(context, engine, uri, page, listOf(edit), null, 1550).single()
                                    staged = edit
                                }
                            } catch (e: CancellationException) { throw e
                            } catch (e: Exception) { error = e.message ?: "无法重建页面" }
                            finally { busy = false }
                        }
                    }) { Text(if (staged != null) "应用到 PDF" else "预览改动") }
                }
                Text("编辑扫描页", style = MaterialTheme.typography.titleLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(!pictureMode, { pictureMode = false; preview = null; staged = null }, label = { Text("点选文字") }, enabled = !busy)
                    FilterChip(pictureMode, { pictureMode = true; preview = null; staged = null }, label = { Text("框选图片") }, enabled = !busy)
                }
                if (busy) { LinearProgressIndicator(Modifier.fillMaxWidth()); Text(mode, style = MaterialTheme.typography.bodySmall) }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                Box(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 8.dp)) {
                    (preview ?: original)?.let { image ->
                        val pageModifier = Modifier.fillMaxWidth().aspectRatio(image.width.toFloat() / image.height)
                        Box(pageModifier) {
                            Image(image.asImageBitmap(), "正在编辑的扫描页", Modifier.fillMaxSize())
                            if (preview == null && !busy) {
                                val gesture = if (pictureMode) Modifier.pointerInput(Unit) {
                                    fun norm(p: Offset) = Offset((p.x / size.width).coerceIn(0f, 1f), (p.y / size.height).coerceIn(0f, 1f))
                                    detectDragGestures(onDragStart = { start = norm(it); end = start }, onDragEnd = {
                                        pictureArea = area(); start = null; end = null
                                    }, onDragCancel = { start = null; end = null }) { change, _ ->
                                        change.consume(); end = norm(change.position)
                                    }
                                } else Modifier.pointerInput(lines) {
                                    detectTapGestures { point ->
                                        val x = point.x / size.width
                                        val y = point.y / size.height
                                        selected = lines.indices.filter { index ->
                                            val b = lines[index].rect
                                            x in b.left..b.right && y in (b.top - .006f)..(b.bottom + .006f)
                                        }.minByOrNull { index -> kotlin.math.abs((lines[index].rect.top + lines[index].rect.bottom) / 2 - y) }
                                    }
                                }
                                Canvas(Modifier.matchParentSize().then(gesture)) {
                                    fun outline(rect: CropRect, color: Color) {
                                        drawRect(color, Offset(rect.left * size.width, rect.top * size.height),
                                            Size((rect.right - rect.left) * size.width, (rect.bottom - rect.top) * size.height),
                                            style = Stroke(1.5.dp.toPx()))
                                    }
                                    if (pictureMode) {
                                        pictures.forEach { outline(it.rect, Color(0xFF267A9C)) }
                                        (area() ?: pictureArea)?.let { outline(it, Color.Red) }
                                    } else lines.forEachIndexed { index, line ->
                                        outline(line.rect, if (selected == index || index in values) Color.Red else Color(0xFF267A9C).copy(alpha = .66f))
                                    }
                                }
                            }
                        }
                    }
                }
                if (preview != null) {
                    Text("这是导出预览。应用后可在阅读器保存为新 PDF。", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { preview = null; staged = null }) { Text("继续编辑") }
                } else if (pictureMode) {
                    Text("拖出插图区域，选择新图片。仅替换框内区域。", style = MaterialTheme.typography.bodySmall)
                    Row {
                        TextButton(enabled = !busy && pictureArea != null, onClick = { pickImage.launch(arrayOf("image/*")) }) { Text("选择替换图") }
                        TextButton(enabled = !busy && pictures.isNotEmpty(), onClick = { pictures = pictures.dropLast(1) }) { Text("撤销上次换图") }
                    }
                } else {
                    selected?.let { index ->
                        OutlinedTextField(values[index] ?: lines[index].text, { values = values + (index to it); staged = null; error = null },
                            enabled = !busy, singleLine = true, modifier = Modifier.fillMaxWidth(), label = { Text("扫描文字（清空即删除）") })
                    }
                    Row {
                        Checkbox(allText, { allText = it; staged = null }, enabled = !busy && lines.isNotEmpty())
                        Text("将全部识别行转成可编辑文字", Modifier.padding(top = 14.dp), style = MaterialTheme.typography.bodySmall)
                    }
                    Text(if (lines.isEmpty()) "未检测到文字，也可以切换到框选图片。"
                        else "默认只重建修改过的行。字体近似，请先核对预览。",
                        Modifier.padding(bottom = 8.dp), style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}
