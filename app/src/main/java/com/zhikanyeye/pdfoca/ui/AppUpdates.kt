package com.zhikanyeye.pdfoca.ui

import com.zhikanyeye.pdfoca.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class AppUpdate(val version: String, val pageUrl: String)

suspend fun latestAppUpdate(): AppUpdate? = withContext(Dispatchers.IO) {
    val connection = URL("https://api.github.com/repos/zhikanyeye/PDF-OCA/releases/latest").openConnection() as HttpURLConnection
    try {
        connection.connectTimeout = 12000
        connection.readTimeout = 12000
        connection.setRequestProperty("Accept", "application/vnd.github+json")
        connection.setRequestProperty("User-Agent", "PDF-OCA-Android")
        if (connection.responseCode == 404) return@withContext null
        check(connection.responseCode == 200) { "检查更新失败，请稍后重试" }
        val release = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
        val tag = release.getString("tag_name").removePrefix("v")
        if (!isNewerVersion(tag, BuildConfig.VERSION_NAME)) return@withContext null
        val page = release.getString("html_url")
        require(page.startsWith("https://github.com/zhikanyeye/PDF-OCA/releases/")) { "更新链接无效" }
        AppUpdate(tag, page)
    } finally { connection.disconnect() }
}

internal fun isNewerVersion(candidate: String, current: String): Boolean {
    fun parts(value: String): List<Long>? {
        if (!value.matches(Regex("[0-9]+(\\.[0-9]+)*"))) return null
        val parsed = value.split('.').map { it.toLongOrNull() }
        return if (parsed.any { it == null }) null else parsed.filterNotNull()
    }
    val left = parts(candidate) ?: return false
    val right = parts(current.substringBefore('-')) ?: return false
    for (index in 0 until maxOf(left.size, right.size)) {
        val a = left.getOrElse(index) { 0L }
        val b = right.getOrElse(index) { 0L }
        if (a != b) return a > b
    }
    return false
}
