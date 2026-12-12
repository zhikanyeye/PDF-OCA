package com.zhikanyeye.pdfoca.ui

import android.os.Build
import com.zhikanyeye.pdfoca.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

private const val RELEASES = "https://github.com/zhikanyeye/PDF-OCA/releases/"
data class AppUpdate(val version: String, val pageUrl: String, val apkUrl: String? = null, val notes: String = "")

suspend fun latestAppUpdate(): AppUpdate? = withContext(Dispatchers.IO) {
    val client = OkHttpClient.Builder().connectTimeout(8, TimeUnit.SECONDS).readTimeout(12, TimeUnit.SECONDS).callTimeout(20, TimeUnit.SECONDS).build()
    val sources = listOf(
        "https://api.github.com/repos/zhikanyeye/PDF-OCA/releases/latest",
        "https://raw.githubusercontent.com/zhikanyeye/PDF-OCA/updates/latest.json",
        "https://cdn.jsdelivr.net/gh/zhikanyeye/PDF-OCA@updates/latest.json"
    )
    var failure = "暂时无法连接更新服务，请检查网络或稍后重试"
    for (source in sources) {
        try {
            client.newCall(Request.Builder().url(source).header("User-Agent", "PDF-OCA-Android")
                .header("Accept", "application/json").header("Cache-Control", "no-cache").build()).execute().use { response ->
                check(response.isSuccessful) { if (response.code == 403 || response.code == 429) "更新服务请求受限，请稍后重试" else "更新服务返回 ${response.code}" }
                val data = JSONObject(requireNotNull(response.body).string())
                val api = data.has("tag_name")
                check(!data.optBoolean("draft") && !data.optBoolean("prerelease")) { "没有可用的稳定版本" }
                val version = data.getString(if (api) "tag_name" else "version").removePrefix("v")
                check(version.matches(Regex("[0-9]+(\\.[0-9]+)*"))) { "更新版本信息无效" }
                val page = data.getString(if (api) "html_url" else "pageUrl")
                require(page.startsWith(RELEASES)) { "更新页面地址无效" }
                val newer = isNewerVersion(version, BuildConfig.VERSION_NAME) ||
                    (version == BuildConfig.VERSION_NAME && data.optInt("versionCode", 0) > BuildConfig.VERSION_CODE)
                if (!newer) return@withContext null
                val urls = mutableMapOf<String, String>()
                val assets = data.getJSONArray(if (api) "assets" else "apks")
                for (index in 0 until assets.length()) {
                    val item = assets.getJSONObject(index)
                    if (api) {
                        val name = item.getString("name")
                        for (abi in listOf("arm64-v8a", "armeabi-v7a", "x86_64", "x86")) {
                            if (name == "PDF-OCA-$version-$abi.apk" && item.optString("state") == "uploaded") urls[abi] = item.getString("browser_download_url")
                        }
                    } else urls[item.getString("abi")] = item.getString("url")
                }
                val apk = compatibleApk(Build.SUPPORTED_ABIS.toList(), urls)?.takeIf { it.startsWith(RELEASES + "download/") }
                return@withContext AppUpdate(version, page, apk, data.optString(if (api) "body" else "notes").take(5000))
            }
        } catch (e: CancellationException) { throw e
        } catch (e: Exception) { failure = e.message ?: failure }
    }
    error("无法确认最新版本：$failure。可在 GitHub 发布页面手动查看。")
}

