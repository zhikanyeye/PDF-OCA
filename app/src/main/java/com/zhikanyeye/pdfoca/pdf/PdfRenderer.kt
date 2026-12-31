package com.zhikanyeye.pdfoca.pdf

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.coroutineContext

/** Uses Android's PDF renderer so the application does not ship a second native PDF engine. */
class PdfRendererService(private val context: Context, private val cachePages: Boolean = true) : AutoCloseable {
    private val lock = Any()
    private var sessionUri: Uri? = null
    private var stagedFile: File? = null
    private var descriptor: ParcelFileDescriptor? = null
    private var document: PdfRenderer? = null
    private val bitmaps = object : LruCache<String, Bitmap>(cacheSize()) {
        override fun sizeOf(key: String, value: Bitmap) = (value.byteCount / 1024).coerceAtLeast(1)
    }

    suspend fun renderPage(uri: Uri, pageIndex: Int, maxDimension: Int = 2200, rotation: Int = 0): Bitmap = withContext(Dispatchers.IO) {
        coroutineContext.ensureActive()
        synchronized(lock) {
            coroutineContext.ensureActive()
            require(maxDimension > 0) { "渲染尺寸必须大于零" }
            ensureSession(uri)
            val doc = requireNotNull(document)
            require(pageIndex in 0 until doc.pageCount) { "页面索引无效" }
            val angle = (rotation % 360 + 360) % 360
            val dimension = maxDimension.coerceAtMost(4096)
            val key = "$uri|$pageIndex|$dimension|$angle"
            bitmaps.get(key)?.let { return@withContext it }
            val bitmap = doc.openPage(pageIndex).use { page ->
                val scale = dimension.toFloat() / maxOf(page.width, page.height).coerceAtLeast(1)
                val result = Bitmap.createBitmap((page.width * scale).toInt().coerceAtLeast(1),
                    (page.height * scale).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
                try {
                    result.eraseColor(Color.WHITE)
                    page.render(result, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    result
                } catch (e: Throwable) { result.recycle(); throw e }
            }
            val rotated = if (angle == 0) bitmap else {
                try {
                    Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height,
                        Matrix().apply { postRotate(angle.toFloat()) }, true)
                } finally { bitmap.recycle() }
            }
            if (cachePages) bitmaps.put(key, rotated)
            rotated
        }
    }

    suspend fun pageCount(uri: Uri): Int = withContext(Dispatchers.IO) {
        coroutineContext.ensureActive()
        synchronized(lock) { ensureSession(uri); requireNotNull(document).pageCount }
    }

    override fun close() {
        synchronized(lock) {
            bitmaps.evictAll()
            runCatching { document?.close() }
            document = null
            runCatching { descriptor?.close() }
            descriptor = null
            stagedFile?.delete()
            stagedFile = null
            sessionUri = null
        }
    }

    private fun ensureSession(uri: Uri) {
        if (sessionUri == uri && document != null) return
        close()
        if (uri.scheme == "file") {
            val file = File(requireNotNull(uri.path))
            val direct = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            try {
                document = PdfRenderer(direct)
                sessionUri = uri
                return
            } catch (e: Throwable) {
                direct.close()
                throw e
            }
        }
        val temporary = File.createTempFile("pdfoca-", ".pdf", context.cacheDir)
        var newDescriptor: ParcelFileDescriptor? = null
        try {
            context.contentResolver.openInputStream(uri).use { input ->
                requireNotNull(input) { "无法打开 PDF" }
                temporary.outputStream().buffered().use { input.copyTo(it) }
            }
            newDescriptor = ParcelFileDescriptor.open(temporary, ParcelFileDescriptor.MODE_READ_ONLY)
            val newDocument = PdfRenderer(newDescriptor)
            descriptor = newDescriptor
            document = newDocument
            stagedFile = temporary
            sessionUri = uri
        } catch (e: Throwable) {
            runCatching { newDescriptor?.close() }
            temporary.delete()
            throw e
        }
    }

    private fun cacheSize(): Int {
        val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        return (manager.memoryClass * 1024 / 8).coerceIn(8 * 1024, 48 * 1024)
    }
}
