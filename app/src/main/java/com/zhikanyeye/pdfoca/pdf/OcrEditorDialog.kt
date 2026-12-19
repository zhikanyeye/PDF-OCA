package com.zhikanyeye.pdfoca.pdf

import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.zhikanyeye.pdfoca.ocr.OcrWorkspace
import kotlinx.coroutines.*
import java.io.File

/** Materialize the editor's page order once. OCR and its PDF writer then see identical pages. */
@Composable
internal fun OcrEditorDialog(
    uri: Uri, selected: List<PageEdit>, engine: PdfPageEngine, revision: PdfRevision,
    name: String?, onOpenPdf: (Uri) -> Unit, onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val renderer = remember { PdfRendererService(context) }
    var source by remember { mutableStateOf<Uri?>(null) }
    var failure by remember { mutableStateOf<String?>(null) }
    val targets = remember(revision, selected) {
        revision.ocrTargets(selected.mapTo(mutableSetOf()) { it.id })
    }
    LaunchedEffect(uri, revision) {
        var staging: File? = null
        try {
            val unchanged = revision.splits.isEmpty() && revision.content.isEmpty() &&
                revision.pages.withIndex().all { (index, page) -> page.sourceIndex == index && page.rotation == 0 } &&
                revision.pages.size == renderer.pageCount(uri)
            source = if (unchanged) uri else withContext(Dispatchers.IO) {
                val file = File.createTempFile("ocr-edits-", ".pdf", context.cacheDir)
                staging = file
                engine.exportTo(uri, revision, file) { ensureActive() }
                Uri.fromFile(file)
            }
            awaitCancellation()
        } catch (e: CancellationException) { throw e
        } catch (e: Exception) { failure = e.message ?: "无法准备编辑后的文档"
        } finally {
            withContext(NonCancellable + Dispatchers.IO) {
                renderer.close()
                staging?.delete()
            }
        }
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = false)) {
        val input = source
        if (input == null) {
            Surface {
                Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (failure == null) CircularProgressIndicator()
                    Text(failure ?: "正在准备编辑后的页面", Modifier.padding(vertical = 16.dp))
                    TextButton(onClick = onDismiss) { Text("返回编辑") }
                }
            }
        } else {
            OcrWorkspace(renderer, initialUri = input, initialPages = targets, initialName = name,
                onOpenPdf = onOpenPdf, onBack = onDismiss)
        }
    }
}

internal fun PdfRevision.ocrTargets(selected: Set<Long>): List<PageEdit> = buildList {
    var index = 0
    for (page in pages) {
        repeat(splits[page.id]?.outputCount ?: 1) {
            if (page.id in selected) add(PageEdit(index.toLong(), index))
            index++
        }
    }
}
