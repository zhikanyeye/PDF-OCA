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
    content: List<PdfContentEdit>, split: PageSplitRequest?, quality: Int, firstOnly: Boolean = false): List<Bitmap> = withContext(Dispatchers.IO) {
    livePreviewLock.withLock {
        ensureActive()
        val file = File.createTempFile("live-page-", ".pdf", context.cacheDir)
        try {
            val plans = if (split == null) emptyMap() else mapOf(page.id to split)
            engine.exportTo(uri, PdfRevision(listOf(page), content, plans), file) { ensureActive() }
            ensureActive()
            PdfRendererService(context).use { renderer ->
                val staged = Uri.fromFile(file)
                val count = if (firstOnly) 1 else renderer.pageCount(staged)
                val dimension = minOf(quality, (3000 / sqrt(count.toDouble())).toInt()).coerceAtLeast(300)
                (0 until count).map { index ->
                    ensureActive()
                    renderer.renderPage(staged, index, dimension)
                }
            }
        } finally {
            file.delete()
        }
    }
}
