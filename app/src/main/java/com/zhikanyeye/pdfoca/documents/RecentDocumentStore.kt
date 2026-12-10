package com.zhikanyeye.pdfoca.documents

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import org.json.JSONArray
import org.json.JSONObject

 data class RecentDocument(val uri: Uri, val name: String, val openedAt: Long, val starred: Boolean = false)

class RecentDocumentStore(private val context: Context) {
    private val preferences = context.getSharedPreferences("recent-documents", Context.MODE_PRIVATE)
    fun list(): List<RecentDocument> = runCatching {
        val items = JSONArray(preferences.getString("items", "[]"))
        (0 until items.length()).map { index ->
            val item = items.getJSONObject(index)
            RecentDocument(Uri.parse(item.getString("uri")), item.getString("name"), item.getLong("openedAt"), item.optBoolean("starred"))
        }
    }.getOrDefault(emptyList())

    fun remember(uri: Uri) {
        runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        val old = list()
        val name = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            }
        }.getOrNull() ?: "PDF 文档"
        write(listOf(RecentDocument(uri, name, System.currentTimeMillis(), old.firstOrNull { it.uri == uri }?.starred ?: false)) + old.filter { it.uri != uri }.take(39))
    }

    fun star(uri: Uri) = write(list().map { if (it.uri == uri) it.copy(starred = !it.starred) else it })
    fun remove(uri: Uri) = write(list().filter { it.uri != uri })
    private fun write(items: List<RecentDocument>) {
        val json = JSONArray()
        items.forEach { json.put(JSONObject().put("uri", it.uri.toString()).put("name", it.name).put("openedAt", it.openedAt).put("starred", it.starred)) }
        preferences.edit().putString("items", json.toString()).apply()
    }
}
