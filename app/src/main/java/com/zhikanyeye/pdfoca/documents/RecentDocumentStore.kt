package com.zhikanyeye.pdfoca.documents

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import org.json.JSONArray
import org.json.JSONObject

data class RecentDocument(
    val uri: Uri,
    val name: String,
    val openedAt: Long,
    val starred: Boolean = false,
    val pageIndex: Int = 0,
    val pageCount: Int = 0
)

class RecentDocumentStore(private val context: Context) {
    private val preferences = context.getSharedPreferences("recent-documents", Context.MODE_PRIVATE)
    fun list(): List<RecentDocument> = runCatching {
        val items = JSONArray(preferences.getString("items", "[]"))
        (0 until items.length()).map { index ->
            val item = items.getJSONObject(index)
            val uri = item.getString("uri")
            val count = item.optInt("pageCount")
            val index = preferences.getInt(positionKey(uri), 0).coerceIn(0, (count - 1).coerceAtLeast(0))
            RecentDocument(Uri.parse(uri), item.getString("name"), item.getLong("openedAt"),
                item.optBoolean("starred"), index, count)
        }
    }.getOrDefault(emptyList())

    fun remember(uri: Uri, pageCount: Int? = null, displayName: String? = null): Int {
        runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        val old = list()
        val name = displayName ?: runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            }
        }.getOrNull() ?: "PDF 文档"
        val previous = old.find { it.uri == uri }
        val count = pageCount ?: previous?.pageCount ?: 0
        val index = (previous?.pageIndex ?: 0).coerceIn(0, (count - 1).coerceAtLeast(0))
        val current = RecentDocument(uri, name, System.currentTimeMillis(), previous?.starred ?: false, index, count)
        val others = old.filterNot { it.uri == uri }
        write(listOf(current) + others.take(39), removed = others.drop(39))
        return index
    }

    // Keep frequent page changes independent of the recent list and its ordering.
    private fun positionKey(uri: String) = "position:$uri"

    fun savePosition(uri: Uri, sourceIndex: Int) {
        preferences.edit().putInt(positionKey(uri.toString()), sourceIndex).apply()
    }

    fun star(uri: Uri) = write(list().map { if (it.uri == uri) it.copy(starred = !it.starred) else it })
    fun remove(uri: Uri) {
        val (removed, kept) = list().partition { it.uri == uri }
        write(kept, removed)
    }

    private fun write(items: List<RecentDocument>, removed: List<RecentDocument> = emptyList()) {
        val json = JSONArray()
        items.forEach { json.put(JSONObject().put("uri", it.uri.toString()).put("name", it.name).put("openedAt", it.openedAt).put("starred", it.starred).put("pageCount", it.pageCount)) }
        val editor = preferences.edit().putString("items", json.toString())
        removed.forEach { editor.remove(positionKey(it.uri.toString())) }
        editor.apply()
    }
}
