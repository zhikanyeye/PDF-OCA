package com.zhikanyeye.pdfoca.ocr

import android.content.Context
import android.graphics.Bitmap
import com.paddle.ocr.EngineConfig
import com.paddle.ocr.PaddleOCR
import com.paddle.ocr.PaddleOCRConfig
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

object OcrModels {
    val ids = listOf("tiny", "small", "medium")
    private val lock = Mutex()
    private val client = OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS).callTimeout(15, TimeUnit.MINUTES).build()
    fun selected(context: Context): String = context.getSharedPreferences("app-settings", 0)
        .getString("ocr-model", "tiny").takeIf { it in ids } ?: "tiny"
    fun select(context: Context, id: String) {
        require(id in ids && installed(context, id)) { "请先下载模型" }
        context.getSharedPreferences("app-settings", 0).edit().putString("ocr-model", id).apply()
    }
    private fun entries(context: Context, id: String) = JSONObject(context.assets.open("ocr-catalog.json").bufferedReader().use { it.readText() }).getJSONArray(id)
    fun bytes(context: Context, id: String): Long {
        if (id == "tiny") return 6243229
        val files = entries(context, id)
        return (0 until files.length()).sumOf { files.getJSONObject(it).getLong("bytes") }
    }
    private fun root(context: Context) = File(context.noBackupFilesDir, "ocr-models").apply { mkdirs() }
    fun directory(context: Context, id: String) = File(root(context), id)
    private fun stamp(context: Context, id: String): String {
        val files = entries(context, id)
        return (0 until files.length()).joinToString("\n") { files.getJSONObject(it).getString("sha256") }
    }
    fun installed(context: Context, id: String): Boolean {
        if (id == "tiny") return true
        if (id !in ids) return false
        val files = entries(context, id)
        return (0 until files.length()).all {
            val entry = files.getJSONObject(it)
            File(directory(context, id), entry.getString("path")).length() == entry.getLong("bytes")
        } && runCatching { File(directory(context, id), "ready").readText() == stamp(context, id) }.getOrDefault(false)
    }
    suspend fun delete(context: Context, id: String) = withContext(Dispatchers.IO) {
        lock.withLock {
            require(id != "tiny" && selected(context) != id) { "请先切换到其他模型" }
            check(directory(context, id).deleteRecursively()) { "删除失败" }
        }
    }
    suspend fun install(context: Context, id: String, mirror: Boolean, progress: suspend (Long, Long) -> Unit) = withContext(Dispatchers.IO) {
        require(id in ids && id != "tiny")
        lock.withLock {
            if (installed(context, id)) return@withLock
            val staging = File(root(context), "$id.download")
            staging.deleteRecursively(); check(staging.mkdirs())
            try {
                val files = entries(context, id)
                val total = bytes(context, id)
                require(root(context).usableSpace > total * 2 + 32L * 1024 * 1024) { "可用存储空间不足" }
                var complete = 0L
                for (index in 0 until files.length()) {
                    currentCoroutineContext().ensureActive()
                    val entry = files.getJSONObject(index)
                    val hosts = if (mirror) listOf("https://hf-mirror.com", "https://huggingface.co") else listOf("https://huggingface.co", "https://hf-mirror.com")
                    val target = File(staging, entry.getString("path"))
                    var last: Exception? = null
                    for (host in hosts) {
                        try {
                            val url = "$host/${entry.getString("repo")}/resolve/${entry.getString("revision")}/${entry.getString("file")}"
                            coroutineScope {
                            val call = client.newCall(Request.Builder().url(url).build())
                            val watcher = launch { try { awaitCancellation() } finally { call.cancel() } }
                            try { call.execute().use { response ->
                                check(response.isSuccessful) { "下载服务返回 ${response.code}" }
                                val body = requireNotNull(response.body)
                                val digest = MessageDigest.getInstance("SHA-256")
                                var received = 0L
                                var lastReported = 0L
                                body.byteStream().use { input -> target.outputStream().use { output ->
                                    val buffer = ByteArray(65536)
                                    while (true) {
                                        currentCoroutineContext().ensureActive()
                                        val count = input.read(buffer)
                                        if (count < 0) break
                                        received += count
                                        check(received <= entry.getLong("bytes")) { "模型文件大小异常" }
                                        digest.update(buffer, 0, count); output.write(buffer, 0, count)
                                        if (received - lastReported >= 262144) {
                                            progress(complete + received, total); lastReported = received
                                        }
                                    }
                                } }
                                val hash = digest.digest().joinToString("") { "%02x".format(it) }
                                check(received == entry.getLong("bytes") && hash == entry.getString("sha256")) { "模型校验失败，请重试" }
                            }
                            } finally { watcher.cancel() }
                            }
                            last = null; break
                        } catch (e: CancellationException) { throw e
                        } catch (e: Exception) { currentCoroutineContext().ensureActive(); target.delete(); last = e }
                    }
                    last?.let { throw it }
                    complete += entry.getLong("bytes"); progress(complete, total)
                }
                // Load and run the complete pair before marking it available.
                check(com.paddle.ocr.util.OpenCVUtils.init(context)) { "识别引擎初始化失败" }
                val engine = PaddleOCR.create(context, PaddleOCRConfig(detLimitType = "max", detLimitSideLen = 960), EngineConfig(numThreads = 2),
                    File(staging, "det.onnx").absolutePath, File(staging, "rec.onnx").absolutePath, File(staging, "rec.yml").absolutePath)
                try {
                    val bitmap = Bitmap.createBitmap(640, 192, Bitmap.Config.ARGB_8888)
                    try { bitmap.eraseColor(android.graphics.Color.WHITE)
                        android.graphics.Canvas(bitmap).drawText("MODEL 2026 测试", 24f, 100f,
                            android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.BLACK; textSize = 48f })
                        check(engine.recognize(bitmap).results.isNotEmpty()) { "模型试识别失败，未启用该模型" } } finally { bitmap.recycle() }
                } finally { withContext(NonCancellable) { engine.release() } }
                currentCoroutineContext().ensureActive()
                File(staging, "ready").writeText(stamp(context, id))
                val dest = directory(context, id)
                check(dest.deleteRecursively() && staging.renameTo(dest)) { "无法保存模型" }
            } finally { staging.deleteRecursively() }
        }
    }
}
