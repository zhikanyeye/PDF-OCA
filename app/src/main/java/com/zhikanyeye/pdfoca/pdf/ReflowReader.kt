package com.zhikanyeye.pdfoca.pdf

import android.net.Uri
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.zhikanyeye.pdfoca.ocr.OfflineOcr
import kotlinx.coroutines.*

private enum class ReaderPaper(val title: String, val background: Color, val ink: Color) {
    WHITE("白纸", Color(0xFFFAF9F5), Color(0xFF262421)),
    PARCHMENT("浅羊皮纸", Color(0xFFF3E5C7), Color(0xFF382F22)),
    AMBER("深羊皮纸", Color(0xFFE1CA9E), Color(0xFF352716)),
    SAGE("柔绿", Color(0xFFE1EBDD), Color(0xFF243527)),
    NIGHT("夜间", Color(0xFF1A1C1B), Color(0xFFE2DED4))
}

internal fun reflowParagraphs(text: String): String {
    val blocks = text.trim().split(Regex("\\n[ \\t]*\\n+"))
    return blocks.joinToString("\n\n") { paragraph ->
        val lines = paragraph.lines().map(String::trim).filter(String::isNotEmpty)
        buildString {
            for (line in lines) {
                if (isNotEmpty()) {
                    val last = last()
                    val next = line.first()
                    if (last in "。！？；" && line.length < 32) append('\n')
                    else if (!isEastAsian(last) && !isEastAsian(next)) append(' ')
                }
                append(line)
            }
        }
    }
}

private fun isEastAsian(c: Char) = c in '\u2e80'..'\u9fff' || c in '\uac00'..'\ud7af' || c in '\uff00'..'\uffef'

@Composable
internal fun ReflowReader(uri: Uri, revision: PdfRevision, engine: PdfPageEngine, selectedPage: Int, onDismiss: (Int) -> Unit) {
    val order = revision.pages
    val hasPendingEdits = revision.content.any { it is PdfTextEdit }
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("reflow-reader", 0) }
    val scope = rememberCoroutineScope()
    val list = rememberLazyListState()
    val renderer = remember { PdfRendererService(context) }
    DisposableEffect(renderer) { onDispose { renderer.close() } }
    var pages by remember { mutableStateOf<List<String>?>(null) }
    var recognized by remember { mutableStateOf<Map<Int, String>>(emptyMap()) }
    var error by remember { mutableStateOf<String?>(null) }
    var scanning by remember { mutableStateOf<Int?>(null) }
    var showSearch by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var pendingHit by remember { mutableStateOf<PdfSearchHit?>(null) }
    var highlightedQuery by remember { mutableStateOf("") }
    var loadError by remember { mutableStateOf<String?>(null) }
    var showSettings by remember { mutableStateOf(false) }
    var fontSize by remember { mutableFloatStateOf(prefs.getFloat("font", 19f).coerceIn(13f, 36f)) }
    var leading by remember { mutableFloatStateOf(prefs.getFloat("leading", 1.50f).coerceIn(1.15f, 2.2f)) }
    var margins by remember { mutableFloatStateOf(prefs.getFloat("margin", 20f).coerceIn(8f, 40f)) }
    var bookFont by remember { mutableStateOf(prefs.getBoolean("serif", true)) }
    var paper by remember { mutableStateOf(ReaderPaper.entries.firstOrNull { it.name == prefs.getString("paper", null) } ?: ReaderPaper.PARCHMENT) }

    LaunchedEffect(uri, order) {
        try {
            pages = loadReaderText(context, uri, order, revision, engine)
            if (order.isNotEmpty()) list.scrollToItem(selectedPage.coerceIn(order.indices))
        } catch (e: CancellationException) { throw e
        } catch (e: Exception) { loadError = e.message ?: "无法重新排版此文档" }
    }
    fun recognize(index: Int) {
        if (scanning != null) return
        scope.launch {
            scanning = index
            error = null
            var ocr: OfflineOcr? = null
            try {
                val page = order[index]
                val bitmap = renderer.renderPage(uri, page.sourceIndex, 2200, page.rotation)
                val model = OfflineOcr.create(context, true)
                ocr = model
                val text = reflowParagraphs(model.recognize(bitmap).results.joinToString("\n") { it.text })
                if (text.isBlank()) error = "未识别到第 ${index + 1} 页的文字"
                else recognized = recognized + (index to text)
            } catch (e: CancellationException) { throw e
            } catch (e: Exception) { error = e.message ?: "无法识别这一页" }
            finally { ocr?.close(); scanning = null }
        }
    }
    fun storeSettings() {
        prefs.edit().putFloat("font", fontSize).putFloat("leading", leading).putFloat("margin", margins)
            .putBoolean("serif", bookFont).putString("paper", paper.name).apply()
    }

    val close = { onDismiss(if (pages == null) selectedPage else list.firstVisibleItemIndex) }
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize(), color = paper.background, contentColor = paper.ink) {
            Column(Modifier.fillMaxSize().systemBarsPadding()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(onClick = close, colors = ButtonDefaults.textButtonColors(contentColor = paper.ink)) { Text("返回原版") }
                    TextButton(onClick = { showSearch = true }, colors = ButtonDefaults.textButtonColors(contentColor = paper.ink)) { Text("搜索") }
                    TextButton(onClick = { showSettings = true }, colors = ButtonDefaults.textButtonColors(contentColor = paper.ink)) { Text("字号与纸张") }
                }
                if (hasPendingEdits) Text("图片形式的新增文字请在原版查看。",
                    Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = MaterialTheme.typography.bodySmall)
                (loadError ?: error)?.let { Text(it, Modifier.padding(horizontal = 16.dp, vertical = 8.dp), color = paper.ink) }
                val loaded = pages
                if (loaded == null && loadError == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (highlightedQuery.isNotEmpty()) {
                    TextButton(
                        onClick = { highlightedQuery = ""; pendingHit = null },
                        modifier = Modifier.align(Alignment.CenterHorizontally),
                        colors = ButtonDefaults.textButtonColors(contentColor = paper.ink)
                    ) { Text("清除搜索高亮") }
                }
                if (loaded != null) LazyColumn(state = list, modifier = Modifier.weight(1f)
                    .align(Alignment.CenterHorizontally).widthIn(max = 720.dp).fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = margins.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
                    itemsIndexed(loaded) { index, extracted ->
                        Text("第 ${index + 1} 页", color = paper.ink.copy(alpha = .68f), style = MaterialTheme.typography.labelMedium)
                        Spacer(Modifier.height(10.dp))
                        val text = recognized[index] ?: extracted
                        if (text.isBlank()) {
                            Text("此页没有可提取的文字。", color = paper.ink)
                            TextButton(onClick = { recognize(index) }, enabled = scanning == null,
                                colors = ButtonDefaults.textButtonColors(contentColor = paper.ink)) {
                                Text(if (scanning == index) "正在识别…" else "离线识别这一页")
                            }
                        } else {
                            val style = MaterialTheme.typography.bodyLarge.copy(
                                fontFamily = if (bookFont) FontFamily.Serif else FontFamily.SansSerif,
                                fontSize = fontSize.sp, lineHeight = (fontSize * leading).sp, lineBreak = LineBreak.Paragraph)
                            if (highlightedQuery.isEmpty()) {
                                Text(text, color = paper.ink, style = style)
                            } else {
                                val highlighted = remember(text, highlightedQuery) {
                                    buildAnnotatedString {
                                        append(text)
                                        val matchStyle = SpanStyle(background = Color(0xFFFFD56B), color = Color(0xFF292015))
                                        var start = 0
                                        repeat(256) {
                                            val match = text.indexOf(highlightedQuery, start, ignoreCase = true)
                                            if (match < 0) return@buildAnnotatedString
                                            start = match + highlightedQuery.length
                                            addStyle(matchStyle, match, start)
                                        }
                                    }
                                }
                                val jump = pendingHit?.takeIf { it.page == index }
                                var layout by remember(text) { mutableStateOf<androidx.compose.ui.text.TextLayoutResult?>(null) }
                                Text(highlighted, color = paper.ink, style = style, onTextLayout = { layout = it })
                                LaunchedEffect(layout, jump) {
                                    val measured = layout ?: return@LaunchedEffect
                                    if (jump != null && jump.offset < text.length) {
                                        val y = measured.getBoundingBox(jump.offset).top
                                        list.scrollToItem(index, (y - list.layoutInfo.viewportSize.height / 3).toInt().coerceAtLeast(0))
                                        pendingHit = null
                                    }
                                }
                            }
                        }
                    }
                }
                if (loaded != null && loaded.isNotEmpty()) Text("${list.firstVisibleItemIndex + 1} / ${loaded.size} · 文字重排，图表请查看原版",
                    Modifier.padding(horizontal = 16.dp, vertical = 10.dp), color = paper.ink.copy(alpha = .8f),
                    style = MaterialTheme.typography.labelSmall)
            }
        }
    }
    if (showSearch) {
        val searchable = remember(pages, recognized) {
            pages?.mapIndexed { index, text -> recognized[index] ?: text }
        }
        PdfSearchDialog(searchable, loadError, searchQuery, { searchQuery = it }, hasPendingEdits,
            onDismiss = { showSearch = false },
            onHit = { hits, selected ->
                val index = hits[selected].page
                pendingHit = hits[selected]
                highlightedQuery = searchQuery.trim()
                showSearch = false
                scope.launch { list.scrollToItem(index) }
            }
        )
    }
    if (showSettings) AlertDialog(onDismissRequest = { storeSettings(); showSettings = false }, title = { Text("阅读外观") }, text = {
        Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
            Text("字号 ${fontSize.toInt()}")
            Slider(fontSize, { fontSize = it }, valueRange = 13f..36f)
            Text("行距 ${"%.2f".format(leading)} 倍")
            Slider(leading, { leading = it }, valueRange = 1.15f..2.2f)
            Text("左右页边距 ${margins.toInt()}")
            Slider(margins, { margins = it }, valueRange = 8f..40f)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(bookFont, { bookFont = true }, label = { Text("衬线") })
                FilterChip(!bookFont, { bookFont = false }, label = { Text("无衬线") })
            }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ReaderPaper.entries.forEach { choice ->
                    FilterChip(paper == choice, { paper = choice }, label = { Text(choice.title) })
                }
            }
        }
    }, confirmButton = { TextButton(onClick = { storeSettings(); showSettings = false }) { Text("完成") } })
}
