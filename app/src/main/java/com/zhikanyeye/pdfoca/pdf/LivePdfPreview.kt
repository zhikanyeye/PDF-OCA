package com.zhikanyeye.pdfoca.pdf

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import kotlin.math.sqrt

private val livePreviewLock = Mutex()

/** Uses the same PDF writer as Save, so preview includes actual exported edits. */
suspend fun renderLivePdfPage(context: Context, engine: PdfPageEngine, uri: Uri, page: PageEdit,
    content: List<PdfContentEdit>, split: PageSplitRequest?, quality: Int): List<Bitmap> = withContext(Dispatchers.IO) {
    livePreviewLock.withLock {
    val file = File.createTempFile("live-page-", ".pdf", context.cacheDir)
    val renderer = PdfRendererService(context)
    try {
        ensureActive()
        file.writeBytes(engine.export(uri, listOf(page), listOfNotNull(split), content))
        ensureActive()
        val count = renderer.pageCount(Uri.fromFile(file))
        val dimension = minOf(quality, (3000 / sqrt(count.toDouble())).toInt()).coerceAtLeast(300)
        (0 until count).map { index ->
            ensureActive()
            renderer.renderPage(Uri.fromFile(file), index, dimension)
        }
    } finally { renderer.close(); file.delete() }
    }
}
