package com.zhikanyeye.pdfoca.pdf

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import java.io.ByteArrayOutputStream

private data class SignatureStroke(val points: List<Offset>, val color: Int, val width: Float)

@Composable
fun SignatureDialog(onDismiss: () -> Unit, onApply: (ByteArray) -> Unit) {
    var strokes by remember { mutableStateOf<List<SignatureStroke>>(emptyList()) }
    var color by remember { mutableIntStateOf(0xFF202124.toInt()) }
    var width by remember { mutableFloatStateOf(3f) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("手写签名") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("在下方签名，插入后可调整位置、大小和不透明度。")
            Canvas(Modifier.fillMaxWidth().height(180.dp).background(Color.White).onSizeChanged { size = it }
                .pointerInput(color, width) {
                    detectDragGestures(onDragStart = { start -> strokes = strokes + SignatureStroke(listOf(start), color, width) },
                        onDrag = { change, _ ->
                            change.consume()
                            val last = strokes.lastOrNull()
                            if (last != null) strokes = strokes.dropLast(1) + last.copy(points = last.points + change.position)
                        })
                }) {
                strokes.forEach { stroke ->
                    val path = Path().apply { stroke.points.forEachIndexed { index, point -> if (index == 0) moveTo(point.x, point.y) else lineTo(point.x, point.y) } }
                    drawPath(path, Color(stroke.color), style = Stroke(stroke.width, cap = androidx.compose.ui.graphics.StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
                }
            }
            Row {
                TextButton(onClick = { color = 0xFF202124.toInt() }) { Text(if (color == 0xFF202124.toInt()) "✓ 黑色" else "黑色") }
                TextButton(onClick = { color = 0xFF1565C0.toInt() }) { Text(if (color == 0xFF1565C0.toInt()) "✓ 蓝色" else "蓝色") }
                TextButton(enabled = strokes.isNotEmpty(), onClick = { strokes = strokes.dropLast(1) }) { Text("撤销") }
                TextButton(enabled = strokes.isNotEmpty(), onClick = { strokes = emptyList() }) { Text("清空") }
            }
            Text("笔画粗细")
            Slider(width, { width = it }, valueRange = 1f..8f)
        }
    }, confirmButton = { TextButton(enabled = strokes.isNotEmpty() && size.width > 0, onClick = {
        val scale = 1200f / maxOf(size.width, size.height)
        val bitmap = Bitmap.createBitmap((size.width * scale).toInt().coerceAtLeast(1), (size.height * scale).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        try {
            val canvas = android.graphics.Canvas(bitmap)
            strokes.forEach { stroke ->
                val path = android.graphics.Path().apply { stroke.points.forEachIndexed { index, point -> if (index == 0) moveTo(point.x * scale, point.y * scale) else lineTo(point.x * scale, point.y * scale) } }
                canvas.drawPath(path, android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { this.color = stroke.color; strokeWidth = stroke.width * scale; style = android.graphics.Paint.Style.STROKE; strokeCap = android.graphics.Paint.Cap.ROUND; strokeJoin = android.graphics.Paint.Join.ROUND })
            }
            val bytes = ByteArrayOutputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it); it.toByteArray() }
            onApply(bytes)
        } finally { bitmap.recycle() }
    }) { Text("插入签名") } }, dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } })
}
