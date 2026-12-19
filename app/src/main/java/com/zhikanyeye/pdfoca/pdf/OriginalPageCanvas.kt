@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.zhikanyeye.pdfoca.pdf

import android.graphics.Bitmap
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

@Composable
internal fun OriginalPageCanvas(bitmap: Bitmap, objects: List<PdfOriginalObject>, selected: Set<String>, onSelect: (PdfOriginalObject) -> Unit) {
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    val transform = rememberTransformableState { scale, offset, _ ->
        zoom = (zoom * scale).coerceIn(1f, 5f)
        pan = if (zoom == 1f) Offset.Zero else pan + offset
    }
    Column {
        if (zoom > 1f) TextButton({ zoom = 1f; pan = Offset.Zero }) { Text("恢复缩放") }
        Box(Modifier.fillMaxWidth().clipToBounds()) {
            BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(bitmap.width.toFloat() / bitmap.height)
                .graphicsLayer { scaleX = zoom; scaleY = zoom; translationX = pan.x; translationY = pan.y }
                .transformable(transform, canPan = { zoom > 1f })) {
                Image(bitmap.asImageBitmap(), "PDF 原始页面", Modifier.fillMaxSize())
                val width = maxWidth; val height = maxHeight
                // Larger objects first, so a small text box remains selectable above background graphics.
                objects.sortedByDescending { (it.bounds.right - it.bounds.left) * (it.bounds.bottom - it.bounds.top) }.forEach { item ->
                    val rect = item.bounds
                    val chosen = item.key in selected
                    val color = if (chosen) Color(0xFFD63832) else Color(0xFF287DB0)
                    val inset = if (item.kind == "text" || item.kind == "scan") 2.dp else 0.dp
                    Box(Modifier.offset(width * rect.left - inset, height * rect.top - inset)
                        .width(width * (rect.right - rect.left) + inset * 2).height(height * (rect.bottom - rect.top) + inset * 2)
                        .background(color.copy(alpha = if (chosen) .09f else .03f))
                        .border(1.dp, color.copy(alpha = if (chosen) 1f else .5f))
                        .semantics { contentDescription = "${when (item.kind) { "text" -> "原文"; "scan" -> "扫描文字"; else -> "原有对象" }}：${item.label}" }
                        .clickable { onSelect(item) })
                }
            }
        }
    }
}
