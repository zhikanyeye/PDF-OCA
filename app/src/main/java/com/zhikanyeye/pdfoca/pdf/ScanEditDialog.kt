package com.zhikanyeye.pdfoca.pdf

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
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

private enum class ScanMode(val title: String) { TEXT("点选文字"), REGION("框选改字"), IMAGE("框选图片") }
private data class ScanDraft(val lines: List<ScanTextPlacement>, val changes: Map<Int, String>,
    val pictures: List<ScanImagePlacement>, val convertAll: Boolean = false)

private fun CropRect.overlaps(other: CropRect) =
    left < other.right && other.left < right && top < other.bottom && other.top < bottom

private fun ScanDraft.build(image: Bitmap, page: PageEdit): PdfScanEdit {
    val visible = mutableListOf<ScanTextPlacement>()
    val hidden = mutableListOf<ScanTextPlacement>()
    lines.forEachIndexed { i, line ->
        if (pictures.any { it.rect.overlaps(line.rect) }) return@forEachIndexed
        if (i in changes || convertAll) visible += line.copy(text = changes[i] ?: line.text)
        else if (line.text.isNotBlank()) hidden += line
    }
    return buildScanEdit(image, page, visible, pictures).copy(recognized = lines, searchable = hidden)
}

internal suspend fun detectScanLines(context: android.content.Context, bitmap: Bitmap): List<ScanTextPlacement> =
    withContext(Dispatchers.Default) {
        val ocr = OfflineOcr.create(context, true)
        try {
            ocr.recognize(bitmap).results.mapNotNull { result ->
                val line = result.searchableLine(bitmap.width, bitmap.height)
                val l = line.left.coerceIn(0f, 1f)
                val t = line.top.coerceIn(0f, 1f)
                val r = line.right.coerceIn(0f, 1f)
                val b = line.bottom.coerceIn(0f, 1f)
                if (l < r && t < b && result.text.isNotBlank()) ScanTextPlacement(CropRect(l, t, r, b), result.text) else null
            }
        } finally { ocr.close() }
    }

@Composable
internal fun ScanEditDialog(uri: Uri, page: PageEdit, existing: List<PdfContentEdit>, onDismiss: () -> Unit,
    onNative: () -> Unit, onApply: (PdfScanEdit) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val engine = remember { PdfPageEngine(context) }
    val prior = existing.filterIsInstance<PdfScanEdit>().lastOrNull()
    val basePage = page.copy(rotation = prior?.sourceRotation ?: page.rotation)
    var original by remember { mutableStateOf<Bitmap?>(null) }
    var preview by remember { mutableStateOf<Bitmap?>(null) }
    var draft by remember { mutableStateOf(ScanDraft(emptyList(), emptyMap(), emptyList())) }
    var baseline by remember { mutableStateOf(draft) }
    var history by remember { mutableStateOf(emptyList<ScanDraft>()) }
    var selected by remember { mutableStateOf<Int?>(null) }
    var mode by remember { mutableStateOf(ScanMode.TEXT) }
    var area by remember { mutableStateOf<CropRect?>(null) }
    var status by remember { mutableStateOf("正在打开扫描页…") }

    var error by remember { mutableStateOf<String?>(null) }
    var warning by remember { mutableStateOf<String?>(null) }
    var verified by remember { mutableStateOf<ScanDraft?>(null) }
    var staged by remember { mutableStateOf<PdfScanEdit?>(null) }
    var confirmExit by remember { mutableStateOf(false) }
    var mixed by remember { mutableStateOf(false) }
    val busy = status.isNotEmpty()
    val previewing = !busy && original != null && verified != draft && (prior != null || draft != baseline) && error == null
    val ready = !busy && selected == null && verified == draft && staged != null && draft != baseline
    fun close() { if (draft != baseline || selected != null) confirmExit = true else onDismiss() }
    fun update(next: ScanDraft) {
        if (next != draft) {
            history = (history + draft).takeLast(20)
            draft = next
        }
        area = null
        selected = null
        mode = ScanMode.TEXT
    }

    LaunchedEffect(uri, page) {
        try {
            withContext(Dispatchers.IO) {
                withPdfDocument(context, uri) { doc ->
                    require(doc.getPage(page.sourceIndex).annotations.all { it.subtype == "Link" }) {
                        "此页含表单或批注，无法安全重建。请使用点选原文。"
                    }
                }
            }
            val baseEdits = existing.filter { it is PdfNativeTextEdit || it is PdfImageReplacement || it is PdfObjectRemovalEdit }
            val dimension = if (Runtime.getRuntime().maxMemory() < 48L * 1024 * 1024) 1440 else 2200
            val image = if (baseEdits.isEmpty()) PdfRendererService(context).use {
                it.renderPage(uri, page.sourceIndex, dimension, basePage.rotation)
            } else renderLivePdfPage(context, engine, uri, basePage, baseEdits, null, dimension).single()
            original = image
            if (prior == null) {
                mixed = withContext(Dispatchers.IO) {
                    runCatching { inspectOriginalPage(context, uri, page).text.any { it.bounds != null } }.getOrDefault(false)
                }
            }
            status = "正在识别文字位置…"
            val lines = prior?.recognized ?: try { detectScanLines(context, image) }
            catch (e: CancellationException) { throw e }
            catch (_: OutOfMemoryError) { warning = "内存不足，可手动画框改字"; emptyList() }
            catch (e: Exception) { warning = e.message ?: "识别失败，可手动画框"; emptyList() }
            val saved = prior?.lines.orEmpty().associateBy { it.rect }
            val changes = lines.mapIndexedNotNull { i, line -> saved[line.rect]?.let { i to it.text } }.toMap()
            baseline = ScanDraft(lines, changes, prior?.pictures.orEmpty())
            draft = baseline
            if (lines.isEmpty()) mode = ScanMode.REGION
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { error = e.message ?: "无法打开扫描页" }
        finally { status = "" }
    }
    LaunchedEffect(draft, original) {
        val image = original ?: return@LaunchedEffect
        error = null
        verified = null
        staged = null
        if (draft == baseline && prior == null) {
            preview = null
            return@LaunchedEffect
        }
        val request = draft
        try {
            val edit = if (request == baseline && prior != null) prior
                else withContext(Dispatchers.Default) { request.build(image, basePage) }
            ensureActive()
            val rendered = renderLivePdfPage(context, engine, uri, basePage, listOf(edit), null, 1700).single()
            ensureActive()
            if (request != draft) return@LaunchedEffect
            preview = rendered
            staged = edit
            verified = request
        } catch (e: CancellationException) { throw e }
        catch (_: OutOfMemoryError) { error = "重建时内存不足，请减少同时修改的内容" }
        catch (e: Exception) { error = e.message ?: "重建失败，请撤销并调整文字" }

    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { picked ->
        val rect = area
        if (picked != null && rect != null) scope.launch {
            status = "正在读取替换图…"
            try {
                val bytes = withContext(Dispatchers.IO) { readImageForPdf(context, picked, 2200) }
                update(draft.copy(pictures = draft.pictures.filterNot { it.rect.overlaps(rect) } + ScanImagePlacement(rect, bytes)))
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { error = e.message ?: "无法读取图片" }
            finally { status = "" }
        }
    }
    Dialog(onDismissRequest = ::close, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().systemBarsPadding().imePadding().padding(horizontal = 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(::close) { Icon(Icons.Default.Close, "关闭扫描编辑") }
                    Text("编辑扫描页", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    IconButton(enabled = history.isNotEmpty() && !busy && selected == null, onClick = {
                        draft = history.last(); history = history.dropLast(1); area = null
                    }) { Icon(Icons.Default.Undo, "撤销扫描修改") }
                    if (ready) {
                        TextButton(onClick = { staged?.let(onApply) }) { Text("完成") }
                    } else if (previewing) {
                        CircularProgressIndicator(Modifier.padding(12.dp).size(22.dp), strokeWidth = 2.dp)
                    }
                }
                if (busy || previewing) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(if (busy) status else "正在更新，预览就绪后可点完成", style = MaterialTheme.typography.bodySmall)
                }
                if (!busy && selected == null && original != null) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        ScanMode.entries.forEach { choice ->
                            FilterChip(mode == choice, { mode = choice; area = null }, label = { Text(choice.title) })
                        }
                    }
                    Text(when (mode) {
                        ScanMode.TEXT -> "点框改字 · 双指放大 · 已定位 ${draft.lines.size} 行"
                        ScanMode.REGION -> "拖框圈住要改的字，输入替换内容或删除。"
                        ScanMode.IMAGE -> "拖框选择图片范围，再选择新图。"
                    }, style = MaterialTheme.typography.bodySmall)
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                if (original == null && !busy) TextButton(onClick = onNative) { Text("点选原文") }
                Box(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 6.dp)) {
                    (preview ?: original)?.let { image ->
                        if (mode == ScanMode.TEXT) {
                            val boxes = remember(draft) { draft.lines.mapIndexedNotNull { i, line ->
                                if (draft.pictures.any { it.rect.overlaps(line.rect) }) null else
                                    PdfOriginalObject(i, "scan", (draft.changes[i] ?: line.text).ifBlank { "已删除" },
                                        line.rect, false, "", line.text)
                            } }
                            OriginalPageCanvas(image, boxes, (draft.changes.keys + listOfNotNull(selected)).mapTo(mutableSetOf()) { "scan:$it" }) {
                                if (!busy && selected == null) selected = it.index
                            }
                        } else ScanRegion(image, area) { rect ->
                            area = rect
                            if (mode == ScanMode.REGION) {
                                if (draft.pictures.any { it.rect.overlaps(rect) }) {
                                    error = "框选区域与替换图片重叠，请重新选择"
                                } else selected = draft.lines.size
                            }
                        }
                    }
                }
                val index = selected
                if (index != null) key(index) {
                    val line = draft.lines.getOrNull(index)
                    ReplacementPanel(line?.text ?: "手动框选区域", draft.changes[index] ?: line?.text.orEmpty(),
                        {}, { selected = null; area = null }) { replacement ->
                        if (line != null) update(draft.copy(changes = draft.changes + (index to replacement)))
                        else area?.let { rect ->
                            val kept = draft.lines.indices.filterNot { draft.lines[it].rect.overlaps(rect) }
                            val next = kept.map { draft.lines[it] } + ScanTextPlacement(rect, "")
                            val values = kept.mapIndexedNotNull { i, old -> draft.changes[old]?.let { i to it } }.toMap()
                            update(draft.copy(lines = next, changes = values + (kept.size to replacement)))
                        }
                    }
                } else if (!busy && original != null) {
                    if (mode == ScanMode.IMAGE) {
                        Button(enabled = area != null, onClick = { picker.launch(arrayOf("image/*")) }) { Text("选择替换图") }
                    } else if (draft.lines.isNotEmpty()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(draft.convertAll, { update(draft.copy(convertAll = it)) })
                            Text("全部转为可编辑文字（字体近似）", style = MaterialTheme.typography.bodySmall)
                        }
                    } else Text(warning ?: "没有识别出文字，请手动画框。", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
    if (mixed) AlertDialog(onDismissRequest = onDismiss, title = { Text("这一页已有原生文字") },
        text = { Text("扫描编辑会把整页重建为图像背景和 OCR 文字，原字体及部分排版可能改变。修改原生文字建议用点选原文。") },
        confirmButton = { TextButton(onClick = { mixed = false }) { Text("继续扫描编辑") } },
        dismissButton = { TextButton(onClick = onNative) { Text("点选原文") } })
    if (confirmExit) AlertDialog(onDismissRequest = { confirmExit = false }, title = { Text("放弃扫描页修改？") },
        confirmButton = { TextButton(onClick = onDismiss) { Text("放弃") } },
        dismissButton = { TextButton(onClick = { confirmExit = false }) { Text("继续编辑") } })
}

@Composable
private fun ScanRegion(image: Bitmap, rect: CropRect?, onSelect: (CropRect) -> Unit) {
    var dragging by remember { mutableStateOf<CropRect?>(null) }
    val currentSelect by rememberUpdatedState(onSelect)
    Box(Modifier.fillMaxWidth().aspectRatio(image.width.toFloat() / image.height)) {
        Image(image.asImageBitmap(), "手动画框", Modifier.fillMaxSize())
        Canvas(Modifier.matchParentSize().pointerInput(image) {
            var start = Offset.Zero
            fun norm(p: Offset) = Offset((p.x / size.width).coerceIn(0f, 1f), (p.y / size.height).coerceIn(0f, 1f))
            detectDragGestures(onDragStart = { start = norm(it); dragging = null },
                onDragCancel = { dragging = null }, onDragEnd = {
                    dragging?.let(currentSelect); dragging = null
                }) { change, _ ->
                change.consume()
                val end = norm(change.position)
                val l = minOf(start.x, end.x); val r = maxOf(start.x, end.x)
                val t = minOf(start.y, end.y); val b = maxOf(start.y, end.y)
                if (r - l > .01f && b - t > .008f) dragging = CropRect(l, t, r, b)
            }
        }) {
            (dragging ?: rect)?.let { box ->
                drawRect(Color(0xFFE24338), Offset(box.left * size.width, box.top * size.height),
                    Size((box.right - box.left) * size.width, (box.bottom - box.top) * size.height), style = Stroke(2.dp.toPx()))
            }
        }
    }
}
