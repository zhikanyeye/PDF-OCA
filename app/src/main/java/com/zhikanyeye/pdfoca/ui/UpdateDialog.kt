package com.zhikanyeye.pdfoca.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext

@Composable
fun UpdateDialog(update: AppUpdate, onDismiss: () -> Unit) {
    val context = LocalContext.current
    AlertDialog(onDismissRequest = onDismiss, title = { Text("发现新版本 ${update.version}") },
        text = { Text("前往项目发布页面查看更新说明，选择适合设备的安装包。") },
        confirmButton = { TextButton(onClick = {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(update.pageUrl))
            if (intent.resolveActivity(context.packageManager) != null) context.startActivity(intent)
            onDismiss()
        }) { Text("查看更新") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("稍后") } })
}
