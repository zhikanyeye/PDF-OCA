package com.zhikanyeye.pdfoca.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

@Composable
fun UpdateDialog(update: AppUpdate, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var error by remember { mutableStateOf<String?>(null) }
    fun open(url: String) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            onDismiss()
        } catch (e: android.content.ActivityNotFoundException) { error = "未找到浏览器，请安装浏览器后重试"
        } catch (e: Exception) { error = "无法打开链接，请使用发布页面下载" }
    }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("发现新版本 ${update.version}") },
        text = {
            Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(if (update.apkUrl != null) "已匹配适合此设备的 APK，下载后按照系统提示安装。" else "请在发布页面选择适合设备的安装包。")
                if (update.notes.isNotBlank()) Text(update.notes, style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = { open(update.pageUrl) }) { Text("查看发布页面") }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = { TextButton(onClick = { open(update.apkUrl ?: update.pageUrl) }) { Text(if (update.apkUrl != null) "下载更新" else "查看更新") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("稍后") } })
}
