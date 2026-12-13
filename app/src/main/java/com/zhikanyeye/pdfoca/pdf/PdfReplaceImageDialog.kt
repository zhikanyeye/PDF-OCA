package com.zhikanyeye.pdfoca.pdf

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.zhikanyeye.pdfoca.documents.readImageForPdf
import kotlinx.coroutines.*

@Composable
internal fun PdfReplaceImageDialog(uri: Uri, page: PageEdit, existing: List<PdfContentEdit>,
    onDismiss: () -> Unit, onApply: (List<PdfImageReplacement>) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val engine = remember { PdfPageEngine(context) }
    var found by remember { mutableStateOf<List<PdfOriginalObject>?>(null) }
    var selected by remember { mutableStateOf<PdfOriginalObject?>(null) }
    var bitmap by remember { mutableStateOf<Bitmap?>(null) }
    var changes by remember { mutableStateOf(existing.filterIsInstance<PdfImageReplacement>()) }
    var selecting by remember { mutableStateOf(false) }
    var previewing by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    val openImage = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { picked ->
        val image = selected
        if (picked != null && image != null) scope.launch {
            selecting = true
            error = null
            try {
                val bytes = withContext(Dispatchers.IO) { readImageForPdf(context, picked, 2400) }
                changes = changes.filterNot { it.objectIndex == image.index } + PdfImageReplacement(page.sourceIndex, page.id, image.index, image.signature, bytes)
            } catch (e: CancellationException) { throw e
            } catch (e: Exception) { error = e.message ?: "无法读取替换图片" }
            finally { selecting = false }
        }
    }
    LaunchedEffect(uri, page) {
        try {
            found = withContext(Dispatchers.IO) {
                val removed = existing.filterIsInstance<PdfObjectRemovalEdit>().filter { it.kind == "graphic" }.map { it.objectIndex }.toSet()
                inspectOriginalPage(context, uri, page).objects.filter { it.isImage && it.index !in removed }
            }
        } catch (e: CancellationException) { throw e
        } catch (e: Exception) { error = e.message ?: "无法读取原有图片" }
    }
    LaunchedEffect(found, changes) {
        if (found == null) return@LaunchedEffect
        previewing = true
        error = null
        try {
            bitmap = renderLivePdfPage(context, engine, uri, page, existing.filterNot { it is PdfImageReplacement } + changes, null, 1400).single()
        } catch (e: CancellationException) { throw e
        } catch (e: Exception) { error = e.message ?: "无法预览替换图片" }
        finally { previewing = false }
    }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("替换原有图片") }, text = {
        Column(Modifier.fillMaxWidth().heightIn(max = 470.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("点击图片框选择。新图沿用该处图片的大小和位置。", style = MaterialTheme.typography.bodySmall)
            if (previewing && error == null || selecting) LinearProgressIndicator(Modifier.fillMaxWidth())
            bitmap?.let { OriginalPageCanvas(it, found.orEmpty(), selected?.let { item -> setOf(item.key) }.orEmpty()) { item -> selected = item } }
            if (found?.isEmpty() == true) Text("当前页没有可独立替换的图片。")
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(enabled = selected != null && !selecting, onClick = { openImage.launch(arrayOf("image/*")) }) { Text("选择新图片") }
                TextButton(enabled = changes.any { it.objectIndex == selected?.index }, onClick = {
                    changes = changes.filterNot { it.objectIndex == selected?.index }
                }) { Text("恢复原图") }
            }
        }
    }, confirmButton = {
        TextButton(enabled = !selecting && !previewing && error == null, onClick = { onApply(changes) }) { Text("应用") }
    }, dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } })
}
