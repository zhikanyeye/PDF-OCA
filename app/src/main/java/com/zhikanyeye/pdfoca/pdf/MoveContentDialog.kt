package com.zhikanyeye.pdfoca.pdf

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException

internal fun PdfContentEdit.canDrag() = this is PdfTextEdit || this is PdfImageEdit

@Composable
internal fun MoveContentDialog(uri: Uri, page: PageEdit, contents: List<PdfContentEdit>, onDismiss: () -> Unit,
    onApply: (List<PdfContentEdit>) -> Unit) {
    val context = LocalContext.current
    val engine = remember { PdfPageEngine(context) }
    var background by remember { mutableStateOf<Bitmap?>(null) }
    var items by remember { mutableStateOf(contents.filter { it.canDrag() }) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(uri, page) {
        try { background = renderLivePdfPage(context, engine, uri, page, contents.filterNot { it.canDrag() }, null, 1500).single() }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) { error = e.message ?: "无法显示页面" }
    }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("拖动文字、图片或签名") }, text = {
        Column(Modifier.fillMaxWidth().heightIn(max = 480.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("按住页面上的对象拖到目标位置。", style = MaterialTheme.typography.bodySmall)
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (items.isEmpty()) Text("这一页没有新增文字、图片或签名。")
            background?.let { pageImage ->
                BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(pageImage.width.toFloat() / pageImage.height)) {
                    Image(pageImage.asImageBitmap(), "页面定位预览", Modifier.fillMaxSize())
                    val pageWidth = maxWidth
                    val pageHeight = maxHeight
                    val density = LocalDensity.current
                    val widthPx = with(density) { pageWidth.toPx() }
                    val heightPx = with(density) { pageHeight.toPx() }
                    items.forEachIndexed { index, objectEdit ->
                        val (x, y, width, height) = when (objectEdit) {
                            is PdfTextEdit -> listOf(objectEdit.x, objectEdit.y, objectEdit.width,
                                (objectEdit.fontSize / 650f * objectEdit.text.lines().size).coerceIn(.04f, .40f))
                            is PdfImageEdit -> listOf(objectEdit.x, objectEdit.y, objectEdit.width, objectEdit.height)
                            else -> return@forEachIndexed
                        }
                        Box(Modifier.offset(pageWidth * x, pageHeight * y).width(pageWidth * width).height(pageHeight * height)
                            .border(1.dp, Color(0xFF19759C)).semantics { contentDescription = "可拖动对象 ${index + 1}" }
                            .pointerInput(index, widthPx, heightPx) {
                                detectDragGestures { change, delta ->
                                    change.consume()
                                    val current = items.getOrNull(index) ?: return@detectDragGestures
                                    val moved = when (current) {
                                        is PdfTextEdit -> current.copy(x = (current.x + delta.x / widthPx).coerceIn(0f, 1f - width),
                                            y = (current.y + delta.y / heightPx).coerceIn(0f, 1f - height))
                                        is PdfImageEdit -> current.copy(x = (current.x + delta.x / widthPx).coerceIn(0f, 1f - width),
                                            y = (current.y + delta.y / heightPx).coerceIn(0f, 1f - height))
                                        else -> return@detectDragGestures
                                    }
                                    items = items.toMutableList().also { it[index] = moved }
                                }
                            }) {
                            when (objectEdit) {
                                is PdfTextEdit -> Text(objectEdit.text, color = Color(objectEdit.colorArgb),
                                    fontSize = (pageHeight.value * objectEdit.fontSize / 650f).coerceAtLeast(7f).sp,
                                    overflow = TextOverflow.Clip)
                                is PdfImageEdit -> {
                                    val image = remember(objectEdit.bytes) { BitmapFactory.decodeByteArray(objectEdit.bytes, 0, objectEdit.bytes.size) }
                                    image?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds, alpha = objectEdit.opacity) }
                                }
                                else -> Unit
                            }
                        }
                    }
                }
            } ?: if (error == null) LinearProgressIndicator(Modifier.fillMaxWidth()) else Unit
        }
    }, confirmButton = {
        TextButton(enabled = background != null && items.isNotEmpty(), onClick = { onApply(items) }) { Text("应用位置") }
    }, dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } })
}
