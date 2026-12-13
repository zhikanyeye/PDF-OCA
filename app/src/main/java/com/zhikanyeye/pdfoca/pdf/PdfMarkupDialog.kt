package com.zhikanyeye.pdfoca.pdf

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Undo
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
import kotlinx.coroutines.CancellationException

@Composable
internal fun PdfMarkupDialog(uri: Uri, page: PageEdit, content: List<PdfContentEdit>,
    onDismiss: () -> Unit, onApply: (List<PdfAnnotationEdit>) -> Unit) {
    val context = LocalContext.current
    val engine = remember { PdfPageEngine(context) }
    var marks by remember { mutableStateOf(content.filterIsInstance<PdfAnnotationEdit>()) }
    var bitmap by remember { mutableStateOf<Bitmap?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var kind by remember { mutableStateOf(MarkupKind.HIGHLIGHT) }
    var start by remember { mutableStateOf<Offset?>(null) }
    var end by remember { mutableStateOf<Offset?>(null) }
    fun draft(): CropRect? {
        val a = start ?: return null
        val b = end ?: return null
        val left = minOf(a.x, b.x)
        val top = minOf(a.y, b.y)
        val right = maxOf(a.x, b.x)
        val bottom = maxOf(a.y, b.y)
        return if (right - left > .006f && bottom - top > .004f) CropRect(left, top, right, bottom) else null
    }

    LaunchedEffect(uri, page) {
        try {
            bitmap = renderLivePdfPage(context, engine, uri, page, content.filterNot { it is PdfAnnotationEdit }, null, 1600).single()
        } catch (e: CancellationException) { throw e
        } catch (e: Exception) { error = e.message ?: "无法显示页面" }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().systemBarsPadding()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onDismiss) { Icon(Icons.Default.Close, "取消标注") }
                    Text("页面标注", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    IconButton(onClick = { marks = marks.dropLast(1) }, enabled = marks.isNotEmpty()) { Icon(Icons.Default.Undo, "移除最近一条标注") }
                    TextButton(onClick = { onApply(marks) }, enabled = bitmap != null) { Text("完成") }
                }
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MarkupKind.entries.forEach { tool -> FilterChip(kind == tool, { kind = tool }, label = { Text(tool.title) }) }
                }
                Text("在页面上拖出标注范围，可沿页边滚动。", Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall)
                when {
                    error != null -> Text(error.orEmpty(), Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error)
                    bitmap == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                    else -> Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
                        val image = requireNotNull(bitmap)
                        Box(Modifier.fillMaxWidth().aspectRatio(image.width.toFloat() / image.height)) {
                            Image(image.asImageBitmap(), "待标注的 PDF 页面", Modifier.fillMaxSize())
                            Canvas(Modifier.matchParentSize().pointerInput(kind) {
                                fun normalize(point: Offset) = Offset((point.x / size.width).coerceIn(0f, 1f),
                                    (point.y / size.height).coerceIn(0f, 1f))
                                detectDragGestures(
                                    onDragStart = { start = normalize(it); end = start },
                                    onDragCancel = { start = null; end = null },
                                    onDragEnd = {
                                        draft()?.let { marks = marks + PdfAnnotationEdit(page.sourceIndex, it, kind.color, pageId = page.id, kind = kind) }
                                        start = null
                                        end = null
                                    }
                                ) { change, _ -> change.consume(); end = normalize(change.position) }
                            }) {
                                val preview = draft()?.let { PdfAnnotationEdit(page.sourceIndex, it, kind.color, kind = kind) }
                                for (mark in marks + listOfNotNull(preview)) {
                                    val x = size.width * mark.rect.left
                                    val y = size.height * mark.rect.top
                                    val width = size.width * (mark.rect.right - mark.rect.left)
                                    val height = size.height * (mark.rect.bottom - mark.rect.top)
                                    val color = Color(mark.colorArgb)
                                    when (mark.kind) {
                                        MarkupKind.HIGHLIGHT -> drawRect(color.copy(alpha = mark.opacity), Offset(x, y), Size(width, height))
                                        MarkupKind.BOX -> drawRect(color, Offset(x, y), Size(width, height), style = Stroke(1.5.dp.toPx()))
                                        else -> {
                                            val line = y + height * if (mark.kind == MarkupKind.UNDERLINE) .93f else .55f
                                            drawLine(color, Offset(x, line), Offset(x + width, line), 1.5.dp.toPx())
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
