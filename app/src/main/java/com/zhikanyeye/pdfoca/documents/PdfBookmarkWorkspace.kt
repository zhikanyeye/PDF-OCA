@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package com.zhikanyeye.pdfoca.documents

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.io.File
import kotlinx.coroutines.*

@Composable
internal fun PdfBookmarkWorkspace(onBack: () -> Unit, onOpenPage: (Uri, Int) -> Unit, initialUri: Uri? = null) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var source by remember { mutableStateOf<Uri?>(null) }
    var info by remember { mutableStateOf<BookmarkPage?>(null) }
    var additions by remember { mutableStateOf<List<PdfBookmark>>(emptyList()) }
    var deleted by remember { mutableStateOf<Set<Int>>(emptySet()) }
    var nextId by remember { mutableIntStateOf(-1) }
    var title by remember { mutableStateOf("") }
    var page by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    BackHandler { if (!busy) onBack() }
    fun load(uri: Uri) {
        scope.launch {
            busy = true
            message = null
            try {
                info = withContext(Dispatchers.IO) { readBookmarks(context, uri) }
                source = uri
                additions = emptyList()
                deleted = emptySet()
                title = ""
                page = ""
            } catch (e: CancellationException) { throw e
            } catch (e: Exception) { message = e.message ?: "无法读取书签" }
            finally { busy = false }
        }
    }
    LaunchedEffect(initialUri) { initialUri?.let(::load) }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(::load) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { target ->
        val uri = source
        if (target != null && uri != null) scope.launch {
            busy = true
            try {
                require(target != uri) { "请另存为新文件" }
                withContext(Dispatchers.IO) {
                    val staging = File.createTempFile("pdf-bookmarks-", ".pdf", context.cacheDir)
                    try {
                        saveBookmarks(context, uri, additions, deleted, staging)
                        requireNotNull(context.contentResolver.openOutputStream(target, "wt")).use { output ->
                            staging.inputStream().use { it.copyTo(output) }
                        }
                    } finally { staging.delete() }
                }
                info = withContext(Dispatchers.IO) { readBookmarks(context, target) }
                source = target; additions = emptyList(); deleted = emptySet()
                message = "书签已保存"
            } catch (e: CancellationException) { throw e
            } catch (e: Exception) { message = e.message ?: "无法保存书签" }
            finally { busy = false }
        }
    }
    val entries = info?.entries.orEmpty()
    val visible = entries.filterNot { it.id in deleted } + additions
    val pageNumber = page.toIntOrNull()?.takeIf { it in 1..(info?.count ?: 0) }
    Scaffold(topBar = {
        TopAppBar(title = { Text("PDF 书签") }, navigationIcon = {
            IconButton(onBack, enabled = !busy) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回") }
        }, actions = { TextButton(enabled = !busy, onClick = { open.launch(arrayOf("application/pdf")) }) { Text("打开 PDF") } })
    }, bottomBar = {
        if (source != null) Button(enabled = !busy && (additions.isNotEmpty() || deleted.isNotEmpty()),
            onClick = { save.launch("PDF-OCA-bookmarks.pdf") }, modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp)) { Text("另存书签") }
    }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (busy) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            message?.let { item { Text(it) } }
            if (source == null) item { Text("打开 PDF，查看目录、跳转页面或增删书签。") }
            if (source != null) item {
                Text("添加书签", style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(title, { title = it }, Modifier.weight(1f), enabled = !busy, label = { Text("标题") }, singleLine = true)
                    OutlinedTextField(page, { page = it }, Modifier.width(94.dp), enabled = !busy, label = { Text("页码") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true)
                }
                OutlinedButton(enabled = !busy, onClick = {
                    val uri = requireNotNull(source)
                    scope.launch {
                        busy = true
                        try {
                            val suggestions = withContext(Dispatchers.IO) {
                                suggestBookmarks(context, uri) { coroutineContext.ensureActive() }
                            }.filter { candidate -> visible.none { it.title == candidate.title && it.pageIndex == candidate.pageIndex } }
                            additions = additions + suggestions.map { it.copy(id = nextId--) }
                            message = if (suggestions.isEmpty()) "未找到可用的编号标题"
                                else "找到 ${suggestions.size} 个编号标题，可删除误识别的书签后再保存"
                        } catch (e: CancellationException) { throw e
                        } catch (e: Exception) { message = e.message ?: "无法生成书签" }
                        finally { busy = false }
                    }
                }) { Text("从编号标题生成书签") }
                TextButton(enabled = !busy && title.isNotBlank() && pageNumber != null, onClick = {
                    additions = additions + PdfBookmark(nextId--, title.trim(), requireNotNull(pageNumber) - 1, 0)
                    title = ""; page = ""
                }) { Text("添加") }
            }
            items(visible, key = { it.id }) { mark ->
                Row(Modifier.fillMaxWidth().padding(start = (mark.depth.coerceAtMost(6) * 12).dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).clickable(enabled = mark.pageIndex != null && !busy && additions.isEmpty() && deleted.isEmpty()) {
                        onOpenPage(requireNotNull(source), requireNotNull(mark.pageIndex))
                    }.padding(vertical = 8.dp)) {
                        Text(mark.title)
                        mark.pageIndex?.let { Text("第 ${it + 1} 页", style = MaterialTheme.typography.labelSmall) }
                    }
                    IconButton(enabled = !busy, onClick = {
                        if (mark.id < 0) {
                            val position = additions.indexOfFirst { it.id == mark.id }
                            val children = additions.drop(position + 1).takeWhile { it.depth > mark.depth }.map { it.id }.toSet()
                            additions = additions.filterNot { it.id == mark.id || it.id in children }
                        }
                        else deleted = deleted + mark.id + entries.drop(mark.id + 1).takeWhile { it.depth > mark.depth }.map { it.id }
                    }) { Icon(Icons.Default.DeleteOutline, "删除书签 ${mark.title}") }
                }
            }
        }
    }
}
