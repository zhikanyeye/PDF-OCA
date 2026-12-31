package com.zhikanyeye.pdfoca.pdf

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.zhikanyeye.pdfoca.ui.*
import kotlinx.coroutines.flow.drop

internal enum class ReadingLayout(val title: String, val description: String, val icon: ImageVector, val columns: Int) {
    SCROLL("纵向连续", "上下滚动浏览整份文档", Icons.Default.ViewDay, 1),
    HORIZONTAL("横向单页", "左右滑动，每次翻一页", Icons.Default.ViewCarousel, 1),
    SPREAD("横向双页", "左右滑动翻两页，轻点页面选中编辑目标", Icons.Default.AutoStories, 2);

    fun spread(page: Int) = page / columns
    fun count(pages: Int) = (pages + columns - 1) / columns
}

@Composable
internal fun ReadingLayoutDialog(current: ReadingLayout, onDismiss: () -> Unit, select: (ReadingLayout) -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, title = { Text("翻页方式") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            ReadingLayout.entries.forEach { mode ->
                ListItem(headlineContent = { Text(mode.title) }, supportingContent = { Text(mode.description) },
                    leadingContent = { Icon(mode.icon, null) },
                    trailingContent = { RadioButton(mode == current, onClick = null) },
                    modifier = Modifier.clickable { select(mode) })
            }
        }
    }, confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } })
}

@Composable
internal fun HorizontalReader(
    layout: ReadingLayout, pages: List<PageEdit>, selected: Int, focused: Boolean,
    onPage: (Int) -> Unit, modifier: Modifier,
    content: @Composable (index: Int, scrollTo: (Float) -> Unit) -> Unit
) {
    val spread = layout.spread(selected)
    val pager = rememberPagerState(initialPage = spread) { layout.count(pages.size) }
    val latestSelected by rememberUpdatedState(selected)
    val latestOnPage by rememberUpdatedState(onPage)
    LaunchedEffect(spread) { if (pager.currentPage != spread) pager.scrollToPage(spread) }
    LaunchedEffect(pager) {
        snapshotFlow { pager.settledPage }.drop(1).collect { index ->
            if (layout.spread(latestSelected) != index) latestOnPage(index * layout.columns)
        }
    }
    HorizontalPager(state = pager, modifier = modifier.background(Sand), verticalAlignment = Alignment.Top) { sheet ->
        val scroll = rememberScrollState()
        var jump by remember { mutableStateOf<Float?>(null) }
        LaunchedEffect(jump) {
            jump?.let {
                scroll.scrollTo((it - scroll.viewportSize * .38f).toInt().coerceAtLeast(0))
                jump = null
            }
        }
        Box(Modifier.fillMaxSize().verticalScroll(scroll), contentAlignment = Alignment.Center) {
            Row(Modifier.fillMaxWidth().padding(if (focused) 0.dp else 6.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                repeat(layout.columns) { column ->
                    val index = sheet * layout.columns + column
                    if (index in pages.indices) {
                        val active = layout.columns == 2 && selected == index && !focused
                        val outline = if (active) Modifier.border(2.dp, Coral, MaterialTheme.shapes.small) else Modifier
                        Box(Modifier.weight(1f).then(outline).padding(if (layout.columns == 2) 2.dp else 0.dp)) {
                            content(index) { jump = it }
                        }
                    } else Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}
