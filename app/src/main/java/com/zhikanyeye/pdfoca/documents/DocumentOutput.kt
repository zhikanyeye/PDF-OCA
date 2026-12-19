package com.zhikanyeye.pdfoca.documents

import android.content.Context
import android.net.Uri
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File

internal fun pdfMemory(context: Context): MemoryUsageSetting =
    MemoryUsageSetting.setupMixed(minOf(24L * 1024 * 1024, Runtime.getRuntime().maxMemory() / 12)).setTempDir(context.cacheDir)

/** Finish generating the document before opening the destination for writing. */
internal suspend fun <T> writeDocumentCopy(
    context: Context,
    sources: Collection<Uri>,
    destination: Uri,
    generate: suspend (File) -> T
): T = withContext(Dispatchers.IO) {
    require(destination !in sources) { "请另存为新文件，避免覆盖原件" }
    val staged = File.createTempFile("pdfoca-export-", ".tmp", context.cacheDir)
    try {
        val result = generate(staged)
        ensureActive()
        check(staged.length() > 0) { "生成的文件为空，请重试" }
        val output = context.contentResolver.openOutputStream(destination, "wt")
        requireNotNull(output) { "无法创建输出文件" }.use { target ->
            staged.inputStream().use { it.copyTo(target) }
        }
        result
    } finally {
        staged.delete()
    }
}
